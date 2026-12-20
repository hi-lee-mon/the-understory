package com.understory.mixin;

import com.understory.item.PortableContainerDisplay;
import com.understory.transfer.CarrySchema;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** vanilla bundleも正典携行品容量で表示し、vanilla重量/64と二重表示にしない。 */
@Mixin(BundleItem.class)
public abstract class BundleItemMixin {
    @Inject(method = "appendHoverText", at = @At("HEAD"), cancellable = true)
    private void understory$canonicalCapacityTooltip(ItemStack stack, Item.TooltipContext context,
            List<Component> tooltipComponents, TooltipFlag tooltipFlag, CallbackInfo ci) {
        if (!CarrySchema.isPortableContainer(stack)) {
            return;
        }
        PortableContainerDisplay.appendHoverText(stack, tooltipComponents);
        ci.cancel();
    }

    @Inject(method = "isBarVisible", at = @At("HEAD"), cancellable = true)
    private void understory$canonicalCapacityBarVisible(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (CarrySchema.isPortableContainer(stack)) {
            cir.setReturnValue(PortableContainerDisplay.isBarVisible(stack));
        }
    }

    @Inject(method = "getBarWidth", at = @At("HEAD"), cancellable = true)
    private void understory$canonicalCapacityBarWidth(ItemStack stack, CallbackInfoReturnable<Integer> cir) {
        if (CarrySchema.isPortableContainer(stack)) {
            cir.setReturnValue(PortableContainerDisplay.getBarWidth(stack));
        }
    }

    @Inject(method = "getBarColor", at = @At("HEAD"), cancellable = true)
    private void understory$canonicalCapacityBarColor(ItemStack stack, CallbackInfoReturnable<Integer> cir) {
        if (CarrySchema.isPortableContainer(stack)) {
            cir.setReturnValue(PortableContainerDisplay.getBarColor(stack));
        }
    }
}
