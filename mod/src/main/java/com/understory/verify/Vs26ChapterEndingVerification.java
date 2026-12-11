package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.chapter.ChapterEndingService;
import com.understory.chapter.ChapterProgressData;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.encounter.MoonWolfService;
import com.understory.item.UnderstoryItems;
import com.understory.moonlight.MoonlightCycleData;
import com.understory.network.OpenBookPayload;
import com.understory.network.OpenEndingScreenPayload;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.village.VillageBookService;
import com.understory.village.VillageNpcService;
import com.understory.village.VillageProgressData;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** VS-26 自動検証——結末綴じ・救出・村変化骨格。実行：-Dunderstory.vs26verify=true */
public final class Vs26ChapterEndingVerification {
    private static boolean tickStarted = false;

    private Vs26ChapterEndingVerification() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs26verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 60) {
            return;
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    private static void runVerification(MinecraftServer server) {
        Checker check = new Checker();
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            check.expect(false, "国次元が存在する");
            check.finish(server, "vs26");
            return;
        }
        var chapterDefinition = UnderstoryContentManager.chapter(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "chapter01_moon_forest"));
        check.expect(chapterDefinition != null
                        && chapterDefinition.endingChoices().equals(List.of("full_moon", "new_moon")),
                "第1章データは正典2択だけを持ち第三項を出さない");
        ChapterProgressData progress = ChapterProgressData.get(server);
        MoonlightCycleData cycle = MoonWolfService.cycleData(server);
        VillageProgressData villageProgress = VillageProgressData.get(server);
        var wolfData = MoonWolfService.data(server);
        CompoundTag wolfBefore = wolfData.save(new CompoundTag(), server.overworld().registryAccess());
        CompoundTag progressBefore = progress.save(new CompoundTag(), server.overworld().registryAccess());
        CompoundTag cycleBefore = cycle.save(new CompoundTag(), server.overworld().registryAccess());
        CompoundTag villageBefore = villageProgress.save(new CompoundTag(), server.overworld().registryAccess());
        List<ServerPlayer> players = new ArrayList<>();
        Map<UUID, ElderSnapshot> elderSnapshots = captureElders(level);
        Set<UUID> endingDisplaysBefore = captureEndingDisplays(level);
        Map<BlockPos, BlockSnapshot> blockSnapshots = snapshotVs26Areas(level);
        try {
            ServerPlayer binder = VerificationPlayers.realPlayer(level, "vs26_binder");
            ServerPlayer witness = VerificationPlayers.realPlayer(level, "vs26_witness");
            players.add(binder);
            players.add(witness);
            level.addNewPlayer(binder);
            level.addNewPlayer(witness);
            VerificationPlayers.CapturingPackets binderPackets = VerificationPlayers.CapturingPackets.install(server, binder);
            VerificationPlayers.CapturingPackets witnessPackets = VerificationPlayers.CapturingPackets.install(server, witness);

            verifyScreenContract(check, binder, binderPackets);
            verifyBindingAndRegistries(check, server, progress, binder, witness, binderPackets, witnessPackets);
            verifyEndingBranch(check, server, level, progress, cycle, binder, witness, binderPackets,
                    ChapterProgressData.EndingChoice.FULL_MOON);
            resetRecord(progress.chapter(ChapterEndingService.CHAPTER01));
            verifyEndingBranch(check, server, level, progress, cycle, binder, witness, binderPackets,
                    ChapterProgressData.EndingChoice.NEW_MOON);
            verifyBooks(check, server, binder, binderPackets);
        } catch (Exception e) {
            check.expect(false, "検証で例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-26] verification exception", e);
        } finally {
            try {
                for (ServerPlayer player : players) {
                    player.discard();
                }
                restoreElders(level, elderSnapshots);
                restoreEndingDisplays(level, endingDisplaysBefore);
                restoreBlocks(level, blockSnapshots);
                progress.restoreFrom(progressBefore, server.overworld().registryAccess());
                wolfData.restoreFrom(wolfBefore, server.overworld().registryAccess());
                cycle.restoreFrom(cycleBefore, server.overworld().registryAccess());
                villageProgress.restoreFrom(villageBefore, server.overworld().registryAccess());
            } catch (Exception e) {
                check.expect(false, "検証状態を復元できる");
                TheUnderstory.LOGGER.error("[VS-26] restore exception", e);
            }
        }
        check.finish(server, "vs26");
    }

    private static void verifyScreenContract(Checker check, ServerPlayer binder, VerificationPlayers.CapturingPackets packets) {
        PlayerDiscards discards = binder.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        for (int i = 1; i <= 3; i++) {
            discards = discards.withAcquiredLore("understory:chapter01_end0" + i);
        }
        binder.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), discards);
        check.expect(ChapterEndingService.endingFragmentCount(binder) == 3, "結末の欠片収集数3/4を読める");
        ChapterEndingService.ensureFinalPage(binder);
        check.expect(binder.getInventory().countItem(UnderstoryItems.BLANK_FINAL_PAGE.get()) == 1,
                "白紙の最終頁を受け取れる");
        ChapterEndingService.ensureFinalPage(binder);
        check.expect(binder.getInventory().countItem(UnderstoryItems.BLANK_FINAL_PAGE.get()) == 1,
                "最終頁の補充は重複量産しない");
        ChapterEndingService.openEndingScreen(binder);
        OpenEndingScreenPayload payload = packets.lastOpenEndingScreen();
        check.expect(payload != null && payload.canChoose() && payload.fragmentCount() == 3 && payload.fragmentTotal() == 4,
                "結末綴じ画面へ未選択状態と欠片数が同期される");
        check.expect(ChapterEndingService.ENDING_FRAGMENT_TOTAL == 4, "第1章の結末の欠片総数は4");
        ChapterEndingService.handleSelect(binder, "withered_third_choice");
        ChapterProgressData.ChapterRecord record = ChapterProgressData.get(binder.server).chapter(ChapterEndingService.CHAPTER01);
        check.expect(!record.isBound(), "第三項相当の不正な選択は受理されない");
        ChapterEndingService.handleSelect(binder, "full_moon");
        check.expect(!record.isBound(), "撃破前には正規2択のパケットでも結末を綴れない");
        check.expect(ChapterEndingService.BLACKOUT_TICKS == 200, "幕切れは約10秒=200tick");
    }

    private static void verifyBindingAndRegistries(Checker check, MinecraftServer server, ChapterProgressData progress,
                                                   ServerPlayer binder, ServerPlayer witness,
                                                   VerificationPlayers.CapturingPackets binderPackets,
                                                   VerificationPlayers.CapturingPackets witnessPackets) {
        MoonWolfService.data(server).addParticipant(witness.getUUID());
        MoonWolfService.data(server).state(com.understory.encounter.MoonWolfData.CombatState.COMPLETED);
        ChapterEndingService.handleSelect(binder, "full_moon");
        ChapterProgressData.ChapterRecord record = progress.chapter(ChapterEndingService.CHAPTER01);
        check.expect(record.ending == ChapterProgressData.EndingChoice.FULL_MOON,
                "先着の結末Aが共有層へ記録される");
        check.expect(binder.getUUID().toString().equals(record.binderUuid) && "vs26_binder".equals(record.binderName),
                "綴じた者が共有記録へ残る");
        check.expect(record.blackoutTicksRemaining == ChapterEndingService.BLACKOUT_TICKS,
                "結末確定で暗転カウントダウンが始まる");
        check.expect(binderPackets.lastEndingBlackout() != null
                        && binderPackets.lastEndingBlackout().durationTicks() == ChapterEndingService.BLACKOUT_TICKS
                        && witnessPackets.lastEndingBlackout() != null,
                "綴じた者と近くの見届けた者へ暗転通知が届く");
        check.expect(binderPackets.lastSoundEvent() == net.minecraft.sounds.SoundEvents.BOOK_PAGE_TURN
                        && witnessPackets.lastSoundEvent() == net.minecraft.sounds.SoundEvents.BOOK_PAGE_TURN,
                "暗転中の綴じ音が距離に潰されず各プレイヤーへ直接届く");
        check.expect("binder".equals(binder.getData(UnderstoryAttachments.PLAYER_CHAPTER01.get()).getString("chapter01_ending_role")),
                "綴じた者の個人記録はbinderになる");
        ChapterEndingService.handleSelect(witness, "new_moon");
        check.expect(record.ending == ChapterProgressData.EndingChoice.FULL_MOON,
                "後から別結末を選んでも先着不可逆で変わらない");
        check.expect("witness".equals(witness.getData(UnderstoryAttachments.PLAYER_CHAPTER01.get()).getString("chapter01_ending_role"))
                        && record.witnessNames.contains("vs26_witness"),
                "見届けた者の個人記録はwitnessに分かれる");
        CompoundTag saved = progress.save(new CompoundTag(), server.overworld().registryAccess());
        ChapterProgressData restored = ChapterProgressData.load(saved, server.overworld().registryAccess());
        ChapterProgressData.ChapterRecord restoredRecord = restored.chapter(ChapterEndingService.CHAPTER01);
        check.expect(restoredRecord.ending == record.ending && restoredRecord.binderUuid.equals(record.binderUuid)
                        && restoredRecord.witnessNames.contains("vs26_witness"),
                "共有の結末記録がSavedData保存/復元を往復する");
        ChapterEndingService.updatePersonalRegistry(witness, progress, record);
        CompoundTag registry = witness.getData(UnderstoryAttachments.PLAYER_CHAPTER01.get());
        check.expect("bound".equals(registry.getString("chapter_registry_chapter01")),
                "章進行状態が個別層派生レジストリへ写る");
        check.expect(registry.getInt("stagnation_chapter02_unread_harbor") == 12
                        && registry.getInt("stagnation_chapter03_unchosen_mine") == 11
                        && registry.getInt("stagnation_chapter04_unsung_tower") == 10,
                "淀み指標の第2〜4章登録値が最小レジストリへ入る");
        check.expect("chapter02_unread_harbor".equals(registry.getString("forecast_target")),
                "淀み最大・同値昇順の結果として港を指す");
    }

    private static void verifyEndingBranch(Checker check, MinecraftServer server, ServerLevel level,
                                           ChapterProgressData progress, MoonlightCycleData cycle,
                                           ServerPlayer binder, ServerPlayer witness,
                                           VerificationPlayers.CapturingPackets binderPackets,
                                           ChapterProgressData.EndingChoice choice) {
        ChapterProgressData.ChapterRecord record = progress.chapter(ChapterEndingService.CHAPTER01);
        if (!record.isBound()) {
            ChapterEndingService.handleSelect(binder, choice.id());
        }
        for (int i = 0; i < ChapterEndingService.BLACKOUT_TICKS; i++) {
            ChapterEndingService.tick(server);
        }
        check.expect(record.worldEffectsApplied, choice.id() + "：暗転後に世界差分が一度だけ適用される");
        check.expect(binderPackets.lastEndingVisual() != null && choice.id().equals(binderPackets.lastEndingVisual().endingChoice()),
                choice.id() + "：幕開けの色/動き/音復帰通知が届く");
        check.expect(record.elderRescued, choice.id() + "：月見翁が村へ救出される");
        check.expect(record.farmBuilt && record.villageLightAdded, choice.id() + "：農園拡張と村の灯り+1が残る");
        check.expect(record.lettersMoved && record.reportIssued, choice.id() + "：手紙の束と村報第1号が残る");

        BlockPos farm = driftAnchor("village_farm_expansion_plot").orElse(new BlockPos(-89, 64, 33));
        BlockPos cropPos = new BlockPos(farm.getX(), farm.getY() + 1, farm.getZ());
        if (choice == ChapterProgressData.EndingChoice.FULL_MOON) {
            check.expect(cycle.active() && !cycle.paused(), "A：月が再び動き始める");
            MoonWolfService.data(server).state(com.understory.encounter.MoonWolfData.CombatState.COMPLETED);
            MoonWolfService.tickEncounter(server);
            check.expect(cycle.phase() == MoonlightCycleData.Phase.FULL_MOON_WINDOW,
                    "A：一度だけ満月窓を迎える");
            check.expect(level.getBlockState(cropPos).is(com.understory.block.UnderstoryBlocks.FULL_MOON_CROP.get()),
                    "A：農園が満月の実系作物へ変わる");
            check.expect(findDisplay(level, "chapter01_full_moon_harvest") != null,
                    "A：一度だけ大実の収穫が共有世界へ出る");
        } else {
            check.expect(cycle.active() && cycle.paused() && cycle.phase() == MoonlightCycleData.Phase.WANING,
                    "B：月は欠けたまま止まる");
            check.expect(level.getBlockState(cropPos).is(com.understory.block.UnderstoryBlocks.EVE_FRUIT_CROP.get()),
                    "B：農園が宵の実系作物へ変わる");
            BlockPos orchard = moonAnchor("unwritten_orchard").orElse(new BlockPos(286, 66, 33));
            check.expect(level.getBlockState(new BlockPos(orchard.getX() - 5, orchard.getY() + 8, orchard.getZ() - 3)).is(Blocks.END_ROD),
                    "B：月の欠片が星めいた光として空へ散る");
            check.expect(level.getBlockState(new BlockPos(orchard.getX() - 5, orchard.getY() + 1, orchard.getZ() + 4)).is(Blocks.OCHRE_FROGLIGHT),
                    "B：果樹園の一隅に琥珀の灯りが残る");
        }
        check.expect(level.getBlockState(new BlockPos(farm.getX() + 4, farm.getY() + 2, farm.getZ() - 3)).is(Blocks.LANTERN),
                choice.id() + "：農園の灯りが村の灯り+1として残る");
        Villager elder = findElder(level);
        check.expect(elder != null && elder.distanceToSqr(farm.getX() + 2.5D, farm.getY() + 1.0D, farm.getZ() + 1.5D) < 16.0D,
                choice.id() + "：月見翁が農園のそばへ移る");
        check.expect(findDisplay(level, "decor:chapter01_elder_letter_bundle") != null,
                choice.id() + "：手紙の束が翁の机へ移される");

        ChapterEndingService.evaluatePlayer(binder);
        check.expect(binder.getData(UnderstoryAttachments.PLAYER_CHAPTER01.get()).getBoolean("forecast_harbor_written"),
                choice.id() + "：読まれなかった港の予告頁が図鑑へ綴じられる");
        if (choice == ChapterProgressData.EndingChoice.FULL_MOON) {
            OpenBookPayload book = binderPackets.lastOpenBook();
            int forecastIndex = -1;
            if (book != null) {
                for (int i = 0; i < book.pages().size(); i++) {
                    if (book.pages().get(i).startsWith("予告頁")) {
                        forecastIndex = i;
                        break;
                    }
                }
            }
            check.expect(book != null && forecastIndex >= 0 && book.initialPage() == forecastIndex
                            && book.pages().get(forecastIndex).contains("東の淀み"),
                    choice.id() + "：予告頁本文が直接開いて提示され閉じて読み返せる");
        }
    }

    private static void verifyBooks(Checker check, MinecraftServer server, ServerPlayer binder,
                                    VerificationPlayers.CapturingPackets packets) {
        List<String> guide = VillageBookService.fallbackGuidebookPages(binder);
        check.expect(guide.stream().anyMatch(page -> page.contains("村報 第1号")),
                "拾得図鑑に村報第1号が載る");
        check.expect(guide.stream().anyMatch(page -> page.contains("読まれなかった") || page.contains("港めいた灯り")),
                "拾得図鑑に読まれなかった港の予告頁が載る");
        check.expect(guide.stream().anyMatch(page -> page.contains("が綴じた結末")),
                "拾得図鑑に先着の結末記録が載る");
        check.expect(guide.stream().anyMatch(page -> page.contains("あんたは月を満ちさせた") || page.contains("あんたは新月を受け入れた")),
                "結末記録は正典の史記調を伴う");
        VillageBookService.openBulletinBoard(binder);
        OpenBookPayload board = packets.lastOpenBook();
        check.expect(board != null && board.pages().stream().anyMatch(page -> page.contains("村報 第1号")),
                "掲示板に村報第1号が載る");
    }

    private static void resetRecord(ChapterProgressData.ChapterRecord record) {
        record.ending = ChapterProgressData.EndingChoice.NONE;
        record.binderUuid = "";
        record.binderName = "";
        record.boundAt = -1L;
        record.blackoutEndsAt = -1L;
        record.blackoutTicksRemaining = 0;
        record.worldEffectsApplied = false;
        record.elderRescued = false;
        record.farmBuilt = false;
        record.villageLightAdded = false;
        record.lettersMoved = false;
        record.reportIssued = false;
        record.harvestSpawned = false;
        record.starlightsPlaced = false;
        record.forestLightsPlaced = false;
        record.witnessNames.clear();
    }

    private static SalvageObjectEntity findDisplay(ServerLevel level, String placementId) {
        return level.getEntitiesOfClass(SalvageObjectEntity.class,
                        new AABB(-130, 40, -60, 430, 130, 130),
                        entity -> placementId.equals(entity.placementId()) && !entity.isRemoved())
                .stream().findFirst().orElse(null);
    }

    private static Villager findElder(ServerLevel level) {
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof Villager villager && "moon_viewing_elder".equals(VillageNpcService.roleOf(villager)) && !villager.isRemoved()) {
                return villager;
            }
        }
        return null;
    }

    private record ElderSnapshot(double x, double y, double z, Set<String> tags) {
    }

    private static Map<UUID, ElderSnapshot> captureElders(ServerLevel level) {
        Map<UUID, ElderSnapshot> snapshots = new LinkedHashMap<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof Villager villager && "moon_viewing_elder".equals(VillageNpcService.roleOf(villager))) {
                snapshots.put(villager.getUUID(), new ElderSnapshot(villager.getX(), villager.getY(), villager.getZ(), new HashSet<>(villager.getTags())));
            }
        }
        return snapshots;
    }

    private static void restoreElders(ServerLevel level, Map<UUID, ElderSnapshot> snapshots) {
        for (Entity entity : level.getAllEntities()) {
            if (!(entity instanceof Villager villager) || !"moon_viewing_elder".equals(VillageNpcService.roleOf(villager))) {
                continue;
            }
            ElderSnapshot snapshot = snapshots.get(villager.getUUID());
            if (snapshot == null) {
                villager.discard();
                continue;
            }
            villager.setPos(snapshot.x(), snapshot.y(), snapshot.z());
            for (String tag : Set.copyOf(villager.getTags())) {
                if (!snapshot.tags().contains(tag)) {
                    villager.removeTag(tag);
                }
            }
            for (String tag : snapshot.tags()) {
                villager.addTag(tag);
            }
        }
    }

    private static Set<UUID> captureEndingDisplays(ServerLevel level) {
        Set<UUID> ids = new HashSet<>();
        for (SalvageObjectEntity entity : level.getEntitiesOfClass(SalvageObjectEntity.class,
                new AABB(-140, 30, -220, 520, 140, 140))) {
            if (entity.placementId() != null && (entity.placementId().startsWith("chapter01_") || entity.placementId().startsWith("decor:chapter01_"))) {
                ids.add(entity.getUUID());
            }
        }
        return ids;
    }

    private static void restoreEndingDisplays(ServerLevel level, Set<UUID> before) {
        for (SalvageObjectEntity entity : level.getEntitiesOfClass(SalvageObjectEntity.class,
                new AABB(-140, 30, -220, 520, 140, 140))) {
            if (entity.placementId() != null && (entity.placementId().startsWith("chapter01_") || entity.placementId().startsWith("decor:chapter01_")) && !before.contains(entity.getUUID())) {
                entity.discard();
            }
        }
    }

    private record BlockSnapshot(BlockState state, CompoundTag entityTag) {
    }

    private static BlockSnapshot snapshotBlock(ServerLevel level, BlockPos pos) {
        BlockEntity entity = level.getBlockEntity(pos);
        return new BlockSnapshot(level.getBlockState(pos), entity == null ? null : entity.saveWithFullMetadata(level.registryAccess()));
    }

    private static Map<BlockPos, BlockSnapshot> snapshotVs26Areas(ServerLevel level) {
        Map<BlockPos, BlockSnapshot> snapshots = new LinkedHashMap<>();
        BlockPos farm = driftAnchor("village_farm_expansion_plot").orElse(new BlockPos(-89, 64, 33));
        BlockPos orchard = moonAnchor("unwritten_orchard").orElse(new BlockPos(286, 66, 33));
        BlockPos hut = moonAnchor("moon_view_hut").orElse(new BlockPos(314, 65, 16));
        snapshotBox(level, snapshots, farm.offset(-6, -1, -5), farm.offset(6, 4, 5));
        snapshotBox(level, snapshots, orchard.offset(-8, -1, -8), orchard.offset(8, 14, 8));
        snapshotBox(level, snapshots, hut.offset(-3, -1, -3), hut.offset(3, 4, 3));
        return snapshots;
    }

    private static void snapshotBox(ServerLevel level, Map<BlockPos, BlockSnapshot> output, BlockPos min, BlockPos max) {
        for (int chunkX = min.getX() >> 4; chunkX <= max.getX() >> 4; chunkX++) {
            for (int chunkZ = min.getZ() >> 4; chunkZ <= max.getZ() >> 4; chunkZ++) {
                level.getChunk(chunkX, chunkZ);
            }
        }
        for (int x = min.getX(); x <= max.getX(); x++) {
            for (int y = min.getY(); y <= max.getY(); y++) {
                for (int z = min.getZ(); z <= max.getZ(); z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    output.putIfAbsent(pos.immutable(), snapshotBlock(level, pos));
                }
            }
        }
    }

    private static void restoreBlocks(ServerLevel level, Map<BlockPos, BlockSnapshot> snapshots) {
        snapshots.forEach((pos, snapshot) -> {
            level.setBlock(pos, snapshot.state(), 3);
            if (snapshot.entityTag() != null) {
                BlockEntity restored = BlockEntity.loadStatic(pos, snapshot.state(), snapshot.entityTag(), level.registryAccess());
                if (restored != null) {
                    level.setBlockEntity(restored);
                }
            }
        });
    }

    private static Optional<BlockPos> driftAnchor(String name) {
        return anchor("drift_beach", name);
    }

    private static Optional<BlockPos> moonAnchor(String name) {
        return anchor("moon_forest", name);
    }

    private static Optional<BlockPos> anchor(String reef, String name) {
        ReefLayoutDefinition layout = UnderstoryContentManager.reefLayout(ResourceLocation.fromNamespaceAndPath("understory", reef));
        if (layout == null) {
            return Optional.empty();
        }
        LayoutAnchor anchor = layout.anchor(name);
        return anchor == null ? Optional.empty() : Optional.of(new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z()));
    }

    private static final class Checker {
        private int pass = 0;
        private int fail = 0;

        void expect(boolean condition, String label) {
            if (condition) {
                pass++;
                TheUnderstory.LOGGER.info("[VS-26] PASS: {}", label);
            } else {
                fail++;
                TheUnderstory.LOGGER.error("[VS-26] FAIL: {}", label);
            }
        }

        void finish(MinecraftServer server, String name) {
            TheUnderstory.LOGGER.info("[UnderstoryVerify] {} verification end pass={} fail={}", name, pass, fail);
        }
    }
}
