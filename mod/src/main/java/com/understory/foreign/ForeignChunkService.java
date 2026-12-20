package com.understory.foreign;

import com.understory.attachment.UnderstoryAttachments;
import com.understory.discard.AffinityDeliveryCompassService;
import com.understory.item.UnderstoryItems;
import com.understory.network.EdgeCompassTargetPayload;
import com.understory.persistence.PersistentEntityLifecycleService;
import com.understory.salvage.ContentPlacementIds;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * S2-01：縁の地・異物チャンク・縁の羅針盤・片道入口を束ねるサーバー権威サービス。
 * 異物の見え方は実ブロックへ重ねる偽表示で、発見者だけへ送る。実ブロックが変わった位置は
 * 偽表示を外して追従し、発見者が偽表示位置を掘る/置く操作は遮断して齟齬を残さない。
 */
public final class ForeignChunkService {
    public static final int SHARED_DISCOVERY_RADIUS = 48;
    private static final int CONTACT_TICKS_REQUIRED = 10;
    private static final int COMPASS_BASE_RANGE = 320;
    private static final int COMPASS_DISCARD_RANGE_BONUS = 128;
    private static final int CULMINATED_DISCARD_THRESHOLD = 64;
    private static final Map<UUID, Integer> contactTicks = new HashMap<>();
    private static final Map<UUID, String> compassSyncCache = new HashMap<>();
    private static final List<PendingOverlay> pendingOverlays = new ArrayList<>();

    private record PendingOverlay(UUID playerId, String siteId, int delay) {
    }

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
            String cached = compassSyncCache.get(player.getUUID());
            if (cached != null && !"empty".equals(cached)) {
                compassSyncCache.put(player.getUUID(), "empty");
                PacketDistributor.sendToPlayer(player, EdgeCompassTargetPayload.empty());
            }
            return;
        }
        if (overworld) {
            updateForeignContact(player);
        }
        if (player.tickCount % 20 != 0) {
            return;
        }
        if (overworld) {
            MinecraftServer server = player.getServer();
            ensureSharedSites(server, !foreignWorldgenModifierAvailable(server));
            ensurePersonalForeign(server, player);
            discoverSharedForeignNear(player);
            maybeCreateCulminatedForeign(server, player);
            ensureEdgeCompassOffer(player);
            ensureLeftoverEntities(player);
        }
        syncCompassTarget(player);
        if (overworld) {
            emitForeignCue(player);
        }
    }


    public static void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            contactTicks.remove(player.getUUID());
            compassSyncCache.remove(player.getUUID());
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        processPendingOverlays(server);
        processQueuedWorldgenSeeds(server);
        // 縁の地だけはサーバー起動直後に用意する。共有異物のfallbackをここで即時発火すると、
        // 目標chunkがspawn事前生成の外側にある通常seedで正式featureより先へ決まってしまう。
        ensureSharedSites(server, false);
        processWorldgenStaging(server);
        if (server.getTickCount() % 20 == 0) {
            synchronizeRealBlocks(server);
        }
    }

    public static void onChunkWatch(ChunkWatchEvent.Watch event) {
        ServerPlayer player = event.getPlayer();
        ChunkPos chunk = event.getPos();
        ForeignWorldData worldData = data(player.getServer());
        BlockPos chunkCenter = new BlockPos(chunk.getMinBlockX() + 8, 0, chunk.getMinBlockZ() + 8);
        double queryRadius = Math.sqrt(2.0D) * (8.0D + worldData.maxSiteRadius()) + 1.0D;
        for (ForeignWorldData.ForeignSite site : worldData.foreignSitesNear(chunkCenter, queryRadius)) {
            if (isDiscoverer(player, site) && intersectsChunk(site, chunk)) {
                queueOverlayResend(player.getUUID(), site.id);
            }
        }
    }

    /** 発見者が偽表示の位置を掘ると、見えている異物ではなく裏の実ブロックを掘ることになる。これを防ぐ。 */
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.getPlayer() instanceof ServerPlayer player && shouldSuppressInteraction(player, event.getPos())) {
            event.setCanceled(true);
            resendFakeBlock(player, event.getPos());
        }
    }

    /** 設置についても同じ位置ずれを防ぐ。非発見者は実世界だけを見るため抑制しない。 */
    public static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && shouldSuppressInteraction(player, event.getPos())) {
            event.setCanceled(true);
            resendFakeBlock(player, event.getPos());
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
                resendFakeBlock(player, pos);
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
            markDiscovered(player, existing.get());
            return existing.get();
        }
        BlockPos pos = plannedPersonalForeignPosition(server, player.getUUID());
        ForeignWorldData.ForeignSite site = createForeignSite(server, id, pos, player.getUUID());
        markDiscovered(player, site);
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
        ServerLevel overworld = server.overworld();
        ForeignWorldData data = data(server);
        boolean dirty = false;
        for (ForeignWorldData.ForeignSite site : data.sites().values()) {
            if (!site.isForeign()) {
                continue;
            }
            List<BlockPos> removed = new ArrayList<>();
            for (Map.Entry<BlockPos, ForeignWorldData.OverlayBlock> entry : site.overlayBlocks.entrySet()) {
                BlockPos pos = entry.getKey();
                if (!overworld.isLoaded(pos)) {
                    continue;
                }
                BlockState current = overworld.getBlockState(pos);
                if (!current.equals(entry.getValue().baseState())) {
                    removed.add(pos.immutable());
                    for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                        if (isDiscoverer(player, site)) {
                            player.connection.send(new ClientboundBlockUpdatePacket(pos, current));
                        }
                    }
                }
            }
            for (BlockPos pos : removed) {
                site.overlayBlocks.remove(pos);
                dirty = true;
            }
        }
        if (dirty) {
            data.setDirty();
        }
    }

    public static boolean shouldSuppressInteraction(ServerPlayer player, BlockPos pos) {
        if (!player.serverLevel().dimension().equals(player.getServer().overworld().dimension())) {
            return false;
        }
        ForeignWorldData worldData = data(player.getServer());
        double queryRadius = worldData.maxSiteRadius() + 2.0D;
        for (ForeignWorldData.ForeignSite site : worldData.foreignSitesNear(pos, queryRadius)) {
            if (isDiscoverer(player, site) && site.overlayBlocks.containsKey(pos.immutable())) {
                return true;
            }
        }
        return false;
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
        if (hasEdgeCompass(player)) {
            return;
        }
        for (ForeignWorldData.ForeignSite site : data(player.getServer()).sitesNear(player.blockPosition(), 12.0D)) {
            if (!site.isEdgeLand()) {
                continue;
            }
            BlockPos center = site.centerPos();
            String placementId = ContentPlacementIds.edgeCompass(site.id, player.getUUID());
            ServerLevel level = player.serverLevel();
            ItemStack compass = new ItemStack(UnderstoryItems.EDGE_COMPASS.get(), 1);
            PersistentEntityLifecycleService.Resolution<SalvageObjectEntity> offer = PersistentEntityLifecycleService.reconcile(
                    level,
                    SalvageObjectEntity.class,
                    PersistentEntityLifecycleService.SearchArea.aroundBlock(center, 8),
                    entity -> placementId.equals(entity.placementId()),
                    true,
                    true,
                    () -> new SalvageObjectEntity(UnderstoryEntities.SALVAGE_OBJECT.get(), level),
                    entity -> {
                        entity.configure(placementId, SalvageObjectData.INDIVIDUAL, Optional.empty(), Optional.of(player.getUUID()), compass);
                        entity.setPos(center.getX() + 0.5, center.getY() + 0.2, center.getZ() + 0.5);
                    });
            if (offer.action() != PersistentEntityLifecycleService.LifecycleAction.SPAWNED) {
                return;
            }
            player.connection.send(new ClientboundSoundPacket(
                    BuiltInRegistries.SOUND_EVENT.wrapAsHolder(com.understory.sound.UnderstorySoundEvents.WORLD_FOREIGN_ECHO.get()), SoundSource.AMBIENT,
                    center.getX() + 0.5, center.getY() + 0.6, center.getZ() + 0.5,
                    0.35F, 0.6F, player.getRandom().nextLong()));
            return;
        }
    }

    /** 距離優先の羅針盤指し先。現実では縁の地/異物、国内では第2章クリア者の未回収配達物を指す。 */
    public static Optional<CompassTarget> resolveCompassTarget(ServerPlayer player) {
        if (!hasEdgeCompass(player)) {
            return Optional.empty();
        }
        if (player.serverLevel().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return AffinityDeliveryCompassService.resolveTarget(player)
                    .map(target -> new CompassTarget(target.pos(), EdgeCompassTargetPayload.TYPE_AFFINITY_DELIVERY, target.distanceSqr()));
        }
        if (!player.serverLevel().dimension().equals(player.getServer().overworld().dimension())) {
            return Optional.empty();
        }
        int discarded = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get())
                .discardStatistics().getOrDefault("total_count", 0);
        double range = COMPASS_BASE_RANGE + Math.min(COMPASS_DISCARD_RANGE_BONUS, Math.max(0, discarded));
        CompassTarget nearest = null;
        for (ForeignWorldData.ForeignSite site : data(player.getServer()).sitesNear(player.blockPosition(), range)) {
            boolean visibleTarget = site.isEdgeLand()
                    || site.owner == null
                    || site.owner.equals(player.getUUID())
                    || isDiscoverer(player, site);
            if (!visibleTarget) {
                continue;
            }
            double distance = horizontalDistanceSqr(player.blockPosition(), site.centerPos());
            int type = site.isEdgeLand()
                    ? EdgeCompassTargetPayload.TYPE_EDGE_LAND
                    : EdgeCompassTargetPayload.TYPE_FOREIGN;
            if (nearest == null || distance < nearest.distanceSqr()) {
                nearest = new CompassTarget(site.centerPos(), type, distance);
            }
        }
        return Optional.ofNullable(nearest);
    }

    public static boolean isDiscoverer(ServerPlayer player, ForeignWorldData.ForeignSite site) {
        if (site.owner != null && site.owner.equals(player.getUUID())) {
            return true;
        }
        return player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get())
                .discoveredForeignObjects().contains(site.id);
    }

    public static void markDiscovered(ServerPlayer player, ForeignWorldData.ForeignSite site) {
        boolean alreadyRecorded = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get())
                .discoveredForeignObjects().contains(site.id);
        if (alreadyRecorded) {
            return;
        }
        var current = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), current.withDiscoveredForeignObject(site.id));
        if (site.isForeign()) {
            sendOverlay(player, site);
            if (site.owner == null) {
                com.understory.measurement.MeasurementGameplayService.recordSharedForeignDiscovered(player, site);
            }
        }
    }

    public static void sendOverlay(ServerPlayer player, ForeignWorldData.ForeignSite site) {
        if (!player.serverLevel().dimension().equals(player.getServer().overworld().dimension())) {
            return;
        }
        for (Map.Entry<BlockPos, ForeignWorldData.OverlayBlock> entry : site.overlayBlocks.entrySet()) {
            player.connection.send(new ClientboundBlockUpdatePacket(entry.getKey(), entry.getValue().fakeState()));
        }
    }

    private static void discoverSharedForeignNear(ServerPlayer player) {
        for (ForeignWorldData.ForeignSite site : data(player.getServer()).foreignSitesNear(player.blockPosition(), SHARED_DISCOVERY_RADIUS)) {
            if (site.owner != null || isDiscoverer(player, site)) {
                continue;
            }
            markDiscovered(player, site);
        }
    }

    private static void maybeCreateCulminatedForeign(MinecraftServer server, ServerPlayer player) {
        int discarded = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get())
                .discardStatistics().getOrDefault("total_count", 0);
        if (discarded < CULMINATED_DISCARD_THRESHOLD) {
            return;
        }
        String id = "foreign_culminated_" + player.getUUID();
        if (data(server).site(id).isPresent()) {
            return;
        }
        BlockPos pos = findLandPosition(server.overworld(), player.blockPosition(), 48, ForeignDeterminism.hash(id, server.overworld().getSeed()));
        ForeignWorldData.ForeignSite site = createForeignSite(server, id, pos, player.getUUID());
        markDiscovered(player, site);
    }

    public static boolean isForeignContactRange(ServerPlayer player, BlockPos center) {
        double horizontal = horizontalDistanceSqr(player.blockPosition(), center);
        return horizontal <= 2.4 * 2.4 && Math.abs(player.getY() - center.getY()) <= 5.0;
    }

    public static boolean isSharedDiscoveryRange(ServerPlayer player, BlockPos center) {
        return horizontalDistanceSqr(player.blockPosition(), center) <= SHARED_DISCOVERY_RADIUS * SHARED_DISCOVERY_RADIUS;
    }

    public static void updateForeignContact(ServerPlayer player) {
        boolean inContact = false;
        for (ForeignWorldData.ForeignSite site : data(player.getServer()).foreignSitesNear(player.blockPosition(), 2.4D)) {
            if (!isDiscoverer(player, site)) {
                continue;
            }
            BlockPos center = site.centerPos();
            if (isForeignContactRange(player, center)) {
                inContact = true;
                int count = contactTicks.getOrDefault(player.getUUID(), 0) + 1;
                contactTicks.put(player.getUUID(), count);
                if (count >= CONTACT_TICKS_REQUIRED) {
                    contactTicks.remove(player.getUUID());
                    enterForeign(player, site);
                }
                break;
            }
        }
        if (!inContact) {
            contactTicks.remove(player.getUUID());
        }
    }

    public static void syncCompassTarget(ServerPlayer player) {
        Optional<CompassTarget> target = resolveCompassTarget(player);
        String key = target.map(value -> value.pos().asLong() + ":" + value.targetType()).orElse("empty");
        if (key.equals(compassSyncCache.get(player.getUUID()))) {
            return;
        }
        compassSyncCache.put(player.getUUID(), key);
        EdgeCompassTargetPayload payload = target
                .map(value -> new EdgeCompassTargetPayload(true, value.pos(), value.targetType()))
                .orElseGet(EdgeCompassTargetPayload::empty);
        PacketDistributor.sendToPlayer(player, payload);
    }

    private static void emitForeignCue(ServerPlayer player) {
        if (player.tickCount % 100 != 0) {
            return;
        }
        for (ForeignWorldData.ForeignSite site : data(player.getServer()).foreignSitesNear(player.blockPosition(), 72.0D)) {
            boolean discoverer = isDiscoverer(player, site);
            if (!discoverer && site.owner != null) {
                continue;
            }
            BlockPos center = site.centerPos();
            double distance = horizontalDistanceSqr(player.blockPosition(), center);
            if (!discoverer) {
                // 共有異物は発見確定より手前で、地形を明示せず「何かある」程度の弱い気配だけを出す。
                if (distance <= 72.0 * 72.0) {
                    player.serverLevel().sendParticles(player, ParticleTypes.END_ROD, true,
                            center.getX() + 0.5, center.getY() + 1.4, center.getZ() + 0.5,
                            3, 1.8, 0.7, 1.8, 0.0);
                    player.connection.send(new ClientboundSoundPacket(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(com.understory.sound.UnderstorySoundEvents.WORLD_FOREIGN_NOISE.get()), SoundSource.AMBIENT,
                            center.getX() + 0.5, center.getY() + 1.0, center.getZ() + 0.5,
                            0.45F, 0.45F, player.getRandom().nextLong()));
                }
                continue;
            }
            if (distance > 18.0 * 18.0) {
                continue;
            }
            player.serverLevel().sendParticles(player, ParticleTypes.PORTAL, true,
                    center.getX() + 0.5, center.getY() + 1.2, center.getZ() + 0.5,
                    8, 0.8, 0.5, 0.8, 0.01);
            player.connection.send(new ClientboundSoundPacket(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(com.understory.sound.UnderstorySoundEvents.WORLD_FOREIGN_NOISE.get()), SoundSource.AMBIENT,
                    center.getX() + 0.5, center.getY() + 1.0, center.getZ() + 0.5,
                    0.80F, 0.55F, player.getRandom().nextLong()));
        }
    }


    private static void queueOverlayResend(UUID playerId, String siteId) {
        synchronized (pendingOverlays) {
            for (PendingOverlay pending : pendingOverlays) {
                if (pending.playerId.equals(playerId) && pending.siteId.equals(siteId)) {
                    return;
                }
            }
            pendingOverlays.add(new PendingOverlay(playerId, siteId, 2));
        }
    }

    private static void processPendingOverlays(MinecraftServer server) {
        List<PendingOverlay> due = new ArrayList<>();
        synchronized (pendingOverlays) {
            for (int i = pendingOverlays.size() - 1; i >= 0; i--) {
                PendingOverlay pending = pendingOverlays.get(i);
                if (pending.delay <= 1) {
                    due.add(pending);
                    pendingOverlays.remove(i);
                } else {
                    pendingOverlays.set(i, new PendingOverlay(pending.playerId, pending.siteId, pending.delay - 1));
                }
            }
        }
        for (PendingOverlay pending : due) {
            ServerPlayer player = server.getPlayerList().getPlayer(pending.playerId);
            Optional<ForeignWorldData.ForeignSite> site = data(server).site(pending.siteId);
            if (player != null && site.isPresent() && isDiscoverer(player, site.get())) {
                sendOverlay(player, site.get());
            }
        }
    }

    private static void resendFakeBlock(ServerPlayer player, BlockPos pos) {
        ForeignWorldData worldData = data(player.getServer());
        double queryRadius = worldData.maxSiteRadius() + 2.0D;
        for (ForeignWorldData.ForeignSite site : worldData.foreignSitesNear(pos, queryRadius)) {
            ForeignWorldData.OverlayBlock overlay = site.overlayBlocks.get(pos.immutable());
            if (overlay != null && isDiscoverer(player, site)) {
                player.connection.send(new ClientboundBlockUpdatePacket(pos, overlay.fakeState()));
                // 採掘拒否通知がイベント処理後に実ブロックで上書きする経路があるため、
                // 2tick後にもう一度偽表示を送って見た目を確定させる。
                queueOverlayResend(player.getUUID(), site.id);
            }
        }
    }

    private static boolean intersectsChunk(ForeignWorldData.ForeignSite site, ChunkPos chunk) {
        BlockPos center = site.centerPos();
        int minX = chunk.getMinBlockX() - site.radius;
        int maxX = chunk.getMaxBlockX() + site.radius;
        int minZ = chunk.getMinBlockZ() - site.radius;
        int maxZ = chunk.getMaxBlockZ() + site.radius;
        return center.getX() >= minX && center.getX() <= maxX && center.getZ() >= minZ && center.getZ() <= maxZ;
    }

    /** worldgen発生分の地表捕捉を少量ずつ進める。戻り値は検証用の処理時間ns。 */
    public static long processWorldgenStaging(MinecraftServer server) {
        long start = System.nanoTime();
        boolean didWork = ForeignSiteTerrainService.processWorldgenStaging(server, site -> {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (isDiscoverer(player, site)) {
                    sendOverlay(player, site);
                }
            }
        });
        long elapsed = System.nanoTime() - start;
        if (didWork) {
            com.understory.measurement.MeasurementGameplayService.recordForeignWorldgenStaging(server, elapsed);
        }
        return elapsed;
    }

    private static BlockPos findLandPosition(ServerLevel level, BlockPos base, int preferredRadius, long hash) {
        return ForeignSiteTerrainService.findLandPosition(level, base, preferredRadius, hash);
    }

    private static BlockPos findTopSolid(ServerLevel level, int x, int startY, int z) {
        return ForeignSiteTerrainService.findTopSolid(level, x, startY, z);
    }

    private static boolean hasEdgeCompass(ServerPlayer player) {
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(UnderstoryItems.EDGE_COMPASS.get())) {
                return true;
            }
        }
        for (ItemStack stack : player.getInventory().offhand) {
            if (stack.is(UnderstoryItems.EDGE_COMPASS.get())) {
                return true;
            }
        }
        return false;
    }

    private static double horizontalDistanceSqr(BlockPos a, BlockPos b) {
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return dx * dx + dz * dz;
    }


}
