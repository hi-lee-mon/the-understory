package com.understory.verify;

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
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectEntity;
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

    private Vs35StructureVillageVerification() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs35verify", "false"))) {
            return;
        }
        if (!tickStarted) {
            if (event.getServer().getTickCount() < 40) {
                return;
            }
            tickStarted = true;
            finishAt = event.getServer().getTickCount() + 20;
            runVerification(event.getServer());
            return;
        }
        if (pendingCheck != null && event.getServer().getTickCount() >= finishAt) {
            finishVerification(event.getServer());
        }
    }

    private static void runVerification(MinecraftServer server) {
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
                                        && state.isMaterialized(restartHiddenObjectId)
                                        && copies.size() == 1,
                                "再起動後のhidden chunk実体が遅延読込後も重複なく1件へ畳まれる count=" + copies.size());
                    } finally {
                        level.setChunkForced(restartHiddenObjectPos.x() >> 4, restartHiddenObjectPos.z() >> 4, restartHiddenForcedBefore);
                    }
                }
            }
        } catch (Exception e) {
            check.expect(false, "再起動後の遅延確認で例外が発生しない");
            TheUnderstory.LOGGER.error("[S2-06] delayed verification exception", e);
        }
        check.finish("vs35");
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
            if (!path.startsWith("vs22_village_") && !path.startsWith("s206_village_")) {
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
        String archiveId = "understory:vs22_village_archive";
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
            if (!entry.getKey().getPath().startsWith("s206_village_")) {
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
        check.expect(signs == 5, "村の環境物語は長文説明でなく短い看板5件として置かれる missing=" + missingSigns);

        String archiveNoteId = "understory:s206_village_archive_note";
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

        String hiddenObjectId = "understory:vs23_letter_scrap_entrance_2";
        PlacementDefinition hiddenObject = UnderstoryContentManager.placements().get(ResourceLocation.parse(hiddenObjectId));
        Position hiddenObjectPos = ContentPlacementService.resolvePosition(hiddenObject).orElseThrow();
        if (isRestartSecondRun()) {
            // 再起動直後は保存実体がentity sectionへ乗っていない。先に冪等化だけ行い、
            // その後の自然なchunk読み込み相当で保存実体が1件だけ復帰することを20tick後に確認する。
            restartHiddenObjectId = hiddenObjectId;
            restartHiddenObjectPos = hiddenObjectPos;
            restartHiddenFirst = ContentPlacementService.materialize(level, hiddenObjectId, hiddenObject, hiddenObjectPos);
            restartHiddenSecond = ContentPlacementService.materialize(level, hiddenObjectId, hiddenObject, hiddenObjectPos);
            restartHiddenForcedBefore = level.getForcedChunks().contains(net.minecraft.world.level.ChunkPos.asLong(
                    hiddenObjectPos.x() >> 4, hiddenObjectPos.z() >> 4));
            level.setChunkForced(hiddenObjectPos.x() >> 4, hiddenObjectPos.z() >> 4, true);
            level.getChunk(hiddenObjectPos.x() >> 4, hiddenObjectPos.z() >> 4);
            return;
        }
        level.getChunk(hiddenObjectPos.x() >> 4, hiddenObjectPos.z() >> 4);
        boolean hiddenFirst = ContentPlacementService.materialize(level, hiddenObjectId, hiddenObject, hiddenObjectPos);
        List<SalvageObjectEntity> initialHiddenCopies = salvageObjectsInEntitySections(level, hiddenObjectPos, hiddenObjectId);
        boolean duplicateAdded = false;
        if (!initialHiddenCopies.isEmpty()) {
            SalvageObjectEntity original = initialHiddenCopies.getFirst();
            var lorePage = hiddenObject.lorePageId()
                    .map(ResourceLocation::parse)
                    .map(UnderstoryContentManager::lorePage)
                    .orElse(null);
            SalvageObjectEntity duplicate = new SalvageObjectEntity(
                    com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), level);
            duplicate.configure(hiddenObjectId, hiddenObject.layer(), hiddenObject.lorePageId(), hiddenObject.targetUuid(),
                    com.understory.salvage.SalvageObjectFactory.createStack(hiddenObjectId, hiddenObject, lorePage));
            duplicate.setPos(original.getX(), original.getY(), original.getZ());
            duplicateAdded = level.addFreshEntity(duplicate);
        }
        boolean hiddenSecond = ContentPlacementService.materialize(level, hiddenObjectId, hiddenObject, hiddenObjectPos);
        List<SalvageObjectEntity> hiddenCopies = salvageObjectsInEntitySections(level, hiddenObjectPos, hiddenObjectId);
        boolean hiddenSectionObserved = hiddenCopies.stream().anyMatch(entity -> {
            long chunkKey = net.minecraft.world.level.ChunkPos.asLong(
                    entity.blockPosition().getX() >> 4, entity.blockPosition().getZ() >> 4);
            return level.entityManager.sectionStorage.getExistingSectionsInChunk(chunkKey)
                    .anyMatch(section -> !section.getStatus().isAccessible());
        });
        check.expect(hiddenFirst && duplicateAdded && hiddenSecond && hiddenCopies.size() == 1 && hiddenSectionObserved,
                "hidden chunk内の拾得表示も二重実体化せず1体へ畳む first=" + hiddenFirst
                        + " duplicateAdded=" + duplicateAdded + " second=" + hiddenSecond
                        + " count=" + hiddenCopies.size() + " hidden=" + hiddenSectionObserved);
    }

    private static boolean isRestartSecondRun() {
        return "restart".equals(System.getProperty("understory.restartRegressionPhase", ""))
                || "verify".equals(System.getProperty("understory.restartRegressionPhase", ""));
    }

    private static List<SalvageObjectEntity> salvageObjectsInEntitySections(ServerLevel level, Position center, String placementId) {
        List<SalvageObjectEntity> matches = new ArrayList<>();
        int centerChunkX = center.x() >> 4;
        int centerChunkZ = center.z() >> 4;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                long chunkKey = net.minecraft.world.level.ChunkPos.asLong(centerChunkX + dx, centerChunkZ + dz);
                level.entityManager.sectionStorage.getExistingSectionsInChunk(chunkKey).forEach(section ->
                        section.getEntities()
                                .filter(SalvageObjectEntity.class::isInstance)
                                .map(SalvageObjectEntity.class::cast)
                                .filter(entity -> placementId.equals(entity.placementId()))
                                .forEach(matches::add));
            }
        }
        return matches;
    }

    private static void verifyDailyLifeAndSafety(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        for (Map.Entry<String, List<String>> roleRoute : VillageDailyLifeService.roleRoutes().entrySet()) {
            List<String> route = roleRoute.getValue();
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
        List<Villager> elders = level.getEntitiesOfClass(Villager.class, VillageDailyLifeService.villageBox(),
                villager -> "village_elder".equals(VillageNpcService.roleOf(villager)));
        check.expect(elders.size() == 1, "村役割NPCの日常巡回対象が重複なく存在する");
        if (!elders.isEmpty()) {
            Villager elder = elders.getFirst();
            BlockPos archive = anchorPos("village_archive_plot");
            elder.teleportTo(archive.getX() + 0.5D, archive.getY() + 1.0D, archive.getZ() + 0.5D);
            PlacementDefinition elderPlacement = UnderstoryContentManager.placements().get(ResourceLocation.parse("understory:vs22_village_elder"));
            ContentPlacementService.materialize(level, "understory:vs22_village_elder", elderPlacement,
                    ContentPlacementService.resolvePosition(elderPlacement).orElseThrow());
            int eldersAfterRematerialize = level.getEntitiesOfClass(Villager.class, VillageDailyLifeService.villageBox(),
                    villager -> "village_elder".equals(VillageNpcService.roleOf(villager))).size();
            check.expect(eldersAfterRematerialize == 1,
                    "巡回中の住人を初期post検索へ戻さず再実体化しても重複しない count=" + eldersAfterRematerialize);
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
        ChapterProgressData.ChapterRecord record = progress.chapter(ChapterEndingService.CHAPTER01);
        boolean oldWorldEffects = record.worldEffectsApplied;
        boolean oldFarmBuilt = record.farmBuilt;
        int oldSchema = record.farmSchemaVersion;
        ChapterProgressData.EndingChoice oldEnding = record.ending;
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
        record.farmBuilt = true;
        record.farmSchemaVersion = 1;
        record.ending = ChapterProgressData.EndingChoice.FULL_MOON;
        boolean migrated = ChapterEndingService.ensureLegacyFarmMigrated(server);
        check.expect(migrated && record.farmSchemaVersion == 2,
                "farmBuilt済み既存ワールドでもserver tick側のschema移行が走る");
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
        record.farmBuilt = oldFarmBuilt;
        record.farmSchemaVersion = oldSchema;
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
