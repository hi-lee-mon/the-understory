package com.understory.client;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import com.mojang.blaze3d.platform.InputConstants;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * HG-0109d：クライアント性能観測点。dev環境限定のフレーム計測サンプラー。
 *
 * <p>F8キーで計測を開始/停止し、1フレームごとの wall 時刻・frame nanos・fps・描画実体数を
 * ゲームディレクトリ配下 {@code perf_logs/perf_<yyyyMMdd-HHmmss>.csv} へ書き出す。
 * shader行列台帳（work/shader_matrix/）の定量計測と、章追加ごとの観測手順に使う。
 *
 * <p>本番配布jarへ機能が出ないよう、トグルは {@code !FMLEnvironment.production} または
 * {@code -Dunderstory.debugCommands=true} のときだけ動く（serverのdebugコマンドと同じ境界）。
 */
public final class ClientPerfSampler {
    private static final KeyMapping TOGGLE_KEY = new KeyMapping(
            "key.understory.perf_sampler", InputConstants.Type.KEYSYM, InputConstants.KEY_F8, "key.categories.misc");

    private static boolean sampling;
    private static BufferedWriter writer;
    private static long sessionStartNanos;
    private static long lastFrameNanos = -1;
    private static long frameCount;
    private static int cachedEntityCount;
    private static Path outputPath;

    private ClientPerfSampler() {
    }

    public static KeyMapping toggleKey() {
        return TOGGLE_KEY;
    }

    public static boolean isDevEnvironment() {
        return !FMLEnvironment.production || Boolean.getBoolean("understory.debugCommands");
    }

    private static boolean keyWasDown;

    /**
     * 画面を開いている状態でも効くよう、キー状態をtickでポーリングして立ち上がりで切り替える。
     * consumeClickやInputEvent.Keyは画面表示中に届かず、書物・結末・容器画面の計測が
     * 不可能になるため（HG-0109d実測で発覚——画面表示中のF8はイベント自体が発火しない）。
     */
    public static void onClientTick(ClientTickEvent.Post event) {
        boolean down = isDevEnvironment() && Minecraft.getInstance().getWindow() != null
                && InputConstants.isKeyDown(Minecraft.getInstance().getWindow().getWindow(), TOGGLE_KEY.getKey().getValue());
        if (down && !keyWasDown) {
            toggle();
        }
        keyWasDown = down;
        if (!sampling) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            cachedEntityCount = 0;
            return;
        }
        int count = 0;
        for (Object entity : minecraft.level.entitiesForRendering()) {
            count++;
        }
        cachedEntityCount = count;
    }

    /** フレーム単位の計測行を書く。frame間隔は前フレームからの実測delta。 */
    public static void onRenderFrame(RenderFrameEvent.Post event) {
        if (!sampling || writer == null) {
            return;
        }
        long now = System.nanoTime();
        long delta = lastFrameNanos < 0 ? 0 : now - lastFrameNanos;
        lastFrameNanos = now;
        frameCount++;
        Minecraft minecraft = Minecraft.getInstance();
        try {
            writer.write(System.currentTimeMillis() + "," + delta + "," + minecraft.getFps() + "," + cachedEntityCount + "\n");
        } catch (IOException e) {
            chat("§c性能計測の書き込みに失敗——計測を停止: " + e.getMessage());
            stop();
        }
    }

    /** ワールド退出時に計測中なら止める——writerの握りっぱなしを防ぐ。 */
    public static void clear() {
        if (sampling) {
            stop();
        }
    }

    private static void toggle() {
        if (sampling) {
            stop();
        } else {
            start();
        }
    }

    private static void start() {
        Minecraft minecraft = Minecraft.getInstance();
        try {
            Path dir = minecraft.gameDirectory.toPath().resolve("perf_logs");
            Files.createDirectories(dir);
            outputPath = dir.resolve("perf_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".csv");
            writer = Files.newBufferedWriter(outputPath, StandardCharsets.UTF_8);
            writer.write("wall_ms,frame_nanos,fps,entities\n");
            sampling = true;
            sessionStartNanos = System.nanoTime();
            lastFrameNanos = -1;
            frameCount = 0;
            chat("§a性能計測を開始 §7→ " + outputPath.getFileName());
        } catch (IOException e) {
            chat("§c性能計測の開始に失敗: " + e.getMessage());
        }
    }

    private static void stop() {
        sampling = false;
        try {
            if (writer != null) {
                writer.flush();
                writer.close();
            }
        } catch (IOException ignored) {
        }
        writer = null;
        double seconds = (System.nanoTime() - sessionStartNanos) / 1_000_000_000.0;
        chat(String.format("§a性能計測を停止 §7%d frame / %.1f s → %s", frameCount, seconds,
                outputPath != null ? outputPath.getFileName().toString() : "?"));
    }

    private static void chat(String message) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null) {
            minecraft.player.displayClientMessage(Component.literal(message), false);
        }
    }
}
