package com.understory.foreign;

import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.Optional;
import java.util.UUID;

/**
 * S2-01：縁の地・異物チャンク・縁の羅針盤・片道入口を束ねるサーバー権威サービス。
 * 公開入口のfacadeとして残し、地形/worldgen捕捉は `ForeignSiteTerrainService`、転移/残置は
 * `ForeignTransferService`、発見者overlay・羅針盤・cue・接触の知覚実装は `ForeignPerceptionService` が持つ。
 */
public final class ForeignChunkService {
    public static final int SHARED_DISCOVERY_RADIUS = 48;

    public record CompassTarget(BlockPos pos, int targetType, double distanceSqr) {
    }

    private ForeignChunkService() {
    }

    public static ForeignWorldData data(MinecraftServer server) {
        return ForeignWorldData.get(server);
    }

    /** スポーン圏内に保証された共有縁の地。番人などの現実側接続NPCが同じ正本位置を引く。 */
    public static Optional<ForeignWorldData.ForeignSite> sharedEdgeLand(MinecraftServer server) {
        return ForeignSiteTerrainService.sharedEdgeLand(server);
    }

    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) {
            return;
        }
        boolean overworld = player.serverLevel().dimension().equals(player.getServer().overworld().dimension());
        boolean understory = player.serverLevel().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (!overworld && !understory) {
            ForeignPerceptionService.resetCompassTargetToEmpty(player);
            return;
        }
        if (overworld) {
            ForeignPerceptionService.updateForeignContact(player);
        }
        if (player.tickCount % 20 != 0) {
            return;
        }
        if (overworld) {
            MinecraftServer server = player.getServer();
            ensureSharedSites(server, !foreignWorldgenModifierAvailable(server));
            ensurePersonalForeign(server, player);
            ForeignPerceptionService.discoverSharedForeignNear(player, SHARED_DISCOVERY_RADIUS);
            ForeignPerceptionService.maybeCreateCulminatedForeign(server, player);
            ForeignPerceptionService.ensureEdgeCompassOffer(player);
            ensureLeftoverEntities(player);
        }
        ForeignPerceptionService.syncCompassTarget(player);
        if (overworld) {
            ForeignPerceptionService.emitForeignCue(player);
        }
    }


    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ForeignPerceptionService.onPlayerLogout(player);
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        ForeignPerceptionService.processPendingOverlays(server);
        processQueuedWorldgenSeeds(server);
        // 縁の地だけはサーバー起動直後に用意する。共有異物のfallbackをここで即時発火すると、
        // 目標chunkがspawn事前生成の外側にある通常seedで正式featureより先へ決まってしまう。
        ensureSharedSites(server, false);
        processWorldgenStaging(server);
        if (server.getTickCount() % 20 == 0) {
            ForeignPerceptionService.synchronizeRealBlocks(server);
        }
    }

    public static void onChunkWatch(ChunkWatchEvent.Watch event) {
        ForeignPerceptionService.onChunkWatch(event.getPlayer(), event.getPos());
    }

    /** 発見者が偽表示の位置を掘ると、見えている異物ではなく裏の実ブロックを掘ることになる。これを防ぐ。 */
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.getPlayer() instanceof ServerPlayer player && shouldSuppressInteraction(player, event.getPos())) {
            event.setCanceled(true);
            ForeignPerceptionService.resendFakeBlock(player, event.getPos());
        }
    }

    /** 設置についても同じ位置ずれを防ぐ。非発見者は実世界だけを見るため抑制しない。 */
    public static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && shouldSuppressInteraction(player, event.getPos())) {
            event.setCanceled(true);
            ForeignPerceptionService.resendFakeBlock(player, event.getPos());
        }
    }

    /** ベッド等の複数ブロック設置でも、片側だけ偽表示へ食い込む抜け道を残さない。 */
    public static void onBlockMultiPlace(BlockEvent.EntityMultiPlaceEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        boolean suppressed = false;
        for (net.neoforged.neoforge.common.util.BlockSnapshot snapshot : event.getReplacedBlockSnapshots()) {
            BlockPos pos = snapshot.getPos();
            if (shouldSuppressInteraction(player, pos)) {
                suppressed = true;
                ForeignPerceptionService.resendFakeBlock(player, pos);
            }
        }
        if (suppressed) {
            event.setCanceled(true);
        }
    }

    /** 検証・後方互換用に、fallbackを許可した共有サイト保証を行う。 */
    public static void ensureSharedSites(MinecraftServer server) {
        ForeignSiteTerrainService.ensureSharedSites(server);
    }

    /** 共有ワールド生成分と、必要なら異物fallbackを用意する。 */
    private static void ensureSharedSites(MinecraftServer server, boolean allowForeignFallback) {
        ForeignSiteTerrainService.ensureSharedSites(server, allowForeignFallback);
    }

    private static boolean foreignWorldgenModifierAvailable(MinecraftServer server) {
        return ForeignSiteTerrainService.foreignWorldgenModifierAvailable(server);
    }

    /** 生成前の検証が同じ座標を先取りして地形を保存できるよう、保証生成の計算を公開する。 */
    public static BlockPos plannedSharedEdgePosition(MinecraftServer server) {
        return ForeignSiteTerrainService.plannedSharedEdgePosition(server);
    }

    public static BlockPos plannedSharedForeignPosition(MinecraftServer server) {
        return ForeignSiteTerrainService.plannedSharedForeignPosition(server);
    }

    /** worldgen中に高さ探索せず比較できる、共有異物のシード決定論平面位置。 */
    public static BlockPos plannedSharedForeignPlanarPosition(MinecraftServer server) {
        return ForeignSiteTerrainService.plannedSharedForeignPlanarPosition(server);
    }

    /**
     * worldgenスレッドではSavedDataへ触れず、論理位置だけをserver tickへ引き渡す。
     * ここでチャンク要求や台帳走査をすると、生成スレッドとサーバー本体が相互に止まりうる。
     */
    public static boolean queueSharedForeignFromWorldgen(MinecraftServer server, int surfaceY) {
        return ForeignSiteTerrainService.queueSharedForeignFromWorldgen(server, surfaceY);
    }

    /** 目標chunkへ到達したが海上/水底だったとき、worldgen評価後にだけ従来の陸地探索へ逃がす。 */
    public static boolean queueSharedForeignFallbackFromWorldgen(MinecraftServer server) {
        return ForeignSiteTerrainService.queueSharedForeignFallbackFromWorldgen(server);
    }

    /** server tick本体と起動時検証の双方が、worldgenスレッドからの引き渡しを同じ順序で消費する。 */
    public static void processQueuedWorldgenSeeds(MinecraftServer server) {
        ForeignSiteTerrainService.processQueuedWorldgenSeeds(server);
    }

    public static BlockPos plannedPersonalForeignPosition(MinecraftServer server, UUID player) {
        return ForeignSiteTerrainService.plannedPersonalForeignPosition(server, personalForeignId(player));
    }

    public static ForeignWorldData.ForeignSite ensurePersonalForeign(MinecraftServer server, ServerPlayer player) {
        String id = personalForeignId(player.getUUID());
        ForeignWorldData data = data(server);
        Optional<ForeignWorldData.ForeignSite> existing = data.site(id);
        if (existing.isPresent()) {
            ForeignPerceptionService.markDiscovered(player, existing.get());
            return existing.get();
        }
        BlockPos pos = plannedPersonalForeignPosition(server, player.getUUID());
        ForeignWorldData.ForeignSite site = createForeignSite(server, id, pos, player.getUUID());
        ForeignPerceptionService.markDiscovered(player, site);
        return site;
    }

    public static String personalForeignId(UUID player) {
        return "foreign_personal_" + player;
    }

    public static ForeignWorldData.ForeignSite createForeignSite(MinecraftServer server, String id, BlockPos center, UUID owner) {
        return ForeignSiteTerrainService.createForeignSite(server, id, center, owner);
    }

    public static ForeignWorldData.ForeignSite createEdgeLand(MinecraftServer server, String id, BlockPos center) {
        return ForeignSiteTerrainService.createEdgeLand(server, id, center);
    }

    /** 実ブロック追従。変わった位置の偽表示を外し、発見者へ現在の実状態を送り直す。 */
    public static void synchronizeRealBlocks(MinecraftServer server) {
        ForeignPerceptionService.synchronizeRealBlocks(server);
    }

    public static boolean shouldSuppressInteraction(ServerPlayer player, BlockPos pos) {
        return ForeignPerceptionService.shouldSuppressInteraction(player, pos);
    }

    /** 異物の欠損接触から国への片道転移。不安定対象は現実側異物の個別層残置へ移す。 */
    public static boolean enterForeign(ServerPlayer player, ForeignWorldData.ForeignSite site) {
        return ForeignTransferService.enterForeign(player, site, () -> isDiscoverer(player, site));
    }

    /** 消費・素材系の非装備持ち物だけが不安定対象。装備・携行器・登録済み拾得物は必ず届ける。 */
    public static boolean isUnstableCandidate(ItemStack stack) {
        return ForeignTransferService.isUnstableCandidate(stack);
    }

    public static boolean isUnstableCandidate(ServerPlayer player, ItemStack stack) {
        return ForeignTransferService.isUnstableCandidate(player, stack);
    }

    /** 携行器内の入れ子位置を外側スロットと衝突させないための決定論キー。 */
    public static long nestedUnstableSlotKey(long slotKey, int nestedIndex) {
        return ForeignTransferService.nestedUnstableSlotKey(slotKey, nestedIndex);
    }

    /** 正典未確定の減損率を埋める実装初期値。スタック単位25%を、世界/人/異物/位置から決定論的に引く。 */
    public static boolean shouldLeaveBehind(ServerPlayer player, ForeignWorldData.ForeignSite site, long slot, ItemStack stack) {
        return ForeignTransferService.shouldLeaveBehind(player, site, slot, stack);
    }

    /** 検証・将来のUIが残置量だけを読むための参照。書き込みは転移/拾得経路に限定する。 */
    public static int countLeftoverItems(ServerPlayer player, ForeignWorldData.ForeignSite site, Item item) {
        return ForeignTransferService.countLeftoverItems(player, site, item);
    }

    /** 残置表示実体の拾得が成功した後に、個別層レコードから同じスロットを外す。 */
    public static void onLeftoverPicked(ServerPlayer player, String placementId) {
        ForeignTransferService.onLeftoverPicked(player, placementId);
    }

    public static String leftoverPlacementId(ForeignWorldData.ForeignSite site, UUID player, int slot) {
        return ForeignTransferService.leftoverPlacementId(site, player, slot);
    }

    /** 再訪時だけ、本人にだけ見える拾得表示として残置品を再発現させる。 */
    public static void ensureLeftoverEntities(ServerPlayer player) {
        ForeignTransferService.ensureLeftoverEntities(player);
    }

    /** 縁の地探索時に、本人だけへ見える羅針盤の拾得表示を出す。失った場合も所持していなければ再提示する。 */
    public static void ensureEdgeCompassOffer(ServerPlayer player) {
        ForeignPerceptionService.ensureEdgeCompassOffer(player);
    }

    /** 距離優先の羅針盤指し先。現実では縁の地/異物、国内では第2章クリア者の未回収配達物を指す。 */
    public static Optional<CompassTarget> resolveCompassTarget(ServerPlayer player) {
        return ForeignPerceptionService.resolveCompassTarget(player);
    }

    public static boolean isDiscoverer(ServerPlayer player, ForeignWorldData.ForeignSite site) {
        return ForeignPerceptionService.isDiscoverer(player, site);
    }

    public static void markDiscovered(ServerPlayer player, ForeignWorldData.ForeignSite site) {
        ForeignPerceptionService.markDiscovered(player, site);
    }

    public static void sendOverlay(ServerPlayer player, ForeignWorldData.ForeignSite site) {
        ForeignPerceptionService.sendOverlay(player, site);
    }

    public static boolean isForeignContactRange(ServerPlayer player, BlockPos center) {
        return ForeignPerceptionService.isForeignContactRange(player, center);
    }

    public static boolean isSharedDiscoveryRange(ServerPlayer player, BlockPos center) {
        return ForeignPerceptionService.isSharedDiscoveryRange(player, center, SHARED_DISCOVERY_RADIUS);
    }

    public static void updateForeignContact(ServerPlayer player) {
        ForeignPerceptionService.updateForeignContact(player);
    }

    public static void syncCompassTarget(ServerPlayer player) {
        ForeignPerceptionService.syncCompassTarget(player);
    }

    /** worldgen発生分の地表捕捉を少量ずつ進める。戻り値は検証用の処理時間ns。 */
    public static long processWorldgenStaging(MinecraftServer server) {
        long start = System.nanoTime();
        boolean didWork = ForeignSiteTerrainService.processWorldgenStaging(server,
                site -> ForeignPerceptionService.sendOverlayToDiscoverers(server, site));
        long elapsed = System.nanoTime() - start;
        if (didWork) {
            com.understory.measurement.MeasurementGameplayService.recordForeignWorldgenStaging(server, elapsed);
        }
        return elapsed;
    }
}
