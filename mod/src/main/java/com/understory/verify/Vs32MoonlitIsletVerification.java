package com.understory.verify;

import com.mojang.authlib.GameProfile;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerSmallEncounterState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.UnderstoryContentManager;
import com.understory.encounter.EncounterStateMachine;
import com.understory.encounter.MolderMassEntity;
import com.understory.encounter.MoonlitTrialService;
import com.understory.encounter.SmallEncounterData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.nomi.NomiService;
import com.understory.network.DistantSilhouetteSyncPayload;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.FloorInscriptionEntity;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.salvage.SalvagePickupService;
import com.understory.worldgen.DistantSilhouetteSyncService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** S2-04/VS-32 自動検証——月下の小島の小試練と補助環礁密度。実行：-Dunderstory.vs32verify=true */
public final class Vs32MoonlitIsletVerification {
    private static final UUID PLAYER_A = UUID.fromString("32320000-0000-4000-8000-00000000000a");
    private static boolean tickStarted = false;
    private static Map<Long, Boolean> forcedBefore = new HashMap<>();

    private Vs32MoonlitIsletVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs32verify", "false"))) {
            return;
        }
        ServerLevel level = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level != null) {
            forcedBefore = forceAreaChunks(level);
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs32verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 20) {
            return;
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    private static void runVerification(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS-32", VerificationChecker.Style.LABEL_THEN_STATUS_INFO);
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            check.expect(false, "国次元が存在する");
            finish(server, check);
            return;
        }
        ServerPlayer player = FakePlayerFactory.get(level, new GameProfile(PLAYER_A, "vs32_a"));
        if (level.getGameTime() < 1000L) {
            server.getWorldData().overworldData().setGameTime(1000L);
        }
        SmallEncounterData encounter = MoonlitTrialService.data(server);
        SmallEncounterData prologueEncounter = com.understory.encounter.MolderMassService.data(server);
        ContentPlacementData placements = ContentPlacementService.placementData(server);
        CompoundTag encounterBefore = encounter.save(new CompoundTag(), server.registryAccess());
        CompoundTag prologueEncounterBefore = prologueEncounter.save(new CompoundTag(), server.registryAccess());
        CompoundTag placementsBeforeAll = placements.save(new CompoundTag(), server.registryAccess());
        PlayerSmallEncounterState encounterAttachmentBefore = player.getData(UnderstoryAttachments.PLAYER_SMALL_ENCOUNTER.get());
        player.setData(UnderstoryAttachments.PLAYER_SMALL_ENCOUNTER.get(), PlayerSmallEncounterState.EMPTY);
        player.getInventory().clearContent();
        try {
            verifyContentContract(check, server);
            materializeMoonlitPlacements(level);
            verifyPlacedWorld(check, level);
            CompoundTag placementsAfterMaterialize = placements.save(new CompoundTag(), server.registryAccess());
            verifyTrialEndToEnd(check, server, level, player);
            verifyRearmAndDeathRewind(check, server, level, player, placementsAfterMaterialize);
            verifyGuidanceAndVista(check, player);
        } catch (Exception e) {
            check.fail++;
            TheUnderstory.LOGGER.error("[VS-32] 検証で例外: FAIL", e);
        } finally {
            try {
                removeManagedEntities(level);
                encounter.restoreFrom(encounterBefore, server.registryAccess());
                prologueEncounter.restoreFrom(prologueEncounterBefore, server.registryAccess());
                placements.restoreFrom(placementsBeforeAll, server.registryAccess());
                player.setData(UnderstoryAttachments.PLAYER_SMALL_ENCOUNTER.get(), encounterAttachmentBefore);
                player.getInventory().clearContent();
                restoreForcedChunks(level, forcedBefore);
            } catch (Exception e) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-32] 検証状態の復元で例外: FAIL", e);
            }
        }
        finish(server, check);
    }

    private static void verifyContentContract(VerificationChecker check, MinecraftServer server) {
        long materials = UnderstoryContentManager.placements().keySet().stream()
                .filter(id -> id.getNamespace().equals(TheUnderstory.MODID))
                .filter(id -> id.getPath().startsWith("chapter01/moonlit_islet/material_"))
                .count();
        long chests = UnderstoryContentManager.placements().entrySet().stream()
                .filter(entry -> entry.getKey().getPath().startsWith("chapter01/moonlit_islet/loot_chest"))
                .filter(entry -> "loot_chest".equals(entry.getValue().type()))
                .count();
        boolean noEndingFragments = UnderstoryContentManager.placements().keySet().stream()
                .noneMatch(id -> id.getPath().startsWith("chapter01/moonlit_islet/") && id.getPath().contains("end"));
        check.expect(materials == 7, "補助環礁の素材拾得物が正典予算内の7個");
        check.expect(chests == 2, "補助環礁の宝箱が2個");
        check.expect(noEndingFragments, "補助環礁へ結末の欠片を置いていない");
        check.expect(UnderstoryContentManager.placements().containsKey(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "chapter01/moonlit_islet/tx01_f10"))
                        && UnderstoryContentManager.placements().containsKey(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "chapter01/moonlit_islet/tx01_grf06"))
                        && UnderstoryContentManager.placements().containsKey(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "chapter01/moonlit_islet/tx01_grf07"))
                        && UnderstoryContentManager.placements().containsKey(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "chapter01/moonlit_islet/tx01_rec01")),
                "絵本断片・落書き2本・レコードの配置が存在する");
        check.expect(UnderstoryContentManager.lorePage(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "chapter01_f10")) != null
                        && UnderstoryContentManager.lorePage(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "chapter01_rec01")) != null,
                "TX-01-F10/REC01の正本文が読める");
        check.expect(new ItemStack(UnderstoryItems.SCRATCHED_RECORD_HARVEST.get()).has(DataComponents.JUKEBOX_PLAYABLE),
                "かすれたレコードがジュークボックス互換");
        check.expect(server.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.JUKEBOX_SONG)
                        .get(com.understory.sound.UnderstorySoundEvents.HARVEST_SONG).isPresent(),
                "みのりのうたのジュークボックス曲定義がデータ駆動で読み込まれる");
        check.expect(anchorNameOf("chapter01/moon_forest/crystal_orchard").equals("letter_path_entrance")
                        && anchorNameOf("chapter01/moon_forest/crystal_hill").equals("approach_path")
                        && !UnderstoryContentManager.placements().containsKey(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "chapter01/moon_forest/crystal_pedestal"))
                        && crystalInMoonlitCore(),
                "欠けた月の結晶が径口・参道・小島の正典3箇所へ揃う");
        check.expect(lorePageIdOf("chapter01/moon_forest/crystal_orchard").isEmpty()
                        && lorePageIdOf("chapter01/moon_forest/crystal_hill").isEmpty()
                        && "understory:chapter01_flv04".equals(lorePageIdOf("chapter01/moonlit_islet/moonlit_trial_core").orElse("")),
                "大もの専用フレーバーが小島の核だけへ付く");
    }

    private static String anchorNameOf(String placementId) {
        PlacementDefinition placement = UnderstoryContentManager.placements()
                .get(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, placementId));
        return placement != null && placement.anchor().isPresent() ? placement.anchor().orElseThrow().name() : "";
    }

    private static Optional<String> lorePageIdOf(String placementId) {
        PlacementDefinition placement = UnderstoryContentManager.placements()
                .get(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, placementId));
        return placement != null ? placement.lorePageId() : Optional.empty();
    }

    private static boolean crystalInMoonlitCore() {
        PlacementDefinition placement = UnderstoryContentManager.placements()
                .get(ResourceLocation.parse(MoonlitTrialService.CORE_PLACEMENT_ID));
        return placement != null
                && placement.anchor().isPresent()
                && "moonlit_trial_hollow".equals(placement.anchor().orElseThrow().name())
                && "understory:moon_crystal_shard".equals(placement.itemId());
    }

    private static void materializeMoonlitPlacements(ServerLevel level) {
        for (Map.Entry<ResourceLocation, PlacementDefinition> entry : UnderstoryContentManager.placements().entrySet()) {
            if (!entry.getKey().getNamespace().equals(TheUnderstory.MODID)) {
                continue;
            }
            String path = entry.getKey().getPath();
            if (!path.startsWith("chapter01/moonlit_islet/") && !path.startsWith("chapter01/moon_forest/crystal")) {
                continue;
            }
            Optional<Position> resolved = ContentPlacementService.resolvePosition(entry.getValue());
            resolved.ifPresent(pos -> ContentPlacementService.materialize(level, entry.getKey().toString(), entry.getValue(), pos));
        }
    }

    private static void verifyPlacedWorld(VerificationChecker check, ServerLevel level) {
        check.expect(level.getBlockState(new BlockPos(339, 66, 133)).is(Blocks.CHISELED_STONE_BRICKS),
                "祠の台座が地形を壊さず配置される");
        int driftageRaftBlocks = 0;
        for (BlockPos pos : BlockPos.betweenClosed(new BlockPos(298, 63, 83), new BlockPos(302, 64, 85))) {
            if (level.getBlockState(pos).is(Blocks.SPRUCE_SLAB) || level.getBlockState(pos).is(Blocks.OAK_SLAB)
                    || level.getBlockState(pos).is(Blocks.SPRUCE_LOG) || level.getBlockState(pos).is(Blocks.OAK_LOG)) {
                driftageRaftBlocks++;
            }
        }
        check.expect(driftageRaftBlocks >= 5, "泳ぎ経路の浅瀬へ立てる漂着物の標が立つ");
        check.expect(level.getBlockState(new BlockPos(286, 64, 66)).is(Blocks.SPRUCE_LOG)
                        || level.getBlockState(new BlockPos(287, 64, 66)).is(Blocks.OAK_LOG),
                "林側の着岸点へ漂着物の小集積が見える");
        BlockPos shrineChest = seatedChestNearby(level, new BlockPos(342, 66, 132));
        BlockPos landingChest = seatedChestNearby(level, new BlockPos(320, 64, 120));
        check.expect(shrineChest != null && landingChest != null,
                "小島の宝箱2個が地表へ着座して実在する");
        check.expect(shrineChest != null
                        && "understory:chapter01/moonlit_islet/loot_chest_shrine".equals(com.understory.village.MoonForestContentService.lootChestAt(level, shrineChest))
                        && landingChest != null
                        && "understory:chapter01/moonlit_islet/loot_chest_landing".equals(com.understory.village.MoonForestContentService.lootChestAt(level, landingChest)),
                "着座後の宝箱が右クリック戦利品へ結線される");
        List<FloorInscriptionEntity> inscriptions = findFloorInscriptions(level, "understory:chapter01/moonlit_islet/moonlit_hidden_lore");
        check.expect(inscriptions.size() == 1, "床刻印が1体だけ実在する");
        if (!inscriptions.isEmpty()) {
            FloorInscriptionEntity inscription = inscriptions.get(0);
            CompoundTag savedInscription = inscription.saveWithoutId(new CompoundTag());
            String serializedText = savedInscription.getString("text");
            check.expect(serializedText.contains("摘まれなかった実の島。眠る種は、三百六十五。"),
                    "床刻印が正典本文を持つ");
            check.expect(savedInscription.contains("transformation")
                            && savedInscription.getList("Rotation", 5).size() == 2
                            && Math.abs(savedInscription.getList("Rotation", 5).getFloat(1) + 90.0F) < 0.01F,
                    "床刻印が床へ寝かせた向きと縮小表示を持つ");
            check.expect(inscription.getY() > 66.3D && inscription.getY() < 67.2D,
                    "床刻印が立て看板の高さでなく祠の床面へ沿う");
            FloorInscriptionEntity restored = new FloorInscriptionEntity(
                    com.understory.foreign.UnderstoryEntities.FLOOR_INSCRIPTION.get(), level);
            restored.load(savedInscription.copy());
            check.expect("understory:chapter01/moonlit_islet/moonlit_hidden_lore".equals(restored.placementId())
                            && restored.saveWithoutId(new CompoundTag()).getString("text").contains("摘まれなかった実の島。眠る種は、三百六十五。"),
                    "床刻印がNBT復元後も配置IDと本文を保つ");
        }
        check.expect(!signNearbyContains(level, new BlockPos(339, 66, 135), "摘まれなかった実の島"),
                "床刻印は通常の立て看板へ残らない");
        verifyFloorInscriptionMigration(check, level);
        check.expect(signNearbyContains(level, new BlockPos(319, 65, 115), "沖に出ると、月が近くなる"),
                "浅瀬の落書きが読める");
        check.expect(signNearbyContains(level, new BlockPos(328, 65, 126), "ここにも、誰かの捨てた物"),
                "窪地の落書きが読める");
        SalvageObjectEntity book = findObject(level, "understory:chapter01/moonlit_islet/tx01_f10");
        SalvageObjectEntity record = findObject(level, "understory:chapter01/moonlit_islet/tx01_rec01");
        check.expect(book != null && record != null, "祠へ絵本断片とレコードが置かれる");
        check.expect(book != null
                        && Math.abs(book.getBbWidth() - SalvageObjectEntity.BASE_WIDTH) < 0.001F
                        && Math.abs(book.getBbHeight() - SalvageObjectEntity.BASE_HEIGHT) < 0.001F,
                "通常の拾得物は従来の接触判定サイズのまま");
        if (book != null) {
            WrittenBookContent content = book.carriedItem().get(DataComponents.WRITTEN_BOOK_CONTENT);
            // TX-01-F10正典完全一致——framing括弧（祠に置かれた絵本の頁）を含む2頁構成。
            boolean exactPages = content != null && content.getPages(false).size() == 2
                    && content.getPages(false).get(0).getString().equals("（祠に置かれた絵本の頁）小さな島に、ひとつの実が落ちました。月は、ずっとそれを見ていました。")
                    && content.getPages(false).get(1).getString().equals("実は、だれにも摘まれないまま、島の土に還りました。種は、まだ眠っています。");
            check.expect(exactPages, "絵本断片がframingを含む正典2頁と完全一致する");
        }
        check.expect(record != null && record.carriedItem().is(UnderstoryItems.SCRATCHED_RECORD_HARVEST.get())
                        && record.carriedItem().has(DataComponents.JUKEBOX_PLAYABLE),
                "祠のレコードが正しい品として拾える");
    }

    private static BlockPos seatedChestNearby(ServerLevel level, BlockPos intended) {
        for (BlockPos pos : BlockPos.betweenClosed(intended.offset(-1, -4, -1), intended.offset(1, 2, 1))) {
            if (!level.getBlockState(pos).is(Blocks.CHEST)) {
                continue;
            }
            var below = level.getBlockState(pos.below());
            if (!below.isAir() && !below.canBeReplaced() && !below.is(Blocks.WATER) && !below.is(Blocks.LAVA)) {
                return pos.immutable();
            }
        }
        return null;
    }

    private static boolean signNearbyContains(ServerLevel level, BlockPos center, String expected) {
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-2, -1, -2), center.offset(2, 4, 2))) {
            if (!(level.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
                continue;
            }
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                text.append(sign.getFrontText().getMessage(i, false).getString());
                text.append(sign.getBackText().getMessage(i, false).getString());
            }
            if (text.toString().contains(expected)) {
                return true;
            }
        }
        return false;
    }

    private static void verifyTrialEndToEnd(VerificationChecker check, MinecraftServer server, ServerLevel level, ServerPlayer player) {
        resetTrialScenario(server, level, null);
        MolderMassEntity mass = MoonlitTrialService.syncNow(level);
        check.expect(mass != null && mass.isAlive() && MoonlitTrialService.ENCOUNTER_KEY.equals(mass.encounterKey()),
                "小島の窪地へ没腐の塊が出る");
        SalvageObjectEntity core = findObject(level, MoonlitTrialService.CORE_PLACEMENT_ID);
        check.expect(core != null && core.carriedItem().is(UnderstoryItems.MOON_CRYSTAL_SHARD.get()),
                "欠けた月の結晶が遭遇前から核として見える");
        check.expect(core != null && core.carriedItem().get(DataComponents.CUSTOM_NAME) != null
                        && core.carriedItem().get(DataComponents.CUSTOM_NAME).getString().contains("大もの"),
                "小島の核が大もののフレーバー名で見える");
        float expectedCoreWidth = SalvageObjectEntity.BASE_WIDTH * SalvageObjectEntity.MOONLIT_TRIAL_CORE_SCALE;
        float expectedCoreHeight = SalvageObjectEntity.BASE_HEIGHT * SalvageObjectEntity.MOONLIT_TRIAL_CORE_SCALE;
        check.expect(core != null
                        && Math.abs(core.getBbWidth() - expectedCoreWidth) < 0.001F
                        && Math.abs(core.getBbHeight() - expectedCoreHeight) < 0.001F,
                "小島の核は表示倍率と同じ倍率の接触判定を持つ");
        if (core != null) {
            CompoundTag savedCore = core.saveWithoutId(new CompoundTag());
            SalvageObjectEntity restoredCore = new SalvageObjectEntity(com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), level);
            restoredCore.load(savedCore);
            check.expect(Math.abs(restoredCore.getBbWidth() - expectedCoreWidth) < 0.001F
                            && Math.abs(restoredCore.getBbHeight() - expectedCoreHeight) < 0.001F,
                    "小島の核はNBT復元後も表示倍率と同じ接触判定を保つ");
            SalvageObjectEntity clientLikeCore = new SalvageObjectEntity(com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), level);
            clientLikeCore.getSlot(0).set(core.carriedItem());
            clientLikeCore.refreshDimensions();
            check.expect(clientLikeCore.placementId().isEmpty()
                            && clientLikeCore.isMoonlitTrialCore()
                            && Math.abs(clientLikeCore.getBbWidth() - expectedCoreWidth) < 0.001F,
                    "client側は同期された表示品の配置IDから大きな寸法へ追随できる");
        }
        check.expect(core != null && !SalvagePickupService.tryPickup(player, core),
                "静まる前の固定核は拾えない");
        if (mass == null) {
            return;
        }
        mass.hurt(level.damageSources().playerAttack(player), 100.0F);
        check.expect(mass.isAlive() && !mass.isRemoved()
                        && mass.stateMachine().phase() == EncounterStateMachine.Phase.STILLED,
                "撃破すると小島の塊も消えずに静まる");
        core = findObject(level, MoonlitTrialService.CORE_PLACEMENT_ID);
        check.expect(core != null && core.carriedItem().has(UnderstoryDataComponents.SMALL_ENCOUNTER_EXPOSED.get()),
                "静まった後に固定核へ露出印が付く");
        boolean picked = core != null && SalvagePickupService.tryPickup(player, core);
        boolean carried = false;
        for (ItemStack stack : player.getInventory().items) {
            carried |= stack.is(UnderstoryItems.MOON_CRYSTAL_SHARD.get());
        }
        check.expect(picked && carried, "露出した欠けた月の結晶を拾える");
        PlayerSmallEncounterState small = player.getData(UnderstoryAttachments.PLAYER_SMALL_ENCOUNTER.get());
        check.expect("moonlit_trial".equals(small.latest().site())
                        && "reclaimed".equals(small.latest().result())
                        && !small.latest().unfinishedPage()
                        && "reclaimed".equals(small.recordFor("moonlit_trial").result()),
                "拾い直しが小島の個人層記録へ残る");
        check.expect(MoonlitTrialService.data(server).phase() == EncounterStateMachine.Phase.COMPLETED
                        && mass.stateMachine().phase() == EncounterStateMachine.Phase.COMPLETED,
                "固定核を拾うと小島遭遇が完了する");
    }

    private static void verifyRearmAndDeathRewind(
            VerificationChecker check,
            MinecraftServer server,
            ServerLevel level,
            ServerPlayer player,
            CompoundTag placementsAfterMaterialize) {
        resetTrialScenario(server, level, placementsAfterMaterialize);
        MolderMassEntity mass = MoonlitTrialService.syncNow(level);
        if (mass == null) {
            check.expect(false, "再対峙検証の塊が存在する");
            return;
        }
        mass.hurt(level.damageSources().playerAttack(player), 100.0F);
        SmallEncounterData data = MoonlitTrialService.data(server);
        data.exposedAtGameTime(level.getGameTime() - 601L);
        MoonlitTrialService.tickEncounterService(server);
        SalvageObjectEntity core = findObject(level, MoonlitTrialService.CORE_PLACEMENT_ID);
        check.expect(data.phase() == EncounterStateMachine.Phase.WAITING
                        && data.unfinished()
                        && core != null
                        && !core.carriedItem().has(UnderstoryDataComponents.SMALL_ENCOUNTER_EXPOSED.get()),
                "残すと固定核は再び塊へ閉じて再対峙できる"
                        + " phase=" + data.phase() + " unfinished=" + data.unfinished()
                        + " core=" + (core != null)
                        + " exposed=" + (core != null && core.carriedItem().has(UnderstoryDataComponents.SMALL_ENCOUNTER_EXPOSED.get()))
                        + " massPhase=" + mass.stateMachine().phase() + " massRemoved=" + mass.isRemoved());
        boolean moonlitOnlyCompass = com.understory.encounter.MolderMassService.emitUnfinishedCompassForPlayer(
                player, com.understory.encounter.MolderMassService.data(server), level.getGameTime());
        check.expect(data.lastCompassGameTime() == 0L && !moonlitOnlyCompass
                        && com.understory.encounter.MolderMassService.data(server).lastCompassGameTime() == 0L,
                "小島の未完遭遇は没腐コンパスの指し先へ載らない");
        CompoundTag legacyPrologue = new CompoundTag();
        legacyPrologue.putString("result", "unfinished");
        legacyPrologue.putString("choice", "leave");
        legacyPrologue.putBoolean("unfinished_page", true);
        player.setData(UnderstoryAttachments.PLAYER_SMALL_ENCOUNTER.get(), PlayerSmallEncounterState.fromTag(legacyPrologue));
        MoonlitTrialService.markPersonalUnfinishedForPlayer(player, "left", level.getGameTime());
        boolean prologueCompass = com.understory.encounter.MolderMassService.emitUnfinishedCompassForPlayer(
                player, com.understory.encounter.MolderMassService.data(server), level.getGameTime() + 201L);
        PlayerSmallEncounterState indexedRoot = player.getData(UnderstoryAttachments.PLAYER_SMALL_ENCOUNTER.get());
        check.expect(prologueCompass
                        && indexedRoot.sites().containsKey("stagnant_hollow")
                        && indexedRoot.sites().containsKey("moonlit_trial"),
                "小島の記録が旧形式の序章未完コンパスを消さない");

        resetTrialScenario(server, level, placementsAfterMaterialize);
        mass = MoonlitTrialService.syncNow(level);
        data = MoonlitTrialService.data(server);
        if (mass == null) {
            check.expect(false, "死亡巻き戻し検証の塊が存在する");
            return;
        }
        data.addParticipant(player.getUUID());
        mass.setHealth(15.0F);
        data.savedHealth(15.0F);
        BlockPos anchor = MoonlitTrialService.hollowAnchor();
        if (anchor != null) {
            player.moveTo(anchor.getX() + 0.5, anchor.getY() + 1.0, anchor.getZ() + 0.5, 0.0F, 0.0F);
        }
        MoonlitTrialService.rewindForPlayerDeath(player);
        check.expect(mass.getHealth() == 30.0F
                        && mass.stateMachine().phase() == EncounterStateMachine.Phase.WAITING,
                "戦闘中の死亡で小島の塊が戦闘前へ巻き戻る");
    }

    private static void verifyGuidanceAndVista(VerificationChecker check, ServerPlayer player) {
        DistantSilhouetteSyncPayload payload = DistantSilhouetteSyncService.createPayload();
        check.expect(payload != null && payload.isletX() == 326 && payload.isletZ() == 120,
                "遠望payloadへ小島の観測点が入る");
        check.expect(payload != null && payload.isletX() < 332 && payload.isletZ() < 128,
                "小島の観測点は祠の手前へ出ず、林側へ開けた北西縁へ置かれる");
        check.expect(payload != null
                        && payload.vistaLights().stream().anyMatch(light -> "forest_return".equals(light.id())
                                && light.x() == 285 && light.z() == 65 && light.r() == 82 && light.g() == 226 && light.b() == 142)
                        && payload.vistaLights().stream().anyMatch(light -> "village_lights".equals(light.id())
                                && light.x() == -78 && light.z() == 8 && light.r() == 255 && light.g() == 145 && light.b() == 48)
                        && payload.vistaLights().stream().anyMatch(light -> "beach_cape".equals(light.id())
                                && light.x() == 15 && light.z() == 105 && light.r() == 105 && light.g() == 190 && light.b() == 255),
                "小島から林・村・岬の復帰灯りが色まで分かれて読める");
        player.moveTo(330.5, 65.0, 125.5, 0.0F, 0.0F);
        BlockPos target = NomiService.recoveryTarget(player);
        check.expect(NomiService.isMoonlitTravelArea(player)
                        && target != null && target.getX() == 285 && target.getZ() == 65,
                "小島での迷子復帰目標が林側の浅瀬へ切り替わる");
        player.moveTo(-5.5, 65.0, 55.5, 0.0F, 0.0F);
        BlockPos beachTarget = NomiService.recoveryTarget(player);
        check.expect(!NomiService.isMoonlitTravelArea(player)
                        && beachTarget != null && beachTarget.getX() == -5 && beachTarget.getZ() == 55,
                "浜側の迷子復帰目標は従来の淀みのまま");
    }

    private static void resetTrialScenario(MinecraftServer server, ServerLevel level, CompoundTag placementSnapshot) {
        removeManagedEntities(level);
        MoonlitTrialService.data(server).resetForTest();
        if (placementSnapshot != null) {
            ContentPlacementService.placementData(server).restoreFrom(placementSnapshot.copy(), server.registryAccess());
            materializeMoonlitPlacements(level);
        }
    }

    private static void verifyFloorInscriptionMigration(VerificationChecker check, ServerLevel level) {
        String placementId = "understory:chapter01/moonlit_islet/moonlit_hidden_lore";
        PlacementDefinition placement = UnderstoryContentManager.placements().get(ResourceLocation.parse(placementId));
        Optional<Position> resolved = placement == null ? Optional.empty() : ContentPlacementService.resolvePosition(placement);
        if (placement == null || resolved.isEmpty()) {
            check.expect(false, "床刻印配置が解決できる");
            return;
        }
        BlockPos legacyGenerated = new BlockPos(339, 67, 135);
        BlockPos playerCopy = new BlockPos(338, 67, 135);
        writeExactSign(level, legacyGenerated, "摘まれなかった実の島。眠る種は、三百六十五。");
        writeExactSign(level, playerCopy, "摘まれなかった実の島。眠る種は、三百六十五。");
        List<FloorInscriptionEntity> beforeRematerialize = findFloorInscriptions(level, placementId);
        UUID inscriptionId = beforeRematerialize.isEmpty() ? null : beforeRematerialize.get(0).getUUID();
        if (!beforeRematerialize.isEmpty()) {
            CompoundTag tampered = beforeRematerialize.get(0).saveWithoutId(new CompoundTag());
            tampered.putString("text", "{\"text\":\"壊れた仮表示\"}");
            beforeRematerialize.get(0).load(tampered);
        }
        ContentPlacementService.placementData(level.getServer())
                .markMaterializedAt(placementId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION, legacyGenerated.asLong());
        ContentPlacementService.materialize(level, placementId, placement, resolved.get());
        check.expect(level.getBlockState(legacyGenerated).isAir()
                        && level.getBlockState(playerCopy).is(Blocks.OAK_SIGN),
                "床刻印移行では旧生成看板だけを外し、同文のプレイヤー設置物は残す");
        List<FloorInscriptionEntity> afterRematerialize = findFloorInscriptions(level, placementId);
        check.expect(afterRematerialize.size() == 1,
                "床刻印は移行検証の再実体化でも重複しない");
        check.expect(inscriptionId != null && afterRematerialize.size() == 1
                        && inscriptionId.equals(afterRematerialize.get(0).getUUID())
                        && afterRematerialize.get(0).saveWithoutId(new CompoundTag()).getString("text")
                                .contains("摘まれなかった実の島。眠る種は、三百六十五。"),
                "既存の床刻印はUUIDを保ったままcanonical本文へ再構成される");
    }

    private static void writeExactSign(ServerLevel level, BlockPos pos, String fullText) {
        level.setBlock(pos, Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION, 0), 3);
        if (!(level.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
            return;
        }
        SignText front = sign.getFrontText();
        SignText back = sign.getBackText();
        for (int i = 0; i < 4; i++) {
            int frontStart = i * 10;
            int backStart = (i + 4) * 10;
            String frontLine = frontStart < fullText.length() ? fullText.substring(frontStart, Math.min(fullText.length(), frontStart + 10)) : "";
            String backLine = backStart < fullText.length() ? fullText.substring(backStart, Math.min(fullText.length(), backStart + 10)) : "";
            front = front.setMessage(i, Component.literal(frontLine));
            back = back.setMessage(i, Component.literal(backLine));
        }
        sign.setText(front, true);
        sign.setText(back, false);
        sign.setChanged();
    }

    private static List<FloorInscriptionEntity> findFloorInscriptions(ServerLevel level, String placementId) {
        BlockPos center = new BlockPos(339, 66, 134);
        return level.getEntitiesOfClass(FloorInscriptionEntity.class,
                new AABB(center).inflate(8.0D, 6.0D, 8.0D),
                entity -> placementId.equals(entity.placementId()) && !entity.isRemoved());
    }

    private static SalvageObjectEntity findObject(ServerLevel level, String placementId) {
        BlockPos anchor = MoonlitTrialService.hollowAnchor();
        if (anchor == null) {
            return null;
        }
        List<SalvageObjectEntity> objects = level.getEntitiesOfClass(SalvageObjectEntity.class,
                new AABB(anchor).inflate(24.0D, 12.0D, 24.0D),
                entity -> placementId.equals(entity.placementId()) && !entity.isRemoved());
        return objects.isEmpty() ? null : objects.get(0);
    }

    private static void removeManagedEntities(ServerLevel level) {
        BlockPos anchor = MoonlitTrialService.hollowAnchor();
        if (anchor == null) {
            return;
        }
        AABB box = new AABB(anchor).inflate(36.0D, 20.0D, 36.0D);
        for (MolderMassEntity mass : level.getEntitiesOfClass(MolderMassEntity.class, box)) {
            mass.discard();
        }
        for (SalvageObjectEntity object : level.getEntitiesOfClass(SalvageObjectEntity.class, box)) {
            object.discard();
        }
    }

    private static Map<Long, Boolean> forceAreaChunks(ServerLevel level) {
        Map<Long, Boolean> forced = new HashMap<>();
        for (int cx = 17; cx <= 22; cx++) {
            for (int cz = 4; cz <= 10; cz++) {
                long key = ChunkPos.asLong(cx, cz);
                forced.putIfAbsent(key, level.getForcedChunks().contains(key));
                level.setChunkForced(cx, cz, true);
            }
        }
        return forced;
    }

    private static void restoreForcedChunks(ServerLevel level, Map<Long, Boolean> before) {
        for (Map.Entry<Long, Boolean> entry : before.entrySet()) {
            level.setChunkForced(ChunkPos.getX(entry.getKey()), ChunkPos.getZ(entry.getKey()), entry.getValue());
        }
    }

    private static void finish(MinecraftServer server, VerificationChecker check) {
        TheUnderstory.LOGGER.info("[VS-32] verification end: pass={} fail={}", check.pass, check.fail);
        if (Boolean.parseBoolean(System.getProperty("understory.vs32halt", "true"))) {
            VerificationChecker.haltServerIfGloballyEnabled(server);
        }
    }
}
