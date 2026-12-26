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
    static final ResourceLocation DRIFT_BEACH = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "drift_beach");
    static final String COMMUNAL_PLOT_PURPOSE = "communal_heap_personal_plot";

    static final int[][] PILE_OFFSETS = {
            {-1, 0}, {1, 0}, {0, 1}, {-1, 1}, {1, 1}, {-1, -1}, {1, -1},
            {-2, 0}, {2, 0}, {0, 2}, {-2, 1}, {2, 1}, {-2, -1}, {2, -1},
            {-1, 2}, {1, 2}, {0, -2}, {-1, -2}, {1, -2}, {-2, 2}, {2, 2}
    };
    static final int[][] OBJECT_OFFSETS = {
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

    enum HeapCategory {
        WOOD("木くず", Blocks.OAK_PLANKS),
        SOIL("土くれ", Blocks.COARSE_DIRT),
        STONE("石くれ", Blocks.COBBLESTONE),
        FIBER("布と紙", Blocks.WHITE_WOOL),
        MISC("分からない物", Blocks.MOSS_BLOCK);

        final String label;
        final Block block;

        HeapCategory(String label, Block block) {
            this.label = label;
            this.block = block;
        }
    }

    record PhysicalType(String itemId, String originType, int count) {
    }

    record PendingPhysicalSpawn(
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
    static final Map<String, PendingPhysicalSpawn> PENDING_PHYSICAL_SPAWNS = new HashMap<>();
    static final Map<UUID, PendingOwnerSync> PENDING_OWNER_SYNCS = new HashMap<>();
    static final List<SalvageObjectEntity> MATERIALIZED_FOR_TEST = new ArrayList<>();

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
                : DiscardHeapPlots.assignCommunalPlot(server, owner);
        boolean communal = !generated;
        center = communal ? center : center.immutable();
        level.getChunkSource().getChunk(center.getX() >> 4, center.getZ() >> 4, true);

        Map<String, Integer> heapStatistics = heapStatisticsProjection(
                data,
                OriginDeliveryService.deliveryData(server).degradedAggregateForOwner(owner));
        int stage = expansionStage(data, heapStatistics);
        int radius = stage >= 2 ? 3 : communal ? 1 : 2;
        DiscardHeapPlots.materializeFloor(level, center, radius, communal);

        Map<HeapCategory, Integer> aggregate = DiscardHeapAggregates.aggregateGarbage(heapStatistics);
        int aggregateBlocks = DiscardHeapAggregates.materializeAggregate(level, center, aggregate);
        DiscardHeapSigns.updateMainSign(level, center, ownerName, aggregate, stage, communal);
        boolean absenceMarked = DiscardHeapSigns.materializeAbsenceMarker(level, center,
                OriginDeliveryService.deliveryData(server).activeIndividualOriginCount(owner) > 0);
        BlockPos communalCenter = communal
                ? center
                : Optional.ofNullable(DiscardSiteService.sharedData(server).communalPlotAssignments().get(owner))
                        .map(BlockPos::of)
                        .orElse(center);
        if (!communalCenter.equals(center)) {
            level.getChunkSource().getChunk(communalCenter.getX() >> 4, communalCenter.getZ() >> 4, true);
            DiscardHeapPlots.clearCommunalPlot(level, communalCenter);
        }
        DiscardHeapPhysicalObjects.processPendingPhysicalSpawns(server);
        int physicalObjects = DiscardHeapPhysicalObjects.materializePhysicalObjects(level, center, communalCenter, owner, ownerName, heapStatistics);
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
    static int expansionStage(PlayerDiscards data, Map<String, Integer> heapStatistics) {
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
            DiscardHeapAggregates.mergeSaturating(projection, PlayerDiscards.STAT_HEAP_NON_ORIGIN_COUNT, count);
            DiscardHeapAggregates.mergeSaturating(projection,
                    PlayerDiscards.heapCategoryKey(com.understory.attachment.DiscardClassification.heapCategoryOf(entry.getKey())),
                    count);
        }
        return projection;
    }


    /** 共同堆積内の仮区画割当。位置だけを共有層へ持ち、内容は所有者の個別層から組み直す。 */







    /** 統計mapを入力に取る形へ分離し、degrade集計の合成後も同じ読み出し規則を使えるようにする。 */

    /** 仮区画は正式な捨て場へ移す。共同堆積側へ同じ所有者の山を残すと二重に届いたように見える。 */




    /** 共同の捨て場など、個人heap以外でも同じ集約景観の写し方を使うための読み出し。 */

    /** 集約分類名から表示ブロックを引く。未知分類は空にし、呼び出し側で配置を省略する。 */





    /** 個別記憶が全てcustody/degradeへ進んだ後は、過去の不在表示を残さない。 */


    /** 看板は区画北端へ置き、浜側の主な接近方向（北）へ本文を向ける。 */



    /** 検証用——誰もいない環礁では実体が不可視チャンクへ保管されるため、生成済み実体参照を返す。 */


    /**
     * 動的実体はサーバーtick後段で出す。投入イベントや強制読込の最中に足すと、
     * チャンクは存在しても実体セクションへ載らず、以後の検索・接触拾得へ出ないことがある。
     */
    public static void onServerTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
        DiscardHeapPhysicalObjects.processPendingPhysicalSpawns(event.getServer());
        processPendingOwnerSyncs(event.getServer());
    }

    static void processPendingOwnerSyncs(MinecraftServer server) {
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




    /** 検証用の読み取り——ガラクタ集約が正確な itemId を名乗らず、広い素材系へ縮約されること。 */
    public static Map<String, Integer> aggregateCategoriesForTest(PlayerDiscards data) {
        return aggregateCategoriesForTest(data, Map.of());
    }

    /** 検証用の読み取り。degrade集計込みで、ガラクタが広い素材系へ縮約されることを見る。 */
    public static Map<String, Integer> aggregateCategoriesForTest(PlayerDiscards data, Map<String, Integer> degradedAggregate) {
        Map<String, Integer> result = new HashMap<>();
        for (Map.Entry<HeapCategory, Integer> entry : DiscardHeapAggregates.aggregateGarbage(heapStatisticsProjection(data, degradedAggregate)).entrySet()) {
            result.put(entry.getKey().name(), entry.getValue());
        }
        return result;
    }

    public static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        PENDING_PHYSICAL_SPAWNS.clear();
        PENDING_OWNER_SYNCS.clear();
        MATERIALIZED_FOR_TEST.clear();
    }

    // ===== 公開APIのfacade——責務分割後も呼び出し側はこのクラスへ向けたままにする =====
    public static BlockPos assignCommunalPlot(MinecraftServer server, UUID owner) {
        return DiscardHeapPlots.assignCommunalPlot(server, owner);
    }

    public static java.util.Optional<String> aggregateCategoryOfBlock(BlockState state) {
        return DiscardHeapAggregates.aggregateCategoryOfBlock(state);
    }

    public static java.util.Optional<net.minecraft.world.level.block.Block> aggregateBlockForCategory(String category) {
        return DiscardHeapAggregates.aggregateBlockForCategory(category);
    }

    public static int aggregateBlockCount(int count) {
        return DiscardHeapAggregates.aggregateBlockCount(count);
    }

    public static List<SalvageObjectEntity> materializedPhysicalObjectsForTest(UUID owner) {
        return DiscardHeapPhysicalObjects.materializedPhysicalObjectsForTest(owner);
    }
}
