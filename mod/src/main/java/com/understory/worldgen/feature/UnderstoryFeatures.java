package com.understory.worldgen.feature;

import com.understory.TheUnderstory;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

/** S2-06：正式worldgenへ接続するfeature登録。 */
public final class UnderstoryFeatures {
    public static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(BuiltInRegistries.FEATURE, TheUnderstory.MODID);

    public static final Supplier<ForeignObjectFeature> FOREIGN_OBJECT = FEATURES.register("foreign_object", ForeignObjectFeature::new);

    private UnderstoryFeatures() {
    }
}
