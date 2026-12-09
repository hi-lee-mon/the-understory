package com.understory.transfer;

import com.understory.TheUnderstory;
import com.understory.content.ContentDefinitions.PortableContainerDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.item.UnderstoryDataComponents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * VS-11：持ち帰り五分類の2層スキーマ。
 *
 * 静的層＝アイテムタグ（building_bulk/creature/mold_contaminated/portable_container）と
 * 携行品容量 JSON。動的層＝由来コンポーネント・器のスタック内容を見る分類。
 * 器容量は「未登録・未加工の収め物」だけに効く。登録済み拾得物は容量計算に入れない。
 */
public final class CarrySchema {
    public static final TagKey<Item> BUILDING_BULK = tag("building_bulk");
    public static final TagKey<Item> CREATURE = tag("creature");
    public static final TagKey<Item> MOLD_CONTAMINATED = tag("mold_contaminated");
    public static final TagKey<Item> PORTABLE_CONTAINER = tag("portable_container");
    public static final TagKey<Item> UNPROCESSED_SALVAGE = tag("unprocessed_salvage");

    private CarrySchema() {
    }

    private static TagKey<Item> tag(String path) {
        return TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "carry/" + path));
    }

    /** 静的層——アイテム種別だけから引ける区分。由来や入れ子状態は見ない。 */
    public static CarryFilter.CarryClass staticClass(ItemStack stack) {
        if (stack.is(MOLD_CONTAMINATED)) {
            return CarryFilter.CarryClass.MOLD_CONTAMINATED;
        }
        if (stack.is(CREATURE)) {
            return CarryFilter.CarryClass.CREATURE;
        }
        if (stack.is(BUILDING_BULK)) {
            return CarryFilter.CarryClass.BUILDING_BULK;
        }
        if (stack.is(PORTABLE_CONTAINER)) {
            return CarryFilter.CarryClass.PORTABLE_CONTAINER;
        }
        return CarryFilter.CarryClass.ORDINARY;
    }

    /** 動的層——由来コンポーネントを優先し、静的区分へフォールバックする。 */
    public static CarryFilter.CarryClass classify(ItemStack stack) {
        if (stack.has(UnderstoryDataComponents.ORIGIN.get())) {
            return CarryFilter.CarryClass.SALVAGE;
        }
        return staticClass(stack);
    }

    /** 携行品かどうかは静的タグで判定する。 */
    public static boolean isPortableContainer(ItemStack stack) {
        return stack.is(PORTABLE_CONTAINER);
    }

    /** 携行品容量——JSON の静的定義。未定義なら 0（容量を持たない）とする。 */
    public static int portableContainerCapacity(ItemStack stack) {
        ResourceLocation itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
        PortableContainerDefinition definition = UnderstoryContentManager.portableContainer(itemId);
        return definition == null ? 0 : definition.capacity();
    }

    /** 器に入っているスタックを器形式差を吸収して返す（bundle / container の2系統）。 */
    public static List<ItemStack> containedItems(ItemStack stack) {
        List<ItemStack> contents = new ArrayList<>();
        ItemContainerContents container = stack.get(DataComponents.CONTAINER);
        if (container != null) {
            container.nonEmptyItems().forEach(contents::add);
        }
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) {
            bundle.items().forEach(contents::add);
        }
        return contents;
    }

    /** VS-04/VS-05 の検証用状態——スタック単位の登録フラグ。本物の図鑑機構は後続チケットが接続する。 */
    public static boolean isRegisteredSalvage(ItemStack stack) {
        return Boolean.TRUE.equals(stack.get(UnderstoryDataComponents.SALVAGE_REGISTERED.get()));
    }

    /** 登録判定が未接続の既定形——全件を未登録として数える。 */
    public static int countUnregisteredUnprocessedContents(ItemStack containerStack) {
        return countUnregisteredUnprocessedContents(containerStack, stack -> false);
    }

    /**
     * 未登録・未加工の収め物の動的検査。登録済み判定は gameplay 側の台帳/状態に依存するため、
     * スキーマ層では predicate として注入する。既定では全件未登録として扱う。
     */
    public static int countUnregisteredUnprocessedContents(ItemStack containerStack, Predicate<ItemStack> registered) {
        int count = 0;
        for (ItemStack inner : containedItems(containerStack)) {
            if (inner.is(UNPROCESSED_SALVAGE) && !registered.test(inner)) {
                count += inner.getCount();
            }
        }
        return count;
    }

    /** 器の容量判定——未登録・未加工の収め物のみを容量へ計上する。 */
    public static boolean fitsPortableContainerCapacity(ItemStack containerStack) {
        return fitsPortableContainerCapacity(containerStack, stack -> false);
    }

    /** 登録済み判定つきの器容量判定。 */
    public static boolean fitsPortableContainerCapacity(ItemStack containerStack, Predicate<ItemStack> registered) {
        if (!isPortableContainer(containerStack)) {
            return false;
        }
        return countUnregisteredUnprocessedContents(containerStack, registered) <= portableContainerCapacity(containerStack);
    }
}
