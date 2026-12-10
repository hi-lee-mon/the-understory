package com.understory.moonlight;

import com.understory.network.MoonAgeSyncPayload;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * VS-24：戦闘スコープの45秒月齢状態機械。
 * ワールド時刻・バニラ月齢は触らず、表示はクライアント同期で VS-14 の空プロファイルへ重ねる。
 * 周期：欠け14秒→半月12秒→満ち14秒→満月窓5秒（900tick）。
 */
public final class MoonAgeService {
    public static final int WANING_TICKS = 280;
    public static final int HALF_TICKS = 240;
    public static final int WAXING_TICKS = 280;
    public static final int FULL_WINDOW_TICKS = 100;
    public static final int CYCLE_TICKS = WANING_TICKS + HALF_TICKS + WAXING_TICKS + FULL_WINDOW_TICKS;

    private static final String DATA_NAME = "understory_moon_age";

    public enum Phase {
        WANING, HALF, WAXING, FULL_WINDOW
    }

    private MoonAgeService() {
    }

    public record MoonAgeState(boolean active, long startGameTime, int lastPhase, int transitionCount, long lastTransitionTick) {
    }

    /** 経過tickから相を求める純粋関数。ハーネスは境界値をここで直接検証する。 */
    public static Phase phaseAt(long elapsedTicks) {
        long t = Math.floorMod(elapsedTicks, CYCLE_TICKS);
        if (t < WANING_TICKS) {
            return Phase.WANING;
        }
        if (t < WANING_TICKS + HALF_TICKS) {
            return Phase.HALF;
        }
        if (t < WANING_TICKS + HALF_TICKS + WAXING_TICKS) {
            return Phase.WAXING;
        }
        return Phase.FULL_WINDOW;
    }

    /** 空の月テクスチャ（バニラ月齢0..7）への対応。VS-14のプロファイルへ重ねる表示層の写像。 */
    public static int moonTexturePhase(Phase phase) {
        return switch (phase) {
            case WANING -> 3;
            case HALF -> 6;
            case WAXING -> 7;
            case FULL_WINDOW -> 0;
        };
    }

    public static MoonAgeData data(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(MoonAgeData.factory(), DATA_NAME);
    }

    public static void start(MinecraftServer server) {
        start(server, server.overworld().getGameTime());
    }

    public static void start(MinecraftServer server, long startGameTime) {
        MoonAgeData data = data(server);
        data.start(startGameTime);
        sync(server, data);
    }

    public static void stop(MinecraftServer server) {
        MoonAgeData data = data(server);
        data.stop();
        sync(server, data);
    }

    public static boolean isActive(MinecraftServer server) {
        return data(server).active();
    }

    public static Phase currentPhase(MinecraftServer server) {
        MoonAgeData data = data(server);
        if (!data.active()) {
            return Phase.WANING;
        }
        return phaseAt(server.overworld().getGameTime() - data.startGameTime());
    }

    public static void onServerTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
        tickMachine(event.getServer());
    }

    public static void tickMachine(MinecraftServer server) {
        MoonAgeData data = data(server);
        if (!data.active()) {
            return;
        }
        long now = server.overworld().getGameTime();
        Phase phase = phaseAt(now - data.startGameTime());
        if (phase.ordinal() != data.lastPhase()) {
            fireTransition(server, phase);
            data.recordTransition(phase.ordinal(), now);
        }
        if (now % 20 == 0) {
            sync(server, data);
        }
    }

    /** 月齢転相と満月窓の仮SEをサーバー権威の共有イベントとして国の全員へ発火する。 */
    private static void fireTransition(MinecraftServer server, Phase phase) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        var sound = phase == Phase.FULL_WINDOW ? SoundEvents.BELL_BLOCK : SoundEvents.NOTE_BLOCK_CHIME.value();
        for (ServerPlayer player : level.players()) {
            level.playSound(null, player.blockPosition(), sound, SoundSource.AMBIENT, 1.0F,
                    phase == Phase.FULL_WINDOW ? 1.0F : 1.4F);
        }
    }

    private static void sync(MinecraftServer server, MoonAgeData data) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        long elapsed = data.active() ? server.overworld().getGameTime() - data.startGameTime() : 0;
        long cycleTick = data.active() ? Math.floorMod(elapsed, CYCLE_TICKS) : 0;
        MoonAgeSyncPayload payload = new MoonAgeSyncPayload(
                data.active(), currentPhase(server).ordinal(), cycleTick, CYCLE_TICKS);
        for (ServerPlayer player : level.players()) {
            PacketDistributor.sendToPlayer(player, payload);
        }
    }
}
