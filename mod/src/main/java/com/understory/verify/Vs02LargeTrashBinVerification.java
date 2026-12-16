package com.understory.verify;

import com.mojang.authlib.GameProfile;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.client.OriginTooltipHandler;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.block.UnderstoryBlocks;
import com.understory.discard.DiscardSiteService;
import com.understory.item.InvitationCardItem;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.network.InvitationVisibilityPayload;
import com.understory.network.OpenInvitationPayload;
import com.understory.transfer.BinBindingsData;
import com.understory.trashbin.BinEntryEvent;
import com.understory.trashbin.InvitationRewardService;
import com.understory.trashbin.L1TrashBinBlockEntity;
import com.understory.trashbin.L1TrashBinService;
import com.understory.trashbin.L2TrashBinBlockEntity;
import com.understory.trashbin.PassageBlock;
import com.understory.world.SharedWorldStateData;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** VS-02 自動検証——返礼配送・レシピ解禁・招待状耐久・L2ブロックと着弾分岐。 */
public final class Vs02LargeTrashBinVerification {
    private static final ResourceLocation L2_RECIPE_ID = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "l2_trash_bin");
    private static final BlockPos OWNER_BIN_POS = new BlockPos(6000, 200, 6000);
    private static final BlockPos FALLBACK_BIN_POS = new BlockPos(6002, 200, 6000);
    private static final BlockPos OUTSIDER_BIN_POS = new BlockPos(6004, 200, 6000);
    private static final BlockPos LEGACY_BIN_POS = new BlockPos(6006, 200, 6000);
    private static final BlockPos L2_POS = new BlockPos(6010, 200, 6000);
    private static final BlockPos L2_BREAK_POS = new BlockPos(6012, 200, 6000);
    private static final List<BlockPos> POSITIONS = List.of(OWNER_BIN_POS, FALLBACK_BIN_POS, OUTSIDER_BIN_POS, LEGACY_BIN_POS, L2_POS, L2_BREAK_POS);

    private Vs02LargeTrashBinVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs02verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        ServerLevel level = server.overworld();
        VerificationChecker check = new VerificationChecker("VS-02", VerificationChecker.Style.LABEL_THEN_STATUS_INFO);
        Map<BlockPos, Snapshot> snapshots = new LinkedHashMap<>();
        List<Path> temporaryPlayerFiles = new ArrayList<>();
        List<BinEntryEvent> entryEvents = new ArrayList<>();
        java.util.function.Consumer<BinEntryEvent> entryListener = entryEvents::add;
        NeoForge.EVENT_BUS.addListener(BinEntryEvent.class, entryListener);

        try {
            for (BlockPos pos : POSITIONS) {
                for (BlockPos snapshotPos : List.of(pos, pos.above())) {
                    level.getChunkSource().getChunk(snapshotPos.getX() >> 4, snapshotPos.getZ() >> 4, true);
                    BlockEntity entity = level.getBlockEntity(snapshotPos);
                    snapshots.put(snapshotPos, new Snapshot(
                            level.getBlockState(snapshotPos),
                            entity != null ? entity.saveCustomOnly(level.registryAccess()) : null));
                }
            }

            ServerPlayer owner = fake(level, "vs02_owner");
            ServerPlayer fallback = fake(level, "vs02_fallback");
            ServerPlayer outsider = fake(level, "vs02_outsider");
            ServerPlayer legacy = fake(level, "vs02_legacy");
            ServerPlayer reader = fake(level, "vs02_reader");
            ServerPlayer traveler = VerificationPlayers.realPlayer(level, "vs02_traveler");
            List<ServerPlayer> fakePlayers = List.of(owner, fallback, outsider, legacy, reader, traveler);
            fakePlayers.stream()
                    .map(player -> server.getWorldPath(LevelResource.PLAYER_ADVANCEMENTS_DIR).resolve(player.getUUID() + ".json"))
                    .forEach(temporaryPlayerFiles::add);
            fakePlayers.stream()
                    .map(player -> server.getWorldPath(LevelResource.PLAYER_STATS_DIR).resolve(player.getUUID() + ".json"))
                    .forEach(temporaryPlayerFiles::add);

            verifyRecipe(check, server, level);
            verifyInitialLocked(check, owner);

            L1TrashBinBlockEntity ownerBin = placeL1(level, owner, OWNER_BIN_POS);
            verifyInvitationRejectedAndPrimaryReward(check, level, owner, reader, ownerBin);
            verifyFallbackReward(check, level, fallback);
            verifyMultiplayerPendingDelivery(check, level, outsider, ownerBin);
            verifyTriggeredRewardRecovery(check, level, legacy, ownerBin);
            verifyL2Block(check, level, owner, traveler, entryEvents);
            verifyLandingBranches(check, server, temporaryPlayerFiles);
        } catch (Exception e) {
            check.fail++;
            TheUnderstory.LOGGER.error("[VS-02] 検証で例外: FAIL", e);
        } finally {
            NeoForge.EVENT_BUS.unregister(entryListener);
            try {
                for (Map.Entry<BlockPos, Snapshot> entry : snapshots.entrySet()) {
                    level.setBlock(entry.getKey(), entry.getValue().state(), 3);
                    BlockEntity restored = level.getBlockEntity(entry.getKey());
                    if (restored != null && entry.getValue().entityTag() != null) {
                        restored.loadCustomOnly(entry.getValue().entityTag(), level.registryAccess());
                    }
                }
                for (Path path : temporaryPlayerFiles) {
                    Files.deleteIfExists(path);
                }
            } catch (Exception e) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-02] 検証状態の復元で例外: FAIL", e);
            }
        }

        TheUnderstory.LOGGER.info("[VS-02] verification end: pass={} fail={}", check.pass, check.fail);
        if (Boolean.parseBoolean(System.getProperty("understory.vs02halt", "true"))) {
            VerificationChecker.haltServerIfGloballyEnabled(server);
        }
    }

    private record Snapshot(BlockState state, CompoundTag entityTag) {
    }

    private static ServerPlayer fake(ServerLevel level, String name) {
        ServerPlayer player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), name));
        try {
            MinecraftServer server = level.getServer();
            Path path = server.getWorldPath(LevelResource.PLAYER_ADVANCEMENTS_DIR).resolve(player.getUUID() + ".json");
            PlayerAdvancements advancements = new PlayerAdvancements(
                    server.getFixerUpper(), server.getPlayerList(), server.getAdvancements(), path, player);
            java.lang.reflect.Field field = ServerPlayer.class.getDeclaredField("advancements");
            field.setAccessible(true);
            field.set(player, advancements);
            return player;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("FakePlayer の進行実績を検証用へ差し替えられませんでした", e);
        }
    }

    private static void verifyRecipe(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        boolean registered = server.getRecipeManager().byKey(L2_RECIPE_ID).isPresent()
                && server.getRecipeManager().byKey(L2_RECIPE_ID).orElseThrow().value()
                        .getResultItem(server.registryAccess())
                        .is(UnderstoryItems.L2_TRASH_BIN_ITEM.get());
        check.expect(registered, "L2ゴミ箱のレシピが登録され結果がデカいゴミ箱");

        ItemStack l1 = new ItemStack(UnderstoryItems.L1_TRASH_BIN_ITEM.get());
        List<ItemStack> input = List.of(
                l1.copy(), l1.copy(), l1.copy(),
                l1.copy(), ItemStack.EMPTY, l1.copy(),
                l1.copy(), l1.copy(), l1.copy());
        boolean craftable = server.getRecipeManager()
                .getRecipeFor(RecipeType.CRAFTING, CraftingInput.of(3, 3, input), level)
                .map(holder -> holder.id().equals(L2_RECIPE_ID))
                .orElse(false);
        check.expect(craftable, "L1ゴミ箱8連の専用配置でクラフト可能");
    }

    private static void verifyInitialLocked(VerificationChecker check, ServerPlayer owner) {
        boolean locked = !owner.getRecipeBook().contains(L2_RECIPE_ID)
                && !InvitationRewardService.hasInvitationAdvancement(owner);
        check.expect(locked, "招待状未着では進行実績とL2レシピが未解禁");
    }

    private static L1TrashBinBlockEntity placeL1(ServerLevel level, ServerPlayer player, BlockPos pos) {
        level.setBlock(pos, UnderstoryBlocks.L1_TRASH_BIN.get().defaultBlockState(), 3);
        UnderstoryBlocks.L1_TRASH_BIN.get().setPlacedBy(level, pos, level.getBlockState(pos), player,
                new ItemStack(UnderstoryItems.L1_TRASH_BIN_ITEM.get()));
        return (L1TrashBinBlockEntity) level.getBlockEntity(pos);
    }

    private static void verifyInvitationRejectedAndPrimaryReward(
            VerificationChecker check,
            ServerLevel level,
            ServerPlayer owner,
            ServerPlayer reader,
            L1TrashBinBlockEntity bin) {
        int historyBefore = owner.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).discardHistory().size();
        ItemStack looseInvitation = new ItemStack(UnderstoryItems.INVITATION_CARD.get(), 1);
        useL1(level, owner, looseInvitation, bin.getBlockPos());
        boolean rejected = looseInvitation.getCount() == 1
                && owner.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).discardHistory().size() == historyBefore
                && bin.postItemCount() == 0;
        check.expect(rejected, "招待状をL1へ再投入しても消費・記録されない");

        ItemStack namedPaper = new ItemStack(Items.PAPER, 1);
        namedPaper.set(DataComponents.CUSTOM_NAME, Component.literal("VS-02の名付き紙"));
        VerificationPlayers.CapturingPackets rewardPackets = VerificationPlayers.CapturingPackets.install(level.getServer(), owner);
        useL1(level, owner, namedPaper, bin.getBlockPos());
        ItemStack delivered = findInvitation(bin, owner.getUUID());
        boolean deliveredToOwner = !delivered.isEmpty()
                && bin.postItemCount() == 1
                && InvitationRewardService.hasInvitationAdvancement(owner)
                && owner.getRecipeBook().contains(L2_RECIPE_ID)
                && rewardPackets.lastInvitationVisibility() != null
                && rewardPackets.lastInvitationVisibility().unlocked()
                && !owner.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).invitationTriggers().deliveryPending();
        check.expect(deliveredToOwner, "由来物初投入で本人のL1へ招待状が届き進行実績・レシピ・JEI同期が解禁");

        verifyInvitationItemRules(check, level, owner, reader, delivered);
    }

    private static void verifyInvitationItemRules(VerificationChecker check, ServerLevel level, ServerPlayer owner, ServerPlayer other, ItemStack delivered) {
        boolean ownership = InvitationCardItem.isAddressedTo(delivered, owner)
                && !InvitationCardItem.isAddressedTo(delivered, other);
        List<Component> ownerTooltip = new ArrayList<>();
        OriginTooltipHandler.onItemTooltip(new ItemTooltipEvent(
                delivered.copy(), owner, ownerTooltip, TooltipFlag.NORMAL, net.minecraft.world.item.Item.TooltipContext.of(level)));
        List<Component> otherTooltip = new ArrayList<>();
        OriginTooltipHandler.onItemTooltip(new ItemTooltipEvent(
                delivered.copy(), other, otherTooltip, TooltipFlag.NORMAL, net.minecraft.world.item.Item.TooltipContext.of(level)));
        ownership = ownership
                && ownerTooltip.stream().anyMatch(line -> line.getString().equals("あんた宛だ"))
                && otherTooltip.stream().noneMatch(line -> line.getString().equals("あんた宛だ"));
        check.expect(ownership, "招待状の宛先を所有者と他人で区別し所有者へ確定表示を出す");

        VerificationPlayers.CapturingPackets ownerPackets = VerificationPlayers.CapturingPackets.install(level.getServer(), owner);
        owner.setItemInHand(InteractionHand.MAIN_HAND, delivered.copy());
        var useResult = UnderstoryItems.INVITATION_CARD.get().use(level, owner, InteractionHand.MAIN_HAND);
        owner.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        OpenInvitationPayload ownerPayload = ownerPackets.lastOpenInvitation();
        boolean readable = useResult.getResult() != InteractionResult.PASS
                && ownerPayload != null
                && ownerPayload.pages().size() == 4
                && ownerPayload.pages().getFirst().equals("あんたが入れる箱の作り方")
                && ownerPayload.pages().get(1).equals("箱を八つ、大きく組むんだ。　一つの箱には物しか入らない。八つあれば、あんたも入れる。")
                && ownerPayload.pages().get(2).equals("組めたら、中に入って蓋を閉める。　あとは落ちるだけ——落ちるか、届くかは、着いてみれば分かる。")
                && ownerPayload.pages().get(3).equals("——返礼だよ、と言っておく。")
                && ownerPayload.pages().stream().noneMatch(page -> page.contains("ノミ"));
        check.expect(readable, "所有者が招待状を使うとTX-00-LET01正典完全一致の匿名4頁本文で作り方を読める");

        VerificationPlayers.CapturingPackets otherPackets = VerificationPlayers.CapturingPackets.install(level.getServer(), other);
        other.setItemInHand(InteractionHand.MAIN_HAND, delivered.copy());
        UnderstoryItems.INVITATION_CARD.get().use(level, other, InteractionHand.MAIN_HAND);
        other.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        OpenInvitationPayload otherPayload = otherPackets.lastOpenInvitation();
        boolean restricted = otherPayload != null
                && otherPayload.pages().stream().noneMatch(page -> page.contains("箱を八つ"))
                && otherPayload.pages().stream().anyMatch(page -> page.contains("あんた宛じゃない"));
        check.expect(restricted, "所有者以外にはデカいゴミ箱の作り方を含む本文を送らない");

        InvitationCardItem card = UnderstoryItems.INVITATION_CARD.get();
        ItemEntity entity = new ItemEntity(level, 0, 0, 0, delivered.copy());
        entity.setPos(0.5, level.getMinBuildHeight() - 2.0, 0.5);
        card.onEntityItemUpdate(delivered, entity);
        boolean durable = card.getEntityLifespan(delivered, level) == Integer.MAX_VALUE
                && entity.getAge() == -32768
                && entity.getY() >= level.getMinBuildHeight() + 1.0
                && !card.canBeHurtBy(delivered, level.damageSources().inFire())
                && !card.canBeHurtBy(delivered, level.damageSources().explosion(null, null))
                && !card.canFitInsideContainerItems(delivered);
        check.expect(durable, "招待状は通常消失・炎/爆発・虚空落下・束縛容器での持ち運びに耐える");
    }

    private static void verifyFallbackReward(VerificationChecker check, ServerLevel level, ServerPlayer fallback) {
        L1TrashBinBlockEntity bin = placeL1(level, fallback, FALLBACK_BIN_POS);
        useL1(level, fallback, new ItemStack(Items.DIRT, 64), FALLBACK_BIN_POS);
        useL1(level, fallback, new ItemStack(Items.DIRT, 1), FALLBACK_BIN_POS);
        L1TrashBinService.onOpened(fallback, bin);
        ItemStack delivered = findInvitation(bin, fallback.getUUID());
        boolean deliveredByFallback = !delivered.isEmpty()
                && fallback.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).invitationTriggers().fallbackTriggered()
                && InvitationRewardService.hasInvitationAdvancement(fallback)
                && fallback.getRecipeBook().contains(L2_RECIPE_ID);
        check.expect(deliveredByFallback, "累積64個超過の次回開封でも本人のL1へ招待状が届く");
    }

    private static void verifyMultiplayerPendingDelivery(VerificationChecker check, ServerLevel level, ServerPlayer outsider, L1TrashBinBlockEntity ownerBin) {
        clearPost(ownerBin);
        ItemStack namedPaper = new ItemStack(Items.PAPER, 1);
        namedPaper.set(DataComponents.CUSTOM_NAME, Component.literal("他人の箱へ入れた名付き紙"));
        useL1(level, outsider, namedPaper, ownerBin.getBlockPos());
        boolean heldBack = ownerBin.postItemCount() == 0
                && outsider.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).invitationTriggers().deliveryPending()
                && !InvitationRewardService.hasInvitationAdvancement(outsider);
        check.expect(heldBack, "他人のL1で発火した返礼は所有者ポストへ入れず保留する");

        L1TrashBinBlockEntity outsiderBin = placeL1(level, outsider, OUTSIDER_BIN_POS);
        ItemStack delivered = findInvitation(outsiderBin, outsider.getUUID());
        boolean deliveredLater = !delivered.isEmpty()
                && InvitationRewardService.hasInvitationAdvancement(outsider)
                && outsider.getRecipeBook().contains(L2_RECIPE_ID)
                && !outsider.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).invitationTriggers().deliveryPending();
        check.expect(deliveredLater, "保留返礼は投入者が自分のL1を設置した時にそこへ届く");
    }


    /** VS-15 時点で通知だけ発火した古い状態や、保留フラグを失った途中状態からの復帰を確認する。 */
    private static void verifyTriggeredRewardRecovery(VerificationChecker check, ServerLevel level, ServerPlayer legacy, L1TrashBinBlockEntity foreignBin) {
        clearPost(foreignBin);
        ItemStack namedPaper = new ItemStack(Items.PAPER, 1);
        namedPaper.set(DataComponents.CUSTOM_NAME, Component.literal("古い発火状態の名付き紙"));
        useL1(level, legacy, namedPaper, foreignBin.getBlockPos());
        PlayerDiscards pendingCleared = legacy.getData(UnderstoryAttachments.PLAYER_DISCARDS.get())
                .withInvitationDeliveryPending(false);
        legacy.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), pendingCleared);

        L1TrashBinBlockEntity legacyBin = placeL1(level, legacy, LEGACY_BIN_POS);
        ItemStack delivered = findInvitation(legacyBin, legacy.getUUID());
        boolean recovered = !delivered.isEmpty()
                && InvitationRewardService.hasInvitationAdvancement(legacy)
                && legacy.getRecipeBook().contains(L2_RECIPE_ID);
        check.expect(recovered, "通知済みだが保留フラグのない古い状態でも自分のL1へ返礼を再配送できる");
    }

    private static void verifyL2Block(VerificationChecker check, ServerLevel level, ServerPlayer owner, ServerPlayer traveler, List<BinEntryEvent> entryEvents) throws ReflectiveOperationException {
        level.setBlock(L2_POS, UnderstoryBlocks.L2_TRASH_BIN.get().defaultBlockState(), 3);
        UnderstoryBlocks.L2_TRASH_BIN.get().setPlacedBy(level, L2_POS, level.getBlockState(L2_POS), owner,
                new ItemStack(UnderstoryItems.L2_TRASH_BIN_ITEM.get()));
        BlockState state = level.getBlockState(L2_POS);
        boolean shape = state.is(UnderstoryBlocks.L2_TRASH_BIN.get())
                && !state.getShape(level, L2_POS).isEmpty()
                && state.getCollisionShape(level, L2_POS).isEmpty();
        check.expect(shape, "L2ゴミ箱は狙って壊せる外形を持ち中へ入れる空の当たり判定を持つ");

        boolean ownerKept = level.getBlockEntity(L2_POS) instanceof L2TrashBinBlockEntity bin
                && bin.ownerUuid().orElseThrow().equals(owner.getUUID());
        check.expect(ownerKept, "L2ゴミ箱の設置者が所有者として保持される");

        int entryEventsBefore = entryEvents.size();
        owner.setPos(L2_POS.getX() + 0.5, L2_POS.getY() + 0.1, L2_POS.getZ() + 0.5);
        var checkInsideBlocks = net.minecraft.world.entity.Entity.class.getDeclaredMethod("checkInsideBlocks");
        checkInsideBlocks.setAccessible(true);
        checkInsideBlocks.invoke(owner);
        InteractionResult interaction = state.useWithoutItem(level, owner,
                new BlockHitResult(Vec3.atCenterOf(L2_POS), Direction.UP, L2_POS, false));
        BlockState upperState = level.getBlockState(L2_POS.above());
        InteractionResult upperInteraction = upperState.useWithoutItem(level, owner,
                new BlockHitResult(Vec3.atCenterOf(L2_POS.above()), Direction.UP, L2_POS.above(), false));
        boolean upperProxy = upperState.is(UnderstoryBlocks.L2_TRASH_BIN.get())
                && upperState.getValue(PassageBlock.HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER
                && !upperState.getShape(level, L2_POS.above()).isEmpty()
                && upperState.getCollisionShape(level, L2_POS.above()).isEmpty()
                && upperInteraction == InteractionResult.CONSUME
                && entryEvents.stream().anyMatch(event -> event.binPos().equals(L2_POS)
                        && event.binOwner().equals(owner.getUUID())
                        && event.player().equals(owner));
        check.expect(upperProxy, "人サイズ転移ブロックは上半分も狙えて操作を下半分の正本へ寄せる");
        boolean entryWired = interaction == InteractionResult.CONSUME
                && entryEvents.size() >= entryEventsBefore + 2
                && entryEvents.stream().anyMatch(event -> event.binPos().equals(L2_POS)
                        && event.binOwner().equals(owner.getUUID())
                        && event.player().equals(owner));
        check.expect(entryWired, "実エンジンの接触走査と能動使用が転移サービス側へ結線される");

        BinBindingsData bindings = level.getServer().overworld().getDataStorage()
                .computeIfAbsent(BinBindingsData.factory(), "understory_bin_bindings");
        CompoundTag bindingsBefore = new CompoundTag();
        bindings.save(bindingsBefore, level.registryAccess());
        int transferEventsBefore = entryEvents.size();
        final long[] createdMouthPos = {0L};
        try {
            traveler.setPos(L2_POS.getX() + 0.5, L2_POS.getY() + 0.1, L2_POS.getZ() + 0.5);
            checkInsideBlocks.invoke(traveler);
            BinEntryEvent transferEvent = entryEvents.stream()
                    .skip(transferEventsBefore)
                    .filter(event -> event.player().equals(traveler))
                    .reduce((first, second) -> second)
                    .orElse(null);
            boolean transferred = transferEvent != null
                    && transferEvent.mouthId().isPresent()
                    && traveler.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)
                    && bindings.find(transferEvent.mouthId().orElseThrow())
                            .map(binding -> binding.binOwner().equals(owner.getUUID())
                                    && binding.overworldBinPos() == L2_POS.asLong())
                            .orElse(false);
            if (transferred) {
                createdMouthPos[0] = bindings.find(transferEvent.mouthId().orElseThrow())
                        .map(BinBindingsData.Binding::mouthPos)
                        .orElse(0L);
            }
            check.expect(transferred, "通常プレイヤーの接触進入は国ディメンションへの実転移と口紐付を完了する");
        } finally {
            traveler.discard();
            if (createdMouthPos[0] != 0L) {
                ServerLevel country = level.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
                BlockPos mouthPos = BlockPos.of(createdMouthPos[0]);
                if (country != null && country.getBlockState(mouthPos).is(UnderstoryBlocks.RETURN_MOUTH.get())) {
                    country.removeBlock(mouthPos, false);
                }
            }
            bindings.restoreFrom(bindingsBefore, level.registryAccess());
        }

        List<ItemStack> loot = Block.getDrops(state, level, L2_POS, level.getBlockEntity(L2_POS));
        int looted = loot.stream().filter(stack -> stack.is(UnderstoryItems.L2_TRASH_BIN_ITEM.get()))
                .mapToInt(ItemStack::getCount).sum();
        boolean destroyed = level.destroyBlock(L2_POS, false);
        boolean upperLootless = Block.getDrops(upperState, level, L2_POS.above(), null).stream()
                .noneMatch(stack -> stack.is(UnderstoryItems.L2_TRASH_BIN_ITEM.get()));
        boolean recoverable = destroyed && looted == 1 && upperLootless;
        check.expect(recoverable, "L2ゴミ箱を破壊できルートテーブルから本体を1個だけ回収できる");

        level.setBlock(L2_BREAK_POS, UnderstoryBlocks.L2_TRASH_BIN.get().defaultBlockState(), 3);
        BlockState breakUpperState = level.getBlockState(L2_BREAK_POS.above());
        UnderstoryBlocks.L2_TRASH_BIN.get().playerWillDestroy(level, L2_BREAK_POS.above(), breakUpperState, owner);
        level.removeBlock(L2_BREAK_POS.above(), false);
        List<ItemEntity> upperBreakDrops = level.getEntitiesOfClass(ItemEntity.class,
                        new net.minecraft.world.phys.AABB(L2_BREAK_POS).inflate(2.0))
                .stream()
                .filter(entity -> entity.getItem().is(UnderstoryItems.L2_TRASH_BIN_ITEM.get()))
                .toList();
        int upperBreakCount = upperBreakDrops.stream().mapToInt(entity -> entity.getItem().getCount()).sum();
        boolean upperBreakDropsOnce = breakUpperState.is(UnderstoryBlocks.L2_TRASH_BIN.get())
                && upperBreakCount == 1
                && level.isEmptyBlock(L2_BREAK_POS)
                && level.isEmptyBlock(L2_BREAK_POS.above());
        upperBreakDrops.forEach(ItemEntity::discard);
        check.expect(upperBreakDropsOnce, "上半分を壊しても下半分の正本から1個だけ回収できる");
    }

    private static void verifyLandingBranches(VerificationChecker check, MinecraftServer server, List<Path> temporaryPlayerFiles) throws IOException {
        UUID ungeneratedA = UUID.randomUUID();
        UUID ungeneratedB = UUID.randomUUID();
        BlockPos fallbackA = DiscardSiteService.resolveTransferLanding(server, ungeneratedA);
        boolean sharedFallback = fallbackA.equals(DiscardSiteService.resolveTransferLanding(server, ungeneratedB));
        check.expect(sharedFallback, "捨て場未生成の着弾先は共通の漂着浜側へ解決される");

        UUID generatedOwner = UUID.randomUUID();
        SharedWorldStateData shared = DiscardSiteService.sharedData(server);
        CompoundTag sharedBefore = new CompoundTag();
        shared.save(sharedBefore, server.registryAccess());
        try {
            BlockPos assigned = DiscardSiteService.assignSite(server, generatedOwner);
            Path playerFile = writeOfflineGenerated(server, generatedOwner);
            temporaryPlayerFiles.add(playerFile);
            BlockPos generatedLanding = DiscardSiteService.resolveTransferLanding(server, generatedOwner);
            boolean generatedBranch = generatedLanding.equals(assigned) && !generatedLanding.equals(fallbackA);
            check.expect(generatedBranch, "捨て場生成済みなら着弾先は自分の捨て場へ解決される");
        } finally {
            shared.restoreFrom(sharedBefore, server.registryAccess());
        }
    }

    private static Path writeOfflineGenerated(MinecraftServer server, UUID owner) throws IOException {
        Path path = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(owner + ".dat");
        Files.createDirectories(path.getParent());
        CompoundTag root = new CompoundTag();
        CompoundTag attachments = new CompoundTag();
        PlayerDiscards data = PlayerDiscards.EMPTY.withDiscardSiteGenerated(true).withExpansionStage(1);
        Tag encoded = PlayerDiscards.CODEC.encodeStart(NbtOps.INSTANCE, data).result()
                .orElseThrow(() -> new IllegalStateException("個別層の NBT エンコードに失敗しました"));
        attachments.put("understory:player_discards", encoded);
        root.put("neoforge:attachments", attachments);
        NbtIo.writeCompressed(root, path);
        return path;
    }

    private static ItemStack findInvitation(L1TrashBinBlockEntity bin, UUID owner) {
        for (int slot = 0; slot < bin.getContainerSize(); slot++) {
            ItemStack stack = bin.getItem(slot);
            if (!stack.is(UnderstoryItems.INVITATION_CARD.get())) {
                continue;
            }
            OriginData origin = stack.get(UnderstoryDataComponents.ORIGIN.get());
            if (origin != null && origin.ownerUuid().isPresent() && origin.ownerUuid().get().equals(owner)) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    private static void clearPost(L1TrashBinBlockEntity bin) {
        for (int slot = 0; slot < bin.getContainerSize(); slot++) {
            bin.setItem(slot, ItemStack.EMPTY);
        }
    }

    private static void useL1(ServerLevel level, ServerPlayer player, ItemStack held, BlockPos pos) {
        level.getBlockState(pos).useItemOn(
                held,
                level,
                player,
                InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
    }

}
