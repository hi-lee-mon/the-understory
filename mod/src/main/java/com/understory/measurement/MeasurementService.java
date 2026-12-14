package com.understory.measurement;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerChapter01State;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.network.MeasurementClientHelloPayload;
import com.understory.network.MeasurementControlPayload;
import com.understory.network.MeasurementClientEventPayload;
import com.understory.world.ZoneResolver;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** HG-0107aのserver権威JSONL計測基盤。無効時は全public APIがno-op。 */
public final class MeasurementService {
    private static final Map<MinecraftServer, MeasurementService> SERVICES = new HashMap<>();
    private static final Pattern RAW_UUID = Pattern.compile(
            "\\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\\b");
    private static final int CLIENT_HELLO_TIMEOUT_TICKS = 100;
    private static final Pattern INTERVENTION_KIND = Pattern.compile("verbal|hint|operation");
    private static final Pattern INTERVENTION_TARGET = Pattern.compile("none|[EATS]-[0-9]+");
    private static final Pattern SAFE_BUILD = Pattern.compile("[A-Za-z0-9._-]+");

    private final MinecraftServer server;
    private MeasurementConfig config = MeasurementConfig.disabled("");
    private MeasurementWriter writer;
    private Path outputDirectory;
    private boolean active;
    private boolean started;
    private String build = "dev";
    private String seed = "0";
    private final Map<UUID, PlayerSession> sessions = new HashMap<>();
    private ServerLog serverLog;
    private long broadcastSequence;
    private String broadcastRunId = "0";

    private MeasurementService(MinecraftServer server) {
        this.server = server;
    }

    public static synchronized MeasurementService of(MinecraftServer server) {
        return SERVICES.computeIfAbsent(server, MeasurementService::new);
    }

    public static void onServerStarted(ServerStartedEvent event) {
        of(event.getServer()).start();
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        of(event.getServer()).tick();
    }

    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            of(player.getServer()).handlePlayerLogin(player);
        }
    }

    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            of(player.getServer()).handlePlayerLogout(player, "player_logout");
        }
    }

    public static void onServerStopping(ServerStoppingEvent event) {
        of(event.getServer()).stopSessions();
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        synchronized (MeasurementService.class) {
            MeasurementService service = SERVICES.remove(event.getServer());
            if (service != null) {
                service.shutdownWriter();
            }
        }
    }

    public synchronized void start() {
        if (started) {
            return;
        }
        started = true;
        Path configPath = net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("understory-measurement.json");
        config = MeasurementConfig.load(configPath);
        build = sanitizeBuild(MeasurementBuildInfo.get().build());
        seed = Long.toString(server.overworld().getSeed());
        broadcastRunId = Long.toString(System.currentTimeMillis(), 36);
        active = config.enabled()
                && Boolean.parseBoolean(System.getProperty("understory.measurement.playtest", "false"))
                && MeasurementBuildInfo.get().playtestBuild();
        for (String warning : config.warnings()) {
            TheUnderstory.LOGGER.warn("measurement disabled: {}", warning);
        }
        if (!active) {
            TheUnderstory.LOGGER.info("measurement inactive enabled={} property={} playtestBuild={}",
                    config.enabled(),
                    Boolean.parseBoolean(System.getProperty("understory.measurement.playtest", "false")),
                    MeasurementBuildInfo.get().playtestBuild());
            return;
        }
        outputDirectory = net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve(config.outputDir()).normalize();
        writer = new MeasurementWriter();
        TheUnderstory.LOGGER.info("measurement active output={} build={}", outputDirectory, build);
    }

    public boolean isActive() {
        start();
        return active;
    }

    public Path outputDirectory() {
        return outputDirectory;
    }

    public boolean awaitQuiescence(long timeoutMillis) {
        return writer == null || writer.awaitQuiescence(timeoutMillis);
    }

    public synchronized void handlePlayerLogin(ServerPlayer player) {
        if (!isActive()) {
            return;
        }
        UUID uuid = player.getUUID();
        PlayerSession existing = sessions.get(uuid);
        if (existing != null && existing.closed) {
            return;
        }
        MeasurementConfig.StringTester tester = config.testerFor(uuid, seed);
        Path path = outputDirectory.resolve(tester.testerId() + "_" + tester.sessionId() + "_" + build + "_" + seedForFile(seed) + ".jsonl");
        MeasurementSessionFile.Probe probe = MeasurementSessionFile.probe(path);
        PlayerSession session = new PlayerSession(uuid, tester, path, probe);
        if (!probe.valid() || probe.closed()) {
            session.rejected = true;
            sessions.put(uuid, session);
            warnOperators("measurement session file rejected for " + tester.testerId() + " / " + tester.sessionId());
            TheUnderstory.LOGGER.warn("measurement session file rejected path={} valid={} closed={}", path, probe.valid(), probe.closed());
            return;
        }
        boolean supported = NetworkRegistry.hasChannel(player.connection, MeasurementControlPayload.TYPE.id());
        session.helloPending = supported;
        session.helloDeadlineTick = server.getTickCount() + CLIENT_HELLO_TIMEOUT_TICKS;
        sessions.put(uuid, session);
        updateSnapshot(session, player);
        if (!supported) {
            initializeSession(session, player, "unsupported", null);
        } else {
            sendControl(player);
        }
        JsonObject join = new JsonObject();
        join.addProperty("player_count", server.getPlayerList().getPlayerCount());
        emit(player, MeasurementEvents.MULTI_PLAYER_JOIN, join);
    }

    public synchronized void handlePlayerLogout(ServerPlayer player, String reason) {
        if (!isActive()) {
            return;
        }
        PlayerSession session = sessions.get(player.getUUID());
        if (session == null || session.rejected || session.closed) {
            return;
        }
        updateSnapshot(session, player);
        if (session.helloPending) {
            initializeSession(session, player, "missing_disconnect", null);
        }
        if (!session.initialized) {
            return;
        }
        if (session.logoutWritten) {
            return;
        }
        {
            JsonObject data = new JsonObject();
            data.addProperty("exit_dimension", dimensionName(session.lastDimension));
            data.addProperty("session_length_ms", Math.max(0L, System.currentTimeMillis() - session.loginWallMs));
            data.addProperty("reason", reason);
            data.addProperty("player_count", Math.max(0, server.getPlayerList().getPlayerCount() - 1));
            writeEvent(session, player, MeasurementEvents.SESSION_LOGOUT, data);
            session.logoutWritten = true;
        }
        JsonObject leave = new JsonObject();
        leave.addProperty("player_count", Math.max(0, server.getPlayerList().getPlayerCount() - 1));
        writeEvent(session, player, MeasurementEvents.MULTI_PLAYER_LEAVE, leave);
        if (session.chapterClear && session.lastDimension == Level.OVERWORLD) {
            closeTerminalIfNeeded(session, player, "completed_logout");
        }
        writer.close(session.path);
    }

    public synchronized void tick() {
        if (!isActive()) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            PlayerSession session = sessions.get(player.getUUID());
            if (session != null) {
                updateSnapshot(session, player);
                if (session.helloPending && server.getTickCount() >= session.helloDeadlineTick) {
                    initializeSession(session, player, "missing", null);
                }
            }
        }
    }

    public synchronized void handleClientHello(ServerPlayer player, MeasurementClientHelloPayload payload) {
        if (!isActive()) {
            return;
        }
        PlayerSession session = sessions.get(player.getUUID());
        if (session == null || session.rejected || session.closed) {
            return;
        }
        JsonObject hello = validatedHello(payload);
        if (hello == null) {
            return;
        }
        updateSnapshot(session, player);
        if (session.helloPending) {
            initializeSession(session, player, "received", hello);
            return;
        }
        if (payload.configUpdate() && session.initialized) {
            JsonObject data = configStateData(hello, "received");
            writeEvent(session, player, MeasurementEvents.CONFIG_STATE, data);
        }
    }

    public synchronized void handleEcho(ServerPlayer player, MeasurementClientEventPayload payload) {
        // HG-0107aではtransportだけを受ける。echoごとのdedup・event化はHG-0107g。
        if (!isActive()) {
            return;
        }
        PlayerSession session = sessions.get(player.getUUID());
        if (session != null) {
            session.echoCount++;
        }
    }

    public synchronized void emit(ServerPlayer player, String event, JsonObject data) {
        if (!isActive() || !MeasurementEvents.isKnown(event)) {
            return;
        }
        PlayerSession session = sessions.get(player.getUUID());
        if (session == null) {
            return;
        }
        updateSnapshot(session, player);
        writeEvent(session, player, event, data == null ? new JsonObject() : data.deepCopy(), "individual");
    }

    private void emitWithLayer(ServerPlayer player, String event, JsonObject data, String layer) {
        if (!isActive() || !MeasurementEvents.isKnown(event)) {
            return;
        }
        PlayerSession session = sessions.get(player.getUUID());
        if (session == null) {
            return;
        }
        updateSnapshot(session, player);
        writeEvent(session, player, event, data == null ? new JsonObject() : data.deepCopy(), layer);
    }

    public synchronized void emitShared(List<ServerPlayer> recipients, String event, JsonObject data) {
        if (!isActive() || !MeasurementEvents.isKnown(event) || recipients.isEmpty()) {
            return;
        }
        String broadcastId = "b" + broadcastRunId + "-" + (++broadcastSequence);
        Map<UUID, ServerPlayer> uniqueRecipients = new LinkedHashMap<>();
        for (ServerPlayer player : recipients) {
            uniqueRecipients.putIfAbsent(player.getUUID(), player);
        }
        for (ServerPlayer player : uniqueRecipients.values()) {
            JsonObject copy = data == null ? new JsonObject() : data.deepCopy();
            copy.addProperty("broadcast_id", broadcastId);
            emitWithLayer(player, event, copy, "shared");
        }
    }

    public synchronized void emitServer(String event, JsonObject data) {
        if (!isActive() || !MeasurementEvents.isKnown(event)) {
            return;
        }
        ensureServerLog();
        if (serverLog == null || serverLog.rejected) {
            return;
        }
        JsonObject row = baseRow("SERVER", "SERVER", null, null, event, data == null ? new JsonObject() : data.deepCopy(), "shared");
        writeServerRow(row);
    }

    public synchronized void recordIntervention(ServerPlayer player, String kind, String target) {
        if (!INTERVENTION_KIND.matcher(kind).matches() || !INTERVENTION_TARGET.matcher(target).matches()) {
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("kind", kind);
        data.addProperty("target", target);
        emit(player, MeasurementEvents.OBSERVER_INTERVENTION, data);
    }

    public synchronized void recordSurveyPoint(ServerPlayer player, String pointId, String phase, String mark) {
        if (!java.util.Set.of("F1", "F2", "F3", "F4").contains(pointId)
                || !java.util.Set.of("start", "end").contains(phase)
                || !java.util.Set.of("live_observer", "posthoc", "form_ts").contains(mark)) {
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("point_id", pointId);
        data.addProperty("phase", phase);
        data.addProperty("mark", mark);
        emit(player, MeasurementEvents.SURVEY_POINT, data);
    }

    /** operator close。完了条件を満たすならsession.end、満たさないならplayer.quitで閉じる。 */
    public synchronized boolean closeSession(ServerPlayer player) {
        if (!isActive()) {
            return false;
        }
        PlayerSession session = sessions.get(player.getUUID());
        if (session == null || session.rejected || session.closed || !session.initialized) {
            return false;
        }
        updateSnapshot(session, player);
        closeTerminalIfNeeded(session, player, "operator_close");
        writer.close(session.path);
        return session.closed;
    }

    public synchronized String sessionFileName(ServerPlayer player) {
        MeasurementConfig.StringTester tester = config.testerFor(player.getUUID(), seed);
        return tester.testerId() + "_" + tester.sessionId() + "_" + build + "_" + seedForFile(seed) + ".jsonl";
    }

    private void initializeSession(PlayerSession session, ServerPlayer player, String helloState, JsonObject hello) {
        if (session.initialized) {
            return;
        }
        session.helloPending = false;
        session.initialized = true;
        if (session.probe.empty()) {
            writeEvent(session, player, MeasurementEvents.SESSION_META, sessionMetaData(helloState));
        }
        writeEvent(session, player, MeasurementEvents.CONFIG_STATE, configStateData(hello, helloState));
        JsonObject login = new JsonObject();
        login.addProperty("client_hello_state", helloState);
        login.addProperty("connection_type", server.isDedicatedServer() ? "dedicated" : "integrated");
        login.addProperty("session_length_ms", 0L);
        writeEvent(session, player, MeasurementEvents.SESSION_LOGIN, login);
        for (JsonObject pending : session.pendingRows) {
            writeRow(session, pending);
        }
        session.pendingRows.clear();
        session.logoutWritten = false;
    }

    private JsonObject sessionMetaData(String helloState) {
        JsonObject data = new JsonObject();
        data.addProperty("schema_version", 1);
        data.addProperty("client_hello_state", helloState);
        data.addProperty("measurement_enabled", true);
        data.addProperty("mod_version", MeasurementBuildInfo.get().modVersion());
        data.addProperty("commit_sha", MeasurementBuildInfo.get().commitSha());
        return data;
    }

    private JsonObject configStateData(JsonObject hello, String helloState) {
        JsonObject data = new JsonObject();
        if (hello != null) {
            data = hello.deepCopy();
        } else {
            data.addProperty("shader_state", "unknown");
            data.addProperty("shader_name", "");
            data.addProperty("render_distance", -1);
            data.addProperty("subtitles_enabled", false);
            data.addProperty("a11y_status", "not_implemented");
        }
        data.addProperty("client_hello_state", helloState);
        data.addProperty("measurement_enabled", true);
        data.addProperty("output_dir_configured", true);
        data.addProperty("writer_healthy", writer == null || writer.writeFailureCount() == 0);
        return data;
    }

    private JsonObject validatedHello(MeasurementClientHelloPayload payload) {
        String shaderState = payload.shaderState();
        if (!shaderState.equals("on") && !shaderState.equals("off") && !shaderState.equals("unknown")) {
            return null;
        }
        String shaderName = payload.shaderName() == null ? "" : payload.shaderName();
        if (shaderName.length() > 64 || RAW_UUID.matcher(shaderName).find()) {
            return null;
        }
        int renderDistance = payload.renderDistance();
        if (renderDistance < 0 || renderDistance > 64) {
            return null;
        }
        String a11y = payload.a11yStatus();
        if (!a11y.equals("not_implemented") && !a11y.equals("none") && !a11y.equals("enabled")) {
            return null;
        }
        JsonObject hello = new JsonObject();
        hello.addProperty("shader_state", shaderState);
        hello.addProperty("shader_name", shaderName);
        hello.addProperty("render_distance", renderDistance);
        hello.addProperty("subtitles_enabled", payload.subtitlesEnabled());
        hello.addProperty("a11y_status", a11y);
        return hello;
    }

    private void writeEvent(PlayerSession session, ServerPlayer player, String event, JsonObject data) {
        writeEvent(session, player, event, data, "individual");
    }

    private void writeEvent(PlayerSession session, ServerPlayer player, String event, JsonObject data, String layer) {
        if (session.rejected || session.closed) {
            return;
        }
        JsonObject row = baseRow(session.tester.testerId(), session.tester.sessionId(), player, session, event, data, layer);
        if (containsPrivacyLeak(row)) {
            session.privacyDropCount++;
            TheUnderstory.LOGGER.warn("measurement row dropped for privacy guard event={}", event);
            return;
        }
        if (!session.initialized) {
            session.pendingRows.add(row);
            return;
        }
        writeRow(session, row);
    }

    private void writeRow(PlayerSession session, JsonObject row) {
        String line = row.toString();
        if (session.needsLeadingNewline) {
            line = "\n" + line;
            session.needsLeadingNewline = false;
        }
        writer.write(session.path, line);
    }

    private JsonObject baseRow(String testerId, String sessionId, ServerPlayer player, PlayerSession session,
                               String event, JsonObject data, String eventLayer) {
        JsonObject row = new JsonObject();
        JsonObject ts = new JsonObject();
        ts.addProperty("tick", server.getTickCount());
        ts.addProperty("wall_ms", System.currentTimeMillis());
        row.add("ts", ts);
        row.addProperty("event", event);
        row.addProperty("tester_id", testerId);
        row.addProperty("session_id", sessionId);
        row.addProperty("build", build);
        row.addProperty("seed", seed);
        ResourceKey<Level> dimension = session != null ? session.lastDimension : player != null ? player.level().dimension() : null;
        BlockPos pos = session != null ? session.lastPos : player != null ? player.blockPosition() : null;
        String dimCategory = ZoneResolver.layer(dimension);
        row.addProperty("dim", dimCategory);
        if ("other".equals(dimCategory)) {
            data.addProperty("dimension_id", dimensionName(dimension));
        }
        if (pos == null) {
            row.add("pos", JsonNull.INSTANCE);
        } else {
            JsonObject posObject = new JsonObject();
            posObject.addProperty("x", pos.getX());
            posObject.addProperty("y", pos.getY());
            posObject.addProperty("z", pos.getZ());
            row.add("pos", posObject);
        }
        row.addProperty("layer", eventLayer);
        if (!data.has("zone") && pos != null) {
            data.addProperty("zone", session != null ? session.zone : ZoneResolver.resolve(server, dimension, pos, player == null ? null : player.getUUID()));
        }
        data.addProperty("source", MeasurementEvents.source(event));
        row.add("data", data);
        return row;
    }

    private boolean containsPrivacyLeak(JsonElement element) {
        if (element == null || element.isJsonNull()) {
            return false;
        }
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            String value = element.getAsString();
            if (RAW_UUID.matcher(value).find() || value.length() > 256) {
                return true;
            }
            for (ServerPlayer online : server.getPlayerList().getPlayers()) {
                String name = online.getGameProfile().getName();
                if (!name.isEmpty() && value.contains(name)) {
                    return true;
                }
            }
            return false;
        }
        if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            for (JsonElement child : array) {
                if (containsPrivacyLeak(child)) {
                    return true;
                }
            }
            return false;
        }
        if (element.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                String key = entry.getKey();
                if ((key.equals("winner_name") || key.equals("killer_name") || key.equals("player_name")
                        || key.equals("real_name") || key.equals("discord_name") || key.equals("chat_message") || key.equals("last_message"))
                        && entry.getValue().isJsonPrimitive() && !entry.getValue().getAsString().isEmpty()) {
                    return true;
                }
                if (containsPrivacyLeak(entry.getValue())) {
                    return true;
                }
            }
        }
        return false;
    }

    private void closeTerminalIfNeeded(PlayerSession session, ServerPlayer player, String closeReason) {
        if (session.closed || session.terminalWritten) {
            return;
        }
        updateSnapshot(session, player);
        boolean completed = session.chapterClear && session.lastDimension == Level.OVERWORLD;
        long length = Math.max(0L, System.currentTimeMillis() - session.loginWallMs);
        JsonObject terminal = new JsonObject();
        terminal.addProperty("session_length_ms", length);
        terminal.addProperty("writer_max_queue", writer.maxQueueLength());
        terminal.addProperty("writer_dropped", writer.droppedCount());
        terminal.addProperty("privacy_dropped", session.privacyDropCount);
        if (completed) {
            terminal.addProperty("reason", closeReason);
            writeEvent(session, player, MeasurementEvents.SESSION_END, terminal);
        } else {
            terminal.addProperty("point", session.zone);
            terminal.addProperty("mark", closeReason.equals("logout") ? "logout" : "operator_confirmed");
            terminal.addProperty("needs_reason_classification", true);
            writeEvent(session, player, MeasurementEvents.PLAYER_QUIT, terminal);
        }
        session.terminalWritten = true;
        session.closed = true;
    }

    private void updateSnapshot(PlayerSession session, ServerPlayer player) {
        if (player == null) {
            return;
        }
        session.lastDimension = player.level().dimension();
        session.lastPos = player.blockPosition().immutable();
        session.zone = ZoneResolver.resolve(player);
        PlayerChapter01State chapter = player.getData(UnderstoryAttachments.PLAYER_CHAPTER01.get());
        session.chapterClear = chapter.chapter01RecordWritten() || !chapter.chapter01Ending().isEmpty();
    }

    private void stopSessions() {
        if (!isActive()) {
            shutdownWriter();
            return;
        }
        for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
            handlePlayerLogout(player, "server_stop");
        }
        shutdownWriter();
    }

    private void shutdownWriter() {
        MeasurementWriter target = writer;
        if (target != null) {
            target.shutdownAndDrain();
        }
        writer = null;
        active = false;
    }

    private void ensureServerLog() {
        if (serverLog != null) {
            return;
        }
        Path path = outputDirectory.resolve("SERVER_SERVER_" + build + "_" + seedForFile(seed) + ".jsonl");
        MeasurementSessionFile.Probe probe = MeasurementSessionFile.probe(path);
        serverLog = new ServerLog(path, probe, !probe.valid());
        if (!probe.valid()) {
            warnOperators("measurement SERVER log rejected");
            return;
        }
        if (probe.empty()) {
            JsonObject meta = baseRow("SERVER", "SERVER", null, null, MeasurementEvents.SESSION_META, sessionMetaData("not_applicable"), "shared");
            writeServerRow(meta);
        }
    }

    private void writeServerRow(JsonObject row) {
        if (serverLog.rejected || containsPrivacyLeak(row)) {
            return;
        }
        String line = row.toString();
        if (serverLog.needsLeadingNewline) {
            line = "\n" + line;
            serverLog.needsLeadingNewline = false;
        }
        writer.write(serverLog.path, line);
    }

    private void sendControl(ServerPlayer player) {
        if (!NetworkRegistry.hasChannel(player.connection, MeasurementControlPayload.TYPE.id())) {
            return;
        }
        PacketDistributor.sendToPlayer(player, new MeasurementControlPayload(true, build));
    }

    private void warnOperators(String message) {
        TheUnderstory.LOGGER.warn(message);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.createCommandSourceStack().hasPermission(2)) {
                player.sendSystemMessage(net.minecraft.network.chat.Component.literal("[understory-measurement] " + message));
            }
        }
    }

    private static String dimensionName(ResourceKey<Level> dimension) {
        return dimension == null ? "unknown" : dimension.location().toString();
    }

    private static String sanitizeBuild(String value) {
        return value != null && !value.contains("..") && SAFE_BUILD.matcher(value).matches() ? value : "dev";
    }

    private static String seedForFile(String seed) {
        return seed.startsWith("-") ? "m" + seed.substring(1) : seed;
    }

    private static final class PlayerSession {
        private final UUID uuid;
        private final MeasurementConfig.StringTester tester;
        private final Path path;
        private final MeasurementSessionFile.Probe probe;
        private boolean rejected;
        private boolean closed;
        private boolean initialized;
        private boolean helloPending;
        private int helloDeadlineTick;
        private boolean logoutWritten;
        private boolean terminalWritten;
        private boolean needsLeadingNewline;
        private long loginWallMs;
        private ResourceKey<Level> lastDimension;
        private BlockPos lastPos;
        private String zone = "unknown";
        private boolean chapterClear;
        private int privacyDropCount;
        private int echoCount;
        private final List<JsonObject> pendingRows = new ArrayList<>();

        private PlayerSession(UUID uuid, MeasurementConfig.StringTester tester, Path path, MeasurementSessionFile.Probe probe) {
            this.uuid = uuid;
            this.tester = tester;
            this.path = path;
            this.probe = probe;
            this.needsLeadingNewline = probe.exists() && !probe.empty() && !probe.endsWithNewline();
            this.loginWallMs = System.currentTimeMillis();
        }
    }

    private static final class ServerLog {
        private final Path path;
        private final MeasurementSessionFile.Probe probe;
        private final boolean rejected;
        private boolean needsLeadingNewline;

        private ServerLog(Path path, MeasurementSessionFile.Probe probe, boolean rejected) {
            this.path = path;
            this.probe = probe;
            this.rejected = rejected;
            this.needsLeadingNewline = probe.exists() && !probe.empty() && !probe.endsWithNewline();
        }
    }
}
