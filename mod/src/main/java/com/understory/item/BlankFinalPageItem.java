package com.understory.item;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** VS-26：撃破後に開かれる白紙の最終頁。閉じても使い直せる結末綴じ画面の器。HG-0108cで章ID component対応。 */
public class BlankFinalPageItem extends Item {
    public BlankFinalPageItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer serverPlayer) {
            ItemStack stack = player.getItemInHand(hand);
            String chapterId = com.understory.chapter.ChapterEndingService.chapterIdOfPage(stack);
            if (!chapterId.isEmpty()) {
                var record = com.understory.chapter.ChapterProgressData.get(serverPlayer.server).chapter(chapterId);
                if (!record.isBound() || record.worldEffectsApplied) {
                    com.understory.chapter.ChapterEndingService.openEndingScreen(serverPlayer, chapterId);
                }
            }
        }
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide());
    }
}
