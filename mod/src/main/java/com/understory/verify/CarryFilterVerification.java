package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.transfer.CarryFilter;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * H-05 スパイク検証フック——転移持ち込み可否（インベントリフィルタ）。-Dunderstory.h05verify=false で無効化。
 *
 * 正典（docs/32 §1.2/§2.1・承認値 57-U2-Q2/Q3/Q4/Q5）に沿う機構層の検証：
 *   分類＝拾得物/通常/汎用建材/生き物 の判定が正しいか
 *   再帰＝シュルカー等の入れ子コンテナの中身まで判定できるか（DataComponents.CONTAINER）
 *   仕分け＝復路フィルタが不可区分を拒否側へ分けるか
 *   死亡＝未登録拾得物の25%（切捨・最大8個）の喪失計算が docs/32 §2.1 どおりか
 * FakePlayer のインベントリ操作で検証——転移本体は H-03 で実証済みのため本ハーネスは純粋ロジック層。
 */
public final class CarryFilterVerification {

    private CarryFilterVerification() {
    }

    private static ItemStack withOrigin(ItemStack stack) {
        stack.set(UnderstoryDataComponents.ORIGIN.get(),
                new OriginData(Optional.of(UUID.fromString("11111111-1111-4111-8111-111111111111")),
                        "捨てた人", "現実の捨て場", "捨て", ""));
        return stack;
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.h05verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        int pass = 0;
        int fail = 0;
        TheUnderstory.LOGGER.info("[H-05] verification begin");

        // テスト用インベントリ——FakePlayer ではなく空のプレイヤーインベントリを直接構成
        Inventory inv = new Inventory(null);
        inv.clearContent();

        // --- C1 分類：拾得物（由来付き）= SALVAGE ---
        boolean c1 = CarryFilter.classify(withOrigin(new ItemStack(Items.PAPER))) == CarryFilter.CarryClass.SALVAGE;
        pass += c1 ? 1 : 0; fail += c1 ? 0 : 1;
        TheUnderstory.LOGGER.info("[H-05][C1] 由来付き＝拾得物: {}", c1 ? "PASS" : "FAIL");

        // --- C2 分類：汎用建材・生き物・通常品の区別 ---
        boolean c2 = CarryFilter.classify(new ItemStack(Items.DIRT)) == CarryFilter.CarryClass.BUILDING_BULK
                && CarryFilter.classify(new ItemStack(Items.OAK_LOG)) == CarryFilter.CarryClass.BUILDING_BULK
                && CarryFilter.classify(new ItemStack(Items.AXOLOTL_BUCKET)) == CarryFilter.CarryClass.CREATURE
                && CarryFilter.classify(new ItemStack(Items.IRON_SWORD)) == CarryFilter.CarryClass.ORDINARY
                && CarryFilter.classify(new ItemStack(Items.BREAD)) == CarryFilter.CarryClass.ORDINARY;
        pass += c2 ? 1 : 0; fail += c2 ? 0 : 1;
        TheUnderstory.LOGGER.info("[H-05][C2] 建材/生き物/通常の分類: {}", c2 ? "PASS" : "FAIL");

        // --- C3 再帰：シュルカー内の不可品を検出できる（DataComponents.CONTAINER） ---
        ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
        shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(
                new ItemStack(Items.IRON_SWORD), new ItemStack(Items.DIRT))));
        List<ItemStack> nested = CarryFilter.nestedContents(shulker);
        boolean c3 = nested.size() == 2 && nested.stream().anyMatch(s -> s.is(Items.DIRT))
                && nested.stream().anyMatch(s -> CarryFilter.classify(s) == CarryFilter.CarryClass.BUILDING_BULK);
        pass += c3 ? 1 : 0; fail += c3 ? 0 : 1;
        TheUnderstory.LOGGER.info("[H-05][C3] 器の中身の再帰検査（CONTAINER 読取）: {}", c3 ? "PASS" : "FAIL");

        // --- C4 入れ子の再帰：シュルカーinシュルカーの最深部まで届く ---
        ItemStack innerBox = new ItemStack(Items.SHULKER_BOX);
        innerBox.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.COBBLESTONE))));
        ItemStack outerBox = new ItemStack(Items.SHULKER_BOX);
        outerBox.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(innerBox)));
        boolean c4 = CarryFilter.nestedContents(outerBox).stream()
                .anyMatch(s -> s.is(Items.COBBLESTONE));
        pass += c4 ? 1 : 0; fail += c4 ? 0 : 1;
        TheUnderstory.LOGGER.info("[H-05][C4] 入れ子コンテナの最深部まで再帰: {}", c4 ? "PASS" : "FAIL");

        // --- F1 仕分け：混在インベントリを通過/拒否に分ける ---
        inv.clearContent();
        ItemStack registeredEmerald = withOrigin(new ItemStack(Items.EMERALD));
        inv.setItem(0, registeredEmerald);                            // 登録済みの拾得物→可
        inv.setItem(1, new ItemStack(Items.IRON_SWORD));             // 通常→可
        inv.setItem(2, new ItemStack(Items.DIRT, 64));               // 建材→不可
        inv.setItem(3, new ItemStack(Items.AXOLOTL_BUCKET));         // 生き物→不可
        inv.setItem(4, new ItemStack(Items.BREAD));                  // 通常→可
        var result = CarryFilter.filterReturn(inv, registeredAs(registeredEmerald));
        boolean f1 = result.passed().size() == 3 && result.rejected().size() == 2
                && result.rejected().stream().anyMatch(s -> s.stack().is(Items.DIRT))
                && result.rejected().stream().anyMatch(s -> s.stack().is(Items.AXOLOTL_BUCKET));
        pass += f1 ? 1 : 0; fail += f1 ? 0 : 1;
        TheUnderstory.LOGGER.info("[H-05][F1] 復路フィルタ——不可区分の仕分け: {}", f1 ? "PASS" : "FAIL");

        // --- F2 仕分け：不可品入りの器は品目単位で残置し、器ごと拒否しない（VS-05 確定） ---
        inv.clearContent();
        inv.setItem(0, shulker.copy());                              // DIRT 入りシュルカー→中身だけ不可
        inv.setItem(1, new ItemStack(Items.IRON_SWORD));             // 通常→可
        var result2 = CarryFilter.filterReturn(inv);
        boolean f2 = result2.rejected().size() == 1 && result2.rejected().get(0).stack().is(Items.DIRT)
                && result2.passed().stream().anyMatch(scanned -> scanned.stack().is(Items.SHULKER_BOX))
                && result2.passed().stream().anyMatch(scanned -> scanned.stack().is(Items.IRON_SWORD));
        pass += f2 ? 1 : 0; fail += f2 ? 0 : 1;
        TheUnderstory.LOGGER.info("[H-05][F2] 不可品だけを器から残置: {}", f2 ? "PASS" : "FAIL");

        // --- F3 往路は全許可——フィルタを通さない設計の確認（分類に関係なく全品通過扱い） ---
        // 往路にはフィルタを適用しない＝機構として「走査結果の全件通過」が自明に成立することを確認
        boolean f3 = CarryFilter.canCarryOut(CarryFilter.CarryClass.SALVAGE)
                && CarryFilter.canCarryOut(CarryFilter.CarryClass.ORDINARY)
                && !CarryFilter.canCarryOut(CarryFilter.CarryClass.BUILDING_BULK)
                && !CarryFilter.canCarryOut(CarryFilter.CarryClass.CREATURE)
                && !CarryFilter.canCarryOut(CarryFilter.CarryClass.MOLD_CONTAMINATED);
        pass += f3 ? 1 : 0; fail += f3 ? 0 : 1;
        TheUnderstory.LOGGER.info("[H-05][F3] 分類表の可否写像が正典どおり: {}", f3 ? "PASS" : "FAIL");

        // --- D1 死亡喪失：拾得物8個で2個（25%）喪失 ---
        inv.clearContent();
        for (int i = 0; i < 8; i++) {
            inv.setItem(i, withOrigin(new ItemStack(Items.PAPER)));
        }
        inv.setItem(8, new ItemStack(Items.IRON_SWORD)); // 通常品は対象外
        List<ItemStack> loss8 = CarryFilter.computeDeathLoss(inv);
        boolean d1 = loss8.size() == 2;
        pass += d1 ? 1 : 0; fail += d1 ? 0 : 1;
        TheUnderstory.LOGGER.info("[H-05][D1] 死亡喪失 8個→25%=2個: {}", d1 ? "PASS" : "FAIL");

        // --- D2 死亡喪失：上限8個——40個拾得でも8個まで ---
        inv.clearContent();
        for (int i = 0; i < 36; i++) {
            inv.setItem(i, withOrigin(new ItemStack(Items.PAPER)));
        }
        List<ItemStack> lossMany = CarryFilter.computeDeathLoss(inv);
        boolean d2 = lossMany.size() == 8;
        pass += d2 ? 1 : 0; fail += d2 ? 0 : 1;
        TheUnderstory.LOGGER.info("[H-05][D2] 死亡喪失 上限8個（36個→8個）: {}", d2 ? "PASS" : "FAIL");

        // --- D3 死亡喪失：小数切捨——5個なら1個 ---
        inv.clearContent();
        for (int i = 0; i < 5; i++) {
            inv.setItem(i, withOrigin(new ItemStack(Items.PAPER)));
        }
        boolean d3 = CarryFilter.computeDeathLoss(inv).size() == 1;
        pass += d3 ? 1 : 0; fail += d3 ? 0 : 1;
        TheUnderstory.LOGGER.info("[H-05][D3] 死亡喪失 5個→切捨1個: {}", d3 ? "PASS" : "FAIL");

        TheUnderstory.LOGGER.info("[H-05] verification end: pass={} fail={}", pass, fail);
        TheUnderstory.LOGGER.info("[H-05] verification complete — halting server");
        server.halt(false);
    }
    private static java.util.function.Predicate<ItemStack> registeredAs(ItemStack target) {
        java.util.Optional<String> key = com.understory.registry.SalvageRegistryService.registrationKey(target);
        return stack -> key.isPresent() && key.equals(com.understory.registry.SalvageRegistryService.registrationKey(stack));
    }

}
