package com.understory.itemcache;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** 期限なしキャッシュの回収と破壊時退避。 */
public final class PersistentItemCaches {
    private PersistentItemCaches() {
    }

    /** インベントリへ入る分だけ返し、入らない分は残す。空になればキャッシュ自体を消す。 */
    public static void collect(ServerLevel level, BlockPos pos, ServerPlayer player, PersistentItemCacheBlockEntity cache) {
        for (int slot = 0; slot < cache.getContainerSize(); slot++) {
            ItemStack stored = cache.getItem(slot);
            if (stored.isEmpty()) {
                continue;
            }
            int before = stored.getCount();
            ItemStack moving = stored.copy();
            player.getInventory().add(moving);
            if (moving.isEmpty()) {
                cache.setItem(slot, ItemStack.EMPTY);
            } else if (moving.getCount() != before) {
                cache.setItem(slot, moving);
            }
        }
        if (cache.isEmpty()) {
            level.removeBlock(pos, false);
        }
    }

    /** ブロックが失われても中身だけは消えないよう、期限なしの物品として残す。 */
    public static void dropContentsForever(Level level, BlockPos pos, PersistentItemCacheBlockEntity cache) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        for (int slot = 0; slot < cache.getContainerSize(); slot++) {
            ItemStack stack = cache.getItem(slot);
            if (!stack.isEmpty()) {
                spawnForever(serverLevel, pos, stack);
            }
        }
    }

    public static void spawnForever(ServerLevel level, BlockPos pos, ItemStack stack) {
        ItemEntity entity = new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, stack.copy());
        entity.setUnlimitedLifetime();
        level.addFreshEntity(entity);
    }
}
