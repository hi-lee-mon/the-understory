package com.understory.worldgen;

import com.understory.TheUnderstory;
import com.mojang.datafixers.util.Pair;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.BootstrapContext;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;

import java.util.List;

/**
 * H-01 スパイク：国次元の LevelStem（dimension）定義。
 * 本線1件＋対照実験2件（同一シード・同一ワールドで noise_settings 差分を同時計測するための並列次元——
 * スパイク用の検証資産であり製品には残さない）。
 * バイオーム配置は決定論的な MultiNoise——continentalness の値域で浜（海/沿岸）と林（内陸）を分ける
 * 実験配置。座標→バイオームの安定性（検証③）を確認するための最小2件構成。
 */
public final class UnderstoryLevelStems {
    public static final ResourceKey<LevelStem> THE_UNDERSTORY_STEM = stemKey("the_understory");
    public static final ResourceKey<LevelStem> HIGHSEA_STEM = stemKey("the_understory_highsea");
    public static final ResourceKey<LevelStem> AMPLIFIED_STEM = stemKey("the_understory_amplified");

    /** 実機でのレベル参照用キー（Registries.DIMENSION）——パスは stem と同一 */
    public static final ResourceKey<Level> THE_UNDERSTORY_LEVEL = levelKey("the_understory");
    public static final ResourceKey<Level> HIGHSEA_LEVEL = levelKey("the_understory_highsea");
    public static final ResourceKey<Level> AMPLIFIED_LEVEL = levelKey("the_understory_amplified");

    private static ResourceKey<LevelStem> stemKey(String path) {
        return ResourceKey.create(Registries.LEVEL_STEM,
                ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, path));
    }

    private static ResourceKey<Level> levelKey(String path) {
        return ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, path));
    }

    private UnderstoryLevelStems() {
    }

    public static void bootstrap(BootstrapContext<LevelStem> context) {
        HolderGetter<DimensionType> dimensionTypes = context.lookup(Registries.DIMENSION_TYPE);
        HolderGetter<Biome> biomes = context.lookup(Registries.BIOME);
        HolderGetter<NoiseGeneratorSettings> noiseSettings = context.lookup(Registries.NOISE_SETTINGS);

        var dimType = dimensionTypes.getOrThrow(UnderstoryDimensionTypes.THE_UNDERSTORY_TYPE);

        context.register(THE_UNDERSTORY_STEM, new LevelStem(dimType,
                makeGenerator(biomes, noiseSettings, UnderstoryNoiseSettings.THE_UNDERSTORY_NOISE)));
        context.register(HIGHSEA_STEM, new LevelStem(dimType,
                makeGenerator(biomes, noiseSettings, UnderstoryNoiseSettings.HIGHSEA_NOISE)));
        context.register(AMPLIFIED_STEM, new LevelStem(dimType,
                makeGenerator(biomes, noiseSettings, UnderstoryNoiseSettings.AMPLIFIED_NOISE)));
    }

    private static NoiseBasedChunkGenerator makeGenerator(HolderGetter<Biome> biomes,
                                                          HolderGetter<NoiseGeneratorSettings> noiseSettings,
                                                          ResourceKey<NoiseGeneratorSettings> noiseKey) {
        Climate.Parameter fullRange = Climate.Parameter.span(-2.0F, 2.0F);
        Climate.Parameter zeroDepth = Climate.Parameter.point(0.0F);

        // 海/沿岸（continentalness 低）＝漂着浜、内陸（高）＝月の林——配置決定性の検証用スプリット
        Climate.ParameterPoint beachPoint = new Climate.ParameterPoint(
                fullRange, fullRange,
                Climate.Parameter.span(-2.0F, 0.11F),
                fullRange, zeroDepth, fullRange, 0L);
        Climate.ParameterPoint forestPoint = new Climate.ParameterPoint(
                fullRange, fullRange,
                Climate.Parameter.span(0.11F, 2.0F),
                fullRange, zeroDepth, fullRange, 0L);

        MultiNoiseBiomeSource biomeSource = MultiNoiseBiomeSource.createFromList(
                new Climate.ParameterList<>(List.of(
                        Pair.of(beachPoint, biomes.getOrThrow(UnderstoryBiomes.DRIFT_BEACH)),
                        Pair.of(forestPoint, biomes.getOrThrow(UnderstoryBiomes.MOON_FOREST)))));

        return new NoiseBasedChunkGenerator(biomeSource, noiseSettings.getOrThrow(noiseKey));
    }
}
