package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefConnection;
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
import java.util.Queue;
import java.util.Set;

/**
 * VS-13 自動検証——浜→林の徒歩接続、海域保持、遠望同期データ、骨格のシード非依存を確認する。
 * 実行：-Dunderstory.vs13verify=true
 */
public final class Vs13ReefConnectionVerification {
    private static final ResourceLocation DRIFT_BEACH = id("drift_beach");

    private Vs13ReefConnectionVerification() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, path);
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs13verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        VerificationServerContinuation.run(server, () -> start(server));
    }

    private static void start(MinecraftServer server) {
        VerificationState state = new VerificationState(server);
        state.prepare();
        VerificationServerContinuation.run(server, state::requestNextChunk);
    }

    private static final class VerificationState {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final VerificationChecker check = new VerificationChecker("VS-13", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
        private final Queue<ChunkPos> chunks = new ArrayDeque<>();
        private final Set<Long> chunkKeys = new HashSet<>();
        private final List<PathPoint> pathPoints = new ArrayList<>();

        private VerificationState(MinecraftServer server) {
            this.server = server;
            this.level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        }

        private void prepare() {
            ReefConnection connection = connection();
            if (connection != null) {
                buildPathPoints(connection);
                for (PathPoint point : pathPoints) {
                    addChunkNear(point.x(), point.z());
                }
            }
            addChunkNear(150, 45);
            addChunkNear(80, 70);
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
                VerificationServerContinuation.run(server, this::verify);
                return;
            }
            try {
                level.getChunkSource().getChunkFuture(pos.x, pos.z, ChunkStatus.FULL, true)
                        .whenComplete((result, error) -> server.execute(() -> {
                            if (error != null || result == null || !result.isSuccess()) {
                                check.expect(false, "接続検証チャンクを生成できる");
                            }
                            VerificationServerContinuation.run(server, this::requestNextChunk);
                        }));
            } catch (Exception e) {
                check.expect(false, "接続検証チャンクの生成要求が例外なく行える");
                VerificationServerContinuation.run(server, this::requestNextChunk);
            }
        }

        private void verify() {
            check.expect(level != null, "国次元が VS-13 検証用に登録される");
            ReefConnection connection = connection();
            check.expect(connection != null, "浜→林の banked_bridge_flow 接続を配置表から読める");
            if (connection != null) {
                verifyConnectionDefinition(connection);
                verifyWalkableConnection(connection);
                verifySeaAndStagnationPreserved(connection);
            }
            verifyDistantSilhouetteSync();
            verifySeedSeparation();
            finish();
        }

        private void verifyConnectionDefinition(ReefConnection connection) {
            check.expect("drift_beach_to_moon_forest".equals(connection.id()), "接続IDは配置表の正典入力を使う");
            check.expect("banked_bridge_flow".equals(connection.connectionType()), "接続種別は土手・橋めいた流れ");
            check.expect(!connection.waypoints().isEmpty(), "接続は直線でなく中間着点を持つ");
            check.expect(connection.distance() >= 150, "浜→林は短い橋でなく海を越える距離を持つ");
            check.expect(connection.fromPosition().y() >= 63 && connection.toPosition().y() >= 63,
                    "接続の両端は海面より上の着点へ繋がる");
        }

        private void verifyWalkableConnection(ReefConnection connection) {
            check.expect(pathPoints.size() >= 80, "徒歩接続の経路ログを2m間隔で取得できる");
            int walkable = 0;
            int middleCrossing = 0;
            int maxStep = 0;
            Surface previous = null;
            for (PathPoint point : pathPoints) {
                Surface surface = surfaceAt((int) Math.round(point.x()), (int) Math.round(point.z()));
                boolean solid = surface != null && surface.solid() && surface.y() >= 63 && surface.y() <= 74;
                if (solid) {
                    walkable++;
                    if (point.x() >= 70 && point.x() <= 225) {
                        middleCrossing++;
                    }
                }
                if (previous != null && solid && previous.solid()) {
                    maxStep = Math.max(maxStep, Math.abs(surface.y() - previous.y()));
                }
                previous = surface;
            }
            check.expect(walkable == pathPoints.size(), "浜→林の中心線は全試料で水に沈まない");
            check.expect(middleCrossing >= 45, "島の縁だけでなく海域中央にも連続した渡りがある");
            check.expect(maxStep <= 1, "中心線の連続高低差は1ブロック以内");
            logWalkRoute();

            int widthChecks = 0;
            int widthPass = 0;
            for (int i = 5; i < pathPoints.size() - 5; i += 10) {
                PathPoint point = pathPoints.get(i);
                widthChecks++;
                boolean wideEnough = true;
                // 歩行維持に必要な幅員——実機で中心線から外れて溺死した事故（#575）を受け、
                // 土手は少なくとも5ブロック幅で水に沈まないことを構造で固定する。
                for (int[] offset : new int[][]{
                        {1, 0}, {-1, 0}, {0, 1}, {0, -1},
                        {2, 0}, {-2, 0}, {0, 2}, {0, -2}}) {
                    Surface side = surfaceAt(
                            (int) Math.round(point.x()) + offset[0],
                            (int) Math.round(point.z()) + offset[1]);
                    wideEnough &= side != null && side.solid() && side.y() >= 63;
                }
                if (wideEnough) {
                    widthPass++;
                }
            }
            check.expect(widthPass == widthChecks, "土手の中心線周辺は少なくとも5ブロック幅で歩ける（#575）");

            // 幅員だけでなく視認性も支える——deckは海面より1.5以上高く、近付けば海との輪郭で読める。
            int middleHigh = 0;
            int middleTotal = 0;
            for (PathPoint point : pathPoints) {
                if (point.x() >= 70 && point.x() <= 225) {
                    Surface surface = surfaceAt((int) Math.round(point.x()), (int) Math.round(point.z()));
                    if (surface != null && surface.solid()) {
                        middleTotal++;
                        if (surface.y() >= 64) {
                            middleHigh++;
                        }
                    }
                }
            }
            check.expect(middleTotal > 0 && middleHigh == middleTotal,
                    "海域中央の土手は全試料で海面より高い（最上面y>=64——水線との輪郭で幅員を読める）（#575）");

            // 落水からの復帰性——土手の脇は深い海でなく遡上可能な斜面/浅瀬でなければならない。
            // 実機検証で「泳いでも壁へ張り付き登れない」事故が観測されたため、構造で固定する（#575）。
            int slopeChecks = 0;
            int slopePass = 0;
            for (int i = 5; i < pathPoints.size() - 5; i += 10) {
                PathPoint point = pathPoints.get(i);
                if (point.x() < 70 || point.x() > 225) {
                    continue;
                }
                slopeChecks++;
                boolean slopeOk = true;
                for (int[] offset : new int[][]{{8, 0}, {-8, 0}, {0, 8}, {0, -8},
                        {16, 0}, {-16, 0}, {0, 16}, {0, -16}}) {
                    // 浅瀬帯は水面が先にヒットするためsurfaceAtではなく底を見る。
                    // 脇16ブロックの底は最悪でも腰までの浅瀬（y>=61の立てる底）か陸——真の深淵へ直落ちしない
                    Surface floor = groundAt(
                            (int) Math.round(point.x()) + offset[0],
                            (int) Math.round(point.z()) + offset[1]);
                    slopeOk &= floor != null && floor.solid() && floor.y() >= 61;
                }
                if (slopeOk) {
                    slopePass++;
                }
            }
            check.expect(slopePass == slopeChecks,
                    "土手の脇16ブロックは遡上可能な浅瀬/斜面（深淵への直落ちなし——落水復帰できる）（#575）");

            int centerX = (int) Math.round((connection.fromPosition().x() + connection.toPosition().x()) * 0.5);
            int centerZ = (int) Math.round((connection.fromPosition().z() + connection.toPosition().z()) * 0.5);
            check.expect(IslandSkeleton.bankedConnectionDistance(connection, centerX, centerZ) <= 4.0,
                    "検証は配置表の接続中心線を追っている");
        }

        private void logWalkRoute() {
            StringBuilder route = new StringBuilder();
            for (int i = 0; i < pathPoints.size(); i += 10) {
                appendRoutePoint(route, i);
            }
            int lastIndex = pathPoints.size() - 1;
            if (lastIndex % 10 != 0) {
                appendRoutePoint(route, lastIndex);
            }
            TheUnderstory.LOGGER.info("[VS-13] walk route log: samples={} route={}", pathPoints.size(), route);
        }

        private void appendRoutePoint(StringBuilder route, int index) {
            if (index < 0 || index >= pathPoints.size()) {
                return;
            }
            PathPoint point = pathPoints.get(index);
            Surface surface = surfaceAt((int) Math.round(point.x()), (int) Math.round(point.z()));
            if (route.length() > 0) {
                route.append(' ');
            }
            route.append('(')
                    .append((int) Math.round(point.x()))
                    .append(',')
                    .append((int) Math.round(point.z()))
                    .append(":y")
                    .append(surface == null ? -1 : surface.y())
                    .append(')');
        }

        private void verifySeaAndStagnationPreserved(ReefConnection connection) {
            Surface seaFloor = groundAt(150, 45);
            Surface stagnationFloor = groundAt(80, 70);
            check.expect(seaFloor != null && seaFloor.y() >= 43 && seaFloor.y() <= 52,
                    "接続を置いても島間の深い海床が残る");
            check.expect(stagnationFloor != null && stagnationFloor.y() >= 38 && stagnationFloor.y() <= 45,
                    "接続を置いても淀みの窪地が残る");
            check.expect(!level.getBlockState(new BlockPos(150, 62, 45)).getFluidState().isEmpty(),
                    "深い海は海面まで水を持つ");
            check.expect(!level.getBlockState(new BlockPos(80, 62, 70)).getFluidState().isEmpty(),
                    "淀み空間は海面まで水を持つ");
            check.expect(IslandSkeleton.bankedConnectionDistance(connection, 150, 45) > 10.0
                            && IslandSkeleton.bankedConnectionDistance(connection, 80, 70) > 10.0,
                    "海域確認点は土手の影響外で測る");
        }

        private void verifyDistantSilhouetteSync() {
            DistantSilhouetteSyncPayload payload = DistantSilhouetteSyncService.createPayload();
            check.expect(payload != null, "見晴らしの岬と遠望配置を同期ペイロードへ変換できる");
            if (payload == null) {
                return;
            }
            check.expect(payload.silhouettes().size() == 5, "未訪問5環礁の遠望シルエットを同期する");
            Set<String> chapters = new HashSet<>();
            List<Double> angles = new ArrayList<>();
            boolean farEnough = true;
            boolean highEnough = true;
            for (DistantSilhouetteSyncPayload.Silhouette silhouette : payload.silhouettes()) {
                chapters.add(silhouette.chapterId());
                double dx = silhouette.x() - payload.capeX();
                double dz = silhouette.z() - payload.capeZ();
                farEnough &= Math.hypot(dx, dz) > 350.0;
                highEnough &= silhouette.y() >= 66;
                angles.add(Math.toDegrees(Math.atan2(dz, dx)));
            }
            check.expect(chapters.contains("chapter02_unread_harbor")
                            && chapters.contains("chapter03_unheld_square")
                            && chapters.contains("chapter04_unchosen_mine")
                            && chapters.contains("chapter05_unsung_tower")
                            && chapters.contains("final_seat"),
                    "港・広場・坑道・塔・原案の座を遠望対象に含む");
            check.expect(farEnough, "遠望対象は徒歩スライス外の遠方配置を保つ");
            check.expect(highEnough, "遠望対象は海没しない高さの気配を持つ");
            double minimumSeparation = 180.0;
            for (int i = 0; i < angles.size(); i++) {
                for (int j = i + 1; j < angles.size(); j++) {
                    double difference = Math.abs(angles.get(i) - angles.get(j));
                    difference = Math.min(difference, 360.0 - difference);
                    minimumSeparation = Math.min(minimumSeparation, difference);
                }
            }
            check.expect(minimumSeparation >= 5.0, "岬から見た各シルエットの方位が重なりすぎない");
        }

        private void verifySeedSeparation() {
            try {
                NoiseGeneratorSettings settings = server.registryAccess()
                        .lookupOrThrow(Registries.NOISE_SETTINGS)
                        .getOrThrow(UnderstoryNoiseSettings.THE_UNDERSTORY_NOISE)
                        .value();
                HolderGetter<NormalNoise.NoiseParameters> noises = server.registryAccess().lookupOrThrow(Registries.NOISE);
                RandomState seed1 = RandomState.create(settings, noises, 11L);
                RandomState seed1Again = RandomState.create(settings, noises, 11L);
                RandomState seed2 = RandomState.create(settings, noises, 12L);
                boolean sameSeedStable = true;
                boolean skeletonSeedInvariant = true;
                int skinChanged = 0;
                int textureChanged = 0;
                for (int[] xyz : new int[][]{{100, 65, 88}, {140, 65, 88}, {180, 65, 84}, {220, 65, 81}}) {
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
                check.expect(sameSeedStable, "同じシードでは接続を含む密度場が同じ");
                check.expect(skeletonSeedInvariant, "接続を含む骨格密度はシードで変わらない");
                check.expect(skinChanged >= 2, "接続部の肌ノイズはシードで変わる");
                check.expect(textureChanged >= 2, "接続部の地表材ノイズはシードで変わる");
            } catch (Exception e) {
                check.expect(false, "シード分離検証が例外なく実行できる");
                TheUnderstory.LOGGER.warn("[VS-13] seed separation verification failed", e);
            }
        }

        private Surface surfaceAt(int x, int z) {
            for (int y = 90; y >= 38; y--) {
                BlockState state = level.getBlockState(new BlockPos(x, y, z));
                if (!state.getFluidState().isEmpty()) {
                    return new Surface(y, false);
                }
                if (VerificationWorld.isTerrainSurfaceBlock(state)) {
                    return new Surface(y, true);
                }
            }
            return null;
        }

        private Surface groundAt(int x, int z) {
            for (int y = 90; y >= 30; y--) {
                BlockState state = level.getBlockState(new BlockPos(x, y, z));
                if (VerificationWorld.isTerrainSurfaceBlock(state) && state.getFluidState().isEmpty()) {
                    return new Surface(y, true);
                }
            }
            return null;
        }

        private void buildPathPoints(ReefConnection connection) {
            List<Position> points = new ArrayList<>();
            points.add(connection.fromPosition());
            points.addAll(connection.waypoints());
            points.add(connection.toPosition());
            for (int i = 0; i + 1 < points.size(); i++) {
                Position a = points.get(i);
                Position b = points.get(i + 1);
                double length = Math.hypot(b.x() - a.x(), b.z() - a.z());
                int steps = Math.max(1, (int) Math.ceil(length / 2.0));
                for (int step = i == 0 ? 0 : 1; step <= steps; step++) {
                    double t = step / (double) steps;
                    pathPoints.add(new PathPoint(
                            a.x() + (b.x() - a.x()) * t,
                            a.z() + (b.z() - a.z()) * t));
                }
            }
        }

        private ReefConnection connection() {
            ReefLayoutDefinition beach = UnderstoryContentManager.reefLayout(DRIFT_BEACH);
            if (beach == null) {
                return null;
            }
            for (ReefConnection connection : beach.connections()) {
                if ("drift_beach_to_moon_forest".equals(connection.id())) {
                    return connection;
                }
            }
            return null;
        }

        private void finish() {
            TheUnderstory.LOGGER.info("[VS-13] verification end: pass={} fail={}", check.pass, check.fail);
            if (Boolean.parseBoolean(System.getProperty("understory.vs13halt", "true"))) {
                VerificationChecker.haltServerIfGloballyEnabled(server);
            }
        }
    }

    private static DensityFunction.FunctionContext context(int x, int y, int z) {
        record Context(int blockX, int blockY, int blockZ) implements DensityFunction.FunctionContext {
        }
        return new Context(x, y, z);
    }

    private record PathPoint(double x, double z) {
    }

    private record Surface(int y, boolean solid) {
    }

}
