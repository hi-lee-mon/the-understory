package com.understory.data;

import com.understory.TheUnderstory;
import com.understory.worldgen.UnderstoryBiomes;
import com.understory.worldgen.UnderstoryDimensionTypes;
import com.understory.worldgen.UnderstoryLevelStems;
import com.understory.worldgen.UnderstoryNoiseSettings;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistrySetBuilder;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.PackOutput;
import net.neoforged.neoforge.common.data.DatapackBuiltinEntriesProvider;

import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * H-01 スパイク datagen 基盤（DatapackBuiltinEntriesProvider＋RegistrySetBuilder——docs/57 H-01 タスク①）。
 * dimension_type / noise_settings / biome / level_stem の4レジストリを一括で JSON 出力する。
 */
public class UnderstoryDatapackProvider extends DatapackBuiltinEntriesProvider {
    private static final RegistrySetBuilder BUILDER = new RegistrySetBuilder()
            .add(Registries.DIMENSION_TYPE, UnderstoryDimensionTypes::bootstrap)
            .add(Registries.NOISE_SETTINGS, UnderstoryNoiseSettings::bootstrap)
            .add(Registries.BIOME, UnderstoryBiomes::bootstrap)
            .add(Registries.LEVEL_STEM, UnderstoryLevelStems::bootstrap);

    public UnderstoryDatapackProvider(PackOutput output, CompletableFuture<HolderLookup.Provider> registries) {
        super(output, registries, BUILDER, Set.of(TheUnderstory.MODID));
    }
}
