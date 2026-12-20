package com.understory.verify;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.understory.attachment.PlayerChapter01State;
import com.understory.attachment.PlayerChapterStates;
import com.understory.attachment.PlayerMeasurementState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.measurement.MeasurementEvents;
import com.understory.measurement.MeasurementService;
import com.understory.measurement.MeasurementSessionFile;
import com.understory.network.MeasurementClientEventPayload;
import com.understory.network.MeasurementClientHelloPayload;
import com.understory.network.MeasurementControlPayload;
import com.understory.network.MeasurementSyncMarkerPayload;
import com.understory.world.ZoneResolver;
import com.understory.world.SharedWorldStateData;
import com.understory.foreign.ForeignWorldData;
import com.understory.discard.DiscardSiteService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.registration.ChannelAttributes;
import net.neoforged.neoforge.network.registration.NetworkChannel;
import net.neoforged.neoforge.network.registration.NetworkPayloadSetup;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** HG-0107a：session file・gate・zone・privacy境界の自動fixture。 */
public final class Vs39MeasurementFoundationVerification {
    private static final UUID PLAYER_A = UUID.fromString("9f037e09-c0cb-3564-9bb9-efaa6e53acce");
    private static final UUID PLAYER_B = UUID.fromString("1447f002-ec41-3987-8f56-c3c664c90fab");
    private static final UUID PLAYER_C = UUID.fromString("6aeec188-d377-326b-8072-ae0176e8bb24");
    private static final UUID PLAYER_D = UUID.fromString("7f37c623-4f0d-4f0d-9f8e-1a2b3c4d5e6f");
    private static final UUID PLAYER_E = UUID.fromString("8a48d734-5f1e-4f1e-9f8e-2b3c4d5e6f70");
    private static final UUID PLAYER_F = UUID.fromString("9a59d834-6f2e-4f2e-9f8e-3b4c5d6e7f80");
    private static boolean tickStarted;

    private Vs39MeasurementFoundationVerification() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs39verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 20) {
            return;
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    private static void runVerification(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS39", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
        MeasurementService service = MeasurementService.of(server);
        boolean measurementActive = service.isActive();
        check.expect(MeasurementEvents.catalogSize() == 49, "canonical event catalog has 49 events");
        if (!measurementActive) {
            check.expect(server.getCommands().getDispatcher().getRoot().getChild("understory_measure") == null,
                    "operator command is absent when any measurement gate is off");
            ServerPlayer echoPlayer = VerificationPlayers.realPlayer(server.overworld(), PLAYER_A, "MeasureA");
            service.handleEcho(echoPlayer, MeasurementClientEventPayload.of(
                    MeasurementClientEventPayload.EchoKind.FPS_SAMPLE, 0L, 0L, 60, false, ""));
            check.expect(service.outputDirectory() == null,
                    "measurement inactive時はclient echo payloadがno-opで出力先を作らない");
            check.expect(measurementPayloadsRegistered() == com.understory.MeasurementRuntime.measurementCollectionAvailable(),
                    "measurement payload登録有無はplaytest build境界と一致する");
            echoPlayer.discard();
            check.finish("vs39");
            return;
        }
        check.expect(server.getCommands().getDispatcher().getRoot().getChild("understory_measure") != null,
                "operator command exists only in active playtest build");
        check.expect(measurementPayloadsRegistered() && com.understory.MeasurementRuntime.measurementCollectionAvailable(),
                "measurement payloadはplaytest buildでnetwork登録される");

        check.expect("village".equals(ZoneResolver.resolve(server, UnderstoryLevelStems.THE_UNDERSTORY_LEVEL, new BlockPos(-80, 65, 0), null)),
                "zone resolver village region");
        check.expect("moonlit_islet".equals(ZoneResolver.resolve(server, UnderstoryLevelStems.THE_UNDERSTORY_LEVEL, new BlockPos(330, 64, 125), null)),
                "zone resolver auxiliary reef is single place");
        check.expect("moon_forest:twice_discarded_storage".equals(ZoneResolver.resolve(server, UnderstoryLevelStems.THE_UNDERSTORY_LEVEL, new BlockPos(318, 64, 4), null)),
                "zone resolver nearest anchor");
        check.expect("country:unzoned".equals(ZoneResolver.resolve(server, UnderstoryLevelStems.THE_UNDERSTORY_LEVEL, new BlockPos(1000, 64, 1000), null)),
                "zone resolver unzoned country");
        ForeignWorldData foreign = server.overworld().getDataStorage()
                .computeIfAbsent(ForeignWorldData.factory(), ForeignWorldData.DATA_NAME);
        CompoundTag foreignSnapshot = foreign.save(new CompoundTag(), server.registryAccess());
        foreign.putSite("foreign_personal_" + PLAYER_A, ForeignWorldData.KIND_FOREIGN, new BlockPos(500, 70, 500), 8, 0, PLAYER_A);
        String foreignZone = ZoneResolver.resolve(server, net.minecraft.world.level.Level.OVERWORLD, new BlockPos(500, 70, 500), PLAYER_A);
        check.expect("foreign:personal_self".equals(foreignZone) && !foreignZone.contains(PLAYER_A.toString()),
                "foreign personal zone hides owner uuid");

        SharedWorldStateData shared = DiscardSiteService.sharedData(server);
        Long priorCommunal = shared.communalPlotAssignments().get(PLAYER_A);
        Long priorOwn = shared.discardSiteAssignments().get(PLAYER_A);
        shared.assignCommunalPlot(PLAYER_A, new BlockPos(0, 68, -20).asLong());
        shared.assignDiscardSite(PLAYER_A, new BlockPos(-20, 68, 40).asLong());
        check.expect("communal_plot".equals(ZoneResolver.resolve(server, UnderstoryLevelStems.THE_UNDERSTORY_LEVEL, new BlockPos(1, 68, -20), PLAYER_A)),
                "communal plot and own discard site are distinct communal");
        check.expect("own_discard_site".equals(ZoneResolver.resolve(server, UnderstoryLevelStems.THE_UNDERSTORY_LEVEL, new BlockPos(-20, 68, 40), PLAYER_A)),
                "communal plot and own discard site are distinct own");

        PlayerMeasurementState measurementState = PlayerMeasurementState.EMPTY
                .withMoment("m_test")
                .incrementIsleVisit("moonlit_islet")
                .withForeignDiscovery("foreign_test")
                .withCurrentIsle("moonlit_islet")
                .openUiBind(12345L);
        CompoundTag stateTag = measurementState.toTag();
        stateTag.putString("future_unknown", "keep");
        PlayerMeasurementState roundTripped = PlayerMeasurementState.fromTag(stateTag);
        check.expect(roundTripped.firedMoments().contains("m_test")
                        && roundTripped.isleVisits().getOrDefault("moonlit_islet", 0) == 1
                        && roundTripped.foreignDiscoveries().contains("foreign_test")
                        && "moonlit_islet".equals(roundTripped.currentIsle())
                        && roundTripped.uiBindOpen()
                        && !roundTripped.unknownFields().isEmpty(),
                "player measurement attachment roundtrip preserves unknown fields");
        CompoundTag malformedStateTag = measurementState.toTag();
        malformedStateTag.putString("isle_visits", "corrupted");
        PlayerMeasurementState malformedRoundTripped = PlayerMeasurementState.fromTag(malformedStateTag);
        check.expect(malformedRoundTripped.toTag().getTagType("isle_visits") == net.minecraft.nbt.Tag.TAG_STRING,
                "player measurement attachment preserves malformed known field as raw");
        PlayerMeasurementState repaired = malformedRoundTripped.incrementIsleVisit("moonlit_islet");
        check.expect(repaired.toTag().getTagType("isle_visits") == net.minecraft.nbt.Tag.TAG_COMPOUND
                        && repaired.isleVisits().getOrDefault("moonlit_islet", 0) == 1,
                "player measurement typed update repairs malformed field instead of losing update");
        CompoundTag badMomentTag = measurementState.toTag();
        net.minecraft.nbt.ListTag badMoments = new net.minecraft.nbt.ListTag();
        badMoments.add(net.minecraft.nbt.IntTag.valueOf(7));
        badMomentTag.put("fired_moments", badMoments);
        PlayerMeasurementState badMomentState = PlayerMeasurementState.fromTag(badMomentTag);
        check.expect(badMomentState.toTag().getTagType("fired_moments") == net.minecraft.nbt.Tag.TAG_LIST
                        && badMomentState.unknownFields().has("fired_moments"),
                "player measurement preserves wrongly typed moments list as raw");
        CompoundTag badVersionTag = measurementState.toTag();
        badVersionTag.putString("schema_version", "corrupted");
        PlayerMeasurementState badVersionState = PlayerMeasurementState.fromTag(badVersionTag);
        check.expect(badVersionState.toTag().getTagType("schema_version") == net.minecraft.nbt.Tag.TAG_INT
                        && badVersionState.schemaVersion() == PlayerMeasurementState.CURRENT_SCHEMA_VERSION,
                "player measurement repairs malformed schema control field");
        check.expect(attachmentCopyOnDeath(UnderstoryAttachments.PLAYER_MEASUREMENT.get())
                        && !attachmentHasSyncHandler(UnderstoryAttachments.PLAYER_MEASUREMENT.get()),
                "player measurement attachment is copyOnDeath and not synced");
        CompoundTag legacyV1 = new CompoundTag();
        legacyV1.putInt("schema_version", 1);
        net.minecraft.nbt.ListTag legacyMoments = new net.minecraft.nbt.ListTag();
        legacyMoments.add(net.minecraft.nbt.StringTag.valueOf("m_legacy"));
        legacyV1.put("fired_moments", legacyMoments);
        CompoundTag legacyVisits = new CompoundTag();
        legacyVisits.putInt("drift_beach", 2);
        legacyV1.put("isle_visits", legacyVisits);
        PlayerMeasurementState migratedV1 = PlayerMeasurementState.fromTag(legacyV1);
        check.expect(migratedV1.schemaVersion() == PlayerMeasurementState.CURRENT_SCHEMA_VERSION
                        && migratedV1.firedMoments().contains("m_legacy")
                        && migratedV1.isleVisits().getOrDefault("drift_beach", 0) == 2
                        && migratedV1.foreignDiscoveries().isEmpty()
                        && migratedV1.currentIsle().isEmpty(),
                "player measurement schema v1はv2既定値を失わず読める");

        ServerLevel overworld = server.overworld();
        ServerPlayer player = VerificationPlayers.realPlayer(overworld, PLAYER_A, "MeasureA");
        @SuppressWarnings("rawtypes")
        com.mojang.brigadier.tree.CommandNode measurementCommand =
                server.getCommands().getDispatcher().getRoot().getChild("understory_measure");
        check.expect(measurementCommand != null
                        && !measurementCommand.getRequirement().test(player.createCommandSourceStack())
                        && measurementCommand.getRequirement().test(server.createCommandSourceStack()),
                "operator command requires permission level 2");
        ChannelAttributes.getOrCreateAdHocChannels(player.connection.getConnection()).add(MeasurementControlPayload.TYPE.id());
        BlockPos loginPos = player.blockPosition().immutable();
        service.handlePlayerLogin(player);
        check.expect(service.recordIntervention(player, "hint", "E-1"), "valid intervention is accepted");
        check.expect(!service.recordIntervention(player, "note", "free text"), "invalid intervention is rejected");
        check.expect(!service.recordSurveyPoint(player, "F9", "middle", "free text"), "invalid survey point is rejected");
        VerificationPlayers.CapturingPackets packets = (VerificationPlayers.CapturingPackets) player.connection;
        check.expect(packets.lastMeasurementControl() != null && packets.lastMeasurementControl().enabled(),
                "measurement control is sent only after channel check");
        player.setPos(loginPos.getX() + 32.0D, loginPos.getY(), loginPos.getZ());
        service.handleClientHello(player, new MeasurementClientHelloPayload("unknown", "", 8, false, "not_implemented", false));
        check.expect(service.awaitQuiescence(3000), "writer quiescent after first login");
        Path sessionPath = service.outputDirectory().resolve(service.sessionFileName(player));
        List<JsonObject> rows = readRows(sessionPath);
        check.expect(rows.size() >= 5
                        && event(rows, 0).equals(MeasurementEvents.SESSION_META)
                        && event(rows, 1).equals(MeasurementEvents.CONFIG_STATE)
                        && event(rows, 2).equals(MeasurementEvents.SESSION_LOGIN)
                        && event(rows, 3).equals(MeasurementEvents.MULTI_PLAYER_JOIN)
                        && event(rows, 4).equals(MeasurementEvents.OBSERVER_INTERVENTION),
                "initial row order meta config login join buffered event");
        check.expect(rows.size() >= 3 && "received".equals(rows.get(2).getAsJsonObject("data").get("client_hello_state").getAsString()),
                "client hello initializes pending session");
        check.expect(rows.size() >= 2
                        && "unknown".equals(rows.get(1).getAsJsonObject("data").get("shader_state").getAsString())
                        && "not_implemented".equals(rows.get(1).getAsJsonObject("data").get("a11y_status").getAsString()),
                "shader unknown and a11y not_implemented are not disguised");
        check.expect(rows.size() >= 1 && "T39A".equals(rows.get(0).get("tester_id").getAsString()),
                "config tester mapping is used");
        check.expect(!sessionPath.toString().contains(PLAYER_A.toString()) && readText(sessionPath).indexOf(PLAYER_A.toString()) < 0
                        && readText(sessionPath).indexOf("MeasureA") < 0,
                "session log has no raw player UUID or player name");
        check.expect(rows.size() >= 1 && rows.get(0).getAsJsonObject("data").get("schema_version").getAsInt() == 1
                        && !rows.get(0).get("build").getAsString().isEmpty()
                        && !rows.get(0).get("seed").getAsString().isEmpty()
                        && rows.get(0).getAsJsonObject("data").has("shader_state")
                        && rows.get(0).getAsJsonObject("data").has("writer_queue_capacity"),
                "session meta schema build seed shader config whitelist");
        check.expect(rows.size() >= 4
                        && rows.get(0).getAsJsonObject("ts").getAsJsonPrimitive("wall_ms").getAsLong()
                                <= rows.get(3).getAsJsonObject("ts").getAsJsonPrimitive("wall_ms").getAsLong(),
                "hello wait does not move initial rows after buffered events");
        check.expect(rows.size() >= 4
                        && rows.get(2).getAsJsonObject("pos").get("x").getAsInt() == loginPos.getX()
                        && rows.get(3).getAsJsonObject("pos").get("x").getAsInt() == loginPos.getX(),
                "login rows keep login-time position while hello is pending");
        check.expect(new MeasurementClientHelloPayload("on", "x".repeat(100), 8, false, "not_implemented", false)
                        .shaderName().length() == 64,
                "client hello payload clamps long shader names before encoding");
        check.expect(service.recordSurveyPoint(player, "F1", "start", "live_observer"), "valid live survey point is accepted");
        check.expect(rows.size() >= 1
                        && "reality".equals(rows.get(0).get("dim").getAsString())
                        && "individual".equals(rows.get(0).get("layer").getAsString())
                        && !rows.get(0).getAsJsonObject("data").has("dimension_id"),
                "jsonl dim and layer schema v1");

        service.handleClientHello(player, new MeasurementClientHelloPayload(
                "on", PLAYER_A.toString(), 12, true, "not_implemented", true));
        service.handleClientHello(player, new MeasurementClientHelloPayload(
                "on", "BSL Shaders.zip", 12, true, "not_implemented", true));
        check.expect(service.awaitQuiescence(3000), "writer quiescent after config update hello");
        rows = readRows(sessionPath);
        List<JsonObject> configRows = rows.stream()
                .filter(row -> MeasurementEvents.CONFIG_STATE.equals(row.get("event").getAsString()))
                .toList();
        JsonObject updatedConfig = configRows.size() >= 2 ? configRows.get(configRows.size() - 1).getAsJsonObject("data") : new JsonObject();
        check.expect(configRows.size() == 2
                        && "on".equals(updatedConfig.get("shader_state").getAsString())
                        && "bsl".equals(updatedConfig.get("shader_name").getAsString())
                        && updatedConfig.get("render_distance").getAsInt() == 12
                        && updatedConfig.get("subtitles_enabled").getAsBoolean(),
                "config update canonicalizes shader whitelist and rejects uuid-bearing hello");

        ServerPlayer privacyNamed = VerificationPlayers.realPlayer(overworld, UUID.randomUUID(), "end");
        ServerPlayer shaderNamed = VerificationPlayers.realPlayer(overworld, UUID.randomUUID(), "bsl");
        List<ServerPlayer> onlinePlayers = mutablePlayerList(server);
        onlinePlayers.add(privacyNamed);
        onlinePlayers.add(shaderNamed);
        try {
            JsonObject controlledTokens = new JsonObject();
            controlledTokens.addProperty("point_id", "F1");
            controlledTokens.addProperty("phase", "end");
            controlledTokens.addProperty("mark", "live_observer");
            controlledTokens.addProperty("shader_name", "bsl");
            check.expect(service.emit(player, MeasurementEvents.SURVEY_POINT, controlledTokens),
                    "privacy guard does not drop controlled enum or canonical shader token matching a player name");
            JsonObject invalidShaderToken = controlledTokens.deepCopy();
            invalidShaderToken.addProperty("shader_name", "end");
            check.expect(!service.emit(player, MeasurementEvents.SURVEY_POINT, invalidShaderToken),
                    "privacy guard drops non-canonical shader name even when short");
            JsonObject freeToken = controlledTokens.deepCopy();
            freeToken.addProperty("unexpected_note", "end");
            check.expect(!service.emit(player, MeasurementEvents.SURVEY_POINT, freeToken),
                    "privacy guard drops uncontrolled free text token matching a player name");
        } finally {
            onlinePlayers.remove(privacyNamed);
            onlinePlayers.remove(shaderNamed);
        }

        service.handlePlayerLogout(player, "player_logout");
        service.handlePlayerLogin(player);
        service.handleClientHello(player, new MeasurementClientHelloPayload("unknown", "", 8, false, "not_implemented", false));
        check.expect(service.awaitQuiescence(3000), "writer quiescent after reconnect");
        rows = readRows(sessionPath);
        long metaCount = rows.stream().filter(row -> MeasurementEvents.SESSION_META.equals(row.get("event").getAsString())).count();
        long loginCount = rows.stream().filter(row -> MeasurementEvents.SESSION_LOGIN.equals(row.get("event").getAsString())).count();
        long logoutCount = rows.stream().filter(row -> MeasurementEvents.SESSION_LOGOUT.equals(row.get("event").getAsString())).count();
        check.expect(metaCount == 1 && loginCount == 2 && logoutCount == 1,
                "reconnect does not duplicate meta and records login logout");

        ServerPlayer unsupported = VerificationPlayers.realPlayer(overworld, PLAYER_C, "MeasureC");
        service.handlePlayerLogin(unsupported);
        check.expect(service.awaitQuiescence(3000), "writer quiescent after unsupported login");
        Path unsupportedPath = service.outputDirectory().resolve(service.sessionFileName(unsupported));
        List<JsonObject> unsupportedRows = readRows(unsupportedPath);
        check.expect(unsupportedRows.size() >= 3
                        && "unsupported".equals(unsupportedRows.get(2).getAsJsonObject("data").get("client_hello_state").getAsString()),
                "unsupported client does not wait or disconnect");
        unsupported.setData(UnderstoryAttachments.PLAYER_CHAPTER_STATES.get(),
                PlayerChapterStates.EMPTY.migrateLegacyChapter01(PlayerChapter01State.EMPTY)
                        .updateChapter(com.understory.chapter.ChapterProgressData.CHAPTER01_CANONICAL,
                                chapter -> chapter.withPersonalRecord("binder", "new_moon")));
        service.handlePlayerLogout(unsupported, "player_logout");
        check.expect(service.awaitQuiescence(3000), "writer quiescent after completed logout");
        unsupportedRows = readRows(unsupportedPath);
        check.expect(unsupportedRows.stream().anyMatch(row -> MeasurementEvents.SESSION_END.equals(row.get("event").getAsString()))
                        && unsupportedRows.stream().noneMatch(row -> MeasurementEvents.PLAYER_QUIT.equals(row.get("event").getAsString())),
                "session.end uses personal clear and reality return without player.quit");

        ServerPlayer earlyDisconnect = VerificationPlayers.realPlayer(overworld, PLAYER_D, "MeasureD");
        ChannelAttributes.getOrCreateAdHocChannels(earlyDisconnect.connection.getConnection()).add(MeasurementControlPayload.TYPE.id());
        service.handlePlayerLogin(earlyDisconnect);
        service.handlePlayerLogout(earlyDisconnect, "player_logout");
        check.expect(service.awaitQuiescence(3000), "writer quiescent after early disconnect");
        Path earlyPath = service.outputDirectory().resolve(service.sessionFileName(earlyDisconnect));
        List<JsonObject> earlyRows = readRows(earlyPath);
        check.expect(earlyRows.size() >= 3
                        && "missing_disconnect".equals(earlyRows.get(2).getAsJsonObject("data").get("client_hello_state").getAsString())
                        && earlyRows.stream().anyMatch(row -> MeasurementEvents.SESSION_LOGOUT.equals(row.get("event").getAsString())),
                "early disconnect flushes login before logout");

        ServerPlayer rapidReconnect = VerificationPlayers.realPlayer(overworld, PLAYER_F, "MeasureF");
        ChannelAttributes.getOrCreateAdHocChannels(rapidReconnect.connection.getConnection()).add(MeasurementControlPayload.TYPE.id());
        service.handlePlayerLogin(rapidReconnect);
        JsonObject rapidReconnectStart = new JsonObject();
        rapidReconnectStart.addProperty("route", "dustbin_self");
        service.emit(rapidReconnect, MeasurementEvents.SESSION_START, rapidReconnectStart);
        Object firstReconnectSession = measurementSession(service, PLAYER_F);
        setSessionField(firstReconnectSession, "probe", null);
        setSessionField(firstReconnectSession, "probePending", true);
        setSessionField(firstReconnectSession, "nextProbeTick", 0);
        service.handlePlayerLogout(rapidReconnect, "player_logout");
        service.handlePlayerLogin(rapidReconnect);
        Object secondReconnectSession = measurementSession(service, PLAYER_F);
        check.expect(service.hasRecordedEvent(rapidReconnect, MeasurementEvents.SESSION_START),
                "probe未確定の前世代にあるsession.startを再接続直後のdedupへ引き継ぐ");
        check.expect(firstReconnectSession != null && secondReconnectSession != null && firstReconnectSession != secondReconnectSession,
                "rapid relogin preserves unresolved predecessor session");
        service.handleClientHello(rapidReconnect, new MeasurementClientHelloPayload("unknown", "", 8, false, "not_implemented", false));
        for (int i = 0; i < 5; i++) {
            setSessionField(secondReconnectSession, "nextProbeTick", 0);
            service.tick();
        }
        check.expect(service.awaitQuiescence(3000), "writer quiescent after rapid reconnect");
        Path rapidPath = service.outputDirectory().resolve(service.sessionFileName(rapidReconnect));
        List<JsonObject> rapidRows = readRows(rapidPath);
        long rapidMetaCount = rapidRows.stream().filter(row -> MeasurementEvents.SESSION_META.equals(row.get("event").getAsString())).count();
        long rapidLoginCount = rapidRows.stream().filter(row -> MeasurementEvents.SESSION_LOGIN.equals(row.get("event").getAsString())).count();
        long rapidLogoutCount = rapidRows.stream().filter(row -> MeasurementEvents.SESSION_LOGOUT.equals(row.get("event").getAsString())).count();
        long rapidJoinCount = rapidRows.stream().filter(row -> MeasurementEvents.MULTI_PLAYER_JOIN.equals(row.get("event").getAsString())).count();
        long rapidSessionStartCount = rapidRows.stream().filter(row -> MeasurementEvents.SESSION_START.equals(row.get("event").getAsString())).count();
        long rapidLeaveCount = rapidRows.stream().filter(row -> MeasurementEvents.MULTI_PLAYER_LEAVE.equals(row.get("event").getAsString())).count();
        List<JsonObject> rapidLoginRows = rapidRows.stream()
                .filter(row -> MeasurementEvents.SESSION_LOGIN.equals(row.get("event").getAsString()))
                .toList();
        check.expect(rapidMetaCount == 1 && rapidLoginCount == 2 && rapidLogoutCount == 1 && rapidJoinCount == 2 && rapidLeaveCount == 1
                        && rapidSessionStartCount == 1
                        && rapidLoginRows.size() == 2
                        && "missing_disconnect".equals(rapidLoginRows.get(0).getAsJsonObject("data").get("client_hello_state").getAsString())
                        && "received".equals(rapidLoginRows.get(1).getAsJsonObject("data").get("client_hello_state").getAsString()),
                "rapid relogin keeps predecessor login logout and successor login in order");

        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        ServerPlayer sharedRecipient = VerificationPlayers.realPlayer(country, PLAYER_E, "MeasureE");
        ChannelAttributes.getOrCreateAdHocChannels(sharedRecipient.connection.getConnection()).add(MeasurementControlPayload.TYPE.id());
        service.handlePlayerLogin(sharedRecipient);
        service.handleClientHello(sharedRecipient, new MeasurementClientHelloPayload("unknown", "", 8, false, "not_implemented", false));
        JsonObject sharedPayload = new JsonObject();
        sharedPayload.addProperty("moment_id", "vs39_shared");
        service.emitShared(java.util.List.of(player, sharedRecipient), MeasurementEvents.MOMENT_FIRED, sharedPayload);
        check.expect(service.awaitQuiescence(3000), "writer quiescent after shared emit");
        Path sharedPath = service.outputDirectory().resolve(service.sessionFileName(sharedRecipient));
        List<JsonObject> sharedRowsA = readRows(sessionPath);
        List<JsonObject> sharedRowsE = readRows(sharedPath);
        JsonObject sharedA = lastEvent(sharedRowsA, MeasurementEvents.MOMENT_FIRED);
        JsonObject sharedE = lastEvent(sharedRowsE, MeasurementEvents.MOMENT_FIRED);
        check.expect(sharedA != null && sharedE != null
                        && sharedA.getAsJsonObject("data").get("broadcast_id").getAsString()
                                .equals(sharedE.getAsJsonObject("data").get("broadcast_id").getAsString())
                        && "shared".equals(sharedA.get("layer").getAsString())
                        && "country".equals(sharedE.get("dim").getAsString()),
                "shared copies carry one broadcast id shared layer and country dim");

        sharedRecipient.setData(UnderstoryAttachments.PLAYER_CHAPTER_STATES.get(),
                PlayerChapterStates.EMPTY.migrateLegacyChapter01(PlayerChapter01State.EMPTY)
                        .updateChapter(com.understory.chapter.ChapterProgressData.CHAPTER01_CANONICAL,
                                chapter -> chapter.withPersonalRecord("binder", "new_moon")));
        check.expect(service.closeSession(sharedRecipient), "operator close writes player.quit for clear but unreturned session");
        check.expect(service.awaitQuiescence(3000), "writer quiescent after country close");
        sharedRowsE = readRows(sharedPath);
        check.expect(sharedRowsE.stream().anyMatch(row -> MeasurementEvents.PLAYER_QUIT.equals(row.get("event").getAsString()))
                        && sharedRowsE.stream().noneMatch(row -> MeasurementEvents.SESSION_END.equals(row.get("event").getAsString())),
                "chapter clear without reality return closes as player.quit not session.end");

        check.expect(service.closeSession(player), "operator close writes terminal event");
        service.recordIntervention(player, "hint", "E-1");
        check.expect(service.awaitQuiescence(3000), "writer quiescent after close");
        rows = readRows(sessionPath);
        long quitCount = rows.stream().filter(row -> MeasurementEvents.PLAYER_QUIT.equals(row.get("event").getAsString())).count();
        long interventionCount = rows.stream().filter(row -> MeasurementEvents.OBSERVER_INTERVENTION.equals(row.get("event").getAsString())).count();
        check.expect(quitCount == 1 && interventionCount == 1,
                "terminal player.quit written once and later events suppressed");
        check.expect(MeasurementSessionFile.probe(sessionPath).closed(), "closed session file scan");

        Path probePath = service.outputDirectory().resolve("probe-fixture.jsonl");
        try {
            Files.writeString(probePath,
                    "{\"event\":\"session.meta\"}\n{\"event\":\"player.quit\"}\n{\"event\":\"survey.point\",\"data\":{\"posthoc\":true}}\n",
                    StandardCharsets.UTF_8);
            check.expect(MeasurementSessionFile.probe(probePath).closed(),
                    "closed scan still sees terminal before posthoc rows");
            Files.writeString(probePath, "{\"event\":\"session.meta\"}\n{\"event\":\"session.log", StandardCharsets.UTF_8);
            MeasurementSessionFile.Probe partialProbe = MeasurementSessionFile.probe(probePath);
            check.expect(partialProbe.valid() && !partialProbe.closed() && !partialProbe.endsWithNewline(),
                    "probe keeps partial final line incomplete without treating it as terminal");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } finally {
            try {
                Files.deleteIfExists(probePath);
            } catch (IOException ignored) {
            }
        }

        ServerPlayer rejectedPlayer = VerificationPlayers.realPlayer(overworld, PLAYER_B, "MeasureB");
        Path rejectedPath = service.outputDirectory().resolve(service.sessionFileName(rejectedPlayer));
        try {
            Files.createDirectories(rejectedPath.getParent());
            Files.writeString(rejectedPath, "{\"event\":\"session.login\",\"data\":{}}\n", StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        long rejectedSize = rejectedPath.toFile().length();
        service.handlePlayerLogin(rejectedPlayer);
        check.expect(service.awaitQuiescence(3000), "writer quiescent after rejected login");
        check.expect(rejectedPath.toFile().length() == rejectedSize,
                "corrupted non-meta file is rejected without append");
        try {
            Files.deleteIfExists(rejectedPath);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }

        service.emitServer(MeasurementEvents.PERF_MSPT, serverPerfRow(1.0));
        Path serverPath = service.outputDirectory().resolve("SERVER_SERVER_" + rows.get(0).get("build").getAsString() + "_" + seedForFile(rows.get(0).get("seed").getAsString()) + ".jsonl");
        check.expect(verifyWriterFailureRecovery(service), "writer failure is isolated and later server rows still append");
        check.expect(service.awaitQuiescence(3000), "writer quiescent after server row");
        List<JsonObject> serverRows = readRows(serverPath);
        int firstPerfIndex = -1;
        for (int i = 0; i < serverRows.size(); i++) {
            if (MeasurementEvents.PERF_MSPT.equals(event(serverRows, i))) {
                firstPerfIndex = i;
                break;
            }
        }
        check.expect(serverRows.size() >= 3
                        && event(serverRows, 0).equals(MeasurementEvents.SESSION_META)
                        && firstPerfIndex > 0
                        && serverRows.stream().filter(row -> MeasurementEvents.PERF_MSPT.equals(row.get("event").getAsString())).count() >= 2,
                "SERVER reserved session writes meta then server rows");
        check.expect(firstPerfIndex > 0
                        && "shared".equals(serverRows.get(firstPerfIndex).get("layer").getAsString())
                        && serverRows.get(firstPerfIndex).get("dim").isJsonNull()
                        && !serverRows.get(firstPerfIndex).getAsJsonObject("data").has("dimension_id"),
                "SERVER rows use shared layer without fake dimension");

        foreign.restoreFrom(foreignSnapshot, server.registryAccess());
        shared.clearPlayerDiscardAssignments(PLAYER_A);
        if (priorCommunal != null) {
            shared.assignCommunalPlot(PLAYER_A, priorCommunal);
        }
        if (priorOwn != null) {
            shared.assignDiscardSite(PLAYER_A, priorOwn);
        }
        check.finish("vs39");
    }

    private static boolean measurementPayloadsRegistered() {
        Connection connection = VerificationPlayers.CapturingPackets.memoryConnection();
        try {
            NetworkRegistry.configureMockConnection(connection);
            NetworkPayloadSetup setup = ChannelAttributes.getPayloadSetup(connection);
            return setup != null
                    && measurementPayloadChannel(setup, MeasurementControlPayload.TYPE.id())
                    && measurementPayloadChannel(setup, MeasurementSyncMarkerPayload.TYPE.id())
                    && measurementPayloadChannel(setup, MeasurementClientHelloPayload.TYPE.id())
                    && measurementPayloadChannel(setup, MeasurementClientEventPayload.TYPE.id());
        } finally {
            connection.channel().close();
        }
    }

    private static boolean measurementPayloadChannel(NetworkPayloadSetup setup, net.minecraft.resources.ResourceLocation id) {
        NetworkChannel channel = setup.getChannel(ConnectionProtocol.PLAY, id);
        return channel != null && "2".equals(channel.chosenVersion());
    }

    private static boolean attachmentCopyOnDeath(net.neoforged.neoforge.attachment.AttachmentType<?> type) {
        try {
            java.lang.reflect.Field field = net.neoforged.neoforge.attachment.AttachmentType.class.getDeclaredField("copyOnDeath");
            field.setAccessible(true);
            return field.getBoolean(type);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("attachment copyOnDeath fixture", e);
        }
    }

    private static boolean attachmentHasSyncHandler(net.neoforged.neoforge.attachment.AttachmentType<?> type) {
        try {
            java.lang.reflect.Field field = net.neoforged.neoforge.attachment.AttachmentType.class.getDeclaredField("syncHandler");
            field.setAccessible(true);
            return field.get(type) != null;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("attachment sync fixture", e);
        }
    }

    private static JsonObject serverPerfRow(double mspt) {
        JsonObject data = new JsonObject();
        data.addProperty("mspt", mspt);
        data.addProperty("p95_mspt", mspt);
        data.addProperty("max_mspt", mspt);
        data.addProperty("window_ticks", 20);
        data.add("fps", JsonNull.INSTANCE);
        data.addProperty("scene_tag", "server");
        data.addProperty("writer_queue_size", 0);
        data.addProperty("writer_dropped_events", 0);
        return data;
    }

    private static boolean verifyWriterFailureRecovery(MeasurementService service) {
        Object writer = measurementWriter(service);
        Path blockedParent = service.outputDirectory().resolve("writer-blocked");
        try {
            Files.writeString(blockedParent, "not a directory", StandardCharsets.UTF_8);
            invokeUnchecked(writer, "write", new Class<?>[]{Path.class, String.class}, blockedParent.resolve("row.jsonl"), "{}");
            service.emitServer(MeasurementEvents.PERF_MSPT, serverPerfRow(2.0));
            boolean quiescent = service.awaitQuiescence(3000);
            long failures = (Long) invokeUnchecked(writer, "writeFailureCount", new Class<?>[]{});
            return quiescent && failures > 0;
        } catch (IOException e) {
            throw new IllegalStateException("writer failure fixture", e);
        } finally {
            try {
                Files.deleteIfExists(blockedParent);
            } catch (IOException ignored) {
            }
        }
    }

    private static Object measurementSession(MeasurementService service, UUID uuid) {
        try {
            java.lang.reflect.Field field = MeasurementService.class.getDeclaredField("sessions");
            field.setAccessible(true);
            return ((java.util.Map<?, ?>) field.get(service)).get(uuid);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("measurement session fixture", e);
        }
    }

    private static void setSessionField(Object session, String fieldName, Object value) {
        try {
            java.lang.reflect.Field field = session.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            field.set(session, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("measurement session fixture field " + fieldName, e);
        }
    }

    private static Object measurementWriter(MeasurementService service) {
        try {
            java.lang.reflect.Field field = MeasurementService.class.getDeclaredField("writer");
            field.setAccessible(true);
            Object writer = field.get(service);
            if (writer == null) {
                throw new IllegalStateException("measurement writer is absent");
            }
            return writer;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("measurement writer fixture", e);
        }
    }

    private static Object invokeUnchecked(Object target, String methodName, Class<?>[] types, Object... args) {
        try {
            java.lang.reflect.Method method = target.getClass().getDeclaredMethod(methodName, types);
            method.setAccessible(true);
            return method.invoke(target, args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("measurement writer fixture method " + methodName, e);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<ServerPlayer> mutablePlayerList(MinecraftServer server) {
        try {
            java.lang.reflect.Field field = net.minecraft.server.players.PlayerList.class.getDeclaredField("players");
            field.setAccessible(true);
            return (List<ServerPlayer>) field.get(server.getPlayerList());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("privacy guard fixture needs mutable PlayerList", e);
        }
    }

    private static String seedForFile(String seed) {
        return seed.startsWith("-") ? "m" + seed.substring(1) : seed;
    }

    private static String event(List<JsonObject> rows, int index) {
        return rows.size() <= index ? "" : rows.get(index).get("event").getAsString();
    }

    private static JsonObject lastEvent(List<JsonObject> rows, String event) {
        for (int i = rows.size() - 1; i >= 0; i--) {
            if (event.equals(rows.get(i).get("event").getAsString())) {
                return rows.get(i);
            }
        }
        return null;
    }

    private static String readText(Path path) {
        try {
            return Files.isRegularFile(path) ? Files.readString(path) : "";
        } catch (IOException e) {
            return "";
        }
    }

    private static List<JsonObject> readRows(Path path) {
        List<JsonObject> rows = new ArrayList<>();
        if (!Files.isRegularFile(path)) {
            return rows;
        }
        for (String line : readText(path).split("\n")) {
            if (line.isBlank()) {
                continue;
            }
            try {
                rows.add(JsonParser.parseString(line).getAsJsonObject());
            } catch (Exception ignored) {
                // partial/ malformed rowはこのfixtureでは別checkerが数える対象。ここでは完整行だけ見る。
            }
        }
        return rows;
    }
}
