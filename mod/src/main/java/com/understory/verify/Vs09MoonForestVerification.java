package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.worldgen.IslandSkeleton;
import com.understory.worldgen.ReefSurfaceRuleSource;
import com.understory.worldgen.UnderstoryLevelStems;
import com.understory.worldgen.UnderstoryNoiseSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.WallBlock;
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

/** VS-09 自動検証——月の林の場所系列骨格、摘み取りの丘、月下の小島を確認する。 */
public final class Vs09MoonForestVerification {
    private static final ResourceLocation MOON_FOREST = id("moon_forest");
    private static final ResourceLocation MOONLIT_ISLET = id("moonlit_islet");
    private static final List<String> CRITICAL_ROUTE = List.of(
            "letter_path_entrance",
            "approach_path",
            "unwritten_orchard",
            "moon_view_hut",
            "moon_reading_hill",
            "picking_hill");
    private static final List<String> WALKING_ROUTE = List.of(
            "letter_path_entrance",
            "approach_path",
            "main_turn_before_orchard",
            "unwritten_orchard",
            "main_turn_before_hut",
            "moon_view_hut",
            "main_turn_before_reading",
            "moon_reading_hill",
            "picking_hill");

    private Vs09MoonForestVerification() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, path);
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs09verify", "false"))) {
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
        private final VerificationChecker check = new VerificationChecker("VS-09", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
        private final Queue<ChunkPos> chunks = new ArrayDeque<>();
        private final Set<Long> chunkKeys = new HashSet<>();
        private final List<PathPoint> routePoints = new ArrayList<>();

        private VerificationState(MinecraftServer server) {
            this.server = server;
            this.level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        }

        private void prepare() {
            ReefLayoutDefinition forest = forest();
            if (forest == null) {
                return;
            }
            buildRoutePoints(forest);
            for (PathPoint point : routePoints) {
                addChunkNear(point.x(), point.z());
            }
            for (String name : List.of(
                    "letter_path_entrance", "approach_path", "unwritten_orchard", "moon_view_hut",
                    "moon_reading_hill", "picking_hill", "twice_discarded_storage", "predecessor_camp")) {
                LayoutAnchor anchor = forest.anchor(name);
                if (anchor != null) {
                    addChunkNear(anchor.position().x(), anchor.position().z());
                }
            }
            LayoutAnchor arena = forest.anchor("picking_hill");
            if (arena != null) {
                for (int angle = 0; angle < 360; angle += 20) {
                    double radians = Math.toRadians(angle);
                    for (double radius : new double[]{30.0, 37.0, 43.0}) {
                        addChunkNear(
                                arena.position().x() + Math.cos(radians) * radius,
                                arena.position().z() + Math.sin(radians) * radius);
                    }
                }
            }
            ReefLayoutDefinition islet = islet();
            if (islet != null) {
                for (String name : List.of("islet_shallow_landing", "moonlit_trial_hollow")) {
                    LayoutAnchor anchor = islet.anchor(name);
                    if (anchor != null) {
                        addChunkNear(anchor.position().x(), anchor.position().z());
                    }
                }
            }
            if (forest != null && !forest.spaces().isEmpty()) {
                var space = forest.spaces().getFirst();
                addChunkNear(space.center().x(), space.center().z());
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
                                check.expect(false, "月の林検証チャンクを生成できる");
                            }
                            schedule(server, 1, this::requestNextChunk);
                        }));
            } catch (Exception e) {
                check.expect(false, "月の林検証チャンクの生成要求が例外なく行える");
                schedule(server, 1, this::requestNextChunk);
            }
        }

        private void verify() {
            check.expect(level != null, "国次元が VS-09 検証用に登録される");
            ReefLayoutDefinition forest = forest();
            ReefLayoutDefinition islet = islet();
            check.expect(forest != null, "月の林の slice_layout を配置表から読める");
            check.expect(islet != null, "月下の小島の slice_layout を配置表から読める");
            if (forest == null) {
                finish();
                return;
            }
            verifyLayout(forest);
            verifyAnchorSeating(forest);
            verifyDistancesAndRoute(forest);
            verifyArena(forest);
            verifySightlineAndBranches(forest);
            if (islet != null) {
                verifyIslet(forest, islet);
            }
            verifySeedSeparation();
            finish();
        }

        private void verifyLayout(ReefLayoutDefinition forest) {
            boolean critical = true;
            boolean sequence = true;
            int expectedSequence = 1;
            for (String name : CRITICAL_ROUTE) {
                LayoutAnchor anchor = forest.anchor(name);
                critical &= anchor != null && "critical_path".equals(anchor.kind());
                if (anchor != null) {
                    sequence &= anchor.sequence() == expectedSequence++;
                }
            }
            check.expect(critical && sequence, "CP6地点が critical_path の順序どおり配置表にある");
            check.expect(forest.anchor("twice_discarded_storage") != null
                            && forest.anchor("predecessor_camp") != null,
                    "補助地点の物置・前任の露営が配置表にある");
            check.expect("swim_shallows".equals(forest.connections().isEmpty() ? "" : forest.connections().getFirst().connectionType()),
                    "月下の小島への接続は徒歩橋でなく浅瀬として配置表にある");
        }

        private void verifyAnchorSeating(ReefLayoutDefinition forest) {
            boolean seated = true;
            boolean heightsMatch = true;
            List<String> names = new ArrayList<>(CRITICAL_ROUTE);
            names.addAll(List.of("twice_discarded_storage", "predecessor_camp"));
            for (String name : names) {
                LayoutAnchor anchor = forest.anchor(name);
                if (anchor == null) {
                    seated = false;
                    continue;
                }
                Position p = anchor.position();
                Surface ground = groundAt(p.x(), p.z());
                double skeleton = IslandSkeleton.heightAt(p.x(), p.z());
                TheUnderstory.LOGGER.info("[VS-09] anchor {} ground={} skeleton={} anchorY={}",
                        name, ground == null ? -1 : ground.y(), format(skeleton), p.y());
                seated &= ground != null && ground.y() >= 62;
                heightsMatch &= ground != null && Math.abs(ground.y() - p.y()) <= 2;
            }
            check.expect(seated, "CP6・物置・露営が水面下へ崩れない地面へ乗る");
            check.expect(heightsMatch, "各地点の生成標高が配置表の標高と一致する");
        }

        private void verifyDistancesAndRoute(ReefLayoutDefinition forest) {
            boolean distancesInBand = true;
            double total = 0.0;
            for (int i = 0; i + 1 < CRITICAL_ROUTE.size(); i++) {
                LayoutAnchor a = forest.anchor(CRITICAL_ROUTE.get(i));
                LayoutAnchor b = forest.anchor(CRITICAL_ROUTE.get(i + 1));
                if (a == null || b == null) {
                    distancesInBand = false;
                    continue;
                }
                double distance = a.position().horizontalDistanceTo(b.position());
                total += distance;
                distancesInBand &= distance >= 30.0 && distance <= 60.0;
                TheUnderstory.LOGGER.info("[VS-09] cp distance {}->{} = {}", CRITICAL_ROUTE.get(i), CRITICAL_ROUTE.get(i + 1), format(distance));
            }
            check.expect(distancesInBand, "CP6の場所間距離は正典目安30〜60Bに収まる");
            TheUnderstory.LOGGER.info("[VS-09] cp total walking distance={}", format(total));
            check.expect(total >= 150.0 && total <= 250.0, "CP6の総歩距は正典目安150〜250mに収まる");

            int walkable = 0;
            int maxUpStep = 0;
            int maxDrop = 0;
            int worstUpX = 0;
            int worstUpZ = 0;
            Integer previousY = null;
            for (PathPoint point : routePoints) {
                Surface ground = walkableGroundAt((int) Math.round(point.x()), (int) Math.round(point.z()), point.y());
                if (ground != null && ground.y() >= 62) {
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
            check.expect(walkable == routePoints.size(), "CP6の主軸は全試料で歩ける地面を持つ");
            TheUnderstory.LOGGER.info("[VS-09] critical route walk: samples={} maxUpStep={} maxDrop={} worstUp=({}, {})",
                    routePoints.size(), maxUpStep, maxDrop, worstUpX, worstUpZ);
            check.expect(maxUpStep <= 1 && maxDrop <= 3, "CP6の高低差は通常の徒歩で越えられる");
            logRoute(routePoints);
        }

        private void verifyArena(ReefLayoutDefinition forest) {
            LayoutAnchor arena = forest.anchor("picking_hill");
            LayoutAnchor hill = forest.anchor("moon_reading_hill");
            if (arena == null || hill == null) {
                check.expect(false, "摘み取りの丘検証に必要なアンカーが揃う");
                return;
            }
            Surface floor = groundAt(arena.position().x(), arena.position().z());
            check.expect(floor != null && Math.abs(floor.y() - arena.position().y()) <= 1,
                    "アリーナ中心は配置表の高さへ着座する");
            if (floor == null) {
                return;
            }
            int[] openRadii = new int[16];
            StringBuilder openRadiusLog = new StringBuilder();
            for (int direction = 0; direction < 16; direction++) {
                double angle = Math.PI * 2.0 * direction / 16.0;
                int openRadius = 0;
                for (int radius = 0; radius <= 42; radius++) {
                    int x = arena.position().x() + (int) Math.round(Math.cos(angle) * radius);
                    int z = arena.position().z() + (int) Math.round(Math.sin(angle) * radius);
                    Surface ground = groundAt(x, z);
                    if (ground == null || Math.abs(ground.y() - floor.y()) > 1) {
                        break;
                    }
                    openRadius = radius;
                }
                openRadii[direction] = openRadius;
                if (openRadiusLog.length() > 0) {
                    openRadiusLog.append(' ');
                }
                openRadiusLog.append(direction * 22).append(':').append(openRadius);
            }
            TheUnderstory.LOGGER.info("[VS-09] arena open radii by direction: {}", openRadiusLog);
            int minimumDiameter = Integer.MAX_VALUE;
            int maximumDiameter = 0;
            // 外周壁の内側だけを戦闘盤とみなし、月読みの丘側の入口坂を直径へ含めない。
            int wallInnerRadius = 34;
            for (int direction = 0; direction < 8; direction++) {
                int combatRadius = Math.min(openRadii[direction], wallInnerRadius);
                int oppositeCombatRadius = Math.min(openRadii[direction + 8], wallInnerRadius);
                int diameter = combatRadius + oppositeCombatRadius;
                minimumDiameter = Math.min(minimumDiameter, diameter);
                maximumDiameter = Math.max(maximumDiameter, diameter);
            }
            TheUnderstory.LOGGER.info("[VS-09] arena open diameters: min={} max={} floorY={}",
                    minimumDiameter, maximumDiameter, floor.y());
            check.expect(minimumDiameter >= 60 && maximumDiameter <= 70,
                    "摘み取りの丘は直径60〜70m程度の開けた戦闘盤を持つ");

            double entranceAngle = Math.atan2(
                    hill.position().z() - arena.position().z(),
                    hill.position().x() - arena.position().x());
            int wallSamples = 0;
            int highWallSamples = 0;
            int entranceSamples = 0;
            int entranceOpenSamples = 0;
            for (int angleDegree = 0; angleDegree < 360; angleDegree += 10) {
                double angle = Math.toRadians(angleDegree);
                int x = arena.position().x() + (int) Math.round(Math.cos(angle) * 37.0);
                int z = arena.position().z() + (int) Math.round(Math.sin(angle) * 37.0);
                Surface ground = groundAt(x, z);
                if (ground == null) {
                    continue;
                }
                double difference = Math.abs(wrapAngle(angle - entranceAngle));
                if (difference <= Math.toRadians(20.0)) {
                    entranceSamples++;
                    if (ground.y() <= floor.y() + 2) {
                        entranceOpenSamples++;
                    }
                } else {
                    wallSamples++;
                    if (ground.y() >= floor.y() + 2) {
                        highWallSamples++;
                    }
                }
            }
            TheUnderstory.LOGGER.info("[VS-09] arena wall: high={}/{} entranceOpen={}/{} floorY={} ring={}",
                    highWallSamples, wallSamples, entranceOpenSamples, entranceSamples, floor.y(), arenaRingLog(arena.position(), floor.y()));
            check.expect(wallSamples > 0 && highWallSamples >= wallSamples * 0.85,
                    "摘み取りの丘の外周は地形の壁で締められる");
            check.expect(entranceSamples > 0 && entranceOpenSamples >= entranceSamples * 0.6,
                    "月読みの丘側にはアリーナへ入る地形の欠け口が残る");
        }

        private void verifySightlineAndBranches(ReefLayoutDefinition forest) {
            LayoutAnchor hut = forest.anchor("moon_view_hut");
            LayoutAnchor storage = forest.anchor("twice_discarded_storage");
            LayoutAnchor hill = forest.anchor("moon_reading_hill");
            LayoutAnchor camp = forest.anchor("predecessor_camp");
            LayoutAnchor arena = forest.anchor("picking_hill");
            if (hut == null || storage == null || hill == null || camp == null || arena == null) {
                check.expect(false, "枝部屋・開示点検証に必要なアンカーが揃う");
                return;
            }
            int blocked = lineOfSightBlockedSamples(hill.position(), arena.position());
            TheUnderstory.LOGGER.info("[VS-09] moon-reading sightline blockedSamples={}", blocked);
            check.expect(blocked <= 2, "月読みの丘から摘み取りの丘の戦闘盤が見通せる");

            Surface hutGround = groundAt(hut.position().x(), hut.position().z());
            Surface storageGround = groundAt(storage.position().x(), storage.position().z());
            check.expect(hutGround != null && storageGround != null
                            && Math.abs(storageGround.y() - storage.position().y()) <= 1,
                    "二度棄ての物置は小屋裏の小さな棚として着座する");
            check.expect(storage.position().z() < hut.position().z(),
                    "物置は小屋の裏手へ配置される");

            Surface hillGround = groundAt(hill.position().x(), hill.position().z());
            Surface campGround = groundAt(camp.position().x(), camp.position().z());
            check.expect(hillGround != null && campGround != null
                            && hillGround.y() - campGround.y() >= 2,
                    "前任の露営は月読みの丘の裏側の低い棚へ隠れる");
        }

        private void verifyIslet(ReefLayoutDefinition forest, ReefLayoutDefinition islet) {
            LayoutAnchor edge = forest.anchor("west_shallows_edge");
            LayoutAnchor landing = islet.anchor("islet_shallow_landing");
            LayoutAnchor hollow = islet.anchor("moonlit_trial_hollow");
            if (edge == null || landing == null || hollow == null) {
                check.expect(false, "月下の小島検証に必要なアンカーが揃う");
                return;
            }
            Surface landingGround = groundAt(landing.position().x(), landing.position().z());
            Surface hollowGround = groundAt(hollow.position().x(), hollow.position().z());
            TheUnderstory.LOGGER.info("[VS-09] islet anchors: landing={} hollow={} landingSkeleton={} hollowSkeleton={} landingGrid={}",
                    landingGround == null ? -1 : landingGround.y(), hollowGround == null ? -1 : hollowGround.y(),
                    format(IslandSkeleton.heightAt(landing.position().x(), landing.position().z())),
                    format(IslandSkeleton.heightAt(hollow.position().x(), hollow.position().z())),
                    isletLandingGridLog(landing.position()));
            check.expect(landingGround != null && landingGround.y() >= 52 && landingGround.y() < level.getSeaLevel(),
                    "月下の小島の着岸棚は泳げる浅瀬へ残る");
            check.expect(hollowGround != null && hollowGround.y() >= level.getSeaLevel() - 1,
                    "月下の小島の小試練窪みは浅瀬へ沈み切らない");

            Surface shallowFloor = forest.spaces().isEmpty()
                    ? null
                    : groundAt(forest.spaces().getFirst().center().x(), forest.spaces().getFirst().center().z());
            check.expect(shallowFloor != null && shallowFloor.y() >= 55 && shallowFloor.y() < level.getSeaLevel(),
                    "本島と小島の間は深海域より浅い泳げる浅瀬になる");
            int waterGapSamples = 0;
            int swimmableSamples = 0;
            int samples = 0;
            for (int step = 1; step < 12; step++) {
                double t = step / 12.0;
                int x = (int) Math.round(edge.position().x() + (landing.position().x() - edge.position().x()) * t);
                int z = (int) Math.round(edge.position().z() + (landing.position().z() - edge.position().z()) * t);
                Surface ground = groundAt(x, z);
                if (ground != null) {
                    samples++;
                    if (ground.y() < level.getSeaLevel()) {
                        waterGapSamples++;
                    }
                    if (ground.y() >= level.getSeaLevel() - 2 && ground.y() < level.getSeaLevel()) {
                        swimmableSamples++;
                    }
                }
            }
            double routeDx = landing.position().x() - edge.position().x();
            double routeDz = landing.position().z() - edge.position().z();
            double routeLength = Math.hypot(routeDx, routeDz);
            double lateralX = routeLength <= 0.0 ? 0.0 : -routeDz / routeLength;
            double lateralZ = routeLength <= 0.0 ? 0.0 : routeDx / routeLength;
            int lateralSamples = 0;
            int lateralSwimmableSamples = 0;
            int paleSandSamples = 0;
            for (int step = 4; step <= 8; step++) {
                double t = step / 12.0;
                double centerX = edge.position().x() + routeDx * t;
                double centerZ = edge.position().z() + routeDz * t;
                for (int lateral : new int[]{-8, 0, 8}) {
                    int x = (int) Math.round(centerX + lateralX * lateral);
                    int z = (int) Math.round(centerZ + lateralZ * lateral);
                    Surface ground = groundAt(x, z);
                    if (ground == null) {
                        continue;
                    }
                    lateralSamples++;
                    if (ground.y() >= level.getSeaLevel() - 2 && ground.y() < level.getSeaLevel()) {
                        lateralSwimmableSamples++;
                        BlockState surface = level.getBlockState(new BlockPos(x, ground.y(), z));
                        if (surface.is(Blocks.SAND) || surface.is(Blocks.GRAVEL)) {
                            paleSandSamples++;
                        }
                    }
                }
            }
            TheUnderstory.LOGGER.info("[VS-09] islet crossing: waterGap={}/{} swimmable={}/{} lateralSwimmable={}/{} paleSand={}",
                    waterGapSamples, samples, swimmableSamples, samples, lateralSwimmableSamples, lateralSamples, paleSandSamples);
            check.expect(waterGapSamples >= 3, "月下の小島は本島から浅瀬で隔てられた独立した小環礁になる");
            check.expect(swimmableSamples >= 8, "浅瀬経路の大半は息継ぎしやすい水深2以内へ残る");
            check.expect(lateralSwimmableSamples >= 12,
                    "浅瀬経路は中心線を8m外れても水深2以内へ残る");
            check.expect(paleSandSamples >= 8,
                    "浅瀬経路は水中から読める淡い砂帯として地表化される");

            int raisedRims = 0;
            StringBuilder rimLog = new StringBuilder();
            for (int[] offset : new int[][]{{10, 0}, {-10, 0}, {0, 9}, {0, -9}}) {
                Surface rim = groundAt(hollow.position().x() + offset[0], hollow.position().z() + offset[1]);
                if (rimLog.length() > 0) {
                    rimLog.append(' ');
                }
                rimLog.append(offset[0]).append(',').append(offset[1]).append(':')
                        .append(rim == null ? -1 : rim.y())
                        .append('/')
                        .append((int) Math.round(IslandSkeleton.heightAt(
                                hollow.position().x() + offset[0], hollow.position().z() + offset[1])));
                if (rim != null && hollowGround != null && rim.y() >= hollowGround.y() + 1) {
                    raisedRims++;
                }
            }
            TheUnderstory.LOGGER.info("[VS-09] islet hollow rim: {}", rimLog);
            check.expect(raisedRims >= 2, "小島の小試練窪みは周囲より低い地形として読める");
        }

        private void verifySeedSeparation() {
            try {
                NoiseGeneratorSettings settings = server.registryAccess()
                        .lookupOrThrow(Registries.NOISE_SETTINGS)
                        .getOrThrow(UnderstoryNoiseSettings.THE_UNDERSTORY_NOISE)
                        .value();
                HolderGetter<NormalNoise.NoiseParameters> noises = server.registryAccess().lookupOrThrow(Registries.NOISE);
                RandomState seed1 = RandomState.create(settings, noises, 31L);
                RandomState seed1Again = RandomState.create(settings, noises, 31L);
                RandomState seed2 = RandomState.create(settings, noises, 32L);
                boolean sameSeedStable = true;
                boolean skeletonSeedInvariant = true;
                int skinChanged = 0;
                int textureChanged = 0;
                for (int[] xyz : new int[][]{{370, 70, -15}, {340, 72, 0}, {286, 66, 33}, {332, 63, 128}}) {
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
                check.expect(sameSeedStable, "同じシードでは月の林の骨格を含む密度場が同じ");
                check.expect(skeletonSeedInvariant, "月の林と小島の骨格はシードで変わらない");
                check.expect(skinChanged >= 2, "月の林の肌ノイズはシードで変わる");
                check.expect(textureChanged >= 2, "月の林の地表材ノイズはシードで変わる");
            } catch (Exception e) {
                check.expect(false, "シード分離検証が例外なく実行できる");
                TheUnderstory.LOGGER.warn("[VS-09] seed separation verification failed", e);
            }
        }

        private void buildRoutePoints(ReefLayoutDefinition forest) {
            List<Position> positions = new ArrayList<>();
            for (String name : WALKING_ROUTE) {
                LayoutAnchor anchor = forest.anchor(name);
                if (anchor == null) {
                    return;
                }
                positions.add(anchor.position());
            }
            for (int i = 0; i + 1 < positions.size(); i++) {
                Position a = positions.get(i);
                Position b = positions.get(i + 1);
                double length = Math.hypot(b.x() - a.x(), b.z() - a.z());
                int steps = Math.max(1, (int) Math.ceil(length));
                for (int step = i == 0 ? 0 : 1; step <= steps; step++) {
                    double t = step / (double) steps;
                    routePoints.add(new PathPoint(
                            a.x() + (b.x() - a.x()) * t,
                            a.y() + (b.y() - a.y()) * t,
                            a.z() + (b.z() - a.z()) * t));
                }
            }
        }

        private int lineOfSightBlockedSamples(Position from, Position to) {
            Surface start = groundAt(from.x(), from.z());
            Surface end = groundAt(to.x(), to.z());
            if (start == null || end == null) {
                return 99;
            }
            double startEye = start.y() + 1.7;
            double endEye = end.y() + 1.2;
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

        private String isletLandingGridLog(Position center) {
            StringBuilder result = new StringBuilder();
            for (int dz = -4; dz <= 4; dz += 4) {
                if (result.length() > 0) {
                    result.append(" / ");
                }
                result.append('z').append(dz).append('=');
                for (int dx = -4; dx <= 4; dx += 2) {
                    if (dx > -4) {
                        result.append(' ');
                    }
                    Surface ground = groundAt(center.x() + dx, center.z() + dz);
                    result.append(ground == null ? -1 : ground.y())
                            .append('/')
                            .append((int) Math.round(IslandSkeleton.heightAt(center.x() + dx, center.z() + dz)));
                }
            }
            return result.toString();
        }

        private String arenaRingLog(Position center, int floorY) {
            StringBuilder result = new StringBuilder();
            for (int angle = 0; angle < 360; angle += 20) {
                if (result.length() > 0) {
                    result.append(' ');
                }
                double radians = Math.toRadians(angle);
                Surface ground = groundAt(
                        center.x() + (int) Math.round(Math.cos(radians) * 37.0),
                        center.z() + (int) Math.round(Math.sin(radians) * 37.0));
                result.append(angle).append(':').append(ground == null ? -1 : ground.y() - floorY);
            }
            return result.toString();
        }

        /**
         * 歩行路だけは地表地形に加えて小屋の床・階段などの歩ける人工面を見る。
         * 屋根を床と誤認しないよう、期待高さに近い露出面だけを採用する。
         */
        private Surface walkableGroundAt(int x, int z, double expectedY) {
            Surface best = null;
            double bestDistance = Double.MAX_VALUE;
            for (int y = 95; y >= 35; y--) {
                BlockPos pos = new BlockPos(x, y, z);
                BlockState state = level.getBlockState(pos);
                boolean artificialFloor = isArtificialFloor(state);
                if (state.isAir() || !state.getFluidState().isEmpty()
                        || (!artificialFloor && !isRouteSurface(state, pos))) {
                    continue;
                }
                BlockPos abovePos = pos.above();
                if (!artificialFloor && isRouteSurface(level.getBlockState(abovePos), abovePos)) {
                    continue;
                }
                double distance = Math.abs(y - expectedY);
                if (distance < bestDistance) {
                    best = new Surface(y);
                    bestDistance = distance;
                }
            }
            return bestDistance <= 2.5 ? best : groundAt(x, z);
        }

        private boolean isArtificialFloor(BlockState state) {
            if (!"minecraft".equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace())) {
                return false;
            }
            String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
            return path.contains("planks") || path.equals("stone_bricks")
                    || path.endsWith("_slab") || path.endsWith("_stairs");
        }

        private boolean isRouteSurface(BlockState state, BlockPos pos) {
            return !state.isAir()
                    && state.getFluidState().isEmpty()
                    && "minecraft".equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace())
                    && !(state.getBlock() instanceof WallBlock)
                    && !(state.getBlock() instanceof FenceBlock)
                    && !state.getCollisionShape(level, pos).isEmpty();
        }

        private Surface groundAt(int x, int z) {
            for (int y = 95; y >= 35; y--) {
                BlockState state = level.getBlockState(new BlockPos(x, y, z));
                if (VerificationWorld.isTerrainSurfaceBlock(state) && state.getFluidState().isEmpty()) {
                    return new Surface(y);
                }
            }
            return null;
        }

        private void logRoute(List<PathPoint> points) {
            StringBuilder route = new StringBuilder();
            for (int i = 0; i < points.size(); i += 10) {
                appendRoutePoint(route, points, i);
            }
            int lastIndex = points.size() - 1;
            if (lastIndex >= 0 && lastIndex % 10 != 0) {
                appendRoutePoint(route, points, lastIndex);
            }
            TheUnderstory.LOGGER.info("[VS-09] critical route log: samples={} route={}", points.size(), route);
        }

        private void appendRoutePoint(StringBuilder route, List<PathPoint> points, int index) {
            PathPoint point = points.get(index);
            Surface ground = walkableGroundAt((int) Math.round(point.x()), (int) Math.round(point.z()), point.y());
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

        private ReefLayoutDefinition forest() {
            return UnderstoryContentManager.reefLayout(MOON_FOREST);
        }

        private ReefLayoutDefinition islet() {
            return UnderstoryContentManager.reefLayout(MOONLIT_ISLET);
        }

        private void finish() {
            TheUnderstory.LOGGER.info("[VS-09] verification end: pass={} fail={}", check.pass, check.fail);
            if (Boolean.parseBoolean(System.getProperty("understory.vs09halt", "true"))) {
                VerificationChecker.haltServerIfGloballyEnabled(server);
            }
        }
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

    private static DensityFunction.FunctionContext context(int x, int y, int z) {
        record Context(int blockX, int blockY, int blockZ) implements DensityFunction.FunctionContext {
        }
        return new Context(x, y, z);
    }

    private static String format(double value) {
        return String.format(java.util.Locale.ROOT, "%.2f", value);
    }

    private record PathPoint(double x, double y, double z) {
    }

    private record Surface(int y) {
    }

}
