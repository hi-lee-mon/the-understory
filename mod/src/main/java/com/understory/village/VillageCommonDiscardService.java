package com.understory.village;

import com.understory.attachment.DiscardClassification;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.discard.DiscardHeapService;
import com.understory.discard.DiscardSiteService;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.salvage.ContentPlacementIds;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.trashbin.L1TrashBinService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Issue #360：村の共同箱から共同の捨て場への公共再配置。
 * 現実→国への新規投棄ではないため、個人投棄履歴・招待状・返礼へは接続しない。
 */
public final class VillageCommonDiscardService {
    /** 同tick連続投入ではentity sectionへまだ載らないことがあるため、直近実体だけを弱参照で橋渡しする。 */
    private static final List<WeakReference<SalvageObjectEntity>> RECENT_PHYSICAL_OBJECTS = new ArrayList<>();
    private static final ResourceLocation DRIFT_BEACH = ResourceLocation.fromNamespaceAndPath("understory", "drift_beach");
    private static final String COMMON_DISCARD_ANCHOR = "village_common_discard_plot";
    private static final int[][] PILE_OFFSETS = {
            {-1, 0}, {1, 0}, {0, 1}, {-1, 1}, {1, 1}, {-1, -1}, {1, -1},
            {-2, 0}, {2, 0}, {0, 2}, {-2, 1}, {2, 1}, {-2, -1}, {2, -1},
            {-1, 2}, {1, 2}, {0, -2}, {-1, -2}, {1, -2}, {-2, 2}, {2, 2}
    };
    private static final String[] CATEGORY_ORDER = {"wood", "soil", "stone", "fiber", "misc"};

    public record CommonDiscardResult(
            String itemId,
            int acceptedCount,
            DiscardSiteService.DiscardObjectKind kind,
            String chapterAffinity,
            boolean physicalObject,
            int aggregateBlocksPlaced,
            String placementId,
            Optional<VillagerReactionService.Reaction> reaction) {
    }

    private record SpawnedObject(String placementId, SalvageObjectEntity entity) {
    }

    private VillageCommonDiscardService() {
    }

    public static CommonDiscardResult discard(ServerPlayer player, BlockPos binPos, ItemStack stack) {
        if (stack.isEmpty() || stack.is(UnderstoryItems.INVITATION_CARD.get())) {
            return emptyResult();
        }
        ServerLevel level = player.serverLevel();
        if (!level.dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return emptyResult();
        }

        DiscardSiteService.DiscardObjectKind kind = L1TrashBinService.classify(stack);
        String itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        int count = stack.getCount();
        String affinity = L1TrashBinService.chapterAffinity(stack, kind);
        BlockPos center = commonDiscardCenter();
        level.getChunkSource().getChunk(center.getX() >> 4, center.getZ() >> 4, true);
        VillageCommonDiscardData data = VillageCommonDiscardData.get(player.server);

        boolean physicalObject = kind != DiscardSiteService.DiscardObjectKind.GARBAGE;
        int aggregateBlocksPlaced = 0;
        String placementId = "";
        if (physicalObject) {
            Optional<SpawnedObject> spawned = spawnPhysicalObject(level, center, player, stack, kind);
            if (spawned.isEmpty()) {
                return emptyResult();
            }
            placementId = spawned.orElseThrow().placementId();
            data.recordPhysical(player.getUUID(), player.getGameProfile().getName(), count);
        } else {
            String category = DiscardClassification.heapCategoryOf(itemId);
            data.recordGarbage(player.getUUID(), player.getGameProfile().getName(), category, count);
            aggregateBlocksPlaced = syncAggregateHeap(level, center, data);
        }

        Optional<VillagerReactionService.Reaction> reaction = VillagerReactionService.onPlayerDiscard(
                level,
                binPos,
                kind,
                affinity,
                count);
        level.playSound(null, center, com.understory.sound.UnderstorySoundEvents.WORLD_BIN_ARRIVE.get(),
                SoundSource.BLOCKS, 0.55F, 0.9F);
        return new CommonDiscardResult(
                itemId,
                count,
                kind,
                affinity,
                physicalObject,
                aggregateBlocksPlaced,
                placementId,
                reaction);
    }

    /** 共同の捨て場の中心にある堆肥桶の高さ。景観・実物ともこの層を基準に置く。 */
    public static BlockPos commonDiscardCenter() {
        ReefLayoutDefinition beach = UnderstoryContentManager.reefLayout(DRIFT_BEACH);
        LayoutAnchor anchor = beach == null ? null : beach.anchor(COMMON_DISCARD_ANCHOR);
        if (anchor == null) {
            throw new IllegalStateException("共同の捨て場アンカーがありません: " + COMMON_DISCARD_ANCHOR);
        }
        return new BlockPos(anchor.position().x(), anchor.position().y() + 1, anchor.position().z());
    }

    /**
     * 累積の共有台帳から不足分だけを置く。一度置いた景観を増やしすぎず、
     * 誰かが崩しても次の投入で共同の山として修復されるようにする。
     */
    private static int syncAggregateHeap(ServerLevel level, BlockPos center, VillageCommonDiscardData data) {
        Map<String, Integer> totals = data.aggregateTotals();
        Map<String, Integer> presentCounts = new LinkedHashMap<>();
        for (String category : CATEGORY_ORDER) {
            presentCounts.put(category, 0);
        }
        Map<Long, String> placements = new LinkedHashMap<>(data.aggregatePlacements());
        for (Map.Entry<Long, String> placement : placements.entrySet()) {
            BlockPos pos = BlockPos.of(placement.getKey());
            Optional<String> present = DiscardHeapService.aggregateCategoryOfBlock(level.getBlockState(pos));
            if (present.isPresent() && present.orElseThrow().equals(placement.getValue())) {
                presentCounts.put(placement.getValue(), presentCounts.getOrDefault(placement.getValue(), 0) + 1);
            }
        }

        int placed = 0;
        for (Map.Entry<Long, String> placement : placements.entrySet()) {
            String category = placement.getValue();
            int desired = DiscardHeapService.aggregateBlockCount(totals.getOrDefault(category, 0));
            if (presentCounts.getOrDefault(category, 0) >= desired) {
                continue;
            }
            Optional<Block> block = DiscardHeapService.aggregateBlockForCategory(category);
            BlockPos pos = BlockPos.of(placement.getKey());
            if (block.isEmpty() || !canPlaceAggregate(level, pos) || aggregatePositionOccupied(level, center, pos)) {
                continue;
            }
            if (level.setBlock(pos, block.orElseThrow().defaultBlockState(), 3)) {
                presentCounts.put(category, presentCounts.getOrDefault(category, 0) + 1);
                placed++;
            }
        }

        for (String category : CATEGORY_ORDER) {
            int desired = DiscardHeapService.aggregateBlockCount(totals.getOrDefault(category, 0));
            int remaining = desired - presentCounts.getOrDefault(category, 0);
            if (remaining <= 0) {
                continue;
            }
            Optional<Block> block = DiscardHeapService.aggregateBlockForCategory(category);
            if (block.isEmpty()) {
                continue;
            }
            for (int[] offset : PILE_OFFSETS) {
                if (remaining <= 0) {
                    break;
                }
                BlockPos pos = center.offset(offset[0], 0, offset[1]);
                if (placements.containsKey(pos.asLong()) || !canPlaceAggregate(level, pos) || aggregatePositionOccupied(level, center, pos)) {
                    continue;
                }
                if (level.setBlock(pos, block.orElseThrow().defaultBlockState(), 3)) {
                    data.recordAggregatePlacement(pos, category);
                    placements.put(pos.asLong(), category);
                    presentCounts.put(category, presentCounts.getOrDefault(category, 0) + 1);
                    placed++;
                    remaining--;
                }
            }
        }
        return placed;
    }


    private static boolean aggregatePositionOccupied(ServerLevel level, BlockPos center, BlockPos pos) {
        return entityOccupiesBlockSpace(level, pos)
                || objectPositionOccupied(level, center, pos.getX() + 0.5D, pos.getY() + 0.18D, pos.getZ() + 0.5D);
    }

    /** 住人・プレイヤー・落下物はblockを占有しないため、自動生成blockが割り込む前に実体の占有を見る。 */
    private static boolean entityOccupiesBlockSpace(ServerLevel level, BlockPos pos) {
        return !level.getEntities(null, new net.minecraft.world.phys.AABB(pos)).isEmpty();
    }

    private static boolean canPlaceAggregate(ServerLevel level, BlockPos pos) {
        BlockState current = level.getBlockState(pos);
        if (!level.isEmptyBlock(pos) && !current.canBeReplaced()) {
            return false;
        }
        return !level.getBlockState(pos.below()).getCollisionShape(level, pos.below()).isEmpty();
    }

    private static Optional<SpawnedObject> spawnPhysicalObject(
            ServerLevel level,
            BlockPos center,
            ServerPlayer player,
            ItemStack source,
            DiscardSiteService.DiscardObjectKind kind) {
        ItemStack display = source.copy();
        display.remove(UnderstoryDataComponents.SALVAGE_OBJECT.get());
        display.remove(UnderstoryDataComponents.ORIGIN_DELIVERY_STATE.get());
        if (!display.has(UnderstoryDataComponents.ORIGIN.get())) {
            display.set(UnderstoryDataComponents.ORIGIN.get(), OriginData.of(
                    player.getUUID(),
                    player.getGameProfile().getName(),
                    "拾い人の村",
                    L1TrashBinService.originType(kind),
                    "共同箱から共同の捨て場へ届いた物"));
        }

        Optional<SalvageObjectEntity> mergeable = findMergeablePhysicalObject(level, center, display);
        if (mergeable.isPresent()) {
            SalvageObjectEntity entity = mergeable.orElseThrow();
            ItemStack carried = entity.carriedItem();
            carried.grow(display.getCount());
            entity.configure(entity.placementId(), entity.layer(), entity.lorePageId(), entity.targetUuid(), carried);
            return Optional.of(new SpawnedObject(entity.placementId(), entity));
        }

        String placementId = ContentPlacementIds.COMMON_DISCARD_OBJECT_PREFIX + UUID.randomUUID();
        double[] position = objectPosition(level, center, placementId);
        SalvageObjectEntity entity = new SalvageObjectEntity(com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), level);
        entity.setPos(position[0], position[1], position[2]);
        entity.configure(placementId, SalvageObjectData.WORLD_UNIQUE, Optional.empty(), Optional.empty(), display);
        if (!level.addFreshEntity(entity)) {
            entity.discard();
            return Optional.empty();
        }
        RECENT_PHYSICAL_OBJECTS.add(new WeakReference<>(entity));
        return Optional.of(new SpawnedObject(placementId, entity));
    }

    /** 同じ表示内容の実物を無限に並べない。完全一致だけを1束へ畳み、名や由来が違う物は個別のまま残す。 */
    private static Optional<SalvageObjectEntity> findMergeablePhysicalObject(ServerLevel level, BlockPos center, ItemStack display) {
        Iterator<WeakReference<SalvageObjectEntity>> recent = RECENT_PHYSICAL_OBJECTS.iterator();
        while (recent.hasNext()) {
            SalvageObjectEntity entity = recent.next().get();
            if (entity == null || entity.isRemoved() || entity.level() != level) {
                recent.remove();
                continue;
            }
            ItemStack carried = entity.carriedItem();
            int mergedCount = carried.getCount() + display.getCount();
            if (!carried.isEmpty()
                    && sameDisplayContent(carried, display)
                    && mergedCount <= carried.getMaxStackSize()) {
                return Optional.of(entity);
            }
        }
        for (SalvageObjectEntity entity : level.getEntitiesOfClass(
                SalvageObjectEntity.class,
                new net.minecraft.world.phys.AABB(center).inflate(4.0D, 3.0D, 4.0D),
                candidate -> ContentPlacementIds.isCommonDiscardObject(candidate.placementId()) && !candidate.isRemoved())) {
            ItemStack carried = entity.carriedItem();
            int mergedCount = carried.getCount() + display.getCount();
            if (!carried.isEmpty()
                    && sameDisplayContent(carried, display)
                    && mergedCount <= carried.getMaxStackSize()) {
                return Optional.of(entity);
            }
        }
        return Optional.empty();
    }

    /** 配置実体の識別子だけを除き、名・由来・その他の物品内容が同じかを見る。 */
    private static boolean sameDisplayContent(ItemStack left, ItemStack right) {
        if (!ItemStack.isSameItem(left, right)) {
            return false;
        }
        ItemStack leftContent = left.copy();
        ItemStack rightContent = right.copy();
        leftContent.remove(UnderstoryDataComponents.SALVAGE_OBJECT.get());
        rightContent.remove(UnderstoryDataComponents.SALVAGE_OBJECT.get());
        return ItemStack.isSameItemSameComponents(leftContent, rightContent);
    }

    private static double[] objectPosition(ServerLevel level, BlockPos center, String placementId) {
        int start = Math.floorMod(placementId.hashCode(), PILE_OFFSETS.length);
        for (int index = 0; index < PILE_OFFSETS.length; index++) {
            int[] offset = PILE_OFFSETS[(start + index) % PILE_OFFSETS.length];
            for (int dy = 0; dy <= 2; dy++) {
                BlockPos pos = center.offset(offset[0], dy, offset[1]);
                double x = pos.getX() + 0.5D;
                double y = pos.getY() + 0.18D;
                double z = pos.getZ() + 0.5D;
                if (level.isEmptyBlock(pos) && level.isEmptyBlock(pos.above())
                        && !entityOccupiesBlockSpace(level, pos)
                        && !objectPositionOccupied(level, center, x, y, z)) {
                    return new double[]{x, y, z};
                }
            }
        }
        BlockPos fallback = center.above(2);
        return new double[]{fallback.getX() + 0.5D, fallback.getY() + 0.18D, fallback.getZ() + 0.5D};
    }

    /** 実体はblockを占有しないため、表示実体同士の重なりは実体位置で見る。 */
    private static boolean objectPositionOccupied(ServerLevel level, BlockPos center, double x, double y, double z) {
        for (SalvageObjectEntity entity : level.getEntitiesOfClass(
                SalvageObjectEntity.class,
                new net.minecraft.world.phys.AABB(center).inflate(4.0D, 4.0D, 4.0D),
                candidate -> ContentPlacementIds.isCommonDiscardObject(candidate.placementId()) && !candidate.isRemoved())) {
            if (Math.abs(entity.getX() - x) < 0.36D
                    && Math.abs(entity.getY() - y) < 0.42D
                    && Math.abs(entity.getZ() - z) < 0.36D) {
                return true;
            }
        }
        for (WeakReference<SalvageObjectEntity> reference : RECENT_PHYSICAL_OBJECTS) {
            SalvageObjectEntity entity = reference.get();
            if (entity != null && !entity.isRemoved()
                    && Math.abs(entity.getX() - x) < 0.36D
                    && Math.abs(entity.getY() - y) < 0.42D
                    && Math.abs(entity.getZ() - z) < 0.36D) {
                return true;
            }
        }
        return false;
    }

    private static CommonDiscardResult emptyResult() {
        return new CommonDiscardResult(
                "",
                0,
                DiscardSiteService.DiscardObjectKind.GARBAGE,
                "",
                false,
                0,
                "",
                Optional.empty());
    }
}
