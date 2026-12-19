package com.understory.verify;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;

/** server thread上の処理を、意図的な遅延なしにserver task queueへ続ける。 */
public final class VerificationServerContinuation {
    private VerificationServerContinuation() {
    }

    /**
     * 遅延ではなく、イベントや非同期callbackの再入を避けるためのcontinuationを積む。
     * 未来tickのTickTaskはhaveTime()中に即時実行されるが、ここでは現在tickを指定し、
     * 即時実行されてもよい処理だけを対象にする。serverに余裕がないときは通常のtask queueとして次tickへ回る。
     */
    public static void run(MinecraftServer server, Runnable runnable) {
        server.tell(new TickTask(server.getTickCount(), runnable));
    }
}
