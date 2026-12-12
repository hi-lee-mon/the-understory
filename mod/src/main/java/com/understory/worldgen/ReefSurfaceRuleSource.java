package com.understory.worldgen;

import com.mojang.serialization.MapCodec;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Noises;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.SurfaceRules;

/**
 * VS-07 の軽量地表ルール。バニラ式の条件木は地表判定を全石材ブロックへ繰り返し評価するため、
 * 走査中の石材深度から列ごとの地表へ直接閾値を付け、地下では即座にnullを返す。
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

    private static final class ReefSurfaceRule implements SurfaceRules.SurfaceRule {
        private final SurfaceRules.Context context;
        private final RandomState randomState;
        private int lastX = Integer.MIN_VALUE;
        private int lastZ = Integer.MIN_VALUE;
        private boolean forest;
        private int villageSurface;
        private int moonForestSurface;
        private double textureNoise;
        private double swimShallowsInfluence;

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
                forest = layout != null && switch (layout.terrain().shape()) {
                    case "moon_forest", "small_islet" -> true;
                    default -> false;
                };
                villageSurface = IslandSkeleton.driftBeachVillageSurfaceKind(layout, x, z);
                moonForestSurface = IslandSkeleton.moonForestBranchSurfaceKind(layout, x, z);
                if (villageSurface > 0 && IslandSkeleton.heightAt(x, z) < 63.0) {
                    // 村区画 rectangle の西端は海へ抜ける。水面下の海底まで草地化すると
                    // 緑の海床が見えるため、村の地表材は骨格上の陸地へ限定する。
                    villageSurface = 0;
                }
                textureNoise = textureValue(randomState, x, z);
                swimShallowsInfluence = IslandSkeleton.swimShallowsInfluence(x, z);
            }
            // SurfaceSystem は列を上から走査し、stoneDepthAbove=1 が最初の石材＝地表。
            // 骨格高さを再推定せず、この深度だけを見るため肌ノイズで盛り上がった実地形へも正確に乗る。
            if (context.stoneDepthAbove == 1) {
                if (swimShallowsInfluence > 0.12 && y < 63) {
                    // 泳ぐ浅瀬は暗い林床へ埋めず、月明かりで拾える淡い砂帯にする。
                    // プレイヤーが中心線を外しても、水中へ沈む色そのものが復帰導線になる。
                    return (textureNoise > 0.55 ? Blocks.GRAVEL : Blocks.SAND).defaultBlockState();
                }
                if (villageSurface == 2) {
                    return Blocks.COARSE_DIRT.defaultBlockState();
                }
                if (villageSurface == 1) {
                    return Blocks.GRASS_BLOCK.defaultBlockState();
                }
                if (moonForestSurface == 1) {
                    return Blocks.ROOTED_DIRT.defaultBlockState();
                }
                if (moonForestSurface == 2) {
                    return (textureNoise > 0.2 ? Blocks.GRAVEL : Blocks.PODZOL).defaultBlockState();
                }
                if (moonForestSurface == 3) {
                    return Blocks.COARSE_DIRT.defaultBlockState();
                }
                if (forest) {
                    return (textureNoise > 0.35 ? Blocks.PODZOL : Blocks.GRASS_BLOCK).defaultBlockState();
                }
                return (textureNoise > 0.45 ? Blocks.GRAVEL : Blocks.SAND).defaultBlockState();
            }
            if (context.stoneDepthAbove <= 4) {
                if (swimShallowsInfluence > 0.12 && y < 63) {
                    return Blocks.SAND.defaultBlockState();
                }
                return (forest || villageSurface > 0 ? Blocks.DIRT : Blocks.SAND).defaultBlockState();
            }
            return null;
        }
    }
}
