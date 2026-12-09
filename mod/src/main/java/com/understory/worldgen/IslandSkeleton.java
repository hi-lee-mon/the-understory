package com.understory.worldgen;

import com.understory.content.ReefLayoutDefinitions.InterstitialSpace;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefConnection;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.ReefLayoutDefinitions.TerrainParameters;
import com.understory.content.UnderstoryContentManager;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * VS-07：島体骨格の純粋関数。
 * ワールドシードには依存せず、配置表の座標と地形パラメータだけから高さ場を返す。
 * 肌ノイズは noise_router 側で別に足すため、ここで返す輪郭・高さ・海域は同じ座標なら常に同じ。
 */
public final class IslandSkeleton {
    private static final double SEA_FLOOR_BASE = 52.0;
    private static final double SEA_DEPTH = 46.0;
    private static final double STAGNATION_DEPTH = 41.0;
    private static final double SHALLOWS_DEPTH = 58.0;
    private static final double BANK_CORE_WIDTH = 3.4;
    private static final double BANK_EDGE_WIDTH = 8.8;
    private static final double BANK_MIN_DECK_HEIGHT = 64.2;
    private static final List<String> DRIFT_BEACH_CRITICAL_ROUTE = List.of(
            "landing_point",
            "nomi_seat_rock",
            "tidepool_scatter",
            "communal_heap",
            "predecessor_shore",
            "stagnant_hollow",
            "scenic_cape");
    private static final List<String> DRIFT_BEACH_VILLAGE_ROUTE = List.of(
            "communal_heap",
            "village_path",
            "village_center");
    private static volatile Map<ResourceLocation, ReefLayoutDefinition> cachedLayoutSource;
    private static volatile List<ReefLayoutDefinition> cachedSliceLayouts = List.of();
    private static volatile List<ReefLayoutDefinition> heightCacheVersion = List.of();
    private static final ConcurrentHashMap<Long, Double> HEIGHT_CACHE = new ConcurrentHashMap<>();

    private IslandSkeleton() {
    }

    /** 骨格高さ。負値は返さず、海も含めた最終地表高さを返す。 */
    public static double heightAt(int x, int z) {
        List<ReefLayoutDefinition> layouts = sliceLayouts();
        if (layouts != heightCacheVersion) {
            HEIGHT_CACHE.clear();
            heightCacheVersion = layouts;
        }
        long key = ((long) x << 32) | (z & 0xffffffffL);
        if (HEIGHT_CACHE.size() > 65536) {
            HEIGHT_CACHE.clear();
        }
        return HEIGHT_CACHE.computeIfAbsent(key, ignored -> uncachedHeightAt(x, z, layouts));
    }

    private static double uncachedHeightAt(int x, int z, List<ReefLayoutDefinition> layouts) {
        double seaFloor = seaFloorAt(x, z, layouts);
        double height = seaFloor;
        for (ReefLayoutDefinition layout : layouts) {
            height = Math.max(height, islandHeight(layout, x, z, seaFloor));
        }
        return applyReefConnections(carveInterstitialSpaces(height, x, z, layouts), x, z, layouts);
    }

    /**
     * VS-13：配置表の banked_bridge_flow を、海を泳がず越えられる細い土手として
     * 骨格へ重ねる。海域/淀みの掘り込みより後に適用し、接続だけは連続して海面より上へ残す。
     */
    private static double applyReefConnections(double height, int x, int z, List<ReefLayoutDefinition> layouts) {
        double result = height;
        for (ReefLayoutDefinition layout : layouts) {
            for (ReefConnection connection : layout.connections()) {
                if (!"banked_bridge_flow".equals(connection.connectionType())) {
                    continue;
                }
                ConnectionSample sample = sampleConnection(connection, x, z);
                if (sample == null) {
                    continue;
                }
                double influence = 1.0 - smoothstep(BANK_CORE_WIDTH, BANK_EDGE_WIDTH, sample.horizontalDistance());
                if (influence <= 0.0) {
                    continue;
                }
                double deckHeight = Math.max(sample.pathHeight(), BANK_MIN_DECK_HEIGHT);
                deckHeight += fbm(x, z, 14.0, connection.id().hashCode() * 31L + 17, 2) * 0.16;
                double raised = Math.max(result, deckHeight);
                result = lerp(result, raised, influence);
            }
        }
        return result;
    }

    /** VS-13検証用：接続中心線までの水平距離。接続でない場合は負値。 */
    public static double bankedConnectionDistance(ReefConnection connection, int x, int z) {
        ConnectionSample sample = sampleConnection(connection, x, z);
        return sample == null ? -1.0 : sample.horizontalDistance();
    }

    private static ConnectionSample sampleConnection(ReefConnection connection, int x, int z) {
        double bestDistance = Double.MAX_VALUE;
        double bestHeight = Double.NaN;
        Position from = connection.fromPosition();
        for (Position waypoint : connection.waypoints()) {
            SegmentSample sample = sampleSegment(from, waypoint, x, z);
            if (sample.distance() < bestDistance) {
                bestDistance = sample.distance();
                bestHeight = sample.height();
            }
            from = waypoint;
        }
        SegmentSample sample = sampleSegment(from, connection.toPosition(), x, z);
        if (sample.distance() < bestDistance) {
            bestDistance = sample.distance();
            bestHeight = sample.height();
        }
        return Double.isNaN(bestHeight) ? null : new ConnectionSample(bestDistance, bestHeight);
    }

    private static SegmentSample sampleSegment(Position a, Position b, int x, int z) {
        double vx = b.x() - a.x();
        double vz = b.z() - a.z();
        double lengthSquared = vx * vx + vz * vz;
        if (lengthSquared <= 1.0E-6) {
            return new SegmentSample(Double.MAX_VALUE, Double.NaN);
        }
        double t = ((x - a.x()) * vx + (z - a.z()) * vz) / lengthSquared;
        t = Math.max(0.0, Math.min(1.0, t));
        double px = a.x() + vx * t;
        double pz = a.z() + vz * t;
        return new SegmentSample(Math.hypot(x - px, z - pz), lerp(a.y(), b.y(), t));
    }

    private record SegmentSample(double distance, double height) {
    }

    private record ConnectionSample(double horizontalDistance, double pathHeight) {
    }

    /** 骨格上で島として扱う正規化距離。1以下が海岸線内の目安。 */
    public static double normalizedIslandDistance(ReefLayoutDefinition layout, int x, int z) {
        Radius radius = radius(layout);
        double dx = (x - layout.center().x()) / radius.x();
        double dz = (z - layout.center().z()) / radius.z();
        double distance = Math.sqrt(dx * dx + dz * dz);
        double edge = fbm(x, z, 61.0, saltFor(layout) + 11, 2) * layout.terrain().edgeNoise();
        return distance * (1.0 + edge);
    }

    public static List<ReefLayoutDefinition> sliceLayouts() {
        Map<ResourceLocation, ReefLayoutDefinition> loaded = UnderstoryContentManager.reefLayouts();
        if (loaded == cachedLayoutSource) {
            return cachedSliceLayouts;
        }
        synchronized (IslandSkeleton.class) {
            if (loaded != cachedLayoutSource) {
                List<ReefLayoutDefinition> result = new ArrayList<>();
                for (Map.Entry<ResourceLocation, ReefLayoutDefinition> entry : loaded.entrySet()) {
                    if ("slice_layout".equals(entry.getValue().generationStatus())) {
                        result.add(entry.getValue());
                    }
                }
                cachedSliceLayouts = List.copyOf(result);
                cachedLayoutSource = loaded;
            }
            return cachedSliceLayouts;
        }
    }

    public static ReefLayoutDefinition nearestSliceLayout(int x, int z, double maxNormalizedDistance) {
        ReefLayoutDefinition best = null;
        double bestDistance = Double.MAX_VALUE;
        for (ReefLayoutDefinition layout : sliceLayouts()) {
            double distance = normalizedIslandDistance(layout, x, z);
            if (distance < bestDistance) {
                best = layout;
                bestDistance = distance;
            }
        }
        return bestDistance <= maxNormalizedDistance ? best : null;
    }

    private static double islandHeight(ReefLayoutDefinition layout, int x, int z, double seaFloor) {
        double distance = normalizedIslandDistance(layout, x, z);
        if (distance >= 1.04) {
            return Double.NEGATIVE_INFINITY;
        }
        Radius radius = radius(layout);
        TerrainParameters terrain = layout.terrain();
        double shoreFraction = Math.min(0.4, terrain.shoreWidth() / Math.sqrt(radius.x() * radius.z()));
        double shoreStart = Math.max(0.48, 1.0 - shoreFraction);
        double falloff = 1.0 - smoothstep(shoreStart, 1.02, distance);
        if (falloff <= 0.0) {
            return Double.NEGATIVE_INFINITY;
        }
        double interior = interiorHeight(layout, x, z, radius);
        return seaFloor + (interior - seaFloor) * falloff;
    }

    private static double interiorHeight(ReefLayoutDefinition layout, int x, int z, Radius radius) {
        TerrainParameters terrain = layout.terrain();
        double sigma = Math.max(24.0, Math.max(radius.x(), radius.z()) * 0.24);
        double denominator = 0.35;
        double weighted = 0.0;
        for (LayoutAnchor anchor : layout.anchors()) {
            Position p = anchor.position();
            double dx = x - p.x();
            double dz = z - p.z();
            double weight = Math.exp(-(dx * dx + dz * dz) / (2.0 * sigma * sigma));
            weighted += (p.y() - terrain.baseHeight()) * weight;
            denominator += weight;
        }
        double undulation = switch (terrain.shape()) {
            case "moon_forest" -> 1.15;
            case "drift_beach" -> 0.45;
            case "small_islet" -> 0.35;
            default -> 0.7;
        };
        double baseNoise = fbm(x, z, 48.0, saltFor(layout) + 23, 3) * undulation;
        double interior = terrain.baseHeight() + (weighted / denominator) * terrain.relief() + baseNoise;
        interior = applyDriftBeachSkeleton(interior, layout, x, z);

        LayoutAnchor nearest = null;
        double nearestDistance = Double.MAX_VALUE;
        for (LayoutAnchor anchor : layout.anchors()) {
            double distance = Math.hypot(x - anchor.position().x(), z - anchor.position().z());
            if (distance < nearestDistance) {
                nearest = anchor;
                nearestDistance = distance;
            }
        }
        if (nearest != null) {
            double anchorBlendEnd = 24.0;
            if ("drift_beach".equals(layout.terrain().shape())) {
                anchorBlendEnd = switch (nearest.name()) {
                    case "nomi_seat_rock" -> 8.0;
                    case "tidepool_scatter" -> 10.0;
                    case "communal_heap" -> 10.0;
                    case "stagnant_hollow" -> 13.0;
                    case "scenic_cape" -> 4.0;
                    case "rocky_shadow" -> 14.0;
                    case "cape_foot_rune_fragment" -> 12.0;
                    default -> 24.0;
                };
            }
            double anchorBlendStart = Math.min(7.0, anchorBlendEnd * 0.45);
            double anchorWeight = 1.0 - smoothstep(anchorBlendStart, anchorBlendEnd, nearestDistance);
            // 海岸線側アンカーは肌ノイズの負側で海面へ沈みやすい。0.45 は
            // 骨格を変えない範囲の座席マージンで、着水点を1ブロック陸側へ保つ。
            interior = lerp(interior, nearest.position().y() + 0.45, anchorWeight);
        }
        return applyDriftBeachWalkingSpine(interior, layout, x, z);
    }

    /**
     * VS-08：漂着浜だけに場所系列の地形シグネチャを重ねる。
     * 汎用の島体は保持し、主軸の歩行脊・座り岩の岩根・潮溜まり・堆積丘・磯・窪地・岬を
     * 配置表のアンカーから決定論的に作る。装飾や構造物はここに置かない。
     */
    private static double applyDriftBeachSkeleton(double interior, ReefLayoutDefinition layout, int x, int z) {
        if (!"drift_beach".equals(layout.terrain().shape())) {
            return interior;
        }
        double result = interior;
        result = applyPathInfluence(result, layout, x, z, DRIFT_BEACH_CRITICAL_ROUTE, 4.5, 15.0, 0.68, 0.18, 401);
        result = applyPathInfluence(result, layout, x, z, DRIFT_BEACH_VILLAGE_ROUTE, 5.0, 13.0, 0.46, 0.18, 402);
        result = applySeatRockBar(result, layout, x, z);
        result = applyTidepoolScatter(result, layout, x, z);
        result = applyCommunalHeap(result, layout, x, z);
        result = applyPredecessorShore(result, layout, x, z);
        result = applyStagnantHollow(result, layout, x, z);
        result = applyScenicCape(result, layout, x, z);
        result = applyBranchShelves(result, layout, x, z);
        return result;
    }

    private static double applyDriftBeachWalkingSpine(double height, ReefLayoutDefinition layout, int x, int z) {
        if (!"drift_beach".equals(layout.terrain().shape())) {
            return height;
        }
        double result = height;
        result = applyPathInfluence(result, layout, x, z, DRIFT_BEACH_CRITICAL_ROUTE, 3.0, 8.0, 1.0, 0.02, 403);
        result = applyPathInfluence(result, layout, x, z, DRIFT_BEACH_VILLAGE_ROUTE, 2.5, 6.0, 0.62, 0.05, 404);
        return result;
    }

    private static double applyPathInfluence(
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
        PathSample sample = sampleAnchorPath(layout, routeNames, x, z);
        if (sample == null) {
            return height;
        }
        double influence = 1.0 - smoothstep(coreWidth, edgeWidth, sample.horizontalDistance());
        if (influence <= 0.0) {
            return height;
        }
        double target = sample.pathHeight() + 0.45 + fbm(x, z, 17.0, saltFor(layout) + salt, 2) * noiseAmplitude;
        return lerp(height, target, influence * strength);
    }

    private static PathSample sampleAnchorPath(ReefLayoutDefinition layout, List<String> routeNames, int x, int z) {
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
                SegmentSample sample = sampleSegment(previous, current, x, z);
                if (sample.distance() < bestDistance) {
                    bestDistance = sample.distance();
                    bestHeight = sample.height();
                }
            }
            previous = current;
        }
        return Double.isNaN(bestHeight) ? null : new PathSample(bestDistance, bestHeight);
    }

    private record PathSample(double horizontalDistance, double pathHeight) {
    }

    private static double applySeatRockBar(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor rock = layout.anchor("nomi_seat_rock");
        if (rock == null) {
            return height;
        }
        double xInfluence = 1.0 - smoothstep(34.0, 55.0, Math.abs(x - rock.position().x()));
        double zInfluence = 1.0 - smoothstep(7.0, 14.0, Math.abs(z - rock.position().z()));
        double influence = xInfluence * zInfluence;
        if (influence <= 0.0) {
            return height;
        }
        double passDistance = ellipseDistance(x, z, rock.position(), 4.0, 11.0);
        double awayFromPass = smoothstep(0.35, 0.9, passDistance);
        double target = lerp(rock.position().y() + 0.1, rock.position().y() + 4.2, awayFromPass);
        target += fbm(x, z, 9.0, saltFor(layout) + 411, 2) * 0.25;
        return lerp(height, Math.max(height, target), influence * 0.88);
    }

    private static double applyTidepoolScatter(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor tidepool = layout.anchor("tidepool_scatter");
        if (tidepool == null) {
            return height;
        }
        double normalized = ellipseDistance(x, z, tidepool.position(), 24.0, 19.0);
        double influence = 1.0 - smoothstep(0.6, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double target = 61.8 + fbm(x, z, 6.5, saltFor(layout) + 421, 2) * 0.6;
        return lerp(height, Math.min(height, target), influence * 0.9);
    }

    private static double applyCommunalHeap(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor heap = layout.anchor("communal_heap");
        if (heap == null) {
            return height;
        }
        double normalized = ellipseDistance(x, z, heap.position(), 39.0, 31.0);
        double influence = 1.0 - smoothstep(0.34, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double crown = 1.0 - smoothstep(0.0, 0.82, normalized);
        double target = heap.position().y() - 2.0 + crown * 7.5 + fbm(x, z, 13.0, saltFor(layout) + 431, 3) * 0.45;
        return lerp(height, Math.max(height, target), influence * 0.84);
    }

    private static double applyPredecessorShore(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor shore = layout.anchor("predecessor_shore");
        if (shore == null) {
            return height;
        }
        double normalized = ellipseDistance(x, z, shore.position(), 19.0, 16.0);
        double influence = 1.0 - smoothstep(0.3, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double target = shore.position().y() + fbm(x, z, 8.0, saltFor(layout) + 441, 2) * 0.42;
        return lerp(height, target, influence * 0.46);
    }

    private static double applyStagnantHollow(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor hollow = layout.anchor("stagnant_hollow");
        if (hollow == null) {
            return height;
        }
        double normalized = ellipseDistance(x, z, hollow.position(), 15.0, 13.0);
        double influence = 1.0 - smoothstep(0.22, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double target = hollow.position().y() - 0.45 + fbm(x, z, 5.5, saltFor(layout) + 451, 2) * 0.22;
        return lerp(height, target, influence * 0.9);
    }

    private static double applyScenicCape(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor cape = layout.anchor("scenic_cape");
        if (cape == null) {
            return height;
        }
        double normalized = ellipseDistance(x, z, cape.position(), 23.0, 34.0);
        double influence = 1.0 - smoothstep(0.48, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double crown = 1.0 - smoothstep(0.0, 0.92, normalized);
        double baseHeight = layout.terrain().baseHeight() + 4.0;
        double target = baseHeight + (cape.position().y() - baseHeight) * crown;
        target += fbm(x, z, 11.0, saltFor(layout) + 461, 2) * 0.28;
        return lerp(height, Math.max(height, target), influence * 0.88);
    }

    private static double applyBranchShelves(double height, ReefLayoutDefinition layout, int x, int z) {
        double result = height;
        LayoutAnchor rockyShadow = layout.anchor("rocky_shadow");
        if (rockyShadow != null) {
            double normalized = ellipseDistance(x, z, rockyShadow.position(), 13.0, 11.0);
            double influence = 1.0 - smoothstep(0.28, 1.0, normalized);
            if (influence > 0.0) {
                double target = rockyShadow.position().y() + fbm(x, z, 5.0, saltFor(layout) + 471, 2) * 0.3;
                result = lerp(result, target, influence * 0.68);
            }
        }
        LayoutAnchor capeFoot = layout.anchor("cape_foot_rune_fragment");
        if (capeFoot != null) {
            double normalized = ellipseDistance(x, z, capeFoot.position(), 11.0, 10.0);
            double influence = 1.0 - smoothstep(0.18, 1.0, normalized);
            if (influence > 0.0) {
                double target = capeFoot.position().y() + fbm(x, z, 5.0, saltFor(layout) + 472, 2) * 0.22;
                result = lerp(result, target, influence * 0.88);
            }
        }
        return result;
    }

    private static double ellipseDistance(int x, int z, Position center, double radiusX, double radiusZ) {
        double dx = (x - center.x()) / radiusX;
        double dz = (z - center.z()) / radiusZ;
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static double carveInterstitialSpaces(double height, int x, int z, List<ReefLayoutDefinition> layouts) {
        double result = height;
        for (ReefLayoutDefinition layout : layouts) {
            for (InterstitialSpace space : layout.spaces()) {
                double target = switch (space.spaceType()) {
                    case "sea" -> SEA_DEPTH;
                    case "stagnant", "stagnation", "stagnant_hollow" -> STAGNATION_DEPTH;
                    case "shallows" -> SHALLOWS_DEPTH;
                    default -> Double.NaN;
                };
                if (Double.isNaN(target)) {
                    continue;
                }
                double distance = Math.hypot(x - space.center().x(), z - space.center().z()) / space.radius();
                double influence = 1.0 - smoothstep(0.65, 1.0, distance);
                if (influence > 0.0) {
                    result = lerp(result, Math.min(result, target), influence);
                }
            }
        }
        return result;
    }

    private static double seaFloorAt(int x, int z, List<ReefLayoutDefinition> layouts) {
        double floor = SEA_FLOOR_BASE + fbm(x, z, 73.0, 991, 2) * 1.2;
        for (ReefLayoutDefinition layout : layouts) {
            for (InterstitialSpace space : layout.spaces()) {
                double distance = Math.hypot(x - space.center().x(), z - space.center().z()) / space.radius();
                double influence = 1.0 - smoothstep(0.55, 1.0, distance);
                if (influence <= 0.0) {
                    continue;
                }
                floor = switch (space.spaceType()) {
                    case "sea" -> lerp(floor, SEA_DEPTH, influence);
                    case "stagnant", "stagnation", "stagnant_hollow" -> lerp(floor, STAGNATION_DEPTH, influence);
                    case "shallows" -> lerp(floor, SHALLOWS_DEPTH, influence);
                    default -> floor;
                };
            }
        }
        return floor;
    }

    private static Radius radius(ReefLayoutDefinition layout) {
        TerrainParameters terrain = layout.terrain();
        if (terrain.radiusX() > 0 && terrain.radiusZ() > 0) {
            return new Radius(terrain.radiusX(), terrain.radiusZ());
        }
        double maxX = 32.0;
        double maxZ = 32.0;
        for (LayoutAnchor anchor : layout.anchors()) {
            maxX = Math.max(maxX, Math.abs(anchor.position().x() - layout.center().x()) + 30.0);
            maxZ = Math.max(maxZ, Math.abs(anchor.position().z() - layout.center().z()) + 30.0);
        }
        return new Radius(maxX, maxZ);
    }

    private record Radius(double x, double z) {
    }

    private static long saltFor(ReefLayoutDefinition layout) {
        return layout.chapterId().hashCode() * 0x9E3779B97F4A7C15L + layout.center().x() * 31L + layout.center().z();
    }

    private static double fbm(double x, double z, double scale, long salt, int octaves) {
        double sum = 0.0;
        double amplitude = 1.0;
        double total = 0.0;
        for (int octave = 0; octave < octaves; octave++) {
            sum += signedValueNoise(x, z, scale / (1 << octave), salt + octave * 1013) * amplitude;
            total += amplitude;
            amplitude *= 0.5;
        }
        return sum / total;
    }

    private static double signedValueNoise(double x, double z, double scale, long salt) {
        double nx = x / scale;
        double nz = z / scale;
        int x0 = (int) Math.floor(nx);
        int z0 = (int) Math.floor(nz);
        double tx = fade(nx - x0);
        double tz = fade(nz - z0);
        double v00 = lattice(x0, z0, salt);
        double v10 = lattice(x0 + 1, z0, salt);
        double v01 = lattice(x0, z0 + 1, salt);
        double v11 = lattice(x0 + 1, z0 + 1, salt);
        return lerp(lerp(v00, v10, tx), lerp(v01, v11, tx), tz) * 2.0 - 1.0;
    }

    private static double lattice(int x, int z, long salt) {
        long h = x * 0x632BE59BD9B4E019L ^ z * 0x9E3779B97F4A7C15L ^ salt;
        h ^= h >>> 33;
        h *= 0xff51afd7ed558ccdL;
        h ^= h >>> 33;
        h *= 0xc4ceb9fe1a85ec53L;
        h ^= h >>> 33;
        return (h & 0xFFFFFF) / (double) 0xFFFFFF;
    }

    private static double fade(double t) {
        return t * t * t * (t * (t * 6.0 - 15.0) + 10.0);
    }

    private static double smoothstep(double edge0, double edge1, double x) {
        double t = clamp((x - edge0) / (edge1 - edge0), 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }
}
