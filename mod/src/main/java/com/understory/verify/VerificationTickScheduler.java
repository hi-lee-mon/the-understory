package com.understory.verify;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * 検証用の遅延実行。
 * MinecraftServer はhaveTime()がtrueの間、未来tickのTickTaskも即時実行するため、
 * TickTaskへdelayを書いてもtickをまたぐ待機にはならない。
 */
public final class VerificationTickScheduler {
    private static final Map<MinecraftServer, SchedulerState> STATES = new HashMap<>();
    private static long nextSequence = 0L;

    private VerificationTickScheduler() {
    }

    /** delayTicks回のserver tick後に実行する。1未満は即時実行と紛らわしいので禁止する。 */
    public static void schedule(MinecraftServer server, int delayTicks, Runnable runnable) {
        if (delayTicks < 1) {
            throw new IllegalArgumentException("delayTicks must be >= 1");
        }
        synchronized (STATES) {
            SchedulerState state = STATES.computeIfAbsent(server, unused -> new SchedulerState());
            state.tasks.add(new ScheduledTask(state.tick + delayTicks, nextSequence++, runnable));
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        List<ScheduledTask> due;
        synchronized (STATES) {
            SchedulerState state = STATES.get(server);
            if (state == null) {
                return;
            }
            state.tick++;
            due = new ArrayList<>();
            for (ScheduledTask task : state.tasks) {
                if (task.dueTick <= state.tick) {
                    due.add(task);
                }
            }
            if (!due.isEmpty()) {
                state.tasks.removeAll(due);
            }
            if (state.tasks.isEmpty()) {
                STATES.remove(server);
            }
        }
        due.sort(Comparator.comparingLong(ScheduledTask::sequence));
        for (ScheduledTask task : due) {
            task.runnable.run();
        }
    }

    public static void onServerStopping(ServerStoppingEvent event) {
        synchronized (STATES) {
            STATES.remove(event.getServer());
        }
    }

    private static final class SchedulerState {
        private long tick = 0L;
        private final List<ScheduledTask> tasks = new ArrayList<>();
    }

    private record ScheduledTask(long dueTick, long sequence, Runnable runnable) {
    }
}
