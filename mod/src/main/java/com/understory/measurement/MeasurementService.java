package com.understory.measurement;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerChapter01State;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.network.MeasurementClientHelloPayload;
import com.understory.network.MeasurementControlPayload;
import com.understory.network.MeasurementClientEventPayload;
import com.understory.world.ZoneResolver;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** HG-0107aのserver権威JSONL計測基盤。無効時は全public APIがno-op。 */
public final class MeasurementService {
    private static final Map<MinecraftServer, MeasurementService> SERVICES = new HashMap<>();
    private static final Pattern RAW_UUID = Pattern.compile(
            "(?<![0-9a-fA-F])[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}(?![0-9a-fA-F])");
    private static final int CLIENT_HELLO_TIMEOUT_TICKS = 100;
    private static final int SESSION_PENDING_ROW_CAPACITY = 1024;
    private static final Pattern INTERVENTION_KIND = Pattern.compile("verbal|hint|operation");
    private static final Pattern INTERVENTION_TARGET = Pattern.compile("none|[EATS]-[0-9]+");
    private static final Pattern SAFE_BUILD = Pattern.compile("[A-Za-z0-9._-]+");
    private static final java.util.Set<String> CONTROLLED_DATA_STRING_KEYS = java.util.Set.of(
            "source", "zone", "broadcast_id", "dimension_id", "shader_state", "a11y_status",
            "client_hello_state", "connection_type", "exit_dimension", "reason", "point", "mark", "kind", "target",
            "point_id", "phase", "tick_basis", "wall_basis", "mod_version", "commit_sha",
            "route", "owner_relation", "from", "to", "device_type", "cause", "killer", "killer_kind",
            "isle_id", "visit_kind", "site_id", "discovery_basis",
            "trigger_type", "zone_id", "via",
            "moment_id", "item_id", "category", "location_id", "origin_match", "origin_type", "owner_kind");
    private static final java.util.Set<String> CANONICAL_SHADER_NAMES = java.util.Set.of(
            "", "other", "complementary-reimagined", "bsl", "sildurs-vibrant");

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
            MeasurementGate.resetAfterServerStop();
        }
    }

    public synchronized void start() {
        if (started) {
            return;
        }
        started = true;
        MeasurementGate gate = MeasurementGate.get();
        config = gate.config();
        build = sanitizeBuild(MeasurementBuildInfo.get().build());
        seed = Long.toString(server.overworld().getSeed());
        broadcastRunId = Long.toString(System.currentTimeMillis(), 36);
        active = gate.active();
        for (String warning : config.warnings()) {
            TheUnderstory.LOGGER.warn("measurement disabled: {}", warning);
        }
        if (!active) {
            TheUnderstory.LOGGER.info("measurement inactive enabled={} property={} playtestBuild={}",
                    config.enabled(),
                    gate.propertyEnabled(),
                    gate.playtestBuild());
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


    /** 既存JSONLに同名eventがあるかを、server停止までのsessionキャッシュつきで調べる。measurement無効時はfalse。 */
    public synchronized boolean hasRecordedEvent(ServerPlayer player, String event) {
        if (!isActive()) {
            return false;
        }
        PlayerSession session = sessions.get(player.getUUID());
        if (session == null) {
            return false;
        }
        scanRecordedEvents(session);
        return session.recordedEvents.contains(event);
    }

    /** 個別層tester idの公開窓口。killer等へ生UUIDや表示名を出さないためだけに使う。 */
    public synchronized String pseudonymousId(UUID uuid) {
        start();
        return active ? config.testerFor(uuid, seed).testerId() : "unknown";
    }


    public synchronized String seedValue() {
        start();
        return seed;
    }

    private void scanRecordedEvents(PlayerSession session) {
        if (session.recordedEventsScanned) {
            return;
        }
        for (PlayerSession predecessor = session.predecessor; predecessor != null; predecessor = predecessor.predecessor) {
            scanRecordedEvents(predecessor);
            session.recordedEvents.addAll(predecessor.recordedEvents);
        }
        try {
            if (!Files.exists(session.path)) {
                session.recordedEventsScanned = true;
                return;
            }
            try (java.io.BufferedReader reader = Files.newBufferedReader(session.path, StandardCharsets.UTF_8)) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.isBlank()) {
                        continue;
                    }
                    try {
                        JsonObject row = JsonParser.parseString(line).getAsJsonObject();
                        if (row.has("event") && row.get("event").isJsonPrimitive()) {
                            session.recordedEvents.add(row.get("event").getAsString());
                        }
                    } catch (RuntimeException ignored) {
                        // 途中切断で半分だけ書かれた行はdedup根拠にしない。
                    }
                }
            }
            session.recordedEventsScanned = true;
        } catch (java.io.IOException e) {
            TheUnderstory.LOGGER.warn("measurement session scan failed path={}", session.path, e);
        }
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
        PlayerSession predecessor = existing != null && !existing.rejected && !existing.closed
                && (existing.probePending || !existing.initialized) ? existing : null;
        MeasurementConfig.StringTester tester = config.testerFor(uuid, seed);
        Path path = outputDirectory.resolve(tester.testerId() + "_" + tester.sessionId() + "_" + build + "_" + seedForFile(seed) + ".jsonl");
        MeasurementSessionFile.Probe probe = predecessor == null && awaitQuiescence(2000) ? MeasurementSessionFile.probe(path) : null;
        PlayerSession session = new PlayerSession(uuid, tester, path, probe, server.getTickCount());
        session.predecessor = predecessor;
        if (probe != null && (!probe.valid() || probe.closed())) {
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
        session.captureLoginSnapshot();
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
        completeLogout(session, player, reason);
    }

    private void completeLogout(PlayerSession session, ServerPlayer player, String reason) {
        updateSnapshot(session, player);
        if (session.helloPending) {
            initializeSession(session, player, "missing_disconnect", null);
        }
        if (!session.initialized) {
            session.pendingLogoutReason = reason;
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
        if (session.chapterClear && Level.OVERWORLD.equals(session.lastDimension)) {
            closeTerminalIfNeeded(session, player, "completed_logout");
        }
        writer.close(session.path);
    }

    public synchronized void tick() {
        if (!isActive()) {
            return;
        }
        for (PlayerSession session : List.copyOf(sessions.values())) {
            ServerPlayer player = server.getPlayerList().getPlayer(session.uuid);
            if (player != null) {
                updateSnapshot(session, player);
            }
            if (!preparePredecessors(session, false)) {
                continue;
            }
            if (!resolveProbeIfNeeded(session, player, false)) {
                continue;
            }
            if (session.helloPending && server.getTickCount() >= session.helloDeadlineTick) {
                initializeSession(session, player, "missing", null);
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
        // HG-0107aではtransportとwire validationだけを受ける。echoごとのdedup・event化はHG-0107g。
        if (!isActive() || !isValidEcho(payload)) {
            return;
        }
        PlayerSession session = sessions.get(player.getUUID());
        if (session != null && !session.rejected && !session.closed) {
            session.echoCount++;
        }
    }

    private static boolean isValidEcho(MeasurementClientEventPayload payload) {
        if (payload == null || payload.kind() == null
                || payload.primaryLong() < 0 || payload.secondaryLong() < 0
                || payload.intValue() < 0 || payload.intValue() > 100000) {
            return false;
        }
        String key = payload.resourceKey();
        boolean hasKey = key != null && !key.isEmpty();
        if (hasKey && (key.length() > 128 || ResourceLocation.tryParse(key) == null)) {
            return false;
        }
        return switch (payload.kind()) {
            case FPS_SAMPLE, UI_BIND_CLOSE -> !hasKey;
            case INSPECT_LORE, SE_FIRED, SYNC_ECHO -> hasKey;
        };
    }

    public synchronized boolean emit(ServerPlayer player, String event, JsonObject data) {
        if (!isActive() || !MeasurementEvents.isKnown(event)) {
            return false;
        }
        PlayerSession session = sessions.get(player.getUUID());
        if (session == null) {
            return false;
        }
        updateSnapshot(session, player);
        return writeEvent(session, player, event, data == null ? new JsonObject() : data.deepCopy(), "individual");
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

    public synchronized boolean recordIntervention(ServerPlayer player, String kind, String target) {
        if (!INTERVENTION_KIND.matcher(kind).matches() || !INTERVENTION_TARGET.matcher(target).matches()) {
            return false;
        }
        JsonObject data = new JsonObject();
        data.addProperty("kind", kind);
        data.addProperty("target", target);
        return emit(player, MeasurementEvents.OBSERVER_INTERVENTION, data);
    }

    public synchronized boolean recordSurveyPoint(ServerPlayer player, String pointId, String phase, String mark) {
        if (!java.util.Set.of("F1", "F2", "F3", "F4").contains(pointId)
                || !java.util.Set.of("start", "end").contains(phase)
                || !java.util.Set.of("live_observer", "posthoc", "form_ts").contains(mark)) {
            return false;
        }
        JsonObject data = new JsonObject();
        data.addProperty("point_id", pointId);
        data.addProperty("phase", phase);
        data.addProperty("mark", mark);
        return emit(player, MeasurementEvents.SURVEY_POINT, data);
    }

    /** operator close。完了条件を満たすならsession.end、満たさないならplayer.quitで閉じる。 */
    public synchronized boolean closeSession(ServerPlayer player) {
        if (!isActive()) {
            return false;
        }
        PlayerSession session = sessions.get(player.getUUID());
        if (session == null || session.rejected || session.closed) {
            return false;
        }
        updateSnapshot(session, player);
        if (session.helloPending) {
            initializeSession(session, player, "missing", null);
        }
        if (!session.initialized) {
            return false;
        }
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
        if (session.probePending) {
            if (session.deferredHelloState == null) {
                session.deferredHelloState = helloState;
                session.deferredHello = hello == null ? null : hello.deepCopy();
            }
            return;
        }
        session.helloPending = false;
        session.initialized = true;
        if (session.probe.empty()) {
            writeEventAt(session, player, MeasurementEvents.SESSION_META, sessionMetaData(helloState, hello), "individual", session.loginWallMs, session.loginTick, true);
        }
        writeEventAt(session, player, MeasurementEvents.CONFIG_STATE, configStateData(hello, helloState), "individual", session.loginWallMs, session.loginTick, true);
        JsonObject login = new JsonObject();
        login.addProperty("client_hello_state", helloState);
        login.addProperty("connection_type", server.isDedicatedServer() ? "dedicated" : "integrated");
        login.addProperty("session_length_ms", 0L);
        writeEventAt(session, player, MeasurementEvents.SESSION_LOGIN, login, "individual", session.loginWallMs, session.loginTick, true);
        for (JsonObject pending : session.pendingRows) {
            writeRow(session, pending);
        }
        session.pendingRows.clear();
        session.logoutWritten = false;
        session.deferredHelloState = null;
        session.deferredHello = null;
        String pendingLogoutReason = session.pendingLogoutReason;
        if (pendingLogoutReason != null) {
            session.pendingLogoutReason = null;
            completeLogout(session, null, pendingLogoutReason);
        }
    }

    private boolean preparePredecessors(PlayerSession session, boolean force) {
        if (session.predecessor == null) {
            return true;
        }
        List<PlayerSession> chain = new ArrayList<>();
        for (PlayerSession predecessor = session.predecessor; predecessor != null; predecessor = predecessor.predecessor) {
            chain.add(predecessor);
        }
        for (int i = chain.size() - 1; i >= 0; i--) {
            if (!settlePredecessor(chain.get(i), force)) {
                return false;
            }
        }
        for (PlayerSession predecessor : chain) {
            session.recordedEvents.addAll(predecessor.recordedEvents);
        }
        session.predecessor = null;
        return true;
    }

    private boolean settlePredecessor(PlayerSession predecessor, boolean force) {
        if (predecessor.probePending) {
            resolveProbeIfNeeded(predecessor, null, force);
            if (predecessor.probePending) {
                return false;
            }
        }
        if (predecessor.rejected || predecessor.closed) {
            return true;
        }
        if (!predecessor.initialized) {
            if (predecessor.helloPending && (force || server.getTickCount() >= predecessor.helloDeadlineTick)) {
                initializeSession(predecessor, null, force ? "missing_disconnect" : "missing", null);
            }
            if (!predecessor.initialized) {
                return false;
            }
        }
        if (!predecessor.logoutWritten) {
            String reason = predecessor.pendingLogoutReason == null ? "player_logout" : predecessor.pendingLogoutReason;
            predecessor.pendingLogoutReason = null;
            completeLogout(predecessor, null, reason);
        }
        return predecessor.logoutWritten || predecessor.closed || predecessor.rejected;
    }

    private boolean resolveProbeIfNeeded(PlayerSession session, ServerPlayer player, boolean force) {
        if (!session.probePending) {
            return true;
        }
        if (!force && server.getTickCount() < session.nextProbeTick) {
            return false;
        }
        session.nextProbeTick = server.getTickCount() + 20;
        if (!awaitQuiescence(force ? 2000 : 100)) {
            return false;
        }
        MeasurementSessionFile.Probe probe = MeasurementSessionFile.probe(session.path);
        session.completeProbe(probe);
        if (!probe.valid() || probe.closed()) {
            session.rejected = true;
            session.pendingRows.clear();
            warnOperators("measurement session file rejected for " + session.tester.testerId() + " / " + session.tester.sessionId());
            TheUnderstory.LOGGER.warn("measurement session file rejected path={} valid={} closed={}", session.path, probe.valid(), probe.closed());
            return false;
        }
        if (session.deferredHelloState != null) {
            initializeSession(session, player, session.deferredHelloState, session.deferredHello);
        }
        return !session.rejected;
    }

    private JsonObject sessionMetaData(String helloState, JsonObject hello) {
        JsonObject data = new JsonObject();
        data.addProperty("schema_version", 1);
        data.addProperty("client_hello_state", helloState);
        data.addProperty("measurement_enabled", true);
        data.addProperty("mod_version", MeasurementBuildInfo.get().modVersion());
        data.addProperty("commit_sha", MeasurementBuildInfo.get().commitSha());
        data.addProperty("output_dir_configured", true);
        data.addProperty("writer_queue_capacity", MeasurementWriter.QUEUE_CAPACITY);
        if (hello != null) {
            copyHelloFields(hello, data);
        } else {
            data.addProperty("shader_state", "unknown");
            data.addProperty("shader_name", "");
            data.addProperty("render_distance", -1);
            data.addProperty("subtitles_enabled", false);
            data.addProperty("a11y_status", "not_implemented");
        }
        return data;
    }

    private static void copyHelloFields(JsonObject hello, JsonObject target) {
        for (String key : java.util.List.of("shader_state", "shader_name", "render_distance", "subtitles_enabled", "a11y_status")) {
            if (hello.has(key)) {
                target.add(key, hello.get(key));
            }
        }
    }

    private JsonObject configStateData(JsonObject hello, String helloState) {
        JsonObject data = new JsonObject();
        if (hello != null) {
            copyHelloFields(hello, data);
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
        String shaderName = canonicalShaderName(payload.shaderName(), shaderState);
        if (shaderName == null) {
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

    private static String canonicalShaderName(String rawName, String shaderState) {
        if (!"on".equals(shaderState)) {
            return "";
        }
        String raw = rawName == null ? "" : rawName.trim();
        if (raw.length() > 64 || RAW_UUID.matcher(raw).find()) {
            return null;
        }
        String normalized = raw.toLowerCase(Locale.ROOT).replace('_', '-').replace(' ', '-');
        if (normalized.endsWith(".zip")) {
            normalized = normalized.substring(0, normalized.length() - 4);
        }
        if (normalized.contains("complementary") && normalized.contains("reimagined")) {
            return "complementary-reimagined";
        }
        if (normalized.contains("bsl")) {
            return "bsl";
        }
        if (normalized.contains("sildur") && normalized.contains("vibrant")) {
            return "sildurs-vibrant";
        }
        return "other";
    }

    private boolean writeEvent(PlayerSession session, ServerPlayer player, String event, JsonObject data) {
        return writeEvent(session, player, event, data, "individual");
    }

    private boolean writeEvent(PlayerSession session, ServerPlayer player, String event, JsonObject data, String layer) {
        return writeEventAt(session, player, event, data, layer, 0L, -1);
    }

    private boolean writeEventAt(PlayerSession session, ServerPlayer player, String event, JsonObject data, String layer,
                                 long wallMs, int tick) {
        return writeEventAt(session, player, event, data, layer, wallMs, tick, false);
    }

    private boolean writeEventAt(PlayerSession session, ServerPlayer player, String event, JsonObject data, String layer,
                                 long wallMs, int tick, boolean useLoginSnapshot) {
        if (session.rejected || session.closed) {
            return false;
        }
        JsonObject row = baseRow(session.tester.testerId(), session.tester.sessionId(), player, session, event, data, layer, wallMs, tick, useLoginSnapshot);
        if (containsPrivacyLeak(row)) {
            session.privacyDropCount++;
            TheUnderstory.LOGGER.warn("measurement row dropped for privacy guard event={}", event);
            return false;
        }
        if (!session.initialized) {
            if (session.pendingRows.size() >= SESSION_PENDING_ROW_CAPACITY) {
                session.bufferedDropCount++;
                if (session.bufferedDropCount == 1) {
                    TheUnderstory.LOGGER.warn("measurement session pending row buffer is full; dropping new rows until probe/hello recovery");
                }
                return false;
            }
            session.pendingRows.add(row);
            session.recordedEvents.add(event);
            return true;
        }
        writeRow(session, row);
        session.recordedEvents.add(event);
        return true;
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
        return baseRow(testerId, sessionId, player, session, event, data, eventLayer, 0L, -1);
    }

    private JsonObject baseRow(String testerId, String sessionId, ServerPlayer player, PlayerSession session,
                               String event, JsonObject data, String eventLayer, long wallMs, int tick) {
        return baseRow(testerId, sessionId, player, session, event, data, eventLayer, wallMs, tick, false);
    }

    private JsonObject baseRow(String testerId, String sessionId, ServerPlayer player, PlayerSession session,
                               String event, JsonObject data, String eventLayer, long wallMs, int tick, boolean useLoginSnapshot) {
        JsonObject row = new JsonObject();
        JsonObject ts = new JsonObject();
        ts.addProperty("tick", tick >= 0 ? tick : server.getTickCount());
        ts.addProperty("wall_ms", wallMs > 0L ? wallMs : System.currentTimeMillis());
        row.add("ts", ts);
        row.addProperty("event", event);
        row.addProperty("tester_id", testerId);
        row.addProperty("session_id", sessionId);
        row.addProperty("build", build);
        row.addProperty("seed", seed);
        ResourceKey<Level> dimension = session != null
                ? (useLoginSnapshot && session.loginDimension != null ? session.loginDimension : session.lastDimension)
                : player != null ? player.level().dimension() : null;
        BlockPos pos = session != null
                ? (useLoginSnapshot && session.loginPos != null ? session.loginPos : session.lastPos)
                : player != null ? player.blockPosition() : null;
        if (dimension == null) {
            row.add("dim", JsonNull.INSTANCE);
        } else {
            String dimCategory = ZoneResolver.layer(dimension);
            row.addProperty("dim", dimCategory);
            if ("other".equals(dimCategory)) {
                data.addProperty("dimension_id", dimensionName(dimension));
            }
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
            String zone = session != null
                    ? (useLoginSnapshot && session.loginZone != null ? session.loginZone : session.zone)
                    : ZoneResolver.resolve(server, dimension, pos, player == null ? null : player.getUUID());
            data.addProperty("zone", zone);
        }
        data.addProperty("source", MeasurementEvents.source(event));
        row.add("data", data);
        return row;
    }

    private boolean containsPrivacyLeak(JsonElement element) {
        return containsPrivacyLeak(element, null, false);
    }

    private boolean containsPrivacyLeak(JsonElement element, String key, boolean insideData) {
        if (element == null || element.isJsonNull()) {
            return false;
        }
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
            String value = element.getAsString();
            if (RAW_UUID.matcher(value).find() || value.length() > 256) {
                return true;
            }
            if ("shader_name".equals(key) && insideData) {
                return !CANONICAL_SHADER_NAMES.contains(value);
            }
            if (!insideData || CONTROLLED_DATA_STRING_KEYS.contains(key)) {
                return false;
            }
            for (ServerPlayer online : server.getPlayerList().getPlayers()) {
                String name = online.getGameProfile().getName();
                if (!name.isEmpty() && containsNameToken(value, name)) {
                    return true;
                }
            }
            return false;
        }
        if (element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            for (JsonElement child : array) {
                if (containsPrivacyLeak(child, key, insideData)) {
                    return true;
                }
            }
            return false;
        }
        if (element.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                String childKey = entry.getKey();
                if ((childKey.equals("winner_name") || childKey.equals("killer_name") || childKey.equals("player_name")
                        || childKey.equals("real_name") || childKey.equals("discord_name") || childKey.equals("chat_message") || childKey.equals("last_message"))
                        && entry.getValue().isJsonPrimitive() && !entry.getValue().getAsString().isEmpty()) {
                    return true;
                }
                boolean childInsideData = insideData || "data".equals(childKey);
                if (containsPrivacyLeak(entry.getValue(), childKey, childInsideData)) {
                    return true;
                }
            }
        }
        return false;
    }

    static boolean containsNameToken(String value, String name) {
        int index = value.indexOf(name);
        while (index >= 0) {
            int before = index - 1;
            int after = index + name.length();
            boolean beforeBoundary = before < 0 || !isNamePart(value.charAt(before));
            boolean afterBoundary = after >= value.length() || !isNamePart(value.charAt(after));
            if (beforeBoundary && afterBoundary) {
                return true;
            }
            index = value.indexOf(name, index + 1);
        }
        return false;
    }

    private static boolean isNamePart(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    private void closeTerminalIfNeeded(PlayerSession session, ServerPlayer player, String closeReason) {
        if (session.closed || session.terminalWritten) {
            return;
        }
        updateSnapshot(session, player);
        boolean completed = session.chapterClear && Level.OVERWORLD.equals(session.lastDimension);
        long length = Math.max(0L, System.currentTimeMillis() - session.loginWallMs);
        JsonObject terminal = new JsonObject();
        terminal.addProperty("session_length_ms", length);
        terminal.addProperty("writer_queue_size", writer.maxQueueLength());
        terminal.addProperty("writer_dropped_events", writer.droppedCount());
        terminal.addProperty("privacy_dropped", session.privacyDropCount);
        terminal.addProperty("buffered_dropped_events", session.bufferedDropCount);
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
        for (PlayerSession session : List.copyOf(sessions.values())) {
            if (preparePredecessors(session, true)) {
                resolveProbeIfNeeded(session, null, true);
            }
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
        boolean quiescent = awaitQuiescence(2000);
        MeasurementSessionFile.Probe probe = quiescent
                ? MeasurementSessionFile.probe(path)
                : new MeasurementSessionFile.Probe(true, false, false, false, false, -1L);
        serverLog = new ServerLog(path, probe, !probe.valid());
        if (!probe.valid()) {
            warnOperators("measurement SERVER log rejected");
            return;
        }
        if (probe.empty()) {
            JsonObject meta = baseRow("SERVER", "SERVER", null, null, MeasurementEvents.SESSION_META, sessionMetaData("not_applicable", null), "shared");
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
        private MeasurementSessionFile.Probe probe;
        private boolean probePending;
        private int nextProbeTick;
        private String deferredHelloState;
        private JsonObject deferredHello;
        private String pendingLogoutReason;
        private PlayerSession predecessor;
        private boolean rejected;
        private boolean closed;
        private boolean initialized;
        private boolean helloPending;
        private int helloDeadlineTick;
        private boolean logoutWritten;
        private boolean terminalWritten;
        private boolean needsLeadingNewline;
        private long loginWallMs;
        private final int loginTick;
        private ResourceKey<Level> lastDimension;
        private BlockPos lastPos;
        private ResourceKey<Level> loginDimension;
        private BlockPos loginPos;
        private String loginZone;
        private String zone = "unknown";
        private boolean chapterClear;
        private boolean recordedEventsScanned;
        private final Set<String> recordedEvents = new HashSet<>();
        private int privacyDropCount;
        private int bufferedDropCount;
        private int echoCount;
        private final List<JsonObject> pendingRows = new ArrayList<>();

        private PlayerSession(UUID uuid, MeasurementConfig.StringTester tester, Path path, MeasurementSessionFile.Probe probe, int loginTick) {
            this.uuid = uuid;
            this.tester = tester;
            this.path = path;
            this.probe = probe;
            this.probePending = probe == null;
            this.nextProbeTick = loginTick + 20;
            this.needsLeadingNewline = probe != null && probe.exists() && !probe.empty() && !probe.endsWithNewline();
            this.loginWallMs = System.currentTimeMillis();
            this.loginTick = loginTick;
        }

        private void completeProbe(MeasurementSessionFile.Probe completedProbe) {
            probe = completedProbe;
            probePending = false;
            needsLeadingNewline = completedProbe.exists() && !completedProbe.empty() && !completedProbe.endsWithNewline();
        }

        private void captureLoginSnapshot() {
            loginDimension = lastDimension;
            loginPos = lastPos;
            loginZone = zone;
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
