package com.understory.worldgen;

import com.mojang.serialization.MapCodec;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.ReefLayoutDefinitions.SurfaceParameters;
import com.understory.content.ReefLayoutDefinitions.WeightedBlock;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Noises;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.SurfaceRules;

import java.util.List;

/**
 * VS-07 の軽量地表ルール。バニラ式の条件木は地表判定を全石材ブロックへ繰り返し評価するため、
 * 走査中の石材深度から列ごとの地表へ直接閾値を付け、地下では即座にnullを返す。
 * ブロック自体は layout terrain の surface materials から読む。Chapter 0/1 の空間マスクだけは
 * 既存goldenを守るため profile 名で選び、章shapeそのものは見ない。
 */
public final class ReefSurfaceRuleSource implements SurfaceRules.RuleSource {
    public static final ReefSurfaceRuleSource INSTANCE = new ReefSurfaceRuleSource();
    public static final MapCodec<ReefSurfaceRuleSource> MAP_CODEC = MapCodec.unit(INSTANCE);
    private static final KeyDispatchDataCodec<ReefSurfaceRuleSource> CODEC = KeyDispatchDataCodec.of(MAP_CODEC);

    private ReefSurfaceRuleSource() {
    }

    @Override
    public SurfaceRules.SurfaceRule apply(SurfaceRules.Context context) {
        return new ReefSurfaceRule(context);
    }

    @Override
    public KeyDispatchDataCodec<? extends SurfaceRules.RuleSource> codec() {
        return CODEC;
    }

    /** 地表材パッチ用のシード依存ノイズ。検証からも同じ関数を読み、結線ずれを防ぐ。 */
    public static double textureValue(RandomState randomState, int x, int z) {
        return randomState.getOrCreateNoise(Noises.SURFACE_SECONDARY).getValue(x * 0.09, 0.0, z * 0.09);
    }

    static BlockState blockState(String blockId, BlockState fallback) {
        ResourceLocation id = ResourceLocation.tryParse(blockId);
        if (id == null) {
            return fallback;
        }
        Block block = BuiltInRegistries.BLOCK.get(id);
        return block == Blocks.AIR && !"minecraft:air".equals(blockId) ? fallback : block.defaultBlockState();
    }

    static BlockState weightedMaterial(SurfaceParameters surface, String key, double noise, BlockState fallback) {
        List<WeightedBlock> entries = surface.materials().getOrDefault(key, List.of());
        if (entries.isEmpty()) {
            return fallback;
        }
        int total = 0;
        for (WeightedBlock entry : entries) {
            total += Math.max(0, entry.weight());
        }
        if (total <= 0) {
            return fallback;
        }
        double normalized = Math.max(0.0, Math.min(0.999999, (noise + 1.0) * 0.5));
        int cursor = (int) (normalized * total);
        for (WeightedBlock entry : entries) {
            cursor -= Math.max(0, entry.weight());
            if (cursor < 0) {
                return blockState(entry.block(), fallback);
            }
        }
        return blockState(entries.get(entries.size() - 1).block(), fallback);
    }

    private static final class ReefSurfaceRule implements SurfaceRules.SurfaceRule {
        private final SurfaceRules.Context context;
        private final RandomState randomState;
        private int lastX = Integer.MIN_VALUE;
        private int lastZ = Integer.MIN_VALUE;
        private SurfaceParameters surface = SurfaceParameters.DEFAULT;
        private int villageSurface;
        private int moonForestSurface;
        private double terrainPathInfluence;
        private double textureNoise;
        private double swimShallowsInfluence;
        private double bankedInfluence;

        private ReefSurfaceRule(SurfaceRules.Context context) {
            this.context = context;
            this.randomState = context.randomState;
        }

        @Override
        public BlockState tryApply(int x, int y, int z) {
            if (x != lastX || z != lastZ) {
                lastX = x;
                lastZ = z;
                ReefLayoutDefinition layout = IslandSkeleton.nearestSliceLayout(x, z, 1.06);
                surface = layout == null ? SurfaceParameters.DEFAULT : layout.terrain().surface();
                villageSurface = IslandSkeleton.driftBeachVillageSurfaceKind(layout, x, z);
                moonForestSurface = IslandSkeleton.moonForestBranchSurfaceKind(layout, x, z);
                terrainPathInfluence = IslandSkeleton.terrainPathInfluence(layout, x, z);
                if (villageSurface > 0 && IslandSkeleton.heightAt(x, z) < 63.0) {
                    // 村区画 rectangle の西端は海へ抜ける。水面下の海底まで草地化すると
                    // 緑の海床が見えるため、村の地表材は骨格上の陸地へ限定する。
                    villageSurface = 0;
                }
                textureNoise = textureValue(randomState, x, z);
                swimShallowsInfluence = IslandSkeleton.swimShallowsInfluence(x, z);
                bankedInfluence = IslandSkeleton.bankedConnectionInfluence(x, z);
            }
            // SurfaceSystem は列を上から走査し、stoneDepthAbove=1 が最初の石材＝地表。
            // 骨格高さを再推定せず、この深度だけを見るため肌ノイズで盛り上がった実地形へも正確に乗る。
            if (context.stoneDepthAbove == 1) {
                if (bankedInfluence > 0.35 && y >= 63) {
                    // 土手の歩行面は砂浜や海と読み分けられる道筋の肌にする。
                    // 海を越える長い渡りで幅員を視認できないと、外れて泳ぐ事故へ繋がる（#575）。
                    return weightedMaterial(surface, "banked_deck", textureNoise,
                            textureNoise > 0.45 ? Blocks.GRAVEL.defaultBlockState() : Blocks.COARSE_DIRT.defaultBlockState());
                }
                if (swimShallowsInfluence > 0.12 && y < 63) {
                    // 泳ぐ浅瀬は暗い林床へ埋めず、月明かりで拾える淡い砂帯にする。
                    return weightedMaterial(surface, "swim_shallows", textureNoise,
                            textureNoise > 0.55 ? Blocks.GRAVEL.defaultBlockState() : Blocks.SAND.defaultBlockState());
                }

                boolean underwater = y < 63;
                if (underwater && !surface.materials().getOrDefault("underwater", List.of()).isEmpty()) {
                    return weightedMaterial(surface, "underwater", textureNoise, Blocks.SAND.defaultBlockState());
                }
                if (villageSurface == 2) {
                    return weightedMaterial(surface, "village_path", textureNoise, Blocks.COARSE_DIRT.defaultBlockState());
                }
                if (villageSurface == 1) {
                    return weightedMaterial(surface, "village_land", textureNoise, Blocks.GRASS_BLOCK.defaultBlockState());
                }
                if (moonForestSurface == 1) {
                    return weightedMaterial(surface, "forest_shortcut", textureNoise, Blocks.ROOTED_DIRT.defaultBlockState());
                }
                if (moonForestSurface == 2) {
                    return weightedMaterial(surface, "forest_detour", textureNoise,
                            textureNoise > 0.2 ? Blocks.GRAVEL.defaultBlockState() : Blocks.PODZOL.defaultBlockState());
                }
                if (moonForestSurface == 3) {
                    return weightedMaterial(surface, "forest_main_path", textureNoise, Blocks.COARSE_DIRT.defaultBlockState());
                }
                if (terrainPathInfluence > 0.12 && !underwater) {
                    return weightedMaterial(surface, "path", textureNoise,
                            textureNoise > 0.45 ? Blocks.GRAVEL.defaultBlockState() : Blocks.COARSE_DIRT.defaultBlockState());
                }
                if ("moon_forest".equals(surface.profile())) {
                    return weightedMaterial(surface, "forest_land", textureNoise,
                            textureNoise > 0.35 ? Blocks.PODZOL.defaultBlockState() : Blocks.GRASS_BLOCK.defaultBlockState());
                }
                return weightedMaterial(surface, underwater ? "underwater" : "land", textureNoise,
                        textureNoise > 0.45 ? Blocks.GRAVEL.defaultBlockState() : Blocks.SAND.defaultBlockState());
            }
            if (context.stoneDepthAbove <= 4) {
                if (bankedInfluence > 0.35 && y >= 63) {
                    return weightedMaterial(surface, "subsurface_banked_deck", textureNoise, Blocks.DIRT.defaultBlockState());
                }
                if (swimShallowsInfluence > 0.12 && y < 63) {
                    return weightedMaterial(surface, "subsurface_swim_shallows", textureNoise, Blocks.SAND.defaultBlockState());
                }
                String key;
                if (y < 63) {
                    key = surface.subsurfaceUnderwater();
                } else if (villageSurface > 0 && surface.materials().containsKey("subsurface_village")) {
                    key = "subsurface_village";
                } else {
                    key = surface.subsurfaceLand();
                }
                boolean forestLike = "moon_forest".equals(surface.profile()) || villageSurface > 0;
                return weightedMaterial(surface, key, textureNoise,
                        forestLike ? Blocks.DIRT.defaultBlockState() : Blocks.SAND.defaultBlockState());
            }
            return null;
        }
    }
}
