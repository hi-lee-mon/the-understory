package com.understory.bin;

import com.understory.TheUnderstory;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

/** MOD 内コンテナメニューの登録。 */
public final class UnderstoryMenus {
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, TheUnderstory.MODID);

    public static final Supplier<MenuType<L1BinMenu>> L1_BIN = MENUS.register(
            "l1_bin",
            () -> IMenuTypeExtension.create((containerId, inventory, data) -> new L1BinMenu(containerId, inventory)));

    private UnderstoryMenus() {
    }
}
