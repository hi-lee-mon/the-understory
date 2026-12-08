package com.understory.discard;

import com.understory.discard.DiscardSiteService.DiscardObjectKind;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/**
 * VS-15：投入物の文法分類と章アフィニティ推定。
 * 個別記憶へ上がる条件は docs/23 §3.1、届き先の系統は docs/23 §6 を機械判定へ落としたもの。
 * 「誰かが作った品」は Minecraft 側に作者情報がないため、現段階では名付き・記入・呪い/エンチャント・
 * 梱包・由来コンポーネントを識別可能な由来物として扱う。
 */
public final class DiscardClassifier {
    public static final String AFFINITY_MOON_FOREST = "moon_forest";
    public static final String AFFINITY_UNREAD_HARBOR = "unread_harbor";
    public static final String AFFINITY_UNHELD_SQUARE = "unheld_square";
    public static final String AFFINITY_UNCHOSEN_MINE = "unchosen_mine";
    public static final String AFFINITY_UNSUNG_TOWER = "unsung_tower";
    public static final String AFFINITY_DRIFT_BEACH = "drift_beach";
    public static final String AFFINITY_UNCLASSIFIED = "unclassified";

    private DiscardClassifier() {
    }

    public static DiscardObjectKind classify(ItemStack stack) {
        if (stack.is(UnderstoryItems.L1_BIN_ITEM.get())) {
            return DiscardObjectKind.L1_BIN;
        }
        return isOriginObject(stack) ? DiscardObjectKind.ORIGIN_OBJECT : DiscardObjectKind.GARBAGE;
    }

    public static boolean isOriginObject(ItemStack stack) {
        return stack.has(UnderstoryDataComponents.ORIGIN.get())
                || stack.has(DataComponents.CUSTOM_NAME)
                || stack.has(DataComponents.WRITTEN_BOOK_CONTENT)
                || hasEnchantments(stack)
                || hasPackagedContents(stack);
    }

    /** 履歴へ残す由来種別。記録の後追い解析で、どの根拠で個別記憶へ上がったかを失わない。 */
    public static String originType(ItemStack stack) {
        if (stack.has(UnderstoryDataComponents.ORIGIN.get())) {
            return "origin_component";
        }
        if (stack.has(DataComponents.WRITTEN_BOOK_CONTENT)) {
            return "written";
        }
        if (stack.has(DataComponents.CUSTOM_NAME)) {
            return "named";
        }
        if (hasEnchantments(stack)) {
            return "enchanted";
        }
        if (hasPackagedContents(stack)) {
            return "packaged";
        }
        return "none";
    }

    private static boolean hasEnchantments(ItemStack stack) {
        ItemEnchantments enchantments = stack.get(DataComponents.ENCHANTMENTS);
        ItemEnchantments stored = stack.get(DataComponents.STORED_ENCHANTMENTS);
        return enchantments != null && !enchantments.isEmpty()
                || stored != null && !stored.isEmpty();
    }

    private static boolean hasPackagedContents(ItemStack stack) {
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null && !bundle.isEmpty()) {
            return true;
        }
        ItemContainerContents container = stack.get(DataComponents.CONTAINER);
        return container != null && container.nonEmptyStream().findAny().isPresent();
    }

    /**
     * docs/23 §6 の系統推定。静的辞書ではなくバニラの型・タグを使い、将来追加される通常アイテムにも
     * 同じ文法が効くようにする。判定不能な物は正典どおり不可分類として浜側へ寄せる。
     */
    public static String chapterAffinity(ItemStack stack) {
        if (isWrittenOrRecord(stack)) {
            return AFFINITY_UNREAD_HARBOR;
        }
        if (isSoundItem(stack)) {
            return AFFINITY_UNSUNG_TOWER;
        }
        if (isToolOrWeapon(stack) || isOreMaterial(stack)) {
            return AFFINITY_UNCHOSEN_MINE;
        }
        if (isPlantOrFarming(stack)) {
            return AFFINITY_MOON_FOREST;
        }
        if (isPlayOrFeastItem(stack)) {
            return AFFINITY_UNHELD_SQUARE;
        }
        if (stack.is(UnderstoryItems.FORSAKEN_PLANKS.get()) || stack.is(UnderstoryItems.L1_BIN_ITEM.get())) {
            return AFFINITY_DRIFT_BEACH;
        }
        return AFFINITY_UNCLASSIFIED;
    }

    private static boolean isWrittenOrRecord(ItemStack stack) {
        return stack.is(Items.BOOK)
                || stack.is(Items.WRITABLE_BOOK)
                || stack.is(Items.WRITTEN_BOOK)
                || stack.is(Items.ENCHANTED_BOOK)
                || stack.is(Items.PAPER)
                || stack.is(Items.MAP)
                || stack.is(Items.FILLED_MAP)
                || stack.is(Items.NAME_TAG)
                || stack.is(Items.LECTERN)
                || stack.is(ItemTags.BOOKSHELF_BOOKS);
    }

    private static boolean isSoundItem(ItemStack stack) {
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        return stack.is(Items.NOTE_BLOCK)
                || stack.is(Items.JUKEBOX)
                || stack.is(Items.BELL)
                || stack.is(Items.GOAT_HORN)
                || stack.is(ItemTags.CREEPER_DROP_MUSIC_DISCS)
                || path.contains("music_disc")
                || path.contains("instrument");
    }

    private static boolean isToolOrWeapon(ItemStack stack) {
        return stack.getItem() instanceof SwordItem
                || stack.getItem() instanceof TieredItem
                || stack.getItem() instanceof ArmorItem
                || stack.getItem() instanceof ProjectileWeaponItem
                || stack.is(Items.SHIELD)
                || stack.is(Items.FLINT_AND_STEEL)
                || stack.is(Items.SHEARS)
                || stack.is(Items.FISHING_ROD)
                || stack.is(Items.ANVIL)
                || stack.is(Items.GRINDSTONE)
                || stack.is(Items.SMITHING_TABLE);
    }

    private static boolean isOreMaterial(ItemStack stack) {
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        return path.contains("ore")
                || path.startsWith("raw_")
                || path.endsWith("_ingot")
                || path.endsWith("_nugget")
                || stack.is(Items.COAL)
                || stack.is(Items.CHARCOAL)
                || stack.is(Items.DIAMOND)
                || stack.is(Items.EMERALD)
                || stack.is(Items.LAPIS_LAZULI)
                || stack.is(Items.QUARTZ)
                || stack.is(Items.REDSTONE);
    }

    private static boolean isPlantOrFarming(ItemStack stack) {
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        return stack.is(ItemTags.SAPLINGS)
                || stack.is(ItemTags.FLOWERS)
                || stack.is(ItemTags.LEAVES)
                || stack.is(ItemTags.VILLAGER_PLANTABLE_SEEDS)
                || stack.is(Items.BONE_MEAL)
                || stack.is(Items.COMPOSTER)
                || path.endsWith("_seeds")
                || path.endsWith("_sapling")
                || path.contains("hoe");
    }

    private static boolean isPlayOrFeastItem(ItemStack stack) {
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        return stack.has(DataComponents.FOOD)
                || path.contains("banner")
                || path.contains("dye")
                || path.contains("firework")
                || stack.is(Items.ITEM_FRAME)
                || stack.is(Items.GLOW_ITEM_FRAME)
                || stack.is(Items.PAINTING)
                || stack.is(Items.CAKE)
                || stack.is(Items.CANDLE)
                || stack.is(Items.TNT)
                || stack.is(Items.SADDLE)
                || stack.is(Items.MINECART);
    }
}
