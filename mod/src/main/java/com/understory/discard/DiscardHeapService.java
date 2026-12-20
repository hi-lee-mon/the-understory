package com.understory.discard;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ReefLayoutDefinitions.AllocationRegion;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.foreign.UnderstoryEntities;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.salvage.ContentPlacementIds;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.world.SharedWorldStateData;
import com.understory.worldgen.IslandSkeleton;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * VS-17：ガラクタ集約漂着と自分の区画/捨て場成長の最小実体化。
 *
 * ガラクタは正確な物品列へ分解せず、広い素材系×量へ縮約して置く。
 * 没素材・不可分類・自分のゴミ箱類だけを拾得可能な実物として残し、由来物は置かない。
 */
public final class DiscardHeapService {
    public static final int EXPANSION_CAP_COUNT = 64;
    private static final ResourceLocation DRIFT_BEACH = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "drift_beach");
    private static final String COMMUNAL_PLOT_PURPOSE = "communal_heap_personal_plot";

    private static final int[][] PILE_OFFSETS = {
            {-1, 0}, {1, 0}, {0, 1}, {-1, 1}, {1, 1}, {-1, -1}, {1, -1},
            {-2, 0}, {2, 0}, {0, 2}, {-2, 1}, {2, 1}, {-2, -1}, {2, -1},
            {-1, 2}, {1, 2}, {0, -2}, {-1, -2}, {1, -2}, {-2, 2}, {2, 2}
    };
    private static final int[][] OBJECT_OFFSETS = {
            {0, 0}, {-1, 0}, {1, 0}, {0, 1}, {0, -1}, {-1, 1}, {1, 1}, {-1, -1}, {1, -1}
    };

    public record SyncResult(
            BlockPos center,
            boolean communalPlot,
            int stage,
            int aggregateBlocks,
            int physicalObjects,
            boolean absenceMarked) {
    }

    private enum HeapCategory {
        WOOD("木くず", Blocks.OAK_PLANKS),
        SOIL("土くれ", Blocks.COARSE_DIRT),
        STONE("石くれ", Blocks.COBBLESTONE),
        FIBER("布と紙", Blocks.WHITE_WOOL),
        MISC("分からない物", Blocks.MOSS_BLOCK);

        private final String label;
        private final Block block;

        HeapCategory(String label, Block block) {
            this.label = label;
            this.block = block;
        }
    }

    private record PhysicalType(String itemId, String originType, int count) {
    }

    private record PendingPhysicalSpawn(
            String dimension,
            String placementId,
            ItemStack stack,
            double x,
            double y,
            double z) {
    }

    private record PendingOwnerSync(String ownerName, int remainingTicks) {
    }

    /** key は世代なしの placementBaseId。同種へ続けて捨てた場合は最新世代で上書きする。 */
    private static final Map<String, PendingPhysicalSpawn> PENDING_PHYSICAL_SPAWNS = new HashMap<>();
    private static final Map<UUID, PendingOwnerSync> PENDING_OWNER_SYNCS = new HashMap<>();
    private static final List<SalvageObjectEntity> MATERIALIZED_FOR_TEST = new ArrayList<>();

    private DiscardHeapService() {
    }

    /** L1 への投入記録後に呼ばれ、現在の届き先へ集約景観と実物を同期する。 */
    public static SyncResult onDiscardRecorded(ServerPlayer player, DiscardSiteService.DiscardObjectKind kind) {
        PlayerDiscards data = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        if (!hasPersonalDiscardHistory(data)) {
            return new SyncResult(BlockPos.ZERO, true, 0, 0, 0, false);
        }
        SyncResult result = syncOwner(player.getServer(), player.getUUID(), player.getGameProfile().getName(), data);
        PlayerDiscards current = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        if (current.expansionStage() != result.stage()) {
            player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), current.withExpansionStage(result.stage()));
        }
        // 新規実体は同一tick内のentity sectionへすぐ見えないことがある。
        // 仮区画から捨て場への移動を確実に拾うため、実体生成の次tickでもう一度冪等同期する。
        // TickTaskの未来tick指定はhaveTime()中に即時実行されうるので、server tick後段のカウンタで待つ。
        PENDING_OWNER_SYNCS.put(player.getUUID(), new PendingOwnerSync(player.getGameProfile().getName(), 2));
        return result;
    }

    /** 検証・将来の再構築用に、オンライン/オフラインを吸収して所有者の区画を同期する。 */
    public static SyncResult syncOwner(MinecraftServer server, UUID owner, String ownerName) {
        return syncOwner(server, owner, ownerName, DiscardSiteService.readPlayerDiscards(server, owner));
    }

    /** 検証・将来の再構築用に、読み出し済みの所有者データを正として同期する。 */
    public static SyncResult syncOwner(MinecraftServer server, UUID owner, String ownerName, PlayerDiscards data) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            throw new IllegalStateException("The Understory 次元が登録されていません");
        }
        boolean generated = data.discardSiteGenerated();
        BlockPos center = generated
                ? DiscardSiteService.assignSite(server, owner)
                : assignCommunalPlot(server, owner);
        boolean communal = !generated;
        center = communal ? center : center.immutable();
        level.getChunkSource().getChunk(center.getX() >> 4, center.getZ() >> 4, true);

        Map<String, Integer> heapStatistics = heapStatisticsProjection(
                data,
                OriginDeliveryService.deliveryData(server).degradedAggregateForOwner(owner));
        int stage = expansionStage(data, heapStatistics);
        int radius = stage >= 2 ? 3 : communal ? 1 : 2;
        materializeFloor(level, center, radius, communal);

        Map<HeapCategory, Integer> aggregate = aggregateGarbage(heapStatistics);
        int aggregateBlocks = materializeAggregate(level, center, aggregate);
        updateMainSign(level, center, ownerName, aggregate, stage, communal);
        boolean absenceMarked = materializeAbsenceMarker(level, center,
                OriginDeliveryService.deliveryData(server).activeIndividualOriginCount(owner) > 0);
        BlockPos communalCenter = communal
                ? center
                : Optional.ofNullable(DiscardSiteService.sharedData(server).communalPlotAssignments().get(owner))
                        .map(BlockPos::of)
                        .orElse(center);
        if (!communalCenter.equals(center)) {
            level.getChunkSource().getChunk(communalCenter.getX() >> 4, communalCenter.getZ() >> 4, true);
            clearCommunalPlot(level, communalCenter);
        }
        processPendingPhysicalSpawns(server);
        int physicalObjects = materializePhysicalObjects(level, center, communalCenter, owner, ownerName, heapStatistics);
        return new SyncResult(center, communal, stage, aggregateBlocks, physicalObjects, absenceMarked);
    }

    /** 最小投棄履歴があるか。由来物1点だけでも最小区画を作る（docs/32 §1.2・51-U1-Q5）。 */
    public static boolean hasPersonalDiscardHistory(PlayerDiscards data) {
        return data.hasEverDiscarded();
    }

    public static boolean hasOriginDiscard(PlayerDiscards data) {
        return data.originIndividualCount() > 0;
    }

    public static int expansionStage(PlayerDiscards data) {
        return expansionStage(data, heapStatisticsProjection(data));
    }

    /** degrade集計を合成済みのheap統計で拡張段階を読む。 */
    private static int expansionStage(PlayerDiscards data, Map<String, Integer> heapStatistics) {
        if (!data.discardSiteGenerated()) {
            return 0;
        }
        return heapStatistics.getOrDefault(PlayerDiscards.STAT_HEAP_NON_ORIGIN_COUNT, 0) >= EXPANSION_CAP_COUNT ? 2 : 1;
    }

    /** 通常投棄だけの非由来量。degrade込みの表示量はheapStatisticsProjectionへ合成して読む。 */
    public static int heapNonOriginCount(PlayerDiscards data) {
        return data.heapNonOriginCount();
    }

    /** heapに必要な通常投棄統計だけを抜き出す。degradeがない経路ではこのまま使う。 */
    public static Map<String, Integer> heapStatisticsProjection(PlayerDiscards data) {
        return heapStatisticsProjection(data, Map.of());
    }

    /**
     * 通常投棄統計と配達台帳のowner別degrade集計を合成する。
     * degrade分は個別物品として残さず、非由来の種類×量だけheapへ足す。
     */
    public static Map<String, Integer> heapStatisticsProjection(PlayerDiscards data, Map<String, Integer> degradedAggregate) {
        Map<String, Integer> projection = new HashMap<>();
        for (Map.Entry<String, Integer> entry : data.discardStatistics().entrySet()) {
            String key = entry.getKey();
            if (PlayerDiscards.STAT_HEAP_NON_ORIGIN_COUNT.equals(key)
                    || PlayerDiscards.STAT_ORIGIN_INDIVIDUAL_COUNT.equals(key)
                    || key.startsWith(PlayerDiscards.PREFIX_HEAP_CATEGORY)
                    || key.startsWith(PlayerDiscards.PREFIX_HEAP_PHYSICAL)) {
                projection.put(key, entry.getValue());
            }
        }
        for (Map.Entry<String, Integer> entry : degradedAggregate.entrySet()) {
            int count = Math.max(0, entry.getValue());
            if (count <= 0) {
                continue;
            }
            mergeSaturating(projection, PlayerDiscards.STAT_HEAP_NON_ORIGIN_COUNT, count);
            mergeSaturating(projection,
                    PlayerDiscards.heapCategoryKey(com.understory.attachment.DiscardClassification.heapCategoryOf(entry.getKey())),
                    count);
        }
        return projection;
    }

    private static void mergeSaturating(Map<String, Integer> statistics, String key, int amount) {
        long sum = (long) Math.max(0, statistics.getOrDefault(key, 0)) + (long) Math.max(0, amount);
        statistics.put(key, sum >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) sum);
    }

    /** 共同堆積内の仮区画割当。位置だけを共有層へ持ち、内容は所有者の個別層から組み直す。 */
    public static BlockPos assignCommunalPlot(MinecraftServer server, UUID owner) {
        SharedWorldStateData data = DiscardSiteService.sharedData(server);
        Long existing = data.communalPlotAssignments().get(owner);
        if (existing != null) {
            return BlockPos.of(existing);
        }
        AllocationRegion region = allocationRegion(COMMUNAL_PLOT_PURPOSE);
        Set<Long> occupiedColumns = new HashSet<>();
        for (long packed : data.communalPlotAssignments().values()) {
            BlockPos assigned = BlockPos.of(packed);
            occupiedColumns.add(BlockPos.asLong(assigned.getX(), 0, assigned.getZ()));
        }
        long mixed = owner.getMostSignificantBits()
                ^ Long.rotateRight(owner.getLeastSignificantBits(), 29)
                ^ 0x51A7D1E5L;
        int start = (int) Math.floorMod(mixed, region.slotCount());
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            throw new IllegalStateException("The Understory 次元が登録されていません");
        }
        for (int offset = 0; offset < region.slotCount(); offset++) {
            Position slot = region.slotCenter((start + offset) % region.slotCount());
            level.getChunkSource().getChunk(slot.x() >> 4, slot.z() >> 4, true);
            BlockPos candidate = new BlockPos(slot.x(), IslandSkeleton.firstAirYAt(slot.x(), slot.z()), slot.z());
            if (!occupiedColumns.contains(BlockPos.asLong(candidate.getX(), 0, candidate.getZ()))) {
                data.assignCommunalPlot(owner, candidate.asLong());
                return candidate;
            }
        }
        throw new IllegalStateException("共同堆積の個別区画割当領域が満杯です: " + region.name());
    }

    private static AllocationRegion allocationRegion(String purpose) {
        ReefLayoutDefinition beach = UnderstoryContentManager.reefLayout(DRIFT_BEACH);
        if (beach == null) {
            throw new IllegalStateException("漂着浜の環礁アンカー配置表が読み込まれていません");
        }
        for (AllocationRegion region : beach.allocationRegions()) {
            if (region.purpose().equals(purpose)) {
                return region;
            }
        }
        throw new IllegalStateException("漂着浜に割当領域がありません: " + purpose);
    }

    private static void materializeFloor(ServerLevel level, BlockPos center, int radius, boolean communal) {
        boolean needsShaping = !level.getBlockState(center.offset(0, 0, -1)).is(Blocks.OAK_SIGN);
        for (int dx = -radius; dx <= radius && !needsShaping; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                BlockState floor = floorStateFor(dx, dz, radius, communal);
                BlockState current = level.getBlockState(center.offset(dx, -1, dz));
                if (!current.is(floor.getBlock()) && isNaturalTerrainAtFloor(current)) {
                    needsShaping = true;
                    break;
                }
            }
        }
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                BlockPos floorPos = center.offset(dx, -1, dz);
                BlockState floor = floorStateFor(dx, dz, radius, communal);
                BlockState floorState = level.getBlockState(floorPos);
                if (!floorState.is(floor.getBlock())
                        && (floorState.isAir() || (needsShaping && (floorState.canBeReplaced() || isNaturalTerrainAtFloor(floorState))))) {
                    level.setBlock(floorPos, floor, 3);
                }
                if (needsShaping && Math.abs(dx) <= 1 && Math.abs(dz) <= 1) {
                    for (int dy = 0; dy <= 2; dy++) {
                        BlockPos airPos = center.offset(dx, dy, dz);
                        if (isNaturalTerrain(level.getBlockState(airPos))) {
                            level.setBlock(airPos, Blocks.AIR.defaultBlockState(), 3);
                        }
                    }
                }
            }
        }
    }

    private static BlockState floorStateFor(int dx, int dz, int radius, boolean communal) {
        boolean edge = Math.abs(dx) == radius || Math.abs(dz) == radius;
        if (edge) {
            return Blocks.GRAVEL.defaultBlockState();
        }
        if (communal) {
            return Blocks.COARSE_DIRT.defaultBlockState();
        }
        return (dx + dz) % 2 == 0
                ? Blocks.COARSE_DIRT.defaultBlockState()
                : Blocks.MUD.defaultBlockState();
    }

    private static boolean isNaturalTerrainAtFloor(BlockState state) {
        return isNaturalTerrain(state) || state.is(Blocks.COARSE_DIRT);
    }

    private static boolean isNaturalTerrain(BlockState state) {
        return state.is(Blocks.SAND)
                || state.is(Blocks.SANDSTONE)
                || state.is(Blocks.DIRT)
                || state.is(Blocks.GRASS_BLOCK)
                || state.is(Blocks.GRAVEL)
                || state.is(Blocks.STONE)
                || state.is(Blocks.CLAY);
    }

    private static Map<HeapCategory, Integer> aggregateGarbage(PlayerDiscards data) {
        return aggregateGarbage(heapStatisticsProjection(data));
    }

    /** 統計mapを入力に取る形へ分離し、degrade集計の合成後も同じ読み出し規則を使えるようにする。 */
    private static Map<HeapCategory, Integer> aggregateGarbage(Map<String, Integer> statistics) {
        Map<HeapCategory, Integer> counts = new LinkedHashMap<>();
        for (HeapCategory category : HeapCategory.values()) {
            counts.put(category, 0);
        }
        for (Map.Entry<String, Integer> entry : statistics.entrySet()) {
            if (!entry.getKey().startsWith(PlayerDiscards.PREFIX_HEAP_CATEGORY)) {
                continue;
            }
            String categoryKey = entry.getKey().substring(PlayerDiscards.PREFIX_HEAP_CATEGORY.length());
            try {
                HeapCategory category = HeapCategory.valueOf(categoryKey.toUpperCase(java.util.Locale.ROOT));
                counts.put(category, counts.get(category) + Math.max(0, entry.getValue()));
            } catch (IllegalArgumentException ignored) {
                // 未知の将来categoryは現在runtimeでは置けない。統計自体は保存し、表示へは出さない。
            }
        }
        return counts;
    }

    /** 仮区画は正式な捨て場へ移す。共同堆積側へ同じ所有者の山を残すと二重に届いたように見える。 */
    private static void clearCommunalPlot(ServerLevel level, BlockPos center) {
        if (!level.getBlockState(center.offset(0, 0, -1)).is(Blocks.OAK_SIGN)) {
            return;
        }
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = 0; dy <= 2; dy++) {
                    BlockPos pos = center.offset(dx, dy, dz);
                    Block block = level.getBlockState(pos).getBlock();
                    if (block == Blocks.OAK_SIGN
                            || block == Blocks.SMOOTH_STONE_SLAB
                            || block == Blocks.OAK_PLANKS
                            || block == Blocks.COARSE_DIRT
                            || block == Blocks.COBBLESTONE
                            || block == Blocks.WHITE_WOOL
                            || block == Blocks.MOSS_BLOCK) {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }
        }
    }

    private static int materializeAggregate(ServerLevel level, BlockPos center, Map<HeapCategory, Integer> aggregate) {
        // 既存の山を台帳へ合わせる。登場順のcursorだけで置くと、後から前の素材系が増えたときに
        // 既存ブロックを置けず、後ろの素材を重複させてしまう。ただし同種ブロックはプレイヤー設置物と
        // 区別できないため、不足分は空きへだけ足し、既存ブロックは置き換えない。
        Map<HeapCategory, Integer> presentCounts = new LinkedHashMap<>();
        for (HeapCategory category : HeapCategory.values()) {
            presentCounts.put(category, 0);
        }
        for (int[] offset : PILE_OFFSETS) {
            BlockPos pos = center.offset(offset[0], 0, offset[1]);
            if (isReservedPilePosition(center, pos)) {
                continue;
            }
            HeapCategory present = heapCategoryOfBlock(level.getBlockState(pos));
            if (present != null) {
                presentCounts.put(present, presentCounts.get(present) + 1);
            }
        }

        int placedOrPresent = 0;
        for (Map.Entry<HeapCategory, Integer> entry : aggregate.entrySet()) {
            HeapCategory category = entry.getKey();
            int blockCount = aggregateBlockCount(entry.getValue());
            int alreadyPresent = Math.min(blockCount, presentCounts.getOrDefault(category, 0));
            placedOrPresent += alreadyPresent;
            int remaining = blockCount - alreadyPresent;
            if (remaining <= 0) {
                continue;
            }
            BlockState state = category.block.defaultBlockState();
            for (int[] offset : PILE_OFFSETS) {
                if (remaining <= 0) {
                    break;
                }
                BlockPos pos = center.offset(offset[0], 0, offset[1]);
                if (isReservedPilePosition(center, pos) || !level.isEmptyBlock(pos)) {
                    continue;
                }
                level.setBlock(pos, state, 3);
                remaining--;
                placedOrPresent++;
            }
        }
        return placedOrPresent;
    }

    private static boolean isReservedPilePosition(BlockPos center, BlockPos pos) {
        return pos.equals(center.offset(0, 0, -1))
                || pos.equals(center.offset(1, 0, -1))
                || pos.equals(center.offset(0, 0, -2));
    }

    private static HeapCategory heapCategoryOfBlock(BlockState state) {
        for (HeapCategory category : HeapCategory.values()) {
            if (state.is(category.block)) {
                return category;
            }
        }
        return null;
    }

    /** 共同の捨て場など、個人heap以外でも同じ集約景観の写し方を使うための読み出し。 */
    public static java.util.Optional<String> aggregateCategoryOfBlock(BlockState state) {
        HeapCategory category = heapCategoryOfBlock(state);
        return category == null
                ? java.util.Optional.empty()
                : java.util.Optional.of(category.name().toLowerCase(java.util.Locale.ROOT));
    }

    /** 集約分類名から表示ブロックを引く。未知分類は空にし、呼び出し側で配置を省略する。 */
    public static java.util.Optional<net.minecraft.world.level.block.Block> aggregateBlockForCategory(String category) {
        for (HeapCategory heapCategory : HeapCategory.values()) {
            if (heapCategory.name().equalsIgnoreCase(category)) {
                return java.util.Optional.of(heapCategory.block);
            }
        }
        return java.util.Optional.empty();
    }

    public static int aggregateBlockCount(int count) {
        if (count <= 0) {
            return 0;
        }
        if (count < 8) {
            return 1;
        }
        if (count < 32) {
            return 2;
        }
        if (count < 64) {
            return 3;
        }
        return 4;
    }

    private static String quantityLabel(int count) {
        if (count >= 64) {
            return "大きな山";
        }
        if (count >= 32) {
            return "山";
        }
        if (count >= 8) {
            return "いくつか";
        }
        if (count > 0) {
            return "少し";
        }
        return "まだ浅い";
    }

    private static void updateMainSign(ServerLevel level, BlockPos center, String ownerName, Map<HeapCategory, Integer> aggregate, int stage, boolean communal) {
        BlockPos signPos = center.offset(0, 0, -1);
        clearNaturalSignApproach(level, signPos.north());
        if (!level.getBlockState(signPos).is(Blocks.OAK_SIGN)) {
            if (!level.isEmptyBlock(signPos)) {
                return;
            }
            level.setBlock(signPos, approachFacingSignState(), 3);
        } else if (level.getBlockState(signPos).getValue(StandingSignBlock.ROTATION) != 8) {
            level.setBlock(signPos, level.getBlockState(signPos).setValue(StandingSignBlock.ROTATION, 8), 3);
        }
        HeapCategory dominant = HeapCategory.MISC;
        int dominantCount = 0;
        int total = 0;
        for (Map.Entry<HeapCategory, Integer> entry : aggregate.entrySet()) {
            total += entry.getValue();
            if (entry.getValue() > dominantCount) {
                dominant = entry.getKey();
                dominantCount = entry.getValue();
            }
        }
        String stageLabel = communal ? "仮の区画" : stage >= 2 ? "増築の果て" : "定着した捨て場";
        writeSign(level, signPos, List.of(
                stageLabel,
                ownerName == null || ownerName.isEmpty() ? "名もない人" : ownerName,
                dominantCount > 0 ? dominant.label : "ガラクタの山",
                quantityLabel(total)));
    }

    private static boolean materializeAbsenceMarker(ServerLevel level, BlockPos center, boolean hasActiveIndividualOrigin) {
        if (!hasActiveIndividualOrigin) {
            clearAbsenceMarker(level, center);
            return false;
        }
        BlockPos pedestal = center.offset(1, 0, -1);
        BlockState pedestalState = level.getBlockState(pedestal);
        BlockState topSlab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP);
        if (level.isEmptyBlock(pedestal)) {
            level.setBlock(pedestal, topSlab, 3);
        } else if (pedestalState.is(Blocks.SMOOTH_STONE_SLAB)
                && pedestalState.getValue(SlabBlock.TYPE) != SlabType.TOP) {
            level.setBlock(pedestal, topSlab, 3);
        }
        BlockPos signPos = center.offset(1, 1, -1);
        if (!level.getBlockState(signPos).is(Blocks.OAK_SIGN)) {
            if (!level.isEmptyBlock(signPos)) {
                return false;
            }
            level.setBlock(signPos, approachFacingSignState(), 3);
        } else if (level.getBlockState(signPos).getValue(StandingSignBlock.ROTATION) != 8) {
            level.setBlock(signPos, level.getBlockState(signPos).setValue(StandingSignBlock.ROTATION, 8), 3);
        }
        writeSign(level, signPos, List.of(
                "名付き品は",
                "ここにいない",
                "",
                ""));
        return true;
    }

    /** 個別記憶が全てcustody/degradeへ進んだ後は、過去の不在表示を残さない。 */
    private static void clearAbsenceMarker(ServerLevel level, BlockPos center) {
        BlockPos signPos = center.offset(1, 1, -1);
        if (!(level.getBlockEntity(signPos) instanceof SignBlockEntity sign)) {
            return;
        }
        String first = sign.getFrontText().getMessage(0, false).getString();
        String second = sign.getFrontText().getMessage(1, false).getString();
        if (!"名付き品は".equals(first) || !"ここにいない".equals(second)) {
            return;
        }
        level.setBlock(signPos, Blocks.AIR.defaultBlockState(), 3);
        BlockPos pedestal = center.offset(1, 0, -1);
        BlockState pedestalState = level.getBlockState(pedestal);
        if (pedestalState.is(Blocks.SMOOTH_STONE_SLAB)
                && pedestalState.getValue(SlabBlock.TYPE) == SlabType.TOP) {
            level.setBlock(pedestal, Blocks.AIR.defaultBlockState(), 3);
        }
    }

    private static void clearNaturalSignApproach(ServerLevel level, BlockPos base) {
        for (int dy = 0; dy <= 1; dy++) {
            BlockPos pos = base.above(dy);
            BlockState state = level.getBlockState(pos);
            if (isNaturalTerrainAtFloor(state) || state.canBeReplaced()) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            }
        }
    }

    /** 看板は区画北端へ置き、浜側の主な接近方向（北）へ本文を向ける。 */
    private static BlockState approachFacingSignState() {
        return Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION, 8);
    }

    private static void writeSign(ServerLevel level, BlockPos pos, List<String> lines) {
        if (!(level.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
            return;
        }
        SignText text = sign.getFrontText();
        for (int i = 0; i < Math.min(4, lines.size()); i++) {
            text = text.setMessage(i, Component.literal(lines.get(i)));
        }
        sign.setText(text, true);
        sign.setChanged();
    }

    private static int materializePhysicalObjects(ServerLevel level, BlockPos center, BlockPos communalCenter, UUID owner, String ownerName, Map<String, Integer> heapStatistics) {
        Map<String, PhysicalType> types = new TreeMap<>();
        for (Map.Entry<String, Integer> entry : heapStatistics.entrySet()) {
            if (!entry.getKey().startsWith(PlayerDiscards.PREFIX_HEAP_PHYSICAL)) {
                continue;
            }
            String key = entry.getKey().substring(PlayerDiscards.PREFIX_HEAP_PHYSICAL.length());
            String[] parts = key.split("\\|", 2);
            if (parts.length != 2 || parts[0].isEmpty() || parts[1].isEmpty() || entry.getValue() <= 0) {
                continue;
            }
            types.put(key, new PhysicalType(parts[1], parts[0], entry.getValue()));
        }
        ContentPlacementData placementData = ContentPlacementService.placementData(level.getServer());
        int represented = 0;
        int index = 0;
        for (PhysicalType type : types.values()) {
            ResourceLocation itemId = ResourceLocation.tryParse(type.itemId());
            if (itemId == null) {
                continue;
            }
            Item item = BuiltInRegistries.ITEM.get(itemId);
            if (item == null || item == net.minecraft.world.item.Items.AIR) {
                continue;
            }
            String placementBaseId = ContentPlacementIds.discardObjectBase(owner, type.originType(), type.itemId());
            String placementId = placementBaseId + ":" + type.count();
            Optional<Integer> takenGeneration = placementData.latestTakenGeneration(placementBaseId + ":");
            int maxSuperseded = placementData.discardObjectMaxSupersededGeneration(placementBaseId).orElse(0);
            boolean impossibleTaken = takenGeneration.map(taken -> taken > type.count()).orElse(false);
            boolean impossibleSuperseded = maxSuperseded >= type.count();
            if (impossibleTaken || impossibleSuperseded) {
                // countは累積値なので、現在countを超えるceilingは保存破損だけが作れる。
                // 無警告で全世代を拾得済み扱いせず、将来のcount増加へ届く範囲へ修復する。
                TheUnderstory.LOGGER.warn("Discard object generation ceiling exceeds current count for {} (count={}, taken={}, superseded={}); clamped",
                        placementBaseId, type.count(), takenGeneration.orElse(0), maxSuperseded);
                placementData.clampDiscardObjectGenerationCeilings(placementBaseId, type.count());
                takenGeneration = placementData.latestTakenGeneration(placementBaseId + ":");
            }
            if (placementData.isTaken(placementId)) {
                continue;
            }
            Optional<SalvageObjectEntity> existing = findPhysicalEntity(level, center, placementBaseId + ":");
            if (existing.isEmpty() && !communalCenter.equals(center)) {
                existing = findPhysicalEntity(level, communalCenter, placementBaseId + ":");
                if (existing.isPresent()) {
                    // 実体は所有者データから再構成できる。チャンクをまたぐ teleport より、
                    // 仮区画側を回収して捨て場側へ出し直す方が保存・検索の両面で安定する。
                    existing.get().discard();
                    existing = Optional.empty();
                }
            }
            if (takenGeneration.isPresent() && takenGeneration.orElseThrow() >= type.count()) {
                continue;
            }
            Optional<Integer> materializedGeneration = placementData.latestMaterializedGeneration(placementBaseId + ":");
            boolean materializedAtCenter = materializedGeneration
                    .filter(generation -> generation == type.count())
                    .flatMap(generation -> placementData.materializedPosition(placementBaseId + ":" + generation))
                    .map(position -> {
                        BlockPos materializedPos = BlockPos.of(position);
                        return BlockPos.asLong(materializedPos.getX(), 0, materializedPos.getZ())
                                == BlockPos.asLong(center.getX(), 0, center.getZ());
                    })
                    .orElse(false);
            if (existing.isEmpty() && materializedAtCenter) {
                continue;
            }
            int unreturnedCount = takenGeneration.map(taken -> type.count() - taken).orElse(type.count());
            int count = Math.max(1, Math.min(unreturnedCount, new ItemStack(item).getMaxStackSize()));
            ItemStack stack = new ItemStack(item, count);
            stack.set(UnderstoryDataComponents.ORIGIN.get(), OriginData.of(
                    owner,
                    ownerName == null || ownerName.isEmpty() ? owner.toString().substring(0, 8) : ownerName,
                    "現実",
                    type.originType(),
                    "自分の区画に届いた物"));
            if (existing.isPresent()) {
                existing.get().configure(placementId, SalvageObjectData.WORLD_UNIQUE, Optional.empty(), Optional.empty(), stack);
                placementData.supersedeMaterializedPrefixExcept(placementBaseId + ":", placementId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION);
                placementData.markMaterializedAt(placementId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION, center.asLong());
                captureMaterializedForTest(existing.get());
                represented++;
                index++;
                continue;
            }
            placementData.supersedeMaterializedPrefixExcept(placementBaseId + ":", placementId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION);
            double[] objectPos = objectPosition(center, index);
            PENDING_PHYSICAL_SPAWNS.put(placementBaseId, new PendingPhysicalSpawn(
                    level.dimension().location().toString(),
                    placementId,
                    stack.copy(),
                    objectPos[0],
                    objectPos[1],
                    objectPos[2]));
            represented++;
            index++;
        }
        return represented;
    }

    /** 検証用——誰もいない環礁では実体が不可視チャンクへ保管されるため、生成済み実体参照を返す。 */
    public static List<SalvageObjectEntity> materializedPhysicalObjectsForTest(UUID owner) {
        String ownerPrefix = ContentPlacementIds.discardObjectOwnerPrefix(owner);
        return MATERIALIZED_FOR_TEST.stream()
                .filter(entity -> entity.placementId().startsWith(ownerPrefix))
                .filter(entity -> !entity.isRemoved())
                .toList();
    }

    private static void captureMaterializedForTest(SalvageObjectEntity entity) {
        if (Boolean.parseBoolean(System.getProperty("understory.vs17verify", "false"))
                && !MATERIALIZED_FOR_TEST.contains(entity)) {
            MATERIALIZED_FOR_TEST.add(entity);
        }
    }

    /**
     * 動的実体はサーバーtick後段で出す。投入イベントや強制読込の最中に足すと、
     * チャンクは存在しても実体セクションへ載らず、以後の検索・接触拾得へ出ないことがある。
     */
    public static void onServerTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
        processPendingPhysicalSpawns(event.getServer());
        processPendingOwnerSyncs(event.getServer());
    }

    private static void processPendingOwnerSyncs(MinecraftServer server) {
        if (PENDING_OWNER_SYNCS.isEmpty()) {
            return;
        }
        for (Map.Entry<UUID, PendingOwnerSync> entry : List.copyOf(PENDING_OWNER_SYNCS.entrySet())) {
            UUID owner = entry.getKey();
            PendingOwnerSync pending = entry.getValue();
            int remaining = pending.remainingTicks() - 1;
            if (remaining > 0) {
                PENDING_OWNER_SYNCS.put(owner, new PendingOwnerSync(pending.ownerName(), remaining));
                continue;
            }
            if (PENDING_OWNER_SYNCS.remove(owner, pending)) {
                syncOwner(server, owner, pending.ownerName());
            }
        }
    }

    private static void processPendingPhysicalSpawns(MinecraftServer server) {
        if (PENDING_PHYSICAL_SPAWNS.isEmpty()) {
            return;
        }
        List<Map.Entry<String, PendingPhysicalSpawn>> batch = List.copyOf(PENDING_PHYSICAL_SPAWNS.entrySet());
        for (Map.Entry<String, PendingPhysicalSpawn> entry : batch) {
            String placementBaseId = entry.getKey();
            PendingPhysicalSpawn pending = entry.getValue();
            ServerLevel level = server.getLevel(net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION,
                    ResourceLocation.parse(pending.dimension())));
            if (level == null) {
                continue;
            }
            level.getChunkSource().getChunk((int) Math.floor(pending.x()) >> 4, (int) Math.floor(pending.z()) >> 4, true);
            ContentPlacementData placementData = ContentPlacementService.placementData(server);
            BlockPos pos = BlockPos.containing(pending.x(), pending.y(), pending.z());
            Optional<SalvageObjectEntity> existing = findPhysicalEntity(level, pos, placementBaseId + ":");
            SalvageObjectEntity entity = existing.orElse(null);
            if (entity == null) {
                entity = new SalvageObjectEntity(UnderstoryEntities.SALVAGE_OBJECT.get(), level);
                entity.setPos(pending.x(), pending.y(), pending.z());
                entity.configure(pending.placementId(), SalvageObjectData.WORLD_UNIQUE, Optional.empty(), Optional.empty(), pending.stack());
                if (!level.addFreshEntity(entity)) {
                    continue;
                }
            } else {
                entity.configure(pending.placementId(), SalvageObjectData.WORLD_UNIQUE, Optional.empty(), Optional.empty(), pending.stack());
            }
            placementData.markMaterializedAt(pending.placementId(), ContentPlacementService.PLACEMENT_SCHEMA_VERSION, pos.asLong());
            captureMaterializedForTest(entity);
            PENDING_PHYSICAL_SPAWNS.remove(placementBaseId, pending);
        }
    }

    private static double[] objectPosition(BlockPos center, int index) {
        int[] offset = OBJECT_OFFSETS[index % OBJECT_OFFSETS.length];
        return new double[]{
                center.getX() + offset[0] * 0.42D + 0.5D,
                center.getY() + 0.28D + (index / OBJECT_OFFSETS.length) * 0.18D,
                center.getZ() + offset[1] * 0.42D + 0.5D
        };
    }

    private static Optional<SalvageObjectEntity> findPhysicalEntity(ServerLevel level, BlockPos center, String placementIdPrefix) {
        AABB box = new AABB(center).inflate(8.0D, 5.0D, 8.0D);
        for (SalvageObjectEntity entity : level.getEntitiesOfClass(SalvageObjectEntity.class, box)) {
            if (!entity.isRemoved() && entity.placementId().startsWith(placementIdPrefix)) {
                return Optional.of(entity);
            }
        }
        return Optional.empty();
    }

    /** 検証用の読み取り——ガラクタ集約が正確な itemId を名乗らず、広い素材系へ縮約されること。 */
    public static Map<String, Integer> aggregateCategoriesForTest(PlayerDiscards data) {
        return aggregateCategoriesForTest(data, Map.of());
    }

    /** 検証用の読み取り。degrade集計込みで、ガラクタが広い素材系へ縮約されることを見る。 */
    public static Map<String, Integer> aggregateCategoriesForTest(PlayerDiscards data, Map<String, Integer> degradedAggregate) {
        Map<String, Integer> result = new HashMap<>();
        for (Map.Entry<HeapCategory, Integer> entry : aggregateGarbage(heapStatisticsProjection(data, degradedAggregate)).entrySet()) {
            result.put(entry.getKey().name(), entry.getValue());
        }
        return result;
    }

    public static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        PENDING_PHYSICAL_SPAWNS.clear();
        PENDING_OWNER_SYNCS.clear();
        MATERIALIZED_FOR_TEST.clear();
    }

}
