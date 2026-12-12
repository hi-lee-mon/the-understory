package com.understory.client;

import com.understory.TheUnderstory;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.animatable.GeoAnimatable;
import software.bernie.geckolib.model.GeoModel;

/** S2-05：同規格の実体Geoモデル参照を小さく束ねる。 */
public class SimpleEntityGeoModel<T extends GeoAnimatable> extends GeoModel<T> {
    private final String name;

    public SimpleEntityGeoModel(String name) {
        this.name = name;
    }

    @Override
    public ResourceLocation getModelResource(T animatable) {
        return ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "geo/entity/" + name + ".geo.json");
    }

    @Override
    public ResourceLocation getTextureResource(T animatable) {
        return ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "textures/entity/" + name + ".png");
    }

    @Override
    public ResourceLocation getAnimationResource(T animatable) {
        return ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "animations/entity/" + name + ".animation.json");
    }
}
