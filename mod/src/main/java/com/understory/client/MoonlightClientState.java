package com.understory.client;

import com.understory.network.MoonlightCycleSyncPayload;

/** VS-24：サーバー権威の月齢をクライアント描画へ受け渡す薄い保持層。 */
public final class MoonlightClientState {
    private static volatile boolean active;
    private static volatile int phase;
    private static volatile int phaseTicks;
    private static volatile int cycleTicks;

    private MoonlightClientState() {
    }

    public static void handle(MoonlightCycleSyncPayload payload) {
        active = payload.active();
        phase = payload.phase();
        phaseTicks = payload.phaseTicks();
        cycleTicks = payload.cycleTicks();
    }

    public static boolean active() { return active; }
    public static int phase() { return phase; }
    public static int phaseTicks() { return phaseTicks; }
    public static int cycleTicks() { return cycleTicks; }

    /** 戦闘相の表示月齢はサーバー側 enum を正本にし、写像を二重管理しない。 */
    public static int displayMoonPhase(int fallback) {
        if (!active) {
            return fallback;
        }
        com.understory.moonlight.MoonlightCycleData.Phase[] phases = com.understory.moonlight.MoonlightCycleData.Phase.values();
        return phase >= 0 && phase < phases.length ? phases[phase].displayMoonPhase() : fallback;
    }

    public static void clear() {
        active = false;
        phase = 0;
        phaseTicks = 0;
        cycleTicks = 0;
    }
}
