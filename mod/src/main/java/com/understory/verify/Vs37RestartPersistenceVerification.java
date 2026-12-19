package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerChapter01State;
import com.understory.attachment.PlayerChapterStates;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.PlayerNomiState;
import com.understory.attachment.PlayerSmallEncounterState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.chapter.ChapterEndingService;
import com.understory.chapter.ChapterProgressData;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.UnderstoryContentManager;
import com.understory.discard.OriginDeliveryData;
import com.understory.discard.OriginDeliveryService;
import com.understory.encounter.SmallEncounterData;
import com.understory.molder.MolderEconomyData;
import com.understory.nomi.NomiService;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementIds;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.village.TwiceDiscardedData;
import com.understory.village.VillageReportData;
import com.understory.world.SharedWorldStateData;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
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
    private static final UUID DELIVERY_OWNER_UUID = UUID.fromString("7e571737-0000-4000-8000-000000000040");
    private static final ResourceLocation RESTART_PLACEMENT = ResourceLocation.fromNamespaceAndPath(
            TheUnderstory.MODID, "chapter01/drift_beach/molder_material_2");
    private static final String PERSONAL_INSTANCE_PLACEMENT = TheUnderstory.MODID + ":chapter01/moon_forest/end1";
    private static final String PERSONAL_INSTANCE_LEGACY_PLACEMENT = TheUnderstory.MODID + ":chapter01/moon_forest/end2";
    private static final String PLAYER_NOMI_KEY = TheUnderstory.MODID + ":player_nomi";
    private static final String ATTACHMENTS_KEY = "neoforge:attachments";
    private static final String CHAPTER02_RESTART_CHEST = TheUnderstory.MODID + ":chapter02/unread_harbor/cargo_mountain_maze_chest";
    private static final long DISCARD_POS = net.minecraft.core.BlockPos.asLong(101, 64, -203);
    private static final long COMMUNAL_POS = net.minecraft.core.BlockPos.asLong(117, 64, -211);
    private static final int LIFECYCLE_READY_TIMEOUT_TICK = 100;

    private static boolean started = false;
    private static boolean finished = false;
    private static long startedAt = -1L;
    private static Position preparedPosition;
    private static boolean firstMaterialize;
    private static boolean secondMaterialize;
    private static boolean prepareFailed;
    private static final Map<Long, Boolean> FORCED_CHUNKS_BEFORE = new java.util.HashMap<>();
    private static boolean lifecycleTimeoutLogged;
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
            boolean entitySectionsReady = prepareRestartPlacementEntitySections(event.getServer());
            if (!entitySectionsReady && event.getServer().getTickCount() < LIFECYCLE_READY_TIMEOUT_TICK) {
                return;
            }
            if (!entitySectionsReady && !lifecycleTimeoutLogged) {
                lifecycleTimeoutLogged = true;
                TheUnderstory.LOGGER.warn("[HG-0103] restart placement entity sections were not fully loaded by tick{}; continuing for diagnostics", LIFECYCLE_READY_TIMEOUT_TICK);
            }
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

    /** 配置実体の永続sectionを読み終えてからmaterializeし、hidden実体の見落としで二重生成しない。 */
    private static boolean prepareRestartPlacementEntitySections(MinecraftServer server) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        PlacementDefinition placement = UnderstoryContentManager.placements().get(RESTART_PLACEMENT);
        if (level == null || placement == null) {
            return true;
        }
        Optional<Position> resolved = ContentPlacementService.resolvePosition(placement);
        if (resolved.isEmpty()) {
            return true;
        }
        Position pos = resolved.orElseThrow();
        preparedPosition = pos;
        int chunkX = pos.x() >> 4;
        int chunkZ = pos.z() >> 4;
        long chunkKey = ChunkPos.asLong(chunkX, chunkZ);
        FORCED_CHUNKS_BEFORE.putIfAbsent(chunkKey, level.getForcedChunks().contains(chunkKey));
        level.setChunkForced(chunkX, chunkZ, true);
        level.getChunkSource().getChunk(chunkX, chunkZ, true);
        level.entityManager.updateChunkStatus(new ChunkPos(chunkX, chunkZ),
                net.minecraft.server.level.FullChunkStatus.ENTITY_TICKING);
        return level.entityManager.areEntitiesLoaded(chunkKey);
    }

    private static void startWritePhase(MinecraftServer server) {
        prepareFailed = false;
        try {
            writeSharedState(server);
            writeOriginDeliveryState(server);
            writePlayerAttachment(server);
            writeTwiceDiscardedState(server);
            preparedPosition = materializeRestartPlacement(server);
        } catch (Exception e) {
            prepareFailed = true;
            TheUnderstory.LOGGER.error("[HG-0103] write phase exception", e);
        }
    }

    private static void finishWritePhase(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("HG-0103", VerificationChecker.Style.STATUS_THEN_LABEL_ERROR);
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        try {
            check.expect(!prepareFailed, "write phaseの準備で例外が発生しない");
            boolean shutdownSaveRegistered = registerPlayerForShutdownSave(server);
            check.expect(shutdownSaveRegistered,
                    "write phaseでplayerdataがサーバー正常停止時のautosave対象になる");
            check.expect(level != null && preparedPosition != null && firstMaterialize && secondMaterialize,
                    "write phaseで配置を2回実体化しても冪等に扱える");
            if (level != null && preparedPosition != null) {
                check.expect(countRestartPlacementEntities(level, preparedPosition) == 1,
                        "write phaseの配置実体は1件だけ存在する count=" + countRestartPlacementEntities(level, preparedPosition)
                                + " visible=" + countVisibleRestartPlacementEntities(level, preparedPosition));
            }
        } catch (Exception e) {
            check.expect(false, "write phaseの完了確認で例外が発生しない");
            TheUnderstory.LOGGER.error("[HG-0103] write finish exception", e);
        } finally {
            if (level != null) {
                restoreForcedChunks(level);
            }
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
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        try {
            check.expect(!prepareFailed, "verify phaseの配置準備で例外が発生しない");
            verifySharedState(server, check);
            verifyOriginDeliveryState(server, check);
            verifyTwiceDiscardedState(server, check);
            verifyPersonalInstanceState(server, check);
            verifyPlayerAttachment(server, check);
            verifyLegacyPlayerAttachmentMigration(server, check);
            verifyLegacyChapterMigration(server, check);
            verifyLegacyPlacementIdMigration(server, check);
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
            }
        } catch (Exception e) {
            check.expect(false, "verify phaseの完了確認で例外が発生しない");
            TheUnderstory.LOGGER.error("[HG-0103] verify finish exception", e);
        } finally {
            if (level != null) {
                restoreForcedChunks(level);
            }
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

    private static void verifyPersonalInstanceState(MinecraftServer server, VerificationChecker check) {
        ContentPlacementData placements = ContentPlacementService.placementData(server);
        boolean legacyMigrated = ContentPlacementService.hasPersonalInstanceAcquired(
                server, PERSONAL_INSTANCE_LEGACY_PLACEMENT, PLAYER_UUID);
        check.expect(placements.hasAcquired(PERSONAL_INSTANCE_PLACEMENT, PLAYER_UUID)
                        && placements.takenBy(PERSONAL_INSTANCE_PLACEMENT).isEmpty(),
                "personal_instanceのacquiredByが再起動後もshared terminal化せず残る");
        check.expect(legacyMigrated
                        && placements.hasAcquired(PERSONAL_INSTANCE_LEGACY_PLACEMENT, PLAYER_UUID)
                        && placements.takenBy(PERSONAL_INSTANCE_LEGACY_PLACEMENT).isEmpty(),
                "旧world_uniqueのtaken_byが再起動後のlazy migrationでacquiredByへ正規化される");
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


    private static void writeOriginDeliveryState(MinecraftServer server) {
        OriginDeliveryData data = OriginDeliveryService.deliveryData(server);
        data.clearOwnerRecords(DELIVERY_OWNER_UUID);
        data.put(deliveryFixture(server, "vs37_delivery_active", 9101, OriginDeliveryData.STATUS_MATERIALIZED, 2, "再起動後の紙"));
        data.put(deliveryFixture(server, "vs37_delivery_returned", 9102, OriginDeliveryData.STATUS_RETURNED_TO_OWNER, 3, "戻った紙"));
        OriginDeliveryData.DeliveryRecord undelivered = deliveryFixture(
                server, "vs37_delivery_undelivered", 9103, OriginDeliveryData.STATUS_UNDELIVERED, 1, "まだ届かない紙");
        undelivered.destination = "chapter02_unread_harbor/town_mailbox_1";
        data.put(undelivered);
        data.degradeMemory("vs37_delivery_active", 1);
    }

    private static OriginDeliveryData.DeliveryRecord deliveryFixture(
            MinecraftServer server, String id, int sequence, String status, int count, String customName) {
        OriginDeliveryData.DeliveryRecord record = new OriginDeliveryData.DeliveryRecord();
        record.id = id;
        record.sequence = sequence;
        record.ownerUuid = DELIVERY_OWNER_UUID;
        record.ownerName = "RestartDelivery";
        record.discardedLocation = "現実";
        record.originType = "origin_object";
        record.flavor = "再起動検証の由来物";
        record.destination = OriginDeliveryService.DESTINATION_PATH_CORNER;
        record.status = status;
        record.deviceKey = "vs37_restart_device";
        record.deviceType = "l1";
        record.gameTime = 123L;
        record.memoryCount = count;
        record.itemId = "minecraft:paper";
        record.customName = customName;
        ItemStack stack = new ItemStack(Items.PAPER, count);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(customName));
        if (stack.save(server.overworld().registryAccess()) instanceof CompoundTag itemTag) {
            record.itemTag = itemTag;
        }
        return record;
    }

    private static void verifyOriginDeliveryState(MinecraftServer server, VerificationChecker check) {
        OriginDeliveryData data = OriginDeliveryService.deliveryData(server);
        OriginDeliveryData.DeliveryRecord active = data.record("vs37_delivery_active").orElse(null);
        OriginDeliveryData.DeliveryRecord returned = data.record("vs37_delivery_returned").orElse(null);
        OriginDeliveryData.DeliveryRecord undelivered = data.record("vs37_delivery_undelivered").orElse(null);
        check.expect(active != null
                        && "minecraft:paper".equals(active.itemId)
                        && "再起動後の紙".equals(active.customName)
                        && !active.itemTag.isEmpty()
                        && active.memoryCount == 2
                        && active.activeMemoryCount == 1
                        && active.degradedCount == 1
                        && active.itemTag.getInt("count") == 1
                        && data.schemaVersion() == OriginDeliveryData.CURRENT_SCHEMA_VERSION,
                "由来物配達active行のsnapshot・compact metadata・部分degrade量が再起動後も残る");
        check.expect(data.degradedAggregateForOwner(DELIVERY_OWNER_UUID).getOrDefault("minecraft:paper", 0) == 1
                        && data.degradedAggregateCount(DELIVERY_OWNER_UUID) == 1,
                "owner×item degrade集計が再起動後も残る");
        check.expect(returned != null
                        && OriginDeliveryData.STATUS_RETURNED_TO_OWNER.equals(returned.status)
                        && "minecraft:paper".equals(returned.itemId)
                        && "戻った紙".equals(returned.customName)
                        && returned.itemTag.isEmpty()
                        && returned.memoryCount == 3
                        && returned.activeMemoryCount == 0
                        && returned.custodyCount == 3,
                "由来物配達custody行はcompact archiveのまま再起動をまたぐ");
        check.expect(undelivered != null
                        && OriginDeliveryData.STATUS_UNDELIVERED.equals(undelivered.status)
                        && "chapter02_unread_harbor/town_mailbox_1".equals(undelivered.destination)
                        && "まだ届かない紙".equals(undelivered.customName)
                        && !undelivered.itemTag.isEmpty()
                        && undelivered.memoryCount == 1
                        && undelivered.activeMemoryCount == 1
                        && !undelivered.hasPosition,
                "章アフィニティ宛のundelivered行はencoded destinationとsnapshotを保ったまま再起動をまたぐ");
        try {
            Path path = server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(OriginDeliveryData.DATA_NAME + ".dat");
            CompoundTag root = NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap());
            CompoundTag saved = root.getCompound("data");
            ListTag rows = saved.getList("records", Tag.TAG_COMPOUND);
            boolean activeHasSnapshot = false;
            boolean returnedCompact = false;
            boolean aggregatePersisted = false;
            for (int index = 0; index < rows.size(); index++) {
                CompoundTag row = rows.getCompound(index);
                if ("vs37_delivery_active".equals(row.getString("id"))) {
                    activeHasSnapshot = row.contains("item", Tag.TAG_COMPOUND)
                            && row.getCompound("item").getInt("count") == 1
                            && row.getInt("active_memory_count") == 1
                            && row.getInt("degraded_count") == 1;
                }
                if ("vs37_delivery_returned".equals(row.getString("id"))) {
                    returnedCompact = !row.contains("item")
                            && row.getInt("custody_count") == 3
                            && "minecraft:paper".equals(row.getString("item_id"));
                }
            }
            ListTag aggregateRows = saved.getList("degraded_aggregate", Tag.TAG_COMPOUND);
            for (int index = 0; index < aggregateRows.size(); index++) {
                CompoundTag row = aggregateRows.getCompound(index);
                if (row.hasUUID("owner_uuid")
                        && DELIVERY_OWNER_UUID.equals(row.getUUID("owner_uuid"))
                        && "minecraft:paper".equals(row.getString("item_id"))
                        && row.getInt("count") == 1) {
                    aggregatePersisted = true;
                }
            }
            check.expect(activeHasSnapshot && returnedCompact && aggregatePersisted,
                    "world/dataの配達台帳ではactiveだけsnapshotを持ちcustodyはcompact保存・degrade集計も残る");
        } catch (Exception e) {
            check.expect(false, "world/dataの配達台帳をraw NBTで確認できる");
            TheUnderstory.LOGGER.error("[HG-0103] origin delivery persistence fixture decode failed", e);
        }
    }

    private static void writeTwiceDiscardedState(MinecraftServer server) {
        if (pendingShutdownSavePlayer == null) {
            return;
        }
        TwiceDiscardedData data = TwiceDiscardedData.get(server);
        ItemStack memory = new ItemStack(Items.PAPER, 1);
        memory.set(DataComponents.CUSTOM_NAME, Component.literal("vs37再会紙"));
        data.record(memory, pendingShutdownSavePlayer, 51_000L);
        data.record(memory.copy(), pendingShutdownSavePlayer, 51_020L);
        data.record(new ItemStack(Items.DIRT, 3), pendingShutdownSavePlayer, 51_040L);
    }

    private static void verifyTwiceDiscardedState(MinecraftServer server, VerificationChecker check) {
        TwiceDiscardedData data = TwiceDiscardedData.get(server);
        check.expect(data.records().size() == 2
                        && data.deduplicatedSnapshotCount() == 1
                        && data.aggregateCount(PLAYER_UUID, "minecraft:dirt") == 3,
                "twice_discardedのcanonical dedup recordとordinary aggregateが再起動後も残る");
        try {
            Path path = server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(TwiceDiscardedData.DATA_NAME + ".dat");
            CompoundTag root = NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap());
            CompoundTag saved = root.getCompound("data");
            ListTag snapshotRows = saved.getList("snapshots", Tag.TAG_COMPOUND);
            boolean compactRecordRows = saved.getList("records", Tag.TAG_COMPOUND).stream()
                    .map(tag -> (CompoundTag) tag)
                    .allMatch(row -> !row.contains("item_snapshot") && !row.getString("snapshot_hash").isEmpty());
            check.expect(snapshotRows.size() == 1
                            && snapshotRows.getCompound(0).getInt("reference_count") == 2
                            && snapshotRows.getCompound(0).getInt("serialized_bytes") > 0
                            && compactRecordRows,
                    "world/dataのtwice_discardedはdedup snapshotとreference countを保持しrecord行へfull snapshotを重複保存しない");
        } catch (Exception e) {
            check.expect(false, "world/dataのtwice_discardedをraw NBTで確認できる");
            TheUnderstory.LOGGER.error("[HG-0106e] twice-discarded persistence fixture decode failed", e);
        }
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
        editor.setLostPosition(-15.5D, 20.5D);
        editor.setLostZone("drift_beach:predecessor_shore");
        editor.setLostTrigger("loop_silt");
        editor.setTimerGameTime(1_200L);
        editor.incrementLostZoneCount("drift_beach:predecessor_shore");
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
        CompoundTag legacyChapterUnknown = new CompoundTag();
        legacyChapterUnknown.putString("future_legacy_personal", "keep-personal-root");
        player.setData(UnderstoryAttachments.PLAYER_CHAPTER01.get(), new PlayerChapter01State(
                1, true, true, true, "binder", "full_moon", true, "bound",
                Map.of("chapter02_unread_harbor", 12), "chapter02_unread_harbor", true,
                "legacy forecast line", true,
                Map.of(
                        "understory:vs32_loot_chest_shrine", new PlayerChapter01State.ChestRecord(true, "understory:moon_dew"),
                        "understory:chapter01/moonlit_islet/loot_chest_shrine", new PlayerChapter01State.ChestRecord(false, "understory:moon_crystal")),
                com.understory.save.UnknownTagFields.of(legacyChapterUnknown)));
        player.setData(UnderstoryAttachments.PLAYER_CHAPTER_STATES.get(), PlayerChapterStates.EMPTY
                .withInteractionOpened(CHAPTER02_RESTART_CHEST, "understory:unread_letter"));
        player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), new PlayerDiscards(
                3, false, 0, 0, java.util.Set.of(), java.util.List.of(), java.util.Map.of(), java.util.Set.of(),
                java.util.Set.of(
                        "object:understory:vs20_molder_material_1",
                        "object:understory:chapter01/drift_beach/molder_material_1",
                        "origin|minecraft:paper|restart_fixture"),
                PlayerDiscards.InvitationTriggerState.EMPTY));
        PlayerSmallEncounterState.EncounterRecord legacyEncounter = new PlayerSmallEncounterState.EncounterRecord(
                "moonlit_trial", "unfinished", "", false, false, true,
                "understory:vs32_moonlit_trial_core", 0L, 10L, 0L,
                com.understory.save.UnknownTagFields.empty());
        player.setData(UnderstoryAttachments.PLAYER_SMALL_ENCOUNTER.get(), new PlayerSmallEncounterState(
                1, "moonlit_trial", 0L, Map.of("moonlit_trial", legacyEncounter),
                com.understory.save.UnknownTagFields.empty(), com.understory.save.UnknownTagFields.empty()));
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
                        && state.motion().lostX() == -15.5D
                        && state.motion().lostZ() == 20.5D
                        && "drift_beach:predecessor_shore".equals(state.motion().lostZone())
                        && "loop_silt".equals(state.motion().lostTrigger())
                        && state.motion().timerGameTime() == 1_200L,
                "player_nomiの滞留・巡回・迷子・回復状態が順序込みで再起動後も残る");
        check.expect(state.lostZoneCount("drift_beach:predecessor_shore") == 1,
                "player_nomiのzone別発火回数が再起動後も残る");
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
        verifyRestartedSecondZoneFire(server, state, check);
    }

    private static void verifyRestartedSecondZoneFire(MinecraftServer server, PlayerNomiState restartedState, VerificationChecker check) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            check.expect(false, "再起動後の同一zone2回目検証で国次元を使える");
            return;
        }
        ServerPlayer player = VerificationPlayers.realPlayer(level, PLAYER_UUID, "RestartFixture");
        player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), restartedState);
        long base = level.getGameTime();
        player.moveTo(-15.5, 65.0, 20.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(player, base);
        player.moveTo(-4.5, 65.0, 55.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(player, base + 20L);
        PlayerNomiState recovered = player.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(recovered.motion().lostSince() == 0L
                        && "env_represent".equals(recovered.lastRecoveryVia())
                        && recovered.lostZoneCount("drift_beach:predecessor_shore") == 1,
                "再起動後の回復でもzone別発火回数を消さず環境再提示viaを残す");

        player.moveTo(-15.5, 65.0, 20.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(player, base + 40L);
        player.moveTo(-28.5, 65.0, 2.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(player, base + 60L);
        player.moveTo(-15.5, 65.0, 20.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(player, base + 80L);
        PlayerNomiState second = player.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(second.motion().lostSince() == base + 80L
                        && second.motion().recoveryStage() == 4
                        && second.lostZoneCount("drift_beach:predecessor_shore") == 2,
                "再起動後も同一zone2回目発火で最終段へ進む");
    }


    private static void verifyLegacyPlayerAttachmentMigration(MinecraftServer server, VerificationChecker check) throws Exception {
        CompoundTag root = NbtIo.readCompressed(playerDataPath(server), NbtAccounter.unlimitedHeap());
        if (!root.contains(ATTACHMENTS_KEY, Tag.TAG_COMPOUND)) {
            check.expect(false, "legacy playerdata migration fixtureのattachmentsが残る");
            return;
        }
        CompoundTag attachments = root.getCompound(ATTACHMENTS_KEY);
        String legacyChapterKey = TheUnderstory.MODID + ":player_chapter01";
        check.expect(attachments.contains(legacyChapterKey, Tag.TAG_COMPOUND),
                "legacy player_chapter01 fixtureが再起動後のplayerdataから読める");
        PlayerChapter01State chapter = PlayerChapter01State.fromTag(
                attachments.getCompound(legacyChapterKey));
        CompoundTag chapterSaved = chapter.toTag();
        check.expect(chapter.schemaVersion() == PlayerChapter01State.CURRENT_SCHEMA_VERSION
                        && chapter.chestOpened("understory:chapter01/moonlit_islet/loot_chest_shrine")
                        && "understory:moon_crystal".equals(chapterSaved.getString(
                        "chest:understory:chapter01/moonlit_islet/loot_chest_shrine:first"))
                        && !chapterSaved.contains("chest:understory:vs32_loot_chest_shrine"),
                "playerdata内の宝箱legacy/canonical rowがopened ORとcanonical初回報酬でmergeされる");

        ServerPlayer migrationPlayer = VerificationPlayers.realPlayer(server.overworld(), PLAYER_UUID, "RestartFixture");
        migrationPlayer.setData(UnderstoryAttachments.PLAYER_CHAPTER01.get(), chapter);
        PlayerChapterStates migratedChapter = PlayerChapterStates.get(migrationPlayer);
        CompoundTag migratedChapterTag = migratedChapter.toTag();
        PlayerChapterStates.ChapterState chapterState = migratedChapter.chapter(ChapterProgressData.CHAPTER01_CANONICAL);
        PlayerChapterStates.InteractionRecord chest = migratedChapter.interaction(
                "understory:chapter01/moonlit_islet/loot_chest_shrine");
        check.expect(migratedChapter.legacyChapter01Migrated()
                        && chapterState.finalPageReceived() && chapterState.finalPageOverflowDropped()
                        && chapterState.endingScreenAutoOpened() && chapterState.recordWritten()
                        && "binder".equals(chapterState.endingRole())
                        && ChapterProgressData.ENDING_FULL_MOON.equals(chapterState.ending())
                        && "bound".equals(chapterState.registryState())
                        && "chapter02_unread_harbor".equals(chapterState.forecastTarget())
                        && chapterState.previewWritten("chapter02_unread_harbor")
                        && chapterState.hookFlag("farm_reveal_seen"),
                "legacy player_chapter01の最終頁・結末・registry・予告・hookがplayer_chapter_statesへ移る");
        check.expect(chest.opened() && "understory:moon_crystal".equals(chest.firstItem())
                        && migratedChapter.interactions().size() == 1
                        && !migratedChapterTag.contains("chest:understory:vs32_loot_chest_shrine")
                        && !migratedChapterTag.contains("stagnation_chapter02_unread_harbor")
                        && "keep-personal-root".equals(migratedChapterTag.getString("future_legacy_personal")),
                "legacy chest rowはinteraction stateへ移りstagnation inputを残さず未知keyだけ残る");
        check.expect(!migrationPlayer.hasData(UnderstoryAttachments.PLAYER_CHAPTER01.get())
                        && PlayerChapterStates.get(migrationPlayer).interactions().size() == 1,
                "player_chapter01 migration後は旧attachmentを除去し再読込しても二重化しない");

        PlayerChapterStates persistedChapterStates = PlayerChapterStates.fromTag(
                attachments.getCompound(TheUnderstory.MODID + ":player_chapter_states"));
        PlayerChapterStates.InteractionRecord chapter02Chest = persistedChapterStates.interaction(CHAPTER02_RESTART_CHEST);
        check.expect(chapter02Chest.opened() && "understory:unread_letter".equals(chapter02Chest.firstItem()),
                "player_chapter_statesのloot開封状態と初回報酬が再起動後も残る");

        PlayerDiscards discards = PlayerDiscards.CODEC.parse(NbtOps.INSTANCE,
                        attachments.getCompound(TheUnderstory.MODID + ":player_discards"))
                .result().orElse(PlayerDiscards.EMPTY);
        check.expect(discards.schemaVersion() == PlayerDiscards.CURRENT_SCHEMA_VERSION
                        && discards.registeredSalvageKeys().contains("object:understory:chapter01/drift_beach/molder_material_1")
                        && !discards.registeredSalvageKeys().contains("object:understory:vs20_molder_material_1")
                        && discards.registeredSalvageKeys().contains("origin|minecraft:paper|restart_fixture")
                        && discards.registeredSalvageKeys().size() == 2,
                "playerdata内の拾得図鑑object keyだけが再起動後にcanonical化される");

        PlayerSmallEncounterState small = PlayerSmallEncounterState.fromTag(
                attachments.getCompound(TheUnderstory.MODID + ":player_small_encounter"));
        PlayerSmallEncounterState.EncounterRecord encounter = small.recordFor("moonlit_trial");
        check.expect(small.schemaVersion() == PlayerSmallEncounterState.CURRENT_SCHEMA_VERSION
                        && "understory:chapter01/moonlit_islet/moonlit_trial_core".equals(encounter.coreDeliveryId())
                        && encounter.unfinishedSinceGameTime() == 10L,
                "playerdata内の小遭遇fixed coreが再起動後にcanonical化される");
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
        prepareRestartPlacementEntitySections(server);
        firstMaterialize = ContentPlacementService.materialize(level, RESTART_PLACEMENT.toString(), placement, pos);
        secondMaterialize = ContentPlacementService.materialize(level, RESTART_PLACEMENT.toString(), placement, pos);
        return pos;
    }

    private static void restoreForcedChunks(ServerLevel level) {
        for (Map.Entry<Long, Boolean> forced : FORCED_CHUNKS_BEFORE.entrySet()) {
            level.setChunkForced(ChunkPos.getX(forced.getKey()), ChunkPos.getZ(forced.getKey()), forced.getValue());
        }
        FORCED_CHUNKS_BEFORE.clear();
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


    private static void verifyLegacyPlacementIdMigration(MinecraftServer server, VerificationChecker check) {
        UUID migrationPlayerA = UUID.fromString("7e571737-0000-4000-8000-000000000101");
        UUID migrationPlayerB = UUID.fromString("7e571737-0000-4000-8000-000000000102");
        String mergedMaterial = "understory:chapter01/drift_beach/molder_material_1";
        String tieMaterial = "understory:chapter01/drift_beach/molder_material_3";
        boolean contentFixtureExists = Files.exists(server.getWorldPath(LevelResource.ROOT)
                .resolve("data").resolve("understory_content_placements.dat"));
        boolean encounterFixtureExists = Files.exists(server.getWorldPath(LevelResource.ROOT)
                .resolve("data").resolve("understory_moonlit_trial.dat"));
        boolean economyFixtureExists = Files.exists(server.getWorldPath(LevelResource.ROOT)
                .resolve("data").resolve("understory_molder_economy.dat"));
        check.expect(contentFixtureExists && encounterFixtureExists && economyFixtureExists,
                "legacy配置ID fixtureがverify phase前にworld/dataへ注入されている");

        ContentPlacementData placements = ContentPlacementService.placementData(server);
        check.expect(placements.hasAcquired(mergedMaterial, migrationPlayerA)
                        && placements.hasAcquired(mergedMaterial, migrationPlayerB)
                        && migrationPlayerB.equals(placements.takenBy(mergedMaterial).orElse(null))
                        && placements.isSuperseded(mergedMaterial)
                        && placements.isDefeated(mergedMaterial)
                        && placements.materializedPosition(mergedMaterial).orElse(-1L) == 222L,
                "配置台帳のlegacy/canonical rowが再起動後にacquired union・早いtaken・canonical row優先でmergeされる");
        check.expect(migrationPlayerB.equals(placements.takenBy(tieMaterial).orElse(null))
                        && placements.materializedPosition(tieMaterial).orElse(-1L) == 444L,
                "同時刻のtaken衝突はcanonical rowを優先して再起動後も残る");
        check.expect(!placements.takenView().containsKey("understory:vs20_molder_material_1")
                        && !placements.takenView().containsKey("understory:vs20_molder_material_3"),
                "配置台帳からlegacy row keyが消える");

        String restartGenerationBase = ContentPlacementIds.discardObjectBase(
                UUID.fromString("7e571737-0000-4000-8000-000000000104"), "l1_bin", "minecraft:paper");
        check.expect(placements.discardObjectMaxTakenGeneration(restartGenerationBase).orElseThrow() == 2
                        && placements.discardObjectMaxSupersededGeneration(restartGenerationBase).orElseThrow() == 4
                        && placements.isTaken(restartGenerationBase + ":2")
                        && placements.isSuperseded(restartGenerationBase + ":4")
                        && !placements.isTaken(restartGenerationBase + ":5")
                        && placements.placementIdsWithPrefix(restartGenerationBase + ":")
                                .equals(List.of(restartGenerationBase + ":5")),
                "再起動fixtureのdiscard object旧世代行がceilingへ圧縮され現行行だけ残る");
        check.expect(OriginDeliveryService.isTerminalPlacement(server, "origin_delivery:vs37_delivery_returned")
                        && placements.placementIdsWithPrefix("origin_delivery:vs37_delivery_returned").isEmpty(),
                "compact archive済みのorigin delivery terminal行が再起動後の照合で残らない");

        try {
            SmallEncounterData moonlit = loadSavedData(server, "understory_moonlit_trial");
            SmallEncounterData dynamicEncounter = loadSavedData(server, "understory_small_encounter");
            check.expect("understory:chapter01/moonlit_islet/moonlit_trial_core".equals(moonlit.coreDeliveryId()),
                    "小遭遇固定核stateのlegacy固定核IDが再起動後にcanonical化される");
            check.expect("origin_delivery:restart_fixture".equals(dynamicEncounter.coreDeliveryId()),
                    "小遭遇動的delivery IDはmigration対象外のまま残る");
        } catch (Exception e) {
            check.expect(false, "小遭遇legacy fixtureをdecodeできる");
            TheUnderstory.LOGGER.error("[HG-0103] encounter migration fixture decode failed", e);
        }

        MolderEconomyData economy = MolderEconomyData.get(server);
        MolderEconomyData.CreatureRecord creature = economy.creatures()
                .get("understory:chapter01/moon_forest/resident_watch");
        check.expect(creature != null
                        && creature.pos == 200L
                        && migrationPlayerB.equals(creature.entityUuid)
                        && migrationPlayerA.equals(creature.stilledBy)
                        && creature.stilledAtGameTime == 77L
                        && creature.attackCount(migrationPlayerA) == 3
                        && creature.attackCount(migrationPlayerB) == 1,
                "住人経済stateのlegacy/canonical rowが再起動後にcanonical scalar・攻撃回数maxでmergeされる");
        check.expect(creature != null && !economy.creatures().containsKey("understory:vs23_resident_watch"),
                "住人経済stateからlegacy row keyが消える");
    }


    private static SmallEncounterData loadSavedData(MinecraftServer server, String dataName) throws Exception {
        Path path = server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(dataName + ".dat");
        CompoundTag root = NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap());
        return SmallEncounterData.load(root.getCompound("data"), server.registryAccess());
    }

    private static void verifyLegacyChapterMigration(MinecraftServer server, VerificationChecker check) {
        boolean fixtureExists = Files.exists(server.getWorldPath(LevelResource.ROOT)
                .resolve("data").resolve(ChapterProgressData.DATA_NAME + ".dat"));
        check.expect(fixtureExists,
                "legacy chapter fixtureがverify phase前にworld/dataへ注入されている");
        ChapterProgressData progress = ChapterProgressData.get(server);
        ChapterProgressData.ChapterRecord chapter = progress.chapter(ChapterProgressData.CHAPTER01_CANONICAL);
        check.expect(ChapterProgressData.ENDING_FULL_MOON.equals(chapter.ending)
                        && chapter.effectFlag("farm_full", "built")
                        && chapter.effectInt("farm_full", "farm_schema_version") == 2
                        && chapter.witnessNames.contains("LegacyWitness"),
                "schema_versionなしの章進行を再起動後に読み、server tick側のfarm schema移行が効く");
        check.expect("7e571737-0000-4000-8000-000000000038".equals(chapter.binderUuid)
                        && "CanonicalFixture".equals(chapter.binderName)
                        && chapter.witnessNames.contains("CanonicalWitness")
                        && chapter.witnessNames.size() == 2
                        && chapter.effectFlag("rescuer_move", "completed")
                        && chapter.effectFlag("letters_move", "completed")
                        && chapter.effectFlag("village_report_first", "issued"),
                "partial migration fixtureはcanonical scalarを優先しwitness/effectを後退させない");
        CompoundTag savedProgress = progress.save(new CompoundTag(), server.registryAccess());
        CompoundTag savedRows = savedProgress.getCompound("chapters");
        CompoundTag savedChapter = savedRows.getCompound(ChapterProgressData.CHAPTER01_CANONICAL);
        check.expect(savedProgress.getInt("schema_version") == ChapterProgressData.CURRENT_SCHEMA_VERSION
                        && !savedRows.contains("chapter01")
                        && !savedProgress.contains("stagnation_indexes")
                        && "keep-chapter-root".equals(savedProgress.getString("future_chapter_root"))
                        && "keep-canonical-record".equals(savedChapter.getString("future_canonical_record"))
                        && "keep-legacy-record".equals(savedChapter.getString("future_legacy_record"))
                        && "keep-effect".equals(savedChapter.getCompound("effect_states")
                                .getCompound("letters_move").getString("future_effect_field")),
                "共有章進行のschema v3はlegacy key/stagnation inputを外し未知tagを再起動後も残す");

        VillageReportData reports = VillageReportData.get(server);
        VillageReportData.ReportEntry firstIssue = reports.find(ChapterProgressData.CHAPTER01_CANONICAL, "rescuer_arrived");
        int entriesAfterMigration = reports.entryCount();
        VillageReportData.ReportEntry duplicate = reports.issue("rescuer_arrival", ChapterProgressData.CHAPTER01_CANONICAL,
                "rescuer_arrived", "mutated", "mutated", java.util.List.of(), server.overworld().getGameTime());
        VillageReportData reloadedReports = VillageReportData.load(
                reports.save(new CompoundTag(), server.registryAccess()), server.registryAccess());
        check.expect(firstIssue != null && firstIssue.issueNumber() == 1
                        && "むらだより 第1号".equals(firstIssue.title())
                        && entriesAfterMigration == 1
                        && duplicate.issueNumber() == 1
                        && reports.entryCount() == 1
                        && reloadedReports.entryCount() == 1
                        && reloadedReports.nextIssueNumber() == 2,
                "legacy reportIssuedは村報第1号へ移り再起動後も二重採番されない");
    }
}
