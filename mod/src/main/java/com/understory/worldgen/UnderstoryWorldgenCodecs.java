package com.understory.worldgen;

import com.mojang.serialization.MapCodec;
import com.understory.TheUnderstory;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.SurfaceRules;
import net.neoforged.neoforge.registries.DeferredRegister;

/** VS-07：カスタム骨格 density function・座標連動 biome source・軽量地表ルールのコーデック登録。 */
public final class UnderstoryWorldgenCodecs {
    public static final DeferredRegister<MapCodec<? extends DensityFunction>> DENSITY_FUNCTIONS =
            DeferredRegister.create(Registries.DENSITY_FUNCTION_TYPE, TheUnderstory.MODID);
    public static final DeferredRegister<MapCodec<? extends BiomeSource>> BIOME_SOURCES =
            DeferredRegister.create(Registries.BIOME_SOURCE, TheUnderstory.MODID);
    public static final DeferredRegister<MapCodec<? extends SurfaceRules.RuleSource>> SURFACE_RULES =
            DeferredRegister.create(Registries.MATERIAL_RULE, TheUnderstory.MODID);

    static {
        DENSITY_FUNCTIONS.register("island_heightfield", () -> IslandHeightfieldDensityFunction.MAP_CODEC);
        BIOME_SOURCES.register("reef_layout", () -> ReefBiomeSource.CODEC);
        SURFACE_RULES.register("reef_surface", () -> ReefSurfaceRuleSource.MAP_CODEC);
    }

    private UnderstoryWorldgenCodecs() {
    }
}
