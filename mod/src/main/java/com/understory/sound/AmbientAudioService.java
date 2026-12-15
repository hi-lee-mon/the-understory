package com.understory.sound;

import com.understory.encounter.MoonWolfData;
import com.understory.encounter.MoonWolfService;
import com.understory.chapter.ChapterProgressData;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** S2-05：docs/19 §2.4 の環境床コントローラ。外部modへ寄らず、サーバーが主環礁床と間欠楽曲を発火する。 */
public final class AmbientAudioService {
    private static final int BED_WAVE_TICKS = 22 * 20;
    private static final int BED_FOREST_TICKS = 24 * 20;
    private static final int MUSIC_AMB_TICKS = 64 * 20;
    private static final int MUSIC_THEME_TICKS = 72 * 20;
    private static final int MUSIC_VILLAGE_TICKS = 58 * 20;
    private static final int MUSIC_BOSS_TICKS = 76 * 20;

    private enum Channel {
        BED,
        MUSIC
    }

    private enum Region {
        DRIFT_BEACH,
        MOONLIT_ISLET,
        MOON_FOREST,
        OUTSIDE
    }

    private static final Map<UUID, EnumMap<Channel, Long>> nextPlayAt = new HashMap<>();

    private AmbientAudioService() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % 20 != 0) {
            return;
        }
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        long now = level.getGameTime();
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator()) {
                continue;
            }
            EnumMap<Channel, Long> channels = nextPlayAt.computeIfAbsent(player.getUUID(), id -> new EnumMap<>(Channel.class));
            playBedIfDue(player, level, now, channels);
            playMusicIfDue(player, level, now, channels);
        }
        nextPlayAt.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
    }

    private static void playBedIfDue(ServerPlayer player, ServerLevel level, long now, EnumMap<Channel, Long> channels) {
        Region region = region(player.blockPosition());
        SoundEvent bed = switch (region) {
            case DRIFT_BEACH, MOONLIT_ISLET -> UnderstorySoundEvents.AMBIENT_WAVE_RASPY_BED.get();
            case MOON_FOREST -> UnderstorySoundEvents.AMBIENT_FOREST_MOON_BED.get();
            case OUTSIDE -> null;
        };
        if (bed == null || now < channels.getOrDefault(Channel.BED, 0L)) {
            return;
        }
        playAttached(player, bed, SoundSource.AMBIENT, 0.20F, 0.96F + player.getRandom().nextFloat() * 0.08F);
        int base = region == Region.MOON_FOREST ? BED_FOREST_TICKS : BED_WAVE_TICKS;
        // 疑似ループの重なり。終端フェードを作った素材なので、わずかに早めに次を入れる。
        channels.put(Channel.BED, now + base - 30L + player.getRandom().nextInt(9) - 4L);
    }

    private static void playMusicIfDue(ServerPlayer player, ServerLevel level, long now, EnumMap<Channel, Long> channels) {
        if (!channels.containsKey(Channel.MUSIC)) {
            channels.put(Channel.MUSIC, now + 8L * 20L);
        }
        if (now < channels.getOrDefault(Channel.MUSIC, Long.MAX_VALUE)) {
            return;
        }
        MusicChoice choice = musicChoice(player, level);
        playAttached(player, choice.sound(), SoundSource.MUSIC, choice.volume(), 1.0F);
        int silence = 30 * 20 + player.getRandom().nextInt(61 * 20);
        channels.put(Channel.MUSIC, now + choice.durationTicks() + silence);
    }

    private static MusicChoice musicChoice(ServerPlayer player, ServerLevel level) {
        MoonWolfData wolf = MoonWolfService.data(level.getServer());
        boolean bossActive = wolf.state() == MoonWolfData.CombatState.ENGAGED
                || wolf.state() == MoonWolfData.CombatState.INTERLUDE
                || wolf.state() == MoonWolfData.CombatState.RETURNING_LIGHT;
        if (bossActive && (wolf.isParticipant(player.getUUID())
                || player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(MoonWolfService.arenaCenter())) <= 60.0D * 60.0D)) {
            return new MusicChoice(UnderstorySoundEvents.MUSIC_BOSS_01.get(), MUSIC_BOSS_TICKS, 0.34F);
        }
        Region region = region(player.blockPosition());
        boolean chapterRescued = ChapterProgressData.get(level.getServer()).chapter(com.understory.chapter.ChapterProgressData.CHAPTER01_CANONICAL).worldEffectsApplied;
        if (chapterRescued && nearVillage(player.blockPosition())) {
            return new MusicChoice(UnderstorySoundEvents.MUSIC_VILLAGE.get(), MUSIC_VILLAGE_TICKS, 0.25F);
        }
        if (region == Region.MOON_FOREST) {
            return new MusicChoice(UnderstorySoundEvents.MUSIC_THEME_01.get(), MUSIC_THEME_TICKS, 0.26F);
        }
        return new MusicChoice(UnderstorySoundEvents.MUSIC_AMB_00.get(), MUSIC_AMB_TICKS, 0.22F);
    }

    private static Region region(BlockPos pos) {
        if (insideEllipse(pos, 330, 125, 45, 28)) {
            return Region.MOONLIT_ISLET;
        }
        if (insideEllipse(pos, 300, 20, 125, 75)) {
            return Region.MOON_FOREST;
        }
        if (insideEllipse(pos, 0, 0, 105, 160)) {
            return Region.DRIFT_BEACH;
        }
        return Region.OUTSIDE;
    }

    private static boolean insideEllipse(BlockPos pos, int centerX, int centerZ, int radiusX, int radiusZ) {
        double dx = (pos.getX() - centerX) / (double) radiusX;
        double dz = (pos.getZ() - centerZ) / (double) radiusZ;
        return dx * dx + dz * dz <= 1.0D;
    }

    private static boolean nearVillage(BlockPos pos) {
        int dx = pos.getX() + 76;
        int dz = pos.getZ() - 8;
        return dx * dx + dz * dz <= 42 * 42;
    }

    private static void playAttached(ServerPlayer player, SoundEvent sound, SoundSource source, float volume, float pitch) {
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundEntityPacket(
                net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound),
                source, player, volume, pitch, player.getRandom().nextLong()));
    }

    private record MusicChoice(SoundEvent sound, int durationTicks, float volume) {
    }

    /** VS-34用。実サーバーの20tick境界を待たず、同じ選択ロジックを指定時刻で進める。 */
    public static void tickPlayerForVerification(ServerPlayer player, ServerLevel level, long now) {
        EnumMap<Channel, Long> channels = nextPlayAt.computeIfAbsent(player.getUUID(), id -> new EnumMap<>(Channel.class));
        playBedIfDue(player, level, now, channels);
        playMusicIfDue(player, level, now, channels);
    }

    public static void clearVerificationReservations() {
        nextPlayAt.clear();
    }

    /** 検証用の読み取り口。発火予約そのものは公開しない。 */
    public static boolean hasMusicReservation(UUID playerId) {
        return nextPlayAt.containsKey(playerId);
    }
}
