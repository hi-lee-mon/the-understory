package com.understory.menu;

import com.understory.TheUnderstory;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

/** S2-03：拾得鍛錬台の容器画面登録。 */
public final class UnderstoryMenus {
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, TheUnderstory.MODID);

    public static final Supplier<MenuType<SalvageForgeMenu>> SALVAGE_FORGE = MENUS.register("salvage_forge",
            () -> new MenuType<>(SalvageForgeMenu::new, FeatureFlags.DEFAULT_FLAGS));

    public static final Supplier<MenuType<com.understory.crafting.NamingStandMenu>> NAMING_STAND = MENUS.register("naming_stand",
            () -> new MenuType<>(com.understory.crafting.NamingStandMenu::new, FeatureFlags.DEFAULT_FLAGS));

    private UnderstoryMenus() {
    }
}
