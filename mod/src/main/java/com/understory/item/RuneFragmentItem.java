package com.understory.item;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/** VS-20：TX-00-CIP01「幻想文字のかけら」の骨格品。 */
public class RuneFragmentItem extends Item {
    private static final List<String> DESCRIPTION = List.of(
            "石の欠片に、読めない文字が三つ刻まれている。",
            "似た形が、少し違う組み方で二度刻まれている。",
            "文字であることだけは、分かる。");

    public RuneFragmentItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltipComponents, TooltipFlag tooltipFlag) {
        super.appendHoverText(stack, context, tooltipComponents, tooltipFlag);
        tooltipComponents.add(com.understory.font.UnderstoryFonts.cipher("あかあ"));
        DESCRIPTION.stream().map(com.understory.font.UnderstoryFonts::body).forEach(tooltipComponents::add);
    }
}
