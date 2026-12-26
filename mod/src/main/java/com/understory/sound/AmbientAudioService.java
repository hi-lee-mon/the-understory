package com.understory.sound;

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

/** S2-05/C2-09：docs/19 §2.4 の環境床コントローラ。reef layoutの場所IDから床を発火する。MUS-01で間欠楽曲はMusicDirectionServiceへ移った。 */
public final class AmbientAudioService {
    private static final int BED_WAVE_TICKS = 22 * 20;
    private static final int BED_FOREST_TICKS = 24 * 20;
    private static final int BED_HARBOR_TICKS = 26 * 20;

    private enum Channel {
        BED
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
        }
        nextPlayAt.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
    }

    public static void onPlayerLoggedOut(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        nextPlayAt.remove(event.getEntity().getUUID());
    }

    public static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        nextPlayAt.clear();
    }

    private static void playBedIfDue(ServerPlayer player, ServerLevel level, long now, EnumMap<Channel, Long> channels) {
        String reefId = reefId(player, level);
        SoundEvent bed = bedForReef(reefId);
        if (bed == null || now < channels.getOrDefault(Channel.BED, 0L)) {
            return;
        }
        if (bed == UnderstorySoundEvents.AMBIENT_WAVE_HARBOR_BED.get()
                && com.understory.music.MusicDirectionService.theme02EpisodeOccupied(player.getUUID())) {
            // docs/19 §4.3の「床と交代する間欠型」。MUS-01以降、theme02のepisode占有は
            // MusicDirectionServiceへ問い合わせる（docs/80 §8.6）。終了後の次回評価で床へ戻す。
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


    /** VS-34/VS-60用。実サーバーの20tick境界を待たず、同じ選択ロジックを指定時刻で進める。 */
    public static void tickPlayerForVerification(ServerPlayer player, ServerLevel level, long now) {
        EnumMap<Channel, Long> channels = nextPlayAt.computeIfAbsent(player.getUUID(), id -> new EnumMap<>(Channel.class));
        playBedIfDue(player, level, now, channels);
    }

    public static void clearVerificationReservations() {
        nextPlayAt.clear();
    }

    /** 検証用の読み取り口。発火予約そのものは公開しない。 */
    public static boolean hasMusicReservation(UUID playerId) {
        return nextPlayAt.containsKey(playerId);
    }
}
