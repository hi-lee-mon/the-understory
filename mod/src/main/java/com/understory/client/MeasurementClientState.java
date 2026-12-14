package com.understory.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.understory.network.MeasurementClientHelloPayload;
import com.understory.network.MeasurementControlPayload;
import com.understory.network.MeasurementSyncMarkerPayload;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import java.nio.file.Files;
import java.nio.file.Path;

/** HG-0107a：server制御通知を受けた接続だけで動くclient計測echoの最小状態。 */
public final class MeasurementClientState {
    private static volatile boolean measurementEnabled;
    private static volatile boolean helloSent;
    private static volatile int lastRenderDistance = -1;
    private static volatile boolean lastSubtitles;
    private static volatile long lastSyncNanos;
    private static volatile long lastSyncEventId;

    private MeasurementClientState() {
    }

    public static void handleControl(MeasurementControlPayload payload) {
        measurementEnabled = payload.enabled();
        if (!payload.enabled()) {
            resetConnectionState();
            return;
        }
        // controlは接続ごとの開始通知。再接続では前回helloを使い回さず送り直す。
        helloSent = false;
        lastRenderDistance = -1;
    }

    public static void handleSyncMarker(MeasurementSyncMarkerPayload payload) {
        lastSyncNanos = System.nanoTime();
        lastSyncEventId = payload.eventId();
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getConnection() == null) {
            resetConnectionState();
            return;
        }
        if (!measurementEnabled) {
            return;
        }
        int renderDistance = minecraft.options.renderDistance().get();
        boolean subtitles = minecraft.options.showSubtitles().get();
        if (!helloSent) {
            if (sendHello(false, renderDistance, subtitles)) {
                helloSent = true;
                lastRenderDistance = renderDistance;
                lastSubtitles = subtitles;
            }
            return;
        }
        if (renderDistance != lastRenderDistance || subtitles != lastSubtitles) {
            if (sendHello(true, renderDistance, subtitles)) {
                lastRenderDistance = renderDistance;
                lastSubtitles = subtitles;
            }
        }
    }

    public static boolean measurementEnabled() {
        return measurementEnabled;
    }

    public static long lastSyncNanos() {
        return lastSyncNanos;
    }

    public static long lastSyncEventId() {
        return lastSyncEventId;
    }

    private static boolean sendHello(boolean configUpdate, int renderDistance, boolean subtitles) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getConnection() == null
                || !NetworkRegistry.hasChannel(minecraft.getConnection(), MeasurementClientHelloPayload.TYPE.id())) {
            return false;
        }
        ShaderDeclaration shader = shaderDeclaration();
        PacketDistributor.sendToServer(new MeasurementClientHelloPayload(
                shader.state(),
                shader.name(),
                renderDistance,
                subtitles,
                "not_implemented",
                configUpdate));
        return true;
    }

    private static ShaderDeclaration shaderDeclaration() {
        String state = System.getProperty("understory.measurement.shader_state");
        String name = System.getProperty("understory.measurement.shader_name", "");
        if (state == null || state.isBlank()) {
            ShaderDeclaration fromConfig = readShaderDeclarationConfig();
            state = fromConfig.state();
            if (name.isBlank()) {
                name = fromConfig.name();
            }
        }
        if (!"on".equals(state) && !"off".equals(state)) {
            return new ShaderDeclaration("unknown", "");
        }
        if (!"on".equals(state)) {
            return new ShaderDeclaration(state, "");
        }
        return new ShaderDeclaration(state, wireShaderName(name));
    }

    private static String wireShaderName(String name) {
        String trimmed = name == null ? "" : name.trim();
        return trimmed.length() <= 64 ? trimmed : trimmed.substring(0, 64);
    }

    private static ShaderDeclaration readShaderDeclarationConfig() {
        Path path = net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("understory-measurement-client.json");
        if (!Files.isRegularFile(path)) {
            return new ShaderDeclaration("unknown", "");
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
            return new ShaderDeclaration(
                    root.has("shader_state") ? root.get("shader_state").getAsString() : "unknown",
                    root.has("shader_name") ? root.get("shader_name").getAsString() : "");
        } catch (Exception ignored) {
            return new ShaderDeclaration("unknown", "");
        }
    }

    private static void resetConnectionState() {
        measurementEnabled = false;
        helloSent = false;
        lastRenderDistance = -1;
        lastSubtitles = false;
        lastSyncNanos = 0L;
        lastSyncEventId = 0L;
    }

    private record ShaderDeclaration(String state, String name) {
    }
}
