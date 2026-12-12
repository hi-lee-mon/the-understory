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
import net.minecraft.world.item.MobBucketItem;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * VS-11：持ち帰り五分類の2層スキーマ。
 *
 * 静的層＝アイテムタグ（building_bulk/creature/mold_contaminated/portable_container/unprocessed_salvage）と
 * 携行品容量 JSON。動的層＝由来コンポーネント・検証用状態フラグ・器のスタック内容を見る分類。
 * 器容量は「未登録・未加工の収め物」だけに効く。登録済み拾得物は容量計算に入れない。
 */
public final class CarrySchema {
    public static final TagKey<Item> BUILDING_BULK = tag("building_bulk");
    public static final TagKey<Item> CREATURE = tag("creature");
    public static final TagKey<Item> MOLD_CONTAMINATED = tag("mold_contaminated");
    public static final TagKey<Item> PORTABLE_CONTAINER = tag("portable_container");
    public static final TagKey<Item> UNPROCESSED_SALVAGE = tag("unprocessed_salvage");
    public static final TagKey<Item> NAMED_REMNANT = tag("named_remnant");

    private CarrySchema() {
    }

    private static TagKey<Item> tag(String path) {
        return TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "carry/" + path));
    }

    /** 静的層——アイテム種別だけから引ける区分。由来や入れ子状態は見ない。 */
    public static CarryFilter.CarryClass staticClass(ItemStack stack) {
        if (isMoldContaminated(stack)) {
            return CarryFilter.CarryClass.MOLD_CONTAMINATED;
        }
        if (isCreature(stack)) {
            return CarryFilter.CarryClass.CREATURE;
        }
        if (isBuildingBulk(stack)) {
            return CarryFilter.CarryClass.BUILDING_BULK;
        }
        if (stack.is(PORTABLE_CONTAINER)) {
            return CarryFilter.CarryClass.PORTABLE_CONTAINER;
        }
        return CarryFilter.CarryClass.ORDINARY;
    }

    /**
     * 動的層——不可区分の静的判定を優先し、通常品/携行品だけ由来による拾得物判定へ進める。
     * 国の建材や生き物へ由来が付いても持ち出し不可区分をすり抜けないための順序。
     */
    public static CarryFilter.CarryClass classify(ItemStack stack) {
        CarryFilter.CarryClass staticClass = staticClass(stack);
        if (staticClass != CarryFilter.CarryClass.ORDINARY && staticClass != CarryFilter.CarryClass.PORTABLE_CONTAINER) {
            return staticClass;
        }
        if (!stack.has(UnderstoryDataComponents.JOURNAL_COPY.get())
                && (stack.has(UnderstoryDataComponents.ORIGIN.get())
                || stack.has(UnderstoryDataComponents.SALVAGE_OBJECT.get())
                || isInherentSalvageItem(stack))) {
            return CarryFilter.CarryClass.SALVAGE;
        }
        return staticClass;
    }

    public static boolean isMoldContaminated(ItemStack stack) {
        return stack.is(MOLD_CONTAMINATED)
                || Boolean.TRUE.equals(stack.get(UnderstoryDataComponents.MOLD_CONTAMINATED_DYNAMIC.get()));
    }

    public static boolean isCreature(ItemStack stack) {
        return stack.is(CREATURE) || stack.getItem() instanceof SpawnEggItem || stack.getItem() instanceof MobBucketItem;
    }

    public static boolean isBuildingBulk(ItemStack stack) {
        return stack.is(BUILDING_BULK);
    }

    /** 携行品かどうかは静的タグで判定する。 */
    public static boolean isPortableContainer(ItemStack stack) {
        return stack.is(PORTABLE_CONTAINER);
    }

    /**
     * 携行品容量——JSON の静的定義。未定義なら 0（容量を持たない）とする。
     * 専用サーバーへ繋いだクライアントではサーバー側 datapack が reload されないため、
     * 表示に必要な同期済み容量を読む。サーバー側では常に datapack の定義が先に効く。
     */
    public static int portableContainerCapacity(ItemStack stack) {
        ResourceLocation itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
        PortableContainerDefinition definition = UnderstoryContentManager.portableContainer(itemId);
        if (definition != null) {
            return definition.capacity();
        }
        return PortableContainerCapacitySync.clientCapacity(itemId.toString());
    }

    /** mod固有の未加工素材は現実の通常品と取り違えようがないため、由来が未付与でも拾得物側へ分類する。 */
    public static boolean isInherentSalvageItem(ItemStack stack) {
        return stack.is(UNPROCESSED_SALVAGE)
                && net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace().equals(TheUnderstory.MODID);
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

    /** VS-05 の検証用状態——没腐汚染が浄化済みなら持ち出し可。 */
    public static boolean isMoldPurified(ItemStack stack) {
        return Boolean.TRUE.equals(stack.get(UnderstoryDataComponents.MOLD_PURIFIED.get()));
    }

    /** VS-05 の検証用状態——名の残る部位が拾い直し完了（使用済み）なら例外的に持ち出し可。 */
    public static boolean isReclaimCompleted(ItemStack stack) {
        return Boolean.TRUE.equals(stack.get(UnderstoryDataComponents.RECLAIM_COMPLETED.get()));
    }

    public static boolean isNamedRemnant(ItemStack stack) {
        return stack.is(NAMED_REMNANT);
    }

    /** 現在状態で復路を通れない不可区分。浄化・拾い直し完了だけが正典の例外。 */
    public static boolean isReturnProhibited(ItemStack stack) {
        if (isNamedRemnant(stack)) {
            return !isReclaimCompleted(stack);
        }
        if (isBuildingBulk(stack) || isCreature(stack)) {
            return true;
        }
        return isMoldContaminated(stack) && !isMoldPurified(stack);
    }

    /** 未登録・未加工の収め物。通常品の誤計上を避けるため、拾得実体または由来確定を条件にする。 */
    public static boolean isUnregisteredUnprocessedSalvage(ItemStack stack) {
        return isUnregisteredUnprocessedSalvage(stack, item -> false);
    }

    /** プレイヤー個別層の登録判定つき。 */
    public static boolean isUnregisteredUnprocessedSalvage(ItemStack stack, Predicate<ItemStack> registered) {
        return stack.is(UNPROCESSED_SALVAGE)
                && (stack.has(UnderstoryDataComponents.ORIGIN.get())
                || stack.has(UnderstoryDataComponents.SALVAGE_OBJECT.get())
                || isInherentSalvageItem(stack))
                && !registered.test(stack);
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
        for (ItemStack inner : CarryFilter.nestedContents(containerStack)) {
            if (isUnregisteredUnprocessedSalvage(inner, registered)) {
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
