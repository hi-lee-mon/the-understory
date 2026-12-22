package com.understory.worldgen;

import com.understory.content.ReefLayoutDefinitions.InterstitialSpace;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.LayoutRegion;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefConnection;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.ReefLayoutDefinitions.TerrainFeature;
import com.understory.content.ReefLayoutDefinitions.TerrainParameters;
import com.understory.navigation.NavigationRouteContent;
import com.understory.content.UnderstoryContentManager;
import net.minecraft.resources.ResourceLocation;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;



/** 漂着浜の地区別地形——村区画・潮溜まり・共同の捨て場・淀みの窪地。IslandSkeletonからの責務分割（Issue #617）。 */
final class DriftBeachSkeleton {
    private DriftBeachSkeleton() {
    }

    static double applyDriftBeachSkeleton(double interior, ReefLayoutDefinition layout, int x, int z) {
        if (!"drift_beach".equals(layout.terrain().shape())) {
            return interior;
        }
        double result = interior;
        result = IslandTerrainFeatures.applyPathInfluence(result, layout, x, z, IslandSkeleton.DRIFT_BEACH_CRITICAL_ROUTE, 4.5, 15.0, 0.68, 0.18, 401);
        result = IslandTerrainFeatures.applyPathInfluence(result, layout, x, z, IslandSkeleton.DRIFT_BEACH_VILLAGE_ROUTE, 5.0, 13.0, 0.46, 0.18, 402);
        result = applySeatRockBar(result, layout, x, z);
        result = applyTidepoolScatter(result, layout, x, z);
        result = applyCommunalHeap(result, layout, x, z);
        result = applyPredecessorShore(result, layout, x, z);
        result = applyStagnantHollow(result, layout, x, z);
        result = applyScenicCape(result, layout, x, z);
        result = applyBranchShelves(result, layout, x, z);
        result = applyVillageDistrictSkeleton(result, layout, x, z);
        return result;
    }

    static double applyVillageDistrictSkeleton(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor center = layout.anchor("village_center");
        if (center == null) {
            return height;
        }
        double result = height;
        for (String plotName : IslandSkeleton.DRIFT_BEACH_VILLAGE_PLOTS) {
            LayoutAnchor plot = layout.anchor(plotName);
            if (plot == null) {
                continue;
            }
            boolean expansion = "village_farm_expansion_plot".equals(plotName);
            double normalized = IslandNoiseMath.ellipseDistance(x, z, plot.position(), expansion ? 10.0 : 8.0, expansion ? 8.0 : 6.5);
            double influence = 1.0 - IslandNoiseMath.smoothstep(0.55, 1.0, normalized);
            if (influence > 0.0) {
                double target = plot.position().y() + 0.45 + IslandNoiseMath.fbm(x, z, 8.0, IslandNoiseMath.saltFor(layout) + 610 + plotName.hashCode(), 2) * 0.02;
                result = IslandNoiseMath.lerp(result, target, influence);
            }
        }

        double plazaNormalized = IslandNoiseMath.ellipseDistance(x, z, center.position(), 13.0, 11.0);
        double plazaInfluence = 1.0 - IslandNoiseMath.smoothstep(0.36, 1.0, plazaNormalized);
        if (plazaInfluence > 0.0) {
            double target = center.position().y() + 0.45 + IslandNoiseMath.fbm(x, z, 7.0, IslandNoiseMath.saltFor(layout) + 621, 2) * 0.02;
            result = IslandNoiseMath.lerp(result, target, plazaInfluence * 0.84);
        }

        for (int laneIndex = 0; laneIndex < IslandSkeleton.DRIFT_BEACH_VILLAGE_LANES.size(); laneIndex++) {
            result = IslandTerrainFeatures.applyPathInfluence(result, layout, x, z, IslandSkeleton.DRIFT_BEACH_VILLAGE_LANES.get(laneIndex),
                    1.8, 5.0, 0.66, 0.04, 631 + laneIndex);
        }
        return result;
    }

    static double applyDriftBeachWalkingSpine(double height, ReefLayoutDefinition layout, int x, int z) {
        if (!"drift_beach".equals(layout.terrain().shape())) {
            return height;
        }
        double result = height;
        result = IslandTerrainFeatures.applyPathInfluence(result, layout, x, z, IslandSkeleton.DRIFT_BEACH_CRITICAL_ROUTE, 3.0, 8.0, 1.0, 0.02, 403);
        result = IslandTerrainFeatures.applyPathInfluence(result, layout, x, z, IslandSkeleton.DRIFT_BEACH_VILLAGE_ROUTE, 3.0, 6.5, 1.0, 0.02, 404);
        return result;
    }

    public static int driftBeachVillageSurfaceKind(ReefLayoutDefinition layout, int x, int z) {
        if (layout == null || !"drift_beach".equals(layout.terrain().surface().profile())) {
            return 0;
        }
        double bestPathDistance = Double.MAX_VALUE;
        IslandSkeleton.PathSample main = IslandTerrainFeatures.sampleAnchorPath(layout, IslandSkeleton.DRIFT_BEACH_VILLAGE_ROUTE, x, z);
        if (main != null) {
            bestPathDistance = main.horizontalDistance();
        }
        for (List<String> lane : IslandSkeleton.DRIFT_BEACH_VILLAGE_LANES) {
            IslandSkeleton.PathSample sample = IslandTerrainFeatures.sampleAnchorPath(layout, lane, x, z);
            if (sample != null) {
                bestPathDistance = Math.min(bestPathDistance, sample.horizontalDistance());
            }
        }
        LayoutAnchor center = layout.anchor("village_center");
        if (center != null && IslandNoiseMath.ellipseDistance(x, z, center.position(), 10.0, 9.0) <= 0.78) {
            return 2;
        }
        if (bestPathDistance <= 2.15) {
            return 2;
        }
        for (LayoutRegion region : layout.regions()) {
            if (!"village".equals(region.regionType())) {
                continue;
            }
            boolean inside = x >= region.origin().x()
                    && x < region.origin().x() + region.size().x()
                    && z >= region.origin().z()
                    && z < region.origin().z() + region.size().z();
            if (inside) {
                return 1;
            }
        }
        return 0;
    }

    static double applySeatRockBar(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor rock = layout.anchor("nomi_seat_rock");
        if (rock == null) {
            return height;
        }
        double xInfluence = 1.0 - IslandNoiseMath.smoothstep(34.0, 55.0, Math.abs(x - rock.position().x()));
        double zInfluence = 1.0 - IslandNoiseMath.smoothstep(7.0, 14.0, Math.abs(z - rock.position().z()));
        double influence = xInfluence * zInfluence;
        if (influence <= 0.0) {
            return height;
        }
        double passDistance = IslandNoiseMath.ellipseDistance(x, z, rock.position(), 4.0, 11.0);
        double awayFromPass = IslandNoiseMath.smoothstep(0.35, 0.9, passDistance);
        double target = IslandNoiseMath.lerp(rock.position().y() + 0.1, rock.position().y() + 4.2, awayFromPass);
        target += IslandNoiseMath.fbm(x, z, 9.0, IslandNoiseMath.saltFor(layout) + 411, 2) * 0.25;
        return IslandNoiseMath.lerp(height, Math.max(height, target), influence * 0.88);
    }

    static double applyTidepoolScatter(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor tidepool = layout.anchor("tidepool_scatter");
        if (tidepool == null) {
            return height;
        }
        double normalized = IslandNoiseMath.ellipseDistance(x, z, tidepool.position(), 24.0, 19.0);
        double influence = 1.0 - IslandNoiseMath.smoothstep(0.6, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double target = 61.8 + IslandNoiseMath.fbm(x, z, 6.5, IslandNoiseMath.saltFor(layout) + 421, 2) * 0.6;
        return IslandNoiseMath.lerp(height, Math.min(height, target), influence * 0.9);
    }

    static double applyCommunalHeap(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor heap = layout.anchor("communal_heap");
        if (heap == null) {
            return height;
        }
        double normalized = IslandNoiseMath.ellipseDistance(x, z, heap.position(), 39.0, 31.0);
        double influence = 1.0 - IslandNoiseMath.smoothstep(0.34, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double crown = 1.0 - IslandNoiseMath.smoothstep(0.0, 0.95, normalized);
        double target = heap.position().y() - 2.0 + crown * 7.5 + IslandNoiseMath.fbm(x, z, 13.0, IslandNoiseMath.saltFor(layout) + 431, 3) * 0.45;
        return IslandNoiseMath.lerp(height, Math.max(height, target), influence * 0.92);
    }

    static double applyPredecessorShore(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor shore = layout.anchor("predecessor_shore");
        if (shore == null) {
            return height;
        }
        double normalized = IslandNoiseMath.ellipseDistance(x, z, shore.position(), 19.0, 16.0);
        double influence = 1.0 - IslandNoiseMath.smoothstep(0.3, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double target = shore.position().y() + IslandNoiseMath.fbm(x, z, 8.0, IslandNoiseMath.saltFor(layout) + 441, 2) * 0.42;
        return IslandNoiseMath.lerp(height, target, influence * 0.46);
    }

    static double applyStagnantHollow(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor hollow = layout.anchor("stagnant_hollow");
        if (hollow == null) {
            return height;
        }
        double normalized = IslandNoiseMath.ellipseDistance(x, z, hollow.position(), 15.0, 13.0);
        double influence = 1.0 - IslandNoiseMath.smoothstep(0.22, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double target = hollow.position().y() - 0.45 + IslandNoiseMath.fbm(x, z, 5.5, IslandNoiseMath.saltFor(layout) + 451, 2) * 0.22;
        return IslandNoiseMath.lerp(height, target, influence * 0.9);
    }

    static double applyScenicCape(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor cape = layout.anchor("scenic_cape");
        if (cape == null) {
            return height;
        }
        double normalized = IslandNoiseMath.ellipseDistance(x, z, cape.position(), 23.0, 34.0);
        double influence = 1.0 - IslandNoiseMath.smoothstep(0.48, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double crown = 1.0 - IslandNoiseMath.smoothstep(0.0, 0.92, normalized);
        double baseHeight = layout.terrain().baseHeight() + 4.0;
        double target = baseHeight + (cape.position().y() - baseHeight) * crown;
        target += IslandNoiseMath.fbm(x, z, 11.0, IslandNoiseMath.saltFor(layout) + 461, 2) * 0.28;
        return IslandNoiseMath.lerp(height, Math.max(height, target), influence * 0.88);
    }

    static double applyBranchShelves(double height, ReefLayoutDefinition layout, int x, int z) {
        double result = height;
        LayoutAnchor rockyShadow = layout.anchor("rocky_shadow");
        if (rockyShadow != null) {
            double normalized = IslandNoiseMath.ellipseDistance(x, z, rockyShadow.position(), 13.0, 11.0);
            double influence = 1.0 - IslandNoiseMath.smoothstep(0.28, 1.0, normalized);
            if (influence > 0.0) {
                double target = rockyShadow.position().y() + IslandNoiseMath.fbm(x, z, 5.0, IslandNoiseMath.saltFor(layout) + 471, 2) * 0.3;
                result = IslandNoiseMath.lerp(result, target, influence * 0.68);
            }
        }
        LayoutAnchor capeFoot = layout.anchor("cape_foot_rune_fragment");
        if (capeFoot != null) {
            double normalized = IslandNoiseMath.ellipseDistance(x, z, capeFoot.position(), 11.0, 10.0);
            double influence = 1.0 - IslandNoiseMath.smoothstep(0.18, 1.0, normalized);
            if (influence > 0.0) {
                double target = capeFoot.position().y() + IslandNoiseMath.fbm(x, z, 5.0, IslandNoiseMath.saltFor(layout) + 472, 2) * 0.22;
                result = IslandNoiseMath.lerp(result, target, influence * 0.88);
            }
        }
        return result;
    }

}
