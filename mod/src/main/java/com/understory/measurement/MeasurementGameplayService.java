package com.understory.measurement;

import com.google.gson.JsonObject;
import com.understory.attachment.PlayerMeasurementState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.discard.DiscardSiteService;
import com.understory.encounter.MoonWolfData;
import com.understory.encounter.MoonWolfEntity;
import com.understory.encounter.MoonWolfService;
import com.understory.foreign.ForeignChunkService;
import com.understory.foreign.ForeignWorldData;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryItems;
import com.understory.molder.MolderEconomyService;
import com.understory.salvage.ContentPlacementIds;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.trashbin.InvitationTriggerEvent;
import com.understory.trashbin.L1TrashBinBlockEntity;
import com.understory.trashbin.L2TrashBinBlockEntity;
import com.understory.world.SharedWorldStateData;
import com.understory.world.ZoneResolver;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** HG-0107b/d：domain hookを計測語彙へ写す薄いadapter。measurement無効時は添付stateも読み書きしない。 */
public final class MeasurementGameplayService {
    private static final Map<UUID, String> PENDING_RESPAWN_POINTS = new HashMap<>();
    private static final Map<UUID, Set<String>> PRIMED_FOREIGN_SITES = new HashMap<>();
    private static final Map<UUID, Map<String, Integer>> ANCHOR_DWELL_TICKS = new HashMap<>();
    private static final Map<UUID, Integer> FIRST_VIEW_DWELL_TICKS = new HashMap<>();
    private static final Set<UUID> FIRST_VIEW_MOMENT_RETRY = new HashSet<>();
    private static final Map<UUID, Integer> RETURN_BIN_DWELL_TICKS = new HashMap<>();

    private static final double FIRST_VIEW_DISTANCE = 14.0D;
    private static final double FIRST_VIEW_MIN_DOT = 0.72D;
    private static final int FIRST_VIEW_REQUIRED_TICKS = 40;
    private static final double RETURN_BIN_DISTANCE = 8.0D;
    private static final double RETURN_BIN_MIN_DOT = 0.72D;
    private static final int RETURN_BIN_REQUIRED_TICKS = 40;
    private static final double WOLF_SIGHT_DISTANCE = 28.0D;
    private static final double WOLF_SIGHT_MIN_DOT = 0.45D;

    private MeasurementGameplayService() {
    }

    public static void recordTransferEnter(ServerPlayer player, String route, String ownerRelation, ResourceKey<Level> from) {
        MeasurementService service = measurement(player);
        if (service == null) {
            return;
        }
        if (!service.hasRecordedEvent(player, MeasurementEvents.SESSION_START)) {
            JsonObject start = new JsonObject();
            start.addProperty("route", route);
            service.emit(player, MeasurementEvents.SESSION_START, start);
        }
        JsonObject data = new JsonObject();
        data.addProperty("route", route);
        data.addProperty("from", dimensionName(from));
        data.addProperty("to", dimensionName(player.level().dimension()));
        if (ownerRelation != null) {
            data.addProperty("owner_relation", ownerRelation);
        }
        service.emit(player, MeasurementEvents.TRANSIT_ENTER, data);
        if ("dustbin_self".equals(route)) {
            fireMomentsForHook(player, "transit_enter_dustbin_self");
        }
    }

    public static void recordTransferExit(ServerPlayer player, String route, String deviceType, ResourceKey<Level> from) {
        recordTransferExit(player, route, deviceType, from, null);
    }

    public static void recordTransferExit(ServerPlayer player, String route, String deviceType, ResourceKey<Level> from, String ownerRelation) {
        MeasurementService service = measurement(player);
        if (service == null) {
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("route", route);
        data.addProperty("device_type", deviceType);
        data.addProperty("from", dimensionName(from));
        data.addProperty("to", dimensionName(player.level().dimension()));
        if (ownerRelation != null) {
            data.addProperty("owner_relation", ownerRelation);
        }
        service.emit(player, MeasurementEvents.TRANSIT_EXIT, data);
    }

    public static void recordRespawnPoint(ServerPlayer player, String point) {
        recordRespawnPoint(player, point, null);
    }

    public static void recordRespawnPoint(ServerPlayer player, String point, net.minecraft.core.BlockPos arrival) {
        MeasurementService service = measurement(player);
        if (service == null) {
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("point", point);
        if (arrival != null) {
            data.addProperty("target_x", arrival.getX());
            data.addProperty("target_y", arrival.getY());
            data.addProperty("target_z", arrival.getZ());
        }
        if (service.emit(player, MeasurementEvents.RESPAWN_POINT, data)) {
            PENDING_RESPAWN_POINTS.put(player.getUUID(), point);
        }
    }

    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        String point = PENDING_RESPAWN_POINTS.remove(player.getUUID());
        if (point == null || !player.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return;
        }
        ResourceKey<Level> from = player.getLastDeathLocation().map(location -> location.dimension()).orElse(null);
        recordTransferEnter(player, "respawn", "none", from);
    }

    public static void recordPlayerDeath(ServerPlayer player, DamageSource source) {
        MeasurementService service = measurement(player);
        if (service == null) {
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("cause", source == null ? "unknown" : source.getMsgId());
        data.addProperty("molder_degree", MolderEconomyService.degree(player));
        Entity killerEntity = source == null ? null : source.getEntity();
        if (killerEntity instanceof ServerPlayer killerPlayer) {
            data.addProperty("killer", service.pseudonymousId(killerPlayer.getUUID()));
            data.addProperty("killer_kind", "player");
        } else if (killerEntity != null) {
            data.addProperty("killer", BuiltInRegistries.ENTITY_TYPE.getKey(killerEntity.getType()).toString());
            data.addProperty("killer_kind", "entity");
        } else {
            data.addProperty("killer", "none");
            data.addProperty("killer_kind", "none");
        }
        service.emit(player, MeasurementEvents.PLAYER_DEATH, data);
    }

    public static void onInvitationTrigger(InvitationTriggerEvent event) {
        if (!(event.player() instanceof ServerPlayer player)) {
            return;
        }
        String route = switch (event.type()) {
            case PRIMARY_ORIGIN_OBJECT -> "named_first_insert";
            case FALLBACK_ACCUMULATED_COUNT -> "cumulative_64";
        };
        recordInviteFired(player, route);
    }

    public static void recordForeignDirectInvite(ServerPlayer player) {
        recordInviteFired(player, "foreign_direct");
    }

    /** 共有異物では、gameplayの発見者追加成功点そのものが視認proxyの正本。 */
    public static void recordSharedForeignDiscovered(ServerPlayer player, ForeignWorldData.ForeignSite site) {
        MeasurementService service = measurement(player);
        if (service == null || site.owner != null) {
            return;
        }
        PlayerMeasurementState state = player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get());
        if (state.foreignDiscoveries().contains(site.id)) {
            return;
        }
        BlockPos center = site.centerPos();
        String basis = ForeignChunkService.isForeignContactRange(player, center) ? "contact" : "proximity_proxy";
        if (emitForeignDiscovery(service, player, site, center, basis)) {
            player.setData(UnderstoryAttachments.PLAYER_MEASUREMENT.get(), state.withForeignDiscovery(site.id));
        }
    }

    /** 正式な自分の捨て場の生成確定点。呼び出し側はshared割当と個別flagの更新を終えている。 */
    public static void recordDiscardGenerated(ServerPlayer player, DiscardSiteService.GenerationResult result) {
        MeasurementService service = measurement(player);
        if (service == null || result == null) {
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("zone", "own_discard_site");
        data.addProperty("owner_kind", "self");
        JsonObject sitePos = new JsonObject();
        sitePos.addProperty("x", result.position().getX());
        sitePos.addProperty("y", result.position().getY());
        sitePos.addProperty("z", result.position().getZ());
        data.add("site_pos", sitePos);
        service.emit(player, MeasurementEvents.DISCARD_GENERATED, data);
    }

    /**
     * SalvagePickupService.tryPickup の成功確定点。
     * #251 の inspect.lore server proxyも同じ成功点を参照し、client echoとのdedupは #251 側で行う。
     */
    public static void recordItemPickup(ServerPlayer player, SalvageObjectEntity entity, ItemStack stack, OriginData origin) {
        MeasurementService service = measurement(player);
        if (service == null || entity == null || stack == null || stack.isEmpty()) {
            return;
        }
        String placementId = entity.placementId();
        MeasurementContent.PickupEntry mapped = MeasurementContent.pickupEntry(placementId).orElse(null);
        String category = mapped != null ? mapped.category() : MeasurementContent.fallbackPickupCategory(placementId);
        String locationId = mapped != null ? mapped.locationId() : ZoneResolver.resolve(player);
        boolean ownDiscard = ContentPlacementIds.isDiscardObject(placementId)
                && origin != null
                && origin.ownerUuid().map(player.getUUID()::equals).orElse(false);

        JsonObject data = new JsonObject();
        data.addProperty("item_id", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        data.addProperty("category", category);
        data.addProperty("location_id", locationId);
        data.addProperty("own_discard", ownDiscard);
        service.emit(player, MeasurementEvents.ITEM_PICKUP, data);

        if (ownDiscard) {
            JsonObject repick = new JsonObject();
            repick.addProperty("item_id", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
            repick.addProperty("origin_match", "owner_uuid");
            repick.addProperty("origin_type", origin.originType());
            service.emit(player, MeasurementEvents.DISCARD_REPICK, repick);
        }

        for (MeasurementContent.MomentTrigger trigger : MeasurementContent.domainHook("pickup_placement")) {
            if (placementId.equals(trigger.placementId())) {
                fireMoment(player, trigger.momentId());
            }
        }
    }

    /** 序章小選択の確定点。leftは残す/置いていく確定、repickedは自分の物の拾得確定、namedはノミ命名確定。 */
    public static void recordSmallChoice(ServerPlayer player, String kind, ItemStack stack) {
        MeasurementService service = measurement(player);
        if (service == null || !Set.of("left", "repicked", "named").contains(kind)) {
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("kind", kind);
        if (stack != null && !stack.isEmpty()) {
            data.addProperty("item_id", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        }
        service.emit(player, MeasurementEvents.CHOICE_SMALL, data);
        fireMomentsForHook(player, "prologue_small_choice_recorded");
    }

    public static void recordNomiFirstMet(ServerPlayer player) {
        fireMomentsForHook(player, "nomi_first_met");
    }

    public static void recordMoonRootOpened(ServerPlayer player) {
        fireMomentsForHook(player, "moon_root_opened");
    }

    public static void recordMoonViewingElderInteracted(ServerPlayer player) {
        fireMomentsForHook(player, "moon_viewing_elder_interacted");
    }

    public static void recordInvitationPostOpened(ServerPlayer player, L1TrashBinBlockEntity bin) {
        if (bin == null) {
            return;
        }
        for (int slot = 0; slot < bin.getContainerSize(); slot++) {
            if (bin.getItem(slot).is(UnderstoryItems.INVITATION_CARD.get())) {
                fireMomentsForHook(player, "invitation_post_opened");
                return;
            }
        }
    }

    /** 小遭遇の完了はshared演出でも、観測者個人の到達として居合わせた参加者へ記録する。 */
    public static void recordSmallEncounterCompleted(MinecraftServer server, Collection<UUID> participants, ServerPlayer picker) {
        if (server == null || picker == null) {
            return;
        }
        Set<UUID> reached = new HashSet<>(participants);
        reached.add(picker.getUUID());
        BlockPos anchor = com.understory.encounter.MolderMassService.hollowAnchor();
        for (ServerPlayer online : server.getPlayerList().getPlayers()) {
            if (!reached.contains(online.getUUID())) {
                continue;
            }
            if (anchor != null && online.distanceToSqr(Vec3.atCenterOf(anchor)) > 48.0D * 48.0D) {
                continue;
            }
            fireMomentsForHook(online, "stagnant_hollow_completed");
        }
    }

    private static void recordInviteFired(ServerPlayer player, String route) {
        MeasurementService service = measurement(player);
        if (service == null) {
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("route", route);
        service.emit(player, MeasurementEvents.INVITE_FIRED, data);
    }

    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PRIMED_FOREIGN_SITES.remove(player.getUUID());
            PENDING_RESPAWN_POINTS.remove(player.getUUID());
            ANCHOR_DWELL_TICKS.remove(player.getUUID());
            FIRST_VIEW_DWELL_TICKS.remove(player.getUUID());
            FIRST_VIEW_MOMENT_RETRY.remove(player.getUUID());
            RETURN_BIN_DWELL_TICKS.remove(player.getUUID());
        }
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        PRIMED_FOREIGN_SITES.clear();
        PENDING_RESPAWN_POINTS.clear();
        ANCHOR_DWELL_TICKS.clear();
        FIRST_VIEW_DWELL_TICKS.clear();
        FIRST_VIEW_MOMENT_RETRY.clear();
        RETURN_BIN_DWELL_TICKS.clear();
    }

    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide) {
            return;
        }
        evaluateIsleVisit(player);
        evaluateForeignDiscovery(player);
        if (player.tickCount % 5 == 0) {
            evaluateMomentAnchors(player, 5);
            evaluateDiscardFirstView(player, 5);
            evaluateReturnBinView(player, 5);
            evaluateMoonWolfPatrolSeen(player);
        }
    }

    public static void evaluateIsleVisit(ServerPlayer player) {
        MeasurementService service = measurement(player);
        if (service == null) {
            return;
        }
        String reefId = ZoneResolver.resolveReefId(player.getServer(), player.level().dimension(), player.blockPosition());
        String currentIsle = reefId == null ? "" : reefId;
        PlayerMeasurementState state = player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get());
        if (currentIsle.equals(state.currentIsle())) {
            return;
        }
        if (currentIsle.isEmpty()) {
            player.setData(UnderstoryAttachments.PLAYER_MEASUREMENT.get(), state.withCurrentIsle(""));
            return;
        }
        int count = state.isleVisits().getOrDefault(currentIsle, 0) + 1;
        JsonObject data = new JsonObject();
        data.addProperty("isle_id", currentIsle);
        data.addProperty("visit_kind", count == 1 ? "first" : "revisit");
        data.addProperty("visit_count", count);
        if (service.emit(player, MeasurementEvents.ISLE_VISIT, data)) {
            player.setData(UnderstoryAttachments.PLAYER_MEASUREMENT.get(),
                    state.withCurrentIsle(currentIsle).incrementIsleVisit(currentIsle));
        }
    }

    public static void evaluateForeignDiscovery(ServerPlayer player) {
        MeasurementService service = measurement(player);
        if (service == null || !player.level().dimension().equals(Level.OVERWORLD)) {
            return;
        }
        ForeignWorldData worldData = ForeignChunkService.data(player.getServer());
        PlayerMeasurementState state = player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get());
        PlayerMeasurementState next = state;
        Set<String> primed = PRIMED_FOREIGN_SITES.computeIfAbsent(player.getUUID(), key -> new HashSet<>());
        boolean dirty = false;
        for (ForeignWorldData.ForeignSite site : worldData.sites().values()) {
            if (!site.isForeign() || state.foreignDiscoveries().contains(site.id) || !visibleTo(player, site)) {
                continue;
            }
            BlockPos center = site.centerPos();
            boolean contact = ForeignChunkService.isForeignContactRange(player, center);
            boolean proximity = ForeignChunkService.isSharedDiscoveryRange(player, center);
            if (!proximity) {
                primed.add(site.id);
                continue;
            }
            String basis = contact ? "contact"
                    : site.owner == null || primed.contains(site.id) ? "proximity_proxy" : null;
            if (basis == null) {
                primed.add(site.id);
                continue;
            }
            if (emitForeignDiscovery(service, player, site, center, basis)) {
                next = next.withForeignDiscovery(site.id);
                state = next;
                dirty = true;
            }
        }
        if (dirty) {
            player.setData(UnderstoryAttachments.PLAYER_MEASUREMENT.get(), next);
        }
    }

    /** anchor proximity行だけを評価する。位置通過型以外の確定点はdomain hook側へ残す。 */
    public static void evaluateMomentAnchors(ServerPlayer player, int elapsedTicks) {
        MeasurementService service = measurement(player);
        if (service == null || !player.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            ANCHOR_DWELL_TICKS.remove(player.getUUID());
            return;
        }
        Map<String, Integer> dwell = ANCHOR_DWELL_TICKS.computeIfAbsent(player.getUUID(), key -> new HashMap<>());
        Set<String> active = new HashSet<>();
        for (MeasurementContent.MomentTrigger trigger : MeasurementContent.implementedTriggers()) {
            if (!"anchor_proximity".equals(trigger.type())) {
                continue;
            }
            BlockPos anchor = anchorPosition(trigger);
            if (anchor == null || player.distanceToSqr(Vec3.atCenterOf(anchor)) > trigger.radius() * trigger.radius()) {
                continue;
            }
            active.add(trigger.momentId());
            int waited = dwell.getOrDefault(trigger.momentId(), 0) + elapsedTicks;
            if (waited < trigger.dwellTicks()) {
                dwell.put(trigger.momentId(), waited);
                continue;
            }
            dwell.remove(trigger.momentId());
            fireMoment(player, trigger.momentId());
        }
        dwell.keySet().removeIf(momentId -> !active.contains(momentId));
        if (dwell.isEmpty()) {
            ANCHOR_DWELL_TICKS.remove(player.getUUID());
        }
    }

    /**
     * 共同堆積の自分区画初視認。近接だけでなく、視線方向・実LOS・短い滞留を満たすproxy。
     * 完全な主観視認証明ではないため、集計側へproxy=trueを明示する。
     */
    public static void evaluateDiscardFirstView(ServerPlayer player, int elapsedTicks) {
        MeasurementService service = measurement(player);
        if (service == null || !player.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            FIRST_VIEW_DWELL_TICKS.remove(player.getUUID());
            return;
        }
        PlayerMeasurementState state = player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get());
        if (state.discardFirstView()) {
            FIRST_VIEW_DWELL_TICKS.remove(player.getUUID());
            // first view本体は受け付け済みでも、その瞬間のmoment emitだけ失敗しうる。
            // ただし再試行資格は初視認時点でnamed由来物経路だった場合に限る。
            // 後からprimary条件を満たしただけでは、M-00-3の「初めて見て不在へ気づく」意味へ遡及させない。
            if (FIRST_VIEW_MOMENT_RETRY.contains(player.getUUID())
                    && fireMomentsForHook(player, "discard_first_view")) {
                FIRST_VIEW_MOMENT_RETRY.remove(player.getUUID());
            }
            return;
        }
        SharedWorldStateData shared = DiscardSiteService.sharedData(player.getServer());
        Long packed = shared.communalPlotAssignments().get(player.getUUID());
        if (packed == null) {
            FIRST_VIEW_DWELL_TICKS.remove(player.getUUID());
            return;
        }
        BlockPos center = BlockPos.of(packed);
        Vec3 target = Vec3.atCenterOf(center.above(2));
        boolean candidate = player.distanceToSqr(target) <= FIRST_VIEW_DISTANCE * FIRST_VIEW_DISTANCE
                && lookingAt(player, target, FIRST_VIEW_MIN_DOT)
                && hasLineOfSight(player, target);
        if (!candidate) {
            FIRST_VIEW_DWELL_TICKS.remove(player.getUUID());
            return;
        }
        int waited = FIRST_VIEW_DWELL_TICKS.getOrDefault(player.getUUID(), 0) + elapsedTicks;
        if (waited < FIRST_VIEW_REQUIRED_TICKS) {
            FIRST_VIEW_DWELL_TICKS.put(player.getUUID(), waited);
            return;
        }
        FIRST_VIEW_DWELL_TICKS.remove(player.getUUID());
        JsonObject data = new JsonObject();
        data.addProperty("proxy", true);
        data.addProperty("distance", Math.sqrt(player.distanceToSqr(target)));
        data.addProperty("zone", "communal_plot");
        if (service.emit(player, MeasurementEvents.DISCARD_FIRST_VIEW, data)) {
            PlayerMeasurementState updated = state.withDiscardFirstView();
            player.setData(UnderstoryAttachments.PLAYER_MEASUREMENT.get(), updated);
            boolean namedObjectRoute = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get())
                    .invitationTriggers().primaryTriggered();
            if (namedObjectRoute) {
                if (fireMomentsForHook(player, "discard_first_view")) {
                    FIRST_VIEW_MOMENT_RETRY.remove(player.getUUID());
                } else {
                    FIRST_VIEW_MOMENT_RETRY.add(player.getUUID());
                }
            }
        }
    }

    /** 帰還後に現実の自分のゴミ箱を見るproxy。初回入域前のゴミ箱注視で発火しないよう、帰還イベントを先行条件にする。 */
    public static void evaluateReturnBinView(ServerPlayer player, int elapsedTicks) {
        MeasurementService service = measurement(player);
        if (service == null || !player.level().dimension().equals(Level.OVERWORLD)
                || !service.hasRecordedEvent(player, MeasurementEvents.TRANSIT_EXIT)) {
            RETURN_BIN_DWELL_TICKS.remove(player.getUUID());
            return;
        }
        BlockPos binPos = findOwnedTrashBin(player);
        if (binPos == null) {
            RETURN_BIN_DWELL_TICKS.remove(player.getUUID());
            return;
        }
        Vec3 target = Vec3.atCenterOf(binPos);
        boolean candidate = player.distanceToSqr(target) <= RETURN_BIN_DISTANCE * RETURN_BIN_DISTANCE
                && lookingAt(player, target, RETURN_BIN_MIN_DOT)
                && hasLineOfSightToBlock(player, target, binPos);
        if (!candidate) {
            RETURN_BIN_DWELL_TICKS.remove(player.getUUID());
            return;
        }
        int waited = RETURN_BIN_DWELL_TICKS.getOrDefault(player.getUUID(), 0) + elapsedTicks;
        if (waited < RETURN_BIN_REQUIRED_TICKS) {
            RETURN_BIN_DWELL_TICKS.put(player.getUUID(), waited);
            return;
        }
        RETURN_BIN_DWELL_TICKS.remove(player.getUUID());
        fireMomentsForHook(player, "return_bin_view");
    }

    /** パトロール中の狼を距離・視線・LOSで初めて視認したproxy。戦闘開始後の発見へ遡及しない。 */
    public static void evaluateMoonWolfPatrolSeen(ServerPlayer player) {
        MeasurementService service = measurement(player);
        if (service == null || !player.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)
                || MoonWolfService.combatState(player.level()) != MoonWolfData.CombatState.PATROL) {
            return;
        }
        for (MoonWolfEntity wolf : player.level().getEntitiesOfClass(MoonWolfEntity.class,
                player.getBoundingBox().inflate(WOLF_SIGHT_DISTANCE), entity -> !entity.isRemoved())) {
            Vec3 target = wolf.getEyePosition();
            if (player.distanceToSqr(target) <= WOLF_SIGHT_DISTANCE * WOLF_SIGHT_DISTANCE
                    && lookingAt(player, target, WOLF_SIGHT_MIN_DOT)
                    && hasLineOfSight(player, target)) {
                fireMomentsForHook(player, "moon_wolf_patrol_seen");
                return;
            }
        }
    }

    public static boolean fireMomentsForHook(ServerPlayer player, String hook) {
        boolean fired = false;
        for (MeasurementContent.MomentTrigger trigger : MeasurementContent.domainHook(hook)) {
            fired |= fireMoment(player, trigger.momentId());
        }
        return fired;
    }

    /** momentはplayerごと原則1回。emitが受け付けられたときだけ再起動跨ぎdedupへ進める。 */
    public static boolean fireMoment(ServerPlayer player, String momentId) {
        MeasurementService service = measurement(player);
        if (service == null) {
            return false;
        }
        PlayerMeasurementState state = player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get());
        if (state.firedMoments().contains(momentId)) {
            return false;
        }
        JsonObject data = new JsonObject();
        data.addProperty("moment_id", momentId);
        data.addProperty("zone", ZoneResolver.resolve(player));
        data.addProperty("first", true);
        if (!service.emit(player, MeasurementEvents.MOMENT_FIRED, data)) {
            return false;
        }
        player.setData(UnderstoryAttachments.PLAYER_MEASUREMENT.get(), state.withMoment(momentId));
        return true;
    }

    private static BlockPos anchorPosition(MeasurementContent.MomentTrigger trigger) {
        ResourceLocation reefId = ResourceLocation.tryParse(trigger.reef());
        if (reefId == null) {
            return null;
        }
        ReefLayoutDefinition reef = UnderstoryContentManager.reefLayout(reefId);
        if (reef == null) {
            return null;
        }
        LayoutAnchor anchor = reef.anchor(trigger.anchor());
        return anchor == null ? null : new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z());
    }

    private static BlockPos findOwnedTrashBin(ServerPlayer player) {
        BlockPos center = player.blockPosition();
        int radius = (int) Math.ceil(RETURN_BIN_DISTANCE);
        for (BlockPos pos : BlockPos.betweenClosed(
                center.offset(-radius, -4, -radius), center.offset(radius, 4, radius))) {
            BlockEntity blockEntity = player.level().getBlockEntity(pos);
            if (blockEntity instanceof L1TrashBinBlockEntity bin
                    && bin.ownerUuid().map(player.getUUID()::equals).orElse(false)) {
                return pos.immutable();
            }
            if (blockEntity instanceof L2TrashBinBlockEntity bin
                    && bin.ownerUuid().map(player.getUUID()::equals).orElse(false)) {
                return pos.immutable();
            }
        }
        return null;
    }

    private static boolean lookingAt(ServerPlayer player, Vec3 target, double minimumDot) {
        Vec3 direction = target.subtract(player.getEyePosition());
        if (direction.lengthSqr() < 1.0E-6D) {
            return true;
        }
        return player.getLookAngle().normalize().dot(direction.normalize()) >= minimumDot;
    }

    private static boolean hasLineOfSight(ServerPlayer player, Vec3 target) {
        BlockHitResult hit = player.level().clip(new ClipContext(
                player.getEyePosition(), target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.MISS;
    }

    /** ゴミ箱そのものを見る判定では、視線の終端が対象blockへ当たることを遮蔽ではなく視認成功として扱う。 */
    private static boolean hasLineOfSightToBlock(ServerPlayer player, Vec3 target, BlockPos targetBlock) {
        BlockHitResult hit = player.level().clip(new ClipContext(
                player.getEyePosition(), target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(targetBlock);
    }

    private static boolean emitForeignDiscovery(MeasurementService service, ServerPlayer player,
                                                ForeignWorldData.ForeignSite site, BlockPos center, String basis) {
        JsonObject data = new JsonObject();
        data.addProperty("site_id", measurementSiteId(site, player.getUUID()));
        data.addProperty("discovery_basis", basis);
        data.addProperty("seed", service.seedValue());
        JsonObject sitePos = new JsonObject();
        sitePos.addProperty("x", center.getX());
        sitePos.addProperty("y", center.getY());
        sitePos.addProperty("z", center.getZ());
        data.add("pos", sitePos);
        return service.emit(player, MeasurementEvents.FOREIGN_DISCOVERED, data);
    }

    private static boolean visibleTo(ServerPlayer player, ForeignWorldData.ForeignSite site) {
        if (site.owner == null) {
            return ForeignChunkService.isDiscoverer(player, site);
        }
        return site.owner.equals(player.getUUID()) || ForeignChunkService.isDiscoverer(player, site);
    }

    private static String measurementSiteId(ForeignWorldData.ForeignSite site, UUID playerUuid) {
        String relation = site.owner != null && site.owner.equals(playerUuid) ? "self" : "other";
        if (site.id.startsWith("foreign_personal_")) {
            return "foreign:personal_" + relation;
        }
        if (site.id.startsWith("foreign_culminated_")) {
            return "foreign:culminated_" + relation;
        }
        return site.id;
    }

    private static MeasurementService measurement(ServerPlayer player) {
        if (player.isFakePlayer()) {
            return null;
        }
        MeasurementService service = MeasurementService.of(player.getServer());
        return service.isActive() ? service : null;
    }

    private static String dimensionName(ResourceKey<Level> dimension) {
        return dimension == null ? "unknown" : dimension.location().toString();
    }
}
