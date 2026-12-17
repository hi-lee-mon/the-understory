package com.understory.verify;

import com.mojang.authlib.GameProfile;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.block.UnderstoryBlocks;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.discard.DiscardHeapService;
import com.understory.discard.DiscardSiteService;
import com.understory.discard.OriginDeliveryData;
import com.understory.discard.OriginDeliveryService;
import com.understory.trashbin.L1TrashBinBlockEntity;
import com.understory.trashbin.L1TrashBinService;
import com.understory.trashbin.L2TrashBinBlockEntity;
import com.understory.village.VillagerReactionEvent;
import com.understory.village.VillagerReactionService;
import com.understory.village.TwiceDiscardedData;
import com.understory.village.VillageNpcService;
import com.understory.world.SharedWorldStateData;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * VS-50 自動検証——TX-VIL-SER10 村内投入への住人反応定型。
 * 実行：-Dunderstory.vs50verify=true
 */
public final class Vs50VillagerReactionVerification {
    private static final UUID PLAYER_UUID = UUID.fromString("50505050-5050-4550-8550-505050505050");
    private static final BlockPos INSIDE_BIN_POS = new BlockPos(-80, 70, 12);
    private static final BlockPos FAR_BIN_POS = new BlockPos(-102, 70, 36);
    private static final BlockPos OUTSIDE_BIN_POS = new BlockPos(0, 70, -20);
    private static final List<VillagerReactionService.Reaction> EVENTS = new ArrayList<>();
    private static final Map<Long, Boolean> VILLAGE_CHUNKS_FORCED_BEFORE = new HashMap<>();
    private static boolean tickStarted = false;
    private static boolean listenerRegistered = false;

    private Vs50VillagerReactionVerification() {
    }

    private record ElderFixture(boolean ready, Optional<Villager> spawnedToRemove) {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs50verify", "false"))) {
            return;
        }
        ServerLevel level = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        // 固定NPC照合はhidden sectionを即時に見ない。実機の村滞在に近い状態へするため、
        // 検証開始前に村の生活域だけをFULL化する。
        for (long chunkKey : VillageNpcService.searchAreaFor("village_elder", BlockPos.ZERO).chunkKeys()) {
            int chunkX = net.minecraft.world.level.ChunkPos.getX(chunkKey);
            int chunkZ = net.minecraft.world.level.ChunkPos.getZ(chunkKey);
            VILLAGE_CHUNKS_FORCED_BEFORE.put(chunkKey, level.getForcedChunks().contains(chunkKey));
            level.setChunkForced(chunkX, chunkZ, true);
            level.getChunkSource().getChunk(chunkX, chunkZ, true);
        }
        if (!listenerRegistered) {
            NeoForge.EVENT_BUS.addListener(Vs50VillagerReactionVerification::onVillagerReaction);
            listenerRegistered = true;
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs50verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 20) {
            return;
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    public static void onVillagerReaction(VillagerReactionEvent event) {
        if (Boolean.parseBoolean(System.getProperty("understory.vs50verify", "false"))) {
            EVENTS.add(event.reaction());
        }
    }

    private static void runVerification(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS-50", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            check.expect(false, "国次元が存在する");
            check.finish("vs50");
            return;
        }
        Map<BlockPos, BlockState> blockStatesBefore = new HashMap<>();
        Map<BlockPos, CompoundTag> blockEntitiesBefore = new HashMap<>();
        for (BlockPos pos : List.of(INSIDE_BIN_POS, FAR_BIN_POS, OUTSIDE_BIN_POS)) {
            blockStatesBefore.put(pos, level.getBlockState(pos));
            blockEntitiesBefore.put(pos, saveEntity(level, pos));
        }

        // 実機ワールドで起動しても投棄副作用を残さない。検証用ownerの区画は確定位置だけ先に求め、
        // 共有台帳・配達台帳・座の保管台帳・区画ブロックを検証後へ復元する。
        SharedWorldStateData sharedData = DiscardSiteService.sharedData(server);
        OriginDeliveryData deliveryData = OriginDeliveryService.deliveryData(server);
        TwiceDiscardedData twiceDiscardedData = TwiceDiscardedData.get(server);
        CompoundTag sharedBefore = sharedData.save(new CompoundTag(), level.registryAccess());
        CompoundTag deliveryBefore = deliveryData.save(new CompoundTag(), level.registryAccess());
        CompoundTag twiceDiscardedBefore = twiceDiscardedData.save(new CompoundTag(), level.registryAccess());
        sharedData.clearPlayerDiscardAssignments(PLAYER_UUID);
        BlockPos communalCenter = DiscardHeapService.assignCommunalPlot(server, PLAYER_UUID);
        Map<BlockPos, VerificationWorld.BlockSnapshot> communalBlocksBefore =
                VerificationWorld.snapshotArea(level, communalCenter, 4, -2, 4);
        sharedData.restoreFrom(sharedBefore, level.registryAccess());

        ServerPlayer player = FakePlayerFactory.get(level, new GameProfile(PLAYER_UUID, "vs50_player"));
        player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), PlayerDiscards.EMPTY);
        ElderFixture elderFixture = new ElderFixture(false, Optional.empty());

        try {
            VillagerReactionService.clearRuntimeState();
            EVENTS.clear();
            verifyClassification(check);
            elderFixture = ensureVillageElder(check, level);
            player.setPos(-79.5D, 66.0D, 8.5D);

            if (elderFixture.ready()) {
                // 住人の届かない村内端では発火しない。クールダウンへも乗らないことを後続の宝物発火で確認する。
                discardAt(level, player, FAR_BIN_POS, namedPaper("vs50遠方の紙"));
                check.expect(EVENTS.isEmpty(), "村内でも近くに住人がいなければ反応しない");

                // 村外（漂着浜側）の箱では発火しない。
                discardAt(level, player, OUTSIDE_BIN_POS, new ItemStack(Items.DIRT, 1));
                check.expect(EVENTS.isEmpty(), "村外への投入では反応しない");

                L1TrashBinService.DiscardResult garbage = discardAt(level, player, INSIDE_BIN_POS, new ItemStack(Items.DIRT, 1));
                check.expect(garbage.acceptedCount() == 1, "ガラクタ投入は通常どおり受理される");
                check.expect(sawLine("物持ちだねぇ"), "ガラクタ山へ正典文「物持ちだねぇ」で反応する");

                EVENTS.clear();
                discardAt(level, player, INSIDE_BIN_POS, new ItemStack(Items.DIRT, 1));
                check.expect(EVENTS.isEmpty(), "同一住人・同一反応は60tick内で抑制される");

                discardAt(level, player, INSIDE_BIN_POS, namedPaper("vs50の名付き紙"));
                check.expect(sawLine("こんな物まで…"), "宝物へ正典文「こんな物まで…」で反応する");

                discardAt(level, player, INSIDE_BIN_POS, named(Items.IRON_SWORD, "vs50の呪いの剣"));
                check.expect(sawLine("こ、これは…"), "怖い物へ正典文「こ、これは…」で反応する");

                discardAt(level, player, INSIDE_BIN_POS, new ItemStack(Items.CHEST, 1));
                check.expect(sawLine("デカいのが届いたぞ"), "大きな物へ正典文「デカいのが届いたぞ」で反応する");

                discardAt(level, player, INSIDE_BIN_POS, new ItemStack(Items.DIRT, 8));
                check.expect(sawLine("山が届いたぞ"), "8個以上のまとめて投入へ正典文「山が届いたぞ」で反応する");

                VillagerReactionService.clearRuntimeState();
                discardL2At(level, player, INSIDE_BIN_POS, new ItemStack(Items.DIRT, 1));
                check.expect(sawLine("物持ちだねぇ"), "村内のL2投入でも住人反応が発火する");
            }
        } catch (Exception e) {
            check.expect(false, "検証が例外なく完了する");
            TheUnderstory.LOGGER.error("[VS-50] 検証で例外", e);
        } finally {
            elderFixture.spawnedToRemove().ifPresent(Villager::discard);
            player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), PlayerDiscards.EMPTY);
            VerificationWorld.restoreBlocks(level, communalBlocksBefore);
            sharedData.restoreFrom(sharedBefore, level.registryAccess());
            deliveryData.restoreFrom(deliveryBefore, level.registryAccess());
            twiceDiscardedData.restoreFrom(twiceDiscardedBefore, level.registryAccess());
            for (BlockPos pos : List.of(INSIDE_BIN_POS, FAR_BIN_POS, OUTSIDE_BIN_POS)) {
                restore(level, pos, blockStatesBefore.get(pos), blockEntitiesBefore.get(pos));
            }
            check.expect(sharedData.save(new CompoundTag(), level.registryAccess()).equals(sharedBefore),
                    "検証後に共有台帳を復元する");
            check.expect(deliveryData.save(new CompoundTag(), level.registryAccess()).equals(deliveryBefore),
                    "検証後に由来物配達台帳を復元する");
            check.expect(twiceDiscardedData.save(new CompoundTag(), level.registryAccess()).equals(twiceDiscardedBefore),
                    "検証後に座の保管台帳を復元する");
            restoreVillageChunks(level);
        }
        check.finish("vs50");
    }

    private static void verifyClassification(VerificationChecker check) {
        check.expect(VillagerReactionService.classifyReaction(
                        com.understory.discard.DiscardSiteService.DiscardObjectKind.OVERSIZED, "", 1)
                == VillagerReactionService.ReactionKind.OVERSIZED,
                "分類: 特大物は大きな物反応");
        check.expect(VillagerReactionService.classifyReaction(
                        com.understory.discard.DiscardSiteService.DiscardObjectKind.ORIGIN_OBJECT, "chapter04_unchosen_mine", 1)
                == VillagerReactionService.ReactionKind.SCARY,
                "分類: 第4章アフィニティ由来物は怖い物反応");
        check.expect(VillagerReactionService.classifyReaction(
                        com.understory.discard.DiscardSiteService.DiscardObjectKind.ORIGIN_OBJECT, "chapter02_unread_harbor", 1)
                == VillagerReactionService.ReactionKind.TREASURE,
                "分類: 通常の由来物は宝物反応");
        check.expect(VillagerReactionService.classifyReaction(
                        com.understory.discard.DiscardSiteService.DiscardObjectKind.GARBAGE, "", 8)
                == VillagerReactionService.ReactionKind.BATCH,
                "分類: 8個以上はまとめて投入反応");
        check.expect(VillagerReactionService.classifyReaction(
                        com.understory.discard.DiscardSiteService.DiscardObjectKind.GARBAGE, "", 7)
                == VillagerReactionService.ReactionKind.GARBAGE_PILE,
                "分類: 7個以下の無名通常品はガラクタ山反応");
    }

    private static ElderFixture ensureVillageElder(VerificationChecker check, ServerLevel level) {
        Optional<Position> position = VillageNpcService.placementPosition("understory:chapter01/village/village_elder");
        check.expect(position.isPresent(), "村の長の配置位置を解決できる");
        if (position.isEmpty()) {
            return new ElderFixture(false, Optional.empty());
        }
        BlockPos pos = new BlockPos(position.orElseThrow().x(), position.orElseThrow().y(), position.orElseThrow().z());
        var resolution = VillageNpcService.materialize(
                level,
                "understory:chapter01/village/village_elder",
                "village_elder",
                Optional.of("拾い人の翁"),
                pos,
                false,
                VillageNpcService.searchAreaFor("village_elder", pos));
        check.expect(resolution.entity().isPresent(), "反応する村の長を実体化できる");
        Optional<Villager> spawnedToRemove = resolution.action()
                == com.understory.persistence.PersistentEntityLifecycleService.LifecycleAction.SPAWNED
                ? resolution.entity()
                : Optional.empty();
        return new ElderFixture(resolution.entity().isPresent(), spawnedToRemove);
    }

    private static ItemStack namedPaper(String name) {
        return named(Items.PAPER, name);
    }

    private static ItemStack named(net.minecraft.world.item.Item item, String name) {
        ItemStack stack = new ItemStack(item, 1);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return stack;
    }

    private static L1TrashBinService.DiscardResult discardAt(ServerLevel level, ServerPlayer player, BlockPos pos, ItemStack stack) {
        EVENTS.clear();
        level.setBlock(pos, UnderstoryBlocks.L1_TRASH_BIN.get().defaultBlockState(), 3);
        if (!(level.getBlockEntity(pos) instanceof L1TrashBinBlockEntity bin)) {
            throw new IllegalStateException("L1 block entity not created at " + pos);
        }
        bin.setOwner(PLAYER_UUID, "vs50_player");
        return L1TrashBinService.discard(player, bin, stack);
    }

    private static L1TrashBinService.DiscardResult discardL2At(ServerLevel level, ServerPlayer player, BlockPos pos, ItemStack stack) {
        EVENTS.clear();
        level.setBlock(pos, UnderstoryBlocks.L2_TRASH_BIN.get().defaultBlockState(), 3);
        if (!(level.getBlockEntity(pos) instanceof L2TrashBinBlockEntity bin)) {
            throw new IllegalStateException("L2 block entity not created at " + pos);
        }
        bin.setOwner(PLAYER_UUID, "vs50_player");
        return L1TrashBinService.discard(player, bin, stack);
    }

    private static boolean sawLine(String line) {
        return EVENTS.stream().anyMatch(reaction -> line.equals(reaction.line()));
    }

    private static void restoreVillageChunks(ServerLevel level) {
        for (Map.Entry<Long, Boolean> forced : VILLAGE_CHUNKS_FORCED_BEFORE.entrySet()) {
            level.setChunkForced(net.minecraft.world.level.ChunkPos.getX(forced.getKey()),
                    net.minecraft.world.level.ChunkPos.getZ(forced.getKey()), forced.getValue());
        }
        VILLAGE_CHUNKS_FORCED_BEFORE.clear();
    }

    private static CompoundTag saveEntity(ServerLevel level, BlockPos pos) {
        BlockEntity entity = level.getBlockEntity(pos);
        return entity == null ? null : entity.saveWithFullMetadata(level.registryAccess());
    }

    private static void restore(ServerLevel level, BlockPos pos, BlockState state, CompoundTag entityTag) {
        level.setBlock(pos, state, 3);
        if (entityTag != null && level.getBlockEntity(pos) instanceof BlockEntity entity) {
            entity.loadWithComponents(entityTag, level.registryAccess());
        }
    }
}
