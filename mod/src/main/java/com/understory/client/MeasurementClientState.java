package com.understory.client;

import com.understory.network.MeasurementClientHelloPayload;
import com.understory.network.MeasurementControlPayload;
import com.understory.network.MeasurementSyncMarkerPayload;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/** HG-0107a：server制御通知を受けた接続だけで動くclient計測echoの最小状態。 */
public final class MeasurementClientState {
    private static volatile boolean measurementEnabled;
    private static volatile boolean helloSent;
    private static volatile int lastRenderDistance = -1;
    private static volatile boolean lastSubtitles;
    private static volatile long lastSyncNanos;
    private static volatile long lastSyncSequence;

    private MeasurementClientState() {
    }

    public static void handleControl(MeasurementControlPayload payload) {
        measurementEnabled = payload.enabled();
        if (!payload.enabled()) {
            resetConnectionState();
        }
    }

    public static void handleSyncMarker(MeasurementSyncMarkerPayload payload) {
        lastSyncNanos = System.nanoTime();
        lastSyncSequence = payload.sequence();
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

    public static long lastSyncSequence() {
        return lastSyncSequence;
    }

    private static boolean sendHello(boolean configUpdate, int renderDistance, boolean subtitles) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getConnection() == null
                || !NetworkRegistry.hasChannel(minecraft.getConnection(), MeasurementClientHelloPayload.TYPE.id())) {
            return false;
        }
        PacketDistributor.sendToServer(new MeasurementClientHelloPayload(
                "unknown",
                "",
                renderDistance,
                subtitles,
                "not_implemented",
                configUpdate));
        return true;
    }

    private static void resetConnectionState() {
        measurementEnabled = false;
        helloSent = false;
        lastRenderDistance = -1;
        lastSubtitles = false;
        lastSyncNanos = 0L;
        lastSyncSequence = 0L;
    }
}
