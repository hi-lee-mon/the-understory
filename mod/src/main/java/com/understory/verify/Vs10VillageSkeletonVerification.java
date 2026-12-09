package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.block.UnderstoryBlocks;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.LayoutRegion;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.discard.DiscardSiteService;
import com.understory.transfer.VillageCommonBinService;
import com.understory.world.SharedWorldStateData;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;

/**
 * VS-10 自動検証——浜の奥の村区画、建物用地、道、灯り、共同箱着座を確認する。
 * 実行：-Dunderstory.vs10verify=true
 */
public final class Vs10VillageSkeletonVerification {
    private static final ResourceLocation DRIFT_BEACH = id("drift_beach");
    private static final List<String> VILLAGE_ROUTE = List.of("communal_heap", "village_path", "village_center");
    private static final List<String> PLOTS = List.of(
            "village_archive_plot",
            "village_board_plot",
            "village_listening_plot",
            "village_forge_plot",
            "village_naming_plot",
            "village_visitor_plot",
            "village_farm_expansion_plot");
    private static final List<String> BUILDING_LIGHTS = List.of(
            "village_light_archive",
            "village_light_board",
            "village_light_listening",
            "village_light_forge",
            "village_light_naming",
            "village_light_visitor");

    private Vs10VillageSkeletonVerification() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, path);
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs10verify", "false"))) {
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
        private final List<PathPoint> villageRoutePoints = new ArrayList<>();
        private final Map<String, BlockPos> lanterns = new HashMap<>();

        private VerificationState(MinecraftServer server) {
            this.server = server;
            this.level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        }

        private void prepare() {
            ReefLayoutDefinition beach = beach();
            if (beach == null) {
                return;
            }
            buildRoutePoints(beach, VILLAGE_ROUTE, villageRoutePoints);
            for (PathPoint point : villageRoutePoints) {
                addChunkNear(point.x(), point.z());
            }
            LayoutAnchor center = beach.anchor("village_center");
            LayoutAnchor cape = beach.anchor("scenic_cape");
            if (center != null && cape != null) {
                for (int step = 0; step <= 18; step++) {
                    double t = step / 18.0;
                    addChunkNear(
                            cape.position().x() + (center.position().x() - cape.position().x()) * t,
                            cape.position().z() + (center.position().z() - cape.position().z()) * t);
                }
            }
            for (LayoutAnchor anchor : beach.anchors()) {
                if (anchor.name().startsWith("village_")) {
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
                                check.expect(false, "村区画検証チャンクを生成できる");
                            }
                            schedule(server, 1, this::requestNextChunk);
                        }));
            } catch (Exception e) {
                check.expect(false, "村区画検証チャンクの生成要求が例外なく行える");
                schedule(server, 1, this::requestNextChunk);
            }
        }

        private void verify() {
            check.expect(level != null, "国次元が VS-10 検証用に登録される");
            ReefLayoutDefinition beach = beach();
            check.expect(beach != null, "漂着浜の slice_layout を配置表から読める");
            if (beach == null) {
                finish();
                return;
            }
            verifyLayout(beach);
            verifyTerrainAndRoute(beach);
            verifyBuildingPlots(beach);
            verifySurfaceMaterials(beach);
            verifyLights(beach);
            verifySightlines(beach);
            verifyCommonBinAndVillageState();
            finish();
        }

        private void verifyLayout(ReefLayoutDefinition beach) {
            LayoutRegion region = null;
            for (LayoutRegion candidate : beach.regions()) {
                if ("village".equals(candidate.regionType())) {
                    region = candidate;
                }
            }
            check.expect(region != null, "村区画が漂着浜配置表の region として定義される");
            boolean plotsPresent = true;
            boolean lightsPresent = true;
            for (String name : PLOTS) {
                plotsPresent &= beach.anchor(name) != null;
            }
            for (String name : BUILDING_LIGHTS) {
                LayoutAnchor light = beach.anchor(name);
                lightsPresent &= light != null && "detail".equals(light.kind());
            }
            check.expect(plotsPresent, "中核棟と発展区画へ対応する建物用地アンカーが配置表にある");
            check.expect(lightsPresent, "複数棟へ対応する灯りアンカーが detail 種別で配置表にある");
            if (region != null) {
                boolean inside = true;
                for (String name : List.of("village_center", "village_common_bin", "village_archive_plot", "village_farm_expansion_plot")) {
                    LayoutAnchor anchor = beach.anchor(name);
                    inside &= anchor != null && contains(region, anchor.position());
                }
                check.expect(inside, "村中心・共同箱・建物用地は村区画 region の内側にある");
            }
            LayoutAnchor bin = beach.anchor("village_common_bin");
            check.expect(bin != null
                            && bin.position().x() == -80 && bin.position().y() == 65 && bin.position().z() == 12,
                    "村共同箱は配置表の確定座標へ置かれる");
        }

        private void verifyTerrainAndRoute(ReefLayoutDefinition beach) {
            LayoutAnchor heap = beach.anchor("communal_heap");
            LayoutAnchor center = beach.anchor("village_center");
            if (heap == null || center == null) {
                check.expect(false, "村への道検証に必要なアンカーが揃う");
                return;
            }
            boolean connected = true;
            for (int step = 0; step <= 32; step++) {
                int x = heap.position().x() + (center.position().x() - heap.position().x()) * step / 32;
                int z = heap.position().z() + (center.position().z() - heap.position().z()) * step / 32;
                Surface ground = terrainGroundAt(x, z);
                if (ground == null || ground.y() <= level.getSeaLevel()) {
                    connected = false;
                    break;
                }
            }
            check.expect(connected, "村区画は独立島にならず浜区画と地続きで繋がる");

            int walkable = 0;
            int maxUpStep = 0;
            int maxDrop = 0;
            Integer previousY = null;
            for (PathPoint point : villageRoutePoints) {
                Surface ground = terrainGroundAt((int) Math.round(point.x()), (int) Math.round(point.z()));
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
            TheUnderstory.LOGGER.info("[VS-10] village route walk: maxUpStep={} maxDrop={}", maxUpStep, maxDrop);
            check.expect(walkable == villageRoutePoints.size(), "共同堆積から村中心まで浜の奥の道が地形で繋がる");
            check.expect(maxUpStep <= 1 && maxDrop <= 3, "村への道は通常の徒歩で越えられる");
        }

        private void verifyBuildingPlots(ReefLayoutDefinition beach) {
            int flatPlots = 0;
            int seatedPlots = 0;
            for (String name : PLOTS) {
                LayoutAnchor plot = beach.anchor(name);
                if (plot == null) {
                    continue;
                }
                Surface center = terrainGroundAt(plot.position().x(), plot.position().z());
                if (center != null && Math.abs(center.y() - plot.position().y()) <= 1) {
                    seatedPlots++;
                }
                int min = Integer.MAX_VALUE;
                int max = Integer.MIN_VALUE;
                boolean missing = false;
                for (int dx = -2; dx <= 2; dx += 2) {
                    for (int dz = -2; dz <= 2; dz += 2) {
                        Surface ground = terrainGroundAt(plot.position().x() + dx, plot.position().z() + dz);
                        if (ground == null) {
                            missing = true;
                        } else {
                            min = Math.min(min, ground.y());
                            max = Math.max(max, ground.y());
                        }
                    }
                }
                if (!missing && max - min <= 1) {
                    flatPlots++;
                }
            }
            check.expect(seatedPlots == PLOTS.size(), "各建物用地は配置表の高さへ着座する");
            check.expect(flatPlots == PLOTS.size(), "各建物用地は構造物を載せられる平坦さを持つ");
        }

        private void verifySurfaceMaterials(ReefLayoutDefinition beach) {
            int routeSamples = 0;
            int routeDirt = 0;
            for (PathPoint point : villageRoutePoints) {
                int x = (int) Math.round(point.x());
                int z = (int) Math.round(point.z());
                Surface ground = terrainGroundAt(x, z);
                if (ground == null) {
                    continue;
                }
                routeSamples++;
                if (level.getBlockState(new BlockPos(x, ground.y(), z)).is(Blocks.COARSE_DIRT)) {
                    routeDirt++;
                }
            }
            check.expect(routeSamples > 0 && routeDirt >= routeSamples * 0.7,
                    "浜の奥から村への道は固めた土として視認できる");

            LayoutAnchor center = beach.anchor("village_center");
            if (center != null) {
                int grass = 0;
                int samples = 0;
                for (int[] offset : new int[][]{{-10, 0}, {-7, -11}, {-3, -14}, {13, 6}, {3, -10}}) {
                    int x = center.position().x() + offset[0];
                    int z = center.position().z() + offset[1];
                    Surface ground = terrainGroundAt(x, z);
                    if (ground != null) {
                        samples++;
                        if (level.getBlockState(new BlockPos(x, ground.y(), z)).is(Blocks.GRASS_BLOCK)) {
                            grass++;
                        }
                    }
                }
                check.expect(samples > 0 && grass >= samples - 1,
                        "村区画の地面は浜の砂地と分かれた温かい草地として読める");

                boolean submergedEdgeClean = true;
                for (LayoutRegion region : beach.regions()) {
                    if (!"village".equals(region.regionType())) {
                        continue;
                    }
                    int edgeX = region.origin().x() + 5;
                    int edgeZ = region.origin().z() + region.size().z() / 2;
                    Surface edgeGround = terrainGroundAt(edgeX, edgeZ);
                    if (edgeGround != null && edgeGround.y() < level.getSeaLevel()) {
                        BlockState edgeSurface = level.getBlockState(new BlockPos(edgeX, edgeGround.y(), edgeZ));
                        submergedEdgeClean &= !edgeSurface.is(Blocks.GRASS_BLOCK) && !edgeSurface.is(Blocks.COARSE_DIRT);
                    }
                }
                check.expect(submergedEdgeClean, "村区画の水没した縁で海底が草地化しない");
            }
        }

        private void verifyLights(ReefLayoutDefinition beach) {
            lanterns.clear();
            int totalLights = 0;
            int raisedLights = 0;
            for (LayoutAnchor anchor : beach.anchors()) {
                if (!anchor.name().startsWith("village_light_")) {
                    continue;
                }
                totalLights++;
                BlockPos lantern = findLantern(anchor.position());
                if (lantern != null) {
                    lanterns.put(anchor.name(), lantern);
                    Surface ground = terrainGroundAt(lantern.getX(), lantern.getZ());
                    if (ground != null && lantern.getY() - ground.y() >= 2) {
                        raisedLights++;
                    }
                }
            }
            int buildingLights = 0;
            for (String name : BUILDING_LIGHTS) {
                if (lanterns.containsKey(name)) {
                    buildingLights++;
                }
            }
            TheUnderstory.LOGGER.info("[VS-10] lights: total={} raised={} building={}", lanterns.size(), raisedLights, buildingLights);
            check.expect(totalLights >= 10 && lanterns.size() == totalLights,
                    "村の灯りは配置表の全灯りアンカーへ実光源として置かれる");
            check.expect(raisedLights == lanterns.size(),
                    "村の灯りは地面へ散らばるだけでなく高さを持って配置される");
            check.expect(buildingLights == BUILDING_LIGHTS.size(),
                    "灯りは複数棟へ対応する建物用地へ分散している");
        }

        private void verifySightlines(ReefLayoutDefinition beach) {
            LayoutAnchor cape = beach.anchor("scenic_cape");
            if (cape == null || lanterns.isEmpty()) {
                check.expect(false, "岬から村の灯りへの視線検証に必要な地点が揃う");
                return;
            }
            Surface capeGround = terrainGroundAt(cape.position().x(), cape.position().z());
            if (capeGround == null) {
                check.expect(false, "見晴らしの岬の地表を取得できる");
                return;
            }
            int clear = 0;
            for (BlockPos lantern : lanterns.values()) {
                if (lineOfSightClear(cape.position(), capeGround.y() + 1.7, lantern)) {
                    clear++;
                }
            }
            TheUnderstory.LOGGER.info("[VS-10] cape sightline lights: clear={}/{}", clear, lanterns.size());
            check.expect(clear >= 6, "見晴らしの岬から複数棟分の村の灯りが地形に遮られず見える");
        }

        private void verifyCommonBinAndVillageState() {
            BlockPos anchor = VillageCommonBinService.anchorPos();
            check.expect(level.getBlockState(anchor).is(UnderstoryBlocks.VILLAGE_COMMON_BIN.get()),
                    "村共同箱は村区画の機能的接触点として配置される");
            Surface ground = terrainGroundAt(anchor.getX(), anchor.getZ());
            check.expect(ground != null && Math.abs(ground.y() - anchor.getY()) <= 1,
                    "村共同箱は村区画の地表へ着座する");
            SharedWorldStateData shared = DiscardSiteService.sharedData(server);
            check.expect(shared.villageEstablished() && shared.villageLevel() >= 1,
                    "村区画の骨格生成が村成立状態へ結線される");
            BlockPos respawnBase = DiscardSiteService.resolveRespawnBase(server, UUID.fromString("a0600000-0000-4000-a000-000000000010"));
            check.expect(respawnBase.equals(new BlockPos(-78, 65, 8)),
                    "捨て場未生成時のリスポーン優先順位②は村中心を指す");
        }

        private boolean lineOfSightClear(Position from, double startEyeY, BlockPos lantern) {
            double endY = lantern.getY() + 0.45;
            double length = Math.hypot(lantern.getX() - from.x(), lantern.getZ() - from.z());
            int steps = Math.max(1, (int) Math.ceil(length / 2.0));
            for (int step = 2; step < steps - 2; step++) {
                double t = step / (double) steps;
                int x = (int) Math.round(from.x() + (lantern.getX() - from.x()) * t);
                int z = (int) Math.round(from.z() + (lantern.getZ() - from.z()) * t);
                Surface ground = terrainGroundAt(x, z);
                if (ground == null) {
                    continue;
                }
                double sightline = startEyeY + (endY - startEyeY) * t;
                if (ground.y() >= sightline - 0.2) {
                    return false;
                }
            }
            return true;
        }

        private BlockPos findLantern(Position anchor) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    for (int y = 62; y <= 82; y++) {
                        BlockPos pos = new BlockPos(anchor.x() + dx, y, anchor.z() + dz);
                        if (level.getBlockState(pos).is(Blocks.LANTERN)) {
                            return pos;
                        }
                    }
                }
            }
            return null;
        }

        private Surface terrainGroundAt(int x, int z) {
            for (int y = 95; y >= 35; y--) {
                BlockState state = level.getBlockState(new BlockPos(x, y, z));
                if (state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(Blocks.GRAVEL) || state.is(Blocks.STONE)) {
                    return new Surface(y);
                }
            }
            return null;
        }

        private void buildRoutePoints(ReefLayoutDefinition beach, List<String> names, List<PathPoint> output) {
            List<Position> positions = new ArrayList<>();
            for (String name : names) {
                LayoutAnchor anchor = beach.anchor(name);
                if (anchor != null) {
                    positions.add(anchor.position());
                }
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

        private boolean contains(LayoutRegion region, Position position) {
            return position.x() >= region.origin().x()
                    && position.x() < region.origin().x() + region.size().x()
                    && position.z() >= region.origin().z()
                    && position.z() < region.origin().z() + region.size().z();
        }

        private ReefLayoutDefinition beach() {
            return UnderstoryContentManager.reefLayout(DRIFT_BEACH);
        }

        private void finish() {
            TheUnderstory.LOGGER.info("[VS-10] verification end: pass={} fail={}", check.pass, check.fail);
            if (Boolean.parseBoolean(System.getProperty("understory.vs10halt", "true"))) {
                server.halt(false);
            }
        }
    }

    private record PathPoint(double x, double z) {
    }

    private record Surface(int y) {
    }

    private static final class Checker {
        private int pass;
        private int fail;

        private void expect(boolean condition, String label) {
            if (condition) {
                pass++;
                TheUnderstory.LOGGER.info("[VS-10] {}: PASS", label);
            } else {
                fail++;
                TheUnderstory.LOGGER.error("[VS-10] {}: FAIL", label);
            }
        }
    }
}
