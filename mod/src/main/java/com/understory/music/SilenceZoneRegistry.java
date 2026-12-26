package com.understory.music;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * MUS-06：silence zone providerの実区画registry（docs/80 §8.1/§12、docs/19 §1.1.1）。
 * 汀・無音区画では世界の音は実在しない——音楽はsuppression=SILENCE_ZONEとして即時停止する。
 * 区画はserver runtimeの登録簿で、Chapter 5（歌姫の汀）が本番の区画を登録する。
 * MUS-06ではinterfaceと代表検証まで——05連携の完全実装はChapter 5実装Issueへ残す。
 */
public final class SilenceZoneRegistry {

    /** 区画はdimensionつきの閉cuboid（両端 inclusive）。 */
    public record Zone(ResourceKey<Level> dimension,
                       int minX, int minY, int minZ,
                       int maxX, int maxY, int maxZ) {
        public boolean contains(Level level, BlockPos pos) {
            if (level.dimension() != dimension) {
                return false;
            }
            return pos.getX() >= minX && pos.getX() <= maxX
                    && pos.getY() >= minY && pos.getY() <= maxY
                    && pos.getZ() >= minZ && pos.getZ() <= maxZ;
        }
    }

    private static final Map<String, Zone> zones = new ConcurrentHashMap<>();

    private SilenceZoneRegistry() {
    }

    public static void registerZone(String name, Zone zone) {
        zones.put(name, zone);
    }

    public static void unregisterZone(String name) {
        zones.remove(name);
    }

    /** server停止時にruntimeを破棄する。区画の再登録は各章の責務。 */
    public static void clear() {
        zones.clear();
    }

    public static boolean inSilenceZone(ServerPlayer player) {
        if (zones.isEmpty()) {
            return false;
        }
        BlockPos pos = player.blockPosition();
        for (Zone zone : zones.values()) {
            if (zone.contains(player.level(), pos)) {
                return true;
            }
        }
        return false;
    }

    /** 検証用——登録区画数の観測。 */
    public static int zoneCountForVerification() {
        return zones.size();
    }
}
