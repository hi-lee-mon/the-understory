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



/** 配置表feature列から地形を作る汎用機構——path/ellipse/basin。IslandSkeletonからの責務分割（Issue #617）。 */
final class IslandTerrainFeatures {
    private IslandTerrainFeatures() {
    }

    static double applyTerrainFeatures(double height, ReefLayoutDefinition layout, int x, int z) {
        double result = height;
        for (TerrainFeature feature : layout.terrain().features()) {
            result = switch (feature.type()) {
                case "path" -> applyPathFeature(result, layout, feature, x, z);
                case "ellipse_flat" -> applyEllipseFlatFeature(result, layout, feature, x, z);
                case "ellipse_rise" -> applyEllipseRiseFeature(result, layout, feature, x, z);
                case "basin" -> applyBasinFeature(result, layout, feature, x, z);
                default -> result;
            };
        }
        return result;
    }

    static double applyPathFeature(double height, ReefLayoutDefinition layout, TerrainFeature feature, int x, int z) {
        IslandSkeleton.PathSample sample = sampleNavigationFeaturePath(layout, feature, x, z);
        if (sample == null) {
            return height;
        }
        double influence = 1.0 - IslandNoiseMath.smoothstep(feature.coreWidth(), feature.edgeWidth(), sample.horizontalDistance());
        if (influence <= 0.0) {
            return height;
        }
        double target = sample.pathHeight() + feature.heightOffset()
                + IslandNoiseMath.fbm(x, z, 17.0, IslandNoiseMath.saltFor(layout) + 701 + feature.route().hashCode(), 2) * feature.noise();
        return IslandNoiseMath.lerp(height, target, influence * feature.strength());
    }

    static double applyEllipseFlatFeature(double height, ReefLayoutDefinition layout, TerrainFeature feature, int x, int z) {
        LayoutAnchor anchor = layout.anchor(feature.anchor());
        if (anchor == null) {
            return height;
        }
        double normalized = IslandNoiseMath.ellipseDistance(x, z, anchor.position(), feature.radiusX(), feature.radiusZ());
        double influence = 1.0 - IslandNoiseMath.smoothstep(0.42, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double target = anchor.position().y() + feature.heightOffset()
                + IslandNoiseMath.fbm(x, z, 8.0, IslandNoiseMath.saltFor(layout) + 721 + feature.anchor().hashCode(), 2) * feature.noise();
        return IslandNoiseMath.lerp(height, target, influence * feature.strength());
    }

    static double applyEllipseRiseFeature(double height, ReefLayoutDefinition layout, TerrainFeature feature, int x, int z) {
        LayoutAnchor anchor = layout.anchor(feature.anchor());
        if (anchor == null) {
            return height;
        }
        double normalized = IslandNoiseMath.ellipseDistance(x, z, anchor.position(), feature.radiusX(), feature.radiusZ());
        double influence = 1.0 - IslandNoiseMath.smoothstep(0.34, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double crown = 1.0 - IslandNoiseMath.smoothstep(0.0, 0.88, normalized);
        double target = anchor.position().y() + feature.heightDelta() * crown
                + IslandNoiseMath.fbm(x, z, 9.0, IslandNoiseMath.saltFor(layout) + 741 + feature.anchor().hashCode(), 2) * feature.noise();
        return IslandNoiseMath.lerp(height, Math.max(height, target), influence * feature.strength());
    }

    static double applyBasinFeature(double height, ReefLayoutDefinition layout, TerrainFeature feature, int x, int z) {
        LayoutAnchor anchor = layout.anchor(feature.anchor());
        if (anchor == null) {
            return height;
        }
        double normalized = IslandNoiseMath.ellipseDistance(x, z, anchor.position(), feature.radiusX(), feature.radiusZ());
        double influence = 1.0 - IslandNoiseMath.smoothstep(0.28, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double target = anchor.position().y() - feature.depth()
                + IslandNoiseMath.fbm(x, z, 10.0, IslandNoiseMath.saltFor(layout) + 761 + feature.anchor().hashCode(), 2) * feature.noise();
        return IslandNoiseMath.lerp(height, Math.min(height, target), influence * feature.strength());
    }

    public static double terrainFeatureInfluence(ReefLayoutDefinition layout, int x, int z) {
        double best = 0.0;
        if (layout == null) {
            return 0.0;
        }
        for (TerrainFeature feature : layout.terrain().features()) {
            double influence = switch (feature.type()) {
                case "path" -> {
                    IslandSkeleton.PathSample sample = sampleNavigationFeaturePath(layout, feature, x, z);
                    yield sample == null ? 0.0 : 1.0 - IslandNoiseMath.smoothstep(feature.coreWidth(), feature.edgeWidth(), sample.horizontalDistance());
                }
                case "ellipse_flat", "ellipse_rise", "basin" -> {
                    LayoutAnchor anchor = layout.anchor(feature.anchor());
                    if (anchor == null) {
                        yield 0.0;
                    }
                    double normalized = IslandNoiseMath.ellipseDistance(x, z, anchor.position(), feature.radiusX(), feature.radiusZ());
                    double inner = switch (feature.type()) {
                        case "ellipse_flat" -> 0.42;
                        case "ellipse_rise" -> 0.34;
                        default -> 0.28;
                    };
                    yield 1.0 - IslandNoiseMath.smoothstep(inner, 1.0, normalized);
                }
                default -> 0.0;
            };
            best = Math.max(best, influence);
        }
        return best;
    }

    public static double terrainPathInfluence(ReefLayoutDefinition layout, int x, int z) {
        double best = 0.0;
        if (layout == null) {
            return 0.0;
        }
        for (TerrainFeature feature : layout.terrain().features()) {
            if (!"path".equals(feature.type())) {
                continue;
            }
            IslandSkeleton.PathSample sample = sampleNavigationFeaturePath(layout, feature, x, z);
            if (sample != null) {
                best = Math.max(best, 1.0 - IslandNoiseMath.smoothstep(feature.coreWidth(), feature.edgeWidth(), sample.horizontalDistance()));
            }
        }
        return best;
    }

    static IslandSkeleton.PathSample sampleNavigationFeaturePath(ReefLayoutDefinition layout, TerrainFeature feature, int x, int z) {
        String reef = layout.terrain().navigationReef().isEmpty()
                ? layout.terrain().shape()
                : layout.terrain().navigationReef();
        NavigationRouteContent.NavigationRoute navigation = NavigationRouteContent.routes().get(reef);
        if (navigation == null) {
            return null;
        }
        NavigationRouteContent.RoutePath route = null;
        for (NavigationRouteContent.RoutePath candidate : navigation.paths()) {
            if (candidate.id().equals(feature.route())) {
                route = candidate;
                break;
            }
        }
        if (route == null) {
            return null;
        }
        Position previous = null;
        double bestDistance = Double.MAX_VALUE;
        double bestHeight = Double.NaN;
        for (String anchorName : route.anchors()) {
            LayoutAnchor anchor = layout.anchor(anchorName);
            if (anchor == null) {
                return null;
            }
            Position current = anchor.position();
            if (previous != null) {
                IslandSkeleton.SegmentSample sample = IslandSkeleton.sampleSegment(previous, current, x, z);
                if (sample.distance() < bestDistance) {
                    bestDistance = sample.distance();
                    bestHeight = sample.height();
                }
            }
            previous = current;
        }
        return Double.isNaN(bestHeight) ? null : new IslandSkeleton.PathSample(bestDistance, bestHeight);
    }

    static double applyPathInfluence(
            double height,
            ReefLayoutDefinition layout,
            int x,
            int z,
            List<String> routeNames,
            double coreWidth,
            double edgeWidth,
            double strength,
            double noiseAmplitude,
            long salt) {
        IslandSkeleton.PathSample sample = sampleAnchorPath(layout, routeNames, x, z);
        if (sample == null) {
            return height;
        }
        double influence = 1.0 - IslandNoiseMath.smoothstep(coreWidth, edgeWidth, sample.horizontalDistance());
        if (influence <= 0.0) {
            return height;
        }
        double target = sample.pathHeight() + 0.45 + IslandNoiseMath.fbm(x, z, 17.0, IslandNoiseMath.saltFor(layout) + salt, 2) * noiseAmplitude;
        return IslandNoiseMath.lerp(height, target, influence * strength);
    }

    static IslandSkeleton.PathSample sampleAnchorPath(ReefLayoutDefinition layout, List<String> routeNames, int x, int z) {
        Position previous = null;
        double bestDistance = Double.MAX_VALUE;
        double bestHeight = Double.NaN;
        for (String routeName : routeNames) {
            LayoutAnchor anchor = layout.anchor(routeName);
            if (anchor == null) {
                return null;
            }
            Position current = anchor.position();
            if (previous != null) {
                IslandSkeleton.SegmentSample sample = IslandSkeleton.sampleSegment(previous, current, x, z);
                if (sample.distance() < bestDistance) {
                    bestDistance = sample.distance();
                    bestHeight = sample.height();
                }
            }
            previous = current;
        }
        return Double.isNaN(bestHeight) ? null : new IslandSkeleton.PathSample(bestDistance, bestHeight);
    }

}
