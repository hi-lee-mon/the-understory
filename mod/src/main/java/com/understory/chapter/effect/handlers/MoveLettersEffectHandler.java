package com.understory.chapter.effect.handlers;

import com.understory.chapter.effect.EndingEffectHandler;
import com.understory.chapter.effect.EndingEffectWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

/**
 * 手紙の束の机移動effect。農園脇の机へ lectern と手紙の束を置く。
 * ブロックが欠けていれば補い、表示実体は重複しない——desired-stateで冪等。
 */
public class MoveLettersEffectHandler implements EndingEffectHandler {
    public static final String TYPE = "move_letters";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public boolean reconcile(Context context) {
        ServerLevel level = context.level();
        String effectId = context.effect().id();
        if (context.record().effectFlag(effectId, "completed")) {
            return true;
        }
        BlockPos farm = EndingEffectWorld.driftAnchor("village_farm_expansion_plot").orElse(new BlockPos(-89, 64, 33));
        BlockPos desk = new BlockPos(farm.getX() + 3, farm.getY() + 1, farm.getZ() + 3);
        level.getChunk(desk.getX() >> 4, desk.getZ() >> 4);
        if (!level.getBlockState(desk).is(Blocks.SPRUCE_PLANKS)) {
            level.setBlock(desk, Blocks.SPRUCE_PLANKS.defaultBlockState(), 3);
        }
        if (!level.getBlockState(desk.above()).is(Blocks.LECTERN)) {
            level.setBlock(desk.above(), Blocks.LECTERN.defaultBlockState(), 3);
        }
        ItemStack letters = new ItemStack(Items.WRITTEN_BOOK);
        letters.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("月見翁の手紙の束"));
        if (!EndingEffectWorld.spawnDisplayItem(level, com.understory.salvage.ContentPlacementIds.decor("chapter01_elder_letter_bundle"), desk.above().north(), letters)) {
            return false;
        }
        context.record().setEffectFlag(effectId, "completed", true);
        return true;
    }
}
