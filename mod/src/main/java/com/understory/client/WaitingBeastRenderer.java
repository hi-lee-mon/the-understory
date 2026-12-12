package com.understory.client;

import com.understory.moonlight.WaitingBeastEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/** S2-05：根を背負った待ち伏せる獣の本格モデル。 */
public class WaitingBeastRenderer extends GeoEntityRenderer<WaitingBeastEntity> {
    public WaitingBeastRenderer(EntityRendererProvider.Context context) {
        super(context, new SimpleEntityGeoModel<>("waiting_beast"));
        this.shadowRadius = 0.55F;
    }
}
