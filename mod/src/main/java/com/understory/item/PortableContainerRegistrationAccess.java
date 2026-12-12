package com.understory.item;

import net.minecraft.world.item.ItemStack;

import java.util.function.Predicate;

/** 携行品表示が参照する登録判定。クライアント初期化側だけが本人台帳を差し込む。 */
public final class PortableContainerRegistrationAccess {
    private static volatile Predicate<ItemStack> registered = stack -> false;

    private PortableContainerRegistrationAccess() {
    }

    public static void install(Predicate<ItemStack> predicate) {
        registered = predicate;
    }

    public static Predicate<ItemStack> registered() {
        return registered;
    }
}
