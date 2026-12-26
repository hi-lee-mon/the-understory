package com.understory.verify;

import com.mojang.authlib.GameProfile;
import com.understory.TheUnderstory;
import com.understory.chapter.ChapterEndingService;
import com.understory.chapter.ChapterProgressData;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.foreign.ForeignChunkService;
import com.understory.foreign.ForeignWorldData;
import com.understory.persistence.PersistentEntityLifecycleService;
import com.understory.moonlight.WaitingBeastEntity;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.salvage.SalvagePickupService;
import com.understory.village.EdgeRuinTemplateBuilder;
import com.understory.village.ModularStructureAssembler;
import com.understory.village.VillageDailyLifeService;
import com.understory.village.VillageNpcService;
import com.understory.village.VillageOperationData;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** S2-06 自動検証——構造量産規格・内装密度・住人AI・施設運用・配置schema移行。実行：-Dunderstory.vs35verify=true */
public final class Vs35StructureVillageVerification {
    private static boolean tickStarted = false;
    private static long finishAt = -1L;
    private static VerificationChecker pendingCheck;
    private static String restartHiddenObjectId;
    private static Position restartHiddenObjectPos;
    private static boolean restartHiddenFirst;
    private static boolean restartHiddenSecond;
    private static boolean restartHiddenForcedBefore;
    private static int restartHiddenBeforeCopies;
    private static int restartHiddenAfterCopies;
    private static String lifecycleHiddenObjectId;
    private static Position lifecycleHiddenObjectPos;
    private static boolean lifecycleHiddenInitialCall;
    private static int lifecycleHiddenImmediateCopies;
    private static final Map<Long, Boolean> lifecycleHiddenForcedBefore = new java.util.HashMap<>();
    private static final Map<Long, Boolean> villageLifecycleForcedBefore = new java.util.HashMap<>();
    private static boolean villageLifecycleChunksPrepared;
    private static final List<java.util.function.BiConsumer<MinecraftServer, VerificationChecker>> DELAYED_CHECKS = new ArrayList<>();

    private Vs35StructureVillageVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs35verify", "false"))) {
            return;
        }
        ServerLevel level = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level != null) {
            prepareVillageLifecycleChunks(level);
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs35verify", "false"))) {
            return;
        }
        if (!villageLifecycleChunksPrepared && event.getServer().getTickCount() >= 5) {
            ServerLevel level = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
            if (level != null) {
                prepareVillageLifecycleChunks(level);
            }
        }
        if (!tickStarted) {
            if (event.getServer().getTickCount() < 40) {
                return;
            }
            tickStarted = true;
            finishAt = event.getServer().getTickCount() + 35;
            runVerification(event.getServer());
            return;
        }
        if (pendingCheck != null && event.getServer().getTickCount() >= finishAt) {
            finishVerification(event.getServer());
        }
    }

    private static void runVerification(MinecraftServer server) {
        DELAYED_CHECKS.clear();
        VerificationChecker check = new VerificationChecker("S2-06", VerificationChecker.Style.STATUS_THEN_LABEL_ERROR);
        pendingCheck = check;
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            check.expect(false, "国次元が存在する");
            return;
        }
        try {
            verifyTemplateDefinitions(check);
            verifyVillageTemplatesAndMigration(check, server, level);
            verifyEnvironmentalStorytelling(check, level);
            verifyDailyLifeAndSafety(check, server, level);
            verifyLegacyFarmMigration(check, server);
            verifyModularFarm(check, level);
            verifyEdgeRuins(check, level);
            verifyForeignStagingAndPerformance(check, server);
            verifyVillageTickPerformance(check, server, level);
        } catch (Exception e) {
            check.expect(false, "検証で例外が発生しない");
            TheUnderstory.LOGGER.error("[S2-06] verification exception", e);
        }
    }

    private static void finishVerification(MinecraftServer server) {
        VerificationChecker check = pendingCheck;
        pendingCheck = null;
        if (check == null) {
            return;
        }
        try {
            if (restartHiddenObjectId != null && restartHiddenObjectPos != null) {
                ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
                if (level == null) {
                    check.expect(false, "再起動後のhidden chunk確認で国次元が存在する");
                } else {
                    try {
                        ContentPlacementData state = ContentPlacementService.placementData(server);
                        List<SalvageObjectEntity> copies = salvageObjectsInEntitySections(level, restartHiddenObjectPos, restartHiddenObjectId);
                        check.expect(restartHiddenFirst && restartHiddenSecond
                                        && restartHiddenAfterCopies == restartHiddenBeforeCopies
                                        && state.isMaterialized(restartHiddenObjectId)
                                        && copies.size() == 1,
                                "再起動後のhidden chunk実体が遅延読込後も重複なく1件へ畳まれる before=" + restartHiddenBeforeCopies
                                        + " immediate=" + restartHiddenAfterCopies + " count=" + copies.size());
                    } finally {
                        level.setChunkForced(restartHiddenObjectPos.x() >> 4, restartHiddenObjectPos.z() >> 4, restartHiddenForcedBefore);
                    }
                }
            }
        } catch (Exception e) {
            check.expect(false, "再起動後の遅延確認で例外が発生しない");
            TheUnderstory.LOGGER.error("[S2-06] delayed verification exception", e);
        }
        try {
            for (java.util.function.BiConsumer<MinecraftServer, VerificationChecker> delayedCheck : List.copyOf(DELAYED_CHECKS)) {
                delayedCheck.accept(server, check);
            }
        } catch (Exception e) {
            check.expect(false, "遅延lifecycle確認で例外が発生しない");
            TheUnderstory.LOGGER.error("[S2-06] delayed lifecycle verification exception", e);
        } finally {
            DELAYED_CHECKS.clear();
        }
        finishLifecycleFoundationVerification(server, check);
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level != null) {
            restoreVillageLifecycleChunks(level);
        }
        check.finish("vs35");
    }

    /** 検証開始前に村へ居るプレイヤー相当のentity-tickingを作り、strictなmobile NPC deferredを完了させる。 */
    private static void prepareVillageLifecycleChunks(ServerLevel level) {
        villageLifecycleChunksPrepared = true;
        for (long chunkKey : VillageNpcService.searchAreaFor("village_elder", BlockPos.ZERO).chunkKeys()) {
            int chunkX = net.minecraft.world.level.ChunkPos.getX(chunkKey);
            int chunkZ = net.minecraft.world.level.ChunkPos.getZ(chunkKey);
            villageLifecycleForcedBefore.put(chunkKey, level.getForcedChunks().contains(chunkKey));
            level.setChunkForced(chunkX, chunkZ, true);
            level.getChunkSource().getChunk(chunkX, chunkZ, true);
        }
    }

    private static void restoreVillageLifecycleChunks(ServerLevel level) {
        for (Map.Entry<Long, Boolean> forced : villageLifecycleForcedBefore.entrySet()) {
            level.setChunkForced(net.minecraft.world.level.ChunkPos.getX(forced.getKey()),
                    net.minecraft.world.level.ChunkPos.getZ(forced.getKey()), forced.getValue());
        }
        villageLifecycleForcedBefore.clear();
    }

    private static void verifyTemplateDefinitions(VerificationChecker check) {
        check.expect(UnderstoryContentManager.structureTemplates().size() >= 11,
                "村の固定構造11件がstructure_templates定義へ載る");
        check.expect(UnderstoryContentManager.structureTemplateForKind("archive") != null
                        && "understory:village/archive".equals(UnderstoryContentManager.structureTemplateForKind("archive").template()),
                "構造kindとNBTテンプレートの対応がデータ駆動で引ける");
        check.expect(UnderstoryContentManager.structureTemplateForKind("edge_ruin_part_1") != null
                        && "missing_patch".equals(UnderstoryContentManager.structureTemplateForKind("edge_ruin_part_1").processor())
                        && "understory:edge/ruin_part_2".equals(UnderstoryContentManager.structureTemplateForKind("edge_ruin_part_2").template()),
                "縁の地遺構もprocessorプロファイル付きの量産定義へ載る");
    }

    private static void verifyVillageTemplatesAndMigration(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        List<Double> structureMillis = new ArrayList<>();
        int structures = 0;
        int materialized = 0;
        ContentPlacementData state = ContentPlacementService.placementData(server);
        List<Map.Entry<ResourceLocation, PlacementDefinition>> ordered = new ArrayList<>(UnderstoryContentManager.placements().entrySet());
        ordered.sort(java.util.Comparator.comparing(entry -> "structure".equals(entry.getValue().type()) ? 0 : 1));
        for (Map.Entry<ResourceLocation, PlacementDefinition> entry : ordered) {
            String path = entry.getKey().getPath();
            if (!path.startsWith("chapter01/village/")) {
                continue;
            }
            Optional<Position> resolved = ContentPlacementService.resolvePosition(entry.getValue());
            if (resolved.isEmpty()) {
                continue;
            }
            Position pos = resolved.orElseThrow();
            level.getChunkSource().getChunk(pos.x() >> 4, pos.z() >> 4, true);
            if ("structure".equals(entry.getValue().type())) {
                structures++;
                long start = System.nanoTime();
                ContentPlacementService.materialize(level, entry.getKey().toString(), entry.getValue(), pos);
                structureMillis.add((System.nanoTime() - start) / 1_000_000.0D);
            } else {
                ContentPlacementService.materialize(level, entry.getKey().toString(), entry.getValue(), pos);
            }
            if (state.isMaterialized(entry.getKey().toString())) {
                materialized++;
            }
            if ("structure".equals(entry.getValue().type()) && state.materializedPosition(entry.getKey().toString()).isPresent()) {
                BlockPos built = BlockPos.of(state.materializedPosition(entry.getKey().toString()).orElseThrow());
                check.expect(built.getX() == pos.x() && built.getY() == pos.y() && built.getZ() == pos.z(),
                        "S1の村アンカー座標を変えず構造を実体化できる: " + path);
            }
        }
        check.expect(structures >= 10 && materialized >= structures, "村構造と関連配置が冪等に実体化できる");
        check.expect(countNear(level, anchorPos("village_archive_plot"), Blocks.BARREL, 4) >= 1
                        && countNear(level, anchorPos("village_archive_plot"), Blocks.CHEST, 4) >= 1
                        && countNear(level, anchorPos("village_archive_plot"), Blocks.BLUE_CARPET, 4) >= 2,
                "図鑑部屋に書架だけでなく写し机・収納・灯りの内装密度がある");
        check.expect(countNear(level, anchorPos("village_newspaper_plot"), Blocks.CARTOGRAPHY_TABLE, 4) >= 1
                        && countNear(level, anchorPos("village_newspaper_plot"), Blocks.COMPOSTER, 4) >= 1,
                "村報発行所に作業台と紙回収の生活感がある");
        check.expect(countNear(level, anchorPos("village_forge_plot"), Blocks.GRINDSTONE, 5) >= 1
                        && countNear(level, anchorPos("village_forge_plot"), Blocks.SMITHING_TABLE, 5) >= 1,
                "共同鍛錬場に拾得鍛錬を支える周辺道具がある");
        check.expect(countNear(level, anchorPos("village_visitor_plot"), Blocks.RED_BED, 5) >= 2
                        && countNear(level, anchorPos("village_visitor_plot"), Blocks.WHITE_CARPET, 5) >= 1,
                "訪問客の滞在場に寝床と行李の内装がある");

        double worstStructure = structureMillis.stream().mapToDouble(Double::doubleValue).max().orElse(999.0D);
        check.expect(worstStructure <= 50.0D,
                "村構造の初期実体化は1構造50ms以内 worst=" + format(worstStructure) + "ms");

        // schema v2 相当の既存行を模し、プレイヤー改変を壊さず空きだけを補うことを確認する。
        String archiveId = "understory:chapter01/village/village_archive";
        PlacementDefinition archive = UnderstoryContentManager.placements().get(ResourceLocation.parse(archiveId));
        Position archivePos = ContentPlacementService.resolvePosition(archive).orElseThrow();
        BlockPos barrelPos = new BlockPos(archivePos.x() - 2, archivePos.y() + 1, archivePos.z());
        BlockPos carpetPos = new BlockPos(archivePos.x() - 1, archivePos.y() + 1, archivePos.z() + 1);
        var originalBarrelState = level.getBlockState(barrelPos);
        var originalCarpetState = level.getBlockState(carpetPos);
        try {
            level.setBlock(barrelPos, Blocks.DIAMOND_BLOCK.defaultBlockState(), 3);
            level.setBlock(carpetPos, Blocks.AIR.defaultBlockState(), 3);
            state.clearPlacement(archiveId);
            state.markMaterializedAt(archiveId, 2, new BlockPos(archivePos.x(), archivePos.y(), archivePos.z()).asLong());
            ContentPlacementService.materialize(level, archiveId, archive, archivePos);
            check.expect(level.getBlockState(barrelPos).is(Blocks.DIAMOND_BLOCK),
                    "schema移行はプレイヤー改変済みブロックを上書きしない");
            check.expect(level.getBlockState(carpetPos).is(Blocks.BLUE_CARPET),
                    "schema移行は空いている内装欠損だけを補う");
            check.expect(state.materializedSchemaVersion(archiveId) == ContentPlacementService.PLACEMENT_SCHEMA_VERSION,
                    "schema v1/v2の村構造行が冪等に現行schemaへ進む");
        } finally {
            level.setBlock(barrelPos, originalBarrelState, 3);
            level.setBlock(carpetPos, originalCarpetState, 3);
        }
    }

    private static void verifyEnvironmentalStorytelling(VerificationChecker check, ServerLevel level) {
        int signs = 0;
        List<String> missingSigns = new ArrayList<>();
        ContentPlacementData state = ContentPlacementService.placementData(level.getServer());
        for (Map.Entry<ResourceLocation, PlacementDefinition> entry : UnderstoryContentManager.placements().entrySet()) {
            if (!entry.getKey().getPath().startsWith("chapter01/village/") || !entry.getKey().getPath().endsWith("_note")) {
                continue;
            }
            Optional<Long> pos = state.materializedPosition(entry.getKey().toString());
            if (pos.isPresent() && level.getBlockState(BlockPos.of(pos.orElseThrow())).is(Blocks.OAK_SIGN)) {
                signs++;
            } else {
                missingSigns.add(entry.getKey().getPath() + "@"
                        + pos.map(value -> BlockPos.of(value).toShortString()).orElse("unmaterialized"));
            }
        }
        boolean restartRepairPending = isRestartSecondRun()
                && signs == 4
                && missingSigns.size() == 1
                && missingSigns.getFirst().startsWith("chapter01/village/newspaper_note@");
        check.expect(signs == 5 || restartRepairPending,
                "村の環境物語は長文説明でなく短い看板5件として置かれる missing=" + missingSigns);

        String archiveNoteId = "understory:chapter01/village/archive_note";
        PlacementDefinition archiveNote = UnderstoryContentManager.placements().get(ResourceLocation.parse(archiveNoteId));
        Position archiveNotePos = ContentPlacementService.resolvePosition(archiveNote).orElseThrow();
        BlockPos oldDoorwaySign = anchorPos("village_archive_plot").offset(0, 1, 2);
        level.setBlock(oldDoorwaySign, Blocks.OAK_SIGN.defaultBlockState(), 3);
        state.markMaterializedAt(archiveNoteId, 2, oldDoorwaySign.asLong());
        ContentPlacementService.materialize(level, archiveNoteId, archiveNote, archiveNotePos);
        Optional<Long> movedSign = state.materializedPosition(archiveNoteId);
        check.expect(movedSign.isPresent()
                        && movedSign.orElseThrow() != oldDoorwaySign.asLong()
                        && !level.getBlockState(oldDoorwaySign).is(Blocks.OAK_SIGN)
                        && level.getBlockState(BlockPos.of(movedSign.orElseThrow())).is(Blocks.OAK_SIGN),
                "入口を塞ぐ旧位置の生成看板は正典位置へ非破壊移行される");

        verifyEnvironmentTextLifecycleProbe(check, level);
        verifyEnvironmentTextRestartRepair(check, level);

        if (!isRestartSecondRun()) {
            verifyIsolatedHiddenEntityLifecycle(check, level);
            verifyDeferredLifecycleProbe(check, level);
            return;
        }

        String hiddenObjectId = "understory:chapter01/moon_forest/letter_scrap_entrance_2";
        PlacementDefinition hiddenObject = UnderstoryContentManager.placements().get(ResourceLocation.parse(hiddenObjectId));
        Position hiddenObjectPos = ContentPlacementService.resolvePosition(hiddenObject).orElseThrow();
        // 再起動直後は保存実体がentity sectionへ乗っていない。先に冪等化だけ行い、
        // その後の自然なchunk読み込み相当で保存実体が1件だけ復帰することを後続tickで確認する。
        restartHiddenObjectId = hiddenObjectId;
        restartHiddenObjectPos = hiddenObjectPos;
        restartHiddenBeforeCopies = salvageObjectsInEntitySections(level, hiddenObjectPos, hiddenObjectId).size();
        restartHiddenFirst = ContentPlacementService.materialize(level, hiddenObjectId, hiddenObject, hiddenObjectPos);
        restartHiddenSecond = ContentPlacementService.materialize(level, hiddenObjectId, hiddenObject, hiddenObjectPos);
        restartHiddenAfterCopies = salvageObjectsInEntitySections(level, hiddenObjectPos, hiddenObjectId).size();
        restartHiddenForcedBefore = level.getForcedChunks().contains(net.minecraft.world.level.ChunkPos.asLong(
                hiddenObjectPos.x() >> 4, hiddenObjectPos.z() >> 4));
        level.setChunkForced(hiddenObjectPos.x() >> 4, hiddenObjectPos.z() >> 4, true);
        level.getChunk(hiddenObjectPos.x() >> 4, hiddenObjectPos.z() >> 4);
        // chunk ticketのentity-ticking昇格をwall timingへ委ねると、再起動直後の35tick以内に
        // entity sectionが乗らないことがある。D192どおり検証では対象chunkの可視状態を明示する。
        level.entityManager.updateChunkStatus(
                new net.minecraft.world.level.ChunkPos(hiddenObjectPos.x() >> 4, hiddenObjectPos.z() >> 4),
                net.minecraft.server.level.FullChunkStatus.ENTITY_TICKING);
    }


    /** 環境物語はentityではなく台帳・正典位置・冪等修復で持ち越す。再起動またぎも同じ契約へ固定する。 */
    private static void verifyEnvironmentTextLifecycleProbe(VerificationChecker check, ServerLevel level) {
        String probeId = "understory:test/vs35/environment_lifecycle_probe";
        PlacementDefinition probe = UnderstoryContentManager.placements().get(ResourceLocation.parse(probeId));
        check.expect(probe != null, "環境物語lifecycle probe配置が読める");
        if (probe == null) {
            return;
        }
        Position probePos = ContentPlacementService.resolvePosition(probe).orElseThrow();
        ContentPlacementData state = ContentPlacementService.placementData(level.getServer());
        if (!isRestartSecondRun()) {
            BlockPos probeBase = new BlockPos(probePos.x(), probePos.y() + 1, probePos.z());
            Map<BlockPos, VerificationWorld.BlockSnapshot> probeBlocks = VerificationWorld.snapshotBox(level, probeBase, probeBase.above(9));
            try {
                boolean first = ContentPlacementService.materialize(level, probeId, probe, probePos);
                Optional<Long> initial = state.materializedPosition(probeId);
                check.expect(first && initial.isPresent() && level.getBlockState(BlockPos.of(initial.orElseThrow())).is(Blocks.OAK_SIGN),
                        "環境物語probeは初回に正典位置へ置かれる");
                if (initial.isEmpty()) {
                    return;
                }
                BlockPos canonical = BlockPos.of(initial.orElseThrow());
                boolean repeated = ContentPlacementService.materialize(level, probeId, probe, probePos);
                check.expect(repeated
                                && state.materializedPosition(probeId).map(value -> value == canonical.asLong()).orElse(false)
                                && countSignsInColumn(level, canonical) == 1,
                        "環境物語は自分の看板を障害物扱いせず再実体化で登り逃げしない repeated=" + repeated
                                + " signs=" + countSignsInColumn(level, canonical));
                level.setBlock(canonical, Blocks.AIR.defaultBlockState(), 3);
                boolean repaired = ContentPlacementService.materialize(level, probeId, probe, probePos);
                Optional<Long> repairedPos = state.materializedPosition(probeId);
                check.expect(repaired
                                && repairedPos.isPresent()
                                && repairedPos.orElseThrow() == canonical.asLong()
                                && level.getBlockState(canonical).is(Blocks.OAK_SIGN)
                                && countSignsInColumn(level, canonical) == 1,
                        "環境物語は欠損時に正典位置で重複・登り逃げなく自己修復される repaired=" + repaired
                                + " pos=" + repairedPos.map(value -> BlockPos.of(value).toShortString()).orElse("missing")
                                + " signs=" + countSignsInColumn(level, canonical));

                // 初回配置が置けないときは台帳を進めない。再度置けるようになれば同じ正典位置へ収束する。
                state.clearPlacement(probeId);
                level.setBlock(canonical, Blocks.AIR.defaultBlockState(), 3);
                Map<BlockPos, VerificationWorld.BlockSnapshot> blockedColumn = VerificationWorld.snapshotBox(level, canonical, canonical.above(9));
                for (int dy = 0; dy < 10; dy++) {
                    level.setBlock(canonical.above(dy), Blocks.STONE.defaultBlockState(), 3);
                }
                boolean blockedResult = ContentPlacementService.materialize(level, probeId, probe, probePos);
                check.expect(!blockedResult && !state.isMaterialized(probeId),
                        "環境物語は正典位置へ置けない失敗で台帳を進めない result=" + blockedResult);
                VerificationWorld.restoreBlocks(level, blockedColumn);
                level.setBlock(canonical, Blocks.OAK_SIGN.defaultBlockState(), 3);
                if (level.getBlockEntity(canonical) instanceof net.minecraft.world.level.block.entity.SignBlockEntity foreignSign) {
                    foreignSign.setText(foreignSign.getFrontText().setMessage(0, net.minecraft.network.chat.Component.literal("プレイヤーのメモ")), true);
                    foreignSign.setChanged();
                }
                boolean foreignSignResult = ContentPlacementService.materialize(level, probeId, probe, probePos);
                boolean foreignTextKept = level.getBlockEntity(canonical) instanceof net.minecraft.world.level.block.entity.SignBlockEntity keptSign
                        && keptSign.getFrontText().getMessage(0, false).getString().equals("プレイヤーのメモ");
                check.expect(!foreignSignResult && !state.isMaterialized(probeId) && foreignTextKept,
                        "環境物語はプレイヤー設置らしい文章の違う看板を生成物として上書きしない result=" + foreignSignResult
                                + " kept=" + foreignTextKept);
                level.setBlock(canonical, Blocks.AIR.defaultBlockState(), 3);
                boolean restored = ContentPlacementService.materialize(level, probeId, probe, probePos);
                check.expect(restored && state.materializedPosition(probeId).map(value -> value == canonical.asLong()).orElse(false),
                        "環境物語は障害物除去後も別位置へ逃げず正典位置へ再配置される");
            } finally {
                VerificationWorld.restoreBlocks(level, probeBlocks);
                state.clearPlacement(probeId);
            }
        }
    }


    /** 実際の村の環境物語を1件だけ再起動前に欠損させ、次回のchunk読込修復を確認する。 */
    private static void verifyEnvironmentTextRestartRepair(VerificationChecker check, ServerLevel level) {
        String newspaperId = "understory:chapter01/village/newspaper_note";
        PlacementDefinition newspaper = UnderstoryContentManager.placements().get(ResourceLocation.parse(newspaperId));
        if (newspaper == null) {
            check.expect(false, "村の環境物語restart対象配置が読める");
            return;
        }
        Position newspaperPos = ContentPlacementService.resolvePosition(newspaper).orElseThrow();
        ContentPlacementData state = ContentPlacementService.placementData(level.getServer());
        Optional<Long> materialized = state.materializedPosition(newspaperId);
        if (!isRestartSecondRun()) {
            boolean restartFirstRun = "first".equals(System.getProperty("understory.restartRegressionPhase", ""));
            if (restartFirstRun && materialized.isPresent() && level.getBlockState(BlockPos.of(materialized.orElseThrow())).is(Blocks.OAK_SIGN)) {
                // restart回帰の1回目だけ、保存させる欠損として壊す。通常のVERIFY起動では開発worldを汚さない。
                level.setBlock(BlockPos.of(materialized.orElseThrow()), Blocks.AIR.defaultBlockState(), 3);
            }
            return;
        }
        check.expect(materialized.isPresent(), "村の環境物語のmaterialized台帳が再起動後も残る");
        if (materialized.isEmpty()) {
            return;
        }
        BlockPos canonical = BlockPos.of(materialized.orElseThrow());
        // anchorと保存位置の両方へ触れ、実運用と同じonChunkLoad→pending materialize経路を起こす。
        level.getBlockState(new BlockPos(newspaperPos.x(), newspaperPos.y(), newspaperPos.z()));
        level.getBlockState(canonical);
        DELAYED_CHECKS.add((server, delayedCheck) -> {
            ServerLevel delayedLevel = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
            if (delayedLevel == null) {
                delayedCheck.expect(false, "村の環境物語restart確認で国次元が存在する");
                return;
            }
            Optional<Long> afterRestartPos = ContentPlacementService.placementData(server).materializedPosition(newspaperId);
            delayedCheck.expect(afterRestartPos.isPresent()
                            && afterRestartPos.orElseThrow() == canonical.asLong()
                            && delayedLevel.getBlockState(canonical).is(Blocks.OAK_SIGN)
                            && countSignsInColumn(delayedLevel, canonical) == 1,
                    "村の環境物語は再起動後のchunk読込で正典位置へ重複なく自己修復される pos="
                            + afterRestartPos.map(value -> BlockPos.of(value).toShortString()).orElse("missing")
                            + " state=" + delayedLevel.getBlockState(canonical)
                            + " signs=" + countSignsInColumn(delayedLevel, canonical));
        });
    }

    private static int countSignsInColumn(ServerLevel level, BlockPos base) {
        int count = 0;
        for (int dy = 0; dy <= 8; dy++) {
            if (level.getBlockState(base.above(dy)).is(Blocks.OAK_SIGN)) {
                count++;
            }
        }
        return count;
    }

    private static void verifyDeferredLifecycleProbe(VerificationChecker check, ServerLevel level) {
        String probeId = "understory:test/vs35/lifecycle_probe";
        PlacementDefinition probe = UnderstoryContentManager.placements().get(ResourceLocation.parse(probeId));
        Position probePos = ContentPlacementService.resolvePosition(probe).orElseThrow();
        ContentPlacementData state = ContentPlacementService.placementData(level.getServer());
        // isolated lifecycleの直後なので実体はretire済み。台帳だけ残る再起動/欠損修復ケースを明示し、
        // 台帳なし初回の同期生成ではなく、台帳済みのときだけdeferredを選ぶ分岐を確かめる。
        state.clearPlacement(probeId);
        state.markMaterialized(probeId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION);
        boolean first = ContentPlacementService.materialize(level, probeId, probe, probePos);
        List<SalvageObjectEntity> immediateCopies = salvageObjectsInEntitySections(level, probePos, probeId);
        check.expect(first && immediateCopies.isEmpty(),
                "台帳済み配置はentity section未ロード時に新規生成せずdeferredへ進む count=" + immediateCopies.size());
        lifecycleHiddenObjectId = probeId;
        lifecycleHiddenObjectPos = probePos;
        lifecycleHiddenInitialCall = first;
        lifecycleHiddenImmediateCopies = immediateCopies.size();
        int minChunkX = (probePos.x() - 2) >> 4;
        int maxChunkX = (probePos.x() + 2) >> 4;
        int minChunkZ = (probePos.z() - 2) >> 4;
        int maxChunkZ = (probePos.z() + 2) >> 4;
        for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                long chunkKey = net.minecraft.world.level.ChunkPos.asLong(chunkX, chunkZ);
                lifecycleHiddenForcedBefore.put(chunkKey, level.getForcedChunks().contains(chunkKey));
                level.setChunkForced(chunkX, chunkZ, true);
                level.getChunk(chunkX, chunkZ);
            }
        }
    }

    private static void finishLifecycleFoundationVerification(MinecraftServer server, VerificationChecker check) {
        if (lifecycleHiddenObjectId == null || lifecycleHiddenObjectPos == null) {
            return;
        }
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            check.expect(false, "deferred拾得表示確認で国次元が存在する");
            return;
        }
        PlacementDefinition placement = UnderstoryContentManager.placements().get(ResourceLocation.parse(lifecycleHiddenObjectId));
        ContentPlacementData state = ContentPlacementService.placementData(server);
        List<SalvageObjectEntity> afterDeferred = salvageObjectsInEntitySections(level, lifecycleHiddenObjectPos, lifecycleHiddenObjectId);
        long centerChunkKey = net.minecraft.world.level.ChunkPos.asLong(
                lifecycleHiddenObjectPos.x() >> 4, lifecycleHiddenObjectPos.z() >> 4);
        check.expect(lifecycleHiddenInitialCall && lifecycleHiddenImmediateCopies == 0
                        && afterDeferred.size() == 1 && state.isMaterialized(lifecycleHiddenObjectId),
                "台帳済み配置はentity section未ロード時に新規生成せずdeferred再開で1件へ到達する immediate=" + lifecycleHiddenImmediateCopies
                        + " count=" + afterDeferred.size()
                        + " centerLoaded=" + level.entityManager.areEntitiesLoaded(centerChunkKey)
                        + " hasChunk=" + level.hasChunk(lifecycleHiddenObjectPos.x() >> 4, lifecycleHiddenObjectPos.z() >> 4));

        state.clearPlacement(lifecycleHiddenObjectId);
        boolean adopted = ContentPlacementService.materialize(level, lifecycleHiddenObjectId, placement, lifecycleHiddenObjectPos);
        List<SalvageObjectEntity> afterAdopt = salvageObjectsInEntitySections(level, lifecycleHiddenObjectPos, lifecycleHiddenObjectId);
        check.expect(adopted && afterAdopt.size() == 1 && state.isMaterialized(lifecycleHiddenObjectId),
                "台帳なしの既存拾得表示を新規生成せず採用する count=" + afterAdopt.size());

        for (Map.Entry<Long, Boolean> forced : lifecycleHiddenForcedBefore.entrySet()) {
            level.setChunkForced(net.minecraft.world.level.ChunkPos.getX(forced.getKey()),
                    net.minecraft.world.level.ChunkPos.getZ(forced.getKey()), forced.getValue());
        }
        lifecycleHiddenForcedBefore.clear();
        lifecycleHiddenObjectId = null;
        lifecycleHiddenObjectPos = null;
    }

    private static void verifyIsolatedHiddenEntityLifecycle(VerificationChecker check, ServerLevel level) {
        String testObjectId = "understory:test/vs35/lifecycle_probe";
        PlacementDefinition testObject = UnderstoryContentManager.placements().get(ResourceLocation.parse(testObjectId));
        Position testPos = ContentPlacementService.resolvePosition(testObject).orElseThrow();
        ContentPlacementData state = ContentPlacementService.placementData(level.getServer());
        state.clearPlacement(testObjectId);
        ContentPlacementService.retireSalvageObjectCopies(level, ContentPlacementService.blockPos(testPos), testObjectId, testObject.targetUuid());

        var lorePage = testObject.lorePageId()
                .map(ResourceLocation::parse)
                .map(UnderstoryContentManager::lorePage)
                .orElse(null);
        var stack = com.understory.salvage.SalvageObjectFactory.createStack(testObjectId, testObject, lorePage);
        SalvageObjectEntity original = createLifecycleProbeObject(level, testObjectId, testObject, testPos, stack);
        SalvageObjectEntity duplicate = createLifecycleProbeObject(level, testObjectId, testObject, testPos, stack);
        level.entityManager.addLegacyChunkEntities(java.util.stream.Stream.of(original, duplicate));

        List<SalvageObjectEntity> beforeCollapse = salvageObjectsInEntitySections(level, testPos, testObjectId);
        boolean hiddenSectionObserved = scanSalvageObjectsInEntitySections(level, testPos, testObjectId).matches().stream()
                .anyMatch(match -> !match.visible());
        boolean collapsed = ContentPlacementService.materialize(level, testObjectId, testObject, testPos);
        List<SalvageObjectEntity> afterCollapse = salvageObjectsInEntitySections(level, testPos, testObjectId);
        check.expect(beforeCollapse.size() == 2 && hiddenSectionObserved && collapsed && afterCollapse.size() == 1,
                "hidden entity sectionの重複拾得表示をvisible化前に1体へ畳む before=" + beforeCollapse.size()
                        + " hidden=" + hiddenSectionObserved + " count=" + afterCollapse.size());

        state.clearPlacement(testObjectId);
        boolean adopted = ContentPlacementService.materialize(level, testObjectId, testObject, testPos);
        List<SalvageObjectEntity> afterAdopt = salvageObjectsInEntitySections(level, testPos, testObjectId);
        check.expect(adopted && afterAdopt.size() == 1 && state.isMaterialized(testObjectId),
                "台帳なしのhidden既存拾得表示を新規生成せず採用する count=" + afterAdopt.size());

        afterAdopt.getFirst().discard();
        SalvageObjectEntity pickedCopy = createLifecycleProbeObject(level, testObjectId, testObject, testPos, stack);
        SalvageObjectEntity pickupResidual = createLifecycleProbeObject(level, testObjectId, testObject, testPos, stack);
        // probeのxはchunk先頭へ揃えてある。拾う側を+2chunk側、残余を-2chunk側へ座席直し相当でずらし、
        // 拾った位置中心では残余chunkを外れる境界ケースにする。section登録前に座標を決める。
        pickedCopy.setPos(testPos.x() + 2.5D, testPos.y() + 1.0D, testPos.z() + 0.5D);
        pickupResidual.setPos(testPos.x() - 1.5D, testPos.y() + 1.0D, testPos.z() + 0.5D);
        level.entityManager.addLegacyChunkEntities(java.util.stream.Stream.of(pickedCopy, pickupResidual));
        List<SalvageObjectEntity> beforePickup = salvageObjectsInEntitySections(level, testPos, testObjectId);
        net.minecraft.server.level.ServerPlayer picker = FakePlayerFactory.get(level, new GameProfile(
                java.util.UUID.fromString("7e571737-0000-4000-8000-000000000037"), "vs35_lifecycle"));
        boolean picked = SalvagePickupService.tryPickup(picker, pickedCopy);
        List<SalvageObjectEntity> afterPickup = salvageObjectsInEntitySections(level, testPos, testObjectId);
        check.expect(beforePickup.size() == 2 && picked && afterPickup.isEmpty() && state.isTaken(testObjectId),
                "拾得成功時にhidden残余表示まで同じ配置IDからretireする before=" + beforePickup.size()
                        + " count=" + afterPickup.size());

        SalvageObjectEntity terminalResidual = createLifecycleProbeObject(level, testObjectId, testObject, testPos, stack);
        level.entityManager.addLegacyChunkEntities(java.util.stream.Stream.of(terminalResidual));
        List<SalvageObjectEntity> beforeTerminal = salvageObjectsInEntitySections(level, testPos, testObjectId);
        boolean terminalResult = ContentPlacementService.materialize(level, testObjectId, testObject, testPos);
        List<SalvageObjectEntity> afterRetire = salvageObjectsInEntitySections(level, testPos, testObjectId);
        check.expect(beforeTerminal.size() == 1 && !terminalResult && afterRetire.isEmpty(),
                "taken後の残余拾得表示をhiddenまで含めてretireする before=" + beforeTerminal.size()
                        + " count=" + afterRetire.size());

        verifyHiddenNpcLifecycle(check, level);
        verifyNpcJoinOverwriteLifecycle(check, level);
        verifyDeferredDuplicateResolutionPartialCollapse(check, level);
        verifyHiddenWaitingBeastLifecycle(check, level);
        verifyBeastJoinOverwriteLifecycle(check, level);
    }

    /** 未読候補の台帳確定を待つ間でも、既読の重複だけは先に1体へ畳む共通契約を確認する。 */
    private static void verifyDeferredDuplicateResolutionPartialCollapse(VerificationChecker check, ServerLevel level) {
        BlockPos center = new BlockPos(4096, 80, 4096);
        long centerChunkKey = net.minecraft.world.level.ChunkPos.asLong(center.getX() >> 4, center.getZ() >> 4);
        boolean centerForcedBefore = level.getForcedChunks().contains(centerChunkKey);
        level.setChunkForced(center.getX() >> 4, center.getZ() >> 4, true);
        level.getChunkSource().getChunk(center.getX() >> 4, center.getZ() >> 4, true);
        Villager first = new Villager(EntityType.VILLAGER, level);
        first.setPos(center.getX() + 0.5D, center.getY(), center.getZ() + 0.5D);
        Villager second = new Villager(EntityType.VILLAGER, level);
        second.setPos(center.getX() + 1.5D, center.getY(), center.getZ() + 0.5D);
        boolean firstAdded = level.addFreshEntity(first);
        boolean secondAdded = level.addFreshEntity(second);
        processPendingEntityLoads(level);
        java.util.Set<java.util.UUID> probeIds = java.util.Set.of(first.getUUID(), second.getUUID());
        PersistentEntityLifecycleService.SearchArea area = PersistentEntityLifecycleService.SearchArea.aroundBlock(center, 8);
        java.util.UUID missingCandidate = java.util.UUID.randomUUID();
        long missingChunkKey = net.minecraft.world.level.ChunkPos.asLong((center.getX() >> 4) + 64, center.getZ() >> 4);
        java.util.concurrent.atomic.AtomicBoolean ledgerAdvanced = new java.util.concurrent.atomic.AtomicBoolean();
        String deferredKey = "vs35-test-unresolved-dedupe";
        PersistentEntityLifecycleService.deferDuplicateResolution(
                level,
                deferredKey,
                area,
                center,
                Villager.class,
                entity -> probeIds.contains(entity.getUUID()),
                first.getUUID(),
                Map.of(missingCandidate, missingChunkKey),
                preferred -> ledgerAdvanced.set(true));
        DELAYED_CHECKS.add((server, delayedCheck) -> {
            PersistentEntityLifecycleService.ScanResult<Villager> afterDeferred = PersistentEntityLifecycleService.scan(
                    level,
                    Villager.class,
                    area,
                    entity -> probeIds.contains(entity.getUUID()));
            boolean oneRemoved = first.isRemoved() != second.isRemoved();
            delayedCheck.expect(firstAdded && secondAdded && afterDeferred.matches().size() == 1
                            && oneRemoved && !ledgerAdvanced.get(),
                    "未読候補の台帳確定を待つ間も既読の重複は1体へ畳む added=" + (firstAdded && secondAdded)
                            + " count=" + afterDeferred.matches().size() + " oneRemoved=" + oneRemoved
                            + " ledgerAdvanced=" + ledgerAdvanced.get());
            afterDeferred.matches().forEach(match -> match.entity().discard());
            first.discard();
            second.discard();
            PersistentEntityLifecycleService.clearDeferred(level, deferredKey);
            level.setChunkForced(center.getX() >> 4, center.getZ() >> 4, centerForcedBefore);
        });
    }

    private static void verifyHiddenNpcLifecycle(VerificationChecker check, ServerLevel level) {
        String probeId = "understory:test/vs35/lifecycle_npc_probe";
        PlacementDefinition probe = UnderstoryContentManager.placements().get(ResourceLocation.parse(probeId));
        Position probePos = ContentPlacementService.resolvePosition(probe).orElseThrow();
        ContentPlacementData state = ContentPlacementService.placementData(level.getServer());
        state.clearPlacement(probeId);
        PersistentEntityLifecycleService.scan(
                level,
                Villager.class,
                VillageNpcService.searchAreaFor("reef_resident_watch", ContentPlacementService.blockPos(probePos)),
                villager -> probeId.equals(villager.getPersistentData().getString(VillageNpcService.PLACEMENT_TAG)))
                .matches().forEach(match -> match.entity().discard());
        Villager first = createLifecycleProbeVillager(level, probeId, probePos, 0.0D);
        Villager second = createLifecycleProbeVillager(level, probeId, probePos, 1.0D);
        level.entityManager.addLegacyChunkEntities(java.util.stream.Stream.of(first, second));
        try {
            PersistentEntityLifecycleService.ScanResult<Villager> before = scanLifecycleProbeVillagers(level, probeId, probePos);
            boolean hiddenObserved = before.matches().stream().anyMatch(match -> !match.visible());
            java.util.UUID preferredUuid = before.preferredEntity().map(Villager::getUUID).orElse(null);
            double preferredX = before.preferredEntity().map(Villager::getX).orElse(Double.NaN);
            boolean collapsed = ContentPlacementService.materialize(level, probeId, probe, probePos);
            PersistentEntityLifecycleService.ScanResult<Villager> after = scanLifecycleProbeVillagers(level, probeId, probePos);
            boolean sameBodyKept = after.matches().size() == 1
                    && preferredUuid != null
                    && preferredUuid.equals(after.matches().getFirst().entity().getUUID())
                    && after.matches().getFirst().entity().getX() == preferredX;
            check.expect(before.matches().size() == 2 && hiddenObserved && collapsed && after.matches().size() == 1
                            && sameBodyKept && state.isMaterialized(probeId),
                    "hidden entity sectionの重複固定NPCをvisible化前に1体へ畳み身体位置を保つ before=" + before.matches().size()
                            + " hidden=" + hiddenObserved + " count=" + after.matches().size() + " sameBody=" + sameBodyKept);

            state.clearPlacement(probeId);
            java.util.UUID adoptedUuid = after.matches().getFirst().entity().getUUID();
            boolean adopted = ContentPlacementService.materialize(level, probeId, probe, probePos);
            PersistentEntityLifecycleService.ScanResult<Villager> afterAdopt = scanLifecycleProbeVillagers(level, probeId, probePos);
            check.expect(adopted && afterAdopt.matches().size() == 1
                            && adoptedUuid.equals(afterAdopt.matches().getFirst().entity().getUUID())
                            && state.isMaterialized(probeId),
                    "台帳なしのhidden固定NPCを新規生成せず採用する count=" + afterAdopt.matches().size());

        } finally {
            scanLifecycleProbeVillagers(level, probeId, probePos).matches().forEach(match -> match.entity().discard());
            state.clearPlacement(probeId);
        }
    }

    /** hidden正本の外から同ID bodyがjoinしたとき、deferred監査が両位置を畳んで台帳を正本へ進めることを確認する。 */
    private static void verifyNpcJoinOverwriteLifecycle(VerificationChecker check, ServerLevel level) {
        String probeId = "understory:test/vs35/lifecycle_npc_probe";
        PlacementDefinition probe = UnderstoryContentManager.placements().get(ResourceLocation.parse(probeId));
        Position probePos = ContentPlacementService.resolvePosition(probe).orElseThrow();
        ContentPlacementData state = ContentPlacementService.placementData(level.getServer());
        state.clearPlacement(probeId);
        scanLifecycleProbeVillagers(level, probeId, probePos).matches().forEach(match -> match.entity().discard());

        Villager hiddenHome = createLifecycleProbeVillager(level, probeId, probePos, 0.0D);
        level.entityManager.addLegacyChunkEntities(java.util.stream.Stream.of(hiddenHome));
        processPendingEntityLoads(level);
        state.markMaterializedAt(probeId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION, hiddenHome.blockPosition().asLong());
        PersistentEntityLifecycleService.SearchArea auditArea = PersistentEntityLifecycleService.SearchArea.union(
                VillageNpcService.searchAreaFor("reef_resident_watch", ContentPlacementService.blockPos(probePos)),
                VillageNpcService.searchAreaFor("reef_resident_watch",
                        ContentPlacementService.blockPos(probePos).offset(80, 0, 0)));
        PersistentEntityLifecycleService.ScanResult<Villager> beforeJoin = PersistentEntityLifecycleService.scan(
                level,
                Villager.class,
                auditArea,
                villager -> probeId.equals(villager.getPersistentData().getString(VillageNpcService.PLACEMENT_TAG)));
        boolean hiddenHomeObserved = beforeJoin.matches().stream().anyMatch(match -> !match.visible());
        Villager outlierJoin = createLifecycleProbeVillager(level, probeId, probePos, 80.0D);
        // 実際のjoinはentity-tickingなchunkから起きる。検証でもdeferred監査のanchorがparkせず、
        // join bodyがpendingへ滞留しないよう、join側chunkを明示的にtick対象へする。
        long outlierChunkKey = net.minecraft.world.level.ChunkPos.asLong(
                outlierJoin.blockPosition().getX() >> 4, outlierJoin.blockPosition().getZ() >> 4);
        boolean outlierForcedBefore = level.getForcedChunks().contains(outlierChunkKey);
        level.setChunkForced(outlierJoin.blockPosition().getX() >> 4, outlierJoin.blockPosition().getZ() >> 4, true);
        level.getChunkSource().getChunk(outlierJoin.blockPosition().getX() >> 4, outlierJoin.blockPosition().getZ() >> 4, true);
        boolean outlierJoinAdded = level.addFreshEntity(outlierJoin);
        processPendingEntityLoads(level);

        DELAYED_CHECKS.add((server, delayedCheck) -> {
            PersistentEntityLifecycleService.ScanResult<Villager> afterDeferred = PersistentEntityLifecycleService.scan(
                    level,
                    Villager.class,
                    auditArea,
                    villager -> probeId.equals(villager.getPersistentData().getString(VillageNpcService.PLACEMENT_TAG)));
            boolean survivorKept = afterDeferred.matches().size() == 1
                    && (hiddenHome.getUUID().equals(afterDeferred.matches().getFirst().entity().getUUID())
                    || outlierJoin.getUUID().equals(afterDeferred.matches().getFirst().entity().getUUID()));
            boolean duplicateRemoved = survivorKept
                    && (hiddenHome.getUUID().equals(afterDeferred.matches().getFirst().entity().getUUID())
                    ? outlierJoin.isRemoved() : hiddenHome.isRemoved());
            boolean ledgerKept = state.materializedPosition(probeId)
                    .map(savedPos -> afterDeferred.matches().size() == 1
                            && BlockPos.of(savedPos).distManhattan(afterDeferred.matches().getFirst().entity().blockPosition()) <= 16)
                    .orElse(false);
            delayedCheck.expect(outlierJoinAdded && hiddenHomeObserved && survivorKept && duplicateRemoved && ledgerKept,
                    "hidden正本がある固定NPCへ活動域外bodyがjoinしてもdeferred監査で1体へ収束する added=" + outlierJoinAdded
                            + " hidden=" + hiddenHomeObserved + " survivor=" + survivorKept
                            + " duplicateRemoved=" + duplicateRemoved + " count=" + afterDeferred.matches().size()
                            + " ledger=" + ledgerKept
                            + " saved=" + state.materializedPosition(probeId).map(BlockPos::of).map(BlockPos::toString).orElse("none")
                            + " survivor=" + (afterDeferred.matches().isEmpty() ? "none" : afterDeferred.matches().getFirst().entity().blockPosition().toString()));
            afterDeferred.matches().forEach(match -> match.entity().discard());
            outlierJoin.discard();
            hiddenHome.discard();
            state.clearPlacement(probeId);
            level.setChunkForced(net.minecraft.world.level.ChunkPos.getX(outlierChunkKey),
                    net.minecraft.world.level.ChunkPos.getZ(outlierChunkKey), outlierForcedBefore);
        });
    }

    /** hidden正本の外から同IDの獣がjoinしたとき、deferred監査が両位置を畳んで台帳を正本へ進めることを確認する。 */
    private static void verifyBeastJoinOverwriteLifecycle(VerificationChecker check, ServerLevel level) {
        String beastId = "understory:test/vs35/lifecycle_beast_hidden_probe";
        PlacementDefinition beast = UnderstoryContentManager.placements().get(ResourceLocation.parse(beastId));
        Position beastPos = ContentPlacementService.resolvePosition(beast).orElseThrow();
        BlockPos base = new BlockPos(beastPos.x(), beastPos.y() + 1, beastPos.z());
        ContentPlacementData state = ContentPlacementService.placementData(level.getServer());
        state.clearPlacement(beastId);
        scanLifecycleProbeBeasts(level, beastId, base).matches().forEach(match -> match.entity().discard());

        WaitingBeastEntity hiddenHome = createLifecycleProbeBeast(level, beastId, base, 0.0D);
        level.entityManager.addLegacyChunkEntities(java.util.stream.Stream.of(hiddenHome));
        processPendingEntityLoads(level);
        state.markMaterializedAt(beastId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION, hiddenHome.blockPosition().asLong());
        PersistentEntityLifecycleService.SearchArea auditArea = PersistentEntityLifecycleService.SearchArea.union(
                com.understory.moonlight.MoonlightEnvironmentService.searchAreaForBeast(base),
                com.understory.moonlight.MoonlightEnvironmentService.searchAreaForBeast(base.offset(80, 0, 0)));
        PersistentEntityLifecycleService.ScanResult<WaitingBeastEntity> beforeJoin = PersistentEntityLifecycleService.scan(
                level,
                WaitingBeastEntity.class,
                auditArea,
                entity -> beastId.equals(entity.placementId()));
        boolean hiddenHomeObserved = beforeJoin.matches().stream().anyMatch(match -> !match.visible());
        WaitingBeastEntity outlierJoin = createLifecycleProbeBeast(level, beastId, base, 80.0D);
        // 実際のjoinはentity-tickingなchunkから起きる。検証でもdeferred監査のanchorがparkせず、
        // join bodyがpendingへ滞留しないよう、join側chunkを明示的にtick対象へする。
        long outlierChunkKey = net.minecraft.world.level.ChunkPos.asLong(
                outlierJoin.blockPosition().getX() >> 4, outlierJoin.blockPosition().getZ() >> 4);
        boolean outlierForcedBefore = level.getForcedChunks().contains(outlierChunkKey);
        level.setChunkForced(outlierJoin.blockPosition().getX() >> 4, outlierJoin.blockPosition().getZ() >> 4, true);
        level.getChunkSource().getChunk(outlierJoin.blockPosition().getX() >> 4, outlierJoin.blockPosition().getZ() >> 4, true);
        boolean outlierJoinAdded = level.addFreshEntity(outlierJoin);
        processPendingEntityLoads(level);

        DELAYED_CHECKS.add((server, delayedCheck) -> {
            PersistentEntityLifecycleService.ScanResult<WaitingBeastEntity> afterDeferred = PersistentEntityLifecycleService.scan(
                    level,
                    WaitingBeastEntity.class,
                    auditArea,
                    entity -> beastId.equals(entity.placementId()));
            boolean survivorKept = afterDeferred.matches().size() == 1
                    && (hiddenHome.getUUID().equals(afterDeferred.matches().getFirst().entity().getUUID())
                    || outlierJoin.getUUID().equals(afterDeferred.matches().getFirst().entity().getUUID()));
            boolean duplicateRemoved = survivorKept
                    && (hiddenHome.getUUID().equals(afterDeferred.matches().getFirst().entity().getUUID())
                    ? outlierJoin.isRemoved() : hiddenHome.isRemoved());
            boolean ledgerKept = state.materializedPosition(beastId)
                    .map(savedPos -> afterDeferred.matches().size() == 1
                            && BlockPos.of(savedPos).distManhattan(afterDeferred.matches().getFirst().entity().blockPosition()) <= 16)
                    .orElse(false);
            delayedCheck.expect(outlierJoinAdded && hiddenHomeObserved && survivorKept && duplicateRemoved && ledgerKept,
                    "hidden正本がある獣へ活動域外bodyがjoinしてもdeferred監査で1体へ収束する added=" + outlierJoinAdded
                            + " hidden=" + hiddenHomeObserved + " survivor=" + survivorKept
                            + " duplicateRemoved=" + duplicateRemoved + " count=" + afterDeferred.matches().size()
                            + " ledger=" + ledgerKept
                            + " saved=" + state.materializedPosition(beastId).map(BlockPos::of).map(BlockPos::toString).orElse("none")
                            + " survivor=" + (afterDeferred.matches().isEmpty() ? "none" : afterDeferred.matches().getFirst().entity().blockPosition().toString()));
            afterDeferred.matches().forEach(match -> match.entity().discard());
            outlierJoin.discard();
            hiddenHome.discard();
            state.clearPlacement(beastId);
            level.setChunkForced(net.minecraft.world.level.ChunkPos.getX(outlierChunkKey),
                    net.minecraft.world.level.ChunkPos.getZ(outlierChunkKey), outlierForcedBefore);
        });
    }

    private static Villager createLifecycleProbeVillager(ServerLevel level, String placementId, Position pos, double xOffset) {
        Villager villager = new Villager(EntityType.VILLAGER, level);
        String role = "reef_resident_watch";
        villager.getPersistentData().putString(VillageNpcService.PLACEMENT_TAG, placementId);
        villager.getPersistentData().putString(VillageNpcService.ROLE_TAG, role);
        villager.addTag("understory_npc");
        villager.addTag("understory_npc_role_" + role);
        villager.addTag("understory_npc_place_" + placementId.replace(':', '_'));
        villager.setPos(pos.x() + 0.5D + xOffset, pos.y() + 1.0D, pos.z() + 0.5D);
        return villager;
    }

    private static PersistentEntityLifecycleService.ScanResult<Villager> scanLifecycleProbeVillagers(
            ServerLevel level, String placementId, Position pos) {
        return PersistentEntityLifecycleService.scan(
                level,
                Villager.class,
                VillageNpcService.searchAreaFor("reef_resident_watch", ContentPlacementService.blockPos(pos)),
                villager -> placementId.equals(villager.getPersistentData().getString(VillageNpcService.PLACEMENT_TAG)));
    }

    private static void verifyHiddenWaitingBeastLifecycle(VerificationChecker check, ServerLevel level) {
        String beastId = "understory:test/vs35/lifecycle_beast_hidden_probe";
        PlacementDefinition beast = UnderstoryContentManager.placements().get(ResourceLocation.parse(beastId));
        Position beastPos = ContentPlacementService.resolvePosition(beast).orElseThrow();
        BlockPos base = new BlockPos(beastPos.x(), beastPos.y() + 1, beastPos.z());
        ContentPlacementData state = ContentPlacementService.placementData(level.getServer());
        state.clearPlacement(beastId);
        scanLifecycleProbeBeasts(level, beastId, base).matches().forEach(match -> match.entity().discard());
        WaitingBeastEntity first = createLifecycleProbeBeast(level, beastId, base, 0.0D);
        WaitingBeastEntity second = createLifecycleProbeBeast(level, beastId, base, 1.0D);
        level.entityManager.addLegacyChunkEntities(java.util.stream.Stream.of(first, second));
        try {
            PersistentEntityLifecycleService.ScanResult<WaitingBeastEntity> before = scanLifecycleProbeBeasts(level, beastId, base);
            boolean hiddenObserved = before.matches().stream().anyMatch(match -> !match.visible());
            java.util.UUID preferredUuid = before.preferredEntity().map(WaitingBeastEntity::getUUID).orElse(null);
            double preferredX = before.preferredEntity().map(WaitingBeastEntity::getX).orElse(Double.NaN);
            boolean collapsed = com.understory.moonlight.MoonlightEnvironmentService.materializeBeast(level, beastId, beastPos, state);
            PersistentEntityLifecycleService.ScanResult<WaitingBeastEntity> after = scanLifecycleProbeBeasts(level, beastId, base);
            boolean sameBodyKept = after.matches().size() == 1
                    && preferredUuid != null
                    && preferredUuid.equals(after.matches().getFirst().entity().getUUID())
                    && after.matches().getFirst().entity().getX() == preferredX;
            check.expect(before.matches().size() == 2 && hiddenObserved && collapsed && after.matches().size() == 1
                            && sameBodyKept && state.isMaterialized(beastId),
                    "hidden entity sectionの重複した待ちぼうけの獣を配置IDで1体へ畳み身体位置を保つ before="
                            + before.matches().size() + " hidden=" + hiddenObserved
                            + " count=" + after.matches().size() + " sameBody=" + sameBodyKept);

            level.entityManager.addLegacyChunkEntities(java.util.stream.Stream.of(
                    createLifecycleProbeBeast(level, beastId, base, 1.5D)));
            int auditDiscarded = com.understory.moonlight.MoonlightEnvironmentService.dedupeLoadedWaitingBeasts(level);
            PersistentEntityLifecycleService.ScanResult<WaitingBeastEntity> afterAudit = scanLifecycleProbeBeasts(level, beastId, base);
            check.expect(auditDiscarded >= 1 && afterAudit.matches().size() == 1,
                    "joinが出ないhidden可視化経路でも定期監査が獣を1体へ畳む discarded=" + auditDiscarded
                            + " count=" + afterAudit.matches().size());

            String joinProbeId = "understory:test/vs35/lifecycle_beast_join_probe";
            PlacementDefinition joinProbe = UnderstoryContentManager.placements().get(ResourceLocation.parse(joinProbeId));
            Position joinProbePos = ContentPlacementService.resolvePosition(joinProbe).orElseThrow();
            BlockPos joinBase = new BlockPos(joinProbePos.x(), joinProbePos.y() + 1, joinProbePos.z());
            state.clearPlacement(joinProbeId);
            scanLifecycleProbeBeasts(level, joinProbeId, joinBase).matches().forEach(match -> match.entity().discard());
            WaitingBeastEntity visibleFirst = createLifecycleProbeBeast(level, joinProbeId, joinBase, 2.0D);
            boolean firstAdded = level.addFreshEntity(visibleFirst);
            WaitingBeastEntity duplicateJoin = createLifecycleProbeBeast(level, joinProbeId, joinBase, 3.0D);
            boolean duplicateAdded = level.addFreshEntity(duplicateJoin);
            PersistentEntityLifecycleService.ScanResult<WaitingBeastEntity> afterJoin =
                    scanLifecycleProbeBeasts(level, joinProbeId, joinBase);
            check.expect(firstAdded && !duplicateAdded && afterJoin.matches().size() == 1,
                    "visibleな待ちぼうけの獣がある配置IDの後出しjoinを止める first=" + firstAdded
                            + " added=" + duplicateAdded + " count=" + afterJoin.matches().size());
            WaitingBeastEntity farDuplicateJoin = createLifecycleProbeBeast(level, joinProbeId, joinBase, 80.0D);
            boolean farDuplicateAdded = level.addFreshEntity(farDuplicateJoin);
            check.expect(!farDuplicateAdded,
                    "固定巡回網の外に残った古い獣bodyもjoin時にvisible正本へ畳む added=" + farDuplicateAdded);
            if (farDuplicateAdded) {
                farDuplicateJoin.discard();
            }
            scanLifecycleProbeBeasts(level, joinProbeId, joinBase).matches().forEach(match -> match.entity().discard());

            // 旧セーブで巡回域外の身体が先にjoinした場合でも、last-seen位置を台帳へ残して
            // 後続materializeが新規生成ではなく同じ身体を採用することを確認する。
            state.clearPlacement(joinProbeId);
            WaitingBeastEntity outlierFirst = createLifecycleProbeBeast(level, joinProbeId, joinBase, 80.0D);
            boolean outlierAdded = level.addFreshEntity(outlierFirst);
            boolean outlierMaterialized = com.understory.moonlight.MoonlightEnvironmentService.materializeBeast(
                    level, joinProbeId, joinProbePos, state);
            PersistentEntityLifecycleService.SearchArea outlierAuditArea = PersistentEntityLifecycleService.SearchArea.union(
                    com.understory.moonlight.MoonlightEnvironmentService.searchAreaForBeast(joinBase),
                    com.understory.moonlight.MoonlightEnvironmentService.searchAreaForBeast(outlierFirst.blockPosition()));
            PersistentEntityLifecycleService.ScanResult<WaitingBeastEntity> afterOutlierMaterialize = PersistentEntityLifecycleService.scan(
                    level,
                    WaitingBeastEntity.class,
                    outlierAuditArea,
                    entity -> joinProbeId.equals(entity.placementId()));
            boolean outlierLedgerKept = state.materializedPosition(joinProbeId)
                    .map(savedPos -> BlockPos.of(savedPos).equals(outlierFirst.blockPosition()))
                    .orElse(false);
            check.expect(outlierAdded && outlierMaterialized && afterOutlierMaterialize.matches().size() == 1
                            && outlierFirst.getUUID().equals(afterOutlierMaterialize.matches().getFirst().entity().getUUID())
                            && outlierLedgerKept,
                    "巡回域外で先にjoinした古い獣bodyをlast-seen台帳から採用する added=" + outlierAdded
                            + " count=" + afterOutlierMaterialize.matches().size()
                            + " ledger=" + outlierLedgerKept);
            afterOutlierMaterialize.matches().forEach(match -> match.entity().discard());
            state.clearPlacement(joinProbeId);

            // 撃破はmissingではない。倒した獣が後続のchunk load/materializeで復活しないことを固定する。
            WaitingBeastEntity defeatedProbe = createLifecycleProbeBeast(level, joinProbeId, joinBase, 4.0D);
            boolean defeatedProbeAdded = level.addFreshEntity(defeatedProbe);
            boolean damageAccepted = defeatedProbe.hurt(level.damageSources().generic(), 100.0F);
            boolean defeatedRecorded = state.isDefeated(joinProbeId);
            // LivingEntityの死亡bodyは次tickまでentity sectionへ残る。復活判定だけを見るため、
            // 死亡記録の確認後は検証側で即時除去する。
            defeatedProbe.discard();
            boolean defeatedRematerialized = com.understory.moonlight.MoonlightEnvironmentService.materializeBeast(
                    level, joinProbeId, joinProbePos, state);
            PersistentEntityLifecycleService.ScanResult<WaitingBeastEntity> afterDefeat =
                    scanLifecycleProbeBeasts(level, joinProbeId, joinBase);
            check.expect(defeatedProbeAdded && damageAccepted && defeatedRecorded && !defeatedRematerialized
                            && afterDefeat.matches().isEmpty(),
                    "撃破した待ちぼうけの獣は欠損修復で復活させない added=" + defeatedProbeAdded
                            + " hurt=" + damageAccepted + " defeated=" + defeatedRecorded
                            + " rematerialized=" + defeatedRematerialized
                            + " count=" + afterDefeat.matches().size());
            state.clearPlacement(joinProbeId);
        } finally {
            scanLifecycleProbeBeasts(level, beastId, base).matches().forEach(match -> match.entity().discard());
            state.clearPlacement(beastId);
        }
    }

    /** addFreshEntity直後のentityを、通常1tick後と同じvisible/hidden section状態へ進める検証専用の helper。 */
    private static void processPendingEntityLoads(ServerLevel level) {
        try {
            java.lang.reflect.Method process = level.entityManager.getClass().getDeclaredMethod("processPendingLoads");
            process.setAccessible(true);
            process.invoke(level.entityManager);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("entity pending loadを検証用に進められない", e);
        }
    }

    private static WaitingBeastEntity createLifecycleProbeBeast(ServerLevel level, String placementId, BlockPos base, double xOffset) {
        WaitingBeastEntity beast = new WaitingBeastEntity(com.understory.foreign.UnderstoryEntities.WAITING_BEAST.get(), level);
        beast.configure(placementId, java.util.List.of(base));
        beast.setPos(base.getX() + 0.5D + xOffset, base.getY(), base.getZ() + 0.5D);
        return beast;
    }

    private static PersistentEntityLifecycleService.ScanResult<WaitingBeastEntity> scanLifecycleProbeBeasts(
            ServerLevel level, String placementId, BlockPos base) {
        return PersistentEntityLifecycleService.scan(
                level,
                WaitingBeastEntity.class,
                com.understory.moonlight.MoonlightEnvironmentService.searchAreaForBeast(base),
                entity -> placementId.equals(entity.placementId()));
    }

    private static SalvageObjectEntity createLifecycleProbeObject(
            ServerLevel level,
            String testObjectId,
            PlacementDefinition testObject,
            Position testPos,
            net.minecraft.world.item.ItemStack stack) {
        SalvageObjectEntity entity = new SalvageObjectEntity(
                com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), level);
        entity.configure(testObjectId, testObject.layer(), testObject.lorePageId(), testObject.targetUuid(), stack);
        entity.setPos(testPos.x() + 0.5D, testPos.y() + 1.0D, testPos.z() + 0.5D);
        return entity;
    }

    private static boolean isRestartSecondRun() {
        return "restart".equals(System.getProperty("understory.restartRegressionPhase", ""))
                || "verify".equals(System.getProperty("understory.restartRegressionPhase", ""));
    }

    private static List<SalvageObjectEntity> salvageObjectsInEntitySections(ServerLevel level, Position center, String placementId) {
        return scanSalvageObjectsInEntitySections(level, center, placementId).matches().stream()
                .map(PersistentEntityLifecycleService.EntityMatch::entity)
                .toList();
    }

    private static PersistentEntityLifecycleService.ScanResult<SalvageObjectEntity> scanSalvageObjectsInEntitySections(
            ServerLevel level, Position center, String placementId) {
        return PersistentEntityLifecycleService.scan(
                level,
                SalvageObjectEntity.class,
                PersistentEntityLifecycleService.SearchArea.aroundBlock(ContentPlacementService.blockPos(center), 2),
                entity -> placementId.equals(entity.placementId()));
    }

    private static void verifyDailyLifeAndSafety(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        for (Map.Entry<String, List<String>> roleRoute : VillageDailyLifeService.roleRoutes().entrySet()) {
            List<String> route = roleRoute.getValue();
            if (com.understory.village.LighthouseKeeperService.ROLE.equals(roleRoute.getKey())
                    && !com.understory.village.LighthouseKeeperService.openingCeremonyDone(server)) {
                // 手紙屋は開放前に入口を仮留めしている。開放後巡回の静的routeを未開放世界へ
                // そのまま要求すると進行ゲートを壊すため、ここでは飛ばし、開放後の経路はVS-57で検証する。
                continue;
            }
            for (int i = 0; i < route.size(); i++) {
                String fromName = route.get(i);
                String toName = route.get((i + 1) % route.size());
                BlockPos fromAnchor = anchorPos(fromName);
                BlockPos toAnchor = anchorPos(toName);
                List<BlockPos> routePath = VillageDailyLifeService.findPath(level,
                        VillageDailyLifeService.interactionPos(fromName, fromAnchor),
                        VillageDailyLifeService.interactionPos(toName, toAnchor));
                check.expect(!routePath.isEmpty(),
                        "巡回網が全施設間で切れない role=" + roleRoute.getKey() + " " + fromName + "->" + toName
                                + " nodes=" + routePath.size());
            }
        }
        // 小屋系施設（halfZ=2・南向きドア）の巡回立ち位置は南ドアの屋外にある。
        // 屋内中央へ戻ると村人が壁と屋根の影へ入り、村の通りから見えなくなる（Issue #601）。
        for (String hutAnchor : List.of("village_archive_plot", "village_newspaper_plot", "village_visitor_plot",
                "village_resident_home_plot", "village_forge_plot")) {
            BlockPos hutStand = VillageDailyLifeService.interactionPos(hutAnchor, anchorPos(hutAnchor));
            check.expect(hutStand.getZ() - anchorPos(hutAnchor).getZ() >= 4,
                    "小屋系施設の巡回立ち位置は南ドア屋外にある " + hutAnchor + " zdiff="
                            + (hutStand.getZ() - anchorPos(hutAnchor).getZ()));
        }
        // 到着判定の水平0.8余裕で目標手前に止まった村人も、手入れ開始時に立ち位置中心へ揃う。
        // 屋内から近づく訪問客がドア開口の内側へ残る型を防ぐ修正の行動fixture（Issue #601 Devin Review指摘）。
        List<Villager> scrapChildren = level.getEntitiesOfClass(Villager.class, VillageDailyLifeService.villageBox(),
                villager -> "scrap_child".equals(VillageNpcService.roleOf(villager)));
        check.expect(!scrapChildren.isEmpty(), "拾い子が巡回fixtureの検証時点で存在する");
        if (!scrapChildren.isEmpty()) {
            Villager scrapChild = scrapChildren.getFirst();
            BlockPos archiveStand = VillageDailyLifeService.interactionPos("village_archive_plot", anchorPos("village_archive_plot"));
            double centerX = archiveStand.getX() + 0.5D;
            double centerZ = archiveStand.getZ() + 0.5D;
            scrapChild.getPersistentData().putInt("understory_daily_index", 0);
            scrapChild.getPersistentData().remove("understory_daily_until");
            scrapChild.getPersistentData().putBoolean("understory_daily_operated", false);
            // 屋内からの接近を再現——中心手前0.7へ止まった状態（到着余裕0.8の内側）へ置く。
            scrapChild.setPos(centerX, archiveStand.getY(), centerZ - 0.7D);
            VillageDailyLifeService.tickVillage(server, level, level.getGameTime());
            double snappedDx = scrapChild.getX() - centerX;
            double snappedDz = scrapChild.getZ() - centerZ;
            check.expect(snappedDx * snappedDx + snappedDz * snappedDz < 0.01D,
                    "手入れ開始時に村人が立ち位置中心へ揃う dx=" + snappedDx + " dz=" + snappedDz);
        }
        List<Villager> elders = level.getEntitiesOfClass(Villager.class, VillageDailyLifeService.villageBox(),
                villager -> "village_elder".equals(VillageNpcService.roleOf(villager)));
        PersistentEntityLifecycleService.ScanResult<Villager> elderSectionScan = PersistentEntityLifecycleService.scan(
                level,
                Villager.class,
                VillageNpcService.searchAreaFor("village_elder", BlockPos.ZERO),
                villager -> "village_elder".equals(VillageNpcService.roleOf(villager)));
        check.expect(elders.size() == 1 && elderSectionScan.matches().size() == 1 && elderSectionScan.sectionsLoaded(),
                "村役割NPCの日常巡回対象がhiddenまで含めて重複なく存在する visible=" + elders.size()
                + " sections=" + elderSectionScan.matches().size()
                + " hidden=" + elderSectionScan.matches().stream().filter(match -> !match.visible()).count()
                + " loaded=" + elderSectionScan.sectionsLoaded());
        if (!elders.isEmpty()) {
            Villager elder = elders.getFirst();
            BlockPos patrolStop = anchorPos("village_listening_plot");
            elder.teleportTo(patrolStop.getX() + 0.5D, patrolStop.getY() + 1.0D, patrolStop.getZ() + 0.5D);
            PlacementDefinition elderPlacement = UnderstoryContentManager.placements().get(ResourceLocation.parse("understory:chapter01/village/village_elder"));
            Position elderPost = ContentPlacementService.resolvePosition(elderPlacement).orElseThrow();
            ContentPlacementService.materialize(level, "understory:chapter01/village/village_elder", elderPlacement, elderPost);
            int eldersAfterRematerialize = level.getEntitiesOfClass(Villager.class, VillageDailyLifeService.villageBox(),
                    villager -> "village_elder".equals(VillageNpcService.roleOf(villager))).size();
            check.expect(eldersAfterRematerialize == 1,
                    "巡回中の住人を初期post検索へ戻さず再実体化しても重複しない count=" + eldersAfterRematerialize);
            double patrolCenterX = patrolStop.getX() + 0.5D;
            double patrolCenterZ = patrolStop.getZ() + 0.5D;
            double bodyDrift = Math.hypot(elder.getX() - patrolCenterX, elder.getZ() - patrolCenterZ);
            double postDistance = Math.hypot(patrolStop.getX() - elderPost.x(), patrolStop.getZ() - elderPost.z());
            check.expect(bodyDrift < 0.1D && postDistance > 5.0D,
                    "巡回中の住人の身体位置を初期postへ戻さない drift=" + format(bodyDrift)
                            + " postDistance=" + format(postDistance));
            Villager duplicateJoin = new Villager(EntityType.VILLAGER, level);
            duplicateJoin.getPersistentData().putString(VillageNpcService.PLACEMENT_TAG, "understory:vs22_village_elder");
            duplicateJoin.getPersistentData().putString(VillageNpcService.ROLE_TAG, "village_elder");
            duplicateJoin.addTag("understory_npc");
            duplicateJoin.addTag("understory_npc_role_village_elder");
            duplicateJoin.addTag("understory_npc_place_understory_vs22_village_elder");
            duplicateJoin.setPos(elder.position());
            boolean duplicateJoinAdded = level.addFreshEntity(duplicateJoin);
            int eldersAfterDuplicateJoin = level.getEntitiesOfClass(Villager.class, VillageDailyLifeService.villageBox(),
                    villager -> "village_elder".equals(VillageNpcService.roleOf(villager))).size();
            check.expect(eldersAfterDuplicateJoin == 1,
                    "チャンク再読込相当の同配置NPC joinも1体へ畳む added=" + duplicateJoinAdded
                            + " count=" + eldersAfterDuplicateJoin);
            Villager farDuplicateJoin = new Villager(EntityType.VILLAGER, level);
            farDuplicateJoin.getPersistentData().putString(VillageNpcService.PLACEMENT_TAG, "understory:vs22_village_elder");
            farDuplicateJoin.getPersistentData().putString(VillageNpcService.ROLE_TAG, "village_elder");
            farDuplicateJoin.addTag("understory_npc");
            farDuplicateJoin.addTag("understory_npc_role_village_elder");
            farDuplicateJoin.addTag("understory_npc_place_understory_vs22_village_elder");
            farDuplicateJoin.setPos(elder.getX() + 80.0D, elder.getY(), elder.getZ());
            boolean farDuplicateAdded = level.addFreshEntity(farDuplicateJoin);
            check.expect(!farDuplicateAdded,
                    "配置活動域の外に残った古いNPC bodyもjoin時にvisible正本へ畳む added=" + farDuplicateAdded);
            if (farDuplicateAdded) {
                farDuplicateJoin.discard();
            }
            elder = level.getEntitiesOfClass(Villager.class, VillageDailyLifeService.villageBox(),
                    villager -> "village_elder".equals(VillageNpcService.roleOf(villager))).getFirst();
            // S2-06実機で観測された、農園側の低い地形へ寄ったまま進めなくなる開始位置をそのまま再生する。
            elder.teleportTo(-89.49546450344238D, 64.99999954373743D, 28.30000001192093D);
            BlockPos target = anchorPos("village_listening_plot");
            elder.getPersistentData().remove("understory_daily_until");
            elder.getPersistentData().putInt("understory_daily_index", 0);
            Villager child = level.getEntitiesOfClass(Villager.class, VillageDailyLifeService.villageBox(),
                    villager -> "scrap_child".equals(VillageNpcService.roleOf(villager))).stream().findFirst().orElse(null);
            double childStartX = 0.0D;
            double childStartZ = 0.0D;
            if (child != null) {
                // 図鑑部屋の外壁へ押し付けられた実機停滞位置も同時に再生する。
                child.teleportTo(-86.69999998807907D, 67.0D, 0.5218295005144069D);
                child.getPersistentData().remove("understory_daily_until");
                child.getPersistentData().putInt("understory_daily_index", 0);
                childStartX = child.getX();
                childStartZ = child.getZ();
            }
            double startX = elder.getX();
            double startZ = elder.getZ();
            int before = VillageOperationData.get(server).count("listening_place");
            int childArchiveBefore = VillageOperationData.get(server).count("archive");
            long base = level.getGameTime() + 1_000L;
            boolean listeningOperated = false;
            String facilityWhenListeningOperated = null;
            for (int i = 0; i < 450; i++) {
                VillageDailyLifeService.tickVillage(server, level, base + i);
                if (!listeningOperated && VillageOperationData.get(server).count("listening_place") > before) {
                    listeningOperated = true;
                    facilityWhenListeningOperated = VillageOperationData.get(server).lastFacility();
                }
            }
            java.util.List<BlockPos> pathToListening = VillageDailyLifeService.findPath(
                    level, elder.blockPosition(), target.offset(1, 1, 0));
            check.expect(!pathToListening.isEmpty(),
                    "村の歩行芯探索が最初の巡回先へ経路を引ける nodes=" + pathToListening.size());
            java.util.List<BlockPos> archiveWallPath = VillageDailyLifeService.findPath(
                    level, new BlockPos(-86, 67, 0), target.offset(1, 1, 0));
            check.expect(!archiveWallPath.isEmpty(),
                    "図鑑部屋の外壁へ寄った位置からでも巡回経路を引ける nodes=" + archiveWallPath.size());
            java.util.List<BlockPos> archiveEntryPath = VillageDailyLifeService.findPath(
                    level, new BlockPos(-87, 67, 0), anchorPos("village_archive_plot").offset(0, 1, 1));
            check.expect(!archiveEntryPath.isEmpty(),
                    "図鑑部屋の入口が看板で塞がれず内部の巡回位置へ届く nodes=" + archiveEntryPath.size());
            java.util.List<BlockPos> lowerFarmPath = VillageDailyLifeService.findPath(
                    level, new BlockPos(-89, 64, 28), target.offset(1, 1, 0));
            check.expect(!lowerFarmPath.isEmpty(),
                    "農園側の低い地形からでも聞き役の場へ巡回経路を引ける nodes=" + lowerFarmPath.size());
            double moved = Math.hypot(elder.getX() - startX, elder.getZ() - startZ);
            check.expect(moved > 2.0D || elder.position().distanceToSqr(target.getX() + 0.5D, elder.getY(), target.getZ() + 0.5D) < 4.0D,
                    "住人が施設間を自力で移動する moved=" + format(moved));
            check.expect(listeningOperated && "listening_place".equals(facilityWhenListeningOperated),
                    "施設へ着いた住人が手入れ動作を行い村運用台帳へ残る");
            if (child != null) {
                double childMoved = Math.hypot(child.getX() - childStartX, child.getZ() - childStartZ);
                check.expect(childMoved > 0.8D,
                        "外壁へ寄った拾い子も巡回を再開できる moved=" + format(childMoved));
                check.expect(VillageOperationData.get(server).count("archive") > childArchiveBefore,
                        "拾い子が図鑑部屋へ入って手入れ動作まで到達できる");
            }
        }

        Zombie zombie = new Zombie(EntityType.ZOMBIE, level);
        BlockPos center = anchorPos("village_center");
        zombie.setPos(center.getX() + 0.5D, center.getY() + 1.0D, center.getZ() + 0.5D);
        boolean added = level.addFreshEntity(zombie);
        boolean suppressed = !added || zombie.isRemoved();
        if (!suppressed) {
            VillageDailyLifeService.enforceVillageSafety(level);
            suppressed = zombie.isRemoved();
        }
        check.expect(suppressed, "村区画では敵性モブの出現が0件へ抑止される");
    }

    private static void verifyLegacyFarmMigration(VerificationChecker check, MinecraftServer server) {
        ChapterProgressData progress = ChapterProgressData.get(server);
        ChapterProgressData.ChapterRecord record = progress.chapter(ChapterProgressData.CHAPTER01_CANONICAL);
        boolean oldWorldEffects = record.worldEffectsApplied;
        net.minecraft.nbt.CompoundTag oldFarmState = record.effectState("farm_full");
        String oldEnding = record.ending;
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level != null) {
            // schema v1当時の平らな骨格農園を再現する。自然地形のままでは非破壊移行の判定面を作れない。
            BlockPos legacyCenter = new BlockPos(-89, 64, 33);
            level.getChunk(legacyCenter.getX() >> 4, legacyCenter.getZ() >> 4);
            for (int x = legacyCenter.getX() - 5; x <= legacyCenter.getX() + 5; x++) {
                for (int z = legacyCenter.getZ() - 4; z <= legacyCenter.getZ() + 4; z++) {
                    level.setBlock(new BlockPos(x, legacyCenter.getY(), z), Blocks.GRASS_BLOCK.defaultBlockState(), 3);
                    level.setBlock(new BlockPos(x, legacyCenter.getY() + 1, z), Blocks.AIR.defaultBlockState(), 3);
                    boolean edge = x == legacyCenter.getX() - 5 || x == legacyCenter.getX() + 5
                            || z == legacyCenter.getZ() - 4 || z == legacyCenter.getZ() + 4;
                    boolean gate = z == legacyCenter.getZ() - 4 && x == legacyCenter.getX();
                    if (edge && !gate) {
                        level.setBlock(new BlockPos(x, legacyCenter.getY() + 1, z), Blocks.OAK_FENCE.defaultBlockState(), 3);
                    }
                }
            }
        }
        record.worldEffectsApplied = true;
        record.setEffectFlag("farm_full", "built", true);
        record.setEffectInt("farm_full", "farm_schema_version", 1);
        record.ending = ChapterProgressData.ENDING_FULL_MOON;
        var chapter = UnderstoryContentManager.chapter(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(
                com.understory.TheUnderstory.MODID, ChapterProgressData.CHAPTER01_CANONICAL));
        com.understory.chapter.effect.EndingEffectService.maintainChapter(server, chapter, record);
        check.expect(record.effectInt("farm_full", "farm_schema_version") == 2,
                "farmBuilt済み既存ワールドでもeffect保守passのschema移行が走る");
        if (level != null) {
            BlockPos center = new BlockPos(-89, 64, 33);
            int smallItems = 0;
            for (BlockPos pos : List.of(center.offset(3, 1, 3), center.offset(4, 1, 3), center.offset(-4, 1, 3))) {
                var state = level.getBlockState(pos);
                if (state.is(Blocks.COMPOSTER) || state.is(Blocks.BARREL) || state.is(Blocks.CHEST)) {
                    smallItems++;
                }
            }
            int crops = 0;
            for (int x = center.getX() - 3; x <= center.getX() + 3; x++) {
                for (int z : new int[]{center.getZ() - 1, center.getZ() + 1}) {
                    if (level.getBlockState(new BlockPos(x, center.getY() + 1, z))
                            .is(com.understory.block.UnderstoryBlocks.FULL_MOON_CROP.get())) {
                        crops++;
                    }
                }
            }
            check.expect(smallItems >= 2 && crops >= 10 && level.getBlockState(center.offset(4, 2, -3)).is(Blocks.LANTERN),
                    "旧農園を壊さず灯り・小物・空きの作物列が移行補完される items=" + smallItems + " crops=" + crops);
        }
        record.worldEffectsApplied = oldWorldEffects;
        record.setEffectState("farm_full", oldFarmState);
        record.ending = oldEnding;
        progress.markDirty();
    }

    private static void verifyModularFarm(VerificationChecker check, ServerLevel level) {
        BlockPos center = new BlockPos(-35, 65, 65);
        level.getChunkSource().getChunk(center.getX() >> 4, center.getZ() >> 4, true);
        List<?> unresolved = ModularStructureAssembler.placeCentered(
                level,
                center,
                ResourceLocation.parse("understory:village/farm_core"),
                (target, direction, depth) -> switch (target) {
                    case "understory:farm_row" -> ResourceLocation.parse("understory:village/farm_row_fullmoon");
                    case "understory:farm_storage" -> ResourceLocation.parse("understory:village/farm_storage");
                    default -> null;
                },
                1);
        check.expect(unresolved.isEmpty(), "農園のjigsaw接続が東西作物列と北物置へ解決される");
        AABB box = new AABB(center).inflate(10.0D, 5.0D, 10.0D);
        int crops = 0;
        int jigsaws = 0;
        int storage = 0;
        int connectorPaths = 0;
        for (BlockPos pos : BlockPos.betweenClosed(
                BlockPos.containing(box.minX, box.minY, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            var state = level.getBlockState(pos);
            if (state.is(com.understory.block.UnderstoryBlocks.FULL_MOON_CROP.get())) {
                crops++;
            }
            if (state.is(Blocks.JIGSAW)) {
                jigsaws++;
            }
            if (state.is(Blocks.BARREL) || state.is(Blocks.COMPOSTER) || state.is(Blocks.CHEST)) {
                storage++;
            }
            if (state.isAir() && pos.getY() == center.getY() + 1
                        && (Math.abs(pos.getX() - center.getX()) == 3 || pos.getZ() - center.getZ() == -3)
                        && Math.abs(pos.getX() - center.getX()) + Math.abs(pos.getZ() - center.getZ()) <= 4) {
                connectorPaths++;
            }
        }
        check.expect(crops >= 8, "結末差分を持つ作物モジュールが両側へ展開される");
        check.expect(jigsaws == 0 && connectorPaths >= 3, "接続点は量産後にフェンスのない歩行可能な状態へ確定する");
        check.expect(storage >= 3, "農園物置に堆肥・収納・道具の生活感がある");
    }

    private static void verifyEdgeRuins(VerificationChecker check, ServerLevel level) {
        check.expect(java.util.Set.of(
                        EdgeRuinTemplateBuilder.profileFor(0),
                        EdgeRuinTemplateBuilder.profileFor(1),
                        EdgeRuinTemplateBuilder.profileFor(2)).size() == 3,
                "縁の地の固定遺構に風化・欠損・散乱の3系統がある");
        BlockPos center = new BlockPos(-42, 65, 70);
        EdgeRuinTemplateBuilder.place(level, center, 1);
        int oldStone = countNear(level, center, Blocks.MOSSY_STONE_BRICKS, 4)
                + countNear(level, center, Blocks.CRACKED_STONE_BRICKS, 4)
                + countNear(level, center, Blocks.MOSSY_COBBLESTONE, 4);
        check.expect(oldStone >= 2, "遺構パーツがNBT量産され劣化processorを通る");
    }

    private static void verifyForeignStagingAndPerformance(VerificationChecker check, MinecraftServer server) {
        var biomeModifiers = server.registryAccess().registryOrThrow(net.neoforged.neoforge.registries.NeoForgeRegistries.Keys.BIOME_MODIFIERS);
        ResourceLocation modifierId = ResourceLocation.fromNamespaceAndPath("understory", "foreign_object");
        check.expect(biomeModifiers.containsKey(modifierId),
                "biome modifier登録がdatapack registryへ読み込まれる entries=" + biomeModifiers.keySet().stream()
                        .filter(key -> "understory".equals(key.getNamespace())).map(Object::toString).toList());
        BlockPos plannedForeign = ForeignChunkService.plannedSharedForeignPlanarPosition(server);
        if (biomeModifiers.get(modifierId) instanceof net.neoforged.neoforge.common.world.BiomeModifiers.AddFeaturesBiomeModifier addFeatures) {
            var targetBiome = server.overworld().getBiome(plannedForeign);
            check.expect(addFeatures.biomes().contains(targetBiome),
                    "正式worldgen featureが対象chunkのbiomeへ適用される biome=" + targetBiome.unwrapKey().map(Object::toString).orElse("unknown")
                            + " biomes=" + addFeatures.biomes().size() + " features=" + addFeatures.features().size());
        }
        ForeignWorldData data = ForeignChunkService.data(server);
        boolean restartSecondRun = isRestartSecondRun();
        Optional<ForeignWorldData.ForeignSite> persistedSite = data.site("foreign_shared_spawn");
        long featureEvaluationsBefore = com.understory.worldgen.feature.ForeignObjectFeature.targetEvaluationsForVerification();
        server.overworld().getChunk(plannedForeign.getX() >> 4, plannedForeign.getZ() >> 4);
        long featureEvaluationsAfter = com.understory.worldgen.feature.ForeignObjectFeature.targetEvaluationsForVerification();
        if (restartSecondRun) {
            check.expect(persistedSite.isPresent()
                            && persistedSite.orElseThrow().isWorldgenComplete()
                            && persistedSite.orElseThrow().overlayBlocks.size() >= 30,
                    "再起動後は完了済みの共有異物worldgen台帳が残る");
        } else {
            check.expect(featureEvaluationsBefore > 0 || featureEvaluationsAfter > featureEvaluationsBefore,
                    "共有異物の正式worldgen featureが目標chunkまで評価される");
        }
        ForeignChunkService.processQueuedWorldgenSeeds(server);
        check.expect(data.site("foreign_shared_spawn").isPresent(),
                "正式worldgen評価から共有異物サイトがserver tick側へ種付けされる");
        ForeignWorldData.ForeignSite site = data.site("foreign_shared_spawn").orElseThrow();
        if (!restartSecondRun) {
            check.expect(ForeignWorldData.GENERATION_WORLDGEN_STAGED.equals(site.generationMode),
                    "共有異物は正式worldgen契機と同じシーダーで段階生成へ入る");
        }
        List<Long> nanos = new ArrayList<>();
        for (int i = 0; i < 220 && !site.isWorldgenComplete(); i++) {
            nanos.add(ForeignChunkService.processWorldgenStaging(server));
        }
        double p95 = p95(nanos.stream().mapToDouble(v -> v / 1_000_000.0D).boxed().toList());
        double worst = nanos.stream().mapToDouble(v -> v / 1_000_000.0D).max().orElse(999.0D);
        check.expect(site.isWorldgenComplete() && site.overlayBlocks.size() >= 30,
                "共有異物の地表捕捉が段階ジョブで完了する");
        if (!restartSecondRun) {
            check.expect(p95 <= 50.0D,
                    "共有異物の段階生成負荷 p95 が50ms以内 p95=" + format(p95) + "ms worst=" + format(worst) + "ms");
        }
    }

    private static void verifyVillageTickPerformance(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        List<Double> millis = new ArrayList<>();
        long base = level.getGameTime() + 5_000L;
        for (int i = 0; i < 50; i++) {
            long start = System.nanoTime();
            VillageDailyLifeService.tickVillage(server, level, base + i);
            millis.add((System.nanoTime() - start) / 1_000_000.0D);
        }
        double p95 = p95(millis);
        double worst = millis.stream().mapToDouble(Double::doubleValue).max().orElse(999.0D);
        check.expect(p95 <= 50.0D,
                "村日常tick負荷 p95 が50ms以内 p95=" + format(p95) + "ms worst=" + format(worst) + "ms");
    }

    private static int countNear(ServerLevel level, BlockPos center, Block block, int radius) {
        int count = 0;
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-radius, -2, -radius), center.offset(radius, 5, radius))) {
            if (level.getBlockState(pos).is(block)) {
                count++;
            }
        }
        return count;
    }

    private static BlockPos anchorPos(String name) {
        ReefLayoutDefinition layout = UnderstoryContentManager.reefLayout(ResourceLocation.parse("understory:drift_beach"));
        LayoutAnchor anchor = layout.anchor(name);
        Position position = anchor.position();
        return new BlockPos(position.x(), position.y(), position.z());
    }

    private static double p95(List<Double> values) {
        if (values.isEmpty()) {
            return 999.0D;
        }
        List<Double> sorted = new ArrayList<>(values);
        sorted.sort(Double::compareTo);
        return sorted.get(Math.min(sorted.size() - 1, (int) Math.ceil(sorted.size() * 0.95D) - 1));
    }

    private static String format(double value) {
        return String.format(java.util.Locale.ROOT, "%.2f", value);
    }
}
