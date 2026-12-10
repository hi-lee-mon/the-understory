package com.understory.client;

import com.understory.encounter.MolderMassEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/** VS-21：没腐の塊のGeckoLib描画。 */
public class MolderMassRenderer extends GeoEntityRenderer<MolderMassEntity> {
    public MolderMassRenderer(EntityRendererProvider.Context context) {
        super(context, new MolderMassModel());
        this.shadowRadius = 0.75F;
    }
}
