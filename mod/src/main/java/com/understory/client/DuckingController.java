package com.understory.client;

import com.understory.audio.DuckingRules;
import com.understory.config.UnderstoryConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * MUS-04：duckingのclient runtime（docs/80 §13）。対象音がsound engineへ受理された時点でduckを開始する——
 * パケット到着やPlaySoundEvent時点の推測ではduckしない（docs/80 §3.4 listener原則）。
 * 掛かる先は音楽バス（MusicDirectorのinstance）だけで、serverの発火音量は変えない。
 */
@OnlyIn(Dist.CLIENT)
public final class DuckingController {
    private static final ResourceLocation RULES = ResourceLocation.fromNamespaceAndPath("understory", "audio/ducking_rules.json");

    private static DuckingRules rules;
    private static long duckStartedNanos = -1L;

    private DuckingController() {
    }

    /** SoundEngine受理後のlistenerを登録する。MeasurementClientStateと同じ原則——抑制・empty soundを通過した音だけで反応する。 */
    public static void registerSoundListener() {
        Minecraft.getInstance().getSoundManager().addListener(DuckingController::onSoundEnginePlay);
    }

    private static void onSoundEnginePlay(SoundInstance sound, WeighedSoundEvents weighed, float range) {
        if (sound == null || sound.getLocation() == null) {
            return;
        }
        DuckingRules loaded = rules();
        if (loaded != null && loaded.shouldDuck(sound.getLocation().toString())) {
            duckStartedNanos = System.nanoTime();
        }
    }

    /** 音楽instanceが毎tick掛けるgain。duckしていなければ1.0。 */
    public static float currentGain() {
        if (duckStartedNanos < 0L) {
            return 1.0F;
        }
        long elapsedMs = (System.nanoTime() - duckStartedNanos) / 1_000_000L;
        double gain = DuckingRules.gain(elapsedMs, UnderstoryConfig.duckingAmountDb(), UnderstoryConfig.duckingReleaseMs());
        if (gain >= 1.0) {
            duckStartedNanos = -1L;
            return 1.0F;
        }
        return (float) gain;
    }

    /** resource reloadでrulesを読み直せるようcacheを落とす。 */
    public static void invalidate() {
        rules = null;
    }

    /** logoutで進行中のduckを破棄する。rules自体はassetなので保持する。 */
    public static void reset() {
        duckStartedNanos = -1L;
    }

    private static DuckingRules rules() {
        if (rules != null) {
            return rules;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.getResourceManager() == null) {
            return null;
        }
        try (InputStream stream = minecraft.getResourceManager().open(RULES)) {
            rules = DuckingRules.parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException | IllegalArgumentException exception) {
            // asset同梱のrulesが読めないのはpackaging事故——duckしない安全側へ倒しつつログへ残す
            com.understory.TheUnderstory.LOGGER.warn("ducking_rules.jsonを読めません——duckingは無効です: {}", exception.getMessage());
            rules = null;
        }
        return rules;
    }
}
