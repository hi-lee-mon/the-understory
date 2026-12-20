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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 異物の知覚（発見者overlay・偽表示同期・発見記録・縁の羅針盤・cue・接触tick）を束ねるサーバー権威service。
 * 公開入口は `ForeignChunkService` facadeへ残し、ここはpackage-internalの実装owner。
 * 発見者にだけ見せる状態をoverlay系とperception系で共有するため1つのserviceへまとめる。
 */
final class ForeignPerceptionService {
    private static final int CONTACT_TICKS_REQUIRED = 10;
    private static final int COMPASS_BASE_RANGE = 320;
    private static final int COMPASS_DISCARD_RANGE_BONUS = 128;
    private static final int CULMINATED_DISCARD_THRESHOLD = 64;
    private static final Map<UUID, Integer> contactTicks = new HashMap<>();
    private static final Map<UUID, String> compassSyncCache = new HashMap<>();
    private static final List<PendingOverlay> pendingOverlays = new ArrayList<>();

    private record PendingOverlay(UUID playerId, String siteId, int delay) {
    }

    private ForeignPerceptionService() {
    }

    /** 実ブロック追従。変わった位置の偽表示を外し、発見者へ現在の実状態を送り直す。 */
    static void synchronizeRealBlocks(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        ForeignWorldData data = ForeignWorldData.get(server);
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

    static boolean shouldSuppressInteraction(ServerPlayer player, BlockPos pos) {
        if (!player.serverLevel().dimension().equals(player.getServer().overworld().dimension())) {
            return false;
        }
        ForeignWorldData worldData = ForeignWorldData.get(player.getServer());
        double queryRadius = worldData.maxSiteRadius() + 2.0D;
        for (ForeignWorldData.ForeignSite site : worldData.foreignSitesNear(pos, queryRadius)) {
            if (isDiscoverer(player, site) && site.overlayBlocks.containsKey(pos.immutable())) {
                return true;
            }
        }
        return false;
    }

    /** 縁の地探索時に、本人だけへ見える羅針盤の拾得表示を出す。失った場合も所持していなければ再提示する。 */
    static void ensureEdgeCompassOffer(ServerPlayer player) {
        if (hasEdgeCompass(player)) {
            return;
        }
        for (ForeignWorldData.ForeignSite site : ForeignWorldData.get(player.getServer()).sitesNear(player.blockPosition(), 12.0D)) {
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
    static Optional<ForeignChunkService.CompassTarget> resolveCompassTarget(ServerPlayer player) {
        if (!hasEdgeCompass(player)) {
            return Optional.empty();
        }
        if (player.serverLevel().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return AffinityDeliveryCompassService.resolveTarget(player)
                    .map(target -> new ForeignChunkService.CompassTarget(target.pos(), EdgeCompassTargetPayload.TYPE_AFFINITY_DELIVERY, target.distanceSqr()));
        }
        if (!player.serverLevel().dimension().equals(player.getServer().overworld().dimension())) {
            return Optional.empty();
        }
        int discarded = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get())
                .discardStatistics().getOrDefault("total_count", 0);
        double range = COMPASS_BASE_RANGE + Math.min(COMPASS_DISCARD_RANGE_BONUS, Math.max(0, discarded));
        ForeignChunkService.CompassTarget nearest = null;
        for (ForeignWorldData.ForeignSite site : ForeignWorldData.get(player.getServer()).sitesNear(player.blockPosition(), range)) {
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
                nearest = new ForeignChunkService.CompassTarget(site.centerPos(), type, distance);
            }
        }
        return Optional.ofNullable(nearest);
    }

    static boolean isDiscoverer(ServerPlayer player, ForeignWorldData.ForeignSite site) {
        if (site.owner != null && site.owner.equals(player.getUUID())) {
            return true;
        }
        return player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get())
                .discoveredForeignObjects().contains(site.id);
    }

    static void markDiscovered(ServerPlayer player, ForeignWorldData.ForeignSite site) {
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

    static void sendOverlay(ServerPlayer player, ForeignWorldData.ForeignSite site) {
        if (!player.serverLevel().dimension().equals(player.getServer().overworld().dimension())) {
            return;
        }
        for (Map.Entry<BlockPos, ForeignWorldData.OverlayBlock> entry : site.overlayBlocks.entrySet()) {
            player.connection.send(new ClientboundBlockUpdatePacket(entry.getKey(), entry.getValue().fakeState()));
        }
    }

    /** worldgen段階生成の完了時に、発見者だけへoverlayを送る。 */
    static void sendOverlayToDiscoverers(MinecraftServer server, ForeignWorldData.ForeignSite site) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (isDiscoverer(player, site)) {
                sendOverlay(player, site);
            }
        }
    }

    static void discoverSharedForeignNear(ServerPlayer player, double radius) {
        for (ForeignWorldData.ForeignSite site : ForeignWorldData.get(player.getServer()).foreignSitesNear(player.blockPosition(), radius)) {
            if (site.owner != null || isDiscoverer(player, site)) {
                continue;
            }
            markDiscovered(player, site);
        }
    }

    static void maybeCreateCulminatedForeign(MinecraftServer server, ServerPlayer player) {
        int discarded = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get())
                .discardStatistics().getOrDefault("total_count", 0);
        if (discarded < CULMINATED_DISCARD_THRESHOLD) {
            return;
        }
        String id = "foreign_culminated_" + player.getUUID();
        if (ForeignWorldData.get(server).site(id).isPresent()) {
            return;
        }
        BlockPos pos = ForeignSiteTerrainService.findLandPosition(server.overworld(), player.blockPosition(), 48, ForeignDeterminism.hash(id, server.overworld().getSeed()));
        ForeignWorldData.ForeignSite site = ForeignSiteTerrainService.createForeignSite(server, id, pos, player.getUUID());
        markDiscovered(player, site);
    }

    static boolean isForeignContactRange(ServerPlayer player, BlockPos center) {
        double horizontal = horizontalDistanceSqr(player.blockPosition(), center);
        return horizontal <= 2.4 * 2.4 && Math.abs(player.getY() - center.getY()) <= 5.0;
    }

    static boolean isSharedDiscoveryRange(ServerPlayer player, BlockPos center, double radius) {
        return horizontalDistanceSqr(player.blockPosition(), center) <= radius * radius;
    }

    static void updateForeignContact(ServerPlayer player) {
        boolean inContact = false;
        for (ForeignWorldData.ForeignSite site : ForeignWorldData.get(player.getServer()).foreignSitesNear(player.blockPosition(), 2.4D)) {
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
                    ForeignTransferService.enterForeign(player, site, () -> isDiscoverer(player, site));
                }
                break;
            }
        }
        if (!inContact) {
            contactTicks.remove(player.getUUID());
        }
    }

    static void syncCompassTarget(ServerPlayer player) {
        Optional<ForeignChunkService.CompassTarget> target = resolveCompassTarget(player);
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

    /** overworld/国のどちらにもいない間は、残った羅針盤targetを空へ戻す。 */
    static void resetCompassTargetToEmpty(ServerPlayer player) {
        String cached = compassSyncCache.get(player.getUUID());
        if (cached != null && !"empty".equals(cached)) {
            compassSyncCache.put(player.getUUID(), "empty");
            PacketDistributor.sendToPlayer(player, EdgeCompassTargetPayload.empty());
        }
    }

    static void emitForeignCue(ServerPlayer player) {
        if (player.tickCount % 100 != 0) {
            return;
        }
        for (ForeignWorldData.ForeignSite site : ForeignWorldData.get(player.getServer()).foreignSitesNear(player.blockPosition(), 72.0D)) {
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

    /** logout時にplayer個別の接触tickと羅針盤cacheを外す。 */
    static void onPlayerLogout(ServerPlayer player) {
        contactTicks.remove(player.getUUID());
        compassSyncCache.remove(player.getUUID());
    }

    /** chunk再読込時に、発見者が見るべき異物のoverlay再送を予約する。 */
    static void onChunkWatch(ServerPlayer player, ChunkPos chunk) {
        ForeignWorldData worldData = ForeignWorldData.get(player.getServer());
        BlockPos chunkCenter = new BlockPos(chunk.getMinBlockX() + 8, 0, chunk.getMinBlockZ() + 8);
        double queryRadius = Math.sqrt(2.0D) * (8.0D + worldData.maxSiteRadius()) + 1.0D;
        for (ForeignWorldData.ForeignSite site : worldData.foreignSitesNear(chunkCenter, queryRadius)) {
            if (isDiscoverer(player, site) && intersectsChunk(site, chunk)) {
                queueOverlayResend(player.getUUID(), site.id);
            }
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

    static void processPendingOverlays(MinecraftServer server) {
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
            Optional<ForeignWorldData.ForeignSite> site = ForeignWorldData.get(server).site(pending.siteId);
            if (player != null && site.isPresent() && isDiscoverer(player, site.get())) {
                sendOverlay(player, site.get());
            }
        }
    }

    static void resendFakeBlock(ServerPlayer player, BlockPos pos) {
        ForeignWorldData worldData = ForeignWorldData.get(player.getServer());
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
