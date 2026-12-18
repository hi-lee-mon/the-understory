package com.understory.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/** VS-07：気候ノイズではなく環礁配置表の座標に沿ってバイオームを返す source。 */
public final class ReefBiomeSource extends BiomeSource {
    public static final MapCodec<ReefBiomeSource> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            Codec.unboundedMap(Codec.STRING, Biome.CODEC).fieldOf("layout_biomes").forGetter(source -> source.layoutBiomes),
            Biome.CODEC.fieldOf("sea").forGetter(source -> source.sea)
    ).apply(instance, ReefBiomeSource::new));

    private final Map<String, Holder<Biome>> layoutBiomes;
    private final Holder<Biome> sea;
    private final ConcurrentHashMap<Long, Holder<Biome>> columnCache = new ConcurrentHashMap<>();
    private volatile List<ReefLayoutDefinition> cacheVersion = List.of();

    public ReefBiomeSource(Map<String, Holder<Biome>> layoutBiomes, Holder<Biome> sea) {
        this.layoutBiomes = Map.copyOf(layoutBiomes);
        this.sea = sea;
    }

    @Override
    protected Stream<Holder<Biome>> collectPossibleBiomes() {
        return Stream.concat(layoutBiomes.values().stream(), Stream.of(sea)).distinct();
    }

    @Override
    protected MapCodec<? extends BiomeSource> codec() {
        return CODEC;
    }

    @Override
    public Holder<Biome> getNoiseBiome(int quartX, int quartY, int quartZ, Climate.Sampler sampler) {
        List<ReefLayoutDefinition> layouts = IslandSkeleton.sliceLayouts();
        if (layouts != cacheVersion) {
            columnCache.clear();
            cacheVersion = layouts;
        }
        long key = ((long) quartX << 32) | (quartZ & 0xffffffffL);
        if (columnCache.size() > 65536) {
            columnCache.clear();
        }
        return columnCache.computeIfAbsent(key, ignored -> biomeAtQuartColumn(quartX, quartZ));
    }

    private Holder<Biome> biomeAtQuartColumn(int quartX, int quartZ) {
        int x = QuartPos.toBlock(quartX);
        int z = QuartPos.toBlock(quartZ);
        ReefLayoutDefinition layout = IslandSkeleton.nearestSliceLayout(x, z, 1.06);
        if (layout == null) {
            return sea;
        }
        String biome = layout.terrain().biome();
        String key = biome.contains(":") ? biome.substring(biome.indexOf(':') + 1) : biome;
        Holder<Biome> holder = layoutBiomes.get(key);
        // 未知biomeは内容検証で起動失敗にする。ここへ来るのは検証前の空データだけなので、
        // worldgen自体は例外で止めず海側へ寄せる。
        return holder == null ? sea : holder;
    }
}
