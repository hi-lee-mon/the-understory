package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.UnderstoryContentManager;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.network.OpenBookPayload;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.salvage.SalvagePickupService;
import com.understory.transfer.CarryFilter;
import com.understory.transfer.CarrySchema;
import com.understory.village.EdgeResidentVisitService;
import com.understory.village.VillageBookService;
import com.understory.village.VillageContentService;
import com.understory.village.VillageNpcService;
import com.understory.village.VillageProgressData;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** VS-22 自動検証——構造物配置基盤と村の中核棟骨格。実行：-Dunderstory.vs22verify=true */
public final class Vs22VillageCoreVerification {
    private static boolean tickStarted = false;
    private static boolean lifecycleTimeoutLogged = false;
    private static final int LIFECYCLE_READY_TIMEOUT_TICK = 100;
    private static final Map<Long, Boolean> VILLAGE_LIFECYCLE_FORCED_BEFORE = new java.util.HashMap<>();

    private static final List<String> STRUCTURES = List.of(
            "chapter01/village/village_common_bin_shelter",
            "chapter01/village/village_common_discard_site",
            "chapter01/village/village_archive",
            "chapter01/village/village_newspaper_office",
            "chapter01/village/village_bulletin_board",
            "chapter01/village/village_listening_place",
            "chapter01/village/village_resident_home",
            "chapter01/village/village_visitor_lodging",
            "chapter01/village/village_training_hall",
            "chapter01/village/village_naming_stand",
            "chapter01/village/village_letter_office");

    private Vs22VillageCoreVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs22verify", "false"))) {
            return;
        }
        ServerLevel level = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        // 保存済みNPCはblock chunkを読んだだけでは PersistentEntitySectionManager へ載らない。
        // 検証では村へ居るプレイヤー相当として、活動域を明示的にentity-tickingへする。
        prepareVillageLifecycleChunks(level);
        for (Map.Entry<ResourceLocation, PlacementDefinition> entry : UnderstoryContentManager.placements().entrySet()) {
            if (!entry.getKey().getPath().startsWith("chapter01/village/village_")) {
                continue;
            }
            Optional<Position> position = ContentPlacementService.resolvePosition(entry.getValue());
            position.ifPresent(pos -> level.getChunkSource().getChunk(pos.x() >> 4, pos.z() >> 4, true));
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs22verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 20) {
            return;
        }
        ServerLevel level = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            tickStarted = true;
            runVerification(event.getServer());
            return;
        }
        boolean ready = prepareVillageLifecycleChunks(level);
        if (!ready && event.getServer().getTickCount() < LIFECYCLE_READY_TIMEOUT_TICK) {
            return;
        }
        if (!ready && !lifecycleTimeoutLogged) {
            lifecycleTimeoutLogged = true;
            TheUnderstory.LOGGER.warn("[VS-22] village entity sections were not fully loaded by tick{}; continuing for diagnostics", LIFECYCLE_READY_TIMEOUT_TICK);
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    /** block読込とentity section読込を分け、deferredなしで村NPCをscanできる状態へ寄せる。 */
    private static boolean prepareVillageLifecycleChunks(ServerLevel level) {
        boolean ready = true;
        for (long chunkKey : VillageNpcService.searchAreaFor("village_elder", BlockPos.ZERO).chunkKeys()) {
            int chunkX = net.minecraft.world.level.ChunkPos.getX(chunkKey);
            int chunkZ = net.minecraft.world.level.ChunkPos.getZ(chunkKey);
            VILLAGE_LIFECYCLE_FORCED_BEFORE.putIfAbsent(chunkKey, level.getForcedChunks().contains(chunkKey));
            level.setChunkForced(chunkX, chunkZ, true);
            level.getChunkSource().getChunk(chunkX, chunkZ, true);
            level.entityManager.updateChunkStatus(new net.minecraft.world.level.ChunkPos(chunkX, chunkZ),
                    net.minecraft.server.level.FullChunkStatus.ENTITY_TICKING);
            if (!level.entityManager.areEntitiesLoaded(chunkKey)) {
                ready = false;
            }
        }
        return ready;
    }

    private static void runVerification(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS-22", VerificationChecker.Style.STATUS_THEN_LABEL_ERROR);
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            check.expect(false, "国次元が存在する");
            finish(server, check);
            return;
        }
        VillageProgressData progress = VillageProgressData.get(server);
        CompoundTag progressBefore = progress.save(new CompoundTag(), server.overworld().registryAccess());
        List<ServerPlayer> players = new ArrayList<>();
        List<SalvageObjectEntity> testCopies = new ArrayList<>();
        long gameTimeBefore = level.getGameTime();
        try {
            setGameTime(level, 24_000L + 6_000L);
            verifyDefinitions(check);
            materializeVillage(check, level);
            verifyStructures(check, level);
            verifyNpcs(check, level);
            verifyVillagerDialogue(check, level, players);
            verifyEdgeResidentVisitor(check, level, players);
            verifyBooksAndArrival(check, level, players);
            verifyJournalCopy(check, server, level, players, testCopies, progress);
            verifyExistingVillageFeatures(check, level);
        } catch (Exception e) {
            check.expect(false, "検証で例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-22] verification exception", e);
        } finally {
            try {
                for (SalvageObjectEntity copy : testCopies) {
                    if (!copy.isRemoved()) {
                        copy.discard();
                    }
                    ContentPlacementService.placementData(server).clearPlacement(copy.placementId());
                }
                for (ServerPlayer player : players) {
                    player.discard();
                }
                setGameTime(level, gameTimeBefore);
                EdgeResidentVisitService.departUnwatchedVisitors(level);
                progress.restoreFrom(progressBefore, server.overworld().registryAccess());
                for (Map.Entry<Long, Boolean> forced : VILLAGE_LIFECYCLE_FORCED_BEFORE.entrySet()) {
                    level.setChunkForced(net.minecraft.world.level.ChunkPos.getX(forced.getKey()),
                            net.minecraft.world.level.ChunkPos.getZ(forced.getKey()), forced.getValue());
                }
                VILLAGE_LIFECYCLE_FORCED_BEFORE.clear();
            } catch (Exception e) {
                check.expect(false, "検証状態を復元できる");
                TheUnderstory.LOGGER.error("[VS-22] restore exception", e);
            }
        }
        finish(server, check);
    }

    private static void verifyDefinitions(VerificationChecker check) {
        int structures = 0;
        int npcs = 0;
        for (Map.Entry<ResourceLocation, PlacementDefinition> entry : UnderstoryContentManager.placements().entrySet()) {
            String path = entry.getKey().getPath();
            if (!path.startsWith("chapter01/village/village_")) {
                continue;
            }
            PlacementDefinition placement = entry.getValue();
            if ("structure".equals(placement.type())) {
                structures++;
            }
            if ("npc".equals(placement.type())) {
                npcs++;
            }
            Optional<Position> position = ContentPlacementService.resolvePosition(placement);
            check.expect(position.isPresent(), "VS-22配置のアンカーを解決できる: " + path);
            position.ifPresent(pos -> check.expect(
                    pos.x() >= -105 && pos.x() <= -50 && pos.z() >= -25 && pos.z() <= 40,
                    "VS-22配置が村区画内にある: " + path));
        }
        check.expect(structures == 11, "村の中核棟11件が配置定義される");
        check.expect(npcs == 4, "村の長・雑貨屋・縁の民訪問客・名を持たない住人が別人として配置定義される");
    }

    private static void materializeVillage(VerificationChecker check, ServerLevel level) {
        int total = 0;
        int handled = 0;
        for (Map.Entry<ResourceLocation, PlacementDefinition> entry : UnderstoryContentManager.placements().entrySet()) {
            if (!entry.getKey().getPath().startsWith("chapter01/village/village_")) {
                continue;
            }
            total++;
            Optional<Position> position = ContentPlacementService.resolvePosition(entry.getValue());
            if (position.isEmpty()) {
                continue;
            }
            Position pos = position.get();
            level.getChunkSource().getChunk(pos.x() >> 4, pos.z() >> 4, true);
            boolean first = ContentPlacementService.materialize(level, entry.getKey().toString(), entry.getValue(), pos);
            boolean second = ContentPlacementService.materialize(level, entry.getKey().toString(), entry.getValue(), pos);
            if (first || second || ContentPlacementService.placementData(level.getServer()).isMaterialized(entry.getKey().toString())) {
                handled++;
            }
        }
        check.expect(total == 15 && handled == total, "構造物/NPC配置が冪等に実体化または再着座できる");
    }

    private static void verifyStructures(VerificationChecker check, ServerLevel level) {
        checkStructure(check, level, "village_common_bin", com.understory.block.UnderstoryBlocks.VILLAGE_COMMON_BIN.get(), "共同ゴミ箱が残る");
        checkFeatureAt(check, level, "chapter01/village/village_common_discard_site", 0, 1, 0, Blocks.COMPOSTER, "共同の捨て場がある");
        checkFeatureAt(check, level, "chapter01/village/village_archive", 0, 1, 0, Blocks.LECTERN, "図鑑部屋がある");
        checkStructure(check, level, "village_archive_plot", Blocks.BOOKSHELF, "図鑑部屋に書架がある");
        checkFeatureAt(check, level, "chapter01/village/village_newspaper_office", -1, 1, 0, Blocks.CARTOGRAPHY_TABLE, "村報発行所がある");
        checkFeatureAt(check, level, "chapter01/village/village_bulletin_board", 0, 1, 1, Blocks.LECTERN, "掲示板がある");
        checkFeatureAt(check, level, "chapter01/village/village_listening_place", 0, 1, 0, Blocks.JUKEBOX, "聞き役の場に再生器がある");
        checkFeatureAt(check, level, "chapter01/village/village_resident_home", -1, 1, 0, Blocks.CHEST, "縁の民の住処がある");
        checkFeatureAt(check, level, "chapter01/village/village_visitor_lodging", 0, 1, -1, Blocks.CHEST, "訪問客の滞在場がある");
        checkFeatureAt(check, level, "chapter01/village/village_training_hall", 0, 1, 0, com.understory.block.UnderstoryBlocks.SALVAGE_FORGE.get(), "共同鍛錬場がある");
        checkFeatureAt(check, level, "chapter01/village/village_naming_stand", 0, 1, 0, com.understory.block.UnderstoryBlocks.NAMING_STAND.get(), "名付けの台がある");
        checkFeatureAt(check, level, "chapter01/village/village_letter_office", 0, 1, 0, Blocks.LECTERN, "手紙屋の書見台がある");
    }

    private static void checkFeatureAt(
            VerificationChecker check,
            ServerLevel level,
            String placementId,
            int dx,
            int dy,
            int dz,
            Block block,
            String label) {
        String fullPlacementId = placementId.contains(":") ? placementId : "understory:" + placementId;
        var floor = ContentPlacementService.placementData(level.getServer()).materializedPosition(fullPlacementId);
        boolean present = floor.isPresent() && level.getBlockState(BlockPos.of(floor.orElseThrow()).offset(dx, dy, dz)).is(block);
        if (!present) {
            BlockPos featurePos = floor.isPresent() ? BlockPos.of(floor.orElseThrow()).offset(dx, dy, dz) : null;
            TheUnderstory.LOGGER.warn("[VS-22] feature missing placement={} floor={} featurePos={} actual={}",
                    placementId,
                    floor.map(BlockPos::of).map(BlockPos::toShortString).orElse("missing"),
                    featurePos,
                    featurePos == null ? "none" : level.getBlockState(featurePos).toString());
        }
        check.expect(present, label);
        if (floor.isPresent()) {
            var definition = UnderstoryContentManager.placements().get(ResourceLocation.parse(fullPlacementId));
            Optional<Position> resolved = definition == null ? Optional.empty() : ContentPlacementService.resolvePosition(definition);
            check.expect(resolved.isPresent() && Math.abs(BlockPos.of(floor.orElseThrow()).getY() - resolved.orElseThrow().y()) <= 1,
                    label + "の床は村プロットの高さから浮かない");
        }
    }

    private static void checkStructure(VerificationChecker check, ServerLevel level, String anchorName, Block block, String label) {
        Position anchor = anchor(anchorName);
        check.expect(anchor != null && hasBlockNear(level, anchor, block), label);
    }

    private static boolean hasBlockNear(ServerLevel level, Position anchor, Block block) {
        for (int x = anchor.x() - 5; x <= anchor.x() + 5; x++) {
            for (int y = anchor.y() - 2; y <= anchor.y() + 8; y++) {
                for (int z = anchor.z() - 5; z <= anchor.z() + 5; z++) {
                    if (level.getBlockState(new BlockPos(x, y, z)).is(block)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static void verifyNpcs(VerificationChecker check, ServerLevel level) {
        checkNpc(check, level, "village_elder_post", "village_elder", "拾い人の翁");
        checkNpc(check, level, "village_scrap_child_post", "scrap_child", "拾い子");
        checkNpc(check, level, "village_visitor_plot", EdgeResidentVisitService.ROLE, "縁の民");
        checkNpc(check, level, "village_listening_plot", "nameless_resident", "名を持たない住人");
    }

    // TX-VIL-SER01/02——初回は挨拶行、以後はローテーション。物語反応は解禁状態で発火が分かれる。
    private static void verifyVillagerDialogue(VerificationChecker check, ServerLevel level, List<ServerPlayer> players) {
        Villager elder = findNpc(level, "village_elder_post", "village_elder");
        Villager child = findNpc(level, "village_scrap_child_post", "scrap_child");
        Villager nameless = findNpc(level, "village_listening_plot", "nameless_resident");
        check.expect(elder != null && child != null && nameless != null,
                "対話検証のために翁・拾い子・名を持たない住人が実体化されている");
        if (elder == null || child == null || nameless == null) {
            return;
        }
        check.expect(java.util.List.of("village_listening_plot", "village_archive_plot")
                        .equals(com.understory.village.VillageDailyLifeService.roleRoutes().get("nameless_resident")),
                "名を持たない住人は聞き役の場と図鑑部屋の2点だけを巡回する");
        check.expect(!com.understory.village.VillagerDialogueService.speaksEventReactions("nameless_resident")
                        && com.understory.village.VillagerDialogueService.speaksEventReactions("village_elder"),
                "名付け前の住人は役割の言葉だけを話しSER10定型反応へ混ざらない");
        Position listening = anchor("village_listening_plot");
        check.expect(listening != null && com.understory.village.VillagerReactionService.fire(
                        level,
                        new BlockPos(listening.x(), listening.y(), listening.z()),
                        com.understory.village.VillagerReactionService.ReactionKind.GARBAGE_PILE).isEmpty(),
                "聞き役の場にいる名を持たない住人だけでは投棄反応が発火しない");
        ServerPlayer talker = VerificationPlayers.realPlayer(level, "vs22_dialogue");
        players.add(talker);
        level.addNewPlayer(talker);
        VerificationPlayers.CapturingPackets packets = VerificationPlayers.CapturingPackets.install(level.getServer(), talker);

        // 初回——翁の挨拶は村の原点を語る正典行。
        VillageContentService.onEntityInteract(new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract(
                talker, net.minecraft.world.InteractionHand.MAIN_HAND, elder));
        check.expect("拾い人の翁「ここは、捨てられた者が拾った村だよ。あんたも、その一人さ。」".equals(packets.lastSystemChatContent()),
                "初回の対話でTX-VIL-SER01の挨拶行が返る actual=" + packets.lastSystemChatContent());

        // 二度目——ローテーション。挨拶ではなくプール構成員（日常または伏線）が返る。
        VillageContentService.onEntityInteract(new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract(
                talker, net.minecraft.world.InteractionHand.MAIN_HAND, elder));
        String second = packets.lastSystemChatContent();
        java.util.Set<String> elderPool = java.util.Set.of(
                "拾い人の翁「家が増えるたび、集まる者が増える。——いい村だろう。」",
                "拾い人の翁「村のことなら何でも聞いてくれ。外のことは、おれもよく知らない。」",
                "拾い人の翁「あんたが連れてきた人が増えるたび、灯りがひとつ増えるんだよ。」");
        check.expect(second != null && elderPool.contains(second),
                "二度目はローテーションの構成員が返る actual=" + second);

        // 救出前——物語反応のゲートは閉じている。サンプリングで灯り行が出ないことを確認する。
        check.expect(!com.understory.village.VillagerDialogueService.unlocked(
                com.understory.village.VillagerDialogueService.Gate.RESCUED, talker),
                "救出前の世界ではRESCUEDゲートが閉じている");
        java.util.Set<String> elderSamples = new java.util.LinkedHashSet<>();
        net.minecraft.util.RandomSource elderRandom = net.minecraft.util.RandomSource.create(42L);
        for (int i = 0; i < 200; i++) {
            com.understory.village.VillagerDialogueService.rotationLine("village_elder", talker,
                    elderRandom).ifPresent(elderSamples::add);
        }
        check.expect(elderSamples.stream().noneMatch(line -> line.contains("灯りがひとつ増えるんだよ"))
                        && elderSamples.stream().anyMatch(line -> line.contains("いい村だろう"))
                        && elderSamples.stream().anyMatch(line -> line.contains("よく知らない")),
                "救出前のローテーションに物語反応が混ざらず日常と伏線が出る samples=" + elderSamples.size());

        // 拾い子——初回は確定口癖の挨拶。関係行（月見翁の口癖への言及）がローテーションに入る。
        VillageContentService.onEntityInteract(new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract(
                talker, net.minecraft.world.InteractionHand.MAIN_HAND, child));
        check.expect("拾い子「これ、あんたの世界から流れてきたやつだよ！」".equals(packets.lastSystemChatContent()),
                "初回の対話でTX-VIL-SER02の挨拶行が返る actual=" + packets.lastSystemChatContent());
        java.util.Set<String> childSamples = new java.util.LinkedHashSet<>();
        net.minecraft.util.RandomSource childRandom = net.minecraft.util.RandomSource.create(42L);
        for (int i = 0; i < 200; i++) {
            com.understory.village.VillagerDialogueService.rotationLine("scrap_child", talker,
                    childRandom).ifPresent(childSamples::add);
        }
        check.expect(childSamples.stream().anyMatch(line -> line.contains("もうすぐ』って言ってる"))
                        && childSamples.stream().noneMatch(line -> line.contains("届くかなあ")),
                "拾得登録前は関係行が出て物語反応は出ない samples=" + childSamples.size());

        // 拾得の登録後——拾い子の物語反応が解禁されローテーションへ合流する。
        check.expect(!com.understory.village.VillagerDialogueService.unlocked(
                com.understory.village.VillagerDialogueService.Gate.REGISTERED_SALVAGE, talker),
                "登録前はREGISTERED_SALVAGEゲートが閉じている");
        talker.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(),
                talker.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).withRegisteredSalvage("understory:test_salvage"));
        check.expect(com.understory.village.VillagerDialogueService.unlocked(
                com.understory.village.VillagerDialogueService.Gate.REGISTERED_SALVAGE, talker),
                "拾得登録でREGISTERED_SALVAGEゲートが開く");
        java.util.Set<String> unlockedSamples = new java.util.LinkedHashSet<>();
        net.minecraft.util.RandomSource unlockedRandom = net.minecraft.util.RandomSource.create(42L);
        for (int i = 0; i < 200; i++) {
            com.understory.village.VillagerDialogueService.rotationLine("scrap_child", talker,
                    unlockedRandom).ifPresent(unlockedSamples::add);
        }
        check.expect(unlockedSamples.stream().anyMatch(line -> line.contains("届くかなあ")),
                "登録後のローテーションに物語反応が合流する samples=" + unlockedSamples.size());

        // TX-VIL-SER09——初回は名を持たない役割であること自体を示す行。
        var namelessFirstInteraction = new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract(
                talker, net.minecraft.world.InteractionHand.MAIN_HAND, nameless);
        VillageContentService.onEntityInteract(namelessFirstInteraction);
        check.expect(namelessFirstInteraction.isCanceled(), "名を持たない住人の右クリックはバニラ取引UIへ流さない");
        check.expect("名を持たない住人「物を置く仕事をしています。……名は、まだないです。」".equals(packets.lastSystemChatContent()),
                "初回の対話でTX-VIL-SER09の名なし明示行が返る actual=" + packets.lastSystemChatContent());
        VillageContentService.onEntityInteract(new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract(
                talker, net.minecraft.world.InteractionHand.MAIN_HAND, nameless));
        String namelessSecond = packets.lastSystemChatContent();
        java.util.Set<String> namelessPool = java.util.Set.of(
                "名を持たない住人「物を置く仕事をしています。……名は、まだないです。」",
                "名を持たない住人「この棚は、わたしが並べています。」");
        check.expect(namelessSecond != null && namelessPool.contains(namelessSecond),
                "二度目はTX-VIL-SER09の2行ローテーションから返る actual=" + namelessSecond);

        ServerPlayer secondTalker = VerificationPlayers.realPlayer(level, "vs22_nameless_second");
        players.add(secondTalker);
        level.addNewPlayer(secondTalker);
        VerificationPlayers.CapturingPackets secondPackets = VerificationPlayers.CapturingPackets.install(level.getServer(), secondTalker);
        VillageContentService.onEntityInteract(new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract(
                secondTalker, net.minecraft.world.InteractionHand.MAIN_HAND, nameless));
        check.expect("名を持たない住人「物を置く仕事をしています。……名は、まだないです。」".equals(secondPackets.lastSystemChatContent()),
                "名を持たない住人との初回面識はプレイヤーごとに保存される actual=" + secondPackets.lastSystemChatContent());
        secondTalker.discard();
        players.remove(secondTalker);

        ItemStack nameTag = new ItemStack(Items.NAME_TAG);
        nameTag.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("検証用の名"));
        talker.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, nameTag);
        var nameTagInteraction = new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract(
                talker, net.minecraft.world.InteractionHand.MAIN_HAND, nameless);
        VillageContentService.onEntityInteract(nameTagInteraction);
        check.expect(nameTagInteraction.isCanceled()
                        && nameless.getCustomName() != null
                        && "名を持たない住人".equals(nameless.getCustomName().getString()),
                "名付け後個性の実装前にバニラ名札で即時命名しない");
        talker.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
    }

    // TX-VIL-SER08——縁の民は環礁の気配級住人ではなく、0〜1の稀滞在をする訪問客として扱う。
    private static void verifyEdgeResidentVisitor(VerificationChecker check, ServerLevel level, List<ServerPlayer> players) {
        check.expect(!EdgeResidentVisitService.isVisitingAt(6_000L)
                        && EdgeResidentVisitService.isVisitingAt(24_000L + 6_000L)
                        && EdgeResidentVisitService.isVisitingAt(6L * 24_000L + 6_000L)
                        && !EdgeResidentVisitService.isVisitingAt(24_000L + 12_000L)
                        && !EdgeResidentVisitService.isVisitingAt(2L * 24_000L + 6_000L)
                        && !EdgeResidentVisitService.isDepartureOverdueAt(24_000L + 11_100L)
                        && EdgeResidentVisitService.isDepartureOverdueAt(24_000L + 11_600L),
                "縁の民訪問客は5日相当周期の限られた時間だけ滞在し、退去猶予は短い");
        check.expect(java.util.List.of("village_visitor_plot", "village_resident_home_plot")
                        .equals(com.understory.village.VillageDailyLifeService.roleRoutes().get(EdgeResidentVisitService.ROLE)),
                "縁の民訪問客は滞在場と縁の民の住処の2点だけを巡回する");

        Villager visitor = findNpc(level, "village_visitor_plot", EdgeResidentVisitService.ROLE);
        check.expect(visitor != null, "滞在window内では縁の民訪問客が1体実体化される");
        if (visitor == null) {
            return;
        }
        ServerPlayer talker = VerificationPlayers.realPlayer(level, "vs22_edge_visitor");
        players.add(talker);
        level.addNewPlayer(talker);
        VerificationPlayers.CapturingPackets packets = VerificationPlayers.CapturingPackets.install(level.getServer(), talker);

        var firstInteraction = new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract(
                talker, net.minecraft.world.InteractionHand.MAIN_HAND, visitor);
        VillageContentService.onEntityInteract(firstInteraction);
        check.expect(firstInteraction.isCanceled(), "縁の民訪問客の右クリックはバニラ取引UIへ流さない");
        check.expect("縁の民「縁の地は、あんたの世界の側にある場所だよ。」".equals(packets.lastSystemChatContent()),
                "初回の対話でTX-VIL-SER08の縁の地説明行が返る actual=" + packets.lastSystemChatContent());
        VillageContentService.onEntityInteract(new net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract(
                talker, net.minecraft.world.InteractionHand.MAIN_HAND, visitor));
        String second = packets.lastSystemChatContent();
        java.util.Set<String> visitorPool = java.util.Set.of(
                "縁の民「縁の地は、あんたの世界の側にある場所だよ。」",
                "縁の民「うちの捨て場も、ここと同じ匂いがするね。」");
        check.expect(second != null && visitorPool.contains(second),
                "二度目はTX-VIL-SER08の2行ローテーションから返る actual=" + second);

        setGameTime(level, 24_000L + 11_100L);
        talker.setPos(visitor.getX(), visitor.getY(), visitor.getZ() + 1.0D);
        EdgeResidentVisitService.departUnwatchedVisitors(level);
        check.expect(!visitor.isRemoved(), "近くで見られている訪問客は眼前で消えない");
        setGameTime(level, 24_000L + 11_600L);
        EdgeResidentVisitService.departUnwatchedVisitors(level);
        check.expect(visitor.isRemoved(), "30秒の退去猶予を過ぎた訪問客は観測中でも常駐化させず去る");

        talker.setPos(0.5D, 80.0D, 0.5D);
        setGameTime(level, 6L * 24_000L + 6_000L);
        check.expect(EdgeResidentVisitService.ensureVisitor(level)
                        && EdgeResidentVisitService.visitorsInVillage(level).size() == 1,
                "一度去った後も次の滞在周期では0〜1体の訪問客へ戻れる");
        Villager secondVisit = EdgeResidentVisitService.visitorsInVillage(level).isEmpty()
                ? null
                : EdgeResidentVisitService.visitorsInVillage(level).getFirst();

        setGameTime(level, 11L * 24_000L + 6_000L);
        boolean rematerializedNextCycle = EdgeResidentVisitService.ensureVisitor(level);
        List<Villager> nextCycleVisitors = EdgeResidentVisitService.visitorsInVillage(level);
        check.expect(rematerializedNextCycle && secondVisit != null && secondVisit.isRemoved()
                        && nextCycleVisitors.size() == 1
                        && !nextCycleVisitors.getFirst().getUUID().equals(secondVisit.getUUID()),
                "前周期の身体が残っていても再利用せず新しい稀滞在へ畳み替える");
        Villager thirdVisit = nextCycleVisitors.isEmpty() ? null : nextCycleVisitors.getFirst();

        setGameTime(level, 11L * 24_000L + 11_100L);
        EdgeResidentVisitService.departUnwatchedVisitors(level);
        check.expect(thirdVisit != null && thirdVisit.isRemoved() && EdgeResidentVisitService.visitorsInVillage(level).isEmpty(),
                "滞在window外では見られていない訪問客が去る");
        PlacementDefinition placement = UnderstoryContentManager.placements()
                .get(ResourceLocation.parse(EdgeResidentVisitService.PLACEMENT_ID));
        Optional<Position> position = placement == null ? Optional.empty() : ContentPlacementService.resolvePosition(placement);
        boolean rematerialized = placement != null && position.isPresent()
                && ContentPlacementService.materialize(level, EdgeResidentVisitService.PLACEMENT_ID, placement, position.orElseThrow());
        check.expect(!rematerialized && EdgeResidentVisitService.visitorsInVillage(level).isEmpty(),
                "滞在window外では配置冪等化でも訪問客を再生成しない");
        talker.discard();
        players.remove(talker);
    }

    private static void setGameTime(ServerLevel level, long gameTime) {
        // 派生次元のServerLevelData#setGameTimeはno-opで、gameTimeはoverworld側の正本へ委譲される。
        if (!(level.getServer().overworld().getLevelData() instanceof net.minecraft.world.level.storage.ServerLevelData levelData)) {
            throw new IllegalStateException("overworld gameTimeを検証用に設定できません");
        }
        levelData.setGameTime(gameTime);
    }

    private static Villager findNpc(ServerLevel level, String anchorName, String role) {
        Position anchor = anchor(anchorName);
        if (anchor == null) {
            return null;
        }
        List<Villager> matches = level.getEntitiesOfClass(Villager.class,
                new AABB(new BlockPos(anchor.x(), anchor.y(), anchor.z())).inflate(8.0D, 6.0D, 8.0D),
                villager -> role.equals(VillageNpcService.roleOf(villager)) && !villager.isRemoved());
        return matches.isEmpty() ? null : matches.getFirst();
    }

    private static void checkNpc(VerificationChecker check, ServerLevel level, String anchorName, String role, String displayName) {
        Position anchor = anchor(anchorName);
        if (anchor == null) {
            check.expect(false, displayName + "のアンカーがある");
            return;
        }
        List<Villager> matches = level.getEntitiesOfClass(Villager.class,
                new AABB(new BlockPos(anchor.x(), anchor.y(), anchor.z())).inflate(8.0D, 6.0D, 8.0D),
                villager -> role.equals(VillageNpcService.roleOf(villager)) && !villager.isRemoved());
        check.expect(matches.size() == 1, displayName + "が重複せず1体存在する");
        if (!matches.isEmpty()) {
            check.expect(matches.getFirst().getCustomName() != null
                    && displayName.equals(matches.getFirst().getCustomName().getString()), displayName + "の表示名が正しい");
        }
    }

    private static void verifyBooksAndArrival(VerificationChecker check, ServerLevel level, List<ServerPlayer> players) {
        Position center = anchor("village_center");
        ServerPlayer player = VerificationPlayers.realPlayer(level, "vs22_arrival");
        players.add(player);
        VerificationPlayers.CapturingPackets packets = VerificationPlayers.CapturingPackets.install(level.getServer(), player);
        player.setPos(center.x() + 0.5D, center.y() + 1.0D, center.z() + 0.5D);
        VillageContentService.handleVillageArrival(player);
        check.expect(player.getInventory().countItem(UnderstoryItems.VILLAGE_JOURNAL.get()) == 1,
                "村初到達で拾い人の手記を受け取る");

        PlayerDiscards discards = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get())
                .withAcquiredLore("understory:prologue_f01_moon_picture");
        player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), discards);
        VillageBookService.openJournal(player);
        OpenBookPayload journal = packets.lastOpenBook();
        check.expect(journal != null, "手記はサーバー生成の書物として開ける");
        if (journal != null) {
            String all = String.join("\n", journal.pages());
            check.expect(all.contains("序章節") && all.contains("第一章節") && all.contains("あんた宛ての手紙節") && all.contains("結末節"),
                    "手記が最小の節構成を持つ");
            check.expect(all.contains("月の写し絵の頁"), "取得済みの序章頁を読める");
            check.expect(all.contains("綴じ目の空き"), "未取得頁が欠頁表示になる");
        }

        VillageBookService.openBulletinBoard(player);
        OpenBookPayload board = packets.lastOpenBook();
        check.expect(board != null && String.join("\n", board.pages()).contains("雑貨は交換ね。持ってきた物は棚に並べるよ")
                        && String.join("\n", board.pages()).contains("共同箱に入れるものは、自分の物だけにしましょう"),
                "掲示板告知2件をdocs/52の実文で読める");

        VillageBookService.openNamingStand(player);
        OpenBookPayload naming = packets.lastOpenBook();
        check.expect(naming != null && String.join("\n", naming.pages()).contains("名を持たないものに、名を与える"),
                "名付けの台の補助書籍を開ける");

        if (ModList.get().isLoaded("patchouli")) {
            boolean bookResource = level.getServer().getResourceManager()
                    .getResource(ResourceLocation.fromNamespaceAndPath("understory", "patchouli_books/salvage_guide/book.json"))
                    .isPresent();
            check.expect(bookResource, "Patchouli形の拾得図鑑定義が同梱される");
            VillageBookService.openGuidebook(player);
        } else {
            VillageBookService.openGuidebook(player);
            OpenBookPayload guide = packets.lastOpenBook();
            check.expect(guide != null, "Patchouliなしでも自前書物形で拾得図鑑を開ける");
            if (guide != null) {
                String all = String.join("\n", guide.pages());
                check.expect(all.contains("拾得物項") && all.contains("あなたが捨てたもの") && all.contains("結末の記録") && all.contains("村報"),
                        "自前書物形で拾得図鑑の最小項を閲覧できる");
            }
        }

        // TX-00-REC01：図鑑の冒頭は正典の第一篇2頁で始まる。 Patchouliの有無に関わらず自前書物の頁構成を固定する。
        List<String> guidePages = VillageBookService.fallbackGuidebookPages(player);
        check.expect(guidePages.size() >= 3
                && "あんたは、この国に流れ着いた。浜で初めて物を拾い、ノミが記し始めた。".equals(guidePages.get(1))
                && "この頁は、あんたの足跡のはじまり。この図鑑は、拾うほど頁が増える——全部は、まだ埋まっていない。".equals(guidePages.get(2)),
                "図鑑の冒頭がTX-00-REC01の正典第一篇2頁で始まる");
        // TX-00-LET01：招待状の写しは手記の「あんた宛ての手紙節」へ正典4頁で載る——1行要約へ縮退しない。
        List<String> journalCopy = VillageBookService.journalPages(player);
        check.expect(journalCopy.contains("箱を八つ、大きく組むんだ。　一つの箱には物しか入らない。八つあれば、あんたも入れる。")
                && journalCopy.contains("——返礼だよ、と言っておく。"),
                "手記の手紙節にTX-00-LET01の正典4頁が写しで載る");
    }

    private static void verifyJournalCopy(VerificationChecker check, MinecraftServer server, ServerLevel level,
                                          List<ServerPlayer> players, List<SalvageObjectEntity> testCopies,
                                          VillageProgressData progress) {
        ServerPlayer completer = VerificationPlayers.realPlayer(level, "vs22_completer");
        ServerPlayer latecomer = VerificationPlayers.realPlayer(level, "vs22_latecomer");
        players.add(completer);
        players.add(latecomer);
        progress.markChapterCompleted("chapter01", completer);
        Position archive = anchor("village_archive_plot");
        latecomer.setPos(archive.x() + 0.5D, archive.y() + 1.0D, archive.z() + 0.5D);
        VillageContentService.syncJournalCopies(latecomer);
        String placementId = "journal_copy:chapter01:" + latecomer.getUUID();
        List<SalvageObjectEntity> copies = level.getEntitiesOfClass(SalvageObjectEntity.class,
                new AABB(new BlockPos(archive.x(), archive.y(), archive.z())).inflate(10.0D, 7.0D, 10.0D),
                entity -> placementId.equals(entity.placementId()) && !entity.isRemoved());
        check.expect(copies.size() == 1, "後発加入者へ手記の写しが図鑑部屋へ出る");
        if (copies.isEmpty()) {
            return;
        }
        testCopies.add(copies.getFirst());
        ItemStack shown = copies.getFirst().carriedItem();
        check.expect(shown.getDisplayName().getString().contains("の手記より"), "写しの表題に由来が付く");
        boolean picked = SalvagePickupService.tryPickup(latecomer, copies.getFirst());
        check.expect(picked, "写しを接触拾得できる");
        ItemStack carried = findWrittenBook(latecomer);
        check.expect(!carried.isEmpty(), "写しをインベントリへ持てる");
        if (!carried.isEmpty()) {
            check.expect(!carried.has(UnderstoryDataComponents.ORIGIN.get())
                            && CarrySchema.classify(carried) == CarryFilter.CarryClass.ORDINARY,
                    "写しは死亡ロスト対象外の普通品として扱われる");
            check.expect(carried.has(UnderstoryDataComponents.JOURNAL_COPY.get()), "写しに記録アイテム印が付く");
            ItemStack pouch = new ItemStack(UnderstoryItems.SALVAGE_POUCH.get());
            ItemStack unprocessedFlint = new ItemStack(Items.FLINT, 4);
            unprocessedFlint.set(UnderstoryDataComponents.ORIGIN.get(), com.understory.item.OriginData.of(
                    java.util.UUID.randomUUID(), "検証者", "検証用の浜", "がらくた", "写し検証の未加工品"));
            pouch.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(carried.copy(), unprocessedFlint)));
            latecomer.getInventory().add(pouch);
            var loss = com.understory.transfer.DeathLossCalculator.compute(latecomer.getInventory());
            boolean copyRetainedInPouch = loss.retainedSlots().stream()
                    .filter(stack -> stack.is(UnderstoryItems.SALVAGE_POUCH.get()))
                    .flatMap(stack -> CarrySchema.containedItems(stack).stream())
                    .anyMatch(stack -> stack.has(UnderstoryDataComponents.JOURNAL_COPY.get()));
            boolean flintStripped = loss.retainedSlots().stream()
                    .filter(stack -> stack.is(UnderstoryItems.SALVAGE_POUCH.get()))
                    .flatMap(stack -> CarrySchema.containedItems(stack).stream())
                    .noneMatch(stack -> stack.is(Items.FLINT));
            check.expect(copyRetainedInPouch && flintStripped, "写しは携行品へ入れても死亡ロスト対象外になる");
        }
    }

    private static ItemStack findWrittenBook(ServerPlayer player) {
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(net.minecraft.world.item.Items.WRITTEN_BOOK)) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    private static void verifyExistingVillageFeatures(VerificationChecker check, ServerLevel level) {
        Position bin = anchor("village_common_bin");
        check.expect(bin != null && level.getBlockState(new BlockPos(bin.x(), bin.y(), bin.z()))
                .is(com.understory.block.UnderstoryBlocks.VILLAGE_COMMON_BIN.get()), "VS-10の共同箱が壊れず残る");
    }

    private static Position anchor(String name) {
        var reef = UnderstoryContentManager.reefLayout(ResourceLocation.fromNamespaceAndPath("understory", "drift_beach"));
        if (reef == null || reef.anchor(name) == null) {
            return null;
        }
        return reef.anchor(name).position();
    }

    private static void finish(MinecraftServer server, VerificationChecker check) {
        check.finish("vs22");
    }

}
