package com.understory.worldgen;

import com.mojang.serialization.MapCodec;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;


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
        // noise cell のY方向では同じ高さ場を返すが、配列には別のx/z列も混ざる。
        // 先頭要素へ全列を潰さず、列が変わった時だけ再計算する。
        long lastKey = Long.MIN_VALUE;
        double lastValue = 0.0;
        for (int i = 0; i < array.length; i++) {
            FunctionContext context = contextProvider.forIndex(i);
            long key = ((long) context.blockX() << 32) | (context.blockZ() & 0xffffffffL);
            if (key != lastKey) {
                lastValue = compute(context);
                lastKey = key;
            }
            array[i] = lastValue;
        }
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
