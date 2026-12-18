package com.understory.encounter;

import com.understory.item.UnderstoryItems;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** C2-05：船体へ貼りつく手紙装甲の視覚表示。開封対象ではない。 */
public class ShipArmorLetterEntity extends Display.ItemDisplay {
    public ShipArmorLetterEntity(EntityType<? extends ShipArmorLetterEntity> type, Level level) {
        super(type, level);
        setNoGravity(true);
        setInvulnerable(true);
        getSlot(0).set(new ItemStack(UnderstoryItems.UNREAD_LETTER.get()));
    }
    @Override
    public boolean shouldBeSaved() {
        return false;
    }
}
