package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.List;

/**
 * H-01 検証フック——サーバー起動完了時に次元登録・チャンク生成・バイオーム配置を実機確認し、
 * 計測値をログへ書き出す（合格ライン①「登録・生成エラーゼロ」の観測基盤）。
 * 本線次元＋対照実験次元（highsea／amplified）を同一ワールド内で同時計測し、
 * noise_settings 差分が地形輪郭へ与える効果を比較する（検証②）。
 * H-01 検証は完了済みのため既定＝無効。再計測時は -Dunderstory.h01verify=true で有効化。
 */
public final class DimensionVerification {
    private static final int GRID_RADIUS = 2; // 5x5 チャンクの計測グリッド

    /** 計測対象：本線＋対照実験の並列次元 */
    private static final List<ResourceKey<Level>> TARGETS = List.of(
            UnderstoryLevelStems.THE_UNDERSTORY_LEVEL,
            UnderstoryLevelStems.HIGHSEA_LEVEL,
            UnderstoryLevelStems.AMPLIFIED_LEVEL);

    /** 全次元共用の計測中心 {x, z, landFound} —— 最初の次元で決定 */
    private static int[] sharedCenter = null;

    private DimensionVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.h01verify", "false"))) {
            return;
        }
        var server = event.getServer();
        TheUnderstory.LOGGER.info("[H-01] ==== dimension verification start ====");
        TheUnderstory.LOGGER.info("[H-01] registered levels: {}", (Object) server.levelKeys().toArray());

        for (ResourceKey<Level> key : TARGETS) {
            verifyDimension(server.getLevel(key), key);
        }
        TheUnderstory.LOGGER.info("[H-01] ==== dimension verification end ====");
        // 検証ランは自動停止——専用サーバーがポートを占有し続けて次回起動を阻害するのを防ぐ
        // （-Dunderstory.h01halt=false で停止を無効化——対話探索したい場合用）
        if (Boolean.parseBoolean(System.getProperty("understory.h01halt", "true"))) {
            TheUnderstory.LOGGER.info("[H-01] verification complete — halting server");
            server.halt(false);
        }
    }

    private static void verifyDimension(ServerLevel level, ResourceKey<Level> key) {
        String tag = "[H-01][" + key.location().getPath() + "]";
        if (level == null) {
            TheUnderstory.LOGGER.error("{} FAIL: dimension {} is not registered as a level", tag, key.location());
            return;
        }
        TheUnderstory.LOGGER.info("{} PASS: dimension registered", tag);

        DimensionType type = level.dimensionType();
        TheUnderstory.LOGGER.info("{} dimension_type as loaded: ambientLight={} fixedTime={} hasSkyLight={} hasCeiling={} natural={} coordinateScale={} minY={} height={} effects={}",
                tag, type.ambientLight(),
                type.fixedTime().isPresent() ? type.fixedTime().getAsLong() : "none",
                type.hasSkyLight(), type.hasCeiling(), type.natural(), type.coordinateScale(),
                type.minY(), type.height(), type.effectsLocation());

        // 計測中心の適応選択——固定シード原点附近が深海だと陸地依存の差分（amplified・陸/海比）が
        // 測れないため、気候ノイズの走査で最寄りの陸地（continentalness 高＝forest 判定）を中心に選ぶ。
        // 選択規則は全次元で同一（対照実験の純粋性を保つ）
        // 中心は最初の次元（本線）で決定して全次元で共用する——次元ごとの再選択は対照性を損なうため
        int centerX = 0;
        int centerZ = 0;
        boolean landFound;
        if (sharedCenter != null) {
            centerX = sharedCenter[0];
            centerZ = sharedCenter[1];
            landFound = sharedCenter[2] == 1;
        } else {
            landFound = false;
            outer:
            for (int r = 0; r <= 2048; r += 256) {
                for (int[] off : new int[][]{{r, 0}, {-r, 0}, {0, r}, {0, -r}, {r, r}, {-r, -r}, {r, -r}, {-r, r}}) {
                    Holder<Biome> biome = level.getNoiseBiome(off[0] >> 2, 64 >> 2, off[1] >> 2);
                    String name = biome.unwrapKey().map(k -> k.location().getPath()).orElse("unknown");
                    if (name.equals("moon_forest")) {
                        centerX = off[0];
                        centerZ = off[1];
                        landFound = true;
                        break outer;
                    }
                }
            }
            sharedCenter = new int[]{centerX, centerZ, landFound ? 1 : 0};
        }
        java.util.Map<String, Integer> wideScan = new java.util.TreeMap<>();
        // 広域バイオーム分布（±4096・stride64——気候ノイズ直接サンプルのため生成コストなし）
        for (int x = -4096; x <= 4096; x += 64) {
            for (int z = -4096; z <= 4096; z += 64) {
                Holder<Biome> biome = level.getNoiseBiome(x >> 2, 64 >> 2, z >> 2);
                String name = biome.unwrapKey().map(k -> k.location().getPath()).orElse("unknown");
                wideScan.merge(name, 1, Integer::sum);
            }
        }
        TheUnderstory.LOGGER.info("{} measurement center: ({}, {}) landFound={} | wide biome distribution (+-4096): {}",
                tag, centerX, centerZ, landFound, wideScan);

        // 計測範囲（中心±128 ブロック＝チャンク -8..8）のチャンクを明示生成——
        // 未生成チャンクの heightmap はフォールバック値を返すため、生成なしの計測は汚染される（実機で確認）
        int centerChunkX = centerX >> 4;
        int centerChunkZ = centerZ >> 4;
        long worstNanos = 0;
        long totalNanos = 0;
        int generated = 0;
        int errors = 0;
        java.util.List<Double> timings = new java.util.ArrayList<>();
        for (int cx = centerChunkX - 8; cx <= centerChunkX + 8; cx++) {
            for (int cz = centerChunkZ - 8; cz <= centerChunkZ + 8; cz++) {
                long start = System.nanoTime();
                try {
                    ChunkAccess chunk = level.getChunk(cx, cz);
                    long elapsed = System.nanoTime() - start;
                    totalNanos += elapsed;
                    worstNanos = Math.max(worstNanos, elapsed);
                    timings.add(elapsed / 1_000_000.0);
                    generated++;
                } catch (Exception e) {
                    errors++;
                    TheUnderstory.LOGGER.error("{} chunk generation error at ({}, {})", tag, cx, cz, e);
                }
            }
        }
        timings.sort(Double::compareTo);
        double avgMs = generated == 0 ? -1 : totalNanos / 1_000_000.0 / generated;
        double worstMs = worstNanos / 1_000_000.0;
        double p95Ms = timings.isEmpty() ? -1 : timings.get((int) (timings.size() * 0.95));
        double medianMs = timings.isEmpty() ? -1 : timings.get(timings.size() / 2);
        TheUnderstory.LOGGER.info("{} chunk generation: generated={} errors={} avgMsPerChunk={} medianMs={} p95Ms={} worstMs={}",
                tag, generated, errors, String.format("%.2f", avgMs), String.format("%.2f", medianMs),
                String.format("%.2f", p95Ms), String.format("%.2f", worstMs));

        // バイオーム配置——分布カウント（配置の決定性・偏りの確認用データ。検証③）
        // getNoiseBiome は気候ノイズ直接サンプルでチャンク生成を伴わないため広域を走査できる
        java.util.Map<String, Integer> biomeCounts = new java.util.TreeMap<>();
        StringBuilder biomeLine = new StringBuilder();
        for (int x = centerX - 128; x <= centerX + 128; x += 16) {
            for (int z = centerZ - 128; z <= centerZ + 128; z += 16) {
                Holder<Biome> biome = level.getNoiseBiome(x >> 2, 64 >> 2, z >> 2);
                String name = biome.unwrapKey().map(k -> k.location().getPath()).orElse("unknown");
                biomeCounts.merge(name, 1, Integer::sum);
            }
        }
        for (int[] pos : new int[][]{{0, 0}, {256, 256}, {-512, 128}, {1024, -768}}) {
            Holder<Biome> biome = level.getNoiseBiome(pos[0] >> 2, 64 >> 2, pos[1] >> 2);
            if (!biomeLine.isEmpty()) {
                biomeLine.append(" | ");
            }
            biomeLine.append("(").append(pos[0]).append(",").append(pos[1]).append(")=")
                    .append(biome.unwrapKey().map(k -> k.location().getPath()).orElse("unknown"));
        }
        TheUnderstory.LOGGER.info("{} biome distribution in sample region: {}", tag, biomeCounts);
        TheUnderstory.LOGGER.info("{} biome point samples: {}", tag, biomeLine);

        // 地形輪郭メトリクス：地表面高さの分布（noise_settings 制御の輪郭確認用・検証②）
        // WORLD_SURFACE は水面も非空気として数える——海/陸の判定には OCEAN_FLOOR（水を無視する固体面）を使う
        int seaLevel = level.getChunkSource().getGenerator().getSeaLevel();
        int land = 0;
        int sampled = 0;
        int minY = Integer.MAX_VALUE;
        int maxY = Integer.MIN_VALUE;
        long sumY = 0;
        long sumSq = 0;
        for (int x = centerX - 128; x <= centerX + 128; x += 16) {
            for (int z = centerZ - 128; z <= centerZ + 128; z += 16) {
                int surfaceY = level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z);
                if (surfaceY > seaLevel) {
                    land++;
                }
                minY = Math.min(minY, surfaceY);
                maxY = Math.max(maxY, surfaceY);
                sumY += surfaceY;
                sumSq += (long) surfaceY * surfaceY;
                sampled++;
            }
        }
        double mean = (double) sumY / sampled;
        double variance = (double) sumSq / sampled - mean * mean;
        TheUnderstory.LOGGER.info("{} surface metrics (ocean_floor): seaLevel={} landRatio={}/{} minY={} maxY={} meanY={} stdY={}",
                tag, seaLevel, land, sampled, minY, maxY,
                String.format("%.1f", mean), String.format("%.1f", Math.sqrt(Math.max(variance, 0))));
    }
}
