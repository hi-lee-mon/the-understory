package com.understory.world;

import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.LayoutRegion;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.foreign.ForeignWorldData;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;

/**
 * gameplayと計測が共有する zone 解決。 reef名をコードへ固定せず、配置表のregion/anchor/terrainから解く。
 * 計測gateがOFFでもNavigation等のgameplay側から使えるよう、ここでは計測可否を見ない。
 */
public final class ZoneResolver {
    private static final int PERSONAL_PLOT_RADIUS = 8;

    private ZoneResolver() {
    }

    public static String resolve(ServerPlayer player) {
        return resolve(player.getServer(), player.level().dimension(), player.blockPosition(), player.getUUID());
    }

    public static String resolve(MinecraftServer server, ResourceKey<Level> dimension, BlockPos pos, @Nullable UUID playerId) {
        if (Level.OVERWORLD.equals(dimension)) {
            return resolveReality(server, pos, playerId);
        }
        if (!dimension.equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return dimension == null ? "unknown" : "other:" + dimension.location().getPath();
        }
        if (playerId != null) {
            String personal = personalZone(server, pos, playerId);
            if (personal != null) {
                return personal;
            }
        }
        ResourceLocation bestId = null;
        ReefLayoutDefinition bestReef = null;
        double bestScore = Double.MAX_VALUE;
        for (Map.Entry<ResourceLocation, ReefLayoutDefinition> entry : UnderstoryContentManager.reefLayouts().entrySet()) {
            ReefLayoutDefinition reef = entry.getValue();
            if (!"slice_layout".equals(reef.generationStatus())) {
                continue;
            }
            double score = reefScore(reef, pos);
            if (score > 1.0) {
                continue;
            }
            if (score < bestScore || (score == bestScore && bestId != null && entry.getKey().toString().compareTo(bestId.toString()) < 0)) {
                bestScore = score;
                bestId = entry.getKey();
                bestReef = reef;
            }
        }
        if (bestReef == null || bestId == null) {
            return "country:unzoned";
        }
        for (LayoutRegion region : bestReef.regions()) {
            if (insideRegion(region, pos)) {
                if ("village".equals(region.regionType())) {
                    return "village";
                }
                return reefId(bestId) + ":" + region.name();
            }
        }
        if (isSinglePlaceReef(bestReef) || bestReef.anchors().isEmpty()) {
            return reefId(bestId);
        }
        LayoutAnchor nearest = nearestAnchor(bestReef, pos);
        return nearest == null ? reefId(bestId) : reefId(bestId) + ":" + nearest.name();
    }

    /** 環礁入域判定用。village等のregion表示へ分岐せず、物理的に含まれるslice reefのIDだけを返す。 */
    public static String resolveReefId(MinecraftServer server, ResourceKey<Level> dimension, BlockPos pos) {
        if (!dimension.equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return null;
        }
        ResourceLocation bestId = null;
        double bestScore = Double.MAX_VALUE;
        for (Map.Entry<ResourceLocation, ReefLayoutDefinition> entry : UnderstoryContentManager.reefLayouts().entrySet()) {
            ReefLayoutDefinition reef = entry.getValue();
            if (!"slice_layout".equals(reef.generationStatus())) {
                continue;
            }
            double score = reefScore(reef, pos);
            if (score <= 1.0 && (score < bestScore
                    || (score == bestScore && bestId != null && entry.getKey().toString().compareTo(bestId.toString()) < 0))) {
                bestScore = score;
                bestId = entry.getKey();
            }
        }
        return bestId == null ? null : reefId(bestId);
    }

    public static String layer(ResourceKey<Level> dimension) {
        if (Level.OVERWORLD.equals(dimension)) {
            return "reality";
        }
        if (dimension != null && dimension.equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return "country";
        }
        return "other";
    }

    private static String resolveReality(MinecraftServer server, BlockPos pos, @Nullable UUID playerId) {
        ForeignWorldData foreign = server.overworld().getDataStorage()
                .get(ForeignWorldData.factory(), ForeignWorldData.DATA_NAME);
        if (foreign == null) {
            return "reality";
        }
        for (ForeignWorldData.ForeignSite site : foreign.sites().values()) {
            if (!site.isForeign()) {
                continue;
            }
            BlockPos center = site.centerPos();
            double horizontal = Math.hypot(center.getX() - pos.getX(), center.getZ() - pos.getZ());
            if (horizontal <= Math.max(4, site.radius)) {
                return foreignZoneId(site, playerId);
            }
        }
        return "reality";
    }

    private static String foreignZoneId(ForeignWorldData.ForeignSite site, @Nullable UUID playerId) {
        String relation = playerId != null && playerId.equals(site.owner) ? "self" : "other";
        if (site.id.startsWith("foreign_personal_")) {
            return "foreign:personal_" + relation;
        }
        if (site.id.startsWith("foreign_culminated_")) {
            return "foreign:culminated_" + relation;
        }
        return "foreign:" + site.id;
    }

    private static String personalZone(MinecraftServer server, BlockPos pos, UUID playerId) {
        SharedWorldStateData shared = server.overworld().getDataStorage()
                .get(SharedWorldStateData.factory(), SharedWorldStateData.DATA_NAME);
        if (shared == null) {
            return null;
        }
        Long communal = shared.communalPlotAssignments().get(playerId);
        if (communal != null && near(BlockPos.of(communal), pos)) {
            return "communal_plot";
        }
        Long own = shared.discardSiteAssignments().get(playerId);
        if (own != null && near(BlockPos.of(own), pos)) {
            return "own_discard_site";
        }
        return null;
    }

    private static boolean near(BlockPos center, BlockPos pos) {
        return Math.hypot(center.getX() - pos.getX(), center.getZ() - pos.getZ()) <= PERSONAL_PLOT_RADIUS
                && Math.abs(center.getY() - pos.getY()) <= 12;
    }

    private static double reefScore(ReefLayoutDefinition reef, BlockPos pos) {
        Position center = reef.center();
        int radiusX = reef.terrain().radiusX();
        int radiusZ = reef.terrain().radiusZ();
        if (radiusX <= 0 || radiusZ <= 0) {
            int inferred = 32;
            for (LayoutAnchor anchor : reef.anchors()) {
                inferred = Math.max(inferred, (int) Math.ceil(center.horizontalDistanceTo(anchor.position())) + 24);
            }
            radiusX = Math.max(radiusX, inferred);
            radiusZ = Math.max(radiusZ, inferred);
        }
        radiusX += Math.max(0, reef.terrain().shoreWidth() / 2);
        radiusZ += Math.max(0, reef.terrain().shoreWidth() / 2);
        double nx = (pos.getX() - center.x()) / (double) radiusX;
        double nz = (pos.getZ() - center.z()) / (double) radiusZ;
        return nx * nx + nz * nz;
    }

    private static boolean insideRegion(LayoutRegion region, BlockPos pos) {
        Position origin = region.origin();
        Position size = region.size();
        return pos.getX() >= origin.x() && pos.getX() < origin.x() + size.x()
                && pos.getY() >= origin.y() - 8 && pos.getY() < origin.y() + Math.max(12, size.y() + 8)
                && pos.getZ() >= origin.z() && pos.getZ() < origin.z() + size.z();
    }

    private static boolean isSinglePlaceReef(ReefLayoutDefinition reef) {
        return "auxiliary".equals(reef.reefType()) || "final".equals(reef.reefType()) || "S".equals(reef.scaleBand());
    }

    private static LayoutAnchor nearestAnchor(ReefLayoutDefinition reef, BlockPos pos) {
        LayoutAnchor nearest = null;
        double best = Double.MAX_VALUE;
        for (LayoutAnchor anchor : reef.anchors()) {
            double distance = anchor.position().horizontalDistanceTo(new Position(pos.getX(), pos.getY(), pos.getZ()));
            if (distance < best) {
                best = distance;
                nearest = anchor;
            }
        }
        return nearest;
    }

    private static String reefId(ResourceLocation id) {
        return id.getPath();
    }
}
