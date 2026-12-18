package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefConnection;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.ReefLayoutDefinitions.TerrainFeature;
import com.understory.content.UnderstoryContentManager;
import com.understory.navigation.NavigationRouteContent;
import com.understory.worldgen.IslandSkeleton;
import com.understory.worldgen.ReefSurfaceRuleSource;
import com.understory.worldgen.UnderstoryBiomes;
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
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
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
 * VS-52：第2章「読まれなかった港」の地形・バイオーム・地表材・導線基盤。
 * 実行：-Dunderstory.vs52verify=true
 */
public final class Vs52UnreadHarborTerrainVerification {
    private static final ResourceLocation UNREAD_HARBOR = id("unread_harbor");
    private static final ResourceLocation MOON_FOREST = id("moon_forest");

    private Vs52UnreadHarborTerrainVerification() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, path);
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs52verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        server.tell(new TickTask(server.getTickCount() + 1, () -> start(server)));
    }

    private static void start(MinecraftServer server) {
        VerificationState state = new VerificationState(server);
        state.verifyStaticDefinition();
        state.prepareChunks();
        schedule(server, 1, state::requestNextChunk);
    }

    private static void schedule(MinecraftServer server, int delay, Runnable runnable) {
        server.tell(new TickTask(server.getTickCount() + delay, runnable));
    }

    private static ReefLayoutDefinition harbor() {
        return UnderstoryContentManager.reefLayout(UNREAD_HARBOR);
    }

    private static final class VerificationState {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final VerificationChecker check = new VerificationChecker("VS-52", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
        private final Queue<ChunkPos> chunks = new ArrayDeque<>();
        private final Set<Long> chunkKeys = new HashSet<>();
        private final List<PathPoint> mainlinePoints = new ArrayList<>();
        private final List<PathPoint> crossingPoints = new ArrayList<>();

        private VerificationState(MinecraftServer server) {
            this.server = server;
            this.level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        }

        private void verifyStaticDefinition() {
            check.expect(level != null, "国次元が第2章地形検証用に登録される");
            ReefLayoutDefinition harbor = harbor();
            NavigationRouteContent.NavigationRoute navigation = NavigationRouteContent.routes().get("unread_harbor");
            check.expect(harbor != null && "slice_layout".equals(harbor.generationStatus()),
                    "unread_harborがslice layoutとして読める");
            check.expect(navigation != null, "navigation_routes/unread_harbor.jsonを読める");
            if (harbor == null || navigation == null) {
                return;
            }
            Set<String> routeIds = new HashSet<>();
            navigation.paths().forEach(path -> routeIds.add(path.id()));
            check.expect(routeIds.equals(Set.of("mainline", "warehouse_branch", "breakwater_branch")),
                    "港のnavigation routeはmainline/warehouse_branch/breakwater_branchの3件");
            check.expect("understory:unread_harbor".equals(harbor.terrain().biome()),
                    "港layoutがunread_harbor biomeを明示する");
            boolean hasAllFeatureTypes = harbor.terrain().features().stream().anyMatch(feature -> "path".equals(feature.type()))
                    && harbor.terrain().features().stream().anyMatch(feature -> "ellipse_flat".equals(feature.type()))
                    && harbor.terrain().features().stream().anyMatch(feature -> "ellipse_rise".equals(feature.type()))
                    && harbor.terrain().features().stream().anyMatch(feature -> "basin".equals(feature.type()));
            check.expect(hasAllFeatureTypes, "港地形が4種のデータfeatureだけで組まれる");
            for (TerrainFeature feature : harbor.terrain().features()) {
                if ("path".equals(feature.type())) {
                    check.expect(routeIds.contains(feature.route()), "地形path featureが既知navigation routeを参照する: " + feature.route());
                } else {
                    check.expect(harbor.anchor(feature.anchor()) != null, "地形ellipse/basin featureが既知anchorを参照する: " + feature.anchor());
                }
            }
            double mainlineLength = routeLength(harbor, navigation, "mainline");
            TheUnderstory.LOGGER.info("[VS-52] mainline length={}", format(mainlineLength));
            check.expect(mainlineLength >= 250.0 && mainlineLength <= 400.0,
                    "第2章主軸の水平距離が250〜400m帯へ入る");
            ReefConnection crossing = crossing();
            check.expect(crossing != null && "banked_bridge_flow".equals(crossing.connectionType()),
                    "moon_forest_to_unread_harborのbanked_bridge_flowを配置表から読める");
            verifySeedSeparation();
        }

        private void prepareChunks() {
            ReefLayoutDefinition harbor = harbor();
            NavigationRouteContent.NavigationRoute navigation = NavigationRouteContent.routes().get("unread_harbor");
            if (harbor != null && navigation != null) {
                for (NavigationRouteContent.RoutePath path : navigation.paths()) {
                    if ("mainline".equals(path.id())) {
                        mainlinePoints.addAll(routePoints(harbor, path, 2.0));
                    }
                    for (PathPoint point : routePoints(harbor, path, 8.0)) {
                        addChunkNear(point.x(), point.z());
                    }
                }
            }
            ReefConnection crossing = crossing();
            if (crossing != null) {
                crossingPoints.addAll(connectionPoints(crossing, 2.0));
                for (PathPoint point : connectionPoints(crossing, 8.0)) {
                    addChunkNear(point.x(), point.z());
                }
            }
            for (int[] point : new int[][]{{452, -142}, {486, -154}, {524, -190}, {538, -207}, {700, -170}}) {
                addChunkNear(point[0], point[1]);
            }
        }

        private void addChunkNear(double x, double z) {
            for (int dx = -8; dx <= 8; dx += 16) {
                for (int dz = -8; dz <= 8; dz += 16) {
                    int cx = ((int) Math.floor(x + dx)) >> 4;
                    int cz = ((int) Math.floor(z + dz)) >> 4;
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
                schedule(server, 1, this::verifyGeneratedTerrain);
                return;
            }
            try {
                level.getChunkSource().getChunkFuture(pos.x, pos.z, ChunkStatus.FULL, true)
                        .whenComplete((result, error) -> server.execute(() -> {
                            if (error != null || result == null || !result.isSuccess()) {
                                check.expect(false, "港検証チャンクを生成できる");
                            }
                            schedule(server, 1, this::requestNextChunk);
                        }));
            } catch (Exception e) {
                check.expect(false, "港検証チャンクの生成要求が例外なく行える");
                schedule(server, 1, this::requestNextChunk);
            }
        }

        private void verifyGeneratedTerrain() {
            verifyMainlineWalkable();
            verifyAnchorHeights();
            verifyBiomesAndSurface();
            verifyCrossingWalkable();
            verifyLegacyGoldenPoints();
            finish();
        }

        private void verifyMainlineWalkable() {
            check.expect(mainlinePoints.size() >= 100, "主軸の中心線を2m間隔で検証できる");
            int walkable = 0;
            int maxStep = 0;
            Surface previous = null;
            for (PathPoint point : mainlinePoints) {
                Surface surface = surfaceAt((int) Math.round(point.x()), (int) Math.round(point.z()));
                boolean solid = surface != null && surface.solid() && surface.y() >= level.getSeaLevel() && surface.y() <= 76;
                if (solid) {
                    walkable++;
                }
                if (previous != null && solid && previous.solid()) {
                    maxStep = Math.max(maxStep, Math.abs(surface.y() - previous.y()));
                }
                previous = surface;
            }
            if (walkable != mainlinePoints.size() || maxStep > 1) {
                int logged = 0;
                Surface before = null;
                for (PathPoint point : mainlinePoints) {
                    int sx = (int) Math.round(point.x());
                    int sz = (int) Math.round(point.z());
                    Surface surface = surfaceAt(sx, sz);
                    boolean bad = surface == null || !surface.solid() || surface.y() < level.getSeaLevel() || surface.y() > 76
                            || (before != null && before.solid() && surface.solid() && Math.abs(surface.y() - before.y()) > 1);
                    if (bad && logged < 10) {
                        TheUnderstory.LOGGER.info("[VS-52] mainline bad sample x={} z={} surface={} skeleton={} block={}",
                                sx, sz, surface == null ? "null" : surface.y(), format(IslandSkeleton.heightAt(sx, sz)),
                                level.getBlockState(new BlockPos(sx, surface == null ? 64 : surface.y(), sz)));
                        logged++;
                    }
                    before = surface;
                }
                TheUnderstory.LOGGER.info("[VS-52] mainline walkable={}/{} maxStep={}", walkable, mainlinePoints.size(), maxStep);
            }
            check.expect(walkable == mainlinePoints.size(), "港主軸の中心線は全試料で水没しない");
            check.expect(maxStep <= 1, "港主軸の連続高低差は1ブロック以内");

            int widthChecks = 0;
            int widthPass = 0;
            for (int i = 4; i < mainlinePoints.size() - 4; i += 10) {
                PathPoint point = mainlinePoints.get(i);
                widthChecks++;
                boolean pass = true;
                for (int[] offset : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    Surface side = surfaceAt((int) Math.round(point.x()) + offset[0], (int) Math.round(point.z()) + offset[1]);
                    pass &= side != null && side.solid() && side.y() >= level.getSeaLevel();
                }
                if (pass) {
                    widthPass++;
                }
            }
            if (widthPass != widthChecks) {
                TheUnderstory.LOGGER.info("[VS-52] mainline widthPass={}/{}", widthPass, widthChecks);
            }
            check.expect(widthPass == widthChecks, "港主軸の中心線周辺は少なくとも3ブロック幅で歩ける");
        }

        private void verifyAnchorHeights() {
            ReefLayoutDefinition harbor = harbor();
            if (harbor == null) {
                return;
            }
            boolean inBand = true;
            boolean seated = true;
            for (String name : List.of("pier_cargo_mountain", "sorting_office", "harbor_town_center", "keeper_house", "lighthouse_base", "ship_boarding_point")) {
                LayoutAnchor anchor = harbor.anchor(name);
                if (anchor == null) {
                    inBand = false;
                    continue;
                }
                Position p = anchor.position();
                int surface = surfaceY(p.x(), p.z());
                double skeleton = IslandSkeleton.heightAt(p.x(), p.z());
                TheUnderstory.LOGGER.info("[VS-52] anchor {} surface={} skeleton={} anchorY={}", name, surface, format(skeleton), p.y());
                inBand &= surface >= 63 && surface <= 74;
                seated &= Math.abs(surface - skeleton) <= 5.5;
            }
            check.expect(inBand, "貨物・集配・港町・灯台・乗船点のanchor高さが設計帯へ入る");
            check.expect(seated, "港anchorの生成地形が骨格高さ場から大きく外れない");
            LayoutAnchor lighthouse = harbor.anchor("lighthouse_base");
            LayoutAnchor town = harbor.anchor("harbor_town_center");
            if (lighthouse != null && town != null) {
                check.expect(surfaceY(lighthouse.position().x(), lighthouse.position().z())
                                > surfaceY(town.position().x(), town.position().z()),
                        "灯台岬が港町より高い起伏を持つ");
            }
        }

        private void verifyBiomesAndSurface() {
            ReefLayoutDefinition harbor = harbor();
            check.expect(biomeAt(376, -80).is(UnderstoryBiomes.UNREAD_HARBOR), "島体falloff外の防波堤入口もunread_harbor biomeへ属する");
            check.expect(biomeAt(486, -154).is(UnderstoryBiomes.UNREAD_HARBOR), "港町がunread_harbor biomeになる");
            check.expect(biomeAt(524, -190).is(UnderstoryBiomes.UNREAD_HARBOR), "灯台岬がunread_harbor biomeになる");
            check.expect(biomeAt(700, -170).is(UnderstoryBiomes.UNDERSTORY_SEA), "港の外側海域はunderstory_sea biomeになる");

            BlockState breakwaterSurface = surfaceBlock(376, -80);
            check.expect(breakwaterSurface.is(Blocks.GRAVEL) || breakwaterSurface.is(Blocks.COARSE_DIRT)
                            || breakwaterSurface.is(Blocks.PACKED_MUD),
                    "防波堤入口の地表が港path材になる");
            BlockState townSurface = surfaceBlock(486, -154);
            check.expect(townSurface.is(Blocks.GRAVEL) || townSurface.is(Blocks.COARSE_DIRT)
                            || townSurface.is(Blocks.PACKED_MUD) || townSurface.is(Blocks.STONE),
                    "港の陸地地表が砂利・粗い土・固めた泥・古い石の系統になる");
            check.expect(!townSurface.is(Blocks.GRASS_BLOCK), "港の地表を草ブロックへ塗らない");
            LayoutAnchor basinAnchor = harbor.anchor("harbor_basin_center");
            check.expect(basinAnchor != null, "港湾部basin anchorが存在する");
            if (basinAnchor == null) {
                return;
            }
            int basinX = basinAnchor.position().x();
            int basinZ = basinAnchor.position().z();
            int basinY = surfaceY(basinX, basinZ);
            BlockState basinSurface = surfaceBlock(basinX, basinZ);
            TheUnderstory.LOGGER.info("[VS-52] harbor basin x={} z={} surface={} block={} skeleton={}", basinX, basinZ, basinY, basinSurface,
                    format(IslandSkeleton.heightAt(basinX, basinZ)));
            check.expect(basinY < level.getSeaLevel(), "港湾部のbasinが水面下へ落ちる");
            check.expect(basinSurface.is(Blocks.SAND) || basinSurface.is(Blocks.GRAVEL),
                    "港湾部の水中地表は砂・砂利のままになる");
        }

        private void verifyCrossingWalkable() {
            ReefConnection crossing = crossing();
            check.expect(!crossingPoints.isEmpty(), "月の林→港の接続中心線を2m間隔で検証できる");
            if (crossing == null || crossingPoints.isEmpty()) {
                return;
            }
            int walkable = 0;
            int maxStep = 0;
            Surface previous = null;
            for (PathPoint point : crossingPoints) {
                Surface surface = surfaceAt((int) Math.round(point.x()), (int) Math.round(point.z()));
                boolean solid = surface != null && surface.solid() && surface.y() >= level.getSeaLevel() && surface.y() <= 74;
                if (solid) {
                    walkable++;
                }
                if (previous != null && solid && previous.solid()) {
                    maxStep = Math.max(maxStep, Math.abs(surface.y() - previous.y()));
                }
                previous = surface;
            }
            if (walkable != crossingPoints.size() || maxStep > 1) {
                Surface before = null;
                int logged = 0;
                for (PathPoint point : crossingPoints) {
                    int sx = (int) Math.round(point.x());
                    int sz = (int) Math.round(point.z());
                    Surface surface = surfaceAt(sx, sz);
                    boolean bad = surface == null || !surface.solid() || surface.y() < level.getSeaLevel() || surface.y() > 74
                            || (before != null && before.solid() && surface.solid() && Math.abs(surface.y() - before.y()) > 1);
                    if (bad && logged < 10) {
                        TheUnderstory.LOGGER.info("[VS-52] crossing bad sample x={} z={} surface={} skeleton={} block={}",
                                sx, sz, surface == null ? "null" : surface.y(), format(IslandSkeleton.heightAt(sx, sz)),
                                level.getBlockState(new BlockPos(sx, surface == null ? 64 : surface.y(), sz)));
                        logged++;
                    }
                    before = surface;
                }
                TheUnderstory.LOGGER.info("[VS-52] crossing walkable={}/{} maxStep={}", walkable, crossingPoints.size(), maxStep);
            }
            check.expect(walkable == crossingPoints.size(), "月の林から港入口までの中心線は全試料で水没しない");
            check.expect(maxStep <= 1, "月の林→港接続の連続高低差は1ブロック以内");
            PathPoint middle = crossingPoints.get(crossingPoints.size() / 2);
            int middleX = (int) Math.round(middle.x());
            int middleZ = (int) Math.round(middle.z());
            check.expect(IslandSkeleton.bankedConnectionDistance(crossing, middleX, middleZ) <= 4.0,
                    "月の林→港接続の検証が配置表の中心線を追っている");
        }

        private void verifyLegacyGoldenPoints() {
            check.expect(biomeAt(-78, 8).is(UnderstoryBiomes.DRIFT_BEACH), "漂着浜代表点のbiome goldenを維持する");
            check.expect(biomeAt(286, 33).is(UnderstoryBiomes.MOON_FOREST), "月の林代表点のbiome goldenを維持する");
            check.expect(biomeAt(317, 114).is(UnderstoryBiomes.MOON_FOREST), "月下の小島代表点のbiome goldenを維持する");
            BlockState beachSurface = surfaceBlock(25, -120);
            BlockState forestSurface = surfaceBlock(300, 20);
            check.expect(beachSurface.is(Blocks.SAND) || beachSurface.is(Blocks.GRAVEL), "漂着浜代表点の地表材goldenを維持する");
            TheUnderstory.LOGGER.info("[VS-52] forest golden surface={} y={}", forestSurface, surfaceY(300, 20));
            check.expect(forestSurface.is(Blocks.GRASS_BLOCK) || forestSurface.is(Blocks.PODZOL), "月の林代表点の地表材goldenを維持する");
            check.expect(IslandSkeleton.heightAt(25, -120) > 62.0 && IslandSkeleton.heightAt(286, 33) > 64.0,
                    "Chapter 0/1代表点の骨格高さgoldenを維持する");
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
                int changed = 0;
                int textureChanged = 0;
                boolean sameSeedStable = true;
                boolean skeletonSeedInvariant = true;
                for (int[] xyz : new int[][]{{486, 66, -154}, {524, 70, -190}, {452, 62, -142}, {25, 66, -120}, {286, 66, 33}}) {
                    DensityFunction.FunctionContext context = context(xyz[0], xyz[1], xyz[2]);
                    double difference = Math.abs(seed1.router().finalDensity().compute(context)
                            - seed2.router().finalDensity().compute(context));
                    if (difference > 1.0E-5) {
                        changed++;
                    }
                    sameSeedStable &= seed1.router().finalDensity().compute(context)
                            == seed1Again.router().finalDensity().compute(context);
                    skeletonSeedInvariant &= seed1.router().initialDensityWithoutJaggedness().compute(context)
                            == seed2.router().initialDensityWithoutJaggedness().compute(context);
                    if (Math.abs(ReefSurfaceRuleSource.textureValue(seed1, xyz[0], xyz[2])
                            - ReefSurfaceRuleSource.textureValue(seed2, xyz[0], xyz[2])) > 1.0E-5) {
                        textureChanged++;
                    }
                }
                check.expect(sameSeedStable, "同じシードの密度場は同じ座標で同じ値を返す");
                check.expect(skeletonSeedInvariant, "港を含む骨格密度はシードで変わらない");
                check.expect(changed >= 3, "港を含む肌ノイズはシードで変わる");
                check.expect(textureChanged >= 3, "港を含む地表材ノイズはシードで変わる");
            } catch (Exception e) {
                check.expect(false, "港のシード別検証が例外なく実行できる");
                TheUnderstory.LOGGER.warn("[VS-52] seed verification failed", e);
            }
        }

        private void finish() {
            check.finish("vs52");
        }

        private int surfaceY(int x, int z) {
            level.getChunkSource().getChunk(x >> 4, z >> 4, true);
            return level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z) - 1;
        }

        private BlockState surfaceBlock(int x, int z) {
            return level.getBlockState(new BlockPos(x, surfaceY(x, z), z));
        }

        private net.minecraft.core.Holder<Biome> biomeAt(int x, int z) {
            return level.getNoiseBiome(x >> 2, 64 >> 2, z >> 2);
        }

        private record Surface(int y, boolean solid) {
        }

        private Surface surfaceAt(int x, int z) {
            int y = surfaceY(x, z);
            BlockState state = level.getBlockState(new BlockPos(x, y, z));
            return new Surface(y, VerificationWorld.isTerrainSurfaceBlock(state) || state.is(Blocks.PACKED_MUD));
        }
    }

    private record PathPoint(double x, double z) {
    }

    private static ReefConnection crossing() {
        ReefLayoutDefinition moon = UnderstoryContentManager.reefLayout(MOON_FOREST);
        if (moon == null) {
            return null;
        }
        for (ReefConnection connection : moon.connections()) {
            if ("moon_forest_to_unread_harbor".equals(connection.id())) {
                return connection;
            }
        }
        return null;
    }

    private static double routeLength(ReefLayoutDefinition layout, NavigationRouteContent.NavigationRoute navigation, String routeId) {
        for (NavigationRouteContent.RoutePath path : navigation.paths()) {
            if (path.id().equals(routeId)) {
                double length = 0.0;
                List<PathPoint> points = routePoints(layout, path, 1.0);
                for (int i = 1; i < points.size(); i++) {
                    length += Math.hypot(points.get(i).x() - points.get(i - 1).x(), points.get(i).z() - points.get(i - 1).z());
                }
                return length;
            }
        }
        return 0.0;
    }

    private static List<PathPoint> routePoints(ReefLayoutDefinition layout, NavigationRouteContent.RoutePath path, double spacing) {
        List<Position> positions = new ArrayList<>();
        for (String anchorName : path.anchors()) {
            LayoutAnchor anchor = layout.anchor(anchorName);
            if (anchor != null) {
                positions.add(anchor.position());
            }
        }
        List<PathPoint> points = new ArrayList<>();
        for (int i = 0; i + 1 < positions.size(); i++) {
            Position a = positions.get(i);
            Position b = positions.get(i + 1);
            double length = Math.hypot(b.x() - a.x(), b.z() - a.z());
            int steps = Math.max(1, (int) Math.ceil(length / spacing));
            for (int step = 0; step < steps; step++) {
                double t = step / (double) steps;
                points.add(new PathPoint(a.x() + (b.x() - a.x()) * t, a.z() + (b.z() - a.z()) * t));
            }
        }
        if (!positions.isEmpty()) {
            Position last = positions.get(positions.size() - 1);
            points.add(new PathPoint(last.x(), last.z()));
        }
        return points;
    }

    private static List<PathPoint> connectionPoints(ReefConnection connection, double spacing) {
        List<Position> positions = new ArrayList<>();
        positions.add(connection.fromPosition());
        positions.addAll(connection.waypoints());
        positions.add(connection.toPosition());
        List<PathPoint> points = new ArrayList<>();
        for (int i = 0; i + 1 < positions.size(); i++) {
            Position a = positions.get(i);
            Position b = positions.get(i + 1);
            double length = Math.hypot(b.x() - a.x(), b.z() - a.z());
            int steps = Math.max(1, (int) Math.ceil(length / spacing));
            for (int step = 0; step < steps; step++) {
                double t = step / (double) steps;
                points.add(new PathPoint(a.x() + (b.x() - a.x()) * t, a.z() + (b.z() - a.z()) * t));
            }
        }
        Position last = positions.get(positions.size() - 1);
        points.add(new PathPoint(last.x(), last.z()));
        return points;
    }

    private static DensityFunction.FunctionContext context(int x, int y, int z) {
        record Context(int blockX, int blockY, int blockZ) implements DensityFunction.FunctionContext {
        }
        return new Context(x, y, z);
    }

    private static String format(double value) {
        return String.format(java.util.Locale.ROOT, "%.2f", value);
    }
}
