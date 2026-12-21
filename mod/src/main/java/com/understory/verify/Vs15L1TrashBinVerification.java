package com.understory.verify;

import com.mojang.authlib.GameProfile;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.block.UnderstoryBlocks;
import com.understory.discard.DiscardSiteService;
import com.understory.item.UnderstoryItems;
import com.understory.trashbin.InvitationTriggerEvent;
import com.understory.trashbin.L1TrashBinBlockEntity;
import com.understory.trashbin.L1TrashBinMenu;
import com.understory.trashbin.L1TrashBinService;
import com.understory.world.SharedWorldStateData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * VS-15 自動検証——L1 ゴミ箱の投入・記録・トリガー通知・ポスト受取を確認する。
 * 実行：-Dunderstory.vs15verify=true
 */
public final class Vs15L1TrashBinVerification {
    private static final UUID PLAYER = UUID.fromString("55155515-5515-4515-8515-551555155515");
    private static final UUID SITE_OWNER = UUID.fromString("55165516-5516-4516-8516-551655165516");
    private static final UUID FALLBACK_PLAYER = UUID.fromString("55185518-5518-4518-8518-551855185518");
    private static final ResourceLocation RECIPE_ID = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "l1_trash_bin");
    private static final BlockPos BIN_POS = new BlockPos(5000, 200, 5000);

    private Vs15L1TrashBinVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs15verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        ServerLevel level = server.overworld();
        VerificationChecker check = new VerificationChecker("VS-15", VerificationChecker.Style.LABEL_THEN_STATUS_INFO);
        List<InvitationTriggerEvent.Type> triggerEvents = new ArrayList<>();
        java.util.function.Consumer<InvitationTriggerEvent> triggerListener = triggerEvent -> triggerEvents.add(triggerEvent.type());
        NeoForge.EVENT_BUS.addListener(InvitationTriggerEvent.class, triggerListener);

        SharedWorldStateData shared = DiscardSiteService.sharedData(server);
        CompoundTag sharedBefore = new CompoundTag();
        shared.save(sharedBefore, server.registryAccess());
        BlockState binPosBefore = level.getBlockState(BIN_POS);
        CompoundTag binEntityBefore = level.getBlockEntity(BIN_POS) != null
                ? level.getBlockEntity(BIN_POS).saveCustomOnly(level.registryAccess())
                : null;
        Map<BlockPos, BlockState> siteSnapshot = new LinkedHashMap<>();
        BlockPos sitePreview = null;

        try {
            var player = FakePlayerFactory.get(level, new GameProfile(PLAYER, "vs15_user"));
            PlayerDiscards playerBefore = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
            var sitePlayer = FakePlayerFactory.get(level, new GameProfile(SITE_OWNER, "vs15_site"));
            PlayerDiscards sitePlayerBefore = sitePlayer.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
            var fallbackPlayer = FakePlayerFactory.get(level, new GameProfile(FALLBACK_PLAYER, "vs15_fallback"));
            PlayerDiscards fallbackPlayerBefore = fallbackPlayer.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());

            try {
                verifySchemaMigration(check);
                verifyBinItemPresentation(check);
                verifyRecipe(check, server, level);
                L1TrashBinBlockEntity bin = placeBin(check, level, player);

                verifyGarbageDiscard(check, level, player, triggerEvents);
                verifyOriginDiscard(check, level, player, triggerEvents);
                verifyFallbackTrigger(check, level, player, fallbackPlayer, bin, triggerEvents);
                verifyPostAndMenu(check, level, bin);

                sitePreview = prepareSiteSnapshot(server, level, shared, sharedBefore, siteSnapshot);
                verifyBinDiscardLinksVs12(check, level, sitePlayer, sitePreview);
                verifyDestroyAndRecover(check, level, bin);
            } finally {
                player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), playerBefore);
                sitePlayer.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), sitePlayerBefore);
                fallbackPlayer.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), fallbackPlayerBefore);
            }
        } catch (Exception e) {
            check.fail++;
            TheUnderstory.LOGGER.error("[VS-15] 検証で例外: FAIL", e);
        } finally {
            try {
                if (level.getBlockEntity(BIN_POS) instanceof L1TrashBinBlockEntity bin) {
                    for (int slot = 0; slot < bin.getContainerSize(); slot++) {
                        bin.setItem(slot, ItemStack.EMPTY);
                    }
                }
                level.setBlock(BIN_POS, binPosBefore, 3);
                if (binEntityBefore != null && level.getBlockEntity(BIN_POS) != null) {
                    level.getBlockEntity(BIN_POS).loadCustomOnly(binEntityBefore, level.registryAccess());
                }
                shared.restoreFrom(sharedBefore, server.registryAccess());
                if (sitePreview != null) {
                    ServerLevel country = server.getLevel(com.understory.worldgen.UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
                    if (country != null) {
                        for (Map.Entry<BlockPos, BlockState> entry : siteSnapshot.entrySet()) {
                            country.setBlock(entry.getKey(), entry.getValue(), 3);
                        }
                    }
                }
            } catch (Exception e) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-15] 検証状態の復元で例外: FAIL", e);
            }
            NeoForge.EVENT_BUS.unregister(triggerListener);
        }

        TheUnderstory.LOGGER.info("[VS-15] verification end: pass={} fail={}", check.pass, check.fail);
        if (Boolean.parseBoolean(System.getProperty("understory.vs15halt", "true"))) {
            VerificationChecker.haltServerIfGloballyEnabled(server);
        }
    }

    private static void verifySchemaMigration(VerificationChecker check) {
        PlayerDiscards legacy = new PlayerDiscards(
                1,
                false,
                0,
                0,
                java.util.Set.of(),
                List.of(new PlayerDiscards.DiscardRecord("minecraft:cobblestone", 5, 1L, "garbage", "")),
                Map.of("total_count", 5),
                java.util.Set.of(),
                java.util.Set.of(),
                PlayerDiscards.InvitationTriggerState.EMPTY);
        PlayerDiscards migrated = PlayerDiscards.CODEC.encodeStart(NbtOps.INSTANCE, legacy)
                .result()
                .flatMap(encoded -> PlayerDiscards.CODEC.parse(NbtOps.INSTANCE, encoded).result())
                .orElse(PlayerDiscards.EMPTY);
        check.expect(migrated.schemaVersion() == PlayerDiscards.CURRENT_SCHEMA_VERSION
                        && migrated.discardStatistics().getOrDefault("item:minecraft:cobblestone", 0) == 5
                        && migrated.discardStatistics().getOrDefault("total_count", 0) == 5,
                "schema_version 1の投棄履歴は種類×量統計を補ってversion 2へ移行される");
    }

    private static void verifyRecipe(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        boolean registered = server.getRecipeManager().byKey(RECIPE_ID).isPresent()
                && server.getRecipeManager().byKey(RECIPE_ID).orElseThrow().value()
                        .getResultItem(server.registryAccess())
                        .is(UnderstoryItems.L1_TRASH_BIN_ITEM.get());
        check.expect(registered, "L1ゴミ箱のレシピが登録され結果がゴミ箱");

        List<ItemStack> input = List.of(
                new ItemStack(Items.OAK_PLANKS), new ItemStack(Items.OAK_PLANKS), new ItemStack(Items.OAK_PLANKS),
                new ItemStack(Items.OAK_PLANKS), new ItemStack(Items.OAK_PLANKS), new ItemStack(Items.OAK_PLANKS),
                new ItemStack(Items.OAK_PLANKS), ItemStack.EMPTY, new ItemStack(Items.OAK_PLANKS));
        boolean craftable = server.getRecipeManager()
                .getRecipeFor(RecipeType.CRAFTING, CraftingInput.of(3, 3, input), level)
                .map(holder -> holder.id().equals(RECIPE_ID))
                .orElse(false);
        check.expect(craftable, "板材8個の専用配置でクラフト可能");
    }

    private static L1TrashBinBlockEntity placeBin(VerificationChecker check, ServerLevel level, net.minecraft.server.level.ServerPlayer player) {
        level.setBlock(BIN_POS, UnderstoryBlocks.L1_TRASH_BIN.get().defaultBlockState(), 3);
        UnderstoryBlocks.L1_TRASH_BIN.get().setPlacedBy(level, BIN_POS, level.getBlockState(BIN_POS), player, new ItemStack(UnderstoryItems.L1_TRASH_BIN_ITEM.get()));
        boolean placed = level.getBlockEntity(BIN_POS) instanceof L1TrashBinBlockEntity bin
                && bin.ownerUuid().orElseThrow().equals(PLAYER)
                && "vs15_user".equals(bin.ownerName());
        check.expect(placed, "L1ゴミ箱を設置でき設置者が所有者として保持される");
        return (L1TrashBinBlockEntity) level.getBlockEntity(BIN_POS);
    }

    private static void verifyGarbageDiscard(
            VerificationChecker check,
            ServerLevel level,
            net.minecraft.server.level.ServerPlayer player,
            List<InvitationTriggerEvent.Type> triggerEvents) {
        ItemStack held = new ItemStack(Items.PAPER, 5);
        useBin(level, player, held);
        PlayerDiscards data = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        boolean garbage = held.isEmpty()
                && data.discardStatistics().getOrDefault("item:minecraft:paper", 0) == 5
                && data.discardStatistics().getOrDefault("total_count", 0) == 5
                && data.discardHistory().size() == 1
                && "garbage".equals(data.discardHistory().getFirst().originType())
                && data.discardHistory().getFirst().chapterAffinity().isEmpty()
                && triggerEvents.isEmpty();
        check.expect(garbage, "ガラクタ投入は種類×量の統計へ章アフィニティなしで記録され現実側から消える");
    }

    private static void verifyOriginDiscard(
            VerificationChecker check,
            ServerLevel level,
            net.minecraft.server.level.ServerPlayer player,
            List<InvitationTriggerEvent.Type> triggerEvents) {
        ItemStack namedPaper = new ItemStack(Items.PAPER, 1);
        namedPaper.set(DataComponents.CUSTOM_NAME, Component.literal("検証用の名付き紙"));
        useBin(level, player, namedPaper);
        PlayerDiscards data = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        boolean origin = namedPaper.isEmpty()
                && data.discardHistory().size() == 2
                && "origin_object".equals(data.discardHistory().get(1).originType())
                && "chapter02_unread_harbor".equals(data.discardHistory().get(1).chapterAffinity())
                && data.invitationTriggers().primaryTriggered()
                && triggerEvents.contains(InvitationTriggerEvent.Type.PRIMARY_ORIGIN_OBJECT);
        check.expect(origin, "由来物初投入が個別記憶へ記録され招待状の主条件通知が発火");
    }

    private static void verifyFallbackTrigger(
            VerificationChecker check,
            ServerLevel level,
            net.minecraft.server.level.ServerPlayer primaryPlayer,
            net.minecraft.server.level.ServerPlayer fallbackPlayer,
            L1TrashBinBlockEntity bin,
            List<InvitationTriggerEvent.Type> triggerEvents) {
        useBin(level, primaryPlayer, new ItemStack(Items.DIRT, 60));
        PlayerDiscards primaryAfterThreshold = primaryPlayer.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        boolean primarySuppressesFallback = primaryAfterThreshold.discardStatistics().getOrDefault("total_count", 0) == 66
                && primaryAfterThreshold.invitationTriggers().primaryTriggered()
                && !primaryAfterThreshold.invitationTriggers().fallbackPending()
                && !primaryAfterThreshold.invitationTriggers().fallbackTriggered();
        check.expect(primarySuppressesFallback,
                "主条件発火済みなら累積64個超過でもフォールバックは発火しない");

        boolean postAccess = L1TrashBinService.canOpenPost(primaryPlayer, bin)
                && !L1TrashBinService.canOpenPost(fallbackPlayer, bin);
        check.expect(postAccess, "ポスト欄は設置者だけが開け他人の開封を拒否できる");

        useBin(level, fallbackPlayer, new ItemStack(Items.DIRT, 65));
        PlayerDiscards beforeOpen = fallbackPlayer.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        boolean pending = beforeOpen.discardStatistics().getOrDefault("total_count", 0) == 65
                && beforeOpen.invitationTriggers().fallbackPending()
                && !beforeOpen.invitationTriggers().fallbackTriggered()
                && !triggerEvents.contains(InvitationTriggerEvent.Type.FALLBACK_ACCUMULATED_COUNT);
        check.expect(pending, "主条件未発火で累積64個超過時点では次回開封待ちになる");

        bin.setOwner(fallbackPlayer.getUUID(), fallbackPlayer.getGameProfile().getName());
        L1TrashBinService.onOpened(fallbackPlayer, bin);
        PlayerDiscards afterOpen = fallbackPlayer.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        boolean opened = afterOpen.invitationTriggers().fallbackTriggered()
                && !afterOpen.invitationTriggers().fallbackPending()
                && triggerEvents.contains(InvitationTriggerEvent.Type.FALLBACK_ACCUMULATED_COUNT);
        check.expect(opened, "累積64個超過後の次回開封でフォールバック通知が発火");

        int eventCountBefore = (int) triggerEvents.stream()
                .filter(type -> type == InvitationTriggerEvent.Type.FALLBACK_ACCUMULATED_COUNT)
                .count();
        L1TrashBinService.onOpened(fallbackPlayer, bin);
        int eventCountAfter = (int) triggerEvents.stream()
                .filter(type -> type == InvitationTriggerEvent.Type.FALLBACK_ACCUMULATED_COUNT)
                .count();
        check.expect(eventCountBefore == 1 && eventCountAfter == 1,
                "フォールバック通知は一度だけ発火する");

        int primaryEventsBefore = (int) triggerEvents.stream()
                .filter(type -> type == InvitationTriggerEvent.Type.PRIMARY_ORIGIN_OBJECT)
                .count();
        ItemStack namedPaper = new ItemStack(Items.PAPER, 1);
        namedPaper.set(DataComponents.CUSTOM_NAME, Component.literal("検証用の遅れた名付き紙"));
        useBin(level, fallbackPlayer, namedPaper);
        int primaryEventsAfter = (int) triggerEvents.stream()
                .filter(type -> type == InvitationTriggerEvent.Type.PRIMARY_ORIGIN_OBJECT)
                .count();
        check.expect(primaryEventsBefore == primaryEventsAfter,
                "フォールバック発火後の由来物投入で招待状が二重発火しない");
        bin.setOwner(primaryPlayer.getUUID(), primaryPlayer.getGameProfile().getName());
    }

    private static void verifyPostAndMenu(VerificationChecker check, ServerLevel level, L1TrashBinBlockEntity bin) {
        // VS-02 結線後はトリガー検証中に招待状が届く。ここでは VS-15 本来のポスト欄機構だけを隔離して確認する。
        for (int slot = 0; slot < bin.getContainerSize(); slot++) {
            bin.setItem(slot, ItemStack.EMPTY);
        }
        int deposited = L1TrashBinService.depositPostItem(bin, new ItemStack(Items.PAPER, 3));
        check.expect(deposited == 3 && bin.postItemCount() == 3,
                "返礼アイテムをポスト欄へ出現させられる");

        CompoundTag saved = bin.saveCustomOnly(level.registryAccess());
        L1TrashBinBlockEntity restored = new L1TrashBinBlockEntity(BIN_POS, bin.getBlockState());
        restored.loadCustomOnly(saved, level.registryAccess());
        check.expect(restored.postItemCount() == 3
                        && restored.ownerUuid().equals(bin.ownerUuid())
                        && restored.ownerName().equals(bin.ownerName()),
                "ポスト欄の届きものと所有者がセーブ/ロードで保持される");

        var menuPlayer = FakePlayerFactory.get(level, new GameProfile(UUID.fromString("55175517-5517-4517-8517-551755175517"), "vs15_menu"));
        menuPlayer.getInventory().setItem(9, new ItemStack(Items.PAPER, 2));
        L1TrashBinMenu menu = new L1TrashBinMenu(0, menuPlayer.getInventory(), bin);
        boolean takeOnly = !menu.slots.getFirst().mayPlace(new ItemStack(Items.DIRT))
                && menu.slots.getFirst().mayPickup(menuPlayer);
        check.expect(takeOnly, "ポスト欄は開封して受け取れるが保管庫へ追加入力できない");

        ItemStack reverseMove = menu.quickMoveStack(menuPlayer, 18);
        boolean noReverseShiftInsert = reverseMove.isEmpty()
                && menuPlayer.getInventory().getItem(9).getCount() == 2
                && bin.postItemCount() == 3;
        check.expect(noReverseShiftInsert, "シフト移動でもプレイヤー欄からポスト欄へ同種アイテムを混入させない");

        boolean noAutomationExtraction = !bin.canTakeItem(new net.minecraft.world.SimpleContainer(1), 0, bin.getItem(0));
        check.expect(noAutomationExtraction, "ポスト欄の届きものをホッパー等の自動搬出から保護する");

        ItemStack extracted = menu.quickMoveStack(menuPlayer, 0);
        boolean quickTake = extracted.getCount() == 3
                && bin.postItemCount() == 0
                && menuPlayer.getInventory().getItem(9).getCount() == 5;
        check.expect(quickTake, "ポスト欄の返礼をシフト移動で受け取れる");

        L1TrashBinService.depositPostItem(bin, new ItemStack(Items.STICK, 2));
        L1TrashBinService.PostTransferResult transfer = L1TrashBinService.transferPostContentsToCountry(level, bin);
        boolean breakTransfer = transfer.movedCount() == 2
                && transfer.spawnedEntities().size() == 1
                && bin.postItemCount() == 0;
        transfer.spawnedEntities().forEach(entity -> entity.discard());
        check.expect(breakTransfer, "破壊時の残存届きものは現実側へ落とさず国へ転送できる");
    }

    private static BlockPos prepareSiteSnapshot(
            MinecraftServer server,
            ServerLevel level,
            SharedWorldStateData shared,
            CompoundTag sharedBefore,
            Map<BlockPos, BlockState> siteSnapshot) {
        ServerLevel country = server.getLevel(com.understory.worldgen.UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        BlockPos preview = DiscardSiteService.assignSite(server, SITE_OWNER);
        shared.restoreFrom(sharedBefore, server.registryAccess());
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                siteSnapshot.put(preview.offset(dx, -1, dz), country.getBlockState(preview.offset(dx, -1, dz)));
                for (int dy = 0; dy <= 2; dy++) {
                    BlockPos pos = preview.offset(dx, dy, dz);
                    siteSnapshot.put(pos, country.getBlockState(pos));
                }
            }
        }
        return preview;
    }

    private static void verifyBinDiscardLinksVs12(
            VerificationChecker check,
            ServerLevel level,
            net.minecraft.server.level.ServerPlayer sitePlayer,
            BlockPos sitePreview) {
        ItemStack binStack = new ItemStack(UnderstoryItems.L1_TRASH_BIN_ITEM.get(), 1);
        useBin(level, sitePlayer, binStack);
        ServerLevel country = level.getServer().getLevel(com.understory.worldgen.UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        boolean linked = binStack.isEmpty()
                && sitePlayer.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).discardSiteGenerated()
                && country != null
                && country.getBlockState(sitePreview).is(UnderstoryBlocks.DISCARD_SITE_CORE.get());
        check.expect(linked, "ゴミ箱類投入がVS-12の捨て場生成トリガーへ連携される");
    }

    private static void verifyDestroyAndRecover(VerificationChecker check, ServerLevel level, L1TrashBinBlockEntity bin) {
        List<ItemStack> loot = net.minecraft.world.level.block.Block.getDrops(
                level.getBlockState(BIN_POS), level, BIN_POS, bin);
        int lootedBins = loot.stream()
                .filter(stack -> stack.is(UnderstoryItems.L1_TRASH_BIN_ITEM.get()))
                .mapToInt(ItemStack::getCount)
                .sum();
        boolean destroyed = level.destroyBlock(BIN_POS, false);
        boolean recovered = destroyed
                && !level.getBlockState(BIN_POS).is(UnderstoryBlocks.L1_TRASH_BIN.get())
                && lootedBins == 1;
        check.expect(recovered, "L1ゴミ箱を破壊できルートテーブルから本体を回収できる");
    }

    private static void verifyBinItemPresentation(VerificationChecker check) {
        check.expect(com.understory.item.UnderstoryItems.L1_TRASH_BIN_ITEM.get() instanceof com.understory.item.BinBlockItem
                        && com.understory.item.UnderstoryItems.L2_TRASH_BIN_ITEM.get() instanceof com.understory.item.BinBlockItem,
                "投入の期待設定: ゴミ箱itemは一括投入を伝えるtooltipを持つBinBlockItemである（#562）");
    }

    private static void useBin(ServerLevel level, net.minecraft.server.level.ServerPlayer player, ItemStack held) {
        level.getBlockState(BIN_POS).useItemOn(
                held,
                level,
                player,
                InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(BIN_POS), Direction.UP, BIN_POS, false));
    }

}
