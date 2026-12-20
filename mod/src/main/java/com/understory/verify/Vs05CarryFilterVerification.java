package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.block.UnderstoryBlocks;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.transfer.BinBindingsData;
import com.understory.transfer.CarryFilter;
import com.understory.transfer.CarryInteractionGuard;
import com.understory.transfer.CarrySchema;
import com.understory.transfer.StrandedItemsBlock;
import com.understory.transfer.StrandedItemsBlockEntity;
import com.understory.transfer.VillageCommonBinService;
import com.understory.trashbin.L2TrashBinBlockEntity;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** VS-05 自動検証——復路の持ち込みフィルタ・器容量・残置と回収。 */
public final class Vs05CarryFilterVerification {
    private static final BlockPos BIN = new BlockPos(6300, 80, 6300);
    private static final UUID ORIGIN_OWNER = UUID.fromString("5f65f6bd-0000-4a00-a000-0000000005a1");

    private Vs05CarryFilterVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs05verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        VerificationChecker check = new VerificationChecker("VS-05", VerificationChecker.Style.LABEL_THEN_STATUS_INFO);
        verifyPureLogic(check);
        verifyEndToEnd(check, server);

        TheUnderstory.LOGGER.info("[VS-05] verification end: pass={} fail={}", check.pass, check.fail);
        if (Boolean.parseBoolean(System.getProperty("understory.vs05halt", "true"))) {
            VerificationChecker.haltServerIfGloballyEnabled(server);
        }
    }

    private static void verifyPureLogic(VerificationChecker check) {
        Inventory inv = new Inventory(null);

        inv.clearContent();
        inv.setItem(0, unprocessed(Items.FLINT, 4));
        CarryFilter.ReturnFilterResult loose = CarryFilter.applyReturnFilter(inv);
        check.expect(inv.getItem(0).isEmpty() && count(loose.leftovers(), Items.FLINT) == 4,
                "未登録・未加工の収め物は器の外では持ち帰れない");

        inv.clearContent();
        inv.setItem(0, new ItemStack(Items.FLINT, 4));
        inv.setItem(1, bundle(List.of(new ItemStack(Items.FLINT, 8))));
        CarryFilter.ReturnFilterResult ordinaryResult = CarryFilter.applyReturnFilter(inv);
        check.expect(inv.getItem(0).is(Items.FLINT) && inv.getItem(0).getCount() == 4
                        && count(CarrySchema.containedItems(inv.getItem(1)), Items.FLINT) == 8
                        && ordinaryResult.leftovers().isEmpty(),
                "由来のない同種バニラ品は現実の通常持ち物として残す");

        inv.clearContent();
        ItemStack registered = unprocessed(Items.PAPER, 2);
        inv.setItem(0, registered);
        CarryFilter.ReturnFilterResult registeredResult = CarryFilter.applyReturnFilter(inv, registeredAs(registered));
        check.expect(inv.getItem(0).is(Items.PAPER) && inv.getItem(0).getCount() == 2 && registeredResult.leftovers().isEmpty(),
                "登録済みの拾得物は器に入れず通常持ち物として持ち帰れる");

        inv.clearContent();
        ItemStack capacityBundle = bundle(List.of(unprocessed(Items.FLINT, 5), unprocessed(Items.PAPER, 3)));
        inv.setItem(0, capacityBundle);
        CarryFilter.ReturnFilterResult capacityResult = CarryFilter.applyReturnFilter(inv);
        List<ItemStack> keptContents = CarrySchema.containedItems(inv.getItem(0));
        check.expect(count(keptContents, Items.FLINT) == 5 && count(keptContents, Items.PAPER) == 1
                        && count(capacityResult.leftovers(), Items.PAPER) == 2,
                "容量内は器ごと通り容量超過分だけ残置される");

        inv.clearContent();
        ItemStack mixedBundle = bundle(List.of(new ItemStack(Items.BREAD), new ItemStack(Items.DIRT, 2), new ItemStack(Items.ZOMBIE_SPAWN_EGG)));
        inv.setItem(0, mixedBundle);
        CarryFilter.ReturnFilterResult mixedResult = CarryFilter.applyReturnFilter(inv);
        List<ItemStack> mixedKept = CarrySchema.containedItems(inv.getItem(0));
        check.expect(inv.getItem(0).is(UnderstoryItems.SALVAGE_POUCH.get())
                        && count(mixedKept, Items.BREAD) == 1
                        && count(mixedKept, Items.DIRT) == 0
                        && count(mixedResult.leftovers(), Items.DIRT) == 2
                        && count(mixedResult.leftovers(), Items.ZOMBIE_SPAWN_EGG) == 1,
                "可不可混在時は不可品だけ残し器ごと拒否しない");

        inv.clearContent();
        ItemStack originDirt = new ItemStack(Items.DIRT, 3);
        originDirt.set(UnderstoryDataComponents.ORIGIN.get(), origin());
        inv.setItem(0, bundle(List.of(originDirt)));
        CarryFilter.ReturnFilterResult firstRetry = CarryFilter.applyReturnFilter(inv);
        Inventory retry = new Inventory(null);
        retry.setItem(0, bundle(firstRetry.leftovers()));
        CarryFilter.ReturnFilterResult secondRetry = CarryFilter.applyReturnFilter(retry);
        check.expect(count(firstRetry.leftovers(), Items.DIRT) == 3 && count(secondRetry.leftovers(), Items.DIRT) == 3,
                "汎用建材は由来付きでも器へ入れ直しても残置される");

        check.expect(new ItemStack(UnderstoryItems.SALVAGE_POUCH.get()).has(DataComponents.BUNDLE_CONTENTS),
                "新品の拾得の携行品は空の束として操作できる");

        ItemStack nestedUnprocessedBox = new ItemStack(Items.SHULKER_BOX);
        nestedUnprocessedBox.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(unprocessed(Items.PAPER, 1))));
        ItemStack displayPouch = bundle(List.of(unprocessed(Items.FLINT, 2), new ItemStack(Items.BREAD, 3), nestedUnprocessedBox));
        List<net.minecraft.network.chat.Component> pouchTooltip = new ArrayList<>();
        displayPouch.getItem().appendHoverText(displayPouch, Item.TooltipContext.EMPTY, pouchTooltip, net.minecraft.world.item.TooltipFlag.NORMAL);
        check.expect(pouchTooltip.stream().anyMatch(line -> "拾得容量 3/6".equals(line.getString()))
                        && pouchTooltip.stream().anyMatch(line -> "未登録・未加工の収め物だけを数える".equals(line.getString()))
                        && pouchTooltip.stream().noneMatch(line -> line.getString().contains("/64"))
                        && displayPouch.getItem().getBarWidth(displayPouch) == 7,
                "拾得の携行品は vanilla /64 でなく入れ子を含む正典容量6と計上対象の説明を表示する");
        ItemStack basketContent = new ItemStack(Items.PAPER, 2);
        basketContent.set(UnderstoryDataComponents.SALVAGE_OBJECT.get(),
                new com.understory.salvage.SalvageObjectData("test_basket_content", com.understory.salvage.SalvageObjectData.WORLD_UNIQUE,
                        Optional.empty(), Optional.empty()));
        ItemStack displayBasket = new ItemStack(UnderstoryItems.PICKING_BASKET.get());
        displayBasket.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(basketContent)));
        List<net.minecraft.network.chat.Component> basketTooltip = new ArrayList<>();
        displayBasket.getItem().appendHoverText(displayBasket, Item.TooltipContext.EMPTY, basketTooltip, net.minecraft.world.item.TooltipFlag.NORMAL);
        check.expect(basketTooltip.stream().anyMatch(line -> "拾得容量 2/4".equals(line.getString()))
                        && displayBasket.getItem().getBarWidth(displayBasket) == 7,
                "摘み籠は正典容量4と容量比のバーを表示する");

        com.understory.network.PortableContainerSyncPayload capacityPayload =
                com.understory.transfer.PortableContainerSyncService.createPayload();
        check.expect(capacityPayload.entries().stream().anyMatch(entry ->
                                "understory:picking_basket".equals(entry.itemId()) && entry.capacity() == 4)
                        && capacityPayload.entries().stream().anyMatch(entry ->
                                "understory:salvage_pouch".equals(entry.itemId()) && entry.capacity() == 6)
                        && capacityPayload.entries().stream().anyMatch(entry ->
                                "minecraft:bundle".equals(entry.itemId()) && entry.capacity() == 6),
                "携行品容量はデータパック同期ペイロードへ載る");
        try {
            com.understory.transfer.PortableContainerCapacitySync.handlePayload(new com.understory.network.PortableContainerSyncPayload(
                    List.of(new com.understory.network.PortableContainerSyncPayload.Entry("minecraft:paper", 9))));
            check.expect(CarrySchema.portableContainerCapacity(new ItemStack(Items.PAPER)) == 9,
                    "サーバー定義を持たないクライアントでは同期された携行品容量を読む");
            com.understory.transfer.PortableContainerCapacitySync.handlePayload(
                    new com.understory.network.PortableContainerSyncPayload(List.of()));
            check.expect(CarrySchema.portableContainerCapacity(new ItemStack(Items.PAPER)) == 0,
                    "空の容量同期は前回接続先の容量を残さない");
        } finally {
            com.understory.transfer.PortableContainerCapacitySync.clearClient();
        }

        ItemStack emptyPouch = bundle(List.of());
        ItemStack filledPouch = bundle(List.of(unprocessed(Items.FLINT, 5)));
        var partialIntoFilled = CarryInteractionGuard.decideInsertion(filledPouch, unprocessed(Items.FLINT, 2), stack -> false);
        var partialIntoEmpty = CarryInteractionGuard.decideInsertion(emptyPouch, unprocessed(Items.FLINT, 7), stack -> false);
        boolean partialDecisions = partialIntoFilled.outcome() == CarryInteractionGuard.InsertionOutcome.PARTIAL
                && partialIntoFilled.maxCanonicalInsert() == 1
                && partialIntoEmpty.outcome() == CarryInteractionGuard.InsertionOutcome.PARTIAL
                && partialIntoEmpty.maxCanonicalInsert() == 6;
        check.expect(partialDecisions, "容量超過の未登録収め物は操作ごと拒否せず残り容量まで部分収納する");

        ItemStack fullPouch = bundle(List.of(unprocessed(Items.FLINT, 6)));
        ItemStack nestedDirtBox = new ItemStack(Items.SHULKER_BOX);
        nestedDirtBox.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.DIRT, 1))));
        ItemStack nestedSalvageBox = new ItemStack(Items.SHULKER_BOX);
        nestedSalvageBox.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(unprocessed(Items.PAPER, 5))));
        boolean rejectionDecisions = CarryInteractionGuard.decideInsertion(fullPouch, unprocessed(Items.FLINT, 1), stack -> false).outcome() == CarryInteractionGuard.InsertionOutcome.REJECT
                && CarryInteractionGuard.decideInsertion(emptyPouch, new ItemStack(Items.DIRT, 1), stack -> false).outcome() == CarryInteractionGuard.InsertionOutcome.REJECT
                && CarryInteractionGuard.decideInsertion(emptyPouch, nestedDirtBox, stack -> false).outcome() == CarryInteractionGuard.InsertionOutcome.REJECT
                && CarryInteractionGuard.decideInsertion(bundle(List.of(unprocessed(Items.FLINT, 2))), nestedSalvageBox, stack -> false).outcome() == CarryInteractionGuard.InsertionOutcome.REJECT;
        check.expect(rejectionDecisions, "満杯・不可区分・入れ子の不可品・容量超過の器は携行品へ入れない");

        ItemStack registeredMoving = unprocessed(Items.PAPER, 2, "登録済みの投入品");
        boolean allowanceDecisions = CarryInteractionGuard.decideInsertion(emptyPouch, unprocessed(Items.FLINT, 1), stack -> false).outcome() == CarryInteractionGuard.InsertionOutcome.ALLOW_VANILLA
                && CarryInteractionGuard.decideInsertion(filledPouch, new ItemStack(Items.BREAD), stack -> false).outcome() == CarryInteractionGuard.InsertionOutcome.ALLOW_VANILLA
                && CarryInteractionGuard.decideInsertion(fullPouch, registeredMoving, registeredAs(registeredMoving)).outcome() == CarryInteractionGuard.InsertionOutcome.ALLOW_VANILLA
                && !CarryInteractionGuard.shouldBlockPortableContainerInsertion(new ItemStack(Items.DIRT), emptyPouch, ClickAction.PRIMARY)
                && CarryInteractionGuard.shouldBlockPortableContainerInsertion(new ItemStack(Items.DIRT), emptyPouch, ClickAction.SECONDARY)
                && CarryInteractionGuard.shouldBlockPortableContainerInsertion(emptyPouch, new ItemStack(Items.DIRT), ClickAction.SECONDARY);
        check.expect(allowanceDecisions, "容量内・通常品・左クリックはvanilla bundle互換のまま進め不可品は両方向で止める");

        inv.clearContent();
        inv.setItem(0, new ItemStack(Items.NETHER_WART_BLOCK));
        ItemStack purified = new ItemStack(Items.NETHER_WART_BLOCK);
        purified.set(UnderstoryDataComponents.MOLD_PURIFIED.get(), true);
        inv.setItem(1, purified);
        inv.setItem(2, new ItemStack(UnderstoryItems.NAMED_REMNANT.get()));
        ItemStack completed = new ItemStack(UnderstoryItems.NAMED_REMNANT.get());
        completed.set(UnderstoryDataComponents.RECLAIM_COMPLETED.get(), true);
        inv.setItem(3, completed);
        CarryFilter.ReturnFilterResult special = CarryFilter.applyReturnFilter(inv);
        check.expect(inv.getItem(0).isEmpty() && inv.getItem(1).is(Items.NETHER_WART_BLOCK)
                        && inv.getItem(2).isEmpty() && inv.getItem(3).is(UnderstoryItems.NAMED_REMNANT.get())
                        && count(special.leftovers(), Items.NETHER_WART_BLOCK) == 1
                        && count(special.leftovers(), UnderstoryItems.NAMED_REMNANT.get()) == 1,
                "未浄化の没腐汚染物と未完了の名の残る部位だけ残置される");

        inv.clearContent();
        ItemStack innerBox = new ItemStack(Items.SHULKER_BOX);
        innerBox.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(
                unprocessed(Items.FLINT, 2), new ItemStack(Items.DIRT, 1))));
        inv.setItem(0, bundle(List.of(innerBox)));
        CarryFilter.ReturnFilterResult nestedResult = CarryFilter.applyReturnFilter(inv);
        List<ItemStack> nestedAll = CarryFilter.nestedContents(inv.getItem(0));
        check.expect(count(nestedAll, Items.FLINT) == 2 && count(nestedAll, Items.DIRT) == 0
                        && count(nestedResult.leftovers(), Items.DIRT) == 1,
                "入れ子の中身まで品目単位で仕分けする");

        inv.clearContent();
        inv.setItem(36, new ItemStack(Items.DIRT, 2));
        inv.setItem(40, unprocessed(Items.FLINT, 1));
        CarryFilter.ReturnFilterResult equipmentResult = CarryFilter.applyReturnFilter(inv);
        check.expect(inv.getItem(36).isEmpty() && inv.getItem(40).isEmpty()
                        && count(equipmentResult.leftovers(), Items.DIRT) == 2
                        && count(equipmentResult.leftovers(), Items.FLINT) == 1,
                "防具欄とオフハンドも復路フィルタへ入れる");

        inv.clearContent();
        ItemStack nestedPouch = bundle(List.of(unprocessed(Items.FLINT, 6)));
        inv.setItem(0, bundle(List.of(nestedPouch, unprocessed(Items.PAPER, 1))));
        CarryFilter.ReturnFilterResult nestedCapacity = CarryFilter.applyReturnFilter(inv);
        check.expect(count(CarryFilter.nestedContents(inv.getItem(0)), Items.FLINT) == 6
                        && count(CarryFilter.nestedContents(inv.getItem(0)), Items.PAPER) == 0
                        && count(nestedCapacity.leftovers(), Items.PAPER) == 1,
                "携行品の入れ子で容量を倍化できない");
    }

    private static void verifyEndToEnd(VerificationChecker check, MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (country == null) {
            check.expect(false, "国次元が存在する");
            return;
        }
        Map<BlockPos, Snapshot> overworldSnapshots = snapshotArea(overworld, BIN, 3, -1, 2);
        Map<BlockPos, Snapshot> villageAreaSnapshots = snapshotArea(country, VillageCommonBinService.anchorPos(), 3, -1, 2);
        Map<BlockPos, Snapshot> mouthAreaSnapshots = new LinkedHashMap<>();
        Set<BlockPos> skipMouthRestore = new LinkedHashSet<>();
        List<ServerPlayer> players = new ArrayList<>();
        List<Path> temporaryPlayerFiles = new ArrayList<>();
        Set<BlockPos> createdCountryBlocks = new LinkedHashSet<>();
        BinBindingsData bindings = overworld.getDataStorage().computeIfAbsent(BinBindingsData.factory(), "understory_bin_bindings");
        CompoundTag bindingsBefore = new CompoundTag();
        bindings.save(bindingsBefore, overworld.registryAccess());
        try {
            Method checkInsideBlocks = net.minecraft.world.entity.Entity.class.getDeclaredMethod("checkInsideBlocks");
            checkInsideBlocks.setAccessible(true);
            ServerPlayer player = VerificationPlayers.realPlayer(overworld, "vs05_traveler");
            players.add(player);
            temporaryPlayerFiles.add(server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(player.getUUID() + ".dat"));
            temporaryPlayerFiles.add(server.getWorldPath(LevelResource.PLAYER_STATS_DIR).resolve(player.getUUID() + ".json"));
            temporaryPlayerFiles.add(server.getWorldPath(LevelResource.PLAYER_ADVANCEMENTS_DIR).resolve(player.getUUID() + ".json"));

            prepareBinSite(overworld, BIN);
            placeL2(overworld, BIN, player.getUUID());
            player.getInventory().clearContent();
            player.getInventory().setItem(0, new ItemStack(Items.DIRT, 4));
            player.getInventory().setItem(1, new ItemStack(Items.IRON_SWORD));
            moveAndContact(player, BIN, checkInsideBlocks);
            var binding = bindings.findByBin(player.getUUID(), BIN.asLong());
            boolean outbound = player.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)
                    && binding.isPresent()
                    && countDirect(player.getInventory(), Items.DIRT) == 4
                    && countDirect(player.getInventory(), Items.IRON_SWORD) == 1;
            check.expect(outbound, "往路では不可区分を含めて何も弾かれない");
            if (binding.isEmpty()) {
                return;
            }
            BlockPos mouthPos = BlockPos.of(binding.get().mouthPos());
            createdCountryBlocks.add(mouthPos);
            mouthAreaSnapshots.putAll(snapshotArea(country, mouthPos, 3, -1, 1));
            skipMouthRestore.add(mouthPos);

            player.getInventory().clearContent();
            player.getInventory().setItem(0, unprocessed(Items.FLINT, 8));
            ItemStack registeredPaper = unprocessed(Items.PAPER, 2, "登録済みの紙");
            com.understory.registry.SalvageRegistryService.register(player, registeredPaper);
            player.getInventory().setItem(1, bundle(List.of(
                    unprocessed(Items.FLINT, 5),
                    unprocessed(Items.PAPER, 3),
                    new ItemStack(Items.DIRT, 4),
                    registeredPaper,
                    new ItemStack(Items.ZOMBIE_SPAWN_EGG))));
            player.getInventory().setItem(2, new ItemStack(Items.IRON_SWORD));
            player.getInventory().setItem(3, new ItemStack(UnderstoryItems.NAMED_REMNANT.get()));
            ItemStack completedRemnant = new ItemStack(UnderstoryItems.NAMED_REMNANT.get());
            completedRemnant.set(UnderstoryDataComponents.RECLAIM_COMPLETED.get(), true);
            player.getInventory().setItem(4, completedRemnant);
            player.getInventory().setItem(5, new ItemStack(Items.NETHER_WART_BLOCK));
            ItemStack purified = new ItemStack(Items.NETHER_WART_BLOCK);
            purified.set(UnderstoryDataComponents.MOLD_PURIFIED.get(), true);
            player.getInventory().setItem(6, purified);
            player.getInventory().setItem(7, new ItemStack(Items.BREAD));
            player.getEnderChestInventory().setItem(0, new ItemStack(Items.DIRT, 2));
            player.getEnderChestInventory().setItem(1, unprocessed(Items.FLINT, 2));
            player.containerMenu.setCarried(new ItemStack(Items.CREEPER_SPAWN_EGG));

            moveAndContact(player, mouthPos, checkInsideBlocks);
            boolean returned = player.level().dimension().equals(Level.OVERWORLD);
            check.expect(returned, "開いた口から現実側へ帰還できる");

            ItemStack carriedBundle = player.getInventory().getItem(1);
            List<ItemStack> carriedContents = CarrySchema.containedItems(carriedBundle);
            boolean capacitySplit = carriedBundle.is(UnderstoryItems.SALVAGE_POUCH.get())
                    && count(carriedContents, Items.FLINT) == 5
                    && count(carriedContents, Items.PAPER) == 3
                    && player.getInventory().getItem(0).isEmpty();
            check.expect(capacitySplit, "実転移で器容量内だけ通し裸の未登録収め物と超過分を残す");

            boolean exceptions = countDirect(player.getInventory(), Items.IRON_SWORD) == 1
                    && countDirect(player.getInventory(), Items.BREAD) == 1
                    && countDirect(player.getInventory(), Items.NETHER_WART_BLOCK) == 1
                    && countDirect(player.getInventory(), UnderstoryItems.NAMED_REMNANT.get()) == 1
                    && countDirect(player.getInventory(), Items.ZOMBIE_SPAWN_EGG) == 0
                    && countDirect(player.getInventory(), Items.DIRT) == 0;
            check.expect(exceptions, "登録済み・通常品・浄化済み・拾い直し完了品だけが残り不可区分は抜かれる");
            boolean enderFiltered = player.getEnderChestInventory().getItem(0).isEmpty()
                    && player.getEnderChestInventory().getItem(1).isEmpty();
            check.expect(enderFiltered, "エンダーチェスト経由でも不可区分を持ち出せない");

            Optional<BlockPos> cachePos = findStranded(country, mouthPos, 3);
            cachePos.ifPresent(pos -> {
                if (!(mouthAreaSnapshots.containsKey(pos) && mouthAreaSnapshots.get(pos).state().is(UnderstoryBlocks.STRANDED_ITEMS.get()))) {
                    createdCountryBlocks.add(pos);
                }
            });
            List<ItemStack> cacheItems = cachePos.map(pos -> cacheContents(country, pos)).orElse(List.of());
            boolean strandedShape = cachePos.isPresent()
                    && count(cacheItems, Items.FLINT) == 10
                    && count(cacheItems, Items.PAPER) == 2
                    && count(cacheItems, Items.DIRT) == 6
                    && count(cacheItems, Items.ZOMBIE_SPAWN_EGG) == 1
                    && count(cacheItems, Items.NETHER_WART_BLOCK) == 1
                    && count(cacheItems, UnderstoryItems.NAMED_REMNANT.get()) == 1;
            check.expect(strandedShape, "不可品と容量超過分が国側口の足下の残置キャッシュへ残る");
            check.expect(player.containerMenu.getCarried().isEmpty() && count(cacheItems, Items.CREEPER_SPAWN_EGG) == 1,
                    "カーソルやクラフト欄経由でも不可区分を持ち出せない");
            boolean originKept = cacheItems.stream()
                    .filter(stack -> stack.is(Items.PAPER) || stack.is(Items.FLINT))
                    .allMatch(stack -> stack.has(UnderstoryDataComponents.ORIGIN.get()));
            check.expect(originKept, "残置物は由来コンポーネントを保持する");

            moveAndContact(player, BIN, checkInsideBlocks);
            // 再入時の着弾面は既設の口や残置キャッシュでわずかにずれ、口が半径内で置き直されることがある。
            // VS-07 の起伏ある地形ではこの差が出やすいので、初回の座標へ固執せず台帳の現在地を読む。
            var rebound = bindings.findByBin(player.getUUID(), BIN.asLong());
            if (rebound.isPresent()) {
                mouthPos = BlockPos.of(rebound.get().mouthPos());
                createdCountryBlocks.add(mouthPos);
            }
            boolean backInCountry = player.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
            if (backInCountry && cachePos.isPresent()) {
                StrandedItemsBlock.collect(country, cachePos.get(), player);
            }
            boolean recovered = backInCountry
                    && countDirect(player.getInventory(), Items.DIRT) == 6
                    && countDirect(player.getInventory(), UnderstoryItems.NAMED_REMNANT.get()) >= 2
                    && cachePos.map(pos -> !country.getBlockState(pos).is(UnderstoryBlocks.STRANDED_ITEMS.get())).orElse(false);
            check.expect(recovered, "再訪して残置物を拾い直せる");

            if (backInCountry) {
                Inventory clickContainer = new Inventory(null);
                ItemStack clickPouch = bundle(List.of(unprocessed(Items.FLINT, 5)));
                clickContainer.setItem(0, clickPouch);
                net.minecraft.world.inventory.Slot clickSlot = new net.minecraft.world.inventory.Slot(clickContainer, 0, 0, 0);
                player.containerMenu.setCarried(unprocessed(Items.FLINT, 3));
                net.minecraft.world.entity.SlotAccess carriedAccess = new net.minecraft.world.entity.SlotAccess() {
                    @Override
                    public ItemStack get() {
                        return player.containerMenu.getCarried();
                    }

                    @Override
                    public boolean set(ItemStack stack) {
                        player.containerMenu.setCarried(stack);
                        return true;
                    }
                };
                net.neoforged.neoforge.event.ItemStackedOnOtherEvent cursorEvent = new net.neoforged.neoforge.event.ItemStackedOnOtherEvent(
                        player.containerMenu.getCarried(), clickPouch, clickSlot, ClickAction.SECONDARY, player, carriedAccess);
                CarryInteractionGuard.onItemStackedOnOther(cursorEvent);
                boolean cursorPartial = cursorEvent.isCanceled()
                        && count(CarrySchema.containedItems(clickPouch), Items.FLINT) == 6
                        && player.containerMenu.getCarried().getCount() == 2;
                check.expect(cursorPartial, "cursorからの容量超過投入は残り容量だけ入り超過分がcursorへ残る");

                Inventory slotClickContainer = new Inventory(null);
                slotClickContainer.setItem(0, unprocessed(Items.FLINT, 3));
                net.minecraft.world.inventory.Slot sourceSlot = new net.minecraft.world.inventory.Slot(slotClickContainer, 0, 0, 0);
                ItemStack carriedPouch = bundle(List.of(unprocessed(Items.FLINT, 5)));
                player.containerMenu.setCarried(carriedPouch);
                net.neoforged.neoforge.event.ItemStackedOnOtherEvent slotEvent = new net.neoforged.neoforge.event.ItemStackedOnOtherEvent(
                        carriedPouch, slotClickContainer.getItem(0), sourceSlot, ClickAction.SECONDARY, player, carriedAccess);
                CarryInteractionGuard.onItemStackedOnOther(slotEvent);
                boolean slotPartial = slotEvent.isCanceled()
                        && count(CarrySchema.containedItems(carriedPouch), Items.FLINT) == 6
                        && sourceSlot.getItem().getCount() == 2;
                check.expect(slotPartial, "slotからの容量超過投入は残り容量だけ入り超過分がslotへ残る");
                player.containerMenu.setCarried(ItemStack.EMPTY);
            }

            player.getInventory().clearContent();
            player.getInventory().setItem(0, bundle(List.of(new ItemStack(Items.DIRT, 4))));
            player.getInventory().setItem(1, new ItemStack(Items.BREAD));
            moveAndContact(player, mouthPos, checkInsideBlocks);
            Optional<BlockPos> retryCachePos = findStranded(country, mouthPos, 3);
            retryCachePos.ifPresent(pos -> {
                if (!(mouthAreaSnapshots.containsKey(pos) && mouthAreaSnapshots.get(pos).state().is(UnderstoryBlocks.STRANDED_ITEMS.get()))) {
                    createdCountryBlocks.add(pos);
                }
            });
            List<ItemStack> retryCacheItems = retryCachePos.map(pos -> cacheContents(country, pos)).orElse(List.of());
            boolean retryBlocked = player.level().dimension().equals(Level.OVERWORLD)
                    && countDirect(player.getInventory(), Items.BREAD) == 1
                    && count(CarryFilter.nestedContents(player.getInventory().getItem(0)), Items.DIRT) == 0
                    && count(retryCacheItems, Items.DIRT) == 4;
            if (!retryBlocked) {
                TheUnderstory.LOGGER.warn("[VS-05] retry-debug dim={} bread={} nestedDirt={} cachePos={} cacheDirt={} slot0={}",
                        player.level().dimension(), countDirect(player.getInventory(), Items.BREAD),
                        count(CarryFilter.nestedContents(player.getInventory().getItem(0)), Items.DIRT), retryCachePos,
                        count(retryCacheItems, Items.DIRT), player.getInventory().getItem(0));
            }
            check.expect(retryBlocked, "残置後に拾って器へ入れ直しても不可区分は持ち帰れない");

            moveAndContact(player, BIN, checkInsideBlocks);
            prepareVillagePocket(country, VillageCommonBinService.anchorPos());
            player.getInventory().clearContent();
            player.getInventory().setItem(0, new ItemStack(Items.DIRT, 2));
            player.getInventory().setItem(1, new ItemStack(Items.BREAD));
            moveAndContact(player, VillageCommonBinService.anchorPos(), checkInsideBlocks);
            boolean commonTransferred = player.level().dimension().equals(Level.OVERWORLD);
            Optional<BlockPos> villageCachePos = findStranded(country, VillageCommonBinService.anchorPos(), 3);
            villageCachePos.ifPresent(pos -> {
                if (!villageAreaSnapshots.containsKey(pos) || !villageAreaSnapshots.get(pos).state().is(UnderstoryBlocks.STRANDED_ITEMS.get())) {
                    createdCountryBlocks.add(pos);
                }
            });
            List<ItemStack> villageCacheItems = villageCachePos.map(pos -> cacheContents(country, pos)).orElse(List.of());
            boolean commonFiltered = commonTransferred
                    && player.level().dimension().equals(Level.OVERWORLD)
                    && countDirect(player.getInventory(), Items.BREAD) == 1
                    && countDirect(player.getInventory(), Items.DIRT) == 0
                    && count(villageCacheItems, Items.DIRT) == 2;
            check.expect(commonFiltered, "村共同箱の公共帰還でも同じフィルタと残置が働く");

        } catch (Exception e) {
            check.expect(false, "検証で例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-05] verification exception", e);
        } finally {
            for (ServerPlayer player : players) {
                server.getPlayerList().remove(player);
                player.discard();
            }
            createdCountryBlocks.forEach(pos -> {
                if (country.getBlockEntity(pos) instanceof com.understory.itemcache.PersistentItemCacheBlockEntity cache) {
                    cache.clearContent();
                }
                country.removeBlock(pos, false);
            });
            restoreSnapshots(overworld, overworldSnapshots);
            restoreSnapshotsExcept(country, mouthAreaSnapshots, skipMouthRestore);
            restoreSnapshots(country, villageAreaSnapshots);
            bindings.restoreFrom(bindingsBefore, overworld.registryAccess());
            for (Path path : temporaryPlayerFiles) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException e) {
                    TheUnderstory.LOGGER.warn("[VS-05] 検証用プレイヤーファイルを削除できませんでした: {}", path, e);
                }
            }
        }
    }

    private static OriginData origin() {
        return OriginData.of(ORIGIN_OWNER, "検証者", "検証用の浜", "がらくた", "未加工の収め物");
    }

    private static ItemStack unprocessed(Item item, int count) {
        return unprocessed(item, count, "未加工の収め物");
    }

    private static ItemStack unprocessed(Item item, int count, String flavor) {
        ItemStack stack = new ItemStack(item, count);
        stack.set(UnderstoryDataComponents.ORIGIN.get(),
                OriginData.of(ORIGIN_OWNER, "検証者", "検証用の浜", "がらくた", flavor));
        return stack;
    }

    private static java.util.function.Predicate<ItemStack> registeredAs(ItemStack target) {
        java.util.Optional<String> key = com.understory.registry.SalvageRegistryService.registrationKey(target);
        return stack -> key.isPresent() && key.equals(com.understory.registry.SalvageRegistryService.registrationKey(stack));
    }

    private static ItemStack bundle(List<ItemStack> contents) {
        ItemStack bundle = new ItemStack(UnderstoryItems.SALVAGE_POUCH.get());
        bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(contents.stream().map(ItemStack::copy).toList()));
        return bundle;
    }

    private static int count(List<ItemStack> stacks, Item item) {
        return stacks.stream().filter(stack -> stack.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    private static int countDirect(Inventory inventory, Item item) {
        int count = 0;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.is(item)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private static void placeL2(ServerLevel level, BlockPos pos, UUID owner) {
        level.setBlock(pos, UnderstoryBlocks.L2_TRASH_BIN.get().defaultBlockState(), 3);
        if (level.getBlockEntity(pos) instanceof L2TrashBinBlockEntity bin) {
            bin.setOwner(owner, "vs05-owner");
        }
    }

    private static void prepareBinSite(ServerLevel level, BlockPos pos) {
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                level.setBlock(pos.offset(dx, -1, dz), Blocks.COARSE_DIRT.defaultBlockState(), 3);
                for (int dy = 0; dy <= 2; dy++) {
                    level.setBlock(pos.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
    }

    private static void prepareVillagePocket(ServerLevel level, BlockPos anchor) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                for (int dy = 0; dy <= 2; dy++) {
                    level.setBlock(anchor.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
    }

    private static void moveAndContact(ServerPlayer player, BlockPos pos, Method checkInsideBlocks) throws ReflectiveOperationException {
        player.setPos(pos.getX() + 0.5, pos.getY() + 0.1, pos.getZ() + 0.5);
        checkInsideBlocks.invoke(player);
    }

    private static Optional<BlockPos> findStranded(ServerLevel level, BlockPos center, int radius) {
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    BlockPos pos = center.offset(dx, dy, dz);
                    if (level.getBlockState(pos).is(UnderstoryBlocks.STRANDED_ITEMS.get())) {
                        return Optional.of(pos);
                    }
                }
            }
        }
        return Optional.empty();
    }

    private static List<ItemStack> cacheContents(ServerLevel level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof StrandedItemsBlockEntity stranded)) {
            return List.of();
        }
        List<ItemStack> contents = new ArrayList<>();
        for (int slot = 0; slot < stranded.getContainerSize(); slot++) {
            ItemStack stack = stranded.getItem(slot);
            if (!stack.isEmpty()) {
                contents.add(stack.copy());
            }
        }
        return contents;
    }

    private record Snapshot(BlockState state, CompoundTag entityTag) {
    }

    private static Map<BlockPos, Snapshot> snapshotArea(ServerLevel level, BlockPos center, int radius, int minDy, int maxDy) {
        Map<BlockPos, Snapshot> snapshots = new LinkedHashMap<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dy = minDy; dy <= maxDy; dy++) {
                    BlockPos pos = center.offset(dx, dy, dz);
                    snapshots.put(pos, snapshot(level, pos));
                }
            }
        }
        return snapshots;
    }


    private static Snapshot snapshot(ServerLevel level, BlockPos pos) {
        level.getChunkSource().getChunk(pos.getX() >> 4, pos.getZ() >> 4, true);
        var entity = level.getBlockEntity(pos);
        return new Snapshot(level.getBlockState(pos), entity != null ? entity.saveCustomOnly(level.registryAccess()) : null);
    }

    private static void restoreSnapshotsExcept(ServerLevel level, Map<BlockPos, Snapshot> snapshots, Set<BlockPos> skipped) {
        for (Map.Entry<BlockPos, Snapshot> entry : snapshots.entrySet()) {
            if (!skipped.contains(entry.getKey())) {
                restoreSnapshot(level, entry.getKey(), entry.getValue());
            }
        }
    }

    private static void restoreSnapshots(ServerLevel level, Map<BlockPos, Snapshot> snapshots) {
        for (Map.Entry<BlockPos, Snapshot> entry : snapshots.entrySet()) {
            restoreSnapshot(level, entry.getKey(), entry.getValue());
        }
    }

    private static void restoreSnapshot(ServerLevel level, BlockPos pos, Snapshot snapshot) {
        level.setBlock(pos, snapshot.state(), 3);
        var restored = level.getBlockEntity(pos);
        if (restored != null && snapshot.entityTag() != null) {
            restored.loadCustomOnly(snapshot.entityTag(), level.registryAccess());
        }
    }

}
