package com.understory.transfer;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/**
 * 転移時のcontainer退避/復元を行う共通helper。
 *
 * <p>契約:
 * <ul>
 *   <li>snapshotは各slotのdeep copyをslot順に保持する。container側の後続変更はsnapshotへ影響しない
 *   <li>restoreはslot番号の小さい方から、container sizeとsnapshot sizeの小さい方まで戻す。戻すstackもdeep copyなので、同じsnapshotから複数回restoreしてよい
 *   <li>filter/rollbackの意味は持たない。呼出し側が転移filterの結果に応じて使う
 * </ul>
 */
public final class ContainerSnapshots {

    private ContainerSnapshots() {
    }

    public static List<ItemStack> snapshotContainer(Container container) {
        List<ItemStack> snapshot = new ArrayList<>();
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            snapshot.add(container.getItem(slot).copy());
        }
        return snapshot;
    }

    public static void restoreContainer(Container container, List<ItemStack> snapshot) {
        for (int slot = 0; slot < container.getContainerSize() && slot < snapshot.size(); slot++) {
            container.setItem(slot, snapshot.get(slot).copy());
        }
    }
}
