package com.understory.item;

import net.minecraft.world.item.Item;

/** S2-01：現実側で縁の地・異物を指す二次案内器。針の描画はクライアント同期値を使う。 */
public class EdgeCompassItem extends Item {
    public EdgeCompassItem(Properties properties) {
        super(properties);
    }
}
