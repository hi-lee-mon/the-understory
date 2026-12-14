package com.understory.verify;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerMeasurementState;
import com.understory.attachment.PlayerNomiState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.encounter.EncounterStateMachine;
import com.understory.encounter.MolderMassService;
import com.understory.encounter.SmallEncounterData;
import com.understory.measurement.MeasurementEvents;
import com.understory.measurement.MeasurementService;
import com.understory.network.MeasurementClientHelloPayload;
import com.understory.network.MeasurementControlPayload;
import com.understory.nomi.NomiService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** HG-0107c/VS-43：正典迷子判定からnavigationイベントが出ることを隔離worldで確認する。 */
public final class Vs43NavigationMeasurementVerification {
    private static final UUID PLAYER_A = UUID.fromString("9f037e09-c0cb-3564-9bb9-efaa6e53acce");
    private static final String ZONE_HUT = "moon_forest:moon_view_hut";
    // 正典enumと同名のplayerがいても、server権威のcontrolled valueをprivacy guardが落とさないことをfixtureで固定する。
    private static final String PLAYER_NAME = "loop_silt";
    private static boolean tickStarted;

    private Vs43NavigationMeasurementVerification() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs43verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 20) {
            return;
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    private static void runVerification(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS43", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
        MeasurementService service = MeasurementService.of(server);
        if (!service.isActive()) {
            check.expect(server.getCommands().getDispatcher().getRoot().getChild("understory_measure") == null,
                    "measurement inactive時はnavigation fixtureを起動しない");
            check.finish("vs43");
            return;
        }

        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        SmallEncounterData sharedEncounter = MolderMassService.data(server);
        CompoundTag sharedEncounterSnapshot = sharedEncounter.save(new CompoundTag(), server.registryAccess());
        ServerPlayer player = null;
        PlayerNomiState nomiBefore = null;
        PlayerMeasurementState measurementBefore = null;
        Set<UUID> nomiEntitiesBefore = Set.of();
        try {
            if (country == null) {
                throw new IllegalStateException("country dimension missing");
            }
            player = VerificationPlayers.realPlayer(country, PLAYER_A, PLAYER_NAME);
            country.addNewPlayer(player);
            nomiEntitiesBefore = ownedNomiIds(country, player);
            registerInPlayerList(server, player);
            nomiBefore = player.getData(UnderstoryAttachments.PLAYER_NOMI.get());
            measurementBefore = player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get());
            ChannelAttributes.getOrCreateAdHocChannels(player.connection.getConnection()).add(MeasurementControlPayload.TYPE.id());
            service.handlePlayerLogin(player);
            service.handleClientHello(player, new MeasurementClientHelloPayload("unknown", "", 8, false, "not_implemented", false));

            LostEpisode dwell = verifyDwellRecovery(check, player);
            LostEpisode elapsedFinal = verifyElapsedFinalStage(check, player);
            LostEpisode loop = verifyLoopAndSameZoneFinalStage(check, server, player);

            check.expect(service.awaitQuiescence(5000), "VS43 writer quiescent");
            verifyRows(check, service, player, dwell, elapsedFinal, loop);
            check.expect(measurementBefore.equals(player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get())),
                    "navigation計測はPlayerMeasurementStateを書き換えない");
        } catch (Exception e) {
            check.expect(false, "VS43 fixtureで例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-43] fixture exception", e);
        } finally {
            try {
                if (player != null) {
                    if (nomiBefore != null) {
                        player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), nomiBefore);
                    }
                    if (measurementBefore != null) {
                        player.setData(UnderstoryAttachments.PLAYER_MEASUREMENT.get(), measurementBefore);
                    }
                    NomiService.clearObservedActivity(player);
                    discardNewOwnedNomi(country, player, nomiEntitiesBefore);
                    unregisterInPlayerList(server, player);
                    player.discard();
                }
                sharedEncounter.restoreFrom(sharedEncounterSnapshot, server.registryAccess());
            } catch (Exception e) {
                check.expect(false, "VS43状態を復元できる");
                TheUnderstory.LOGGER.error("[VS-43] restore exception", e);
            }
        }
        check.finish("vs43");
    }

    private static LostEpisode verifyDwellRecovery(VerificationChecker check, ServerPlayer player) {
        resetMotionIsolation(player);
        player.moveTo(314.5, 66.0, 60.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(player, 0L);
        NomiService.evaluatePlayer(player, 1800L);
        PlayerNomiState lost = player.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        String zoneId = lost.motion().lostZone();
        check.expect(lost.motion().lostSince() == 1800L
                        && "dwell_90s".equals(lost.motion().lostTrigger())
                        && lost.motion().recoveryStage() == 1
                        && zoneId != null && zoneId.startsWith("moon_forest:"),
                "滞留fixture: 一次導線圏外90秒で正典の迷子判定が始まる");
        NomiService.evaluatePlayer(player, 3600L);
        check.expect(player.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().recoveryStage() == 2,
                "滞留fixture: 計測hookが装置段への進行を止めない");
        player.moveTo(344.5, 66.0, 16.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(player, 3700L);
        PlayerNomiState recovered = player.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(recovered.motion().lostSince() == 0L
                        && "device_compass".equals(recovered.lastRecoveryVia()),
                "滞留fixture: 一次導線復帰で装置段viaが残る");
        return new LostEpisode(zoneId, "dwell_90s", "device_compass");
    }

    private static LostEpisode verifyElapsedFinalStage(VerificationChecker check, ServerPlayer player) {
        resetMotionIsolation(player);
        player.moveTo(314.5, 66.0, 60.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(player, 0L);
        NomiService.evaluatePlayer(player, 1800L);
        NomiService.evaluatePlayer(player, 7200L);
        PlayerNomiState state = player.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        String zoneId = state.motion().lostZone();
        check.expect(state.motion().lostSince() == 1800L && state.motion().recoveryStage() == 4
                        && state.lostZoneCount(zoneId) == 1,
                "最終段fixture: 270秒経過で明示増強へ進む lostSince=" + state.motion().lostSince()
                        + " stage=" + state.motion().recoveryStage()
                        + " count=" + state.lostZoneCount(zoneId)
                        + " zone=" + zoneId);
        return new LostEpisode(zoneId, "dwell_90s", "");
    }

    private static LostEpisode verifyLoopAndSameZoneFinalStage(VerificationChecker check, MinecraftServer server, ServerPlayer player) {
        SmallEncounterData sharedEncounter = MolderMassService.data(server);
        sharedEncounter.transition(EncounterStateMachine.Phase.COMPLETED);
        sharedEncounter.unfinished(false);

        resetMotionIsolation(player);
        player.moveTo(314.5, 66.0, 16.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(player, 0L);
        player.moveTo(318.5, 66.0, 4.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(player, 20L);
        player.moveTo(314.5, 66.0, 16.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(player, 40L);
        check.expect(player.getData(UnderstoryAttachments.PLAYER_NOMI.get()).motion().lostSince() == 0L,
                "周回fixture: 消化済みの淀みではloop迷子を発火しない");

        sharedEncounter.transition(EncounterStateMachine.Phase.WAITING);
        sharedEncounter.unfinished(false);
        resetMotionIsolation(player);
        player.moveTo(314.5, 66.0, 16.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(player, 0L);
        player.moveTo(318.5, 66.0, 4.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(player, 20L);
        player.moveTo(314.5, 66.0, 16.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(player, 40L);
        PlayerNomiState first = player.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(first.motion().lostSince() == 40L
                        && "loop_silt".equals(first.motion().lostTrigger())
                        && ZONE_HUT.equals(first.motion().lostZone())
                        && first.lostZoneCount(ZONE_HUT) == 1,
                "周回fixture: 未消化淀みがある間の同一zone出戻りで迷子判定が始まる");
        player.moveTo(344.5, 66.0, 16.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(player, 60L);
        PlayerNomiState recovered = player.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(recovered.motion().lostSince() == 0L
                        && "env_represent".equals(recovered.lastRecoveryVia()),
                "周回fixture: 主線復帰で環境再提示viaが残る");

        player.moveTo(314.5, 66.0, 16.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(player, 80L);
        player.moveTo(318.5, 66.0, 4.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(player, 100L);
        player.moveTo(314.5, 66.0, 16.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(player, 120L);
        PlayerNomiState second = player.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(second.motion().lostSince() == 120L
                        && second.motion().recoveryStage() == 4
                        && second.lostZoneCount(ZONE_HUT) == 2,
                "周回fixture: 同一zone2回目で即時に最終段へ進む");
        player.moveTo(344.5, 66.0, 16.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(player, 140L);
        PlayerNomiState finalRecovered = player.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(finalRecovered.motion().lostSince() == 0L
                        && "final_stage".equals(finalRecovered.lastRecoveryVia()),
                "周回fixture: 最終段からの回復でfinal_stage viaが残る");
        return new LostEpisode(ZONE_HUT, "loop_silt", "final_stage");
    }

    private static void verifyRows(VerificationChecker check, MeasurementService service, ServerPlayer player,
                                   LostEpisode dwell, LostEpisode elapsedFinal, LostEpisode loop) {
        Path path = service.outputDirectory().resolve(service.sessionFileName(player));
        List<JsonObject> rows = readRows(path);
        check.expect(!rows.isEmpty(), "navigation fixtureのsession JSONLがある");
        check.expect(count(rows, MeasurementEvents.NAVIGATION_LOST_START) == 4,
                "滞留2件と周回2件のlost.startだけが出る count=" + count(rows, MeasurementEvents.NAVIGATION_LOST_START));
        check.expect(countData(rows, MeasurementEvents.NAVIGATION_LOST_START, "trigger_type", "dwell_90s") == 2
                        && countData(rows, MeasurementEvents.NAVIGATION_LOST_START, "trigger_type", "loop_silt") == 2,
                "lost.startのtrigger_typeが正典値へ分かれる");
        check.expect(countData(rows, MeasurementEvents.NAVIGATION_LOST_START, "zone_id", dwell.zoneId()) == 2
                        && countData(rows, MeasurementEvents.NAVIGATION_LOST_START, "zone_id", loop.zoneId()) == 2,
                "lost.startに発火zone_idが入る");
        check.expect(allHaveNonEmptyString(rows, MeasurementEvents.NAVIGATION_LOST_START, "zone_id")
                        && allHaveLong(rows, MeasurementEvents.NAVIGATION_LOST_START, "zone_fire_count"),
                "lost.startはzone_idとzone_fire_countを必ず持つ");

        check.expect(count(rows, MeasurementEvents.NAVIGATION_LOST_RECOVER) == 3,
                "3回の主線復帰でlost.recoverが出る count=" + count(rows, MeasurementEvents.NAVIGATION_LOST_RECOVER));
        check.expect(countData(rows, MeasurementEvents.NAVIGATION_LOST_RECOVER, "via", "device_compass") == 1
                        && countData(rows, MeasurementEvents.NAVIGATION_LOST_RECOVER, "via", "env_represent") == 1
                        && countData(rows, MeasurementEvents.NAVIGATION_LOST_RECOVER, "via", "final_stage") == 1,
                "lost.recoverのviaが回復段へ対応する");
        check.expect(countData(rows, MeasurementEvents.NAVIGATION_LOST_RECOVER, "duration_ticks", 1900L) == 1
                        && countData(rows, MeasurementEvents.NAVIGATION_LOST_RECOVER, "duration_ticks", 20L) == 2,
                "lost.recoverに発火から復帰までの時間が入る");
        check.expect(allHaveNonEmptyString(rows, MeasurementEvents.NAVIGATION_LOST_RECOVER, "zone_id")
                        && allHaveNonEmptyString(rows, MeasurementEvents.NAVIGATION_LOST_RECOVER, "trigger_type"),
                "lost.recoverは発火zoneとtriggerを保持する");

        check.expect(count(rows, MeasurementEvents.NAVIGATION_LOST_FINAL_STAGE) == 2,
                "270秒経過と同一zone2回目の2件だけfinal_stageが出る count=" + count(rows, MeasurementEvents.NAVIGATION_LOST_FINAL_STAGE));
        check.expect(hasDataPair(rows, MeasurementEvents.NAVIGATION_LOST_FINAL_STAGE,
                        "elapsed_threshold", true, "same_zone_second", false),
                "270秒経過のfinal_stage根拠が1行へ入る");
        check.expect(hasDataPair(rows, MeasurementEvents.NAVIGATION_LOST_FINAL_STAGE,
                        "same_zone_second", true, "elapsed_threshold", false),
                "同一zone2回目のfinal_stage根拠が1行へ入る");
        check.expect(hasDataPair(rows, MeasurementEvents.NAVIGATION_LOST_FINAL_STAGE,
                        "zone_id", loop.zoneId(), "zone_fire_count", 2L),
                "同一zone2回目のfinal_stageに発火zoneと2回目の回数が同じ行へ入る");
        check.expect(countData(rows, MeasurementEvents.NAVIGATION_LOST_FINAL_STAGE, "duration_ticks", 5400L) == 1
                        && countData(rows, MeasurementEvents.NAVIGATION_LOST_FINAL_STAGE, "duration_ticks", 0L) == 1,
                "final_stageに発火から到達までの時間が入る");
        check.expect(countData(rows, MeasurementEvents.NAVIGATION_LOST_FINAL_STAGE, "zone_id", elapsedFinal.zoneId()) == 1
                        && countData(rows, MeasurementEvents.NAVIGATION_LOST_FINAL_STAGE, "zone_id", loop.zoneId()) == 1
                        && countData(rows, MeasurementEvents.NAVIGATION_LOST_FINAL_STAGE, "zone_fire_count", 2L) == 1,
                "final_stageに発火zoneとzone別発火回数が入る");
    }

    private static void resetMotionIsolation(ServerPlayer player) {
        NomiService.clearObservedActivity(player);
        PlayerNomiState.Editor reset = player.getData(UnderstoryAttachments.PLAYER_NOMI.get()).edit();
        reset.setMotionInitialized(false);
        reset.setAnchor(0.0D, 0.0D);
        reset.setStillSince(0L);
        reset.setLastCell("");
        reset.setVisitedCells(List.of());
        reset.setTrailStarted(0L);
        reset.setLoopReentries(0);
        reset.setLostSince(0L);
        reset.setRecoveryStage(0);
        reset.setLostPosition(0.0D, 0.0D);
        reset.setLostZone("");
        reset.setLostTrigger("");
        reset.setTimerGameTime(0L);
        reset.setLastRecoveryVia("");
        reset.clearLostZoneCounts();
        reset.setMet(true);
        player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), reset.build());
    }

    private record LostEpisode(String zoneId, String triggerType, String via) {
    }

    private static Set<UUID> ownedNomiIds(ServerLevel level, ServerPlayer player) {
        Set<UUID> ids = new HashSet<>();
        net.minecraft.world.phys.AABB area = new net.minecraft.world.phys.AABB(
                -1024.0D, level.getMinBuildHeight(), -1024.0D, 1024.0D, level.getMaxBuildHeight(), 1024.0D);
        for (com.understory.nomi.NomiEntity nomi : level.getEntitiesOfClass(com.understory.nomi.NomiEntity.class, area,
                entity -> player.getUUID().equals(entity.getOwnerUUID()))) {
            ids.add(nomi.getUUID());
        }
        return ids;
    }

    private static void discardNewOwnedNomi(ServerLevel level, ServerPlayer player, Set<UUID> before) {
        net.minecraft.world.phys.AABB area = new net.minecraft.world.phys.AABB(
                -1024.0D, level.getMinBuildHeight(), -1024.0D, 1024.0D, level.getMaxBuildHeight(), 1024.0D);
        for (com.understory.nomi.NomiEntity nomi : level.getEntitiesOfClass(com.understory.nomi.NomiEntity.class, area,
                entity -> player.getUUID().equals(entity.getOwnerUUID()))) {
            if (!before.contains(nomi.getUUID())) {
                nomi.discard();
            }
        }
    }

    private static void registerInPlayerList(MinecraftServer server, ServerPlayer player) {
        try {
            java.lang.reflect.Field playersField = net.minecraft.server.players.PlayerList.class.getDeclaredField("players");
            playersField.setAccessible(true);
            java.lang.reflect.Field playersByUuidField = net.minecraft.server.players.PlayerList.class.getDeclaredField("playersByUUID");
            playersByUuidField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<ServerPlayer> players = (List<ServerPlayer>) playersField.get(server.getPlayerList());
            @SuppressWarnings("unchecked")
            Map<UUID, ServerPlayer> playersByUuid = (Map<UUID, ServerPlayer>) playersByUuidField.get(server.getPlayerList());
            if (!players.contains(player)) {
                players.add(player);
            }
            playersByUuid.putIfAbsent(player.getUUID(), player);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("VS43 playerlist fixture", e);
        }
    }

    private static void unregisterInPlayerList(MinecraftServer server, ServerPlayer player) {
        try {
            java.lang.reflect.Field playersField = net.minecraft.server.players.PlayerList.class.getDeclaredField("players");
            playersField.setAccessible(true);
            java.lang.reflect.Field playersByUuidField = net.minecraft.server.players.PlayerList.class.getDeclaredField("playersByUUID");
            playersByUuidField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<ServerPlayer> players = (List<ServerPlayer>) playersField.get(server.getPlayerList());
            @SuppressWarnings("unchecked")
            Map<UUID, ServerPlayer> playersByUuid = (Map<UUID, ServerPlayer>) playersByUuidField.get(server.getPlayerList());
            players.remove(player);
            playersByUuid.remove(player.getUUID(), player);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("VS43 playerlist restore", e);
        }
    }

    private static List<JsonObject> readRows(Path path) {
        try {
            if (!Files.exists(path)) {
                return List.of();
            }
            List<JsonObject> rows = new ArrayList<>();
            for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                if (!line.isBlank()) {
                    rows.add(JsonParser.parseString(line).getAsJsonObject());
                }
            }
            return rows;
        } catch (IOException e) {
            throw new IllegalStateException("measurement rows read", e);
        }
    }

    private static long count(List<JsonObject> rows, String event) {
        return rows.stream().filter(row -> event.equals(row.get("event").getAsString())).count();
    }

    private static long countData(List<JsonObject> rows, String event, String key, String value) {
        return rows.stream().filter(row -> event.equals(row.get("event").getAsString())
                && row.getAsJsonObject("data").has(key)
                && value.equals(row.getAsJsonObject("data").get(key).getAsString())).count();
    }

    private static long countData(List<JsonObject> rows, String event, String key, boolean value) {
        return rows.stream().filter(row -> event.equals(row.get("event").getAsString())
                && row.getAsJsonObject("data").has(key)
                && row.getAsJsonObject("data").get(key).getAsBoolean() == value).count();
    }

    private static long countData(List<JsonObject> rows, String event, String key, long value) {
        return rows.stream().filter(row -> event.equals(row.get("event").getAsString())
                && row.getAsJsonObject("data").has(key)
                && row.getAsJsonObject("data").get(key).getAsLong() == value).count();
    }

    private static boolean hasDataPair(List<JsonObject> rows, String event, String firstKey, Object firstValue,
                                       String secondKey, Object secondValue) {
        return rows.stream().filter(row -> event.equals(row.get("event").getAsString()))
                .anyMatch(row -> dataValueEquals(row, firstKey, firstValue) && dataValueEquals(row, secondKey, secondValue));
    }

    private static boolean dataValueEquals(JsonObject row, String key, Object value) {
        JsonObject data = row.getAsJsonObject("data");
        if (!data.has(key)) {
            return false;
        }
        if (value instanceof Boolean bool) {
            return data.get(key).getAsBoolean() == bool;
        }
        if (value instanceof Number number) {
            return data.get(key).getAsLong() == number.longValue();
        }
        return value.equals(data.get(key).getAsString());
    }

    private static boolean allHaveNonEmptyString(List<JsonObject> rows, String event, String key) {
        return rows.stream().filter(row -> event.equals(row.get("event").getAsString()))
                .allMatch(row -> row.getAsJsonObject("data").has(key)
                        && !row.getAsJsonObject("data").get(key).getAsString().isEmpty());
    }

    private static boolean allHaveLong(List<JsonObject> rows, String event, String key) {
        return rows.stream().filter(row -> event.equals(row.get("event").getAsString()))
                .allMatch(row -> row.getAsJsonObject("data").has(key)
                        && row.getAsJsonObject("data").get(key).isJsonPrimitive()
                        && row.getAsJsonObject("data").get(key).getAsJsonPrimitive().isNumber());
    }
}
