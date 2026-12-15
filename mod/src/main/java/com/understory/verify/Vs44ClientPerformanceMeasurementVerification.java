package com.understory.verify;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerMeasurementState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.measurement.MeasurementEvents;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.measurement.MeasurementService;
import com.understory.network.MeasurementClientEventPayload;
import com.understory.network.MeasurementClientHelloPayload;
import com.understory.network.MeasurementControlPayload;
import com.understory.network.MeasurementSyncMarkerPayload;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** HG-0107g/VS-44：client echo・性能・同期計測を隔離worldで確認する。 */
public final class Vs44ClientPerformanceMeasurementVerification {
    private static final UUID PLAYER_A = UUID.fromString("0b8f02b7-ec13-3923-b6aa-b5d6268c4e67");
    private static final String PLAYER_NAME = "scene_start";
    private static boolean started;
    private static boolean finished;
    private static boolean fatal;
    private static boolean detached;
    private static VerificationChecker check;
    private static ServerPlayer player;
    private static PlayerMeasurementState measurementBefore;
    private static long syncEventId;
    private static final TicketType<ChunkPos> TRANSFER_TICKET = TicketType.create(
            "understory_vs44_transfer", java.util.Comparator.comparingLong(ChunkPos::toLong));
    private static final List<ChunkPos> transferTicketChunks = new ArrayList<>();

    private Vs44ClientPerformanceMeasurementVerification() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs44verify", "false")) || finished) {
            return;
        }
        int tick = event.getServer().getTickCount();
        if (!started && tick >= 20) {
            started = true;
            start(event.getServer());
        }
        if (!started || finished) {
            return;
        }
        if (fatal && tick >= 21) {
            finish(event.getServer());
            return;
        }
        MeasurementService service = MeasurementService.of(event.getServer());
        if (player != null) {
            if (tick == 40) {
                service.handleEcho(player, echo(MeasurementClientEventPayload.EchoKind.UI_BIND_CLOSE,
                        0L, 0L, 0, false, ""));
            } else if (tick == 101) {
                verifyFirstWindow(event.getServer(), service);
                ageFpsCache(service);
            } else if (tick >= 201 && !detached) {
                verifySecondWindowAndDetach(event.getServer(), service);
            }
        }
        if (detached && tick >= 301) {
            finish(event.getServer());
        }
    }

    private static void start(MinecraftServer server) {
        check = new VerificationChecker("VS44", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
        MeasurementService service = MeasurementService.of(server);
        if (!service.isActive()) {
            check.expect(server.getCommands().getDispatcher().getRoot().getChild("understory_measure") == null,
                    "measurement inactive時はclient performance fixtureを起動しない");
            fatal = true;
            return;
        }
        try {
            ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
            if (country == null) {
                throw new IllegalStateException("country dimension missing");
            }
            player = VerificationPlayers.realPlayer(country, PLAYER_A, PLAYER_NAME);
            country.addNewPlayer(player);
            registerInPlayerList(server, player);
            measurementBefore = player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get());
            ChannelAttributes.getOrCreateAdHocChannels(player.connection.getConnection()).add(MeasurementControlPayload.TYPE.id());
            ChannelAttributes.getOrCreateAdHocChannels(player.connection.getConnection()).add(MeasurementSyncMarkerPayload.TYPE.id());
            ChannelAttributes.getOrCreateAdHocChannels(player.connection.getConnection()).add(MeasurementClientEventPayload.TYPE.id());
            service.handlePlayerLogin(player);
            service.handleClientHello(player, new MeasurementClientHelloPayload("unknown", "", 8, true, "not_implemented", false));

            service.handleEcho(player, echo(MeasurementClientEventPayload.EchoKind.FPS_SAMPLE,
                    0L, 0L, 60, false, ""));
            service.handleEcho(player, echo(MeasurementClientEventPayload.EchoKind.FPS_SAMPLE,
                    0L, 0L, 61, false, ""));
            service.handleEcho(player, echo(MeasurementClientEventPayload.EchoKind.FPS_SAMPLE,
                    0L, 0L, 1001, false, ""));
            service.handleEcho(player, new MeasurementClientEventPayload(999, 0L, 0L, 0, false, ""));

            service.handleEcho(player, echo(MeasurementClientEventPayload.EchoKind.INSPECT_LORE,
                    0L, 0L, 1, false, "stick"));
            service.emitInspectLore(player, "minecraft:stick", "self", "server_pickup_proxy");

            service.handleEcho(player, echo(MeasurementClientEventPayload.EchoKind.SE_FIRED,
                    0L, 0L, 0, true, "understory:ui.page.turn"));
            service.handleEcho(player, echo(MeasurementClientEventPayload.EchoKind.SE_FIRED,
                    0L, 0L, 0, false, "understory:not_a_measurement_sound"));
            service.handleEcho(player, echo(MeasurementClientEventPayload.EchoKind.SE_FIRED,
                    0L, 0L, 0, false, "understory:ui.page.open"));
            service.handleEcho(player, echo(MeasurementClientEventPayload.EchoKind.SE_FIRED,
                    0L, 0L, 0, false, "understory:ui.page.close"));
            service.handleEcho(player, echo(MeasurementClientEventPayload.EchoKind.SE_FIRED,
                    0L, 0L, 0, false, "understory:world.bin.insert"));

            syncEventId = service.sendSyncMarker(List.of(player), "scene_start");
            check.expect(syncEventId > 0L, "sync markerに単調なevent_idが採番される");
            service.handleEcho(player, echo(MeasurementClientEventPayload.EchoKind.SYNC_ECHO,
                    syncEventId, 0L, 7, false, "scene_start"));

            service.handleEcho(player, echo(MeasurementClientEventPayload.EchoKind.UI_BIND_CLOSE,
                    0L, 0L, 0, false, ""));
            MeasurementGameplayService.recordUiBindOpen(player, false, 2, 4);
            net.minecraft.core.BlockPos transferTarget = player.blockPosition().offset(1024, 0, 1024);
            service.beginTransferBurst(player, "dustbin_self", country.dimension(), System.nanoTime());
            service.noteTransferBurstDestination(player, transferTarget);
            ChunkPos transferChunk = new ChunkPos(transferTarget);
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    ChunkPos chunkPos = new ChunkPos(transferChunk.x + dx, transferChunk.z + dz);
                    country.getChunkSource().addRegionTicket(TRANSFER_TICKET, chunkPos, 0, chunkPos);
                    transferTicketChunks.add(chunkPos);
                    country.getChunk(chunkPos.x, chunkPos.z);
                }
            }
            MeasurementGameplayService.recordForeignWorldgenStaging(server, 5_000_000L);
        } catch (Exception e) {
            fatal = true;
            check.expect(false, "VS44 fixture setupで例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-44] setup exception", e);
        }
    }

    private static MeasurementClientEventPayload echo(MeasurementClientEventPayload.EchoKind kind, long primaryLong,
                                                      long secondaryLong, int intValue, boolean flag, String resourceKey) {
        return MeasurementClientEventPayload.of(kind, primaryLong, secondaryLong, intValue, flag, resourceKey);
    }

    private static void verifyFirstWindow(MinecraftServer server, MeasurementService service) {
        check.expect(service.awaitQuiescence(5000), "VS44 first window writer quiescent");
        List<JsonObject> rows = readRows(service.outputDirectory().resolve(service.sessionFileName(player)));
        JsonObject perf = latest(rows, MeasurementEvents.PERF_MSPT);
        check.expect(perf != null, "100 tick窓のperf.msptが出る");
        if (perf != null) {
            JsonObject data = perf.getAsJsonObject("data");
            check.expect(data.has("mspt") && data.get("mspt").getAsDouble() >= 0.0D
                            && data.has("p95_mspt") && data.has("max_mspt")
                            && data.has("window_ticks") && data.get("window_ticks").getAsInt() > 0
                            && data.has("scene_tag") && !data.get("scene_tag").getAsString().isEmpty(),
                    "perf.msptにmspt/p95/max/window/scene_tagが入る");
            check.expect(data.has("fps") && data.get("fps").isJsonPrimitive() && data.get("fps").getAsInt() == 60,
                    "fps cache有効時はclient echoのfpsが入る fps=" + data.get("fps"));
            check.expect(data.has("echo_drop_unknown_kind") && data.get("echo_drop_unknown_kind").getAsInt() == 1,
                    "未知enum echoがdrop計測へ残る");
            check.expect(data.has("echo_drop_invalid_value") && data.get("echo_drop_invalid_value").getAsInt() == 1,
                    "範囲外fpsがdrop計測へ残る invalid=" + data.get("echo_drop_invalid_value"));
            check.expect(data.has("echo_drop_unknown_sound") && data.get("echo_drop_unknown_sound").getAsInt() == 1,
                    "catalog外soundがdrop計測へ残る");
            check.expect(data.has("echo_drop_rate_limited") && data.get("echo_drop_rate_limited").getAsInt() == 1,
                    "過剰fps echoがrate limit dropへ残る");
            check.expect(data.has("echo_drop_unmatched_ui_close") && data.get("echo_drop_unmatched_ui_close").getAsInt() == 1,
                    "open無しui closeがdrop計測へ残る");
            check.expect(data.has("echo_accepted_events") && data.get("echo_accepted_events").getAsInt() == 10,
                    "transport validationを通ったechoがaccepted計測へ残る accepted=" + data.get("echo_accepted_events")
                            + " fps=" + data.get("echo_accepted_fps_sample")
                            + " ui=" + data.get("echo_accepted_ui_bind_close")
                            + " lore=" + data.get("echo_accepted_inspect_lore")
                            + " se=" + data.get("echo_accepted_se_fired")
                            + " sync=" + data.get("echo_accepted_sync_echo"));
        }

        List<JsonObject> uiOpen = rows(rows, MeasurementEvents.UI_BIND_OPEN);
        List<JsonObject> uiClose = rows(rows, MeasurementEvents.UI_BIND_CLOSE);
        check.expect(uiOpen.size() == 1 && uiClose.size() == 1,
                "ui.bind open/closeが1組だけ出る open=" + uiOpen.size() + " close=" + uiClose.size());
        if (uiOpen.size() == 1 && uiClose.size() == 1) {
            JsonObject openData = uiOpen.get(0).getAsJsonObject("data");
            JsonObject closeData = uiClose.get(0).getAsJsonObject("data");
            check.expect(openData.has("open_instance")
                            && closeData.has("open_instance")
                            && openData.get("open_instance").getAsLong() == closeData.get("open_instance").getAsLong()
                            && closeData.get("dwell_ms").getAsLong() > 0L
                            && closeData.get("read_only").getAsBoolean(),
                    "ui.bind.closeがopen instance・dwell・read_onlyと突合できる");
        }

        List<JsonObject> inspect = rows(rows, MeasurementEvents.INSPECT_LORE);
        check.expect(inspect.size() == 1
                        && "client_hover".equals(inspect.get(0).getAsJsonObject("data").get("source").getAsString())
                        && "self".equals(inspect.get(0).getAsJsonObject("data").get("owner").getAsString())
                        && "minecraft:stick".equals(inspect.get(0).getAsJsonObject("data").get("item_id").getAsString()),
                "inspect.loreはclient hoverを残しserver pickup proxyを5秒dedupする count=" + inspect.size());

        List<JsonObject> sound = rows(rows, MeasurementEvents.SE_FIRED);
        check.expect(sound.size() == 4
                        && "understory:ui.page.turn".equals(sound.get(0).getAsJsonObject("data").get("sound_id").getAsString())
                        && sound.get(0).getAsJsonObject("data").get("subtitle_shown").getAsBoolean()
                        && "ui".equals(sound.get(0).getAsJsonObject("data").get("layer").getAsString()),
                "se.firedがcatalog layerとsubtitle証拠を持ち同tick burstを落とさない count=" + sound.size());

        List<JsonObject> sync = rows(rows, MeasurementEvents.MULTI_EVENT_SYNC);
        check.expect(sync.size() == 1, "sync echoがmulti.event.syncへ変換される count=" + sync.size());
        if (sync.size() == 1) {
            JsonObject data = sync.get(0).getAsJsonObject("data");
            check.expect(data.get("event_id").getAsLong() == syncEventId
                            && "scene_start".equals(data.get("marker_kind").getAsString())
                            && "server_clock_estimate".equals(data.get("recv_ts_source").getAsString())
                            && data.get("server_echo_recv_ms").getAsLong() >= data.get("server_fire_ms").getAsLong()
                            && data.get("recv_ts").getAsLong() >= data.get("server_fire_ms").getAsLong()
                            && data.get("recv_ts").getAsLong() <= data.get("server_echo_recv_ms").getAsLong()
                            && data.get("client_apply_delay_ms").getAsLong() == 7L
                            && data.get("sync_error_bound_ms").getAsLong() >= 0L,
                    "multi.event.syncがserver単調時計・RTT・error boundを持つ");
        }

        List<JsonObject> transferPerf = rows(rows, MeasurementEvents.PERF_GEN);
        check.expect(transferPerf.size() == 1
                        && "transfer_burst_wall_latency".equals(transferPerf.get(0).getAsJsonObject("data").get("measurement_kind").getAsString())
                        && transferPerf.get(0).getAsJsonObject("data").get("wall_ms").getAsDouble() > 0.0D
                        && transferPerf.get(0).getAsJsonObject("data").get("ms_per_chunk").isJsonNull()
                        && transferPerf.get(0).getAsJsonObject("data").has("new_chunk_count")
                        && transferPerf.get(0).getAsJsonObject("data").get("new_chunk_count").isJsonPrimitive()
                        && transferPerf.get(0).getAsJsonObject("data").get("new_chunk_count").getAsInt() > 0
                        && transferPerf.get(0).getAsJsonObject("data").get("load_complete").getAsBoolean()
                        && "complete".equals(transferPerf.get(0).getAsJsonObject("data").get("completion_state").getAsString()),
                "transfer burstが到着後tickと周辺chunk完了までのwall latencyをms_per_chunk偽装なしで出る count=" + transferPerf.size());
        List<JsonObject> serverRows = serverRows(server, service);
        check.expect(serverRows.stream().anyMatch(row -> MeasurementEvents.PERF_GEN.equals(row.get("event").getAsString())
                        && "foreign_worldgen_staging_wall".equals(row.getAsJsonObject("data").get("measurement_kind").getAsString())
                        && row.getAsJsonObject("data").get("ms_per_chunk").isJsonNull()
                        && row.getAsJsonObject("data").has("work_ticks")),
                "foreign worldgen staging wall latencyが100 tick集約でSERVERログへ出る");
        check.expect(serverRows.stream().anyMatch(row -> MeasurementEvents.PERF_GEN.equals(row.get("event").getAsString())
                        && "edge_land_build_wall".equals(row.getAsJsonObject("data").get("measurement_kind").getAsString())
                        && row.getAsJsonObject("data").get("ms_per_chunk").isJsonNull()),
                "主要な同期生成経路wall timeがSERVERログへ出る");
    }

    private static void verifySecondWindowAndDetach(MinecraftServer server, MeasurementService service) {
        detached = true;
        try {
            check.expect(service.awaitQuiescence(5000), "VS44 second window writer quiescent");
            List<JsonObject> rows = readRows(service.outputDirectory().resolve(service.sessionFileName(player)));
            List<JsonObject> perfRows = rows(rows, MeasurementEvents.PERF_MSPT);
            check.expect(perfRows.size() >= 2, "perf.msptが複数窓で出る count=" + perfRows.size());
            if (perfRows.size() >= 2) {
                JsonObject latestData = perfRows.get(perfRows.size() - 1).getAsJsonObject("data");
                check.expect(latestData.has("fps") && latestData.get("fps").isJsonNull(),
                        "fps cache TTL切れではfpsがnullになる fps=" + latestData.get("fps"));
            }
            check.expect(measurementBefore != null
                            && measurementBefore.equals(player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get())),
                    "client/performance計測はPlayerMeasurementStateを書き換えない");
        } catch (Exception e) {
            check.expect(false, "VS44 second window verificationで例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-44] second window exception", e);
        } finally {
            try {
                if (player != null) {
                    if (measurementBefore != null) {
                        player.setData(UnderstoryAttachments.PLAYER_MEASUREMENT.get(), measurementBefore);
                    }
                    unregisterInPlayerList(server, player);
                    player.discard();
                    player = null;
                }
                releaseTransferTickets(server);
            } catch (Exception e) {
                check.expect(false, "VS44状態を復元できる");
                TheUnderstory.LOGGER.error("[VS-44] restore exception", e);
            }
        }
    }

    private static void finish(MinecraftServer server) {
        if (finished) {
            return;
        }
        finished = true;
        if (check == null) {
            check = new VerificationChecker("VS44", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
        }
        MeasurementService service = MeasurementService.of(server);
        try {
            if (!fatal) {
                check.expect(service.awaitQuiescence(5000), "VS44 final writer quiescent");
                check.expect(serverRows(server, service).stream().anyMatch(row -> MeasurementEvents.PERF_MSPT.equals(row.get("event").getAsString())
                                && row.getAsJsonObject("data").get("fps").isJsonNull()
                                && "server".equals(row.getAsJsonObject("data").get("scene_tag").getAsString())),
                        "player不在時のperf.msptがSERVERログへfps nullで出る");
            }
        } catch (Exception e) {
            check.expect(false, "VS44 final verificationで例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-44] final exception", e);
        } finally {
            try {
                if (player != null) {
                    if (measurementBefore != null) {
                        player.setData(UnderstoryAttachments.PLAYER_MEASUREMENT.get(), measurementBefore);
                    }
                    unregisterInPlayerList(server, player);
                    player.discard();
                    player = null;
                }
                releaseTransferTickets(server);
            } catch (Exception e) {
                check.expect(false, "VS44状態を復元できる");
                TheUnderstory.LOGGER.error("[VS-44] restore exception", e);
            }
        }
        check.finish("vs44");
    }

    private static void releaseTransferTickets(MinecraftServer server) {
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (country != null) {
            for (ChunkPos chunkPos : transferTicketChunks) {
                country.getChunkSource().removeRegionTicket(TRANSFER_TICKET, chunkPos, 0, chunkPos);
            }
        }
        transferTicketChunks.clear();
    }

    private static void ageFpsCache(MeasurementService service) {
        try {
            java.lang.reflect.Field sessionsField = MeasurementService.class.getDeclaredField("sessions");
            sessionsField.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<UUID, Object> sessions = (Map<UUID, Object>) sessionsField.get(service);
            Object session = sessions.get(player.getUUID());
            java.lang.reflect.Field fpsNanos = session.getClass().getDeclaredField("lastFpsNanos");
            fpsNanos.setAccessible(true);
            fpsNanos.setLong(session, System.nanoTime() - 11_000_000_000L);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("VS44 fps cache fixture", e);
        }
    }

    private static JsonObject latest(List<JsonObject> rows, String event) {
        for (int i = rows.size() - 1; i >= 0; i--) {
            if (event.equals(rows.get(i).get("event").getAsString())) {
                return rows.get(i);
            }
        }
        return null;
    }

    private static List<JsonObject> rows(List<JsonObject> rows, String event) {
        List<JsonObject> matches = new ArrayList<>();
        for (JsonObject row : rows) {
            if (event.equals(row.get("event").getAsString())) {
                matches.add(row);
            }
        }
        return matches;
    }

    private static List<JsonObject> serverRows(MinecraftServer server, MeasurementService service) {
        try {
            if (!Files.isDirectory(service.outputDirectory())) {
                return List.of();
            }
            try (var stream = Files.list(service.outputDirectory())) {
                Path serverLog = stream.filter(path -> path.getFileName().toString().startsWith("SERVER_SERVER_"))
                        .findFirst().orElse(null);
                return serverLog == null ? List.of() : readRows(serverLog);
            }
        } catch (IOException e) {
            throw new IllegalStateException("VS44 server rows read", e);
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
            throw new IllegalStateException("VS44 playerlist fixture", e);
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
            throw new IllegalStateException("VS44 playerlist restore", e);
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
}
