package com.understory.item;

import com.understory.transfer.CarrySchema;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** 携行品の正典容量表示。custom携行品とvanilla bundleで同じ計上規則を使う。 */
public final class PortableContainerDisplay {
    private PortableContainerDisplay() {
    }

    public static void appendHoverText(ItemStack stack, List<Component> tooltipComponents) {
        int capacity = CarrySchema.portableContainerCapacity(stack);
        if (capacity <= 0) {
            return;
        }
        int used = usageCount(stack);
        ChatFormatting color = used >= capacity ? ChatFormatting.YELLOW : ChatFormatting.GRAY;
        tooltipComponents.add(Component.literal("拾得容量 " + used + "/" + capacity).withStyle(color));
        tooltipComponents.add(Component.literal("未登録・未加工の収め物だけを数える").withStyle(ChatFormatting.DARK_GRAY));
    }

    public static boolean isBarVisible(ItemStack stack) {
        return usageCount(stack) > 0;
    }

    public static int getBarWidth(ItemStack stack) {
        int capacity = CarrySchema.portableContainerCapacity(stack);
        if (capacity <= 0) {
            return 0;
        }
        int used = usageCount(stack);
        return Math.min(1 + used * 12 / capacity, 13);
    }

    public static int getBarColor(ItemStack stack) {
        int capacity = CarrySchema.portableContainerCapacity(stack);
        int used = usageCount(stack);
        if (capacity > 0 && used >= capacity) {
            return Mth.color(0.9F, 0.28F, 0.16F);
        }
        return Mth.color(0.95F, 0.62F, 0.18F);
    }

    /** 正典どおり、容量へ計上するのは未登録・未加工の収め物だけ。入れ子も表示と同じ深さで数える。 */
    public static int usageCount(ItemStack stack) {
        return CarrySchema.countUnregisteredUnprocessedContents(stack, PortableContainerRegistrationAccess.registered());
    }
}
