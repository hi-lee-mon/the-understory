package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.attachment.PlayerMolderState;
import com.understory.crafting.NamingStandMenu;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.menu.SalvageForgeMenu;
import com.understory.menu.UnderstoryMenus;
import com.understory.registry.SalvageRegistryService;
import com.understory.salvage.SalvageObjectData;
import com.understory.transfer.CarryFilter;
import com.understory.transfer.CarrySchema;
import com.understory.transfer.DeathLossCalculator;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** S2-03 自動検証——拾得登録・拾得鍛錬・器成長・白紙の名札。実行：-Dunderstory.vs31verify=true */
public final class Vs31SalvageCraftingVerification {
    private static boolean tickStarted = false;
    private static UUID pullDropId;
    private static boolean pullDropAddAccepted = false;

    private Vs31SalvageCraftingVerification() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs31verify", "false")) || tickStarted) {
            return;
        }
        int tickCount = event.getServer().getTickCount();
        if (tickCount < 45) {
            return;
        }
        // fresh entityは追加直後のtickでentity lookupへ見えない場合がある。
        // 見えるまで検証開始を待ち、準備不足を本体仕様のfailと混ぜない。
        boolean pullDropReady = false;
        ServerLevel country = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (country != null) {
            if (!pullDropAddAccepted) {
                country.getChunk(0, 0);
                country.setChunkForced(0, 0, true);
                ItemEntity drop = new ItemEntity(country, 3.5D, 80.0D, 0.5D,
                        salvageStack(net.minecraft.world.item.Items.PAPER, 1, "vs31/hook_pull"));
                drop.setNoGravity(true);
                drop.setPickUpDelay(6000);
                pullDropAddAccepted = country.addFreshEntity(drop);
                if (pullDropAddAccepted) {
                    pullDropId = drop.getUUID();
                }
            } else {
                pullDropReady = pullDropId != null && country.getEntity(pullDropId) instanceof ItemEntity;
            }
        }
        if (!pullDropReady && tickCount < 150) {
            return;
        }
        if (tickCount < 55) {
            return;
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    private static void runVerification(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("S2-03", VerificationChecker.Style.STATUS_THEN_LABEL_ERROR);
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        UUID playerId = UUID.randomUUID();
        ServerPlayer player = null;
        ServerPlayer otherPlayer = null;
        try {
            player = VerificationPlayers.realPlayer(country, playerId, "VS31A");
            country.addNewPlayer(player);
            otherPlayer = VerificationPlayers.realPlayer(country, UUID.randomUUID(), "VS31B");
            country.addNewPlayer(otherPlayer);
            reset(player);
            reset(otherPlayer);

            verifyRegistryLedger(check, player, otherPlayer);
            verifyDeathReturnCapacityConnection(check, player);
            verifyForgeRecipes(check, server, player);
            verifyNamingStand(check, player);
            verifyPortableContainerGuards(check, player);
            verifyHook(check, country, player);
        } catch (Exception e) {
            check.fail++;
            TheUnderstory.LOGGER.error("[S2-03] 検証で例外: FAIL", e);
        } finally {
            try {
                if (player != null) {
                    player.discard();
                    VerificationWorld.deleteTemporaryPlayerFiles(server, player);
                }
                if (otherPlayer != null) {
                    otherPlayer.discard();
                    VerificationWorld.deleteTemporaryPlayerFiles(server, otherPlayer);
                }
            } catch (Exception e) {
                TheUnderstory.LOGGER.warn("[S2-03] 検証後の復元に失敗", e);
            }
            check.finish("vs31");
        }
    }

    private static void reset(ServerPlayer player) {
        player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), PlayerDiscards.EMPTY);
        player.setData(UnderstoryAttachments.PLAYER_MOLDER.get(), PlayerMolderState.EMPTY);
        player.getInventory().clearContent();
    }

    private static ItemStack salvageStack(Item item, int count, String placementId) {
        ItemStack stack = new ItemStack(item, count);
        stack.set(UnderstoryDataComponents.SALVAGE_OBJECT.get(),
                new SalvageObjectData(placementId, SalvageObjectData.WORLD_UNIQUE, Optional.empty(), Optional.empty()));
        return stack;
    }

    private static void verifyRegistryLedger(VerificationChecker check, ServerPlayer player, ServerPlayer otherPlayer) {
        ItemStack paper = salvageStack(Items.PAPER, 2, "vs31/lost_note");
        ItemStack book = salvageStack(Items.WRITTEN_BOOK, 1, "vs31/read_book");
        check.expect(SalvageRegistryService.registrationKey(paper).isPresent()
                        && SalvageRegistryService.registrationKey(book).isPresent()
                        && !SalvageRegistryService.registrationKey(paper).equals(SalvageRegistryService.registrationKey(book)),
                "紙や書いた本でも配置IDごとの登録キーが分かれる");
        check.expect(SalvageRegistryService.register(player, paper)
                        && SalvageRegistryService.isRegistered(player, paper)
                        && !SalvageRegistryService.isRegistered(player, book),
                "拾得図鑑の登録は本人の個別層へ記録される");
        check.expect(!SalvageRegistryService.isRegistered(otherPlayer, paper),
                "拾得図鑑の登録状態は他人へ混ざらない");
        ItemStack plainMaterial = new ItemStack(UnderstoryItems.MOLDER_PLANK.get());
        check.expect(SalvageRegistryService.register(player, plainMaterial)
                        && SalvageRegistryService.isRegistered(player, plainMaterial),
                "由来未付与の没素材も素材種別ごとに拾得図鑑へ登録できる");
        ItemStack paperPiece = new ItemStack(UnderstoryItems.PAPER_PIECE.get());
        check.expect(SalvageRegistryService.registrationKey(paperPiece)
                        .filter("material:understory:paper_piece"::equals)
                        .isPresent(),
                "紙片も正典どおり没素材として種別登録できる");
        check.expect(SalvageRegistryService.registrationKey(new ItemStack(UnderstoryItems.MOON_DEW.get()))
                        .filter("material:understory:moon_dew"::equals)
                        .isPresent(),
                "月の露も鍛錬へ使う没素材として種別登録できる");
        PlayerDiscards data = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        PlayerDiscards roundTrip = PlayerDiscards.CODEC.encodeStart(NbtOps.INSTANCE, data)
                .result()
                .flatMap(encoded -> PlayerDiscards.CODEC.parse(NbtOps.INSTANCE, encoded).result())
                .orElse(PlayerDiscards.EMPTY);
        check.expect(roundTrip.registeredSalvageKeys().contains("object:vs31/lost_note")
                        && roundTrip.schemaVersion() == PlayerDiscards.CURRENT_SCHEMA_VERSION,
                "登録台帳はschema_versionつきで保存・復元できる");
        PlayerDiscards schema2 = new PlayerDiscards(
                2, false, 0, 0, java.util.Set.of(),
                java.util.List.of(new PlayerDiscards.DiscardRecord("minecraft:cobblestone", 5, 1L, "garbage", "")),
                java.util.Map.of("total_count", 5, "item:minecraft:cobblestone", 5),
                java.util.Set.of(), java.util.Set.of(), PlayerDiscards.InvitationTriggerState.EMPTY);
        PlayerDiscards migrated2 = PlayerDiscards.CODEC.encodeStart(NbtOps.INSTANCE, schema2)
                .result()
                .flatMap(encoded -> PlayerDiscards.CODEC.parse(NbtOps.INSTANCE, encoded).result())
                .orElse(PlayerDiscards.EMPTY);
        check.expect(migrated2.discardStatistics().getOrDefault("item:minecraft:cobblestone", 0) == 5,
                "schema2からの移行では既存投棄統計を二重計上しない");
    }

    private static void verifyDeathReturnCapacityConnection(VerificationChecker check, ServerPlayer player) {
        reset(player);
        ItemStack flint = salvageStack(Items.FLINT, 8, "vs31/flint_cache");
        player.getInventory().setItem(0, flint.copy());
        java.util.function.Predicate<ItemStack> unregistered = stack -> false;
        DeathLossCalculator.Result beforeRegister = DeathLossCalculator.compute(player.getInventory(), unregistered);
        check.expect(beforeRegister.unregisteredCount() == 8 && beforeRegister.lossCount() == 2,
                "未登録の拾得物は死亡喪失25%へ入る");

        ItemStack inInventory = player.getInventory().getItem(0);
        check.expect(SalvageRegistryService.register(player, inInventory)
                        && DeathLossCalculator.compute(player.getInventory(), stack -> SalvageRegistryService.isRegistered(player, stack)).lossCount() == 0,
                "検証用コンポーネントなしで登録済み拾得物は死亡喪失から外れる");

        SimpleContainer returnInventory = new SimpleContainer(1);
        ItemStack returnStack = salvageStack(Items.FLINT, 8, "vs31/return_flint");
        returnInventory.setItem(0, returnStack.copy());
        CarryFilter.ReturnFilterResult unregisteredReturn = CarryFilter.applyReturnFilter(returnInventory, stack -> false);
        check.expect(unregisteredReturn.leftovers().size() == 1
                        && unregisteredReturn.leftovers().getFirst().getCount() == 8
                        && returnInventory.getItem(0).isEmpty(),
                "未登録・未加工の拾得物は復路で束ごと残る");
        SimpleContainer registeredInventory = new SimpleContainer(1);
        registeredInventory.setItem(0, returnStack.copy());
        SalvageRegistryService.register(player, returnStack);
        CarryFilter.ReturnFilterResult registeredReturn = CarryFilter.applyReturnFilter(registeredInventory,
                stack -> SalvageRegistryService.isRegistered(player, stack));
        check.expect(registeredReturn.leftovers().isEmpty()
                        && registeredInventory.getItem(0).getCount() == 8,
                "登録済み拾得物は復路フィルタを通る");

        ItemStack slotPaper = salvageStack(Items.PAPER, 1, "vs31/slot_paper");
        ItemStack slotFlint = salvageStack(Items.FLINT, 1, "vs31/slot_flint");
        SalvageRegistryService.register(player, slotPaper);
        ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
        shulker.set(DataComponents.CONTAINER, net.minecraft.world.item.component.ItemContainerContents.fromItems(
                java.util.Arrays.asList(slotPaper.copy(), ItemStack.EMPTY, new ItemStack(Items.IRON_SWORD), slotFlint.copy())));
        SimpleContainer shulkerInventory = new SimpleContainer(1);
        shulkerInventory.setItem(0, shulker);
        CarryFilter.applyReturnFilter(shulkerInventory, stack -> SalvageRegistryService.isRegistered(player, stack));
        List<ItemStack> filteredSlots = shulkerInventory.getItem(0).get(DataComponents.CONTAINER).stream().toList();
        check.expect(filteredSlots.size() >= 3
                        && filteredSlots.get(0).is(Items.PAPER)
                        && filteredSlots.get(1).isEmpty()
                        && filteredSlots.get(2).is(Items.IRON_SWORD)
                        && filteredSlots.stream().noneMatch(stack -> stack.is(Items.FLINT)),
                "復路フィルタは器の空スロット位置を保ったまま未登録品だけを抜く");

        ItemStack paper = salvageStack(Items.PAPER, 8, "vs31/capacity_paper");
        ItemStack pouch = new ItemStack(UnderstoryItems.SALVAGE_POUCH.get());
        pouch.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(paper.copy())));
        check.expect(!CarrySchema.fitsPortableContainerCapacity(pouch, stack -> false),
                "容量6の器へ未登録の紙8個は入らない");
        SalvageRegistryService.register(player, paper);
        check.expect(CarrySchema.fitsPortableContainerCapacity(pouch, stack -> SalvageRegistryService.isRegistered(player, stack)),
                "登録済みなら器容量を消費せず収まる");
        ItemStack inherentPouch = new ItemStack(UnderstoryItems.SALVAGE_POUCH.get());
        inherentPouch.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(new ItemStack(UnderstoryItems.MOLDER_PLANK.get(), 7))));
        check.expect(!CarrySchema.fitsPortableContainerCapacity(inherentPouch, stack -> false),
                "由来未付与の没素材も未登録なら器容量へ計上される");

        ItemStack looseFlint = salvageStack(Items.FLINT, 2, "vs31/death_pouch_flint");
        ItemStack deathPouch = pouch.copy();
        deathPouch.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(paper.copy(), looseFlint.copy())));
        player.getInventory().clearContent();
        player.getInventory().setItem(0, deathPouch);
        DeathLossCalculator.Result pouchDeath = DeathLossCalculator.compute(player.getInventory(),
                stack -> SalvageRegistryService.isRegistered(player, stack));
        ItemStack retainedPouch = pouchDeath.retainedSlots().get(0);
        check.expect(pouchDeath.lostItems().stream().filter(stack -> stack.is(Items.FLINT)).mapToInt(ItemStack::getCount).sum() == 2
                        && CarrySchema.containedItems(retainedPouch).stream().filter(stack -> stack.is(Items.PAPER)).mapToInt(ItemStack::getCount).sum() == 8
                        && CarrySchema.containedItems(retainedPouch).stream().noneMatch(stack -> stack.is(Items.FLINT)),
                "死亡では器の中の未登録品だけを失い登録済み品は器へ残る");

        player.getInventory().clearContent();
        player.getInventory().setItem(0, pouch.copy());
        com.understory.molder.MolderEconomyService.setDegree(player, 5);
        int contaminated = com.understory.molder.MolderEconomyService.contaminatePortableItems(player);
        check.expect(contaminated == 0,
                "没腐化対象も同じ登録台帳を見て登録済み品を汚さない");
    }

    private static void verifyForgeRecipes(VerificationChecker check, MinecraftServer server, ServerPlayer player) {
        List<RecipeHolder<com.understory.crafting.SalvageForgeRecipe>> smithing = server.getRecipeManager().getAllRecipesFor(com.understory.crafting.UnderstoryRecipes.SALVAGE_SMITHING_TYPE.get());
        check.expect(smithing.stream().anyMatch(recipe -> recipe.id().equals(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "scavenger_hook")))
                        && smithing.stream().anyMatch(recipe -> recipe.id().equals(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "full_moon_crystal")))
                        && smithing.stream().anyMatch(recipe -> recipe.id().equals(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "salvage_pouch_large"))),
                "鉤・満ちた月の結晶・携行品拡張のsmithingレシピが読み込める");

        RecipeHolder<com.understory.crafting.SalvageForgeRecipe> hookRecipe = smithing.stream()
                .filter(recipe -> recipe.id().equals(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "scavenger_hook")))
                .findFirst().orElseThrow();
        SmithingRecipeInput hookInput = new SmithingRecipeInput(
                new ItemStack(UnderstoryItems.MOLDER_PLANK.get()),
                new ItemStack(UnderstoryItems.WORN_FARM_TOOL.get()),
                new ItemStack(UnderstoryItems.MOLDER_PLANK.get()));
        ItemStack hook = hookRecipe.value().assemble(hookInput, server.registryAccess());
        check.expect(hookRecipe.value().matches(hookInput, server.overworld())
                        && hook.is(UnderstoryItems.SCAVENGER_HOOK.get())
                        && hook.getMaxDamage() == 131,
                "拾い人の鉤は序章〜第1章の没素材から鍛錬でき耐久131を持つ");
        RecipeHolder<com.understory.crafting.SalvageForgeRecipe> crystalRecipe = smithing.stream()
                .filter(recipe -> recipe.id().equals(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "full_moon_crystal")))
                .findFirst().orElseThrow();
        ItemStack crystalFromShard = crystalRecipe.value().assemble(new SmithingRecipeInput(
                new ItemStack(UnderstoryItems.MOLDER_PLANK.get()),
                new ItemStack(UnderstoryItems.MOON_CRYSTAL_SHARD.get()),
                new ItemStack(UnderstoryItems.MOON_DEW.get())), server.registryAccess());
        RecipeHolder<com.understory.crafting.SalvageForgeRecipe> fragmentRecipe = smithing.stream()
                .filter(recipe -> recipe.id().equals(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "full_moon_crystal_from_fragment")))
                .findFirst().orElseThrow();
        ItemStack crystalFromFragment = fragmentRecipe.value().assemble(new SmithingRecipeInput(
                new ItemStack(UnderstoryItems.MOLDER_PLANK.get()),
                new ItemStack(UnderstoryItems.MOON_FRAGMENT.get()),
                new ItemStack(UnderstoryItems.MOON_DEW.get())), server.registryAccess());
        SmithingRecipeInput shardInput = new SmithingRecipeInput(
                new ItemStack(UnderstoryItems.MOLDER_PLANK.get()),
                new ItemStack(UnderstoryItems.MOON_CRYSTAL_SHARD.get()),
                new ItemStack(UnderstoryItems.MOON_DEW.get()));
        SmithingRecipeInput fragmentInput = new SmithingRecipeInput(
                new ItemStack(UnderstoryItems.MOLDER_PLANK.get()),
                new ItemStack(UnderstoryItems.MOON_FRAGMENT.get()),
                new ItemStack(UnderstoryItems.MOON_DEW.get()));
        check.expect(crystalRecipe.value().matches(shardInput, server.overworld())
                        && fragmentRecipe.value().matches(fragmentInput, server.overworld())
                        && crystalFromShard.is(UnderstoryItems.FULL_MOON_CRYSTAL.get())
                        && crystalFromFragment.is(UnderstoryItems.FULL_MOON_CRYSTAL.get()),
                "欠けた月の結晶と月の欠片のどちらからも満ちた月の結晶へ鍛錬できる");

        ItemStack objectFarmTool = salvageStack(UnderstoryItems.WORN_FARM_TOOL.get(), 1, "vs31/hook_material");
        objectFarmTool.set(UnderstoryDataComponents.ORIGIN_DELIVERY_STATE.get(), "held_for_return");
        SalvageForgeMenu forgeMenu = new SalvageForgeMenu(2, player.getInventory());
        forgeMenu.getSlot(0).set(new ItemStack(UnderstoryItems.MOLDER_PLANK.get()));
        forgeMenu.getSlot(1).set(objectFarmTool);
        forgeMenu.getSlot(2).set(new ItemStack(UnderstoryItems.MOLDER_PLANK.get()));
        forgeMenu.createResult();
        ItemStack forged = forgeMenu.getSlot(3).getItem();
        check.expect(forged.is(UnderstoryItems.SCAVENGER_HOOK.get())
                        && !forged.has(UnderstoryDataComponents.SALVAGE_OBJECT.get())
                        && !forged.has(UnderstoryDataComponents.ORIGIN.get())
                        && !forged.has(UnderstoryDataComponents.ORIGIN_DELIVERY_STATE.get()),
                "鍛錬成果物は原材料の拾得身分を引きずらず加工品になる");

        RecipeHolder<com.understory.crafting.SalvageForgeRecipe> pouchRecipe = smithing.stream()
                .filter(recipe -> recipe.id().equals(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "salvage_pouch_expanded")))
                .findFirst().orElseThrow();
        ItemStack contents = salvageStack(Items.PAPER, 2, "vs31/pouch_content");
        ItemStack basePouch = new ItemStack(UnderstoryItems.SALVAGE_POUCH.get());
        basePouch.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(contents)));
        SmithingRecipeInput pouchInput = new SmithingRecipeInput(
                new ItemStack(UnderstoryItems.MOLDER_PLANK.get()),
                basePouch,
                new ItemStack(UnderstoryItems.MOLDER_PLANK.get()));
        ItemStack expanded = pouchRecipe.value().assemble(pouchInput, server.registryAccess());
        boolean preserved = pouchRecipe.value().matches(pouchInput, server.overworld())
                && expanded.is(UnderstoryItems.SALVAGE_POUCH_EXPANDED.get())
                && CarrySchema.containedItems(expanded).stream().anyMatch(stack -> stack.is(Items.PAPER) && stack.getCount() == 2);
        check.expect(preserved, "携行品の拡張は入れ子の中身を失わない");
        SalvageForgeMenu vanillaMenu = new SalvageForgeMenu(3, player.getInventory());
        vanillaMenu.getSlot(0).set(new ItemStack(net.minecraft.world.item.Items.NETHERITE_UPGRADE_SMITHING_TEMPLATE));
        vanillaMenu.getSlot(1).set(new ItemStack(net.minecraft.world.item.Items.DIAMOND_CHESTPLATE));
        vanillaMenu.getSlot(2).set(new ItemStack(net.minecraft.world.item.Items.NETHERITE_INGOT));
        vanillaMenu.createResult();
        check.expect(vanillaMenu.getSlot(3).getItem().isEmpty(),
                "拾得鍛錬台はvanilla鍛錬レシピへ流用できない");
        net.minecraft.world.inventory.SmithingMenu vanillaSmithing = new net.minecraft.world.inventory.SmithingMenu(4, player.getInventory());
        vanillaSmithing.getSlot(0).set(new ItemStack(UnderstoryItems.MOLDER_PLANK.get()));
        vanillaSmithing.getSlot(1).set(new ItemStack(UnderstoryItems.WORN_FARM_TOOL.get()));
        vanillaSmithing.getSlot(2).set(new ItemStack(UnderstoryItems.MOLDER_PLANK.get()));
        vanillaSmithing.createResult();
        check.expect(vanillaSmithing.getSlot(3).getItem().isEmpty(),
                "拾得鍛錬レシピはvanilla鍛錬台では使えない");
        check.expect(CarrySchema.portableContainerCapacity(new ItemStack(UnderstoryItems.SALVAGE_POUCH.get())) == 6
                        && CarrySchema.portableContainerCapacity(expanded) == 12
                        && CarrySchema.portableContainerCapacity(new ItemStack(UnderstoryItems.SALVAGE_POUCH_LARGE.get())) == 20,
                "器の容量が6→12→20へ成長する");

        SalvageForgeMenu menu = new SalvageForgeMenu(1, player.getInventory());
        check.expect(menu.getType() == UnderstoryMenus.SALVAGE_FORGE.get(),
                "拾得鍛錬台はカスタムmenu typeで開きvanilla鍛錬台判定へ依存しない");
        SalvageForgeMenu quickMoveMenu = new SalvageForgeMenu(5, player.getInventory());
        ItemStack quickMovePlank = new ItemStack(UnderstoryItems.MOLDER_PLANK.get());
        check.expect(quickMoveMenu.getSlotToQuickMoveTo(quickMovePlank) == 0,
                "鍛錬台のshift-clickは空いたtemplate欄へ同じ没素材を入れる");
        quickMoveMenu.getSlot(0).set(quickMovePlank.copy());
        check.expect(quickMoveMenu.getSlotToQuickMoveTo(quickMovePlank) == 2,
                "template欄が埋まっている同素材はshift-clickでaddition欄へ入る");
    }

    private static void verifyNamingStand(VerificationChecker check, ServerPlayer player) {
        reset(player);
        NamingStandMenu menu = new NamingStandMenu(1, player.getInventory());
        ItemStack material = new ItemStack(UnderstoryItems.MOLDER_PLANK.get(), 2);
        menu.getSlot(0).set(material);
        menu.getSlot(1).set(new ItemStack(UnderstoryItems.BLANK_NAME_TAG.get(), 1));
        check.expect(menu.setItemName("寄り木の片")
                        && menu.getSlot(2).hasItem(),
                "命名台は材料と白紙の名札が揃った時だけ入力名を受け付ける");
        check.expect(menu.getType() == com.understory.menu.UnderstoryMenus.NAMING_STAND.get(),
                "命名台は命名台専用のmenu typeで開く");
        net.minecraft.world.level.block.state.BlockState namingStandState =
                com.understory.block.UnderstoryBlocks.NAMING_STAND.get().defaultBlockState();
        double namingStandCollisionHeight = namingStandState
                .getCollisionShape(player.level(), net.minecraft.core.BlockPos.ZERO)
                .max(net.minecraft.core.Direction.Axis.Y);
        double namingStandOutlineHeight = namingStandState
                .getShape(player.level(), net.minecraft.core.BlockPos.ZERO)
                .max(net.minecraft.core.Direction.Axis.Y);
        check.expect(namingStandCollisionHeight > 0.30D && namingStandCollisionHeight < 0.50D
                        && namingStandOutlineHeight > namingStandCollisionHeight,
                "名付けの台は当たりが低い祭壇で、頁・名札まで触れる選択形を持つ");
        ItemStack result = menu.getSlot(2).getItem();
        check.expect(result.is(UnderstoryItems.MOLDER_PLANK.get())
                        && result.has(DataComponents.CUSTOM_NAME)
                        && Boolean.TRUE.equals(result.get(UnderstoryDataComponents.NAMED_SALVAGE.get())),
                "白紙の名札1枚と材料1個で命名済みコンポーネントつきの成果物ができる");
        if (!result.isEmpty()) {
            menu.getSlot(2).onTake(player, result.copy());
        }
        check.expect(menu.getSlot(0).getItem().getCount() == 1
                        && menu.getSlot(1).getItem().isEmpty()
                        && SalvageRegistryService.isRegistered(player, result),
                "命名は名札と材料を1個ずつ消費し命名品を拾得図鑑へ自動登録する");
        NamingStandMenu treasureMenu = new NamingStandMenu(2, player.getInventory());
        treasureMenu.getSlot(0).set(salvageStack(Items.PAPER, 1, "vs31/not_material_treasure"));
        treasureMenu.getSlot(1).set(new ItemStack(UnderstoryItems.BLANK_NAME_TAG.get(), 1));
        treasureMenu.setItemName("よめない頁");
        check.expect(treasureMenu.getSlot(2).getItem().isEmpty(),
                "名付けの台は由来物・宝物ではなく没素材だけを受け付ける");
        check.expect(com.understory.crafting.NamingCandidates.forMaterial(new ItemStack(UnderstoryItems.MOLDER_PLANK.get()))
                        .equals(java.util.List.of("まわらぬ", "かみあわず", "はぐるまのみ", "のこりば")),
                "名付け候補は板材・鉄材・歯車へ正典の歯車/機構系4件を使う");
        check.expect(com.understory.crafting.NamingCandidates.forMaterial(new ItemStack(UnderstoryItems.PAPER_PIECE.get()))
                        .equals(java.util.List.of("あてなし", "よまれぬ", "とどきがけ", "ぬれたあて")),
                "名付け候補は紙片へ正典の手紙系4件を使う");
        check.expect(com.understory.crafting.NamingCandidates.forMaterial(new ItemStack(UnderstoryItems.MOON_DEW.get()))
                        .equals(java.util.List.of("よどみのこ", "つゆぬし", "もえのこり", "まちぼけ")),
                "名付け候補は月の露へ正典の採集系4件を使う");
        check.expect(serverRecipeExists(player, "blank_name_tag"),
                "紙片3個から白紙の名札を作るレシピがある");
    }

    private static boolean serverRecipeExists(ServerPlayer player, String path) {
        return player.server.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING).stream()
                .anyMatch(recipe -> recipe.id().equals(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, path)));
    }

    private static void verifyPortableContainerGuards(VerificationChecker check, ServerPlayer player) {
        ItemStack basket = new ItemStack(UnderstoryItems.PICKING_BASKET.get());
        check.expect(!com.understory.transfer.CarryInteractionGuard.shouldBlockPortableContainerInsertion(
                        new ItemStack(UnderstoryItems.MOLDER_PLANK.get()), basket, net.minecraft.world.inventory.ClickAction.SECONDARY)
                        && com.understory.transfer.CarryInteractionGuard.shouldBlockPortableContainerInsertion(
                        new ItemStack(Items.COBBLESTONE), basket, net.minecraft.world.inventory.ClickAction.SECONDARY),
                "摘み籠は由来未付与の没素材を拾得物として受け付け通常品は入れない");

        SalvageRegistryService.register(player, new ItemStack(UnderstoryItems.MOLDER_PLANK.get()));
        ItemStack capacityBasket = new ItemStack(UnderstoryItems.PICKING_BASKET.get());
        capacityBasket.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(
                new ItemStack(UnderstoryItems.MOLDER_IRON.get(), 4),
                new ItemStack(UnderstoryItems.MOLDER_PLANK.get(), 1))));
        check.expect(com.understory.transfer.CarryInteractionGuard.shouldBlockPortableContainerInsertion(
                        player, new ItemStack(UnderstoryItems.MOLDER_IRON.get()), capacityBasket, net.minecraft.world.inventory.ClickAction.SECONDARY)
                        && !com.understory.transfer.CarryInteractionGuard.shouldBlockPortableContainerInsertion(
                        player, new ItemStack(UnderstoryItems.MOLDER_PLANK.get()), capacityBasket, net.minecraft.world.inventory.ClickAction.SECONDARY),
                "摘み籠の容量も未登録品だけへ効き登録済み品は数えない");

        java.util.function.Predicate<ItemStack> previous = com.understory.item.PortableContainerRegistrationAccess.registered();
        com.understory.item.PortableContainerRegistrationAccess.install(stack -> SalvageRegistryService.isRegistered(player, stack));
        try {
            List<net.minecraft.network.chat.Component> tooltip = new java.util.ArrayList<>();
            capacityBasket.getItem().appendHoverText(capacityBasket, net.minecraft.world.item.Item.TooltipContext.EMPTY,
                    tooltip, net.minecraft.world.item.TooltipFlag.NORMAL);
            check.expect(tooltip.stream().anyMatch(line -> "拾得容量 4/4".equals(line.getString())),
                    "摘み籠の容量表示も登録済み品を外して数える");
        } finally {
            com.understory.item.PortableContainerRegistrationAccess.install(previous);
        }
    }

    private static void verifyHook(VerificationChecker check, ServerLevel country, ServerPlayer player) {
        ItemStack hook = new ItemStack(UnderstoryItems.SCAVENGER_HOOK.get());
        double damageBonus = hook.getAttributeModifiers().modifiers().stream()
                .filter(entry -> entry.attribute().is(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE))
                .mapToDouble(entry -> entry.modifier().amount()).sum();
        double speedBonus = hook.getAttributeModifiers().modifiers().stream()
                .filter(entry -> entry.attribute().is(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED))
                .mapToDouble(entry -> entry.modifier().amount()).sum();
        check.expect(damageBonus == 4.5D && speedBonus == -2.4D,
                "鉤は攻撃5.5・速度1.6になる属性補正を持つ");

        country.getChunk(0, 0);
        player.moveTo(0.5D, 80.0D, 0.5D, 0.0F, -90.0F);
        player.getInventory().clearContent();
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, hook.copy());
        ItemEntity drop = pullDropId != null && country.getEntity(pullDropId) instanceof ItemEntity entity ? entity : null;
        if (drop == null) {
            check.expect(false, "空振り使用では近くの拾得物・落ちた物を手元へ引く prepared_drop_missing");
        } else {
            drop.setPos(3.5D, 80.0D, 0.5D);
            drop.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            net.minecraft.world.phys.HitResult probeHit = player.pick(14.0D, 0.0F, false);
            int nearbyDrops = country.getEntities(player, player.getBoundingBox().inflate(7.0D),
                    entity -> entity instanceof ItemEntity).size();
            check.expect(probeHit.getType() == net.minecraft.world.phys.HitResult.Type.MISS && nearbyDrops == 1,
                    "鉤の回収補助は空振り時に近くの落ちた物を見つける");
            player.getItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND).use(country, player, net.minecraft.world.InteractionHand.MAIN_HAND);
            ItemStack usedHook = player.getItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND);
            check.expect(usedHook.getDamageValue() == 1,
                    "拾い人の鉤の回収補助は耐久1を消費する");
            check.expect(UnderstoryItems.SCAVENGER_HOOK.get().hurtEnemy(usedHook, player, player)
                            && player.getCooldowns().isOnCooldown(UnderstoryItems.SCAVENGER_HOOK.get()),
                    "拾い人の鉤は打撃武器として扱われ成功使用後に短い再使用間隔を持つ");
            UnderstoryItems.SCAVENGER_HOOK.get().postHurtEnemy(usedHook, player, player);
            check.expect(usedHook.getDamageValue() == 2,
                    "拾い人の鉤の打撃は耐久1を消費する");
            check.expect(drop.getDeltaMovement().x < 0.0D
                            && drop.getDeltaMovement().length() <= 0.250001D,
                    "空振り使用では近くの拾得物・落ちた物を手元へ速すぎず引く velocity=" + drop.getDeltaMovement());
            drop.discard();
        }
        country.setChunkForced(0, 0, false);
    }
}
