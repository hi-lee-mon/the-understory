package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.network.DistantSilhouetteSyncPayload;
import com.understory.worldgen.DistantSilhouetteSyncService;
import com.understory.worldgen.IslandSkeleton;
import com.understory.worldgen.ReefSurfaceRuleSource;
import com.understory.worldgen.UnderstoryLevelStems;
import com.understory.worldgen.UnderstoryNoiseSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.Set;

/**
 * VS-08 自動検証——漂着浜の場所系列骨格、必走路、堆積遮蔽、窪地、岬と村方向を確認する。
 * 実行：-Dunderstory.vs08verify=true
 */
public final class Vs08BeachSkeletonVerification {
    private static final ResourceLocation DRIFT_BEACH = id("drift_beach");
    private static final List<String> CRITICAL_ROUTE = List.of(
            "landing_point",
            "nomi_seat_rock",
            "tidepool_scatter",
            "communal_heap",
            "predecessor_shore",
            "stagnant_hollow",
            "scenic_cape");
    private static final List<String> VILLAGE_ROUTE = List.of(
            "communal_heap",
            "village_path",
            "village_center");

    private Vs08BeachSkeletonVerification() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, path);
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs08verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        server.tell(new TickTask(server.getTickCount() + 1, () -> start(server)));
    }

    private static void start(MinecraftServer server) {
        VerificationState state = new VerificationState(server);
        state.prepare();
        schedule(server, 1, state::requestNextChunk);
    }

    private static void schedule(MinecraftServer server, int delay, Runnable runnable) {
        server.tell(new TickTask(server.getTickCount() + delay, runnable));
    }

    private static final class VerificationState {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final Checker check = new Checker();
        private final Queue<ChunkPos> chunks = new ArrayDeque<>();
        private final Set<Long> chunkKeys = new HashSet<>();
        private final List<PathPoint> routePoints = new ArrayList<>();
        private final List<PathPoint> villageRoutePoints = new ArrayList<>();

        private VerificationState(MinecraftServer server) {
            this.server = server;
            this.level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        }

        private void prepare() {
            ReefLayoutDefinition beach = beach();
            if (beach == null) {
                return;
            }
            buildRoutePoints(beach, CRITICAL_ROUTE, routePoints);
            buildRoutePoints(beach, VILLAGE_ROUTE, villageRoutePoints);
            for (PathPoint point : routePoints) {
                addChunkNear(point.x(), point.z());
            }
            for (PathPoint point : villageRoutePoints) {
                addChunkNear(point.x(), point.z());
            }
            LayoutAnchor rock = beach.anchor("nomi_seat_rock");
            if (rock != null) {
                for (int dx = -30; dx <= 30; dx += 6) {
                    addChunkNear(rock.position().x() + dx, rock.position().z());
                }
            }
            LayoutAnchor heap = beach.anchor("communal_heap");
            if (heap != null) {
                for (int dx = -30; dx <= 30; dx += 6) {
                    addChunkNear(heap.position().x() + dx, heap.position().z());
                }
                for (int dz = -18; dz <= 18; dz += 6) {
                    addChunkNear(heap.position().x(), heap.position().z() + dz);
                }
            }
            for (String name : List.of("rocky_shadow", "cape_foot_rune_fragment", "village_path", "village_center")) {
                LayoutAnchor anchor = beach.anchor(name);
                if (anchor != null) {
                    addChunkNear(anchor.position().x(), anchor.position().z());
                }
            }
        }

        private void addChunkNear(double x, double z) {
            for (double dx : new double[]{-2.0, 2.0}) {
                for (double dz : new double[]{-2.0, 2.0}) {
                    int cx = (int) Math.floor(x + dx) >> 4;
                    int cz = (int) Math.floor(z + dz) >> 4;
                    long key = ((long) cx << 32) | (cz & 0xffffffffL);
                    if (chunkKeys.add(key)) {
                        chunks.add(new ChunkPos(cx, cz));
                    }
                }
            }
        }

        private void requestNextChunk() {
            ChunkPos pos = chunks.poll();
            if (pos == null) {
                schedule(server, 1, this::verify);
                return;
            }
            try {
                level.getChunkSource().getChunkFuture(pos.x, pos.z, ChunkStatus.FULL, true)
                        .whenComplete((result, error) -> server.execute(() -> {
                            if (error != null || result == null || !result.isSuccess()) {
                                check.expect(false, "場所系列検証チャンクを生成できる");
                            }
                            schedule(server, 1, this::requestNextChunk);
                        }));
            } catch (Exception e) {
                check.expect(false, "場所系列検証チャンクの生成要求が例外なく行える");
                schedule(server, 1, this::requestNextChunk);
            }
        }

        private void verify() {
            check.expect(level != null, "国次元が VS-08 検証用に登録される");
            ReefLayoutDefinition beach = beach();
            check.expect(beach != null, "漂着浜の slice_layout を配置表から読める");
            if (beach == null) {
                finish();
                return;
            }
            verifyLayout(beach);
            verifyAnchorSeating(beach);
            verifyCriticalRoute(beach);
            verifyTidepoolShallows(beach);
            verifySeatRockPass(beach);
            verifyHeapAndOcclusion(beach);
            verifyHollow(beach);
            verifyCapeVillageAndBranches(beach);
            verifyVillageRoute(beach);
            verifyDistantSilhouetteDirections();
            verifySeedSeparation();
            finish();
        }

        private void verifyLayout(ReefLayoutDefinition beach) {
            boolean critical = true;
            boolean sequence = true;
            int expectedSequence = 1;
            for (String name : CRITICAL_ROUTE) {
                LayoutAnchor anchor = beach.anchor(name);
                critical &= anchor != null && "critical_path".equals(anchor.kind());
                if (anchor != null) {
                    sequence &= anchor.sequence() == expectedSequence++;
                }
            }
            LayoutAnchor returnPoint = beach.anchor("return_point");
            LayoutAnchor landing = beach.anchor("landing_point");
            check.expect(critical && sequence, "場所1〜7が critical_path の順序どおり配置表にある");
            check.expect(returnPoint != null && landing != null
                            && returnPoint.sequence() == 8
                            && returnPoint.position().x() == landing.position().x()
                            && returnPoint.position().z() == landing.position().z(),
                    "帰還口は初回到来時の着弾点と同じ場所として区別して配置される");
            check.expect(beach.anchor("rocky_shadow") != null && beach.anchor("cape_foot_rune_fragment") != null,
                    "枝部屋2点が配置表にある");
            check.expect(beach.anchor("village_path") != null && beach.anchor("village_center") != null,
                    "村への道と村中心の方向関係を配置表から読める");
        }

        private void verifyAnchorSeating(ReefLayoutDefinition beach) {
            boolean seated = true;
            boolean heightsMatch = true;
            List<String> names = new ArrayList<>(CRITICAL_ROUTE);
            names.addAll(List.of("rocky_shadow", "cape_foot_rune_fragment", "village_path", "village_center"));
            for (String name : names) {
                LayoutAnchor anchor = beach.anchor(name);
                if (anchor == null) {
                    seated = false;
                    continue;
                }
                Position p = anchor.position();
                Surface ground = groundAt(p.x(), p.z());
                double skeleton = IslandSkeleton.heightAt(p.x(), p.z());
                TheUnderstory.LOGGER.info("[VS-08] anchor {} ground={} skeleton={} anchorY={}",
                        name, ground == null ? -1 : ground.y(), format(skeleton), p.y());
                seated &= ground != null && ground.y() >= 61;
                heightsMatch &= ground != null && Math.abs(ground.y() - p.y()) <= 2;
            }
            check.expect(seated, "場所系列・枝部屋・村道が水面下へ崩れない地面へ乗る");
            check.expect(heightsMatch, "各地点の生成標高が配置表の標高と一致する");
        }

        private void verifyCriticalRoute(ReefLayoutDefinition beach) {
            check.expect(routePoints.size() >= 100, "場所1→7の経路ログを2m間隔で取得できる");
            int walkable = 0;
            int maxUpStep = 0;
            int maxDrop = 0;
            int worstUpX = 0;
            int worstUpZ = 0;
            Integer previousY = null;
            for (PathPoint point : routePoints) {
                Surface ground = groundAt((int) Math.round(point.x()), (int) Math.round(point.z()));
                if (ground != null && ground.y() >= 61) {
                    walkable++;
                }
                if (ground != null && previousY != null) {
                    int step = ground.y() - previousY;
                    if (step > maxUpStep) {
                        maxUpStep = step;
                        worstUpX = (int) Math.round(point.x());
                        worstUpZ = (int) Math.round(point.z());
                    }
                    maxDrop = Math.max(maxDrop, -step);
                }
                if (ground != null) {
                    previousY = ground.y();
                }
            }
            check.expect(walkable == routePoints.size(), "場所1→7の主軸は全試料で歩ける地面を持つ");
            TheUnderstory.LOGGER.info("[VS-08] critical route walk: maxUpStep={} maxDrop={} worstUp=({}, {})", maxUpStep, maxDrop, worstUpX, worstUpZ);
            check.expect(maxUpStep <= 1 && maxDrop <= 3, "主軸の高低差は通常の徒歩で越えられる");
            logRoute(routePoints, "critical route");
        }


        private void verifyTidepoolShallows(ReefLayoutDefinition beach) {
            LayoutAnchor tidepool = beach.anchor("tidepool_scatter");
            if (tidepool == null) {
                check.expect(false, "潮溜まり検証に必要なアンカーが揃う");
                return;
            }
            int samples = 0;
            int shallowSamples = 0;
            int lowSamples = 0;
            double highest = Double.NEGATIVE_INFINITY;
            for (int dx = -20; dx <= 20; dx += 4) {
                for (int dz = -16; dz <= 16; dz += 4) {
                    double normalized = Math.pow(dx / 24.0, 2.0) + Math.pow(dz / 19.0, 2.0);
                    if (normalized > 0.85 || normalized < 0.08) {
                        continue;
                    }
                    samples++;
                    double height = IslandSkeleton.heightAt(
                            tidepool.position().x() + dx,
                            tidepool.position().z() + dz);
                    highest = Math.max(highest, height);
                    if (height >= 61.0 && height <= 64.8) {
                        shallowSamples++;
                    }
                    if (height <= 63.8) {
                        lowSamples++;
                    }
                }
            }
            TheUnderstory.LOGGER.info("[VS-08] tidepool scatter: samples={} shallow={} low={} highest={} grid={}",
                    samples, shallowSamples, lowSamples, format(highest), tidepoolGridLog(tidepool.position()));
            check.expect(samples >= 40 && shallowSamples >= samples * 0.75,
                    "潮溜まりの散在帯の内側は浅瀬として歩ける高さ帯を広く持つ");
            check.expect(lowSamples >= samples * 0.2,
                    "潮溜まりの散在帯は平坦な浜と区別できる低い濡れ場を含む");
        }


        private String tidepoolGridLog(Position center) {
            StringBuilder result = new StringBuilder();
            for (int dz = -16; dz <= 16; dz += 8) {
                if (result.length() > 0) {
                    result.append(" / ");
                }
                result.append('z').append(dz).append('=');
                for (int dx = -20; dx <= 20; dx += 4) {
                    if (dx > -20) {
                        result.append(' ');
                    }
                    result.append((int) Math.round(IslandSkeleton.heightAt(center.x() + dx, center.z() + dz)));
                }
            }
            return result.toString();
        }

        private void verifySeatRockPass(ReefLayoutDefinition beach) {
            LayoutAnchor landing = beach.anchor("landing_point");
            LayoutAnchor rock = beach.anchor("nomi_seat_rock");
            LayoutAnchor tidepool = beach.anchor("tidepool_scatter");
            if (landing == null || rock == null || tidepool == null) {
                check.expect(false, "座り岩検証に必要なアンカーが揃う");
                return;
            }
            double directDistance = pointToSegmentDistance(
                    rock.position().x(), rock.position().z(),
                    landing.position(), tidepool.position());
            check.expect(directDistance <= 6.0, "座り岩は着弾点→散在帯の直線上へ乗る");
            Surface pass = groundAt(rock.position().x(), rock.position().z());
            Surface west = groundAt(rock.position().x() - 20, rock.position().z());
            Surface east = groundAt(rock.position().x() + 20, rock.position().z());
            boolean shouldersHigh = pass != null && west != null && east != null
                    && west.y() >= pass.y() + 1 && east.y() >= pass.y() + 1;
            check.expect(shouldersHigh, "座り岩の左右の岩根が高く、低い通過点が座り岩へ絞られる");
            int lowThreshold = pass == null ? rock.position().y() + 1 : pass.y() + 1;
            int longestLowRun = longestLowRun(rock.position().x() - 20, rock.position().x() + 20, rock.position().z(), lowThreshold);
            int passHalfWidth = centralLowHalfWidth(rock.position().x(), rock.position().z(), lowThreshold);
            TheUnderstory.LOGGER.info("[VS-08] seat rock pass: y={} west={} east={} longestLowRun={} passHalfWidth={} crossSection={}",
                    pass == null ? -1 : pass.y(), west == null ? -1 : west.y(), east == null ? -1 : east.y(), longestLowRun,
                    passHalfWidth, crossSectionLog(rock.position().x() - 24, rock.position().x() + 24, rock.position().z(), 4));
            check.expect(passHalfWidth >= 0 && passHalfWidth <= 7,
                    "座り岩周辺で低く抜けられる帯は通路上の狭い部分だけになる");
        }

        private void verifyHeapAndOcclusion(ReefLayoutDefinition beach) {
            LayoutAnchor tidepool = beach.anchor("tidepool_scatter");
            LayoutAnchor heap = beach.anchor("communal_heap");
            LayoutAnchor hollow = beach.anchor("stagnant_hollow");
            LayoutAnchor shore = beach.anchor("predecessor_shore");
            if (tidepool == null || heap == null || hollow == null || shore == null) {
                check.expect(false, "堆積遮蔽検証に必要なアンカーが揃う");
                return;
            }
            Surface center = groundAt(heap.position().x(), heap.position().z());
            int highShoulders = 0;
            for (int[] offset : new int[][]{{14, 0}, {-14, 0}, {0, 12}, {0, -12}, {12, 10}, {-12, -10}}) {
                Surface shoulder = groundAt(heap.position().x() + offset[0], heap.position().z() + offset[1]);
                if (shoulder != null && center != null && shoulder.y() >= center.y() + 1) {
                    highShoulders++;
                }
            }
            int highCrossSectionSamples = 0;
            if (center != null) {
                for (int dx = -20; dx <= 20; dx += 5) {
                    Surface sample = groundAt(heap.position().x() + dx, heap.position().z());
                    if (sample != null && sample.y() >= center.y() + 1) {
                        highCrossSectionSamples++;
                    }
                }
            }
            check.expect(center != null && highCrossSectionSamples >= 4,
                    "共同堆積の丘は中心点だけでなく幅を持つ遮蔽体になる");

            int lowThreshold = center == null ? 68 : center.y() - 1;
            int longestLowRun = longestLowRun(heap.position().x() - 25, heap.position().x() + 25, heap.position().z(), lowThreshold);
            check.expect(longestLowRun <= 8,
                    "堆積の丘の中央断面に主経路より低い素通り路が連続して開かない");

            int blockedSamples = lineOfSightBlockedSamples(tidepool.position(), hollow.position());
            TheUnderstory.LOGGER.info("[VS-08] heap occlusion: shoulders={} highCrossSectionSamples={} longestLowRun={} blockedSamples={} crossSection={}",
                    highShoulders, highCrossSectionSamples, longestLowRun, blockedSamples,
                    crossSectionLog(heap.position().x() - 25, heap.position().x() + 25, heap.position().z(), 5));
            check.expect(blockedSamples >= 8,
                    "散在帯側から窪地・奥への視線を堆積の丘が遮る");

            RouteSearch search = searchWalkingRoute(tidepool.position(), shore.position(), heap.position());
            check.expect(search.found(), "散在帯から先人の岸への経路探索ログを取得できる");
            if (search.found()) {
                double directLength = Math.hypot(
                        shore.position().x() - tidepool.position().x(),
                        shore.position().z() - tidepool.position().z());
                boolean engagesHeap = search.minimumHeapDistance() <= 20.0;
                boolean substantialDetour = search.horizontalLength() >= directLength * 1.35;
                TheUnderstory.LOGGER.info("[VS-08] heap route search: length={} direct={} minimumHeapDistance={} nodes={} route={}",
                        format(search.horizontalLength()), format(directLength), format(search.minimumHeapDistance()),
                        search.path().size(), routeSearchLog(search.path()));
                check.expect(engagesHeap || substantialDetour,
                        "共同堆積を素通りする短い自然歩行路がない");
            }
        }

        private void verifyHollow(ReefLayoutDefinition beach) {
            LayoutAnchor heap = beach.anchor("communal_heap");
            LayoutAnchor hollow = beach.anchor("stagnant_hollow");
            if (heap == null || hollow == null) {
                check.expect(false, "淀みの窪地検証に必要なアンカーが揃う");
                return;
            }
            Surface floor = groundAt(hollow.position().x(), hollow.position().z());
            int raisedRims = 0;
            for (int[] offset : new int[][]{{13, 0}, {-13, 0}, {0, 12}, {0, -12}}) {
                Surface rim = groundAt(hollow.position().x() + offset[0], hollow.position().z() + offset[1]);
                if (rim != null && floor != null && rim.y() >= floor.y() + 1) {
                    raisedRims++;
                }
            }
            check.expect(floor != null && floor.y() <= hollow.position().y() + 1, "淀みの窪地は堆積の裏側の低所になる");
            check.expect(raisedRims >= 3, "淀みの窪地は周囲より一段低い地形として認識できる");
            check.expect(hollow.position().z() > heap.position().z(),
                    "窪地は共同堆積の裏側に配置される");
        }

        private void verifyCapeVillageAndBranches(ReefLayoutDefinition beach) {
            LayoutAnchor cape = beach.anchor("scenic_cape");
            LayoutAnchor foot = beach.anchor("cape_foot_rune_fragment");
            LayoutAnchor village = beach.anchor("village_center");
            LayoutAnchor forestCrossing = beach.anchor("forest_crossing_start");
            LayoutAnchor rockyShadow = beach.anchor("rocky_shadow");
            if (cape == null || foot == null || village == null || forestCrossing == null || rockyShadow == null) {
                check.expect(false, "岬・枝部屋・村方向検証に必要なアンカーが揃う");
                return;
            }
            Surface capeGround = groundAt(cape.position().x(), cape.position().z());
            Surface footGround = groundAt(foot.position().x(), foot.position().z());
            check.expect(capeGround != null && footGround != null
                            && capeGround.y() - footGround.y() >= 8,
                    "見晴らしの岬は高台で、足下の枝部屋は低い着座面になる");
            Surface rocky = groundAt(rockyShadow.position().x(), rockyShadow.position().z());
            check.expect(rocky != null && rocky.y() >= 62 && rocky.y() <= 65,
                    "磯の陰は沖合の低い岩棚として着座する");

            double villageX = village.position().x() - cape.position().x();
            double villageZ = village.position().z() - cape.position().z();
            double forestX = forestCrossing.position().x() - cape.position().x();
            double forestZ = forestCrossing.position().z() - cape.position().z();
            double dot = villageX * forestX + villageZ * forestZ;
            check.expect(villageX < 0.0 && dot < 0.0,
                    "岬から村の道は浜の奥側、林への道は海側へ分かれる");
        }

        private void verifyVillageRoute(ReefLayoutDefinition beach) {
            int walkable = 0;
            int maxUpStep = 0;
            int maxDrop = 0;
            Integer previousY = null;
            for (PathPoint point : villageRoutePoints) {
                Surface ground = groundAt((int) Math.round(point.x()), (int) Math.round(point.z()));
                if (ground != null && ground.y() >= 62) {
                    walkable++;
                }
                if (ground != null && previousY != null) {
                    int step = ground.y() - previousY;
                    maxUpStep = Math.max(maxUpStep, step);
                    maxDrop = Math.max(maxDrop, -step);
                }
                if (ground != null) {
                    previousY = ground.y();
                }
            }
            check.expect(walkable == villageRoutePoints.size(), "共同堆積から村中心まで浜の奥の道が地形で繋がる");
            TheUnderstory.LOGGER.info("[VS-08] village route walk: maxUpStep={} maxDrop={}", maxUpStep, maxDrop);
            check.expect(maxUpStep <= 1 && maxDrop <= 3, "村への道は通常の徒歩で越えられる");
            logRoute(villageRoutePoints, "village route");
        }

        private void verifyDistantSilhouetteDirections() {
            DistantSilhouetteSyncPayload payload = DistantSilhouetteSyncService.createPayload();
            check.expect(payload != null && payload.silhouettes().size() == 5,
                    "VS-13の5環礁遠望が岬の配置へ接続されている");
            if (payload == null) {
                return;
            }
            boolean eastward = true;
            for (DistantSilhouetteSyncPayload.Silhouette silhouette : payload.silhouettes()) {
                eastward &= silhouette.x() - payload.capeX() > 300.0;
            }
            check.expect(eastward, "未訪問環礁の遠望は村方向と反対の海側へ開く");
        }

        private void verifySeedSeparation() {
            try {
                NoiseGeneratorSettings settings = server.registryAccess()
                        .lookupOrThrow(Registries.NOISE_SETTINGS)
                        .getOrThrow(UnderstoryNoiseSettings.THE_UNDERSTORY_NOISE)
                        .value();
                HolderGetter<NormalNoise.NoiseParameters> noises = server.registryAccess().lookupOrThrow(Registries.NOISE);
                RandomState seed1 = RandomState.create(settings, noises, 21L);
                RandomState seed1Again = RandomState.create(settings, noises, 21L);
                RandomState seed2 = RandomState.create(settings, noises, 22L);
                boolean sameSeedStable = true;
                boolean skeletonSeedInvariant = true;
                int skinChanged = 0;
                int textureChanged = 0;
                for (int[] xyz : new int[][]{{0, 68, -20}, {15, 78, 105}, {-5, 62, 55}, {18, 66, -90}}) {
                    DensityFunction.FunctionContext context = context(xyz[0], xyz[1], xyz[2]);
                    sameSeedStable &= seed1.router().finalDensity().compute(context)
                            == seed1Again.router().finalDensity().compute(context);
                    skeletonSeedInvariant &= seed1.router().initialDensityWithoutJaggedness().compute(context)
                            == seed2.router().initialDensityWithoutJaggedness().compute(context);
                    if (Math.abs(seed1.router().finalDensity().compute(context)
                            - seed2.router().finalDensity().compute(context)) > 1.0E-5) {
                        skinChanged++;
                    }
                    if (Math.abs(ReefSurfaceRuleSource.textureValue(seed1, xyz[0], xyz[2])
                            - ReefSurfaceRuleSource.textureValue(seed2, xyz[0], xyz[2])) > 1.0E-5) {
                        textureChanged++;
                    }
                }
                check.expect(sameSeedStable, "同じシードでは浜の骨格を含む密度場が同じ");
                check.expect(skeletonSeedInvariant, "浜の場所系列骨格はシードで変わらない");
                check.expect(skinChanged >= 2, "浜の肌ノイズはシードで変わる");
                check.expect(textureChanged >= 2, "浜の地表材ノイズはシードで変わる");
            } catch (Exception e) {
                check.expect(false, "シード分離検証が例外なく実行できる");
                TheUnderstory.LOGGER.warn("[VS-08] seed separation verification failed", e);
            }
        }


        private RouteSearch searchWalkingRoute(Position from, Position to, Position heap) {
            int step = 2;
            int minX = -45;
            int maxX = 45;
            int minZ = -65;
            int maxZ = 30;
            int width = (maxX - minX) / step + 1;
            int depth = (maxZ - minZ) / step + 1;
            int size = width * depth;
            double[] heights = new double[size];
            boolean[] passable = new boolean[size];
            for (int gz = 0; gz < depth; gz++) {
                for (int gx = 0; gx < width; gx++) {
                    int index = gz * width + gx;
                    int x = minX + gx * step;
                    int z = minZ + gz * step;
                    double height = IslandSkeleton.heightAt(x, z);
                    heights[index] = height;
                    passable[index] = height >= 61.5;
                }
            }
            int start = gridIndex(from, minX, minZ, step, width, depth);
            int goal = gridIndex(to, minX, minZ, step, width, depth);
            double[] costs = new double[size];
            int[] previous = new int[size];
            java.util.Arrays.fill(costs, Double.POSITIVE_INFINITY);
            java.util.Arrays.fill(previous, -1);
            costs[start] = 0.0;
            PriorityQueue<Integer> open = new PriorityQueue<>((a, b) -> Double.compare(costs[a], costs[b]));
            open.add(start);
            boolean[] closed = new boolean[size];
            while (!open.isEmpty()) {
                int current = open.poll();
                if (closed[current]) {
                    continue;
                }
                closed[current] = true;
                if (current == goal) {
                    break;
                }
                int cx = current % width;
                int cz = current / width;
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        if (dx == 0 && dz == 0) {
                            continue;
                        }
                        int nx = cx + dx;
                        int nz = cz + dz;
                        if (nx < 0 || nx >= width || nz < 0 || nz >= depth) {
                            continue;
                        }
                        int next = nz * width + nx;
                        if (!passable[current] || !passable[next]) {
                            continue;
                        }
                        double heightDifference = Math.abs(heights[next] - heights[current]);
                        if (heightDifference > 1.1) {
                            continue;
                        }
                        double horizontal = step * Math.hypot(dx, dz);
                        double cost = horizontal + heightDifference * 1.5;
                        if (costs[current] + cost < costs[next] - 1.0E-9) {
                            costs[next] = costs[current] + cost;
                            previous[next] = current;
                            open.add(next);
                        }
                    }
                }
            }
            if (!Double.isFinite(costs[goal])) {
                return new RouteSearch(false, 0.0, Double.MAX_VALUE, List.of());
            }
            List<Integer> reversed = new ArrayList<>();
            for (int at = goal; at >= 0; at = previous[at]) {
                reversed.add(at);
                if (at == start) {
                    break;
                }
            }
            List<PathPoint> path = new ArrayList<>();
            double horizontalLength = 0.0;
            double minimumHeapDistance = Double.MAX_VALUE;
            PathPoint previousPoint = null;
            for (int i = reversed.size() - 1; i >= 0; i--) {
                int index = reversed.get(i);
                int x = minX + (index % width) * step;
                int z = minZ + (index / width) * step;
                PathPoint point = new PathPoint(x, z);
                if (previousPoint != null) {
                    horizontalLength += Math.hypot(point.x() - previousPoint.x(), point.z() - previousPoint.z());
                }
                minimumHeapDistance = Math.min(minimumHeapDistance,
                        Math.hypot(point.x() - heap.x(), point.z() - heap.z()));
                path.add(point);
                previousPoint = point;
            }
            return new RouteSearch(true, horizontalLength, minimumHeapDistance, path);
        }

        private int gridIndex(Position position, int minX, int minZ, int step, int width, int depth) {
            int gx = Math.max(0, Math.min(width - 1, (int) Math.round((position.x() - minX) / (double) step)));
            int gz = Math.max(0, Math.min(depth - 1, (int) Math.round((position.z() - minZ) / (double) step)));
            return gz * width + gx;
        }

        private String routeSearchLog(List<PathPoint> path) {
            StringBuilder result = new StringBuilder();
            for (int i = 0; i < path.size(); i += 8) {
                if (result.length() > 0) {
                    result.append(' ');
                }
                PathPoint point = path.get(i);
                result.append('(').append((int) point.x()).append(',').append((int) point.z()).append(')');
            }
            if (!path.isEmpty() && (path.size() - 1) % 8 != 0) {
                PathPoint point = path.get(path.size() - 1);
                result.append(" (").append((int) point.x()).append(',').append((int) point.z()).append(')');
            }
            return result.toString();
        }

        private int lineOfSightBlockedSamples(Position from, Position to) {
            Surface start = groundAt(from.x(), from.z());
            Surface end = groundAt(to.x(), to.z());
            if (start == null || end == null) {
                return 0;
            }
            double startEye = start.y() + 1.7;
            double endEye = end.y() + 1.7;
            double length = Math.hypot(to.x() - from.x(), to.z() - from.z());
            int steps = Math.max(1, (int) Math.ceil(length / 2.0));
            int blocked = 0;
            for (int step = 1; step < steps; step++) {
                double t = step / (double) steps;
                int x = (int) Math.round(from.x() + (to.x() - from.x()) * t);
                int z = (int) Math.round(from.z() + (to.z() - from.z()) * t);
                Surface ground = groundAt(x, z);
                if (ground == null) {
                    continue;
                }
                double sightline = startEye + (endEye - startEye) * t;
                if (ground.y() >= sightline - 0.2) {
                    blocked++;
                }
            }
            return blocked;
        }

        private String crossSectionLog(int startX, int endX, int z, int step) {
            StringBuilder result = new StringBuilder();
            for (int x = startX; x <= endX; x += step) {
                if (result.length() > 0) {
                    result.append(' ');
                }
                Surface ground = groundAt(x, z);
                result.append(x).append(':').append(ground == null ? -1 : ground.y());
            }
            return result.toString();
        }

        private int centralLowHalfWidth(int centerX, int z, int maxY) {
            Surface center = groundAt(centerX, z);
            if (center == null || center.y() > maxY) {
                return -1;
            }
            int left = centerX;
            while (left > centerX - 20) {
                Surface ground = groundAt(left - 1, z);
                if (ground == null || ground.y() > maxY) {
                    break;
                }
                left--;
            }
            int right = centerX;
            while (right < centerX + 20) {
                Surface ground = groundAt(right + 1, z);
                if (ground == null || ground.y() > maxY) {
                    break;
                }
                right++;
            }
            return Math.max(centerX - left, right - centerX);
        }

        private int longestLowRun(int startX, int endX, int z, int maxY) {
            int longest = 0;
            int current = 0;
            for (int x = startX; x <= endX; x++) {
                Surface ground = groundAt(x, z);
                if (ground != null && ground.y() <= maxY) {
                    current++;
                    longest = Math.max(longest, current);
                } else {
                    current = 0;
                }
            }
            return longest;
        }

        private void buildRoutePoints(ReefLayoutDefinition beach, List<String> names, List<PathPoint> output) {
            List<Position> positions = new ArrayList<>();
            for (String name : names) {
                LayoutAnchor anchor = beach.anchor(name);
                if (anchor == null) {
                    return;
                }
                positions.add(anchor.position());
            }
            for (int i = 0; i + 1 < positions.size(); i++) {
                Position a = positions.get(i);
                Position b = positions.get(i + 1);
                double length = Math.hypot(b.x() - a.x(), b.z() - a.z());
                int steps = Math.max(1, (int) Math.ceil(length / 2.0));
                for (int step = i == 0 ? 0 : 1; step <= steps; step++) {
                    double t = step / (double) steps;
                    output.add(new PathPoint(
                            a.x() + (b.x() - a.x()) * t,
                            a.z() + (b.z() - a.z()) * t));
                }
            }
        }

        private Surface groundAt(int x, int z) {
            for (int y = 95; y >= 35; y--) {
                BlockState state = level.getBlockState(new BlockPos(x, y, z));
                if (!state.isAir() && state.getFluidState().isEmpty()) {
                    return new Surface(y);
                }
            }
            return null;
        }

        private void logRoute(List<PathPoint> points, String label) {
            StringBuilder route = new StringBuilder();
            for (int i = 0; i < points.size(); i += 10) {
                appendRoutePoint(route, points, i);
            }
            int lastIndex = points.size() - 1;
            if (lastIndex >= 0 && lastIndex % 10 != 0) {
                appendRoutePoint(route, points, lastIndex);
            }
            TheUnderstory.LOGGER.info("[VS-08] {} log: samples={} route={}", label, points.size(), route);
        }

        private void appendRoutePoint(StringBuilder route, List<PathPoint> points, int index) {
            PathPoint point = points.get(index);
            Surface ground = groundAt((int) Math.round(point.x()), (int) Math.round(point.z()));
            if (route.length() > 0) {
                route.append(' ');
            }
            route.append('(')
                    .append((int) Math.round(point.x()))
                    .append(',')
                    .append((int) Math.round(point.z()))
                    .append(":y")
                    .append(ground == null ? -1 : ground.y())
                    .append(')');
        }

        private ReefLayoutDefinition beach() {
            return UnderstoryContentManager.reefLayout(DRIFT_BEACH);
        }

        private void finish() {
            TheUnderstory.LOGGER.info("[VS-08] verification end: pass={} fail={}", check.pass, check.fail);
            if (Boolean.parseBoolean(System.getProperty("understory.vs08halt", "true"))) {
                server.halt(false);
            }
        }
    }

    private static double pointToSegmentDistance(double x, double z, Position a, Position b) {
        double vx = b.x() - a.x();
        double vz = b.z() - a.z();
        double lengthSquared = vx * vx + vz * vz;
        if (lengthSquared <= 1.0E-6) {
            return Double.MAX_VALUE;
        }
        double t = ((x - a.x()) * vx + (z - a.z()) * vz) / lengthSquared;
        t = Math.max(0.0, Math.min(1.0, t));
        return Math.hypot(x - (a.x() + vx * t), z - (a.z() + vz * t));
    }

    private static DensityFunction.FunctionContext context(int x, int y, int z) {
        record Context(int blockX, int blockY, int blockZ) implements DensityFunction.FunctionContext {
        }
        return new Context(x, y, z);
    }

    private static String format(double value) {
        return String.format(java.util.Locale.ROOT, "%.2f", value);
    }

    private record PathPoint(double x, double z) {
    }

    private record Surface(int y) {
    }

    private record RouteSearch(boolean found, double horizontalLength, double minimumHeapDistance, List<PathPoint> path) {
    }

    private static final class Checker {
        private int pass;
        private int fail;

        private void expect(boolean condition, String label) {
            if (condition) {
                pass++;
                TheUnderstory.LOGGER.info("[VS-08] {}: PASS", label);
            } else {
                fail++;
                TheUnderstory.LOGGER.error("[VS-08] {}: FAIL", label);
            }
        }
    }
}
