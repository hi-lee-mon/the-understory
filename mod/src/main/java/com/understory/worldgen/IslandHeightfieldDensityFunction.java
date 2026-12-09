package com.understory.worldgen;

import com.mojang.serialization.MapCodec;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;

import java.util.Arrays;

/** VS-07：配置表から決まる2次元高さ場を density function 化する骨格入力。 */
public final class IslandHeightfieldDensityFunction implements DensityFunction.SimpleFunction {
    public static final IslandHeightfieldDensityFunction INSTANCE = new IslandHeightfieldDensityFunction();
    public static final MapCodec<IslandHeightfieldDensityFunction> MAP_CODEC = MapCodec.unit(INSTANCE);
    private static final KeyDispatchDataCodec<IslandHeightfieldDensityFunction> CODEC = KeyDispatchDataCodec.of(MAP_CODEC);

    private IslandHeightfieldDensityFunction() {
    }

    @Override
    public double compute(FunctionContext context) {
        return IslandSkeleton.heightAt(context.blockX(), context.blockZ());
    }

    @Override
    public void fillArray(double[] array, ContextProvider contextProvider) {
        // 2D高さ場なのでY方向スライス内は全て同じ値。cache2d 経由でも既定実装は
        // 配列要素ごとに同じ計算を繰り返すため、ここで1回へ潰す（VS-07 の性能要件）。
        Arrays.fill(array, compute(contextProvider.forIndex(0)));
    }

    @Override
    public double minValue() {
        return 30.0;
    }

    @Override
    public double maxValue() {
        return 90.0;
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return CODEC;
    }
}
