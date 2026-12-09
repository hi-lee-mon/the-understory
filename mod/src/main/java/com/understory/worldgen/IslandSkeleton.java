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
            double anchorWeight = 1.0 - smoothstep(7.0, 24.0, nearestDistance);
            // 海岸線側アンカーは肌ノイズの負側で海面へ沈みやすい。0.45 は
            // 骨格を変えない範囲の座席マージンで、着水点を1ブロック陸側へ保つ。
            interior = lerp(interior, nearest.position().y() + 0.45, anchorWeight);
        }
        return interior;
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
