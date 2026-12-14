package com.understory.measurement;

import com.google.gson.JsonObject;
import com.understory.attachment.PlayerMeasurementState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.foreign.ForeignChunkService;
import com.understory.foreign.ForeignWorldData;
import com.understory.molder.MolderEconomyService;
import com.understory.trashbin.InvitationTriggerEvent;
import com.understory.world.ZoneResolver;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** HG-0107b：domain hookを計測語彙へ写す薄いadapter。measurement無効時は添付stateも読み書きしない。 */
public final class MeasurementGameplayService {
    private static final Map<UUID, String> PENDING_RESPAWN_POINTS = new HashMap<>();
    private static final Map<UUID, Set<String>> PRIMED_FOREIGN_SITES = new HashMap<>();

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
        }
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        PRIMED_FOREIGN_SITES.clear();
        PENDING_RESPAWN_POINTS.clear();
    }

    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide) {
            return;
        }
        evaluateIsleVisit(player);
        evaluateForeignDiscovery(player);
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
