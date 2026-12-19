package com.understory.sound;

import com.understory.chapter.ChapterProgressData;
import com.understory.encounter.MoonWolfData;
import com.understory.encounter.MoonWolfService;
import com.understory.encounter.UnreadShipEncounterData;
import com.understory.encounter.UnreadShipEncounterService;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.world.ZoneResolver;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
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

/** S2-05/C2-09：docs/19 §2.4 の環境床コントローラ。reef layoutの場所IDから床と間欠楽曲を発火する。 */
public final class AmbientAudioService {
    private static final int BED_WAVE_TICKS = 22 * 20;
    private static final int BED_FOREST_TICKS = 24 * 20;
    private static final int BED_HARBOR_TICKS = 26 * 20;
    private static final int MUSIC_AMB_TICKS = 64 * 20;
    private static final int MUSIC_THEME_TICKS = 72 * 20;
    private static final int MUSIC_THEME_02_TICKS = 68 * 20;
    private static final int MUSIC_VILLAGE_TICKS = 58 * 20;
    private static final int MUSIC_BOSS_TICKS = 76 * 20;

    private enum Channel {
        BED,
        MUSIC
    }

    private static final Map<UUID, EnumMap<Channel, Long>> nextPlayAt = new HashMap<>();
    private static final Map<UUID, Long> theme02PlayingUntil = new HashMap<>();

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
        theme02PlayingUntil.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
    }

    public static void onPlayerLoggedOut(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        nextPlayAt.remove(event.getEntity().getUUID());
        theme02PlayingUntil.remove(event.getEntity().getUUID());
    }

    public static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        nextPlayAt.clear();
        theme02PlayingUntil.clear();
    }

    private static void playBedIfDue(ServerPlayer player, ServerLevel level, long now, EnumMap<Channel, Long> channels) {
        String reefId = reefId(player, level);
        SoundEvent bed = bedForReef(reefId);
        if (bed == null || now < channels.getOrDefault(Channel.BED, 0L)) {
            return;
        }
        if (bed == UnderstorySoundEvents.AMBIENT_WAVE_HARBOR_BED.get()
                && now < theme02PlayingUntil.getOrDefault(player.getUUID(), Long.MIN_VALUE)) {
            // docs/19 §4.3の「床と交代する間欠型」。theme02の再生中は床を重ねず、終了後の次回評価で床へ戻す。
            return;
        }
        playAttached(player, bed, SoundSource.AMBIENT, 0.20F, 0.96F + player.getRandom().nextFloat() * 0.08F);
        int base = switch (reefId == null ? "" : reefId) {
            case "moon_forest" -> BED_FOREST_TICKS;
            case "unread_harbor" -> BED_HARBOR_TICKS;
            default -> BED_WAVE_TICKS;
        };
        // 疑似ループの重なり。終端フェードを作った素材なので、わずかに早めに次を入れる。
        channels.put(Channel.BED, now + base - 30L + player.getRandom().nextInt(9) - 4L);
    }

    private static SoundEvent bedForReef(String reefId) {
        if ("drift_beach".equals(reefId) || "moonlit_islet".equals(reefId)) {
            return UnderstorySoundEvents.AMBIENT_WAVE_RASPY_BED.get();
        }
        if ("moon_forest".equals(reefId)) {
            return UnderstorySoundEvents.AMBIENT_FOREST_MOON_BED.get();
        }
        if ("unread_harbor".equals(reefId)) {
            return UnderstorySoundEvents.AMBIENT_WAVE_HARBOR_BED.get();
        }
        return null;
    }

    private static void playMusicIfDue(ServerPlayer player, ServerLevel level, long now, EnumMap<Channel, Long> channels) {
        if (!channels.containsKey(Channel.MUSIC)) {
            channels.put(Channel.MUSIC, now + 8L * 20L);
        }
        if (now < channels.getOrDefault(Channel.MUSIC, Long.MAX_VALUE)) {
            return;
        }
        MusicChoice choice = musicChoice(player, level);
        if (choice == null) {
            // 正式なboss stemができるまでの抑制。毎秒再評価せず、戦闘終了後も短い遅延で楽曲へ戻す。
            channels.put(Channel.MUSIC, now + 10L * 20L);
            return;
        }
        playAttached(player, choice.sound(), SoundSource.MUSIC, choice.volume(), 1.0F);
        if (choice.sound() == UnderstorySoundEvents.MUSIC_THEME_02.get()) {
            theme02PlayingUntil.put(player.getUUID(), now + choice.durationTicks());
        }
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
        if (unreadShipMusicSuppressed(player, level)) {
            return null;
        }
        String reefId = reefId(player, level);
        boolean chapterRescued = ChapterProgressData.get(level.getServer()).chapter(com.understory.chapter.ChapterProgressData.CHAPTER01_CANONICAL).worldEffectsApplied;
        if (chapterRescued && nearVillage(player.blockPosition())) {
            return new MusicChoice(UnderstorySoundEvents.MUSIC_VILLAGE.get(), MUSIC_VILLAGE_TICKS, 0.25F);
        }
        if ("unread_harbor".equals(reefId)) {
            return new MusicChoice(UnderstorySoundEvents.MUSIC_THEME_02.get(), MUSIC_THEME_02_TICKS, 0.25F);
        }
        if ("moon_forest".equals(reefId)) {
            return new MusicChoice(UnderstorySoundEvents.MUSIC_THEME_01.get(), MUSIC_THEME_TICKS, 0.26F);
        }
        return new MusicChoice(UnderstorySoundEvents.MUSIC_AMB_00.get(), MUSIC_AMB_TICKS, 0.22F);
    }

    private static boolean unreadShipMusicSuppressed(ServerPlayer player, ServerLevel level) {
        if (!"unread_harbor".equals(reefId(player, level))) {
            return false;
        }
        UnreadShipEncounterData data = UnreadShipEncounterService.data(level.getServer());
        boolean encounterOpen = data.state().combatActive() || data.state() == UnreadShipEncounterData.EncounterState.INTERMISSION;
        return encounterOpen && (data.isParticipant(player.getUUID()) || UnreadShipEncounterService.insideBossArena(player.blockPosition()));
    }

    private static String reefId(ServerPlayer player, ServerLevel level) {
        return ZoneResolver.resolveReefId(level.getServer(), level.dimension(), player.blockPosition());
    }

    private static boolean nearVillage(BlockPos pos) {
        int dx = pos.getX() + 76;
        int dz = pos.getZ() - 8;
        return dx * dx + dz * dz <= 42 * 42;
    }

    static void playAttached(ServerPlayer player, SoundEvent sound, SoundSource source, float volume, float pitch) {
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundEntityPacket(
                BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound),
                source, player, volume, pitch, player.getRandom().nextLong()));
        MeasurementGameplayService.recordServerSoundForPlayer(player, BuiltInRegistries.SOUND_EVENT.getKey(sound));
    }

    private record MusicChoice(SoundEvent sound, int durationTicks, float volume) {
    }

    /** VS-34/VS-60用。実サーバーの20tick境界を待たず、同じ選択ロジックを指定時刻で進める。 */
    public static void tickPlayerForVerification(ServerPlayer player, ServerLevel level, long now) {
        EnumMap<Channel, Long> channels = nextPlayAt.computeIfAbsent(player.getUUID(), id -> new EnumMap<>(Channel.class));
        playBedIfDue(player, level, now, channels);
        playMusicIfDue(player, level, now, channels);
    }

    public static void clearVerificationReservations() {
        nextPlayAt.clear();
        theme02PlayingUntil.clear();
    }

    /** 検証用の読み取り口。発火予約そのものは公開しない。 */
    public static boolean hasMusicReservation(UUID playerId) {
        return nextPlayAt.containsKey(playerId);
    }
}
