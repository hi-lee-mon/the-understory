package com.understory.transfer;

/** VS-27：転調FXの共通時間軸。描画側と起動時検証が同じ骨格値を見る。 */
public final class TransferFxTimeline {
    public static final String ENTER_UNDERSTORY = "enter_understory";
    public static final String RETURN_OVERWORLD = "return_overworld";
    public static final int ENTER_DURATION_TICKS = 90;
    public static final int RETURN_DURATION_TICKS = 70;

    private TransferFxTimeline() {
    }

    public static boolean validDirection(String direction) {
        return ENTER_UNDERSTORY.equals(direction) || RETURN_OVERWORLD.equals(direction);
    }

    public static int durationFor(String direction) {
        return ENTER_UNDERSTORY.equals(direction) ? ENTER_DURATION_TICKS : RETURN_DURATION_TICKS;
    }

    /** 0→1→0 の強度。立ち上がり20%、余韻30%を持たせ、瞬間移動の画面遷移へ意味を乗せる。 */
    public static float intensity(int elapsedTicks, int durationTicks) {
        if (elapsedTicks < 0 || elapsedTicks > durationTicks || durationTicks <= 0) {
            return 0.0F;
        }
        float progress = (float) elapsedTicks / (float) durationTicks;
        if (progress < 0.2F) {
            return progress / 0.2F;
        }
        if (progress > 0.7F) {
            return Math.max(0.0F, (1.0F - progress) / 0.3F);
        }
        return 1.0F;
    }

    public static double fovScale(String direction, float intensity) {
        return ENTER_UNDERSTORY.equals(direction)
                ? 1.0D - 0.18D * intensity
                : 1.0D + 0.10D * intensity;
    }

    public static float fogFarScale(float intensity) {
        return Math.max(0.08F, 1.0F - 0.88F * intensity);
    }

    public static int overlayColor(String direction, float intensity) {
        int alpha = (int) (0xD8 * intensity) << 24;
        // 往路は灰青の闇、復路は湿った土と灯りの茶へ分ける。色だけに頼らず形も変える。
        int rgb = ENTER_UNDERSTORY.equals(direction) ? 0x111923 : 0x2A2117;
        return alpha | rgb;
    }

    public static int fragmentColor(String direction, float strength) {
        int alpha = (int) (0x88 * strength) << 24;
        return alpha | (ENTER_UNDERSTORY.equals(direction) ? 0xE6E1D3 : 0xB98A44);
    }

    public static float particleVelocityY(String direction) {
        return ENTER_UNDERSTORY.equals(direction) ? -0.55F : 0.45F;
    }

    public static float soundPitch(String direction) {
        return ENTER_UNDERSTORY.equals(direction) ? 0.45F : 0.9F;
    }
}
