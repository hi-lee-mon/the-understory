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



/** 月の森と小島の地区別地形——枝棚・翁の棚・拾いの丘・歩行脊椎。IslandSkeletonからの責務分割（Issue #617）。 */
final class MoonForestSkeleton {
    private MoonForestSkeleton() {
    }

    static double applyMoonForestSkeleton(double interior, ReefLayoutDefinition layout, int x, int z) {
        if (!"moon_forest".equals(layout.terrain().shape())) {
            return interior;
        }
        double result = interior;
        result = IslandTerrainFeatures.applyPathInfluence(result, layout, x, z, IslandSkeleton.MOON_FOREST_CRITICAL_ROUTE, 4.2, 14.0, 0.7, 0.12, 501);
        result = applyLetterEntranceClearing(result, layout, x, z);
        result = applyUnwrittenOrchardFloor(result, layout, x, z);
        result = applyMoonViewHutShelf(result, layout, x, z);
        result = applyMoonReadingHill(result, layout, x, z);
        result = applyMoonForestBranchShelves(result, layout, x, z);
        return result;
    }

    static double applyLetterEntranceClearing(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor entrance = layout.anchor("letter_path_entrance");
        if (entrance == null) {
            return height;
        }
        double normalized = IslandNoiseMath.ellipseDistance(x, z, entrance.position(), 14.0, 12.0);
        double influence = 1.0 - IslandNoiseMath.smoothstep(0.32, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double target = entrance.position().y() + IslandNoiseMath.fbm(x, z, 7.0, IslandNoiseMath.saltFor(layout) + 511, 2) * 0.12;
        return IslandNoiseMath.lerp(height, target, influence * 0.72);
    }

    static double applyUnwrittenOrchardFloor(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor orchard = layout.anchor("unwritten_orchard");
        if (orchard == null) {
            return height;
        }
        double normalized = IslandNoiseMath.ellipseDistance(x, z, orchard.position(), 27.0, 21.0);
        double influence = 1.0 - IslandNoiseMath.smoothstep(0.42, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double target = orchard.position().y() + IslandNoiseMath.fbm(x, z, 11.0, IslandNoiseMath.saltFor(layout) + 521, 2) * 0.14;
        return IslandNoiseMath.lerp(height, target, influence * 0.62);
    }

    static double applyMoonViewHutShelf(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor hut = layout.anchor("moon_view_hut");
        if (hut == null) {
            return height;
        }
        double normalized = IslandNoiseMath.ellipseDistance(x, z, hut.position(), 11.0, 10.0);
        double influence = 1.0 - IslandNoiseMath.smoothstep(0.26, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double target = hut.position().y() + IslandNoiseMath.fbm(x, z, 5.0, IslandNoiseMath.saltFor(layout) + 531, 2) * 0.1;
        return IslandNoiseMath.lerp(height, target, influence * 0.78);
    }

    static double applyMoonReadingHill(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor hill = layout.anchor("moon_reading_hill");
        if (hill == null) {
            return height;
        }
        double normalized = IslandNoiseMath.ellipseDistance(x, z, hill.position(), 19.0, 17.0);
        double influence = 1.0 - IslandNoiseMath.smoothstep(0.36, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double crown = 1.0 - IslandNoiseMath.smoothstep(0.0, 0.86, normalized);
        double baseHeight = layout.terrain().baseHeight() + 1.0;
        double target = baseHeight + (hill.position().y() + 0.35 - baseHeight) * crown;
        target += IslandNoiseMath.fbm(x, z, 8.0, IslandNoiseMath.saltFor(layout) + 541, 2) * 0.18;
        return IslandNoiseMath.lerp(height, Math.max(height, target), influence * 0.86);
    }

    static double applyPickingHillArena(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor arena = layout.anchor("picking_hill");
        LayoutAnchor entranceHill = layout.anchor("moon_reading_hill");
        if (arena == null) {
            return height;
        }
        double dx = x - arena.position().x();
        double dz = z - arena.position().z();
        double radius = Math.hypot(dx, dz);
        if (radius >= 43.0) {
            return height;
        }
        double result = height;
        double floorY = arena.position().y() + IslandNoiseMath.fbm(x, z, 13.0, IslandNoiseMath.saltFor(layout) + 551, 2) * 0.08;
        double floorInfluence = 1.0 - IslandNoiseMath.smoothstep(31.0, 33.5, radius);
        if (floorInfluence > 0.0) {
            result = IslandNoiseMath.lerp(result, floorY, floorInfluence);
        }

        if (entranceHill == null) {
            return result;
        }
        double entranceAngle = Math.atan2(
                entranceHill.position().z() - arena.position().z(),
                entranceHill.position().x() - arena.position().x());
        double angleDifference = Math.abs(IslandNoiseMath.wrapAngle(Math.atan2(dz, dx) - entranceAngle));
        double entranceOpen = 1.0 - IslandNoiseMath.smoothstep(Math.toRadians(9.0), Math.toRadians(20.0), angleDifference);
        double ring = IslandNoiseMath.smoothstep(31.5, 34.5, radius) * (1.0 - IslandNoiseMath.smoothstep(39.0, 42.0, radius));
        double wallInfluence = ring * (1.0 - entranceOpen);
        if (wallInfluence > 0.0) {
            double wallHeight = 3.15 + IslandNoiseMath.fbm(x, z, 6.5, IslandNoiseMath.saltFor(layout) + 561, 2) * 0.45;
            double target = arena.position().y() + wallHeight;
            result = IslandNoiseMath.lerp(result, Math.max(result, target), Math.min(1.0, wallInfluence * 1.15));
        }

        return result;
    }

    static double applyMoonForestBranchShelves(double height, ReefLayoutDefinition layout, int x, int z) {
        double result = height;
        LayoutAnchor storage = layout.anchor("twice_discarded_storage");
        if (storage != null) {
            double normalized = IslandNoiseMath.ellipseDistance(x, z, storage.position(), 8.0, 7.0);
            double influence = 1.0 - IslandNoiseMath.smoothstep(0.24, 1.0, normalized);
            if (influence > 0.0) {
                double target = storage.position().y() + IslandNoiseMath.fbm(x, z, 4.5, IslandNoiseMath.saltFor(layout) + 571, 2) * 0.08;
                result = IslandNoiseMath.lerp(result, target, influence * 0.78);
            }
        }
        LayoutAnchor camp = layout.anchor("predecessor_camp");
        if (camp != null) {
            double normalized = IslandNoiseMath.ellipseDistance(x, z, camp.position(), 9.0, 8.0);
            double influence = 1.0 - IslandNoiseMath.smoothstep(0.24, 1.0, normalized);
            if (influence > 0.0) {
                double target = camp.position().y() + IslandNoiseMath.fbm(x, z, 4.5, IslandNoiseMath.saltFor(layout) + 581, 2) * 0.1;
                result = IslandNoiseMath.lerp(result, target, influence * 0.76);
            }
        }
        return result;
    }

    static double applyMoonForestWalkingSpine(double height, ReefLayoutDefinition layout, int x, int z) {
        if (!"moon_forest".equals(layout.terrain().shape())) {
            return height;
        }
        double result = IslandTerrainFeatures.applyPathInfluence(height, layout, x, z, IslandSkeleton.MOON_FOREST_CRITICAL_ROUTE, 3.5, 8.0, 1.0, 0.02, 503);
        result = IslandTerrainFeatures.applyPathInfluence(result, layout, x, z, IslandSkeleton.MOON_FOREST_SHORTCUT_ROUTE, 2.2, 5.8, 0.92, 0.04, 505);
        return IslandTerrainFeatures.applyPathInfluence(result, layout, x, z, IslandSkeleton.MOON_FOREST_DETOUR_ROUTE, 2.0, 5.2, 0.86, 0.06, 507);
    }

    public static int moonForestBranchSurfaceKind(ReefLayoutDefinition layout, int x, int z) {
        if (layout == null || !"moon_forest".equals(layout.terrain().surface().profile())) {
            return 0;
        }
        IslandSkeleton.PathSample shortcut = IslandTerrainFeatures.sampleAnchorPath(layout, IslandSkeleton.MOON_FOREST_SHORTCUT_ROUTE, x, z);
        if (shortcut != null && shortcut.horizontalDistance() <= 2.25) {
            return 1;
        }
        IslandSkeleton.PathSample detour = IslandTerrainFeatures.sampleAnchorPath(layout, IslandSkeleton.MOON_FOREST_DETOUR_ROUTE, x, z);
        if (detour != null && detour.horizontalDistance() <= 2.0) {
            return 2;
        }
        IslandSkeleton.PathSample critical = IslandTerrainFeatures.sampleAnchorPath(layout, IslandSkeleton.MOON_FOREST_CRITICAL_ROUTE, x, z);
        if (critical != null && critical.horizontalDistance() <= 2.75) {
            return 3;
        }
        return 0;
    }

    static double applySmallIsletSkeleton(double interior, ReefLayoutDefinition layout, int x, int z) {
        if (!"small_islet".equals(layout.terrain().shape())) {
            return interior;
        }
        double result = interior;
        LayoutAnchor landing = layout.anchor("islet_shallow_landing");
        if (landing != null) {
            double normalized = IslandNoiseMath.ellipseDistance(x, z, landing.position(), 10.0, 8.0);
            double influence = 1.0 - IslandNoiseMath.smoothstep(0.28, 1.0, normalized);
            if (influence > 0.0) {
                double target = landing.position().y() + IslandNoiseMath.fbm(x, z, 4.5, IslandNoiseMath.saltFor(layout) + 591, 2) * 0.1;
                result = IslandNoiseMath.lerp(result, Math.max(result, target), influence * 0.82);
            }
        }
        LayoutAnchor hollow = layout.anchor("moonlit_trial_hollow");
        if (hollow != null) {
            double normalized = IslandNoiseMath.ellipseDistance(x, z, hollow.position(), 13.0, 11.0);
            double depression = 1.0 - IslandNoiseMath.smoothstep(0.12, 0.5, normalized);
            if (depression > 0.0) {
                double bottom = hollow.position().y() - 0.55
                        + IslandNoiseMath.fbm(x, z, 4.5, IslandNoiseMath.saltFor(layout) + 601, 2) * 0.08;
                result = IslandNoiseMath.lerp(result, bottom, depression * 0.75);
            }
            double rim = IslandNoiseMath.smoothstep(0.45, 0.65, normalized) * (1.0 - IslandNoiseMath.smoothstep(0.9, 1.05, normalized));
            if (rim > 0.0) {
                double rimTarget = hollow.position().y() + 1.8
                        + IslandNoiseMath.fbm(x, z, 4.5, IslandNoiseMath.saltFor(layout) + 611, 2) * 0.2;
                result = IslandNoiseMath.lerp(result, Math.max(result, rimTarget), rim * 0.85);
            }
        }
        return result;
    }

}
