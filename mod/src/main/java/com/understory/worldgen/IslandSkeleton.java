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
    static final double SEA_FLOOR_BASE = 52.0;
    static final double SEA_DEPTH = 46.0;
    static final double STAGNATION_DEPTH = 41.0;
    static final double SHALLOWS_DEPTH = 58.0;
    static final double BANK_CORE_WIDTH = 4.5;
    static final double BANK_EDGE_WIDTH = 15.0;
    static final double BANK_MIN_DECK_HEIGHT = 64.8;
    /** 土手の縁の帯が下ろされる遡上高。深い海底へ直接補間すると水線部が壁になり落水から復帰できない（#575実機検証）。 */
    static final double BANK_EDGE_WADE_HEIGHT = 61.75;
    /** 浅瀬帯の外側半幅。ここから深海床へ戻すことで、環礁間の深水を土手の近傍へ残しすぎない幅に抑える。 */
    static final double BANK_WADE_WIDTH = 10.5;
    /** 縁の帯の外端で戻す深海床の高さ。 */
    static final double BANK_OUTER_SEA_FLOOR = 52.5;
    static final double SWIM_SHALLOWS_CORE_WIDTH = 10.0;
    static final double SWIM_SHALLOWS_EDGE_WIDTH = 14.0;
    static final double SWIM_SHALLOWS_FLOOR_HEIGHT = 61.75;
    static final List<String> DRIFT_BEACH_CRITICAL_ROUTE = List.of(
            "landing_point",
            "nomi_seat_rock",
            "tidepool_scatter",
            "communal_heap",
            "predecessor_shore",
            "stagnant_hollow",
            "scenic_cape");
    static final List<String> DRIFT_BEACH_VILLAGE_ROUTE = List.of(
            "communal_heap",
            "village_path",
            "village_center");
    static final List<String> DRIFT_BEACH_VILLAGE_PLOTS = List.of(
            "village_archive_plot",
            "village_board_plot",
            "village_listening_plot",
            "village_forge_plot",
            "village_naming_plot",
            "village_visitor_plot",
            "village_farm_expansion_plot");
    static final List<List<String>> DRIFT_BEACH_VILLAGE_LANES = List.of(
            List.of("village_center", "village_archive_plot"),
            List.of("village_center", "village_board_plot"),
            List.of("village_center", "village_listening_plot"),
            List.of("village_center", "village_forge_plot"),
            List.of("village_center", "village_naming_plot"),
            List.of("village_center", "village_visitor_plot"));
    static final List<String> MOON_FOREST_CRITICAL_ROUTE = List.of(
            "letter_path_entrance",
            "approach_path",
            "main_turn_before_orchard",
            "unwritten_orchard",
            "main_turn_before_hut",
            "moon_view_hut",
            "main_turn_before_reading",
            "moon_reading_hill",
            "picking_hill");
    static final List<String> MOON_FOREST_SHORTCUT_ROUTE = List.of(
            "unwritten_orchard",
            "shortcut_mouth",
            "shortcut_mid1",
            "shortcut_mid2",
            "shortcut_exit",
            "moon_reading_hill");
    static final List<String> MOON_FOREST_DETOUR_ROUTE = List.of(
            "moon_view_hut",
            "detour_mouth",
            "detour_bend",
            "predecessor_camp",
            "detour_return",
            "moon_reading_hill");
    static volatile Map<ResourceLocation, ReefLayoutDefinition> cachedLayoutSource;
    static volatile List<ReefLayoutDefinition> cachedSliceLayouts = List.of();
    static volatile List<ReefLayoutDefinition> heightCacheVersion = List.of();
    static volatile Object heightNavigationCacheVersion;
    static final ConcurrentHashMap<Long, Double> HEIGHT_CACHE = new ConcurrentHashMap<>();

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

    static double uncachedHeightAt(int x, int z, List<ReefLayoutDefinition> layouts) {
        double seaFloor = seaFloorAt(x, z, layouts);
        double height = seaFloor;
        for (ReefLayoutDefinition layout : layouts) {
            height = Math.max(height, islandHeight(layout, x, z, seaFloor));
        }
        height = carveInterstitialSpaces(height, x, z, layouts);
        for (ReefLayoutDefinition layout : layouts) {
            height = IslandTerrainFeatures.applyTerrainFeatures(height, layout, x, z);
        }
        return applyReefConnections(height, x, z, layouts);
    }

    /**
     * VS-13：配置表の banked_bridge_flow を、海を泳がず越えられる細い土手として
     * 骨格へ重ねる。海域/淀みの掘り込みより後に適用し、接続だけは連続して海面より上へ残す。
     */
    static double applyReefConnections(double height, int x, int z, List<ReefLayoutDefinition> layouts) {
        double result = height;
        for (ReefLayoutDefinition layout : layouts) {
            for (ReefConnection connection : layout.connections()) {
                ConnectionSample sample = sampleConnection(connection, x, z);
                if (sample == null) {
                    continue;
                }
                if ("banked_bridge_flow".equals(connection.connectionType())) {
                    double distance = sample.horizontalDistance();
                    double influence = 1.0 - IslandNoiseMath.smoothstep(BANK_CORE_WIDTH, BANK_EDGE_WIDTH, distance);
                    if (influence <= 0.0) {
                        continue;
                    }
                    double deckHeight = Math.max(sample.pathHeight(), BANK_MIN_DECK_HEIGHT);
                    deckHeight += IslandNoiseMath.fbm(x, z, 14.0, connection.id().hashCode() * 31L + 17, 2) * 0.12;
                    // 縁の帯は二段で下ろす。内側（core→BANK_WADE_WIDTH）はdeckから遡上高（腰までの浅瀬）へ、
                    // 外側（→BANK_EDGE_WIDTH）は浅瀬から深海床へ戻す。復帰に必要な浅瀬は水線を跨ぐ近傍だけで、
                    // 泳ぐ範囲は水面を泳げばよい——浅瀬を海際まで広げると環礁間の深水 invariant（VS-07）を壊す。
                    // noise cell は水平8ブロック解像度（NoiseSettings horizontal=2）なので斜面がcellより狭いと
                    // 補間で消える——各段はcell幅へ近い幅を持たせる（#575デバッグ確定）。
                    double profileTarget;
                    if (distance <= BANK_WADE_WIDTH) {
                        double descent = IslandNoiseMath.smoothstep(BANK_CORE_WIDTH, BANK_WADE_WIDTH, distance);
                        profileTarget = IslandNoiseMath.lerp(deckHeight, BANK_EDGE_WADE_HEIGHT, descent);
                    } else {
                        double outer = IslandNoiseMath.smoothstep(BANK_WADE_WIDTH, BANK_EDGE_WIDTH, distance);
                        profileTarget = IslandNoiseMath.lerp(BANK_EDGE_WADE_HEIGHT, BANK_OUTER_SEA_FLOOR, outer);
                    }
                    result = Math.max(result, profileTarget);
                    continue;
                }
                if ("swim_shallows".equals(connection.connectionType())) {
                    double influence = 1.0 - IslandNoiseMath.smoothstep(SWIM_SHALLOWS_CORE_WIDTH, SWIM_SHALLOWS_EDGE_WIDTH, sample.horizontalDistance());
                    if (influence <= 0.0) {
                        continue;
                    }
                    double shallowFloor = SWIM_SHALLOWS_FLOOR_HEIGHT
                            + IslandNoiseMath.fbm(x, z, 10.0, connection.id().hashCode() * 31L + 23, 2) * 0.1;
                    double raised = Math.max(result, shallowFloor);
                    result = IslandNoiseMath.lerp(result, raised, influence);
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

    static double swimShallowsInfluence(ReefConnection connection, int x, int z) {
        ConnectionSample sample = sampleConnection(connection, x, z);
        if (sample == null) {
            return 0.0;
        }
        return 1.0 - IslandNoiseMath.smoothstep(SWIM_SHALLOWS_CORE_WIDTH, SWIM_SHALLOWS_EDGE_WIDTH, sample.horizontalDistance());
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
                                1.0 - IslandNoiseMath.smoothstep(BANK_CORE_WIDTH, BANK_EDGE_WIDTH, sample.horizontalDistance()));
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

    static ConnectionSample sampleConnection(ReefConnection connection, int x, int z) {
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

    static SegmentSample sampleSegment(Position a, Position b, int x, int z) {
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
        return new SegmentSample(Math.hypot(x - px, z - pz), IslandNoiseMath.lerp(a.y(), b.y(), t));
    }

    record SegmentSample(double distance, double height) {
    }

    private record ConnectionSample(double horizontalDistance, double pathHeight) {
    }

    /** 骨格上で島として扱う正規化距離。1以下が海岸線内の目安。 */
    public static double normalizedIslandDistance(ReefLayoutDefinition layout, int x, int z) {
        Radius radius = radius(layout);
        double dx = (x - layout.center().x()) / radius.x();
        double dz = (z - layout.center().z()) / radius.z();
        double distance = Math.sqrt(dx * dx + dz * dz);
        double edge = IslandNoiseMath.fbm(x, z, 61.0, IslandNoiseMath.saltFor(layout) + 11, 2) * layout.terrain().edgeNoise();
        double shapedDistance = distance * (1.0 + edge);
        if ("moon_forest".equals(layout.terrain().shape())) {
            LayoutAnchor arena = layout.anchor("picking_hill");
            if (arena != null) {
                double arenaDistance = Math.hypot(x - arena.position().x(), z - arena.position().z());
                double bulge = 1.0 - IslandNoiseMath.smoothstep(40.0, 58.0, arenaDistance);
                shapedDistance *= IslandNoiseMath.lerp(1.0, 0.72, bulge);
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
            double featureInfluence = IslandTerrainFeatures.terrainFeatureInfluence(layout, x, z);
            if (featureInfluence > bestFeatureInfluence) {
                bestFeatureLayout = layout;
                bestFeatureInfluence = featureInfluence;
            }
        }
        // path/ellipse featureは島体falloffの外へ細い張り出しを作れる。
        // その張り出しを無所属の海床として扱うと、layoutが指定したbiome/地表材へ乗らない。
        return bestFeatureInfluence > 0.08 ? bestFeatureLayout : null;
    }

    static double islandHeight(ReefLayoutDefinition layout, int x, int z, double seaFloor) {
        double distance = normalizedIslandDistance(layout, x, z);
        if (distance >= 1.04) {
            return Double.NEGATIVE_INFINITY;
        }
        Radius radius = radius(layout);
        TerrainParameters terrain = layout.terrain();
        double shoreFraction = Math.min(0.4, terrain.shoreWidth() / Math.sqrt(radius.x() * radius.z()));
        double shoreStart = Math.max(0.48, 1.0 - shoreFraction);
        double falloff = 1.0 - IslandNoiseMath.smoothstep(shoreStart, 1.02, distance);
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
    static double applyPostFalloffSkeleton(double height, ReefLayoutDefinition layout, int x, int z) {
        double result = height;
        if ("drift_beach".equals(layout.terrain().shape())) {
            result = DriftBeachSkeleton.applyVillageDistrictSkeleton(result, layout, x, z);
            result = IslandTerrainFeatures.applyPathInfluence(result, layout, x, z, DRIFT_BEACH_VILLAGE_ROUTE, 3.0, 6.5, 1.0, 0.02, 404);
        } else if ("moon_forest".equals(layout.terrain().shape())) {
            result = MoonForestSkeleton.applyMoonForestWalkingSpine(result, layout, x, z);
            result = MoonForestSkeleton.applyPickingHillArena(result, layout, x, z);
        }
        return result;
    }

    /**
     * C2-01：新規章の地形を場所名分岐ではなく配置表のfeature列から作る。
     * 島体falloffの外側にも適用し、防波堤のような細い張り出しをデータだけで作れるようにする。
     * 既存Chapter 0/1の形状関数は残し、featureを持たないため結果へ影響しない。
     */





    /** biome/地表材の所属判定用の地形feature影響度。実地形と同じcore/edge/半径を使う。 */

    /** 地表材判定用の地形path影響度。featureのcore/edge幅をそのまま使う。 */


    static double interiorHeight(ReefLayoutDefinition layout, int x, int z, Radius radius) {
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
        double baseNoise = IslandNoiseMath.fbm(x, z, 48.0, IslandNoiseMath.saltFor(layout) + 23, 3) * undulation;
        double interior = terrain.baseHeight() + (weighted / denominator) * terrain.relief() + baseNoise;
        interior = DriftBeachSkeleton.applyDriftBeachSkeleton(interior, layout, x, z);
        interior = MoonForestSkeleton.applyMoonForestSkeleton(interior, layout, x, z);
        interior = MoonForestSkeleton.applySmallIsletSkeleton(interior, layout, x, z);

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
            double anchorWeight = 1.0 - IslandNoiseMath.smoothstep(anchorBlendStart, anchorBlendEnd, nearestDistance);
            // 海岸線側アンカーは肌ノイズの負側で海面へ沈みやすい。0.45 は
            // 骨格を変えない範囲の座席マージンで、着水点を1ブロック陸側へ保つ。
            interior = IslandNoiseMath.lerp(interior, nearest.position().y() + 0.45, anchorWeight);
        }
        double result = DriftBeachSkeleton.applyDriftBeachWalkingSpine(interior, layout, x, z);
        return MoonForestSkeleton.applyMoonForestWalkingSpine(result, layout, x, z);
    }

    /**
     * VS-08：漂着浜だけに場所系列の地形シグネチャを重ねる。
     * 汎用の島体は保持し、主軸の歩行脊・座り岩の岩根・潮溜まり・堆積丘・磯・窪地・岬を
     * 配置表のアンカーから決定論的に作る。装飾や構造物はここに置かない。
     */

    /**
     * VS-10：村は浜の奥にある地続きの拠点区画。建物そのものは建てず、
     * 中央広場・将来の中核棟の平坦な建物用地・それらへ収束する歩行面だけを地形で作る。
     */

    /**
     * VS-09：月の林の場所系列を地形だけで作る。
     * 木・小屋・物置・月光の根は後続チケットの構造物/装飾なので置かず、
     * 径・果樹園の平場・丘・アリーナ盤・外周壁だけを配置表から決定論的に作る。
     */







    /** VS-09：月下の小島は浅瀬に沈む島でなく、北西の着岸棚と小試練の窪みを持つ独立した小環礁にする。 */


    /** S2-11：月の林の地表材判定。1=近道の根張り、2=寄り道の薄い砂利帯、3=主径の固めた土。 */


    /**
     * VS-10 の地表材判定。0=浜の既存地表、1=村区画の草地、2=歩行面/広場の固めた土。
     * 道は村区画の外側へ続く入口路も含め、浜の奥へ向かう一次導線として判定する。
     */



    record PathSample(double horizontalDistance, double pathHeight) {
    }










    static double carveInterstitialSpaces(double height, int x, int z, List<ReefLayoutDefinition> layouts) {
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
                double influence = 1.0 - IslandNoiseMath.smoothstep(0.65, 1.0, distance);
                if (influence > 0.0) {
                    result = IslandNoiseMath.lerp(result, Math.min(result, target), influence);
                }
            }
        }
        return result;
    }

    static double seaFloorAt(int x, int z, List<ReefLayoutDefinition> layouts) {
        double floor = SEA_FLOOR_BASE + IslandNoiseMath.fbm(x, z, 73.0, 991, 2) * 1.2;
        for (ReefLayoutDefinition layout : layouts) {
            for (InterstitialSpace space : layout.spaces()) {
                double distance = Math.hypot(x - space.center().x(), z - space.center().z()) / space.radius();
                double influence = 1.0 - IslandNoiseMath.smoothstep(0.55, 1.0, distance);
                if (influence <= 0.0) {
                    continue;
                }
                floor = switch (space.spaceType()) {
                    case "sea" -> IslandNoiseMath.lerp(floor, SEA_DEPTH, influence);
                    case "stagnant", "stagnation", "stagnant_hollow" -> IslandNoiseMath.lerp(floor, STAGNATION_DEPTH, influence);
                    case "shallows" -> IslandNoiseMath.lerp(floor, SHALLOWS_DEPTH, influence);
                    default -> floor;
                };
            }
        }
        return floor;
    }

    static Radius radius(ReefLayoutDefinition layout) {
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

    // ===== 公開APIのfacade——責務分割後も呼び出し側はこのクラスへ向けたままにする =====
    public static double terrainFeatureInfluence(ReefLayoutDefinition layout, int x, int z) {
        return IslandTerrainFeatures.terrainFeatureInfluence(layout, x, z);
    }

    public static double terrainPathInfluence(ReefLayoutDefinition layout, int x, int z) {
        return IslandTerrainFeatures.terrainPathInfluence(layout, x, z);
    }

    public static int moonForestBranchSurfaceKind(ReefLayoutDefinition layout, int x, int z) {
        return MoonForestSkeleton.moonForestBranchSurfaceKind(layout, x, z);
    }

    public static int driftBeachVillageSurfaceKind(ReefLayoutDefinition layout, int x, int z) {
        return DriftBeachSkeleton.driftBeachVillageSurfaceKind(layout, x, z);
    }
}
