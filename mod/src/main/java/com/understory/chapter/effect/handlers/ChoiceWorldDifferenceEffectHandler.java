package com.understory.chapter.effect.handlers;

import com.understory.chapter.ChapterProgressData;
import com.understory.chapter.effect.EndingEffectHandler;
import com.understory.chapter.effect.EndingEffectWorld;
import com.understory.item.UnderstoryItems;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

/**
 * 結末別の世界差分effect。月下の小島の収穫・星めいた光・林の灯りを置く。
 * ブロックは同じ状態へ冪等に上書きし、表示実体はplacementIdで重複を防ぐ。
 * 一度完了したら再適用しない——完了後にプレイヤーが改変した場所をeffectが食い替えないため。
 */
public class ChoiceWorldDifferenceEffectHandler implements EndingEffectHandler {
    public static final String TYPE = "choice_world_difference";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public boolean reconcile(Context context) {
        ServerLevel level = context.level();
        ChapterProgressData.ChapterRecord record = context.record();
        String effectId = context.effect().id();
        String variant = context.configString("variant", "");
        BlockPos orchard = EndingEffectWorld.moonAnchor("unwritten_orchard").orElse(new BlockPos(286, 66, 33));
        BlockPos hut = EndingEffectWorld.moonAnchor("moon_view_hut").orElse(new BlockPos(314, 65, 16));
        level.getChunk(orchard.getX() >> 4, orchard.getZ() >> 4);
        level.getChunk(hut.getX() >> 4, hut.getZ() >> 4);
        if ("full_moon".equals(variant)) {
            if (!record.effectFlag(effectId, "harvest_spawned")) {
                if (!EndingEffectWorld.spawnDisplayItem(level, "chapter01_full_moon_harvest", orchard.offset(2, 1, 1),
                        new ItemStack(UnderstoryItems.FULL_MOON_FRUIT.get(), 3))) {
                    return false;
                }
                for (int i = -2; i <= 2; i++) {
                    level.setBlock(new BlockPos(orchard.getX() + i, orchard.getY() + 1, orchard.getZ() - 4),
                            com.understory.block.UnderstoryBlocks.MOONLIGHT_STREAK.get().defaultBlockState(), 3);
                }
                record.setEffectFlag(effectId, "harvest_spawned", true);
            }
        } else if ("new_moon".equals(variant)) {
            if (!record.effectFlag(effectId, "starlights_placed")) {
                for (int i = 0; i < 6; i++) {
                    level.setBlock(new BlockPos(orchard.getX() - 5 + i * 2, orchard.getY() + 8 + (i % 3), orchard.getZ() - 3 + i),
                            Blocks.END_ROD.defaultBlockState(), 3);
                }
                level.setBlock(new BlockPos(orchard.getX() - 5, orchard.getY() + 1, orchard.getZ() + 4), Blocks.OCHRE_FROGLIGHT.defaultBlockState(), 3);
                level.setBlock(new BlockPos(hut.getX() + 1, hut.getY() + 2, hut.getZ() - 2), Blocks.OCHRE_FROGLIGHT.defaultBlockState(), 3);
                record.setEffectFlag(effectId, "starlights_placed", true);
                record.setEffectFlag(effectId, "forest_lights_placed", true);
            }
        } else {
            return false;
        }
        return true;
    }
}
