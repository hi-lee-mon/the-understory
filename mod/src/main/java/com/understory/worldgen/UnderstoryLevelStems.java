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
 * 国次元の LevelStem 定義。VS-07 以降、本線は環礁配置表連動の biome source を使う。
 * highsea/amplified は H-01 の対照資産なので、バイオーム配置も従来の MultiNoise のまま残す。
 */
public final class UnderstoryLevelStems {
    public static final ResourceKey<LevelStem> THE_UNDERSTORY_STEM = stemKey("the_understory");
    public static final ResourceKey<LevelStem> HIGHSEA_STEM = stemKey("the_understory_highsea");
    public static final ResourceKey<LevelStem> AMPLIFIED_STEM = stemKey("the_understory_amplified");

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
        ReefBiomeSource reefBiomes = new ReefBiomeSource(
                java.util.Map.of(
                        "drift_beach", biomes.getOrThrow(UnderstoryBiomes.DRIFT_BEACH),
                        "moon_forest", biomes.getOrThrow(UnderstoryBiomes.MOON_FOREST),
                        "unread_harbor", biomes.getOrThrow(UnderstoryBiomes.UNREAD_HARBOR)),
                biomes.getOrThrow(UnderstoryBiomes.UNDERSTORY_SEA));

        context.register(THE_UNDERSTORY_STEM, new LevelStem(dimType,
                new NoiseBasedChunkGenerator(reefBiomes, noiseSettings.getOrThrow(UnderstoryNoiseSettings.THE_UNDERSTORY_NOISE))));
        context.register(HIGHSEA_STEM, new LevelStem(dimType,
                makeControlGenerator(biomes, noiseSettings, UnderstoryNoiseSettings.HIGHSEA_NOISE)));
        context.register(AMPLIFIED_STEM, new LevelStem(dimType,
                makeControlGenerator(biomes, noiseSettings, UnderstoryNoiseSettings.AMPLIFIED_NOISE)));
    }

    private static NoiseBasedChunkGenerator makeControlGenerator(HolderGetter<Biome> biomes,
                                                                 HolderGetter<NoiseGeneratorSettings> noiseSettings,
                                                                 ResourceKey<NoiseGeneratorSettings> noiseKey) {
        Climate.Parameter fullRange = Climate.Parameter.span(-2.0F, 2.0F);
        Climate.Parameter zeroDepth = Climate.Parameter.point(0.0F);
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
