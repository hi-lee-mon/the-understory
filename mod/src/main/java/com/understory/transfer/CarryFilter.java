package com.understory.transfer;

import com.understory.item.UnderstoryDataComponents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

import java.util.ArrayList;
import java.util.List;

/**
 * H-05 スパイク：転移持ち込み可否——インベントリ走査と持ち帰り分類フィルタ。
 *
 * 正典（docs/32 §1.2・§2.1、承認値 57-U2-Q2/Q3/Q4/Q5）：
 *  - 往路＝全持ち込み可（フィルタなし——docs/23 §12 D2）
 *  - 復路＝持ち帰り分類どおり：
 *      可＝拾得物・携行品の収め物・N-ITEM-027（拾い直し完了品）・通常持ち物
 *      不可＝汎用建材・大量資源（携行品にも入らない）・生き物・住人・没腐汚染物（浄化すれば可）
 *  - 復路拒否品は国側口の足下に残置物として留まる（57-U2-Q5(ii)）
 *  - 死亡時：未登録拾得物の25%（小数切捨・最大8個）＋携行品の中身が没腐遺留物化（57-U2-Q3——期限なく残置）
 *  - 異物経由（片道）は不安定：装備・バインド呪い・既登録拾得物は必ず届き、消費・素材系は減損、
 *    届かなかった品は現実側の異物内に取り残される（57-U2-Q2）
 *
 * スパイクの分類プロキシ（本実装ではアイテム台帳 docs/14・没腐コンポーネントで確定分類）：
 *  - 拾得物＝由来コンポーネント（understory:origin）付き
 *  - 生き物＝スポーンエッグ・mob bucket 系
 *  - 汎用建材＝「建材的な無差別量産ブロック」（スパイク＝タグではなく個別リスト近似——本実装は台帳側の区分フラグ）
 *  - 没腐汚染物＝未実装コンポーネントのためスパイク対象外（機構上は同じ分類パイプラインに載る）
 */
public final class CarryFilter {

    /** 持ち帰り分類（docs/32 §1.2 の区分） */
    public enum CarryClass {
        SALVAGE,          // 拾得物——可
        ORDINARY,         // 通常持ち物（装備・道具・食料等）——可
        BUILDING_BULK,    // 汎用建材・大量資源——不可
        CREATURE,         // 生き物——不可
        MOLD_CONTAMINATED // 没腐汚染物——不可（浄化すれば可）
    }

    /** インベントリ内の1アイテムの判定結果——位置と分類 */
    public record ScannedItem(int slot, ItemStack stack, CarryClass carryClass) {
    }

    /** フィルタ結果——通過品と拒否品（残置物）の仕分け */
    public record FilterResult(List<ScannedItem> passed, List<ScannedItem> rejected) {
    }

    private CarryFilter() {
    }

    /** 単一アイテムの分類（中身の再帰は行わない——器自体の区分） */
    public static CarryClass classify(ItemStack stack) {
        if (stack.has(UnderstoryDataComponents.ORIGIN.get())) {
            return CarryClass.SALVAGE;
        }
        if (stack.getItem() instanceof net.minecraft.world.item.SpawnEggItem
                || stack.is(net.minecraft.world.item.Items.AXOLOTL_BUCKET)
                || stack.is(net.minecraft.world.item.Items.TADPOLE_BUCKET)
                || stack.is(net.minecraft.world.item.Items.TROPICAL_FISH_BUCKET)
                || stack.is(net.minecraft.world.item.Items.PUFFERFISH_BUCKET)
                || stack.is(net.minecraft.world.item.Items.COD_BUCKET)
                || stack.is(net.minecraft.world.item.Items.SALMON_BUCKET)) {
            return CarryClass.CREATURE;
        }
        // 汎用建材のスパイク近似——無差別量産できる基材（本実装は台帳の区分フラグで判定）
        if (stack.is(net.minecraft.world.item.Items.DIRT)
                || stack.is(net.minecraft.world.item.Items.COBBLESTONE)
                || stack.is(net.minecraft.world.item.Items.STONE)
                || stack.is(net.minecraft.world.item.Items.SAND)
                || stack.is(net.minecraft.world.item.Items.GRAVEL)
                || stack.is(net.minecraft.world.item.Items.NETHERRACK)
                || stack.is(ItemTags.PLANKS)
                || stack.is(ItemTags.LOGS)) {
            return CarryClass.BUILDING_BULK;
        }
        return CarryClass.ORDINARY;
    }

    /** 復路の持ち出し可否——分類表どおり */
    public static boolean canCarryOut(CarryClass carryClass) {
        return switch (carryClass) {
            case SALVAGE, ORDINARY -> true;
            case BUILDING_BULK, CREATURE, MOLD_CONTAMINATED -> false;
        };
    }

    /**
     * コンテナ系アイテム（シュルカー・梱包器）の中身を再帰走査するか——
     * DataComponents.CONTAINER（ItemContainerContents）を読む。入れ子は再帰で網羅。
     * 中身の判定は個々のアイテムに対し classify を適用——不可品が入った器ごと持ち出そうとした場合、
     * 本実装では器中身を検査して不可品だけ残置する（スパイクでは検査能力の実証が目的）。
     */
    public static List<ItemStack> nestedContents(ItemStack stack) {
        List<ItemStack> found = new ArrayList<>();
        ItemContainerContents contents = stack.get(DataComponents.CONTAINER);
        if (contents != null) {
            for (ItemStack inner : contents.nonEmptyItems()) {
                found.add(inner);
                found.addAll(nestedContents(inner)); // 入れ子の再帰
            }
        }
        return found;
    }

    /**
     * 復路フィルタ——インベントリ全スロットを走査し、通過品と拒否品に仕分ける。
     * 器（CONTAINER 付き）の中身は再帰検査し、不可品を含む器は器ごと拒否とする
     * （スパイクの簡易措置——本実装では中身だけを残置し器は通すかの挙動を台帳側で確定する）。
     */
    public static FilterResult filterReturn(net.minecraft.world.entity.player.Inventory inventory) {
        List<ScannedItem> passed = new ArrayList<>();
        List<ScannedItem> rejected = new ArrayList<>();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty()) {
                continue;
            }
            CarryClass own = classify(stack);
            boolean rejectedByNested = false;
            if (!canCarryOut(own)) {
                rejected.add(new ScannedItem(slot, stack, own));
                continue;
            }
            // 器の中身の再帰検査——不可品が1つでもあれば器ごと拒否（スパイク措置）
            for (ItemStack inner : nestedContents(stack)) {
                if (!canCarryOut(classify(inner))) {
                    rejectedByNested = true;
                    break;
                }
            }
            if (rejectedByNested) {
                rejected.add(new ScannedItem(slot, stack, own));
            } else {
                passed.add(new ScannedItem(slot, stack, own));
            }
        }
        return new FilterResult(passed, rejected);
    }

    /**
     * 死亡時喪失の計算（docs/32 §2.1）——未登録拾得物の25%（小数切捨・最大8個）を選ぶ。
     * スパイクでは「未登録」＝由来コンポーネント付きの全拾得物を対象とする
     * （本実装の「登録」＝拾得図鑑登録フラグ——実装後に差し替え）。
     * 戻り値＝喪失対象のスタック一覧（没腐遺留物化する品）。
     */
    public static List<ItemStack> computeDeathLoss(net.minecraft.world.entity.player.Inventory inventory) {
        List<ItemStack> unregistered = new ArrayList<>();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && classify(stack) == CarryClass.SALVAGE) {
                unregistered.add(stack);
            }
        }
        int lossCount = Math.min(8, unregistered.size() / 4); // 25%・小数切捨・最大8
        // 決定論的選択——スロット順の先頭から（本実装はランダム性の所在を台帳で確定）
        return new ArrayList<>(unregistered.subList(0, Math.min(lossCount, unregistered.size())));
    }
}
