package com.understory.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.understory.network.MeasurementClientEventPayload;
import com.understory.network.MeasurementClientHelloPayload;
import com.understory.network.MeasurementControlPayload;
import com.understory.network.MeasurementSyncMarkerPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** HG-0107a：server制御通知を受けた接続だけで動くclient計測echoの最小状態。 */
public final class MeasurementClientState {
    private static volatile boolean measurementEnabled;
    private static volatile boolean helloSent;
    private static volatile int lastRenderDistance = -1;
    private static volatile boolean lastSubtitles;
    private static volatile long lastSyncNanos;
    private static volatile long lastSyncEventId;
    private static int measurementTick;
    private static final Map<String, Long> inspectHoverSentNanos = new HashMap<>();

    private MeasurementClientState() {
    }

    /** SoundEngineの最終再生判定後に呼ばれるlistenerを登録する。PlaySoundEvent時点の推測ではなく、抑制・音量・empty soundを通過した音だけを計測する。 */
    public static void registerSoundListener() {
        Minecraft.getInstance().getSoundManager().addListener(MeasurementClientState::onSoundEnginePlay);
    }

    public static void handleControl(MeasurementControlPayload payload) {
        measurementEnabled = payload.enabled();
        if (!payload.enabled()) {
            resetConnectionState();
            return;
        }
        // controlは接続ごとの開始通知。再接続では前回helloやhover抑止を使い回さず送り直す。
        helloSent = false;
        lastRenderDistance = -1;
        measurementTick = 0;
        inspectHoverSentNanos.clear();
    }

    public static void handleSyncMarker(MeasurementSyncMarkerPayload payload, long networkIngressNanos) {
        long startedNanos = System.nanoTime();
        lastSyncNanos = startedNanos;
        lastSyncEventId = payload.eventId();
        int applyDelayMs = (int) Math.min(10_000L, Math.max(0L, (startedNanos - networkIngressNanos) / 1_000_000L));
        sendEcho(MeasurementClientEventPayload.EchoKind.SYNC_ECHO,
                payload.eventId(), 0L, applyDelayMs, false, payload.markerType());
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
        measurementTick++;
        if (measurementTick % 100 == 0) {
            sendEcho(MeasurementClientEventPayload.EchoKind.FPS_SAMPLE,
                    0L, 0L, Math.max(0, minecraft.getFps()), false, "");
        }
    }

    /** 綴じ画面の実close。選択によるcloseもScreenEvent経由で同じ証拠へ入れる。 */
    public static void onScreenClosing(ScreenEvent.Closing event) {
        if (!(event.getScreen() instanceof EndingScreen) || !measurementEnabled
                || Minecraft.getInstance().getConnection() == null) {
            return;
        }
        sendEcho(MeasurementClientEventPayload.EchoKind.UI_BIND_CLOSE, 0L, 0L, 0, false, "");
    }

    /** 由来札が実際にtooltipへ出たstackだけをclient hover証拠へ送る。送信自体は1秒間隔へ絞る。 */
    public static void noteInspectLore(ItemStack stack, boolean own) {
        if (!measurementEnabled || stack == null || stack.isEmpty() || Minecraft.getInstance().getConnection() == null) {
            return;
        }
        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (itemId == null) {
            return;
        }
        String key = itemId + "|" + own;
        long now = System.nanoTime();
        Long previous = inspectHoverSentNanos.get(key);
        if (previous != null && now - previous < 1_000_000_000L) {
            return;
        }
        if (sendEcho(MeasurementClientEventPayload.EchoKind.INSPECT_LORE,
                0L, 0L, own ? 1 : 2, false, itemId.toString())) {
            inspectHoverSentNanos.put(key, now);
        }
    }

    /** SoundEngineが最終soundを受理した時点の通知。SubtitleOverlayと同じ通知経路なので、抑制後・音量0除外後の音だけを送る。 */
    private static void onSoundEnginePlay(SoundInstance sound, WeighedSoundEvents weighed, float range) {
        if (!measurementEnabled || sound == null) {
            return;
        }
        ResourceLocation location = sound.getLocation();
        if (location == null || !"understory".equals(location.getNamespace())) {
            return;
        }
        boolean subtitleShown = Minecraft.getInstance().options.showSubtitles().get()
                && weighed != null && weighed.getSubtitle() != null;
        sendEcho(MeasurementClientEventPayload.EchoKind.SE_FIRED,
                0L, 0L, 0, subtitleShown, location.toString());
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

    private static boolean sendEcho(MeasurementClientEventPayload.EchoKind kind, long primaryLong, long secondaryLong,
                                    int intValue, boolean flag, String resourceKey) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!measurementEnabled || minecraft.getConnection() == null
                || !NetworkRegistry.hasChannel(minecraft.getConnection(), MeasurementClientEventPayload.TYPE.id())) {
            return false;
        }
        PacketDistributor.sendToServer(MeasurementClientEventPayload.of(kind, primaryLong, secondaryLong, intValue, flag, resourceKey));
        return true;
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
        measurementTick = 0;
        inspectHoverSentNanos.clear();
    }

    private record ShaderDeclaration(String state, String name) {
    }
}
