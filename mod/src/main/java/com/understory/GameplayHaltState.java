package com.understory;

import net.minecraft.server.MinecraftServer;

/**
 * gameplay周期処理を止めるべきserver停止settle状態の橋渡し。
 * 検証harnessが状態を書き、製品側wrapperはverify packageを参照せず読む。
 */
public final class GameplayHaltState {
    private static volatile MinecraftServer haltPendingServer;

    private GameplayHaltState() {
    }

    public static void markHaltPending(MinecraftServer server) {
        haltPendingServer = server;
    }

    public static void clearHaltPending(MinecraftServer server) {
        if (haltPendingServer == server) {
            haltPendingServer = null;
        }
    }

    public static boolean isHaltPending(MinecraftServer server) {
        return haltPendingServer == server;
    }
}
