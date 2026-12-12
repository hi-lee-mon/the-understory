package com.understory.client;

import com.understory.nomi.NomiEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/** S2-05：光る頁めいたノミの本格モデル。 */
public class NomiGeoRenderer extends GeoEntityRenderer<NomiEntity> {
    public NomiGeoRenderer(EntityRendererProvider.Context context) {
        super(context, new SimpleEntityGeoModel<>("nomi"));
        this.shadowRadius = 0.28F;
    }
}
