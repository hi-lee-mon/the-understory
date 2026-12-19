package com.understory.foreign;

import com.understory.attachment.PlayerNomiState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.discard.AffinityDeliveryCompassService;
import com.understory.discard.DiscardSiteService;
import com.understory.item.UnderstoryItems;
import com.understory.network.EdgeCompassTargetPayload;
import com.understory.persistence.PersistentEntityLifecycleService;
import com.understory.salvage.ContentPlacementIds;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.transfer.CarrySchema;
import com.understory.transfer.TransferService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.NonNullList;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.item.Equipable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * S2-01：縁の地・異物チャンク・縁の羅針盤・片道入口を束ねるサーバー権威サービス。
 * 異物の見え方は実ブロックへ重ねる偽表示で、発見者だけへ送る。実ブロックが変わった位置は
 * 偽表示を外して追従し、発見者が偽表示位置を掘る/置く操作は遮断して齟齬を残さない。
 */
public final class ForeignChunkService {
    private static final String SHARED_EDGE_ID = "edge_spawn_guarantee";
    private static final String SHARED_FOREIGN_ID = "foreign_shared_spawn";
    private static final int FOREIGN_RADIUS = 20;
    private static final int EDGE_RADIUS = 9;
    private static final int SHARED_DISCOVERY_RADIUS = 48;
    private static final int CONTACT_TICKS_REQUIRED = 10;
    private static final int COMPASS_BASE_RANGE = 320;
    private static final int COMPASS_DISCARD_RANGE_BONUS = 128;
    private static final int CULMINATED_DISCARD_THRESHOLD = 64;
    private static final int WORLDGEN_STAGE_COLUMNS_PER_TICK = 1;

    private static final Map<UUID, Integer> contactTicks = new HashMap<>();
    private static final Map<UUID, String> compassSyncCache = new HashMap<>();
    private static final List<PendingOverlay> pendingOverlays = new ArrayList<>();
    private static final ConcurrentLinkedQueue<PendingWorldgenSeed> PENDING_WORLDGEN_SEEDS = new ConcurrentLinkedQueue<>();

    private enum AuxiliaryKind {
        CURSOR,
        CRAFTING
    }

    private record AuxiliaryStack(ItemStack stack, long slotKey, AuxiliaryKind kind, int craftSlot) {
    }

    private record PendingOverlay(UUID playerId, String siteId, int delay) {
    }

    private record PendingWorldgenSeed(MinecraftServer server, BlockPos center, boolean useLandFallback) {
    }

    public record CompassTarget(BlockPos pos, int targetType, double distanceSqr) {
    }

    private record UnstablePreparation(
            List<ItemStack> inventoryBefore,
            List<ItemStack> enderChestBefore,
            ItemStack carriedBefore,
            List<ItemStack> craftingBefore,
            List<ItemStack> leftovers) {
    }

    private ForeignChunkService() {
    }

    public static ForeignWorldData data(MinecraftServer server) {
        return server.overworld().getDataStorage()
                .computeIfAbsent(ForeignWorldData.factory(), ForeignWorldData.DATA_NAME);
    }

    /** スポーン圏内に保証された共有縁の地。番人などの現実側接続NPCが同じ正本位置を引く。 */
    public static Optional<ForeignWorldData.ForeignSite> sharedEdgeLand(MinecraftServer server) {
        return data(server).site(SHARED_EDGE_ID);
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
        for (ForeignWorldData.ForeignSite site : data(player.getServer()).sites().values()) {
            if (site.isForeign() && isDiscoverer(player, site) && intersectsChunk(site, chunk)) {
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
        ensureSharedSites(server, true);
    }

    /** 共有ワールド生成分と、必要なら異物fallbackを用意する。 */
    private static void ensureSharedSites(MinecraftServer server, boolean allowForeignFallback) {
        ForeignWorldData data = data(server);
        if (data.site(SHARED_EDGE_ID).isEmpty()) {
            createEdgeLand(server, SHARED_EDGE_ID, plannedSharedEdgePosition(server));
        }
        if (allowForeignFallback && data.site(SHARED_FOREIGN_ID).isEmpty()) {
            // biome modifier登録自体が欠けた環境でも生成保証を落とさない。
            seedSharedForeignFallback(server);
        }
    }

    private static boolean foreignWorldgenModifierAvailable(MinecraftServer server) {
        return server.registryAccess()
                .registryOrThrow(net.neoforged.neoforge.registries.NeoForgeRegistries.Keys.BIOME_MODIFIERS)
                .containsKey(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("understory", "foreign_object"));
    }

    /** 生成前の検証が同じ座標を先取りして地形を保存できるよう、保証生成の計算を公開する。 */
    public static BlockPos plannedSharedEdgePosition(MinecraftServer server) {
        return findOpenLandPosition(server.overworld(), server.overworld().getSharedSpawnPos(), 96, hashCode("edge", server.overworld().getSeed()));
    }

    public static BlockPos plannedSharedForeignPosition(MinecraftServer server) {
        return plannedSharedForeignPlanarPosition(server);
    }

    /** worldgen中に高さ探索せず比較できる、共有異物のシード決定論平面位置。 */
    public static BlockPos plannedSharedForeignPlanarPosition(MinecraftServer server) {
        BlockPos spawn = server.overworld().getSharedSpawnPos();
        long hash = hashCode("foreign_worldgen_plan", server.overworld().getSeed());
        double angle = Math.floorMod(hash, 360) * Math.PI / 180.0D;
        int radius = 112 + Math.floorMod((int) (hash >>> 8), 5) * 8;
        int x = spawn.getX() + (int) Math.round(Math.cos(angle) * radius);
        int z = spawn.getZ() + (int) Math.round(Math.sin(angle) * radius);
        return new BlockPos(x, spawn.getY(), z);
    }

    /** biome modifierを拾えなかった環境や、目標chunk不適地の評価後に使うfallback。こちらはS1と同じ陸地探索を使う。 */
    private static boolean seedSharedForeignFallback(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        BlockPos center = findLandPosition(overworld, overworld.getSharedSpawnPos(), 112,
                hashCode("foreign", overworld.getSeed()), occupiedSiteCenters(server), 64);
        return seedSharedForeignAt(server, center);
    }

    /**
     * worldgenスレッドではSavedDataへ触れず、論理位置だけをserver tickへ引き渡す。
     * ここでチャンク要求や台帳走査をすると、生成スレッドとサーバー本体が相互に止まりうる。
     */
    public static boolean queueSharedForeignFromWorldgen(MinecraftServer server, int surfaceY) {
        BlockPos planar = plannedSharedForeignPlanarPosition(server);
        int centerY = surfaceY;
        if (centerY <= server.overworld().getMinBuildHeight()) {
            centerY = planar.getY();
        }
        PENDING_WORLDGEN_SEEDS.add(new PendingWorldgenSeed(server, new BlockPos(planar.getX(), centerY, planar.getZ()), false));
        return true;
    }

    /** 目標chunkへ到達したが海上/水底だったとき、worldgen評価後にだけ従来の陸地探索へ逃がす。 */
    public static boolean queueSharedForeignFallbackFromWorldgen(MinecraftServer server) {
        PENDING_WORLDGEN_SEEDS.add(new PendingWorldgenSeed(server, BlockPos.ZERO, true));
        return true;
    }

    /** server tick本体と起動時検証の双方が、worldgenスレッドからの引き渡しを同じ順序で消費する。 */
    public static void processQueuedWorldgenSeeds(MinecraftServer server) {
        PendingWorldgenSeed pending;
        while ((pending = PENDING_WORLDGEN_SEEDS.poll()) != null) {
            if (pending.server() == server) {
                if (pending.useLandFallback()) {
                    seedSharedForeignFallback(server);
                } else {
                    seedSharedForeignAt(server, pending.center());
                }
            }
        }
    }

    private static boolean seedSharedForeignAt(MinecraftServer server, BlockPos center) {
        ForeignWorldData data = data(server);
        if (data.site(SHARED_FOREIGN_ID).isPresent()) {
            return false;
        }
        int variant = Math.floorMod(hashCode(SHARED_FOREIGN_ID, server.overworld().getSeed()), 2);
        data.putSite(SHARED_FOREIGN_ID, ForeignWorldData.KIND_FOREIGN, center, FOREIGN_RADIUS, variant, null,
                ForeignWorldData.GENERATION_WORLDGEN_STAGED);
        return true;
    }

    public static BlockPos plannedPersonalForeignPosition(MinecraftServer server, UUID player) {
        String id = personalForeignId(player);
        return findLandPosition(server.overworld(), server.overworld().getSharedSpawnPos(), 104,
                hashCode(id, server.overworld().getSeed()), occupiedSiteCenters(server), 64);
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
        long startNanos = System.nanoTime();
        ForeignWorldData data = data(server);
        int variant = Math.floorMod(hashCode(id, server.overworld().getSeed()), 2);
        ForeignWorldData.ForeignSite site = data.putSite(id, ForeignWorldData.KIND_FOREIGN, center, FOREIGN_RADIUS, variant, owner);
        generateForeignOverlay(server.overworld(), site);
        data.setDirty();
        com.understory.measurement.MeasurementGameplayService.recordForeignSiteGeneration(
                server, "foreign_overlay_capture_wall", System.nanoTime() - startNanos);
        return site;
    }

    public static ForeignWorldData.ForeignSite createEdgeLand(MinecraftServer server, String id, BlockPos center) {
        long startNanos = System.nanoTime();
        ForeignWorldData data = data(server);
        ForeignWorldData.ForeignSite site = data.putSite(id, ForeignWorldData.KIND_EDGE_LAND, center, EDGE_RADIUS, 0, null);
        buildEdgeLand(server.overworld(), site);
        site.edgeBuilt = true;
        data.setDirty();
        com.understory.measurement.MeasurementGameplayService.recordForeignSiteGeneration(
                server, "edge_land_build_wall", System.nanoTime() - startNanos);
        return site;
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
        for (ForeignWorldData.ForeignSite site : data(player.getServer()).sites().values()) {
            if (site.isForeign() && isDiscoverer(player, site) && site.overlayBlocks.containsKey(pos.immutable())) {
                return true;
            }
        }
        return false;
    }

    /** 異物の欠損接触から国への片道転移。不安定対象は現実側異物の個別層残置へ移す。 */
    public static boolean enterForeign(ServerPlayer player, ForeignWorldData.ForeignSite site) {
        MinecraftServer server = player.getServer();
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (country == null
                || player.isFakePlayer()
                || !player.serverLevel().dimension().equals(server.overworld().dimension())
                || !isDiscoverer(player, site)) {
            return false;
        }

        long transferBurstStartNanos = System.nanoTime();
        com.understory.measurement.MeasurementService.of(server).beginTransferBurst(
                player, "foreign", country.dimension(), transferBurstStartNanos);
        UnstablePreparation preparation = prepareUnstableTransfer(player, site);
        BlockPos base = DiscardSiteService.resolveTransferLanding(server, player.getUUID());
        BlockPos landing = DiscardSiteService.isSiteGenerated(server, player.getUUID())
                ? DiscardSiteService.resolveSiteArrival(country, base)
                : TransferService.surfacePos(country, base);
        com.understory.measurement.MeasurementService.of(server).noteTransferBurstDestination(player, landing);
        DimensionTransition transition = new DimensionTransition(
                country,
                Vec3.atBottomCenterOf(landing),
                Vec3.ZERO,
                player.getYRot(),
                player.getXRot(),
                DimensionTransition.PLACE_PORTAL_TICKET);
        PacketDistributor.sendToPlayer(player, new com.understory.network.TransferFxPayload(
                com.understory.transfer.TransferFxTimeline.ENTER_UNDERSTORY,
                com.understory.transfer.TransferFxTimeline.ENTER_DURATION_TICKS));
        com.understory.measurement.MeasurementService.of(server).sendSyncMarker(List.of(player), "scene_start");
        net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> fromDimension = player.level().dimension();
        boolean transferred = player.changeDimension(transition) != null;
        if (!transferred) {
            com.understory.measurement.MeasurementService.of(server).cancelTransferBurst(player);
            rollbackUnstableTransfer(player, preparation);
            return false;
        }
        String ownerRelation = site.owner == null
                ? "shared"
                : site.owner.equals(player.getUUID()) ? "self" : "other";
        com.understory.measurement.MeasurementGameplayService.recordTransferEnter(
                player, "foreign", ownerRelation, fromDimension);

        storeLeftovers(player, site, preparation.leftovers());
        PlayerNomiState.Editor nomiState = player.getData(UnderstoryAttachments.PLAYER_NOMI.get()).edit();
        nomiState.setForeignRoute(true);
        nomiState.setForeignRecipePending(true);
        player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), nomiState.build());
        player.playNotifySound(com.understory.sound.UnderstorySoundEvents.EVENT_TRANSIT_BREAK.get(), SoundSource.PLAYERS, 0.55F, 1.0F);
        return true;
    }

    /** 消費・素材系の非装備持ち物だけが不安定対象。装備・携行器・登録済み拾得物は必ず届ける。 */
    public static boolean isUnstableCandidate(ItemStack stack) {
        return isUnstableCandidate(null, stack);
    }

    public static boolean isUnstableCandidate(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty()
                || (player != null && com.understory.registry.SalvageRegistryService.isRegistered(player, stack))
                || CarrySchema.isPortableContainer(stack)
                || stack.isDamageableItem()
                || Equipable.get(stack) != null
                || stack.is(UnderstoryItems.EDGE_COMPASS.get())
                || stack.is(UnderstoryItems.INVITATION_CARD.get())
                || stack.is(UnderstoryItems.VILLAGE_JOURNAL.get())
                || stack.is(UnderstoryItems.BLANK_FINAL_PAGE.get())) {
            return false;
        }
        return true;
    }

    /** 携行器内の入れ子位置を外側スロットと衝突させないための決定論キー。 */
    public static long nestedUnstableSlotKey(long slotKey, int nestedIndex) {
        return 0x400000000000L + slotKey * 131L + nestedIndex + 1L;
    }

    /** 正典未確定の減損率を埋める実装初期値。スタック単位25%を、世界/人/異物/位置から決定論的に引く。 */
    public static boolean shouldLeaveBehind(ServerPlayer player, ForeignWorldData.ForeignSite site, long slot, ItemStack stack) {
        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        long seed = player.getServer().overworld().getSeed();
        long hash = seed
                ^ player.getUUID().getMostSignificantBits()
                ^ Long.rotateLeft(player.getUUID().getLeastSignificantBits(), 17)
                ^ hashCode(site.id, slot)
                ^ hashCode(itemId, slot * 31);
        hash ^= hash >>> 33;
        hash *= 0xff51afd7ed558ccdL;
        hash ^= hash >>> 33;
        return Math.floorMod((int) (hash >>> 32), 100) < 25;
    }

    private static UnstablePreparation prepareUnstableTransfer(ServerPlayer player, ForeignWorldData.ForeignSite site) {
        List<ItemStack> inventoryBefore = snapshotContainer(player.getInventory());
        List<ItemStack> enderBefore = snapshotContainer(player.getEnderChestInventory());
        ItemStack carriedBefore = player.containerMenu.getCarried().copy();
        List<ItemStack> craftingBefore = new ArrayList<>();
        for (int slot = 0; slot < player.inventoryMenu.getCraftSlots().getContainerSize(); slot++) {
            craftingBefore.add(player.inventoryMenu.getCraftSlots().getItem(slot).copy());
        }

        // カーソル上の品と2x2クラフト欄は Inventory.items に入らない抜け道になる。
        // closeContainer へ任せると満杯時に現実側へ落ちるため、先にサーバー側で引き離し、
        // 不安定対象は残置、安定品だけインベントリへ戻す。入らない安定品も地面へ落とさず残置へ回す。
        List<AuxiliaryStack> auxiliary = new ArrayList<>();
        if (!player.containerMenu.getCarried().isEmpty()) {
            auxiliary.add(new AuxiliaryStack(player.containerMenu.getCarried().copy(), 2000, AuxiliaryKind.CURSOR, -1));
            player.containerMenu.setCarried(ItemStack.EMPTY);
        }
        for (int slot = 0; slot < player.inventoryMenu.getCraftSlots().getContainerSize(); slot++) {
            ItemStack stack = player.inventoryMenu.getCraftSlots().getItem(slot);
            if (!stack.isEmpty()) {
                auxiliary.add(new AuxiliaryStack(stack.copy(), 2010 + slot, AuxiliaryKind.CRAFTING, slot));
                player.inventoryMenu.getCraftSlots().setItem(slot, ItemStack.EMPTY);
            }
        }
        player.closeContainer();

        List<ItemStack> leftovers = new ArrayList<>();
        takeUnstable(player, site, player.getInventory().items, leftovers, 0);
        takeUnstable(player, site, player.getEnderChestInventory(), leftovers, 1000);
        for (AuxiliaryStack auxiliaryStack : auxiliary) {
            ItemStack stack = auxiliaryStack.stack();
            long slotKey = auxiliaryStack.slotKey();
            if (hasPortableContents(stack)) {
                filterPortableContentsInPlace(player, site, slotKey, stack, leftovers);
                if (canInsertAll(player, stack)) {
                    player.getInventory().add(stack.copy());
                } else {
                    returnAuxiliaryStack(player, auxiliaryStack, leftovers);
                }
            } else if (isUnstableCandidate(player, stack) && shouldLeaveBehind(player, site, slotKey, stack)) {
                leftovers.add(stack.copy());
            } else if (canInsertAll(player, stack)) {
                player.getInventory().add(stack.copy());
            } else {
                returnAuxiliaryStack(player, auxiliaryStack, leftovers);
            }
        }
        return new UnstablePreparation(inventoryBefore, enderBefore, carriedBefore, craftingBefore, List.copyOf(leftovers));
    }

    private static void takeUnstable(ServerPlayer player, ForeignWorldData.ForeignSite site, NonNullList<ItemStack> stacks, List<ItemStack> leftovers, int slotOffset) {
        for (int slot = 0; slot < stacks.size(); slot++) {
            ItemStack stack = stacks.get(slot);
            if (hasPortableContents(stack)) {
                filterPortableContentsInPlace(player, site, slotOffset + slot, stack, leftovers);
                continue;
            }
            if (!isUnstableCandidate(player, stack) || !shouldLeaveBehind(player, site, slotOffset + slot, stack)) {
                continue;
            }
            leftovers.add(stack.copy());
            stacks.set(slot, ItemStack.EMPTY);
        }
    }

    private static void takeUnstable(ServerPlayer player, ForeignWorldData.ForeignSite site, Container container, List<ItemStack> leftovers, int slotOffset) {
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (hasPortableContents(stack)) {
                filterPortableContentsInPlace(player, site, slotOffset + slot, stack, leftovers);
                continue;
            }
            if (!isUnstableCandidate(player, stack) || !shouldLeaveBehind(player, site, slotOffset + slot, stack)) {
                continue;
            }
            leftovers.add(stack.copy());
            container.setItem(slot, ItemStack.EMPTY);
        }
    }

    /** 携行器そのものは装備として必ず届けるが、中の消費/素材は入れ子でも不安定判定から逃がさない。 */
    private static void filterPortableContentsInPlace(
            ServerPlayer player,
            ForeignWorldData.ForeignSite site,
            long slotKey,
            ItemStack containerStack,
            List<ItemStack> leftovers) {
        ItemContainerContents itemContainer = containerStack.get(DataComponents.CONTAINER);
        if (itemContainer != null) {
            List<ItemStack> direct = new ArrayList<>();
            itemContainer.nonEmptyItems().forEach(stack -> direct.add(stack.copy()));
            containerStack.set(DataComponents.CONTAINER,
                    ItemContainerContents.fromItems(filterPortableContentList(player, site, slotKey, direct, leftovers)));
        }
        BundleContents bundle = containerStack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) {
            List<ItemStack> direct = new ArrayList<>();
            bundle.items().forEach(stack -> direct.add(stack.copy()));
            containerStack.set(DataComponents.BUNDLE_CONTENTS,
                    new BundleContents(filterPortableContentList(player, site, slotKey, direct, leftovers)));
        }
    }

    private static List<ItemStack> filterPortableContentList(
            ServerPlayer player,
            ForeignWorldData.ForeignSite site,
            long slotKey,
            List<ItemStack> contents,
            List<ItemStack> leftovers) {
        List<ItemStack> kept = new ArrayList<>();
        for (int index = 0; index < contents.size(); index++) {
            ItemStack inner = contents.get(index).copy();
            long nestedKey = nestedUnstableSlotKey(slotKey, index);
            if (hasPortableContents(inner)) {
                filterPortableContentsInPlace(player, site, nestedKey, inner, leftovers);
                kept.add(inner);
                continue;
            }
            if (isUnstableCandidate(player, inner) && shouldLeaveBehind(player, site, nestedKey, inner)) {
                leftovers.add(inner.copy());
                continue;
            }
            kept.add(inner);
        }
        return kept;
    }

    private static boolean hasPortableContents(ItemStack stack) {
        return CarrySchema.isPortableContainer(stack) && !CarrySchema.containedItems(stack).isEmpty();
    }


    /** 安定品は満杯でも現実側へ落とさず、元のカーソル/クラフト欄へ戻して転移へ持たせる。 */
    private static void returnAuxiliaryStack(ServerPlayer player, AuxiliaryStack auxiliaryStack, List<ItemStack> leftovers) {
        ItemStack stack = auxiliaryStack.stack().copy();
        if (auxiliaryStack.kind() == AuxiliaryKind.CURSOR && player.containerMenu.getCarried().isEmpty()) {
            player.containerMenu.setCarried(stack);
            return;
        }
        if (auxiliaryStack.kind() == AuxiliaryKind.CRAFTING
                && auxiliaryStack.craftSlot() >= 0
                && auxiliaryStack.craftSlot() < player.inventoryMenu.getCraftSlots().getContainerSize()
                && player.inventoryMenu.getCraftSlots().getItem(auxiliaryStack.craftSlot()).isEmpty()) {
            player.inventoryMenu.getCraftSlots().setItem(auxiliaryStack.craftSlot(), stack);
            return;
        }
        leftovers.add(stack);
    }

    private static boolean canInsertAll(ServerPlayer player, ItemStack stack) {
        int remaining = stack.getCount();
        int maxStack = stack.getMaxStackSize();
        for (ItemStack slot : player.getInventory().items) {
            if (slot.isEmpty()) {
                remaining -= maxStack;
            } else if (ItemStack.isSameItemSameComponents(slot, stack) && slot.getCount() < slot.getMaxStackSize()) {
                remaining -= slot.getMaxStackSize() - slot.getCount();
            }
            if (remaining <= 0) {
                return true;
            }
        }
        return false;
    }

    private static void rollbackUnstableTransfer(ServerPlayer player, UnstablePreparation preparation) {
        restoreContainer(player.getInventory(), preparation.inventoryBefore());
        restoreContainer(player.getEnderChestInventory(), preparation.enderChestBefore());
        player.containerMenu.setCarried(preparation.carriedBefore().copy());
        for (int slot = 0; slot < player.inventoryMenu.getCraftSlots().getContainerSize()
                && slot < preparation.craftingBefore().size(); slot++) {
            player.inventoryMenu.getCraftSlots().setItem(slot, preparation.craftingBefore().get(slot).copy());
        }
    }

    private static void storeLeftovers(ServerPlayer player, ForeignWorldData.ForeignSite site, List<ItemStack> leftovers) {
        ForeignLeftoverStore.addStacks(player, site.id, leftovers, player.getServer().registryAccess());
    }


    /** 検証・将来のUIが残置量だけを読むための参照。書き込みは転移/拾得経路に限定する。 */
    public static int countLeftoverItems(ServerPlayer player, ForeignWorldData.ForeignSite site, Item item) {
        return ForeignLeftoverStore.countItem(player, site.id, item, player.getServer().registryAccess());
    }

    /** 残置表示実体の拾得が成功した後に、個別層レコードから同じスロットを外す。 */
    public static void onLeftoverPicked(ServerPlayer player, String placementId) {
        String[] parts = placementId.split(":");
        if (parts.length != 4 || !"foreign_leftover".equals(parts[0])) {
            return;
        }
        ForeignWorldData data = data(player.getServer());
        Optional<ForeignWorldData.ForeignSite> found = data.site(parts[1]);
        if (found.isEmpty()) {
            return;
        }
        try {
            UUID owner = UUID.fromString(parts[2]);
            if (!owner.equals(player.getUUID())) {
                return;
            }
            int slot = Integer.parseInt(parts[3]);
            ForeignLeftoverStore.removeStack(player, parts[1], slot, player.getServer().registryAccess());
        } catch (IllegalArgumentException ignored) {
            // 同じ接頭辞を持つ将来の配置IDや壊れた手編集データで拾得全体を落とさない。
        }
    }

    public static String leftoverPlacementId(ForeignWorldData.ForeignSite site, UUID player, int slot) {
        return "foreign_leftover:" + site.id + ":" + player + ":" + slot;
    }

    /** 再訪時だけ、本人にだけ見える拾得表示として残置品を再発現させる。 */
    public static void ensureLeftoverEntities(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        for (ForeignWorldData.ForeignSite site : data(player.getServer()).sites().values()) {
            if (!site.isForeign()) {
                continue;
            }
            if (ForeignLeftoverStore.isEmpty(player, site.id, player.getServer().registryAccess())) {
                continue;
            }
            BlockPos center = site.centerPos();
            if (horizontalDistanceSqr(player.blockPosition(), center) > 42.0 * 42.0) {
                continue;
            }
            for (int slot : ForeignLeftoverStore.occupiedSlots(player, site.id, player.getServer().registryAccess())) {
                ItemStack stack = ForeignLeftoverStore.stackAt(player, site.id, slot, player.getServer().registryAccess());
                if (stack.isEmpty()) {
                    continue;
                }
                String placementId = leftoverPlacementId(site, player.getUUID(), slot);
                if (ContentPlacementService.placementData(player.getServer()).hasAcquired(placementId, player.getUUID())) {
                    continue;
                }
                BlockPos pos = leftoverPosition(level, center, slot);
                // 近接生成でもvisible AABBだけではhidden sectionの保存実体を見落とす。
                // 反対に全chunkを読みに行くと毎tick負荷が増えるため、表示位置周辺だけを共通scanする。
                PersistentEntityLifecycleService.Resolution<SalvageObjectEntity> leftover = PersistentEntityLifecycleService.reconcile(
                        level,
                        SalvageObjectEntity.class,
                        PersistentEntityLifecycleService.SearchArea.aroundBlock(pos, 4),
                        entity -> placementId.equals(entity.placementId()),
                        true,
                        true,
                        () -> new SalvageObjectEntity(UnderstoryEntities.SALVAGE_OBJECT.get(), level),
                        entity -> {
                            entity.configure(placementId, SalvageObjectData.INDIVIDUAL, Optional.empty(), Optional.of(player.getUUID()), stack);
                            entity.setPos(pos.getX() + 0.5, pos.getY() + 0.15, pos.getZ() + 0.5);
                        });
                // 残置位置は現在の地表から毎回求める。表示後に地形が上下しても、
                // 既存表示を埋まったまま/浮いたまま再利用しない。
                leftover.entity().ifPresent(entity -> entity.setPos(
                        pos.getX() + 0.5,
                        pos.getY() + 0.15,
                        pos.getZ() + 0.5));
            }
        }
    }

    /** 縁の地探索時に、本人だけへ見える羅針盤の拾得表示を出す。失った場合も所持していなければ再提示する。 */
    public static void ensureEdgeCompassOffer(ServerPlayer player) {
        if (hasEdgeCompass(player)) {
            return;
        }
        for (ForeignWorldData.ForeignSite site : data(player.getServer()).sites().values()) {
            if (!site.isEdgeLand()) {
                continue;
            }
            BlockPos center = site.centerPos();
            if (horizontalDistanceSqr(player.blockPosition(), center) > 12.0 * 12.0) {
                continue;
            }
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
        for (ForeignWorldData.ForeignSite site : data(player.getServer()).sites().values()) {
            boolean visibleTarget = site.isEdgeLand()
                    || site.owner == null
                    || site.owner.equals(player.getUUID())
                    || isDiscoverer(player, site);
            if (!visibleTarget) {
                continue;
            }
            double distance = horizontalDistanceSqr(player.blockPosition(), site.centerPos());
            if (distance > range * range) {
                continue;
            }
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
        for (ForeignWorldData.ForeignSite site : data(player.getServer()).sites().values()) {
            if (!site.isForeign() || site.owner != null || isDiscoverer(player, site)) {
                continue;
            }
            if (horizontalDistanceSqr(player.blockPosition(), site.centerPos()) <= SHARED_DISCOVERY_RADIUS * SHARED_DISCOVERY_RADIUS) {
                markDiscovered(player, site);
            }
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
        BlockPos pos = findLandPosition(server.overworld(), player.blockPosition(), 48, hashCode(id, server.overworld().getSeed()));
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
        for (ForeignWorldData.ForeignSite site : data(player.getServer()).sites().values()) {
            if (!site.isForeign() || !isDiscoverer(player, site)) {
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
        for (ForeignWorldData.ForeignSite site : data(player.getServer()).sites().values()) {
            if (!site.isForeign()) {
                continue;
            }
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
        for (ForeignWorldData.ForeignSite site : data(player.getServer()).sites().values()) {
            ForeignWorldData.OverlayBlock overlay = site.overlayBlocks.get(pos.immutable());
            if (site.isForeign() && overlay != null && isDiscoverer(player, site)) {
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

    private static List<BlockPos> occupiedSiteCenters(MinecraftServer server) {
        List<BlockPos> centers = new ArrayList<>();
        for (ForeignWorldData.ForeignSite site : data(server).sites().values()) {
            centers.add(site.centerPos());
        }
        return centers;
    }

    private static BlockPos findLandPosition(ServerLevel level, BlockPos base, int preferredRadius, long hash) {
        return findLandPosition(level, base, preferredRadius, hash, List.of(), 0);
    }

    private static BlockPos findLandPosition(
            ServerLevel level,
            BlockPos base,
            int preferredRadius,
            long hash,
            List<BlockPos> avoidCenters,
            int avoidRadius) {
        int seaLevel = level.getChunkSource().getGenerator().getSeaLevel();
        double baseAngle = Math.floorMod(hash, 360) * Math.PI / 180.0;
        for (int attempt = 0; attempt < 96; attempt++) {
            double angle = baseAngle + attempt * Math.PI / 8.0;
            int radius = Math.min(152, preferredRadius + (attempt / 16) * 24 + (attempt % 2) * 8);
            int x = base.getX() + (int) Math.round(Math.cos(angle) * radius);
            int z = base.getZ() + (int) Math.round(Math.sin(angle) * radius);
            level.getChunkSource().getChunk(x >> 4, z >> 4, true);
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            BlockPos ground = findTopSolid(level, x, y - 1, z);
            if (ground != null && ground.getY() + 1 > seaLevel && isClearOf(ground.above(), avoidCenters, avoidRadius)) {
                return ground.above();
            }
        }
        int x = base.getX() + preferredRadius;
        int z = base.getZ();
        level.getChunkSource().getChunk(x >> 4, z >> 4, true);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        BlockPos ground = findTopSolid(level, x, y - 1, z);
        BlockPos fallback = ground == null ? new BlockPos(x, y, z) : ground.above();
        return fallback;
    }

    private static boolean isClearOf(BlockPos pos, List<BlockPos> avoidCenters, int avoidRadius) {
        if (avoidCenters.isEmpty() || avoidRadius <= 0) {
            return true;
        }
        long limit = (long) avoidRadius * avoidRadius;
        for (BlockPos avoid : avoidCenters) {
            long dx = pos.getX() - avoid.getX();
            long dz = pos.getZ() - avoid.getZ();
            if (dx * dx + dz * dz < limit) {
                return false;
            }
        }
        return true;
    }

    /** 縁の地は最初の安全な探索場なので、崖面や樹冠へ潰れない平らな開地を優先する。 */
    private static BlockPos findOpenLandPosition(ServerLevel level, BlockPos base, int preferredRadius, long hash) {
        int seaLevel = level.getChunkSource().getGenerator().getSeaLevel();
        double baseAngle = Math.floorMod(hash, 360) * Math.PI / 180.0;
        for (int attempt = 0; attempt < 48; attempt++) {
            double angle = baseAngle + attempt * Math.PI / 12.0;
            int radius = preferredRadius + (attempt % 4) * 16;
            int x = base.getX() + (int) Math.round(Math.cos(angle) * radius);
            int z = base.getZ() + (int) Math.round(Math.sin(angle) * radius);
            level.getChunkSource().getChunk(x >> 4, z >> 4, true);
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            if (y > seaLevel && isOpenFlatLand(level, x, y, z)) {
                return new BlockPos(x, y, z);
            }
        }
        return findLandPosition(level, base, preferredRadius, hash);
    }

    private static boolean isOpenFlatLand(ServerLevel level, int centerX, int centerY, int centerZ) {
        int minY = centerY;
        int maxY = centerY;
        int foliage = 0;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                int x = centerX + dx;
                int z = centerZ + dz;
                level.getChunkSource().getChunk(x >> 4, z >> 4, true);
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
                for (int dy = -1; dy <= 7; dy++) {
                    BlockState state = level.getBlockState(new BlockPos(x, y + dy, z));
                    if (state.is(net.minecraft.tags.BlockTags.LEAVES) || state.is(net.minecraft.tags.BlockTags.LOGS)) {
                        foliage++;
                    }
                }
            }
        }
        return maxY - minY <= 3 && foliage <= 2;
    }

    private record ScanCell(int dx, int dz, boolean central) {
    }

    /** 中央3x3を先に、外周を後に走査する。中央が円形走査へ重複して通常材で上書きされないよう外側では除外する。 */
    private static List<ScanCell> foreignScanCells(ForeignWorldData.ForeignSite site) {
        List<ScanCell> cells = new ArrayList<>();
        Set<Long> seen = new LinkedHashSet<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                cells.add(new ScanCell(dx, dz, true));
                seen.add(packCell(dx, dz));
            }
        }
        for (int dx = -site.radius; dx <= site.radius; dx += 3) {
            for (int dz = -site.radius; dz <= site.radius; dz += 3) {
                double distance = Math.sqrt(dx * dx + dz * dz);
                if (distance > site.radius || seen.contains(packCell(dx, dz))) {
                    continue;
                }
                long hash = hashCode(site.id + ":" + dx + ":" + dz, site.variant);
                if (Math.floorMod(hash, 100) < 34) {
                    continue;
                }
                cells.add(new ScanCell(dx, dz, false));
            }
        }
        return cells;
    }

    private static long packCell(int dx, int dz) {
        return ((long) dx + 1024L) * 4096L + (long) dz + 1024L;
    }

    private static void captureForeignOverlayCell(ServerLevel level, ForeignWorldData.ForeignSite site, ScanCell cell) {
        BlockPos center = site.centerPos();
        int x = center.getX() + cell.dx();
        int z = center.getZ() + cell.dz();
        level.getChunkSource().getChunk(x >> 4, z >> 4, true);
        int airY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        BlockPos solid = findTopSolid(level, x, airY - 1, z);
        if (solid == null) {
            return;
        }
        BlockState fake;
        if (cell.central()) {
            fake = (cell.dx() == 0 && cell.dz() == 0)
                    ? Blocks.CRYING_OBSIDIAN.defaultBlockState()
                    : Blocks.TINTED_GLASS.defaultBlockState();
        } else {
            long hash = hashCode(site.id + ":" + cell.dx() + ":" + cell.dz(), site.variant);
            fake = foreignSurfaceState(site.variant, hash);
        }
        site.overlayBlocks.put(solid, new ForeignWorldData.OverlayBlock(level.getBlockState(solid), fake));
    }

    private static void generateForeignOverlay(ServerLevel level, ForeignWorldData.ForeignSite site) {
        for (ScanCell cell : foreignScanCells(site)) {
            captureForeignOverlayCell(level, site, cell);
        }
    }

    /** worldgen発生分の地表捕捉を少量ずつ進める。戻り値は検証用の処理時間ns。 */
    public static long processWorldgenStaging(MinecraftServer server) {
        long start = System.nanoTime();
        ForeignWorldData data = data(server);
        ServerLevel overworld = server.overworld();
        boolean didWork = false;
        for (ForeignWorldData.ForeignSite site : data.sites().values()) {
            if (!site.isForeign() || !ForeignWorldData.GENERATION_WORLDGEN_STAGED.equals(site.generationMode)) {
                continue;
            }
            List<ScanCell> cells = foreignScanCells(site);
            int end = Math.min(cells.size(), site.overlayCursor + WORLDGEN_STAGE_COLUMNS_PER_TICK);
            if (!cells.isEmpty()) {
                didWork = true;
            }
            for (int i = site.overlayCursor; i < end; i++) {
                captureForeignOverlayCell(overworld, site, cells.get(i));
            }
            if (end >= cells.size()) {
                data.markWorldgenReady(site);
                for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                    if (isDiscoverer(player, site)) {
                        sendOverlay(player, site);
                    }
                }
            } else {
                data.markStagingProgress(site, end);
            }
        }
        long elapsed = System.nanoTime() - start;
        if (didWork) {
            com.understory.measurement.MeasurementGameplayService.recordForeignWorldgenStaging(server, elapsed);
        }
        return elapsed;
    }

    private static BlockPos findTopSolid(ServerLevel level, int x, int startY, int z) {
        for (int y = startY; y >= startY - 24 && y >= level.getMinBuildHeight(); y--) {
            BlockPos pos = new BlockPos(x, y, z);
            BlockState state = level.getBlockState(pos);
            if (state.is(net.minecraft.tags.BlockTags.LOGS) || state.is(net.minecraft.tags.BlockTags.LEAVES)) {
                continue;
            }
            if (!state.isAir() && !state.canBeReplaced() && state.getFluidState().isEmpty()) {
                return pos;
            }
        }
        return null;
    }

    private static BlockState foreignSurfaceState(int variant, long hash) {
        if (variant == 0) {
            return switch (Math.floorMod((int) hash, 4)) {
                case 0 -> Blocks.END_STONE.defaultBlockState();
                case 1 -> Blocks.PURPUR_BLOCK.defaultBlockState();
                case 2 -> Blocks.CRYING_OBSIDIAN.defaultBlockState();
                default -> Blocks.TINTED_GLASS.defaultBlockState();
            };
        }
        return switch (Math.floorMod((int) hash, 4)) {
            case 0 -> Blocks.CALCITE.defaultBlockState();
            case 1 -> Blocks.BONE_BLOCK.defaultBlockState();
            case 2 -> Blocks.WHITE_STAINED_GLASS.defaultBlockState();
            default -> Blocks.SMOOTH_QUARTZ.defaultBlockState();
        };
    }

    private static void buildEdgeLand(ServerLevel level, ForeignWorldData.ForeignSite site) {
        BlockPos center = site.centerPos();
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) > 4) {
                    continue;
                }
                int x = center.getX() + dx;
                int z = center.getZ() + dz;
                level.getChunkSource().getChunk(x >> 4, z >> 4, true);
                int airY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                BlockPos floor = new BlockPos(x, airY - 1, z);
                BlockState existing = level.getBlockState(floor);
                if (isNaturalTerrain(existing)) {
                    boolean edge = Math.max(Math.abs(dx), Math.abs(dz)) >= 3;
                    level.setBlock(floor, edge
                            ? Blocks.GRAVEL.defaultBlockState()
                            : Blocks.COARSE_DIRT.defaultBlockState(), 3);
                }
                for (int dy = 0; dy <= 2; dy++) {
                    BlockPos clear = new BlockPos(x, airY + dy, z);
                    if (isReplaceableNatural(level.getBlockState(clear))) {
                        level.removeBlock(clear, false);
                    }
                }
            }
        }
        // S2-06：縁の地の遺構は固定パーツプールへ移し、劣化はprocessorプロファイルで付ける。
        // 4箇所の見え方だけを変え、宝箱や導線などの機能差は作らない。
        for (int i = 0; i < 4; i++) {
            double angle = i * Math.PI * 2.0 / 4.0 + 0.35;
            int x = center.getX() + (int) Math.round(Math.cos(angle) * 3.0);
            int z = center.getZ() + (int) Math.round(Math.sin(angle) * 3.0);
            int airY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            com.understory.village.EdgeRuinTemplateBuilder.place(level, new BlockPos(x, airY, z), i + site.variant);
        }
        // 小規模・安全な寄り道として読めるよう、中心部だけは低い照度を確保する。
        // 完全な mob-proof 施設にはせず、初手で松明を置ける素材も宝箱へ添える骨格に留める。
        int[][] torchOffsets = {{2, 0}, {-2, 0}, {0, 2}, {0, -2}};
        for (int[] offset : torchOffsets) {
            int x = center.getX() + offset[0];
            int z = center.getZ() + offset[1];
            int airY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            BlockPos torch = new BlockPos(x, airY, z);
            if ((level.isEmptyBlock(torch) || isReplaceableNatural(level.getBlockState(torch)))
                    && !level.getBlockState(torch.below()).isAir()) {
                level.setBlock(torch, Blocks.TORCH.defaultBlockState(), 3);
            }
        }
        // 色抜けした破片を外周へまき、遠くでは白い違和感、近くでは廃墟という三段発見の前段にする。
        for (int i = 0; i < 14; i++) {
            double angle = i * Math.PI * 2.0 / 14.0 + (site.centerPos().getX() % 7) * 0.03;
            double radius = 6.0 + (i % 3);
            int x = center.getX() + (int) Math.round(Math.cos(angle) * radius);
            int z = center.getZ() + (int) Math.round(Math.sin(angle) * radius);
            level.getChunkSource().getChunk(x >> 4, z >> 4, true);
            int airY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            BlockPos fragment = new BlockPos(x, airY, z);
            if ((level.isEmptyBlock(fragment) || isReplaceableNatural(level.getBlockState(fragment)))
                    && isNaturalTerrain(level.getBlockState(fragment.below()))) {
                level.setBlock(fragment, i % 2 == 0
                        ? Blocks.CALCITE.defaultBlockState()
                        : Blocks.BONE_BLOCK.defaultBlockState(), 3);
            }
        }
        int chestX = center.getX() + 1;
        int chestZ = center.getZ();
        int chestY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, chestX, chestZ);
        BlockPos chestPos = new BlockPos(chestX, chestY, chestZ);
        level.setBlock(chestPos, Blocks.CHEST.defaultBlockState(), 3);
        if (level.getBlockEntity(chestPos) instanceof ChestBlockEntity chest) {
            chest.setItem(0, new ItemStack(Items.OAK_LOG, 12));
            chest.setItem(1, new ItemStack(Items.COAL, 6));
            chest.setItem(2, new ItemStack(Items.BREAD, 4));
            chest.setItem(3, new ItemStack(Items.COBBLESTONE, 8));
            chest.setItem(4, new ItemStack(Items.TORCH, 8));
            chest.setChanged();
        }
    }

    private static boolean isNaturalTerrain(BlockState state) {
        return state.is(Blocks.GRASS_BLOCK)
                || state.is(Blocks.DIRT)
                || state.is(Blocks.COARSE_DIRT)
                || state.is(Blocks.PODZOL)
                || state.is(Blocks.SAND)
                || state.is(Blocks.GRAVEL)
                || state.is(Blocks.STONE)
                || state.is(Blocks.CLAY);
    }

    private static boolean isReplaceableNatural(BlockState state) {
        return state.isAir()
                || state.canBeReplaced()
                || state.is(Blocks.SHORT_GRASS)
                || state.is(Blocks.TALL_GRASS)
                || state.is(Blocks.FERN)
                || state.is(Blocks.LARGE_FERN)
                || state.is(Blocks.DEAD_BUSH);
    }

    private static BlockPos leftoverPosition(ServerLevel level, BlockPos center, int slot) {
        double angle = slot * 2.399963229728653;
        double radius = 1.2 + (slot % 7) * 0.65;
        int x = center.getX() + (int) Math.round(Math.cos(angle) * radius);
        int z = center.getZ() + (int) Math.round(Math.sin(angle) * radius);
        level.getChunkSource().getChunk(x >> 4, z >> 4, true);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        BlockPos ground = findTopSolid(level, x, y - 1, z);
        return ground == null ? new BlockPos(x, y, z) : ground.above();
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

    private static List<ItemStack> snapshotContainer(Container container) {
        List<ItemStack> snapshot = new ArrayList<>();
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            snapshot.add(container.getItem(slot).copy());
        }
        return snapshot;
    }

    private static void restoreContainer(Container container, List<ItemStack> snapshot) {
        for (int slot = 0; slot < container.getContainerSize() && slot < snapshot.size(); slot++) {
            container.setItem(slot, snapshot.get(slot).copy());
        }
    }

    private static long hashCode(String value, long salt) {
        long hash = 1125899906842597L;
        for (int i = 0; i < value.length(); i++) {
            hash = 31 * hash + value.charAt(i);
        }
        hash ^= salt * 0x9E3779B97F4A7C15L;
        hash ^= hash >>> 29;
        hash *= 0xbf58476d1ce4e5b9L;
        hash ^= hash >>> 32;
        return hash;
    }
}
