package com.understory.client;

import com.understory.TheUnderstory;
import com.understory.encounter.MolderMassEntity;
import net.minecraft.resources.ResourceLocation;
import software.bernie.geckolib.model.GeoModel;

/** VS-21：没腐の塊の骨格モデル参照。 */
public class MolderMassModel extends GeoModel<MolderMassEntity> {
    @Override
    public ResourceLocation getModelResource(MolderMassEntity animatable) {
        return ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "geo/entity/molder_mass.geo.json");
    }

    @Override
    public ResourceLocation getTextureResource(MolderMassEntity animatable) {
        return ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "textures/entity/molder_mass.png");
    }

    @Override
    public ResourceLocation getAnimationResource(MolderMassEntity animatable) {
        return ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "animations/entity/molder_mass.animation.json");
    }
}
