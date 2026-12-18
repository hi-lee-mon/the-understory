package com.understory.worldgen;

import com.understory.TheUnderstory;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.BootstrapContext;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeSpecialEffects;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.levelgen.carver.ConfiguredWorldCarver;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

/**
 * 国の最小バイオーム3件。
 * 漂着浜（drift_beach）＝かすれた朝靄の浜、満ちなかった月の林（moon_forest）＝常夜の林、
 * understory_sea＝環礁間の停滞した海。色彩値は実装初期値であり正典ではない。
 */
public final class UnderstoryBiomes {
    public static final ResourceKey<Biome> DRIFT_BEACH = ResourceKey.create(
            Registries.BIOME,
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "drift_beach"));
    public static final ResourceKey<Biome> MOON_FOREST = ResourceKey.create(
            Registries.BIOME,
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "moon_forest"));
    public static final ResourceKey<Biome> UNDERSTORY_SEA = ResourceKey.create(
            Registries.BIOME,
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "understory_sea"));
    public static final ResourceKey<Biome> UNREAD_HARBOR = ResourceKey.create(
            Registries.BIOME,
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "unread_harbor"));

    /** 環礁layoutの terrain.biome が参照できる本登録biome。未知IDは内容検証で落とす。 */
    public static final java.util.Set<String> LAYOUT_BIOME_PATHS = java.util.Set.of(
            "drift_beach", "moon_forest", "understory_sea", "unread_harbor");

    private UnderstoryBiomes() {
    }

    public static void bootstrap(BootstrapContext<Biome> context) {
        HolderGetter<PlacedFeature> placedFeatures = context.lookup(Registries.PLACED_FEATURE);
        HolderGetter<ConfiguredWorldCarver<?>> carvers = context.lookup(Registries.CONFIGURED_CARVER);

        context.register(DRIFT_BEACH, biome(placedFeatures, carvers,
                // かすれた朝靄：灰みの青い霧・くすんだ水色
                0x9aa8b0, // fogColor
                0x8fa3ad, // skyColor
                0x5d7a85, // waterColor
                0x4a626c, // waterFogColor
                0.7f, 0.6f));

        context.register(MOON_FOREST, biome(placedFeatures, carvers,
                // 常夜の林：青黒い霧・銀みの空・暗い水
                0x2a3348, // fogColor
                0x36415e, // skyColor
                0x30455e, // waterColor
                0x223244, // waterFogColor
                0.5f, 0.8f));

        context.register(UNDERSTORY_SEA, biome(placedFeatures, carvers,
                // 環礁間の停滞した海：浜より暗く、林より浅い灰青
                0x516472,
                0x5f7482,
                0x334f5e,
                0x263d49,
                0.65f, 0.7f));

        context.register(UNREAD_HARBOR, biome(placedFeatures, carvers,
                // 読まれなかった港：潮風で白んだ灰青・くすんだ水色。色彩は実装初期値。
                0x8f9da3,
                0x9cacb4,
                0x4e6870,
                0x3c555e,
                0.62f, 0.72f));
    }

    private static Biome biome(HolderGetter<PlacedFeature> placedFeatures,
                               HolderGetter<ConfiguredWorldCarver<?>> carvers,
                               int fogColor, int skyColor, int waterColor, int waterFogColor,
                               float temperature, float downfall) {
        // スパイクではスポーン・生成要素を持たない素の器だけ作る（地形制御の確認対象は noise_settings 側）
        BiomeGenerationSettings.Builder generation = new BiomeGenerationSettings.Builder(placedFeatures, carvers);
        MobSpawnSettings.Builder spawns = new MobSpawnSettings.Builder();

        BiomeSpecialEffects effects = new BiomeSpecialEffects.Builder()
                .fogColor(fogColor)
                .skyColor(skyColor)
                .waterColor(waterColor)
                .waterFogColor(waterFogColor)
                .build();

        return new Biome.BiomeBuilder()
                .hasPrecipitation(true)
                .temperature(temperature)
                .downfall(downfall)
                .specialEffects(effects)
                .mobSpawnSettings(spawns.build())
                .generationSettings(generation.build())
                .build();
    }
}
