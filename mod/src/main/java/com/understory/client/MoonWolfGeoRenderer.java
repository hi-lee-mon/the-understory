package com.understory.client;

import com.understory.encounter.MoonWolfEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/** S2-05：背の月の欠片を持つ月欠狼の本格モデル。 */
public class MoonWolfGeoRenderer extends GeoEntityRenderer<MoonWolfEntity> {
    public MoonWolfGeoRenderer(EntityRendererProvider.Context context) {
        super(context, new SimpleEntityGeoModel<>("moon_wolf"));
        this.shadowRadius = 0.85F;
    }
}
