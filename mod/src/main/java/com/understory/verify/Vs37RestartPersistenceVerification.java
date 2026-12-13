package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerNomiState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.chapter.ChapterEndingService;
import com.understory.chapter.ChapterProgressData;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.UnderstoryContentManager;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.world.SharedWorldStateData;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * HG-0103/VS-37 自動検証——正常停止を挟んだ永続化読み戻し。
 * 実行は scripts/run-vs-restart-regression.sh 経由だけを前提にする。
 * 単体VERIFY起動では開発worldを汚さないよう、restartRegressionPhaseが一致しない限り何もしない。
 */
public final class Vs37RestartPersistenceVerification {
    private static final UUID PLAYER_UUID = UUID.fromString("7e571737-0000-4000-8000-000000000037");
    private static final UUID SHARED_OWNER_UUID = UUID.fromString("7e571737-0000-4000-8000-000000000038");
    private static final UUID NOMI_ENTITY_UUID = UUID.fromString("7e571737-0000-4000-8000-000000000039");
    private static final ResourceLocation RESTART_PLACEMENT = ResourceLocation.fromNamespaceAndPath(
            TheUnderstory.MODID, "vs20_molder_material_2");
    private static final String PLAYER_NOMI_KEY = TheUnderstory.MODID + ":player_nomi";
    private static final String ATTACHMENTS_KEY = "neoforge:attachments";
    private static final long DISCARD_POS = net.minecraft.core.BlockPos.asLong(101, 64, -203);
    private static final long COMMUNAL_POS = net.minecraft.core.BlockPos.asLong(117, 64, -211);

    private static boolean started = false;
    private static boolean finished = false;
    private static long startedAt = -1L;
    private static Position preparedPosition;
    private static boolean firstMaterialize;
    private static boolean secondMaterialize;
    private static boolean prepareFailed;
    private static boolean forcedBefore;
    private static ServerPlayer pendingShutdownSavePlayer;

    private Vs37RestartPersistenceVerification() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs37verify", "false")) || finished || !isScriptedRegressionRun()) {
            return;
        }
        if (event.getServer().getTickCount() < 40) {
            return;
        }
        if (!started) {
            started = true;
            startedAt = event.getServer().getTickCount();
            if (isVerifyPhase()) {
                startVerifyPhase(event.getServer());
            } else {
                startWritePhase(event.getServer());
            }
            return;
        }
        if (event.getServer().getTickCount() < startedAt + 20) {
            return;
        }
        finished = true;
        if (isVerifyPhase()) {
            finishVerifyPhase(event.getServer());
        } else {
            finishWritePhase(event.getServer());
        }
    }

    private static boolean isVerifyPhase() {
        return "verify".equalsIgnoreCase(System.getProperty("understory.vs37phase", "write"));
    }

    private static boolean isScriptedRegressionRun() {
        String regressionPhase = System.getProperty("understory.restartRegressionPhase", "");
        return isVerifyPhase() ? "verify".equals(regressionPhase) : "write".equals(regressionPhase);
    }

    private static void startWritePhase(MinecraftServer server) {
        prepareFailed = false;
        try {
            writeSharedState(server);
            writePlayerAttachment(server);
            preparedPosition = materializeRestartPlacement(server);
        } catch (Exception e) {
            prepareFailed = true;
            TheUnderstory.LOGGER.error("[HG-0103] write phase exception", e);
        }
    }

    private static void finishWritePhase(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("HG-0103", VerificationChecker.Style.STATUS_THEN_LABEL_ERROR);
        try {
            check.expect(!prepareFailed, "write phaseの準備で例外が発生しない");
            boolean shutdownSaveRegistered = registerPlayerForShutdownSave(server);
            check.expect(shutdownSaveRegistered,
                    "write phaseでplayerdataがサーバー正常停止時のautosave対象になる");
            ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
            check.expect(level != null && preparedPosition != null && firstMaterialize && secondMaterialize,
                    "write phaseで配置を2回実体化しても冪等に扱える");
            if (level != null && preparedPosition != null) {
                check.expect(countRestartPlacementEntities(level, preparedPosition) == 1,
                        "write phaseの配置実体は1件だけ存在する count=" + countRestartPlacementEntities(level, preparedPosition)
                                + " visible=" + countVisibleRestartPlacementEntities(level, preparedPosition));
                restoreForcedChunk(level, preparedPosition);
            }
        } catch (Exception e) {
            check.expect(false, "write phaseの完了確認で例外が発生しない");
            TheUnderstory.LOGGER.error("[HG-0103] write finish exception", e);
        }
        check.finish("vs37_write");
    }

    private static void startVerifyPhase(MinecraftServer server) {
        prepareFailed = false;
        try {
            preparedPosition = materializeRestartPlacement(server);
        } catch (Exception e) {
            prepareFailed = true;
            TheUnderstory.LOGGER.error("[HG-0103] verify preparation exception", e);
        }
    }

    private static void finishVerifyPhase(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("HG-0103", VerificationChecker.Style.STATUS_THEN_LABEL_ERROR);
        try {
            check.expect(!prepareFailed, "verify phaseの配置準備で例外が発生しない");
            verifySharedState(server, check);
            verifyPlayerAttachment(server, check);
            verifyLegacyChapterMigration(server, check);
            ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
            check.expect(level != null && preparedPosition != null && firstMaterialize && secondMaterialize,
                    "再起動後の配置再実体化が冪等に完了する");
            if (level != null && preparedPosition != null) {
                int count = countRestartPlacementEntities(level, preparedPosition);
                check.expect(count == 1,
                        "再起動後も配置実体が重複なく1件へ読み戻される count=" + count);
                ContentPlacementData placements = ContentPlacementService.placementData(server);
                check.expect(placements.isMaterialized(RESTART_PLACEMENT.toString())
                                && placements.materializedSchemaVersion(RESTART_PLACEMENT.toString()) == ContentPlacementService.PLACEMENT_SCHEMA_VERSION,
                        "配置台帳のmaterialized状態とschema_versionが再起動後も残る");
                restoreForcedChunk(level, preparedPosition);
            }
        } catch (Exception e) {
            check.expect(false, "verify phaseの完了確認で例外が発生しない");
            TheUnderstory.LOGGER.error("[HG-0103] verify finish exception", e);
        }
        check.finish("vs37_verify");
    }

    private static void writeSharedState(MinecraftServer server) {
        SharedWorldStateData data = sharedWorldState(server);
        data.linkMouth("vs37_restart_mouth", "vs37_restart_binding");
        data.assignDiscardSite(SHARED_OWNER_UUID, DISCARD_POS);
        data.assignCommunalPlot(SHARED_OWNER_UUID, COMMUNAL_POS);
        data.setVillageState(true, 3);
    }

    private static void verifySharedState(MinecraftServer server, VerificationChecker check) {
        SharedWorldStateData data = sharedWorldState(server);
        check.expect(data.schemaVersion() == SharedWorldStateData.CURRENT_SCHEMA_VERSION,
                "共有SavedDataのschema_versionが再起動後も現在版で読める");
        check.expect("vs37_restart_binding".equals(data.mouthLinks().get("vs37_restart_mouth")),
                "共有SavedDataの口紐付が再起動後も残る");
        check.expect(Long.valueOf(DISCARD_POS).equals(data.discardSiteAssignments().get(SHARED_OWNER_UUID))
                        && Long.valueOf(COMMUNAL_POS).equals(data.communalPlotAssignments().get(SHARED_OWNER_UUID)),
                "共有SavedDataの個人・共同区画割当が再起動後も残る");
        check.expect(data.villageEstablished() && data.villageLevel() == 3,
                "共有SavedDataの村成立状態が再起動後も残る");
    }

    private static SharedWorldStateData sharedWorldState(MinecraftServer server) {
        return server.overworld().getDataStorage()
                .computeIfAbsent(SharedWorldStateData.factory(), SharedWorldStateData.DATA_NAME);
    }

    private static void writePlayerAttachment(MinecraftServer server) {
        ServerPlayer player = VerificationPlayers.realPlayer(server.overworld(), PLAYER_UUID, "RestartFixture");
        PlayerNomiState.Editor editor = PlayerNomiState.EMPTY.edit();
        editor.setMet(true);
        editor.setForeignRoute(true);
        editor.setForeignRecipePending(true);
        editor.setMotionInitialized(true);
        editor.setAnchor(12.5D, -8.5D);
        editor.setStillSince(1_200L);
        editor.setLastCell("1:2");
        editor.setVisitedCells(List.of("0:2", "1:2", "0:2"));
        editor.setTrailStarted(1_000L);
        editor.setLoopReentries(2);
        editor.setLostSince(1_300L);
        editor.setRecoveryStage(1);
        editor.setLostPosition(44.5D, 45.5D);
        editor.setEntityUuid(NOMI_ENTITY_UUID.toString());
        editor.setCustomName("再起動ノミ");
        editor.setSalvageLogStarted(true);
        editor.setLastSniffGameTime(33L);
        editor.setSaid("restart", true);
        editor.setSniffed("own", true);
        editor.setSniffed("other", false);
        editor.setLastMessage("restart_key", "再起動後も会う");
        editor.recordSalvage("minecraft:paper", 2, 40L, "own");
        editor.recordSalvage("minecraft:paper", 3, 60L, "other");
        player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), editor.build());
        pendingShutdownSavePlayer = player;
    }

    private static boolean registerPlayerForShutdownSave(MinecraftServer server) {
        if (pendingShutdownSavePlayer == null) {
            return false;
        }
        try {
            Field playersField = net.minecraft.server.players.PlayerList.class.getDeclaredField("players");
            playersField.setAccessible(true);
            Field playersByUuidField = net.minecraft.server.players.PlayerList.class.getDeclaredField("playersByUUID");
            playersByUuidField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<ServerPlayer> players = (List<ServerPlayer>) playersField.get(server.getPlayerList());
            @SuppressWarnings("unchecked")
            Map<UUID, ServerPlayer> playersByUuid = (Map<UUID, ServerPlayer>) playersByUuidField.get(server.getPlayerList());
            if (!players.contains(pendingShutdownSavePlayer)) {
                players.add(pendingShutdownSavePlayer);
            }
            playersByUuid.putIfAbsent(pendingShutdownSavePlayer.getUUID(), pendingShutdownSavePlayer);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            TheUnderstory.LOGGER.error("[HG-0103] playerdata autosave fixture registration failed", e);
            return false;
        }
    }

    private static void verifyPlayerAttachment(MinecraftServer server, VerificationChecker check) throws Exception {
        Path path = playerDataPath(server);
        check.expect(Files.exists(path), "verify phase開始時にwrite phaseのplayerdataが残っている");
        if (!Files.exists(path)) {
            return;
        }
        CompoundTag root = NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap());
        check.expect(root.contains(ATTACHMENTS_KEY, Tag.TAG_COMPOUND)
                        && root.getCompound(ATTACHMENTS_KEY).contains(PLAYER_NOMI_KEY, Tag.TAG_COMPOUND),
                "playerdata内にtyped player_nomi attachmentが残る");
        if (!root.contains(ATTACHMENTS_KEY, Tag.TAG_COMPOUND)) {
            return;
        }
        CompoundTag attachments = root.getCompound(ATTACHMENTS_KEY);
        if (!attachments.contains(PLAYER_NOMI_KEY, Tag.TAG_COMPOUND)) {
            return;
        }
        PlayerNomiState state = PlayerNomiState.fromTag(attachments.getCompound(PLAYER_NOMI_KEY));
        check.expect(state.schemaVersion() == PlayerNomiState.CURRENT_SCHEMA_VERSION
                        && state.met() && state.foreignRoute() && state.foreignRecipePending(),
                "player_nomiのschema_versionと進行flagが再起動後も残る");
        check.expect(NOMI_ENTITY_UUID.toString().equals(state.entityUuid())
                        && "再起動ノミ".equals(state.customName())
                        && state.salvageLogStarted()
                        && state.lastSniffGameTime() == 33L
                        && "restart_key".equals(state.lastMessageKey())
                        && "再起動後も会う".equals(state.lastMessage()),
                "player_nomiの命名・entity UUID・嗅ぎ分け時刻・最終メッセージが再起動後も残る");
        check.expect(state.motion().initialized()
                        && state.motion().anchorX() == 12.5D
                        && state.motion().anchorZ() == -8.5D
                        && state.motion().stillSince() == 1_200L
                        && "1:2".equals(state.motion().lastCell())
                        && state.motion().visitedCells().equals(List.of("0:2", "1:2", "0:2"))
                        && state.motion().trailStarted() == 1_000L
                        && state.motion().loopReentries() == 2
                        && state.motion().lostSince() == 1_300L
                        && state.motion().recoveryStage() == 1
                        && state.motion().lostX() == 44.5D
                        && state.motion().lostZ() == 45.5D,
                "player_nomiの滞留・巡回・迷子・回復状態が順序込みで再起動後も残る");
        check.expect(Boolean.TRUE.equals(state.dynamicFlags().get("said_restart"))
                        && Boolean.TRUE.equals(state.dynamicFlags().get("sniffed_own"))
                        && Boolean.FALSE.equals(state.dynamicFlags().get("sniffed_other")),
                "player_nomiのsaid_*/sniffed_*真偽値が再起動後も残る");
        PlayerNomiState.SalvageRecord paper = state.salvageRecords().get("minecraft:paper");
        check.expect(paper != null
                        && paper.firstGameTime() == 40L
                        && paper.count() == 5
                        && paper.lastGameTime() == 60L
                        && "other".equals(paper.lastOriginKind()),
                "player_nomiの拾得記録がitem idキーと件数・由来込みで再起動後も残る");
    }

    private static Path playerDataPath(MinecraftServer server) {
        return server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(PLAYER_UUID + ".dat");
    }

    private static Position materializeRestartPlacement(MinecraftServer server) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        PlacementDefinition placement = UnderstoryContentManager.placements().get(RESTART_PLACEMENT);
        if (level == null || placement == null) {
            return null;
        }
        Optional<Position> resolved = ContentPlacementService.resolvePosition(placement);
        if (resolved.isEmpty()) {
            return null;
        }
        Position pos = resolved.orElseThrow();
        forcedBefore = level.getForcedChunks().contains(ChunkPos.asLong(pos.x() >> 4, pos.z() >> 4));
        level.setChunkForced(pos.x() >> 4, pos.z() >> 4, true);
        level.getChunk(pos.x() >> 4, pos.z() >> 4);
        firstMaterialize = ContentPlacementService.materialize(level, RESTART_PLACEMENT.toString(), placement, pos);
        secondMaterialize = ContentPlacementService.materialize(level, RESTART_PLACEMENT.toString(), placement, pos);
        return pos;
    }

    private static void restoreForcedChunk(ServerLevel level, Position pos) {
        level.setChunkForced(pos.x() >> 4, pos.z() >> 4, forcedBefore);
    }

    private static int countRestartPlacementEntities(ServerLevel level, Position pos) {
        int[] count = {0};
        int centerChunkX = pos.x() >> 4;
        int centerChunkZ = pos.z() >> 4;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                long chunkKey = ChunkPos.asLong(centerChunkX + dx, centerChunkZ + dz);
                level.entityManager.sectionStorage.getExistingSectionsInChunk(chunkKey).forEach(section ->
                        section.getEntities()
                                .filter(SalvageObjectEntity.class::isInstance)
                                .map(SalvageObjectEntity.class::cast)
                                .filter(entity -> !entity.isRemoved()
                                        && RESTART_PLACEMENT.toString().equals(entity.placementId())
                                        && entity.targetUuid().isEmpty())
                                .forEach(entity -> count[0]++));
            }
        }
        return count[0];
    }

    private static int countVisibleRestartPlacementEntities(ServerLevel level, Position pos) {
        net.minecraft.core.BlockPos center = new net.minecraft.core.BlockPos(pos.x(), pos.y(), pos.z());
        return level.getEntitiesOfClass(SalvageObjectEntity.class,
                net.minecraft.world.phys.AABB.ofSize(net.minecraft.world.phys.Vec3.atCenterOf(center), 48.0D, 32.0D, 48.0D),
                entity -> RESTART_PLACEMENT.toString().equals(entity.placementId()) && !entity.isRemoved()).size();
    }

    private static void verifyLegacyChapterMigration(MinecraftServer server, VerificationChecker check) {
        boolean fixtureExists = Files.exists(server.getWorldPath(LevelResource.ROOT)
                .resolve("data").resolve(ChapterProgressData.DATA_NAME + ".dat"));
        check.expect(fixtureExists,
                "legacy chapter fixtureがverify phase前にworld/dataへ注入されている");
        ChapterProgressData.ChapterRecord chapter = ChapterProgressData.get(server).chapter(ChapterEndingService.CHAPTER01);
        check.expect(chapter.ending == ChapterProgressData.EndingChoice.FULL_MOON
                        && chapter.farmBuilt
                        && chapter.farmSchemaVersion == 2
                        && chapter.witnessNames.contains("LegacyWitness"),
                "schema_versionなしの章進行を再起動後に読み、server tick側のfarm schema移行が効く");
    }
}
