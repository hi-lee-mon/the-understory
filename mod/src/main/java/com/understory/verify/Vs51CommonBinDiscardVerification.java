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
        if (!Boolean.parseBoolean(System.getProperty("understory.vs51verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 20) {
            return;
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    private static void runVerification(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS-51", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            check.expect(false, "国次元が存在する");
            check.finish("vs51");
            return;
        }

        VillageCommonBinService.ensurePlaced(level);
        BlockPos binPos = VillageCommonBinService.anchorPos();
        BlockPos center = VillageCommonDiscardService.commonDiscardCenter();
        level.getChunkSource().getChunk(center.getX() >> 4, center.getZ() >> 4, true);

        VillageCommonDiscardData commonData = VillageCommonDiscardData.get(server);
        ContentPlacementData placementData = ContentPlacementService.placementData(server);
        CompoundTag commonBefore = commonData.save(new CompoundTag(), level.registryAccess());
        CompoundTag placementsBefore = placementData.save(new CompoundTag(), level.registryAccess());
        Map<BlockPos, VerificationWorld.BlockSnapshot> blocksBefore =
                VerificationWorld.snapshotArea(level, center, 3, -2, 4);
        Map<Long, Boolean> forcedBefore = new HashMap<>();
        List<SalvageObjectEntity> createdEntities = new ArrayList<>();
        ElderFixture elderFixture = new ElderFixture(false, Optional.empty());

        ServerPlayer player = VerificationPlayers.realPlayer(level, PLAYER_UUID, "vs51_player");
        PlayerDiscards discardsBefore = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        PlayerNomiState nomiBefore = player.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        PlayerPrologueState prologueBefore = player.getData(UnderstoryAttachments.PLAYER_PROLOGUE.get());

        try {
            player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), PlayerDiscards.EMPTY);
            commonData.restoreFrom(new CompoundTag(), level.registryAccess());
            forceVillageChunks(level, forcedBefore);
            prepareIsolatedSite(level, center);
            verifySavedDataRoundTrip(check, level);
            elderFixture = ensureVillageElder(check, level);
            player.setPos(binPos.getX() + 0.5D, binPos.getY() + 1.0D, binPos.getZ() + 2.5D);

            verifyInvitationRejected(check, level, player, binPos, commonData);
            if (elderFixture.ready()) {
                verifyGarbageRouting(check, level, player, binPos, center, commonData);
            }
            verifyPhysicalObjectRouting(check, level, player, binPos, center, commonData, createdEntities);
        } catch (Exception e) {
            check.expect(false, "検証が例外なく完了する");
            TheUnderstory.LOGGER.error("[VS-51] 検証で例外", e);
        } finally {
            elderFixture.spawnedToRemove().ifPresent(Villager::discard);
            for (SalvageObjectEntity entity : createdEntities) {
                if (!entity.isRemoved()) {
                    entity.discard();
                }
            }
            player.getInventory().clearContent();
            player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), discardsBefore);
            player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), nomiBefore);
            player.setData(UnderstoryAttachments.PLAYER_PROLOGUE.get(), prologueBefore);
            VerificationWorld.restoreBlocks(level, blocksBefore);
            commonData.restoreFrom(commonBefore, level.registryAccess());
            placementData.restoreFrom(placementsBefore, level.registryAccess());
            restoreVillageChunks(level, forcedBefore);
            VillagerReactionService.clearRuntimeState();
            EVENTS.clear();

            check.expect(commonData.save(new CompoundTag(), level.registryAccess()).equals(commonBefore),
                    "検証後に共同の捨て場台帳を復元する");
            check.expect(placementData.save(new CompoundTag(), level.registryAccess()).equals(placementsBefore),
                    "検証後に配置台帳を復元する");
        }
        check.finish("vs51");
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

    private static void verifyPhysicalObjectRouting(
            VerificationChecker check,
            ServerLevel level,
            ServerPlayer player,
            BlockPos binPos,
            BlockPos center,
            VillageCommonDiscardData data,
            List<SalvageObjectEntity> createdEntities) {
        Set<UUID> before = commonObjectIds(level, center);
        ItemStack namedPaper = new ItemStack(Items.PAPER, 1);
        namedPaper.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("vs51の名付き紙"));
        useCommonBin(level, player, binPos, namedPaper);
        ItemStack identicalPaper = new ItemStack(Items.PAPER, 1);
        identicalPaper.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("vs51の名付き紙"));
        useCommonBin(level, player, binPos, identicalPaper);
        List<SalvageObjectEntity> created = newCommonObjects(level, center, before);
        check.expect(namedPaper.isEmpty() && identicalPaper.isEmpty() && created.size() == 1,
                "名付きの個別物は集約されず共同の捨て場へ実物で届く");
        if (created.size() == 1) {
            SalvageObjectEntity entity = created.getFirst();
            createdEntities.add(entity);
            ItemStack carried = entity.carriedItem();
            OriginData origin = carried.get(UnderstoryDataComponents.ORIGIN.get());
            check.expect(origin != null
                            && origin.ownerUuid().map(PLAYER_UUID::equals).orElse(false)
                            && "vs51_player".equals(origin.ownerName()),
                    "由来の無い個別物には投入者の由来が付く");
            check.expect(carried.getCount() == 2,
                    "同一内容の実物は表示実体を増やさず1束へ収束する");

            ItemStack distinctPaper = new ItemStack(Items.PAPER, 1);
            distinctPaper.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("vs51の別名の紙"));
            useCommonBin(level, player, binPos, distinctPaper);
            List<SalvageObjectEntity> afterDistinct = newCommonObjects(level, center, before);
            SalvageObjectEntity distinct = afterDistinct.stream()
                    .filter(candidate -> !candidate.getUUID().equals(entity.getUUID()))
                    .findFirst()
                    .orElse(null);
            check.expect(distinctPaper.isEmpty() && afterDistinct.size() == 2 && distinct != null,
                    "内容の違う実物は別の表示実体として残る");
            if (distinct != null) {
                createdEntities.add(distinct);
                double horizontalDistance = Math.hypot(distinct.getX() - entity.getX(), distinct.getZ() - entity.getZ());
                check.expect(horizontalDistance > 0.35D || Math.abs(distinct.getY() - entity.getY()) > 0.4D,
                        "別々の実物は同じ見た目位置へ重ならない");
            }

            boolean picked = SalvagePickupService.tryPickup(player, entity);
            boolean originKept = picked && player.getInventory().items.stream()
                    .filter(stack -> stack.is(Items.PAPER))
                    .map(stack -> stack.get(UnderstoryDataComponents.ORIGIN.get()))
                    .anyMatch(pickedOrigin -> pickedOrigin != null
                            && pickedOrigin.ownerUuid().map(PLAYER_UUID::equals).orElse(false));
            check.expect(originKept, "共同の捨て場の実物は由来を保ったまま拾える");
        }

        Set<UUID> beforeExistingOrigin = commonObjectIds(level, center);
        ItemStack foreignPaper = new ItemStack(Items.PAPER, 1);
        foreignPaper.set(UnderstoryDataComponents.ORIGIN.get(), OriginData.of(
                OTHER_OWNER_UUID,
                "vs51_other",
                "現実",
                "origin_object",
                "別所有者の検証用紙"));
        useCommonBin(level, player, binPos, foreignPaper);
        List<SalvageObjectEntity> foreignCreated = newCommonObjects(level, center, beforeExistingOrigin);
        boolean preserved = foreignCreated.size() == 1
                && foreignCreated.getFirst().carriedItem().get(UnderstoryDataComponents.ORIGIN.get()) != null
                && foreignCreated.getFirst().carriedItem().get(UnderstoryDataComponents.ORIGIN.get())
                        .ownerUuid().map(OTHER_OWNER_UUID::equals).orElse(false);
        check.expect(preserved, "既存の由来は共同箱へ入れても投入者で上書きしない");
        createdEntities.addAll(foreignCreated);

        BlockPos crowdedPilePos = center.offset(-1, 0, 1);
        SalvageObjectEntity activeObject = createdEntities.stream()
                .filter(entity -> !entity.isRemoved())
                .findFirst()
                .orElse(null);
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
