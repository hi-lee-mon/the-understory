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
    private static final double BANK_CORE_WIDTH = 4.5;
    private static final double BANK_EDGE_WIDTH = 15.0;
    private static final double BANK_MIN_DECK_HEIGHT = 64.8;
    /** 土手の縁の帯が下ろされる遡上高。深い海底へ直接補間すると水線部が壁になり落水から復帰できない（#575実機検証）。 */
    private static final double BANK_EDGE_WADE_HEIGHT = 61.75;
    /** 浅瀬帯の外側半幅。ここから深海床へ戻すことで、環礁間の深水を土手の近傍へ残しすぎない幅に抑える。 */
    private static final double BANK_WADE_WIDTH = 10.5;
    /** 縁の帯の外端で戻す深海床の高さ。 */
    private static final double BANK_OUTER_SEA_FLOOR = 52.5;
    private static final double SWIM_SHALLOWS_CORE_WIDTH = 10.0;
    private static final double SWIM_SHALLOWS_EDGE_WIDTH = 14.0;
    private static final double SWIM_SHALLOWS_FLOOR_HEIGHT = 61.75;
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
    private static final List<String> DRIFT_BEACH_VILLAGE_PLOTS = List.of(
            "village_archive_plot",
            "village_board_plot",
            "village_listening_plot",
            "village_forge_plot",
            "village_naming_plot",
            "village_visitor_plot",
            "village_farm_expansion_plot");
    private static final List<List<String>> DRIFT_BEACH_VILLAGE_LANES = List.of(
            List.of("village_center", "village_archive_plot"),
            List.of("village_center", "village_board_plot"),
            List.of("village_center", "village_listening_plot"),
            List.of("village_center", "village_forge_plot"),
            List.of("village_center", "village_naming_plot"),
            List.of("village_center", "village_visitor_plot"));
    private static final List<String> MOON_FOREST_CRITICAL_ROUTE = List.of(
            "letter_path_entrance",
            "approach_path",
            "main_turn_before_orchard",
            "unwritten_orchard",
            "main_turn_before_hut",
            "moon_view_hut",
            "main_turn_before_reading",
            "moon_reading_hill",
            "picking_hill");
    private static final List<String> MOON_FOREST_SHORTCUT_ROUTE = List.of(
            "unwritten_orchard",
            "shortcut_mouth",
            "shortcut_mid1",
            "shortcut_mid2",
            "shortcut_exit",
            "moon_reading_hill");
    private static final List<String> MOON_FOREST_DETOUR_ROUTE = List.of(
            "moon_view_hut",
            "detour_mouth",
            "detour_bend",
            "predecessor_camp",
            "detour_return",
            "moon_reading_hill");
    private static volatile Map<ResourceLocation, ReefLayoutDefinition> cachedLayoutSource;
    private static volatile List<ReefLayoutDefinition> cachedSliceLayouts = List.of();
    private static volatile List<ReefLayoutDefinition> heightCacheVersion = List.of();
    private static volatile Object heightNavigationCacheVersion;
    private static final ConcurrentHashMap<Long, Double> HEIGHT_CACHE = new ConcurrentHashMap<>();

    private IslandSkeleton() {
    }

    /** 骨格高さ。負値は返さず、海も含めた最終地表高さを返す。 */
    public static double heightAt(int x, int z) {
        List<ReefLayoutDefinition> layouts = sliceLayouts();
        Object navigationRoutes = NavigationRouteContent.routes();
        if (layouts != heightCacheVersion || navigationRoutes != heightNavigationCacheVersion) {
            HEIGHT_CACHE.clear();
            heightCacheVersion = layouts;
            heightNavigationCacheVersion = navigationRoutes;
        }
        long key = ((long) x << 32) | (z & 0xffffffffL);
        if (HEIGHT_CACHE.size() > 65536) {
            HEIGHT_CACHE.clear();
        }
        return HEIGHT_CACHE.computeIfAbsent(key, ignored -> uncachedHeightAt(x, z, layouts));
    }

    /**
     * 骨格の高さ場から見た最初の空気層Y。配置座標は立つ面でなく実体や看板を置く空気層へ揃える。
     */
    public static int firstAirYAt(int x, int z) {
        return (int) Math.ceil(heightAt(x, z));
    }

    private static double uncachedHeightAt(int x, int z, List<ReefLayoutDefinition> layouts) {
        double seaFloor = seaFloorAt(x, z, layouts);
        double height = seaFloor;
        for (ReefLayoutDefinition layout : layouts) {
            height = Math.max(height, islandHeight(layout, x, z, seaFloor));
        }
        height = carveInterstitialSpaces(height, x, z, layouts);
        for (ReefLayoutDefinition layout : layouts) {
            height = applyTerrainFeatures(height, layout, x, z);
        }
        return applyReefConnections(height, x, z, layouts);
    }

    /**
     * VS-13：配置表の banked_bridge_flow を、海を泳がず越えられる細い土手として
     * 骨格へ重ねる。海域/淀みの掘り込みより後に適用し、接続だけは連続して海面より上へ残す。
     */
    private static double applyReefConnections(double height, int x, int z, List<ReefLayoutDefinition> layouts) {
        double result = height;
        for (ReefLayoutDefinition layout : layouts) {
            for (ReefConnection connection : layout.connections()) {
                ConnectionSample sample = sampleConnection(connection, x, z);
                if (sample == null) {
                    continue;
                }
                if ("banked_bridge_flow".equals(connection.connectionType())) {
                    double distance = sample.horizontalDistance();
                    double influence = 1.0 - smoothstep(BANK_CORE_WIDTH, BANK_EDGE_WIDTH, distance);
                    if (influence <= 0.0) {
                        continue;
                    }
                    double deckHeight = Math.max(sample.pathHeight(), BANK_MIN_DECK_HEIGHT);
                    deckHeight += fbm(x, z, 14.0, connection.id().hashCode() * 31L + 17, 2) * 0.12;
                    // 縁の帯は二段で下ろす。内側（core→BANK_WADE_WIDTH）はdeckから遡上高（腰までの浅瀬）へ、
                    // 外側（→BANK_EDGE_WIDTH）は浅瀬から深海床へ戻す。復帰に必要な浅瀬は水線を跨ぐ近傍だけで、
                    // 泳ぐ範囲は水面を泳げばよい——浅瀬を海際まで広げると環礁間の深水 invariant（VS-07）を壊す。
                    // noise cell は水平8ブロック解像度（NoiseSettings horizontal=2）なので斜面がcellより狭いと
                    // 補間で消える——各段はcell幅へ近い幅を持たせる（#575デバッグ確定）。
                    double profileTarget;
                    if (distance <= BANK_WADE_WIDTH) {
                        double descent = smoothstep(BANK_CORE_WIDTH, BANK_WADE_WIDTH, distance);
                        profileTarget = lerp(deckHeight, BANK_EDGE_WADE_HEIGHT, descent);
                    } else {
                        double outer = smoothstep(BANK_WADE_WIDTH, BANK_EDGE_WIDTH, distance);
                        profileTarget = lerp(BANK_EDGE_WADE_HEIGHT, BANK_OUTER_SEA_FLOOR, outer);
                    }
                    result = Math.max(result, profileTarget);
                    continue;
                }
                if ("swim_shallows".equals(connection.connectionType())) {
                    double influence = 1.0 - smoothstep(SWIM_SHALLOWS_CORE_WIDTH, SWIM_SHALLOWS_EDGE_WIDTH, sample.horizontalDistance());
                    if (influence <= 0.0) {
                        continue;
                    }
                    double shallowFloor = SWIM_SHALLOWS_FLOOR_HEIGHT
                            + fbm(x, z, 10.0, connection.id().hashCode() * 31L + 23, 2) * 0.1;
                    double raised = Math.max(result, shallowFloor);
                    result = lerp(result, raised, influence);
                }
            }
        }
        return result;
    }

    /** 浅瀬接続の影響度。地表材を明るい砂帯へ切り替え、水中でも経路を読めるようにする。 */
    public static double swimShallowsInfluence(int x, int z) {
        double best = 0.0;
        for (ReefLayoutDefinition layout : sliceLayouts()) {
            for (ReefConnection connection : layout.connections()) {
                if ("swim_shallows".equals(connection.connectionType())) {
                    best = Math.max(best, swimShallowsInfluence(connection, x, z));
                }
            }
        }
        return best;
    }

    private static double swimShallowsInfluence(ReefConnection connection, int x, int z) {
        ConnectionSample sample = sampleConnection(connection, x, z);
        if (sample == null) {
            return 0.0;
        }
        return 1.0 - smoothstep(SWIM_SHALLOWS_CORE_WIDTH, SWIM_SHALLOWS_EDGE_WIDTH, sample.horizontalDistance());
    }

    /** 土手・橋めいた接続の影響度。地表材を渡りの道筋へ切り替え、海の上で経路を読めるようにする。 */
    public static double bankedConnectionInfluence(int x, int z) {
        double best = 0.0;
        for (ReefLayoutDefinition layout : sliceLayouts()) {
            for (ReefConnection connection : layout.connections()) {
                if ("banked_bridge_flow".equals(connection.connectionType())) {
                    ConnectionSample sample = sampleConnection(connection, x, z);
                    if (sample != null) {
                        best = Math.max(best,
                                1.0 - smoothstep(BANK_CORE_WIDTH, BANK_EDGE_WIDTH, sample.horizontalDistance()));
                    }
                }
            }
        }
        return best;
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
        double shapedDistance = distance * (1.0 + edge);
        if ("moon_forest".equals(layout.terrain().shape())) {
            LayoutAnchor arena = layout.anchor("picking_hill");
            if (arena != null) {
                double arenaDistance = Math.hypot(x - arena.position().x(), z - arena.position().z());
                double bulge = 1.0 - smoothstep(40.0, 58.0, arenaDistance);
                shapedDistance *= lerp(1.0, 0.72, bulge);
            }
        }
        return shapedDistance;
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
        List<ReefLayoutDefinition> layouts = sliceLayouts();
        for (ReefLayoutDefinition layout : layouts) {
            double distance = normalizedIslandDistance(layout, x, z);
            if (distance < bestDistance) {
                best = layout;
                bestDistance = distance;
            }
        }
        if (bestDistance <= maxNormalizedDistance) {
            return best;
        }
        ReefLayoutDefinition bestFeatureLayout = null;
        double bestFeatureInfluence = 0.0;
        for (ReefLayoutDefinition layout : layouts) {
            double featureInfluence = terrainFeatureInfluence(layout, x, z);
            if (featureInfluence > bestFeatureInfluence) {
                bestFeatureLayout = layout;
                bestFeatureInfluence = featureInfluence;
            }
        }
        // path/ellipse featureは島体falloffの外へ細い張り出しを作れる。
        // その張り出しを無所属の海床として扱うと、layoutが指定したbiome/地表材へ乗らない。
        return bestFeatureInfluence > 0.08 ? bestFeatureLayout : null;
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
        double island = seaFloor + (interior - seaFloor) * falloff;
        return applyPostFalloffSkeleton(island, layout, x, z);
    }

    /**
     * 浜の村区画・林の入口・摘み取りの丘は島の裾野へ近く、海岸線の falloff だけでは
     * 歩行路・建物用地・アリーナ盤・外周壁の標高が圧縮される。場所系列として意味を持つ
     * 地形だけは島内へ入れた後で再度着座させる。
     */
    private static double applyPostFalloffSkeleton(double height, ReefLayoutDefinition layout, int x, int z) {
        double result = height;
        if ("drift_beach".equals(layout.terrain().shape())) {
            result = applyVillageDistrictSkeleton(result, layout, x, z);
            result = applyPathInfluence(result, layout, x, z, DRIFT_BEACH_VILLAGE_ROUTE, 3.0, 6.5, 1.0, 0.02, 404);
        } else if ("moon_forest".equals(layout.terrain().shape())) {
            result = applyMoonForestWalkingSpine(result, layout, x, z);
            result = applyPickingHillArena(result, layout, x, z);
        }
        return result;
    }

    /**
     * C2-01：新規章の地形を場所名分岐ではなく配置表のfeature列から作る。
     * 島体falloffの外側にも適用し、防波堤のような細い張り出しをデータだけで作れるようにする。
     * 既存Chapter 0/1の形状関数は残し、featureを持たないため結果へ影響しない。
     */
    private static double applyTerrainFeatures(double height, ReefLayoutDefinition layout, int x, int z) {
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

    private static double applyPathFeature(double height, ReefLayoutDefinition layout, TerrainFeature feature, int x, int z) {
        PathSample sample = sampleNavigationFeaturePath(layout, feature, x, z);
        if (sample == null) {
            return height;
        }
        double influence = 1.0 - smoothstep(feature.coreWidth(), feature.edgeWidth(), sample.horizontalDistance());
        if (influence <= 0.0) {
            return height;
        }
        double target = sample.pathHeight() + feature.heightOffset()
                + fbm(x, z, 17.0, saltFor(layout) + 701 + feature.route().hashCode(), 2) * feature.noise();
        return lerp(height, target, influence * feature.strength());
    }

    private static double applyEllipseFlatFeature(double height, ReefLayoutDefinition layout, TerrainFeature feature, int x, int z) {
        LayoutAnchor anchor = layout.anchor(feature.anchor());
        if (anchor == null) {
            return height;
        }
        double normalized = ellipseDistance(x, z, anchor.position(), feature.radiusX(), feature.radiusZ());
        double influence = 1.0 - smoothstep(0.42, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double target = anchor.position().y() + feature.heightOffset()
                + fbm(x, z, 8.0, saltFor(layout) + 721 + feature.anchor().hashCode(), 2) * feature.noise();
        return lerp(height, target, influence * feature.strength());
    }

    private static double applyEllipseRiseFeature(double height, ReefLayoutDefinition layout, TerrainFeature feature, int x, int z) {
        LayoutAnchor anchor = layout.anchor(feature.anchor());
        if (anchor == null) {
            return height;
        }
        double normalized = ellipseDistance(x, z, anchor.position(), feature.radiusX(), feature.radiusZ());
        double influence = 1.0 - smoothstep(0.34, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double crown = 1.0 - smoothstep(0.0, 0.88, normalized);
        double target = anchor.position().y() + feature.heightDelta() * crown
                + fbm(x, z, 9.0, saltFor(layout) + 741 + feature.anchor().hashCode(), 2) * feature.noise();
        return lerp(height, Math.max(height, target), influence * feature.strength());
    }

    private static double applyBasinFeature(double height, ReefLayoutDefinition layout, TerrainFeature feature, int x, int z) {
        LayoutAnchor anchor = layout.anchor(feature.anchor());
        if (anchor == null) {
            return height;
        }
        double normalized = ellipseDistance(x, z, anchor.position(), feature.radiusX(), feature.radiusZ());
        double influence = 1.0 - smoothstep(0.28, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double target = anchor.position().y() - feature.depth()
                + fbm(x, z, 10.0, saltFor(layout) + 761 + feature.anchor().hashCode(), 2) * feature.noise();
        return lerp(height, Math.min(height, target), influence * feature.strength());
    }

    /** biome/地表材の所属判定用の地形feature影響度。実地形と同じcore/edge/半径を使う。 */
    public static double terrainFeatureInfluence(ReefLayoutDefinition layout, int x, int z) {
        double best = 0.0;
        if (layout == null) {
            return 0.0;
        }
        for (TerrainFeature feature : layout.terrain().features()) {
            double influence = switch (feature.type()) {
                case "path" -> {
                    PathSample sample = sampleNavigationFeaturePath(layout, feature, x, z);
                    yield sample == null ? 0.0 : 1.0 - smoothstep(feature.coreWidth(), feature.edgeWidth(), sample.horizontalDistance());
                }
                case "ellipse_flat", "ellipse_rise", "basin" -> {
                    LayoutAnchor anchor = layout.anchor(feature.anchor());
                    if (anchor == null) {
                        yield 0.0;
                    }
                    double normalized = ellipseDistance(x, z, anchor.position(), feature.radiusX(), feature.radiusZ());
                    double inner = switch (feature.type()) {
                        case "ellipse_flat" -> 0.42;
                        case "ellipse_rise" -> 0.34;
                        default -> 0.28;
                    };
                    yield 1.0 - smoothstep(inner, 1.0, normalized);
                }
                default -> 0.0;
            };
            best = Math.max(best, influence);
        }
        return best;
    }

    /** 地表材判定用の地形path影響度。featureのcore/edge幅をそのまま使う。 */
    public static double terrainPathInfluence(ReefLayoutDefinition layout, int x, int z) {
        double best = 0.0;
        if (layout == null) {
            return 0.0;
        }
        for (TerrainFeature feature : layout.terrain().features()) {
            if (!"path".equals(feature.type())) {
                continue;
            }
            PathSample sample = sampleNavigationFeaturePath(layout, feature, x, z);
            if (sample != null) {
                best = Math.max(best, 1.0 - smoothstep(feature.coreWidth(), feature.edgeWidth(), sample.horizontalDistance()));
            }
        }
        return best;
    }

    private static PathSample sampleNavigationFeaturePath(ReefLayoutDefinition layout, TerrainFeature feature, int x, int z) {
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

    private static double interiorHeight(ReefLayoutDefinition layout, int x, int z, Radius radius) {
        TerrainParameters terrain = layout.terrain();
        double sigma = Math.max(24.0, Math.max(radius.x(), radius.z()) * 0.24);
        double denominator = 0.35;
        double weighted = 0.0;
        for (LayoutAnchor anchor : layout.anchors()) {
            // structure は狭い着席だけへ使い、島全体の重み付け基底は変えない。
            if ("detail".equals(anchor.kind()) || "vista".equals(anchor.kind()) || "structure".equals(anchor.kind())) {
                continue;
            }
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
        interior = applyMoonForestSkeleton(interior, layout, x, z);
        interior = applySmallIsletSkeleton(interior, layout, x, z);

        LayoutAnchor nearest = null;
        double nearestDistance = Double.MAX_VALUE;
        for (LayoutAnchor anchor : layout.anchors()) {
            if ("detail".equals(anchor.kind()) || "vista".equals(anchor.kind())) {
                continue;
            }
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
                    case "village_path", "village_center", "village_common_bin" -> 7.0;
                    case "village_archive_plot", "village_board_plot", "village_listening_plot",
                            "village_forge_plot", "village_naming_plot", "village_visitor_plot",
                            "village_farm_expansion_plot" -> 5.0;
                    default -> 24.0;
                };
            } else if ("moon_forest".equals(layout.terrain().shape())) {
                anchorBlendEnd = switch (nearest.name()) {
                    case "letter_path_entrance" -> 9.0;
                    case "approach_path" -> 7.0;
                    case "unwritten_orchard" -> 11.0;
                    case "moon_view_hut" -> 7.0;
                    case "moon_reading_hill" -> 7.0;
                    case "picking_hill" -> 5.0;
                    case "twice_discarded_storage", "predecessor_camp" -> 6.0;
                    default -> 12.0;
                };
            } else if ("small_islet".equals(layout.terrain().shape())) {
                anchorBlendEnd = switch (nearest.name()) {
                    case "islet_shallow_landing", "moonlit_trial_hollow" -> 7.0;
                    case "moonlit_shrine" -> 5.0;
                    default -> 10.0;
                };
            }
            double anchorBlendStart = Math.min(7.0, anchorBlendEnd * 0.45);
            double anchorWeight = 1.0 - smoothstep(anchorBlendStart, anchorBlendEnd, nearestDistance);
            // 海岸線側アンカーは肌ノイズの負側で海面へ沈みやすい。0.45 は
            // 骨格を変えない範囲の座席マージンで、着水点を1ブロック陸側へ保つ。
            interior = lerp(interior, nearest.position().y() + 0.45, anchorWeight);
        }
        double result = applyDriftBeachWalkingSpine(interior, layout, x, z);
        return applyMoonForestWalkingSpine(result, layout, x, z);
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
        result = applyVillageDistrictSkeleton(result, layout, x, z);
        return result;
    }

    /**
     * VS-10：村は浜の奥にある地続きの拠点区画。建物そのものは建てず、
     * 中央広場・将来の中核棟の平坦な建物用地・それらへ収束する歩行面だけを地形で作る。
     */
    private static double applyVillageDistrictSkeleton(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor center = layout.anchor("village_center");
        if (center == null) {
            return height;
        }
        double result = height;
        for (String plotName : DRIFT_BEACH_VILLAGE_PLOTS) {
            LayoutAnchor plot = layout.anchor(plotName);
            if (plot == null) {
                continue;
            }
            boolean expansion = "village_farm_expansion_plot".equals(plotName);
            double normalized = ellipseDistance(x, z, plot.position(), expansion ? 10.0 : 8.0, expansion ? 8.0 : 6.5);
            double influence = 1.0 - smoothstep(0.55, 1.0, normalized);
            if (influence > 0.0) {
                double target = plot.position().y() + 0.45 + fbm(x, z, 8.0, saltFor(layout) + 610 + plotName.hashCode(), 2) * 0.02;
                result = lerp(result, target, influence);
            }
        }

        double plazaNormalized = ellipseDistance(x, z, center.position(), 13.0, 11.0);
        double plazaInfluence = 1.0 - smoothstep(0.36, 1.0, plazaNormalized);
        if (plazaInfluence > 0.0) {
            double target = center.position().y() + 0.45 + fbm(x, z, 7.0, saltFor(layout) + 621, 2) * 0.02;
            result = lerp(result, target, plazaInfluence * 0.84);
        }

        for (int laneIndex = 0; laneIndex < DRIFT_BEACH_VILLAGE_LANES.size(); laneIndex++) {
            result = applyPathInfluence(result, layout, x, z, DRIFT_BEACH_VILLAGE_LANES.get(laneIndex),
                    1.8, 5.0, 0.66, 0.04, 631 + laneIndex);
        }
        return result;
    }

    /**
     * VS-09：月の林の場所系列を地形だけで作る。
     * 木・小屋・物置・月光の根は後続チケットの構造物/装飾なので置かず、
     * 径・果樹園の平場・丘・アリーナ盤・外周壁だけを配置表から決定論的に作る。
     */
    private static double applyMoonForestSkeleton(double interior, ReefLayoutDefinition layout, int x, int z) {
        if (!"moon_forest".equals(layout.terrain().shape())) {
            return interior;
        }
        double result = interior;
        result = applyPathInfluence(result, layout, x, z, MOON_FOREST_CRITICAL_ROUTE, 4.2, 14.0, 0.7, 0.12, 501);
        result = applyLetterEntranceClearing(result, layout, x, z);
        result = applyUnwrittenOrchardFloor(result, layout, x, z);
        result = applyMoonViewHutShelf(result, layout, x, z);
        result = applyMoonReadingHill(result, layout, x, z);
        result = applyMoonForestBranchShelves(result, layout, x, z);
        return result;
    }

    private static double applyLetterEntranceClearing(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor entrance = layout.anchor("letter_path_entrance");
        if (entrance == null) {
            return height;
        }
        double normalized = ellipseDistance(x, z, entrance.position(), 14.0, 12.0);
        double influence = 1.0 - smoothstep(0.32, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double target = entrance.position().y() + fbm(x, z, 7.0, saltFor(layout) + 511, 2) * 0.12;
        return lerp(height, target, influence * 0.72);
    }

    private static double applyUnwrittenOrchardFloor(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor orchard = layout.anchor("unwritten_orchard");
        if (orchard == null) {
            return height;
        }
        double normalized = ellipseDistance(x, z, orchard.position(), 27.0, 21.0);
        double influence = 1.0 - smoothstep(0.42, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double target = orchard.position().y() + fbm(x, z, 11.0, saltFor(layout) + 521, 2) * 0.14;
        return lerp(height, target, influence * 0.62);
    }

    private static double applyMoonViewHutShelf(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor hut = layout.anchor("moon_view_hut");
        if (hut == null) {
            return height;
        }
        double normalized = ellipseDistance(x, z, hut.position(), 11.0, 10.0);
        double influence = 1.0 - smoothstep(0.26, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double target = hut.position().y() + fbm(x, z, 5.0, saltFor(layout) + 531, 2) * 0.1;
        return lerp(height, target, influence * 0.78);
    }

    private static double applyMoonReadingHill(double height, ReefLayoutDefinition layout, int x, int z) {
        LayoutAnchor hill = layout.anchor("moon_reading_hill");
        if (hill == null) {
            return height;
        }
        double normalized = ellipseDistance(x, z, hill.position(), 19.0, 17.0);
        double influence = 1.0 - smoothstep(0.36, 1.0, normalized);
        if (influence <= 0.0) {
            return height;
        }
        double crown = 1.0 - smoothstep(0.0, 0.86, normalized);
        double baseHeight = layout.terrain().baseHeight() + 1.0;
        double target = baseHeight + (hill.position().y() + 0.35 - baseHeight) * crown;
        target += fbm(x, z, 8.0, saltFor(layout) + 541, 2) * 0.18;
        return lerp(height, Math.max(height, target), influence * 0.86);
    }

    private static double applyPickingHillArena(double height, ReefLayoutDefinition layout, int x, int z) {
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
        double floorY = arena.position().y() + fbm(x, z, 13.0, saltFor(layout) + 551, 2) * 0.08;
        double floorInfluence = 1.0 - smoothstep(31.0, 33.5, radius);
        if (floorInfluence > 0.0) {
            result = lerp(result, floorY, floorInfluence);
        }

        if (entranceHill == null) {
            return result;
        }
        double entranceAngle = Math.atan2(
                entranceHill.position().z() - arena.position().z(),
                entranceHill.position().x() - arena.position().x());
        double angleDifference = Math.abs(wrapAngle(Math.atan2(dz, dx) - entranceAngle));
        double entranceOpen = 1.0 - smoothstep(Math.toRadians(9.0), Math.toRadians(20.0), angleDifference);
        double ring = smoothstep(31.5, 34.5, radius) * (1.0 - smoothstep(39.0, 42.0, radius));
        double wallInfluence = ring * (1.0 - entranceOpen);
        if (wallInfluence > 0.0) {
            double wallHeight = 3.15 + fbm(x, z, 6.5, saltFor(layout) + 561, 2) * 0.45;
            double target = arena.position().y() + wallHeight;
            result = lerp(result, Math.max(result, target), Math.min(1.0, wallInfluence * 1.15));
        }

        return result;
    }

    private static double applyMoonForestBranchShelves(double height, ReefLayoutDefinition layout, int x, int z) {
        double result = height;
        LayoutAnchor storage = layout.anchor("twice_discarded_storage");
        if (storage != null) {
            double normalized = ellipseDistance(x, z, storage.position(), 8.0, 7.0);
            double influence = 1.0 - smoothstep(0.24, 1.0, normalized);
            if (influence > 0.0) {
                double target = storage.position().y() + fbm(x, z, 4.5, saltFor(layout) + 571, 2) * 0.08;
                result = lerp(result, target, influence * 0.78);
            }
        }
        LayoutAnchor camp = layout.anchor("predecessor_camp");
        if (camp != null) {
            double normalized = ellipseDistance(x, z, camp.position(), 9.0, 8.0);
            double influence = 1.0 - smoothstep(0.24, 1.0, normalized);
            if (influence > 0.0) {
                double target = camp.position().y() + fbm(x, z, 4.5, saltFor(layout) + 581, 2) * 0.1;
                result = lerp(result, target, influence * 0.76);
            }
        }
        return result;
    }

    /** VS-09：月下の小島は浅瀬に沈む島でなく、北西の着岸棚と小試練の窪みを持つ独立した小環礁にする。 */
    private static double applySmallIsletSkeleton(double interior, ReefLayoutDefinition layout, int x, int z) {
        if (!"small_islet".equals(layout.terrain().shape())) {
            return interior;
        }
        double result = interior;
        LayoutAnchor landing = layout.anchor("islet_shallow_landing");
        if (landing != null) {
            double normalized = ellipseDistance(x, z, landing.position(), 10.0, 8.0);
            double influence = 1.0 - smoothstep(0.28, 1.0, normalized);
            if (influence > 0.0) {
                double target = landing.position().y() + fbm(x, z, 4.5, saltFor(layout) + 591, 2) * 0.1;
                result = lerp(result, Math.max(result, target), influence * 0.82);
            }
        }
        LayoutAnchor hollow = layout.anchor("moonlit_trial_hollow");
        if (hollow != null) {
            double normalized = ellipseDistance(x, z, hollow.position(), 13.0, 11.0);
            double depression = 1.0 - smoothstep(0.12, 0.5, normalized);
            if (depression > 0.0) {
                double bottom = hollow.position().y() - 0.55
                        + fbm(x, z, 4.5, saltFor(layout) + 601, 2) * 0.08;
                result = lerp(result, bottom, depression * 0.75);
            }
            double rim = smoothstep(0.45, 0.65, normalized) * (1.0 - smoothstep(0.9, 1.05, normalized));
            if (rim > 0.0) {
                double rimTarget = hollow.position().y() + 1.8
                        + fbm(x, z, 4.5, saltFor(layout) + 611, 2) * 0.2;
                result = lerp(result, Math.max(result, rimTarget), rim * 0.85);
            }
        }
        return result;
    }

    private static double applyMoonForestWalkingSpine(double height, ReefLayoutDefinition layout, int x, int z) {
        if (!"moon_forest".equals(layout.terrain().shape())) {
            return height;
        }
        double result = applyPathInfluence(height, layout, x, z, MOON_FOREST_CRITICAL_ROUTE, 3.5, 8.0, 1.0, 0.02, 503);
        result = applyPathInfluence(result, layout, x, z, MOON_FOREST_SHORTCUT_ROUTE, 2.2, 5.8, 0.92, 0.04, 505);
        return applyPathInfluence(result, layout, x, z, MOON_FOREST_DETOUR_ROUTE, 2.0, 5.2, 0.86, 0.06, 507);
    }

    /** S2-11：月の林の地表材判定。1=近道の根張り、2=寄り道の薄い砂利帯、3=主径の固めた土。 */
    public static int moonForestBranchSurfaceKind(ReefLayoutDefinition layout, int x, int z) {
        if (layout == null || !"moon_forest".equals(layout.terrain().surface().profile())) {
            return 0;
        }
        PathSample shortcut = sampleAnchorPath(layout, MOON_FOREST_SHORTCUT_ROUTE, x, z);
        if (shortcut != null && shortcut.horizontalDistance() <= 2.25) {
            return 1;
        }
        PathSample detour = sampleAnchorPath(layout, MOON_FOREST_DETOUR_ROUTE, x, z);
        if (detour != null && detour.horizontalDistance() <= 2.0) {
            return 2;
        }
        PathSample critical = sampleAnchorPath(layout, MOON_FOREST_CRITICAL_ROUTE, x, z);
        if (critical != null && critical.horizontalDistance() <= 2.75) {
            return 3;
        }
        return 0;
    }

    private static double applyDriftBeachWalkingSpine(double height, ReefLayoutDefinition layout, int x, int z) {
        if (!"drift_beach".equals(layout.terrain().shape())) {
            return height;
        }
        double result = height;
        result = applyPathInfluence(result, layout, x, z, DRIFT_BEACH_CRITICAL_ROUTE, 3.0, 8.0, 1.0, 0.02, 403);
        result = applyPathInfluence(result, layout, x, z, DRIFT_BEACH_VILLAGE_ROUTE, 3.0, 6.5, 1.0, 0.02, 404);
        return result;
    }

    /**
     * VS-10 の地表材判定。0=浜の既存地表、1=村区画の草地、2=歩行面/広場の固めた土。
     * 道は村区画の外側へ続く入口路も含め、浜の奥へ向かう一次導線として判定する。
     */
    public static int driftBeachVillageSurfaceKind(ReefLayoutDefinition layout, int x, int z) {
        if (layout == null || !"drift_beach".equals(layout.terrain().surface().profile())) {
            return 0;
        }
        double bestPathDistance = Double.MAX_VALUE;
        PathSample main = sampleAnchorPath(layout, DRIFT_BEACH_VILLAGE_ROUTE, x, z);
        if (main != null) {
            bestPathDistance = main.horizontalDistance();
        }
        for (List<String> lane : DRIFT_BEACH_VILLAGE_LANES) {
            PathSample sample = sampleAnchorPath(layout, lane, x, z);
            if (sample != null) {
                bestPathDistance = Math.min(bestPathDistance, sample.horizontalDistance());
            }
        }
        LayoutAnchor center = layout.anchor("village_center");
        if (center != null && ellipseDistance(x, z, center.position(), 10.0, 9.0) <= 0.78) {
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
        double crown = 1.0 - smoothstep(0.0, 0.95, normalized);
        double target = heap.position().y() - 2.0 + crown * 7.5 + fbm(x, z, 13.0, saltFor(layout) + 431, 3) * 0.45;
        return lerp(height, Math.max(height, target), influence * 0.92);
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

    private static double wrapAngle(double angle) {
        while (angle > Math.PI) {
            angle -= Math.PI * 2.0;
        }
        while (angle < -Math.PI) {
            angle += Math.PI * 2.0;
        }
        return angle;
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
