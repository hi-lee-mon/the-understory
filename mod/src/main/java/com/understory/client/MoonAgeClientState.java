package com.understory.client;

import com.understory.moonlight.MoonAgeService;
import com.understory.network.MoonAgeSyncPayload;

/** VS-24：クライアント側の月齢表示状態。VS-14 の空プロファイルへ重ねる表示層の接口。 */
public final class MoonAgeClientState {
    private static volatile boolean active;
    private static volatile int phase;

    private MoonAgeClientState() {
    }

    public static void handle(MoonAgeSyncPayload payload) {
        active = payload.active();
        phase = payload.phase();
    }

    public static boolean active() {
        return active;
    }

    /** 重ねる月齢をバニラ月テクスチャ番号で返す。inactive 時は -1。 */
    public static int moonTexturePhase() {
        if (!active) {
            return -1;
        }
        return MoonAgeService.moonTexturePhase(MoonAgeService.Phase.values()[phase]);
    }
}
