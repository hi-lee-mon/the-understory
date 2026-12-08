package com.understory.verify;

import com.mojang.authlib.GameProfile;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.bin.L1BinBlock;
import com.understory.bin.L1BinBlockEntity;
import com.understory.bin.L1BinMenu;
import com.understory.block.UnderstoryBlocks;
import com.understory.discard.DiscardClassifier;
import com.understory.discard.DiscardProcessingService;
import com.understory.discard.DiscardSiteService;
import com.understory.invitation.InvitationTriggerEvent;
import com.understory.item.UnderstoryItems;
import com.understory.world.SharedWorldStateData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * VS-15 自動検証——L1 ゴミ箱のクラフト・投入分類・個別層記録・招待状通知・ポスト受取を確認する。
 * 実行：-Dunderstory.vs15verify=true
 */
public final class Vs15Verification {
    private static final UUID ORIGIN_PLAYER = UUID.fromString("15f15000-0000-4a00-a000-000000000001");
    private static final UUID GARBAGE_PLAYER = UUID.fromString("15f15000-0000-4a00-a000-000000000002");
    private static final UUID BIN_PLAYER = UUID.fromString("15f15000-0000-4a00-a000-000000000003");
    private static final UUID POST_PLAYER = UUID.fromString("15f15000-0000-4a00-a000-000000000004");
    private static final UUID BIN_OWNER = UUID.fromString("15f15000-0000-4a00-a000-000000000005");
    private static final List<InvitationTriggerEvent> CAPTURED_EVENTS = new CopyOnWriteArrayList<>();

    private Vs15Verification() {
    }

    public static void onInvitationTrigger(InvitationTriggerEvent event) {
        if (Boolean.parseBoolean(System.getProperty("understory.vs15verify", "false"))) {
            CAPTURED_EVENTS.add(event);
        }
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs15verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        ServerLevel level = server.overworld();
        Checker check = new Checker();
        CAPTURED_EVENTS.clear();

        ServerPlayer originPlayer = fake(level, ORIGIN_PLAYER, "vs15_origin");
        ServerPlayer garbagePlayer = fake(level, GARBAGE_PLAYER, "vs15_garbage");
        ServerPlayer binPlayer = fake(level, BIN_PLAYER, "vs15_bin");
        ServerPlayer postPlayer = fake(level, POST_PLAYER, "vs15_post");
        ServerPlayer ownerPlayer = fake(level, BIN_OWNER, "vs15_owner");
        List<ServerPlayer> players = List.of(originPlayer, garbagePlayer, binPlayer, postPlayer, ownerPlayer);
        Map<ServerPlayer, PlayerDiscards> beforeData = new IdentityHashMap<>();
        for (ServerPlayer player : players) {
            beforeData.put(player, player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()));
        }

        SharedWorldStateData shared = DiscardSiteService.sharedData(server);
        CompoundTag sharedBefore = shared.save(new CompoundTag(), server.registryAccess());
        ServerLevel country = server.getLevel(com.understory.worldgen.UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        Map<BlockPos, BlockState> generatedSiteSnapshot = new LinkedHashMap<>();
        BlockPos binPos = null;
        BlockState originalState = null;
        L1BinBlockEntity bin = null;

        try {
            verifyCrafting(check, server, level);

            binPos = findVerificationPos(level);
            originalState = level.getBlockState(binPos);
            level.setBlock(binPos, UnderstoryBlocks.L1_BIN.get().defaultBlockState(), 3);
            BlockState binState = level.getBlockState(binPos);
            ((L1BinBlock) binState.getBlock()).setPlacedBy(level, binPos, binState, ownerPlayer, new ItemStack(UnderstoryItems.L1_BIN_ITEM.get()));
            if (!(level.getBlockEntity(binPos) instanceof L1BinBlockEntity placedBin)) {
                throw new IllegalStateException("L1 ゴミ箱の BlockEntity が作成されませんでした");
            }
            bin = placedBin;
            boolean placement = binState.is(UnderstoryBlocks.L1_BIN.get())
                    && BIN_OWNER.equals(bin.ownerUuid())
                    && bin.ownerName().equals("vs15_owner");
            check.expect(placement, "L1 設置: BlockEntity 作成と設置者所有権を確認");

            List<ItemStack> drops = Block.getDrops(binState, level, binPos, bin);
            boolean recoverable = drops.size() == 1 && drops.getFirst().is(UnderstoryItems.L1_BIN_ITEM.get());
            check.expect(recoverable, "L1 破壊/回収: loot table がゴミ箱1個を返す");

            verifyOriginInsertion(check, server, level, binPos, binState, bin, originPlayer);
            verifyGarbageFallback(check, level, binPos, binState, bin, garbagePlayer);
            verifyBinInsertion(check, level, country, generatedSiteSnapshot, binPos, binState, bin, binPlayer);
            verifyPost(check, level, bin, ownerPlayer, postPlayer);
            verifyNoDuplication(check, level, binPos, bin, originPlayer);
            verifyInserterAttribution(check, server, level, binPos, binState, bin, ownerPlayer, garbagePlayer);
        } catch (Exception e) {
            check.fail++;
            TheUnderstory.LOGGER.error("[VS-15] 検証で例外: FAIL", e);
        } finally {
            try {
                if (bin != null) {
                    bin.clearContents();
                }
                if (binPos != null && originalState != null) {
                    level.setBlock(binPos, originalState, 3);
                }
                shared.restoreFrom(sharedBefore, server.registryAccess());
                if (country != null) {
                    for (Map.Entry<BlockPos, BlockState> entry : generatedSiteSnapshot.entrySet()) {
                        country.setBlock(entry.getKey(), entry.getValue(), 3);
                    }
                }
                for (Map.Entry<ServerPlayer, PlayerDiscards> entry : beforeData.entrySet()) {
                    entry.getKey().setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), entry.getValue());
                }
            } catch (Exception e) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-15] 検証状態の復元で例外: FAIL", e);
            }
        }

        TheUnderstory.LOGGER.info("[VS-15] verification end: pass={} fail={}", check.pass, check.fail);
        if (Boolean.parseBoolean(System.getProperty("understory.h01halt", "true"))) {
            TheUnderstory.LOGGER.info("[VS-15] verification complete — halting server");
            server.halt(false);
        }
    }

    private static ServerPlayer fake(ServerLevel level, UUID uuid, String name) {
        return FakePlayerFactory.get(level, new GameProfile(uuid, name));
    }

    private static BlockPos findVerificationPos(ServerLevel level) {
        for (int x = 5000; x < 5040; x += 8) {
            for (int z = 5000; z < 5040; z += 8) {
                BlockPos pos = new BlockPos(x, 200, z);
                level.getChunkSource().getChunk(pos.getX() >> 4, pos.getZ() >> 4, true);
                if (level.getBlockEntity(pos) == null) {
                    return pos;
                }
            }
        }
        throw new IllegalStateException("検証用の空き位置を確保できませんでした");
    }

    private static void verifyCrafting(Checker check, MinecraftServer server, ServerLevel level) {
        ResourceLocation recipeId = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "l1_bin");
        boolean registered = server.getRecipeManager().byKey(recipeId).isPresent();
        List<ItemStack> grid = new ArrayList<>(List.of(
                planks(), planks(), planks(),
                planks(), ItemStack.EMPTY, planks(),
                planks(), planks(), planks()));
        CraftingInput input = CraftingInput.of(3, 3, grid);
        var crafted = server.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level);
        boolean craftable = registered
                && crafted.isPresent()
                && crafted.get().id().equals(recipeId)
                && crafted.get().value().assemble(input, server.registryAccess()).is(UnderstoryItems.L1_BIN_ITEM.get());
        check.expect(craftable, "L1 レシピ: 没の板材8個のチェスト形でクラフトできる");
    }

    private static ItemStack planks() {
        return new ItemStack(UnderstoryItems.FORSAKEN_PLANKS.get());
    }

    private static void verifyOriginInsertion(
            Checker check,
            MinecraftServer server,
            ServerLevel level,
            BlockPos binPos,
            BlockState binState,
            L1BinBlockEntity bin,
            ServerPlayer player) {
        bin.clearContents();
        CAPTURED_EVENTS.clear();
        ItemStack namedPaper = new ItemStack(Items.PAPER);
        namedPaper.set(DataComponents.CUSTOM_NAME, Component.literal("検証用の手紙"));
        bin.inputHandler().setStackInSlot(0, namedPaper.copy());
        bin.attributeInput(0, player);
        int entitiesBefore = countItemEntities(level, binPos);
        L1BinBlockEntity.serverTick(level, binPos, binState, bin);

        PlayerDiscards data = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        boolean itemIdentityPreserved = !data.discardHistory().isEmpty()
                && ItemStack.parse(server.registryAccess(), data.discardHistory().getFirst().itemNbt())
                        .map(restored -> restored.is(Items.PAPER)
                                && restored.getCount() == 1
                                && restored.has(DataComponents.CUSTOM_NAME)
                                && restored.get(DataComponents.CUSTOM_NAME).getString().equals("検証用の手紙"))
                        .orElse(false);
        boolean originRecorded = bin.inputHandler().getStackInSlot(0).isEmpty()
                && itemIdentityPreserved
                && data.discardHistory().size() == 1
                && data.discardHistory().getFirst().itemId().equals("minecraft:paper")
                && data.discardHistory().getFirst().count() == 1
                && data.discardHistory().getFirst().originType().equals("named")
                && data.discardHistory().getFirst().chapterAffinity().equals(DiscardClassifier.AFFINITY_UNREAD_HARBOR)
                && data.invitationTriggered()
                && CAPTURED_EVENTS.size() == 1
                && CAPTURED_EVENTS.getFirst().reason() == InvitationTriggerEvent.Reason.FIRST_ORIGIN_DISCARD
                && CAPTURED_EVENTS.getFirst().player().getUUID().equals(player.getUUID())
                && CAPTURED_EVENTS.getFirst().binPos().equals(binPos)
                && BIN_OWNER.equals(CAPTURED_EVENTS.getFirst().binOwnerUuid())
                && countItemEntities(level, binPos) == entitiesBefore;
        check.expect(originRecorded, "由来物投入: 個別記憶・初投入トリガー通知・現実側消去を確認");
    }

    private static void verifyGarbageFallback(
            Checker check,
            ServerLevel level,
            BlockPos binPos,
            BlockState binState,
            L1BinBlockEntity bin,
            ServerPlayer player) {
        bin.clearContents();
        CAPTURED_EVENTS.clear();
        bin.inputHandler().setStackInSlot(1, new ItemStack(Items.DIRT, 65));
        bin.attributeInput(1, player);
        L1BinBlockEntity.serverTick(level, binPos, binState, bin);
        PlayerDiscards inserted = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        boolean aggregateOnly = bin.inputHandler().getStackInSlot(1).isEmpty()
                && inserted.discardHistory().isEmpty()
                && inserted.discardStatistics().getOrDefault("garbage_count", 0) == 65
                && inserted.discardStatistics().getOrDefault("garbage_item:minecraft:dirt", 0) == 65
                && inserted.discardStatistics().getOrDefault("total_count", 0) == 65
                && !inserted.invitationTriggered()
                && CAPTURED_EVENTS.isEmpty();
        check.expect(aggregateOnly, "ガラクタ投入: 個別履歴を作らず種類×量の統計へ記録");

        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(binPos), Direction.UP, binPos, false);
        binState.useWithoutItem(level, player, hit);
        PlayerDiscards opened = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        boolean fallbackFired = opened.invitationTriggered()
                && CAPTURED_EVENTS.size() == 1
                && CAPTURED_EVENTS.getFirst().reason() == InvitationTriggerEvent.Reason.GARBAGE_THRESHOLD_FALLBACK
                && CAPTURED_EVENTS.getFirst().player().getUUID().equals(player.getUUID())
                && CAPTURED_EVENTS.getFirst().binPos().equals(binPos)
                && BIN_OWNER.equals(CAPTURED_EVENTS.getFirst().binOwnerUuid());
        check.expect(fallbackFired, "フォールバック: 累積65個後の次回開封でトリガー通知");
    }

    private static void verifyBinInsertion(
            Checker check,
            ServerLevel level,
            ServerLevel country,
            Map<BlockPos, BlockState> generatedSiteSnapshot,
            BlockPos binPos,
            BlockState binState,
            L1BinBlockEntity bin,
            ServerPlayer player) {
        bin.clearContents();
        CAPTURED_EVENTS.clear();
        BlockPos preview = DiscardSiteService.assignSite(level.getServer(), player.getUUID());
        if (country == null) {
            throw new IllegalStateException("The Understory 次元がありません");
        }
        if (containsBlockEntity(country, preview)) {
            throw new IllegalStateException("検証対象の捨て場に既存 BlockEntity があるため中止します: " + preview);
        }
        generatedSiteSnapshot.putAll(snapshotSite(country, preview));
        bin.inputHandler().setStackInSlot(2, new ItemStack(UnderstoryItems.L1_BIN_ITEM.get()));
        bin.attributeInput(2, player);
        L1BinBlockEntity.serverTick(level, binPos, binState, bin);

        PlayerDiscards data = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        boolean inputConsumed = bin.inputHandler().getStackInSlot(2).isEmpty();
        boolean historyRecorded = data.discardHistory().size() == 1
                && data.discardHistory().getFirst().originType().equals(DiscardProcessingService.BIN_ORIGIN_TYPE);
        // FakePlayer はオンライン一覧に載らず、isSiteGenerated の offline playerdata 経路を通せない。
        // そのためここでは onObjectDiscarded 内でだけ立つ個別層フラグと、実配置された中心の箱を結線証拠にする。
        boolean generated = inputConsumed
                && historyRecorded
                && data.discardSiteGenerated()
                && country.getBlockState(preview).is(UnderstoryBlocks.DISCARD_SITE_CORE.get());
        check.expect(generated, "ゴミ箱投入: 個別記憶へ残し VS-12 の捨て場生成へ連携");
    }

    private static void verifyPost(Checker check, ServerLevel level, L1BinBlockEntity bin, ServerPlayer owner, ServerPlayer stranger) {
        bin.clearContents();
        boolean accepted = bin.deliverPost(new ItemStack(Items.APPLE, 3));
        L1BinMenu strangerMenu = new L1BinMenu(1, stranger.getInventory(), bin, stranger);
        Slot strangerPostSlot = strangerMenu.getSlot(L1BinBlockEntity.INPUT_SLOTS);
        boolean strangerDenied = strangerPostSlot.getItem().isEmpty()
                && !strangerPostSlot.mayPickup(stranger)
                && strangerPostSlot.safeTake(3, 3, stranger).isEmpty();

        L1BinMenu ownerMenu = new L1BinMenu(2, owner.getInventory(), bin, owner);
        Slot ownerPostSlot = ownerMenu.getSlot(L1BinBlockEntity.INPUT_SLOTS);
        ItemStack taken = ownerPostSlot.safeTake(3, 3, owner);
        boolean postWorks = accepted
                && strangerDenied
                && !ownerPostSlot.mayPlace(new ItemStack(Items.STONE))
                && taken.is(Items.APPLE)
                && taken.getCount() == 3
                && ownerPostSlot.getItem().isEmpty();
        check.expect(postWorks, "ポスト: 返礼が箱内へ出現し所有者だけが受け取れる");
    }

    private static void verifyNoDuplication(
            Checker check,
            ServerLevel level,
            BlockPos binPos,
            L1BinBlockEntity bin,
            ServerPlayer player) {
        bin.clearContents();
        int before = countItemEntities(level, binPos);
        bin.inputHandler().setStackInSlot(3, new ItemStack(Items.COBBLESTONE, 7));
        bin.attributeInput(3, player);
        L1BinBlockEntity.serverTick(level, binPos, level.getBlockState(binPos), bin);
        boolean vanished = bin.inputHandler().getStackInSlot(3).isEmpty()
                && countItemEntities(level, binPos) == before;
        check.expect(vanished, "投入物消去: 転送後に現実側へ item entity として重複出現しない");
    }

    private static void verifyInserterAttribution(
            Checker check,
            MinecraftServer server,
            ServerLevel level,
            BlockPos binPos,
            BlockState binState,
            L1BinBlockEntity bin,
            ServerPlayer owner,
            ServerPlayer inserter) {
        bin.clearContents();
        PlayerDiscards ownerBefore = owner.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        PlayerDiscards inserterBefore = inserter.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        bin.inputHandler().setStackInSlot(4, new ItemStack(Items.GRAVEL, 2));
        bin.attributeInput(4, inserter);
        CompoundTag savedBin = bin.saveCustomOnly(server.registryAccess());
        L1BinBlockEntity restoredBin = new L1BinBlockEntity(binPos, binState);
        restoredBin.loadCustomOnly(savedBin, server.registryAccess());
        boolean attributionPersisted = inserter.getUUID().equals(restoredBin.inputInserterId(4));
        L1BinBlockEntity.serverTick(level, binPos, binState, bin);
        PlayerDiscards ownerAfter = owner.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        PlayerDiscards inserterAfter = inserter.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        int ownerDelta = ownerAfter.discardStatistics().getOrDefault("garbage_count", 0)
                - ownerBefore.discardStatistics().getOrDefault("garbage_count", 0);
        int inserterDelta = inserterAfter.discardStatistics().getOrDefault("garbage_count", 0)
                - inserterBefore.discardStatistics().getOrDefault("garbage_count", 0);
        boolean attributed = attributionPersisted && ownerDelta == 0 && inserterDelta == 2;
        check.expect(attributed, "マルチ帰属: 他人の箱へ入れた物は投入者の個別層へ記録");
    }

    private static int countItemEntities(ServerLevel level, BlockPos pos) {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1.5)).size();
    }

    private static boolean containsBlockEntity(ServerLevel level, BlockPos center) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -1; dy <= 2; dy++) {
                    if (level.getBlockEntity(center.offset(dx, dy, dz)) != null) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static Map<BlockPos, BlockState> snapshotSite(ServerLevel level, BlockPos center) {
        Map<BlockPos, BlockState> snapshot = new LinkedHashMap<>();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                BlockPos floorPos = center.offset(dx, -1, dz);
                snapshot.put(floorPos, level.getBlockState(floorPos));
                for (int dy = 0; dy <= 2; dy++) {
                    BlockPos pos = center.offset(dx, dy, dz);
                    snapshot.put(pos, level.getBlockState(pos));
                }
            }
        }
        return snapshot;
    }

    private static final class Checker {
        private int pass;
        private int fail;

        private void expect(boolean condition, String label) {
            if (condition) {
                pass++;
            } else {
                fail++;
            }
            TheUnderstory.LOGGER.info("[VS-15] {}: {}", label, condition ? "PASS" : "FAIL");
        }
    }
}
