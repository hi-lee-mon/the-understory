package com.understory.worldgen;

import com.understory.TheUnderstory;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.BootstrapContext;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.Noises;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

import java.util.List;

/**
 * VS-07：案C ハイブリッドの noise_settings。
 * 島の輪郭・高さ・海域は IslandSkeleton（配置表駆動・シード非依存）が決め、
 * バニラの3Dノイズを小さく足して肌だけシードで変える。
 * highsea/amplified は H-01 の対照資産として残す。
 */
public final class UnderstoryNoiseSettings {
    public static final ResourceKey<NoiseGeneratorSettings> THE_UNDERSTORY_NOISE = key("the_understory");
    public static final ResourceKey<NoiseGeneratorSettings> HIGHSEA_NOISE = key("the_understory_highsea");
    public static final ResourceKey<NoiseGeneratorSettings> AMPLIFIED_NOISE = key("the_understory_amplified");

    private static ResourceKey<NoiseGeneratorSettings> key(String path) {
        return ResourceKey.create(Registries.NOISE_SETTINGS,
                ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, path));
    }

    private UnderstoryNoiseSettings() {
    }

    public static void bootstrap(BootstrapContext<NoiseGeneratorSettings> context) {
        HolderGetter<NormalNoise.NoiseParameters> noiseParameters = context.lookup(Registries.NOISE);
        NoiseGeneratorSettings baseline = NoiseGeneratorSettings.overworld(context, false, false);
        context.register(THE_UNDERSTORY_NOISE, reefNoiseSettings(noiseParameters));

        context.register(HIGHSEA_NOISE, new NoiseGeneratorSettings(
                baseline.noiseSettings(),
                baseline.defaultBlock(),
                baseline.defaultFluid(),
                baseline.noiseRouter(),
                baseline.surfaceRule(),
                baseline.spawnTarget(),
                75,
                baseline.disableMobGeneration(),
                baseline.aquifersEnabled(),
                baseline.oreVeinsEnabled(),
                baseline.useLegacyRandomSource()
        ));
        context.register(AMPLIFIED_NOISE, NoiseGeneratorSettings.overworld(context, true, false));
    }

    private static NoiseGeneratorSettings reefNoiseSettings(HolderGetter<NormalNoise.NoiseParameters> noiseParameters) {
        DensityFunction height = DensityFunctions.cache2d(IslandHeightfieldDensityFunction.INSTANCE);
        DensityFunction y = DensityFunctions.yClampedGradient(-64, 320, -64, 320);
        DensityFunction skeleton = DensityFunctions.mul(
                DensityFunctions.constant(0.125),
                DensityFunctions.add(height, DensityFunctions.mul(y, DensityFunctions.constant(-1.0))));
        DensityFunction skin = DensityFunctions.noise(noiseParameters.getOrThrow(Noises.SURFACE), 0.035, 0.08);
        DensityFunction finalDensity = DensityFunctions.interpolated(DensityFunctions.add(
                skeleton,
                DensityFunctions.mul(skin, DensityFunctions.constant(0.055))));
        DensityFunction zero = DensityFunctions.zero();
        NoiseRouter router = new NoiseRouter(
                zero, zero, zero, zero,
                zero, zero, zero, zero, zero, zero,
                skeleton,
                finalDensity,
                zero, zero, zero);
        return new NoiseGeneratorSettings(
                // dimension_type の建築高は384のまま残し、地形生成だけ上限96へ圧縮する。
                // 島体の骨格上限は90なので、上空の空気を密度計算しない分だけ生成負荷を下げる。
                NoiseSettings.create(-64, 160, 1, 2),
                Blocks.STONE.defaultBlockState(),
                Blocks.WATER.defaultBlockState(),
                router,
                ReefSurfaceRuleSource.INSTANCE,
                List.of(),
                63,
                false,
                false,
                false,
                false);
    }

}
