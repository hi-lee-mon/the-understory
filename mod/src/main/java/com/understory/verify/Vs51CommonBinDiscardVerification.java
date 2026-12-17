package com.understory.verify;

import com.mojang.authlib.GameProfile;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.PlayerNomiState;
import com.understory.attachment.PlayerPrologueState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.discard.DiscardHeapService;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementIds;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.salvage.SalvagePickupService;
import com.understory.transfer.VillageCommonBinService;
import com.understory.village.VillageCommonDiscardData;
import com.understory.village.VillageCommonDiscardService;
import com.understory.village.VillageNpcService;
import com.understory.village.VillagerReactionEvent;
import com.understory.village.VillagerReactionService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * VS-51：共同箱の投入受付と共同の捨て場ルーティング。
 * 実行：-Dunderstory.vs51verify=true
 */
public final class Vs51CommonBinDiscardVerification {
    private static final UUID PLAYER_UUID = UUID.fromString("51515151-5151-4551-8551-515151515151");
    private static final UUID OTHER_OWNER_UUID = UUID.fromString("51525152-5152-4552-8552-515251525152");
    private static final List<VillagerReactionService.Reaction> EVENTS = new ArrayList<>();
    private static boolean tickStarted;

    private record ElderFixture(boolean ready, Optional<Villager> spawnedToRemove) {
    }

    private Vs51CommonBinDiscardVerification() {
    }

    public static void onVillagerReaction(VillagerReactionEvent event) {
        if (Boolean.parseBoolean(System.getProperty("understory.vs51verify", "false"))) {
            EVENTS.add(event.reaction());
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs51verify", "false"))) {
            return;
        }
        if (pendingRun != null) {
            finishVerification(pendingRun, event.getServer());
            return;
        }
        if (tickStarted || event.getServer().getTickCount() < 20) {
            return;
        }
        tickStarted = true;
        pendingRun = startVerification(event.getServer());
    }

    private static PendingVerification pendingRun;

    private record PhysicalFixture(Set<UUID> before) {
    }

    private static final class PendingVerification {
        private final VerificationChecker check;
        private final ServerLevel level;
        private final BlockPos binPos;
        private final BlockPos center;
        private final VillageCommonDiscardData commonData;
        private final ContentPlacementData placementData;
        private final CompoundTag commonBefore;
        private final CompoundTag placementsBefore;
        private final Map<BlockPos, VerificationWorld.BlockSnapshot> blocksBefore;
        private final Map<Long, Boolean> forcedBefore = new HashMap<>();
        private final List<SalvageObjectEntity> createdEntities = new ArrayList<>();
        private final ServerPlayer player;
        private final PlayerDiscards discardsBefore;
        private final PlayerNomiState nomiBefore;
        private final PlayerPrologueState prologueBefore;
        private ElderFixture elderFixture = new ElderFixture(false, Optional.empty());
        private PhysicalFixture physicalFixture;

        private PendingVerification(MinecraftServer server, ServerLevel level) {
            this.check = new VerificationChecker("VS-51", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
            this.level = level;
            VillageCommonBinService.ensurePlaced(level);
            this.binPos = VillageCommonBinService.anchorPos();
            this.center = VillageCommonDiscardService.commonDiscardCenter();
            level.getChunkSource().getChunk(center.getX() >> 4, center.getZ() >> 4, true);
            this.commonData = VillageCommonDiscardData.get(server);
            this.placementData = ContentPlacementService.placementData(server);
            this.commonBefore = commonData.save(new CompoundTag(), level.registryAccess());
            this.placementsBefore = placementData.save(new CompoundTag(), level.registryAccess());
            this.blocksBefore = VerificationWorld.snapshotArea(level, center, 3, -2, 4);
            this.player = VerificationPlayers.realPlayer(level, PLAYER_UUID, "vs51_player");
            this.discardsBefore = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
            this.nomiBefore = player.getData(UnderstoryAttachments.PLAYER_NOMI.get());
            this.prologueBefore = player.getData(UnderstoryAttachments.PLAYER_PROLOGUE.get());
        }
    }

    /** 初回tickで世界操作を行い、次tickでentity sectionへ載った実体を評価する。 */
    private static PendingVerification startVerification(MinecraftServer server) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            VerificationChecker check = new VerificationChecker("VS-51", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
            check.expect(false, "国次元が存在する");
            check.finish("vs51");
            return null;
        }

        PendingVerification pending = new PendingVerification(server, level);
        try {
            pending.player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), PlayerDiscards.EMPTY);
            pending.commonData.restoreFrom(new CompoundTag(), level.registryAccess());
            forceVillageChunks(level, pending.forcedBefore);
            prepareIsolatedSite(level, pending.center);
            verifySavedDataRoundTrip(pending.check, level);
            pending.elderFixture = ensureVillageElder(pending.check, level);
            pending.player.setPos(pending.binPos.getX() + 0.5D, pending.binPos.getY() + 1.0D, pending.binPos.getZ() + 2.5D);

            verifyInvitationRejected(pending.check, level, pending.player, pending.binPos, pending.commonData);
            if (pending.elderFixture.ready()) {
                verifyGarbageRouting(pending.check, level, pending.player, pending.binPos, pending.center, pending.commonData);
            }
            pending.physicalFixture = preparePhysicalObjectRouting(
                    pending.check,
                    level,
                    pending.player,
                    pending.binPos,
                    pending.center);
        } catch (Exception e) {
            pending.check.expect(false, "検証 fixture が例外なく完了する");
            TheUnderstory.LOGGER.error("[VS-51] 検証 fixture で例外", e);
        }
        return pending;
    }

    private static void finishVerification(PendingVerification pending, MinecraftServer server) {
        pendingRun = null;
        try {
            if (pending.physicalFixture != null) {
                finishPhysicalObjectRouting(
                        pending.check,
                        pending.level,
                        pending.player,
                        pending.binPos,
                        pending.center,
                        pending.commonData,
                        pending.physicalFixture,
                        pending.createdEntities);
            }
        } catch (Exception e) {
            pending.check.expect(false, "検証の実体評価が例外なく完了する");
            TheUnderstory.LOGGER.error("[VS-51] 実体評価で例外", e);
        } finally {
            pending.elderFixture.spawnedToRemove().ifPresent(Villager::discard);
            for (SalvageObjectEntity entity : pending.createdEntities) {
                if (!entity.isRemoved()) {
                    entity.discard();
                }
            }
            pending.player.getInventory().clearContent();
            pending.player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), pending.discardsBefore);
            pending.player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), pending.nomiBefore);
            pending.player.setData(UnderstoryAttachments.PLAYER_PROLOGUE.get(), pending.prologueBefore);
            VerificationWorld.restoreBlocks(pending.level, pending.blocksBefore);
            pending.commonData.restoreFrom(pending.commonBefore, pending.level.registryAccess());
            pending.placementData.restoreFrom(pending.placementsBefore, pending.level.registryAccess());
            restoreVillageChunks(pending.level, pending.forcedBefore);
            VillagerReactionService.clearRuntimeState();
            EVENTS.clear();

            pending.check.expect(pending.commonData.save(new CompoundTag(), pending.level.registryAccess()).equals(pending.commonBefore),
                    "検証後に共同の捨て場台帳を復元する");
            pending.check.expect(pending.placementData.save(new CompoundTag(), pending.level.registryAccess()).equals(pending.placementsBefore),
                    "検証後に配置台帳を復元する");
        }
        pending.check.finish("vs51");
    }

    private static void verifySavedDataRoundTrip(VerificationChecker check, ServerLevel level) {
        VillageCommonDiscardData probe = VillageCommonDiscardData.create();
        probe.recordGarbage(PLAYER_UUID, "vs51_player", "soil", 7);
        probe.recordPhysical(PLAYER_UUID, "vs51_player", 2);
        probe.recordAggregatePlacement(new BlockPos(1, 2, 3), "soil");
        CompoundTag saved = probe.save(new CompoundTag(), level.registryAccess());
        VillageCommonDiscardData loaded = VillageCommonDiscardData.load(saved, level.registryAccess());
        check.expect(loaded.contribution(PLAYER_UUID).aggregateCount("soil") == 7
                        && loaded.contribution(PLAYER_UUID).physicalCount() == 2
                        && loaded.contribution(PLAYER_UUID).totalCount() == 9
                        && "soil".equals(loaded.aggregatePlacements().get(new BlockPos(1, 2, 3).asLong())),
                "共同の捨て場台帳が所有者別の集約量と実物量・生成位置を保存往復できる");
    }

    private static void verifyInvitationRejected(
            VerificationChecker check,
            ServerLevel level,
            ServerPlayer player,
            BlockPos binPos,
            VillageCommonDiscardData data) {
        ItemStack invitation = new ItemStack(UnderstoryItems.INVITATION_CARD.get(), 1);
        useCommonBin(level, player, binPos, invitation);
        check.expect(invitation.getCount() == 1 && data.contributions().isEmpty(),
                "招待状は固定所持品なので共同箱へ預けられない");
    }

    private static void verifyGarbageRouting(
            VerificationChecker check,
            ServerLevel level,
            ServerPlayer player,
            BlockPos binPos,
            BlockPos center,
            VillageCommonDiscardData data) {
        VillagerReactionService.clearRuntimeState();
        EVENTS.clear();

        BlockPos decoyPos = center.offset(-1, 0, 0);
        level.setBlock(decoyPos, Blocks.COARSE_DIRT.defaultBlockState(), 3);
        ItemStack first = new ItemStack(Items.DIRT, 1);
        useCommonBin(level, player, binPos, first);
        boolean firstAccepted = first.isEmpty()
                && data.contribution(PLAYER_UUID).aggregateCount("soil") == 1
                && countAggregateBlocks(level, data, "soil") == 1;
        check.expect(firstAccepted, "通常ガラクタは共同の捨て場の土くれ景観へ集約される");
        check.expect(!data.aggregatePlacements().containsKey(decoyPos.asLong())
                        && level.getBlockState(decoyPos).is(Blocks.COARSE_DIRT),
                "プレイヤー設置の同種blockを生成済みの山と取り違えない");
        check.expect(EVENTS.stream().anyMatch(reaction -> "物持ちだねぇ".equals(reaction.line())),
                "共同箱投入がSER10の村イベント機構へ接続される");

        ItemStack second = new ItemStack(Items.DIRT, 1);
        useCommonBin(level, player, binPos, second);
        check.expect(second.isEmpty()
                        && data.contribution(PLAYER_UUID).aggregateCount("soil") == 2
                        && countAggregateBlocks(level, data, "soil") == 1,
                "少量の追加投入は累積閾値まで同じ山へ収束する");

        ItemStack batch = new ItemStack(Items.DIRT, 6);
        useCommonBin(level, player, binPos, batch);
        check.expect(batch.isEmpty()
                        && data.contribution(PLAYER_UUID).aggregateCount("soil") == 8
                        && countAggregateBlocks(level, data, "soil") == 2,
                "累積8個で共同の捨て場の景観が2ブロックへ育つ");

        PlayerDiscards discards = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        check.expect(!discards.hasEverDiscarded()
                        && !discards.invitationTriggers().primaryTriggered()
                        && !discards.invitationTriggers().fallbackPending()
                        && !discards.invitationTriggers().fallbackTriggered(),
                "共同箱投入は個人投棄履歴・招待状トリガーへ記録しない");
    }

    private static PhysicalFixture preparePhysicalObjectRouting(
            VerificationChecker check,
            ServerLevel level,
            ServerPlayer player,
            BlockPos binPos,
            BlockPos center) {
        Set<UUID> before = commonObjectIds(level, center);
        ItemStack namedPaper = new ItemStack(Items.PAPER, 1);
        namedPaper.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("vs51の名付き紙"));
        useCommonBin(level, player, binPos, namedPaper);
        ItemStack identicalPaper = new ItemStack(Items.PAPER, 1);
        identicalPaper.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("vs51の名付き紙"));
        useCommonBin(level, player, binPos, identicalPaper);
        check.expect(namedPaper.isEmpty() && identicalPaper.isEmpty(),
                "名付きの個別物の投入を受け付ける");

        ItemStack distinctPaper = new ItemStack(Items.PAPER, 1);
        distinctPaper.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("vs51の別名の紙"));
        useCommonBin(level, player, binPos, distinctPaper);
        check.expect(distinctPaper.isEmpty(), "内容の違う個別物の投入を受け付ける");

        ItemStack foreignPaper = new ItemStack(Items.PAPER, 1);
        foreignPaper.set(UnderstoryDataComponents.ORIGIN.get(), OriginData.of(
                OTHER_OWNER_UUID,
                "vs51_other",
                "現実",
                "origin_object",
                "別所有者の検証用紙"));
        useCommonBin(level, player, binPos, foreignPaper);
        check.expect(foreignPaper.isEmpty(), "既存の由来を持つ個別物の投入を受け付ける");
        return new PhysicalFixture(before);
    }

    private static void finishPhysicalObjectRouting(
            VerificationChecker check,
            ServerLevel level,
            ServerPlayer player,
            BlockPos binPos,
            BlockPos center,
            VillageCommonDiscardData data,
            PhysicalFixture fixture,
            List<SalvageObjectEntity> createdEntities) {
        List<SalvageObjectEntity> created = newCommonObjects(level, center, fixture.before());
        createdEntities.addAll(created);
        check.expect(created.size() == 3,
                "投入した3系統の実物がvisible entity storageから走査できる");

        SalvageObjectEntity merged = null;
        SalvageObjectEntity distinct = null;
        SalvageObjectEntity foreign = null;
        for (SalvageObjectEntity entity : created) {
            ItemStack carried = entity.carriedItem();
            OriginData origin = carried.get(UnderstoryDataComponents.ORIGIN.get());
            if (carried.getCount() == 2 && ownerMatches(origin, PLAYER_UUID)) {
                merged = entity;
            } else if (ownerMatches(origin, OTHER_OWNER_UUID)) {
                foreign = entity;
            } else if (carried.getCount() == 1 && ownerMatches(origin, PLAYER_UUID)) {
                distinct = entity;
            }
        }

        check.expect(merged != null, "名付きの個別物は集約されず共同の捨て場へ実物で届く");
        if (merged != null) {
            ItemStack carried = merged.carriedItem();
            OriginData origin = carried.get(UnderstoryDataComponents.ORIGIN.get());
            check.expect(origin != null
                            && origin.ownerUuid().map(PLAYER_UUID::equals).orElse(false)
                            && "vs51_player".equals(origin.ownerName()),
                    "由来の無い個別物には投入者の由来が付く");
            check.expect(carried.getCount() == 2,
                    "同一内容の実物は表示実体を増やさず1束へ収束する");
        }

        check.expect(distinct != null, "内容の違う実物は別の表示実体として残る");
        if (merged != null && distinct != null) {
            double horizontalDistance = Math.hypot(distinct.getX() - merged.getX(), distinct.getZ() - merged.getZ());
            check.expect(horizontalDistance > 0.35D || Math.abs(distinct.getY() - merged.getY()) > 0.4D,
                    "別々の実物は同じ見た目位置へ重ならない");
        }

        check.expect(foreign != null
                        && ownerMatches(foreign.carriedItem().get(UnderstoryDataComponents.ORIGIN.get()), OTHER_OWNER_UUID),
                "既存の由来は共同箱へ入れても投入者で上書きしない");

        if (merged != null) {
            boolean picked = SalvagePickupService.tryPickup(player, merged);
            boolean originKept = picked && player.getInventory().items.stream()
                    .filter(stack -> stack.is(Items.PAPER))
                    .map(stack -> stack.get(UnderstoryDataComponents.ORIGIN.get()))
                    .anyMatch(pickedOrigin -> pickedOrigin != null
                            && pickedOrigin.ownerUuid().map(PLAYER_UUID::equals).orElse(false));
            check.expect(originKept, "共同の捨て場の実物は由来を保ったまま拾える");
        }

        BlockPos crowdedPilePos = center.offset(-1, 0, 1);
        SalvageObjectEntity activeObject = distinct != null ? distinct : foreign;
        if (activeObject != null) {
            activeObject.setPos(crowdedPilePos.getX() + 0.5D, crowdedPilePos.getY() + 0.18D, crowdedPilePos.getZ() + 0.5D);
        }
        ItemStack expansion = new ItemStack(Items.DIRT, 24);
        useCommonBin(level, player, binPos, expansion);
        check.expect(expansion.isEmpty()
                        && data.contribution(PLAYER_UUID).aggregateCount("soil") == 32
                        && countAggregateBlocks(level, data, "soil") == 3,
                "累積32個で共同の捨て場の景観が3ブロックへ育つ");
        check.expect(activeObject != null && !level.getBlockState(crowdedPilePos).is(Blocks.COARSE_DIRT),
                "集約景観は置かれた実物を飲み込まない");
        check.expect(data.contribution(PLAYER_UUID).physicalCount() == 4,
                "実物配送量は所有者別の共有台帳へ記録される");
    }

    private static boolean ownerMatches(OriginData origin, UUID owner) {
        return origin != null && origin.ownerUuid().map(owner::equals).orElse(false);
    }

    private static void useCommonBin(ServerLevel level, ServerPlayer player, BlockPos binPos, ItemStack held) {
        level.getBlockState(binPos).useItemOn(
                held,
                level,
                player,
                InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(binPos), Direction.UP, binPos, false));
    }

    private static void prepareIsolatedSite(ServerLevel level, BlockPos center) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                BlockPos pos = center.offset(dx, 0, dz);
                if (DiscardHeapService.aggregateCategoryOfBlock(level.getBlockState(pos)).isPresent()) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                }
                BlockPos below = center.offset(dx, -1, dz);
                if (level.isEmptyBlock(below) || level.getBlockState(below).canBeReplaced()) {
                    level.setBlock(below, Blocks.COARSE_DIRT.defaultBlockState(), 3);
                }
            }
        }
    }

    private static int countAggregateBlocks(ServerLevel level, VillageCommonDiscardData data, String category) {
        int count = 0;
        for (java.util.Map.Entry<Long, String> placement : data.aggregatePlacements().entrySet()) {
            if (!category.equals(placement.getValue())) {
                continue;
            }
            if (DiscardHeapService.aggregateCategoryOfBlock(level.getBlockState(BlockPos.of(placement.getKey())))
                    .map(category::equals)
                    .orElse(false)) {
                count++;
            }
        }
        return count;
    }

    private static Set<UUID> commonObjectIds(ServerLevel level, BlockPos center) {
        Set<UUID> ids = new HashSet<>();
        for (SalvageObjectEntity entity : commonObjects(level, center)) {
            ids.add(entity.getUUID());
        }
        return ids;
    }

    private static List<SalvageObjectEntity> newCommonObjects(ServerLevel level, BlockPos center, Set<UUID> before) {
        List<SalvageObjectEntity> created = new ArrayList<>();
        for (SalvageObjectEntity entity : commonObjects(level, center)) {
            if (!before.contains(entity.getUUID())) {
                created.add(entity);
            }
        }
        return created;
    }

    private static List<SalvageObjectEntity> commonObjects(ServerLevel level, BlockPos center) {
        return level.getEntitiesOfClass(
                SalvageObjectEntity.class,
                new AABB(center).inflate(4.0D, 3.0D, 4.0D),
                entity -> ContentPlacementIds.isCommonDiscardObject(entity.placementId()) && !entity.isRemoved());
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

    private static void forceVillageChunks(ServerLevel level, Map<Long, Boolean> forcedBefore) {
        for (long chunkKey : VillageNpcService.searchAreaFor("village_elder", BlockPos.ZERO).chunkKeys()) {
            int chunkX = net.minecraft.world.level.ChunkPos.getX(chunkKey);
            int chunkZ = net.minecraft.world.level.ChunkPos.getZ(chunkKey);
            forcedBefore.put(chunkKey, level.getForcedChunks().contains(chunkKey));
            level.setChunkForced(chunkX, chunkZ, true);
            level.getChunkSource().getChunk(chunkX, chunkZ, true);
        }
    }

    private static void restoreVillageChunks(ServerLevel level, Map<Long, Boolean> forcedBefore) {
        for (Map.Entry<Long, Boolean> forced : forcedBefore.entrySet()) {
            level.setChunkForced(
                    net.minecraft.world.level.ChunkPos.getX(forced.getKey()),
                    net.minecraft.world.level.ChunkPos.getZ(forced.getKey()),
                    forced.getValue());
        }
    }
}
