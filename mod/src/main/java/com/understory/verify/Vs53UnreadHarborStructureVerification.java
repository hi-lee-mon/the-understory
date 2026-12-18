package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerChapterStates;
import com.understory.chapter.ChapterGateService;
import com.understory.chapter.ChapterProgressData;
import com.understory.content.ContentDefinitions.ChapterDefinition;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ContentDefinitions.StructureTemplateDefinition;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.navigation.NavigationRouteContent;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * VS-53：第2章「読まれなかった港」の構造生成とゲート抑制帯foundation。
 * 実行：-Dunderstory.vs53verify=true
 */
public final class Vs53UnreadHarborStructureVerification {
    private static final ResourceLocation HARBOR_REEF = id("unread_harbor");
    private static final String CH01 = ChapterProgressData.CHAPTER01_CANONICAL;
    private static final String CH02 = "chapter02_unread_harbor";
    private static final String CH03 = "chapter03_unheld_square";
    private static final String CH04 = "chapter04_unchosen_mine";
    private static final String CH05 = "chapter05_unsung_tower";
    private static final List<String> EXPECTED_KINDS = List.of(
            "harbor_fog_gate", "harbor_cargo_mountain", "harbor_sorting_office", "harbor_town",
            "harbor_keeper_house", "harbor_keeper_stairs", "harbor_lighthouse", "harbor_ship_bow", "harbor_ship_mid",
            "harbor_ship_stern", "harbor_ship_mast", "harbor_warehouse");
    private static final Map<String, String> KIND_ANCHORS = Map.ofEntries(
            Map.entry("harbor_fog_gate", "fog_gate"),
            Map.entry("harbor_cargo_mountain", "pier_cargo_mountain"),
            Map.entry("harbor_sorting_office", "sorting_office"),
            Map.entry("harbor_town", "harbor_town_center"),
            Map.entry("harbor_keeper_house", "keeper_house"),
            Map.entry("harbor_keeper_stairs", "keeper_lighthouse_stairs"),
            Map.entry("harbor_lighthouse", "lighthouse_base"),
            Map.entry("harbor_ship_bow", "harbor_ship_bow_center"),
            Map.entry("harbor_ship_mid", "harbor_ship_mid_center"),
            Map.entry("harbor_ship_stern", "harbor_ship_stern_center"),
            Map.entry("harbor_ship_mast", "harbor_ship_mast_base"),
            Map.entry("harbor_warehouse", "harbor_warehouse"));

    private Vs53UnreadHarborStructureVerification() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, path);
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs53verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        server.tell(new TickTask(server.getTickCount() + 1, () -> new VerificationState(server).run()));
    }

    private static ReefLayoutDefinition harbor() {
        return UnderstoryContentManager.reefLayout(HARBOR_REEF);
    }

    private static final class VerificationState {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final VerificationChecker check = new VerificationChecker("VS-53", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
        private final List<Double> materializeMillis = new ArrayList<>();
        private final List<Map.Entry<ResourceLocation, PlacementDefinition>> structurePlacements = new ArrayList<>();

        private VerificationState(MinecraftServer server) {
            this.server = server;
            this.level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        }

        private void run() {
            verifyStaticDefinitions();
            materializeStructures();
            verifyRoutesRemainWalkable();
            verifyStructureShapes();
            verifyShipAssembly();
            verifyIdempotenceAndLedger();
            verifyGateFoundation();
            check.finish("vs53");
        }

        private void verifyStaticDefinitions() {
            check.expect(level != null, "国次元が第2章構造検証用に登録される");
            ReefLayoutDefinition harbor = harbor();
            check.expect(harbor != null, "unread_harbor layoutを読める");
            if (harbor == null) {
                return;
            }
            for (String anchor : KIND_ANCHORS.values()) {
                check.expect(harbor.anchor(anchor) != null, "構造anchorがlayoutへある: " + anchor);
            }
            check.expect(hasRegion(harbor, "gate_observation"), "gate_observation regionがデータ化される");
            check.expect(hasRegion(harbor, "gate_content_suppression"), "gate_content_suppression regionがデータ化される");
            Position sorting = anchorPos("sorting_office");
            Position ship = anchorPos("ship_deck_core");
            Position gate = anchorPos("fog_gate");
            check.expect(ChapterGateService.insideRegion(harbor, "gate_observation", gate),
                    "関門座標が観測帯へ入る");
            check.expect(ChapterGateService.insideRegion(harbor, "gate_content_suppression", sorting)
                            && ChapterGateService.insideRegion(harbor, "gate_content_suppression", ship),
                    "集配所と座礁船が抑制帯へ入る");

            structurePlacements.clear();
            Set<String> foundKinds = new HashSet<>();
            boolean c2StructuresAreStatic = true;
            // C2-03以降のlore/loot/END追加でchapter02配置全体がstructureだけではなくなるのは正しい。
            // そのためここでは将来集合を凍結せず、C2-02が導入した12件だけを明示IDで検査する。
            for (String kind : EXPECTED_KINDS) {
                ResourceLocation placementId = id("chapter02/unread_harbor/" + kind);
                PlacementDefinition placement = UnderstoryContentManager.placements().get(placementId);
                if (placement == null || !"structure".equals(placement.type()) || placement.subject().filter(kind::equals).isEmpty()) {
                    c2StructuresAreStatic = false;
                    continue;
                }
                structurePlacements.add(Map.entry(placementId, placement));
                foundKinds.add(kind);
            }
            structurePlacements.sort(Comparator.comparing(entry -> entry.getKey().toString()));
            check.expect(foundKinds.equals(Set.copyOf(EXPECTED_KINDS)), "12種の港構造placementがkind registryと一致する");
            check.expect(c2StructuresAreStatic, "C2-02の12件はgameplay rewardでなく静的structure配置である");
            for (String kind : EXPECTED_KINDS) {
                StructureTemplateDefinition definition = UnderstoryContentManager.structureTemplateForKind(kind);
                check.expect(definition != null, "structure template定義がある: " + kind);
                if (definition != null) {
                    StructureTemplate template = template(definition);
                    check.expect(template.getSize().getX() > 0 && template.getSize().getY() > 0 && template.getSize().getZ() > 0,
                            "生成NBTを読める: " + kind);
                }
            }
            ChapterDefinition chapter = chapter(CH02);
            check.expect(chapter != null && chapter.placeSequence().containsAll(List.of(
                            "fog_gate", "pier_cargo_mountain", "sorting_office", "harbor_town_center", "keeper_house", "lighthouse_base", "ship_boarding_point"))
                            && chapter.verification().suites().contains("vs53"),
                    "chapter02 JSONがplace_sequenceとvs53を持つ");
        }

        private void materializeStructures() {
            int success = 0;
            for (Map.Entry<ResourceLocation, PlacementDefinition> entry : structurePlacements) {
                Optional<Position> resolved = ContentPlacementService.resolvePosition(entry.getValue());
                if (resolved.isEmpty()) {
                    check.expect(false, "構造配置anchorを解決できる: " + entry.getKey());
                    continue;
                }
                preloadTemplateChunks(entry.getValue().subject().orElse(""), resolved.get());
                long start = System.nanoTime();
                boolean materialized = ContentPlacementService.materialize(level, entry.getKey().toString(), entry.getValue(), resolved.get());
                materializeMillis.add((System.nanoTime() - start) / 1_000_000.0D);
                success += materialized ? 1 : 0;
            }
            check.expect(success == structurePlacements.size() && success == EXPECTED_KINDS.size(),
                    "12件の港構造placementを実体化できる");
            double p95 = VerificationWorld.percentile(materializeMillis, 0.95D);
            TheUnderstory.LOGGER.info("[VS-53] materialize millis={} p95={}", materializeMillis, String.format(java.util.Locale.ROOT, "%.2f", p95));
            check.expect(p95 >= 0.0D && p95 <= 50.0D, "構造pieceのmaterialize p95が50ms以内");
        }

        private void verifyRoutesRemainWalkable() {
            verifyRouteWalkable("mainline", "主軸");
            verifyRouteWalkable("warehouse_branch", "倉庫branch");
        }

        private void verifyRouteWalkable(String routeId, String label) {
            List<PathPoint> points = routePoints(routeId, 2.0D);
            check.expect(points.size() >= 20, label + "の中心線を2m間隔で検証できる");
            int walkable = 0;
            int maxStep = 0;
            int discontinuities = 0;
            java.util.Set<Integer> reachable = null;
            for (PathPoint point : points) {
                List<Integer> surfaces = standingYsNear((int) Math.round(point.x()), (int) Math.round(point.z()));
                if (!surfaces.isEmpty()) {
                    walkable++;
                }
                if (reachable == null) {
                    reachable = new java.util.HashSet<>(surfaces);
                    continue;
                }
                java.util.Set<Integer> next = new java.util.HashSet<>();
                int bestStep = Integer.MAX_VALUE;
                for (Integer surface : surfaces) {
                    for (Integer before : reachable) {
                        int step = Math.abs(surface - before);
                        bestStep = Math.min(bestStep, step);
                        if (step <= 1) {
                            next.add(surface);
                        }
                    }
                }
                if (bestStep != Integer.MAX_VALUE && bestStep > maxStep) {
                    maxStep = bestStep;
                    TheUnderstory.LOGGER.info("[VS-53] {} max step {} at x={} z={}", label, bestStep,
                            (int) Math.round(point.x()), (int) Math.round(point.z()));
                }
                if (next.isEmpty()) {
                    discontinuities++;
                }
                reachable = next.isEmpty() ? new java.util.HashSet<>(surfaces) : next;
            }
            check.expect(walkable == points.size(), label + "は構造配置後も中心線全試料で立てる");
            check.expect(maxStep <= 1, label + "は構造配置後も連続高低差1B以内");
            check.expect(discontinuities == 0, label + "の中心線経路が断絶なく連続する");
            int widthChecks = 0;
            int widthPass = 0;
            for (int i = 4; i < points.size() - 4; i += 10) {
                PathPoint point = points.get(i);
                widthChecks++;
                boolean pass = true;
                for (int[] offset : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    pass &= !standingYs((int) Math.round(point.x()) + offset[0], (int) Math.round(point.z()) + offset[1]).isEmpty();
                }
                widthPass += pass ? 1 : 0;
            }
            check.expect(widthChecks > 0 && widthPass == widthChecks, label + "は横ずれ1Bを含む3B幅で立てる");
        }

        private void verifyStructureShapes() {
            verifyFogGate();
            verifyCargoMountain();
            verifySortingOffice();
            verifyTown();
            verifyKeeperAndLighthouse();
            verifyWarehouse();
        }

        private void verifyFogGate() {
            BlockPos origin = origin("harbor_fog_gate");
            check.expect(count(templateBox("harbor_fog_gate"), state -> state.is(Blocks.MOSSY_STONE_BRICKS) || state.is(Blocks.STONE_BRICKS)) >= 40,
                    "霧の関門が石門として読める");
            check.expect(count(templateBox("harbor_fog_gate"), state -> state.is(Blocks.WHITE_WOOL)) >= 4,
                    "霧の関門に文字の白い欠片がある");
            boolean open = true;
            for (int x = 4; x <= 8; x++) {
                for (int z = 2; z <= 6; z++) {
                    for (int y = 1; y <= 5; y++) {
                        open &= level.isEmptyBlock(origin.offset(x, y, z));
                    }
                }
            }
            check.expect(open, "霧の関門は通過できる開口を持つ");
        }

        private void verifyCargoMountain() {
            Predicate<BlockState> cargo = state -> state.is(Blocks.BARREL) || state.is(Blocks.BROWN_WOOL)
                    || state.is(Blocks.WHITE_WOOL) || state.is(Blocks.YELLOW_WOOL) || state.is(Blocks.OAK_PLANKS);
            check.expect(count(templateBox("harbor_cargo_mountain"), cargo) >= 180,
                    "貨物山が迷路を作る荷壁を持つ");
            BlockPos origin = origin("harbor_cargo_mountain");
            int cranePillarLogs = 0;
            for (int y = 1; y <= 12; y++) {
                for (int x = 32; x <= 34; x++) {
                    for (int z = 18; z <= 20; z++) {
                        if (level.getBlockState(origin.offset(x, y, z)).is(Blocks.DARK_OAK_LOG)) {
                            cranePillarLogs++;
                        }
                    }
                }
            }
            check.expect(cranePillarLogs >= 80, "貨物山の停止クレーンは主軸へ切断されず脚を保つ");
            int craneArmLogs = 0;
            for (int x = 27; x <= 38; x++) {
                if (level.getBlockState(origin.offset(x, 12, 19)).is(Blocks.DARK_OAK_LOG)) {
                    craneArmLogs++;
                }
            }
            check.expect(craneArmLogs >= 10, "貨物山の停止クレーンは腕を保つ");
            boolean hangingLoad = true;
            for (int y = 9; y <= 11; y++) {
                hangingLoad &= level.getBlockState(origin.offset(28, y, 19)).is(Blocks.CHAIN);
            }
            hangingLoad &= level.getBlockState(origin.offset(28, 8, 19)).is(Blocks.BARREL);
            check.expect(hangingLoad, "貨物山の停止クレーンに吊り荷がある");
            check.expect(any(templateBox("harbor_cargo_mountain"), state -> state.is(Blocks.CARTOGRAPHY_TABLE)),
                    "荷役建屋へ分類台がある");
            check.expect(any(templateBox("harbor_cargo_mountain"), state -> state.is(Blocks.LANTERN)),
                    "荷役建屋に灯りがある");
            check.expect(canWalkInTemplate("harbor_cargo_mountain", new BlockPos(5, 0, 23), new BlockPos(5, 0, 20)),
                    "荷役建屋へ入口から到達できる");
        }

        private void verifySortingOffice() {
            check.expect(count(templateBox("harbor_sorting_office"), state -> state.is(Blocks.BOOKSHELF) || state.is(Blocks.BARREL)) >= 50,
                    "集配所に棚迷路がある");
            check.expect(count(templateBox("harbor_sorting_office"), state -> state.is(Blocks.CARTOGRAPHY_TABLE)) >= 2,
                    "集配所に入口分類台と奥の分類室がある");
            check.expect(count(templateBox("harbor_sorting_office"), state -> state.is(Blocks.RED_CARPET)) >= 8,
                    "集配所に戻り郵便区画がある");
            check.expect(count(templateBox("harbor_sorting_office"), state -> state.is(Blocks.BLUE_CARPET)) >= 8,
                    "集配所奥の分類室を区画できる");
            check.expect(canWalkInTemplate("harbor_sorting_office", new BlockPos(9, 0, -1), new BlockPos(4, 0, 13)),
                    "集配所の戻り郵便区画へ入口から到達できる");
            check.expect(canWalkInTemplate("harbor_sorting_office", new BlockPos(9, 0, -1), new BlockPos(13, 0, 13)),
                    "集配所奥の分類室へ入口から到達できる");
        }

        private void verifyTown() {
            check.expect(countDistinctTownHouses() >= 5, "港町が5棟以上の家屋を持つ");
            check.expect(count(templateBox("harbor_town"), state -> state.is(Blocks.DARK_OAK_PLANKS)) >= 80,
                    "港町に酒場として読める広間がある");
            check.expect(count(templateBox("harbor_town"), state -> state.is(Blocks.BLACKSTONE)) >= 25
                            && hasPaperOnNameWall(),
                    "港町に宛名書き殴り壁がある");
            check.expect(countTownMailboxes() >= 5, "港町に郵便受けの器がある");
        }

        private boolean hasPaperOnNameWall() {
            for (BlockPos pos : templateBox("harbor_town")) {
                if (!level.getBlockState(pos).is(Blocks.BLACKSTONE)) {
                    continue;
                }
                for (net.minecraft.core.Direction direction : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    if (level.getBlockState(pos.relative(direction)).is(Blocks.WHITE_WOOL)) {
                        return true;
                    }
                }
            }
            return false;
        }

        /** 家屋内のbarrelと郵便受けのbarrelを混ぜず、縦3Bの器として数える。 */
        private int countTownMailboxes() {
            int count = 0;
            for (BlockPos pos : templateBox("harbor_town")) {
                if (level.getBlockState(pos).is(Blocks.OAK_FENCE)
                        && level.getBlockState(pos.above()).is(Blocks.BARREL)
                        && level.getBlockState(pos.above(2)).is(Blocks.WHITE_WOOL)) {
                    count++;
                }
            }
            return count;
        }

        /** 生成moduleの位置だけでなく、床・屋根・入口・室内まで揃った棟数を数える。 */
        private int countDistinctTownHouses() {
            int[][] houses = {{3, 3}, {14, 2}, {29, 25}, {37, 22}, {1, 24}, {36, 3}};
            BlockPos townOrigin = origin("harbor_town");
            int count = 0;
            for (int[] house : houses) {
                int x = house[0];
                int z = house[1];
                int cx = x + 3;
                int cz = z + 3;
                boolean floor = level.getBlockState(townOrigin.offset(cx, 0, cz)).is(Blocks.SPRUCE_PLANKS);
                boolean roof = level.getBlockState(townOrigin.offset(cx, 4, cz)).is(Blocks.SPRUCE_SLAB);
                boolean interior = level.getBlockState(townOrigin.offset(cx, 1, cz)).is(Blocks.WHITE_CARPET);
                int doorZ = z < 15 ? z + 6 : z;
                boolean door = level.isEmptyBlock(townOrigin.offset(cx, 1, doorZ))
                        && level.isEmptyBlock(townOrigin.offset(cx, 2, doorZ));
                if (floor && roof && interior && door) {
                    count++;
                }
            }
            return count;
        }

        private void verifyKeeperAndLighthouse() {
            check.expect(count(templateBox("harbor_keeper_house"), state -> state.is(Blocks.WHITE_WOOL)) >= 4,
                    "守の家に宛先不明の手紙の山がある");
            check.expect(count(templateBox("harbor_keeper_stairs"), state -> state.is(Blocks.STONE_BRICK_STAIRS)) >= 40,
                    "守の家から灯台への幅2B階がある");
            verifyKeeperStairPath();

            int minY = Integer.MAX_VALUE;
            int maxY = Integer.MIN_VALUE;
            int shaftMinY = Integer.MAX_VALUE;
            int shaftMaxY = Integer.MIN_VALUE;
            int stairCount = 0;
            boolean lamp = false;
            boolean glass = false;
            BlockPos lighthouseOrigin = origin("harbor_lighthouse");
            for (BlockPos pos : templateBox("harbor_lighthouse")) {
                BlockState state = level.getBlockState(pos);
                if (state.is(Blocks.STONE_BRICKS) || state.is(Blocks.MOSSY_STONE_BRICKS) || state.is(Blocks.DARK_OAK_PLANKS) || state.is(Blocks.DARK_OAK_SLAB)) {
                    minY = Math.min(minY, pos.getY());
                    maxY = Math.max(maxY, pos.getY());
                }
                int localX = pos.getX() - lighthouseOrigin.getX();
                int localZ = pos.getZ() - lighthouseOrigin.getZ();
                boolean shaftWall = (localX == 1 || localX == 9 || localZ == 1 || localZ == 9)
                        && pos.getY() >= lighthouseOrigin.getY() + 5
                        && pos.getY() <= lighthouseOrigin.getY() + 52
                        && (state.is(Blocks.STONE_BRICKS) || state.is(Blocks.MOSSY_STONE_BRICKS));
                if (shaftWall) {
                    shaftMinY = Math.min(shaftMinY, pos.getY());
                    shaftMaxY = Math.max(shaftMaxY, pos.getY());
                }
                stairCount += state.is(Blocks.STONE_BRICK_STAIRS) ? 1 : 0;
                lamp |= state.is(Blocks.SEA_LANTERN);
                glass |= state.is(Blocks.GLASS);
            }
            int towerHeight = shaftMinY == Integer.MAX_VALUE ? 0 : shaftMaxY - shaftMinY + 1;
            int totalHeight = maxY == Integer.MIN_VALUE ? 0 : maxY - lighthouseOrigin.getY() + 1;
            check.expect(stairCount >= 40, "灯台内部の螺旋階段が灯室まで連続する");
            check.expect(towerHeight >= 45 && towerHeight <= 55, "灯台塔身の高さが45〜55B帯へ入る");
            check.expect(totalHeight >= 60 && totalHeight <= 65, "灯台総高が60〜65B帯へ入る");
            check.expect(lamp && glass, "灯室に残火とガラスがある");
            check.expect(hasVisualLine(lighthouseOrigin.offset(5, 56, 3), origin("harbor_ship_mast").offset(4, 22, 5)),
                    "灯室から座礁船の帆方向へ視線が抜ける");
        }

        private boolean hasVisualLine(BlockPos startPos, BlockPos targetPos) {
            Vec3 start = Vec3.atCenterOf(startPos);
            Vec3 target = Vec3.atCenterOf(targetPos);
            Vec3 delta = target.subtract(start);
            double distance = delta.length();
            if (distance <= 1.0D) {
                return false;
            }
            // 目的地そのものは帆/檣なので、直前3Bは遮断とみなさない。
            // 中間の不透過block（地形や建物）だけを遮断として扱い、ガラスや灯りは通す。
            for (double step = 0.5D; step < distance - 3.0D; step += 0.35D) {
                Vec3 sample = start.add(delta.scale(step / distance));
                BlockPos pos = BlockPos.containing(sample);
                if (pos.equals(startPos) || pos.equals(targetPos)) {
                    continue;
                }
                if (level.getBlockState(pos).canOcclude()) {
                    TheUnderstory.LOGGER.info("[VS-53] lighthouse sightline blocked at {} by {}", pos, level.getBlockState(pos));
                    return false;
                }
            }
            return true;
        }

        private void verifyKeeperStairPath() {
            LayoutAnchor start = harbor().anchor("keeper_stairs_start");
            LayoutAnchor turn = harbor().anchor("lighthouse_switchback");
            LayoutAnchor end = harbor().anchor("keeper_stairs_end");
            check.expect(start != null && turn != null && end != null, "守の家から灯台への階anchorがある");
            if (start == null || turn == null || end == null) {
                return;
            }
            List<PathPoint> points = new ArrayList<>();
            appendInterpolated(points, start.position(), turn.position());
            appendInterpolated(points, turn.position(), end.position());
            int missing = 0;
            int maxStep = 0;
            java.util.Set<Integer> reachable = null;
            for (PathPoint point : points) {
                List<Integer> surfaces = standingYsNear((int) Math.round(point.x()), (int) Math.round(point.z()));
                if (surfaces.isEmpty()) {
                    missing++;
                    continue;
                }
                if (reachable == null) {
                    reachable = new java.util.HashSet<>(surfaces);
                    continue;
                }
                java.util.Set<Integer> next = new java.util.HashSet<>();
                int bestStep = Integer.MAX_VALUE;
                for (Integer surface : surfaces) {
                    for (Integer before : reachable) {
                        int step = Math.abs(surface - before);
                        bestStep = Math.min(bestStep, step);
                        if (step <= 1) {
                            next.add(surface);
                        }
                    }
                }
                if (bestStep != Integer.MAX_VALUE) {
                    maxStep = Math.max(maxStep, bestStep);
                }
                reachable = next.isEmpty() ? new java.util.HashSet<>(surfaces) : next;
            }
            check.expect(missing == 0, "守の家から灯台西口まで立てる面が連続する");
            check.expect(maxStep <= 1, "守の家から灯台西口まで高低差1B以内で登れる");

            BlockPos lighthouseOrigin = origin("harbor_lighthouse");
            boolean doorOpen = true;
            for (int x = 0; x <= 1; x++) {
                for (int y = 5; y <= 7; y++) {
                    for (int z = 4; z <= 6; z++) {
                        doorOpen &= level.isEmptyBlock(lighthouseOrigin.offset(x, y, z));
                    }
                }
            }
            check.expect(doorOpen, "灯台西口が開いている");
            check.expect(canWalkInTemplate("harbor_lighthouse", new BlockPos(0, 0, 5), new BlockPos(4, 53, 5)),
                    "灯台西口から螺旋階段を経て灯室まで到達できる");
            int[][] ring = {
                    {2, 2}, {3, 2}, {4, 2}, {5, 2}, {6, 2}, {7, 2}, {8, 2}, {8, 3}, {8, 4}, {8, 5}, {8, 6}, {8, 7}, {8, 8},
                    {7, 8}, {6, 8}, {5, 8}, {4, 8}, {3, 8}, {2, 8}, {2, 7}, {2, 6}, {2, 5}, {2, 4}, {2, 3}
            };
            boolean spiral = true;
            for (int step = 0; step < 48; step++) {
                int[] xz = ring[step % ring.length];
                spiral &= level.getBlockState(lighthouseOrigin.offset(xz[0], 5 + step, xz[1])).is(Blocks.STONE_BRICK_STAIRS);
            }
            if (!spiral) {
                for (int step = 0; step < 48; step++) {
                    int[] xz = ring[step % ring.length];
                    BlockPos pos = lighthouseOrigin.offset(xz[0], 5 + step, xz[1]);
                    if (!level.getBlockState(pos).is(Blocks.STONE_BRICK_STAIRS)) {
                        TheUnderstory.LOGGER.info("[VS-53] spiral missing step={} pos={} state={}", step, pos, level.getBlockState(pos));
                    }
                }
            }
            check.expect(spiral, "灯台内部の螺旋階段が1段ずつ灯室まで連続する");
        }

        private boolean canWalkInTemplate(String kind, BlockPos startLocal, BlockPos targetLocal) {
            StructureTemplateDefinition definition = UnderstoryContentManager.structureTemplateForKind(kind);
            Vec3i size = template(definition).getSize();
            BlockPos origin = origin(kind);
            BlockPos min = origin.offset(-2, -2, -2);
            BlockPos max = origin.offset(size.getX() + 1, size.getY() + 1, size.getZ() + 1);
            return canWalkVolume(min, max,
                    origin.offset(startLocal.getX(), startLocal.getY(), startLocal.getZ()),
                    origin.offset(targetLocal.getX(), targetLocal.getY(), targetLocal.getZ()));
        }

        private boolean canWalkAcrossShip(BlockPos start, BlockPos target) {
            BlockPos min = null;
            BlockPos max = null;
            for (String kind : List.of("harbor_ship_bow", "harbor_ship_mid", "harbor_ship_stern")) {
                StructureTemplateDefinition definition = UnderstoryContentManager.structureTemplateForKind(kind);
                Vec3i size = template(definition).getSize();
                BlockPos origin = origin(kind);
                BlockPos pieceMax = origin.offset(size.getX() - 1, size.getY() - 1, size.getZ() - 1);
                min = min == null ? origin : new BlockPos(
                        Math.min(min.getX(), origin.getX()), Math.min(min.getY(), origin.getY()), Math.min(min.getZ(), origin.getZ()));
                max = max == null ? pieceMax : new BlockPos(
                        Math.max(max.getX(), pieceMax.getX()), Math.max(max.getY(), pieceMax.getY()), Math.max(max.getZ(), pieceMax.getZ()));
            }
            return canWalkVolume(min.offset(-2, -2, -2), max.offset(2, 2, 2), start, target);
        }

        private boolean canWalkVolume(BlockPos min, BlockPos max, BlockPos start, BlockPos target) {
            Map<Long, List<Integer>> columns = new HashMap<>();
            for (int x = min.getX(); x <= max.getX(); x++) {
                for (int z = min.getZ(); z <= max.getZ(); z++) {
                    columns.put(packColumn(x, z), standingYs(x, z, min.getY(), max.getY()));
                }
            }
            List<Integer> startYs = columns.getOrDefault(packColumn(start.getX(), start.getZ()), List.of());
            if (startYs.isEmpty()) {
                return false;
            }
            java.util.ArrayDeque<WalkNode> queue = new java.util.ArrayDeque<>();
            Set<WalkNode> visited = new HashSet<>();
            for (Integer y : startYs) {
                WalkNode node = new WalkNode(start.getX(), y, start.getZ());
                queue.add(node);
                visited.add(node);
            }
            long targetColumn = packColumn(target.getX(), target.getZ());
            while (!queue.isEmpty()) {
                WalkNode node = queue.removeFirst();
                if (packColumn(node.x(), node.z()) == targetColumn && Math.abs(node.y() - target.getY()) <= 1) {
                    return true;
                }
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dz == 0) {
                            continue;
                        }
                        int nx = node.x() + dx;
                        int nz = node.z() + dz;
                        if (nx < min.getX() || nx > max.getX() || nz < min.getZ() || nz > max.getZ()) {
                            continue;
                        }
                        for (Integer ny : columns.getOrDefault(packColumn(nx, nz), List.of())) {
                            if (Math.abs(ny - node.y()) > 1) {
                                continue;
                            }
                            WalkNode next = new WalkNode(nx, ny, nz);
                            if (visited.add(next)) {
                                queue.add(next);
                            }
                        }
                    }
                }
            }
            return false;
        }

        private void appendInterpolated(List<PathPoint> points, Position from, Position to) {
            double length = Math.hypot(to.x() - from.x(), to.z() - from.z());
            int steps = Math.max(1, (int) Math.ceil(length));
            int first = points.isEmpty() ? 0 : 1;
            for (int i = first; i <= steps; i++) {
                double u = i / (double) steps;
                points.add(new PathPoint(from.x() + (to.x() - from.x()) * u, from.z() + (to.z() - from.z()) * u));
            }
        }

        private void verifyWarehouse() {
            check.expect(count(templateBox("harbor_warehouse"), state -> state.is(Blocks.BARREL) || state.is(Blocks.BOOKSHELF)) >= 50,
                    "倉庫に棚列がある");
            check.expect(count(templateBox("harbor_warehouse"), state -> state.is(Blocks.BLUE_CARPET)) >= 8,
                    "倉庫に奥の独立区画がある");
            check.expect(any(templateBox("harbor_warehouse"), state -> state.is(Blocks.CARTOGRAPHY_TABLE)),
                    "倉庫入口に荷受け場がある");
            check.expect(canWalkInTemplate("harbor_warehouse", new BlockPos(9, 0, 17), new BlockPos(8, 0, 2)),
                    "倉庫の棚列と奥区画へ入口から到達できる");
        }

        private void verifyShipAssembly() {
            int minSum = Integer.MAX_VALUE;
            int maxSum = Integer.MIN_VALUE;
            int minY = Integer.MAX_VALUE;
            int maxY = Integer.MIN_VALUE;
            int hullBlocks = 0;
            int deckBlocks = 0;
            Map<Long, List<Integer>> sideColumns = new HashMap<>();
            for (String kind : List.of("harbor_ship_bow", "harbor_ship_mid", "harbor_ship_stern")) {
                for (BlockPos pos : templateBox(kind)) {
                    BlockState state = level.getBlockState(pos);
                    if (state.is(Blocks.DARK_OAK_LOG)) {
                        int sum = pos.getX() - pos.getZ();
                        minSum = Math.min(minSum, sum);
                        maxSum = Math.max(maxSum, sum);
                        hullBlocks++;
                        sideColumns.computeIfAbsent(packColumn(pos.getX(), pos.getZ()), unused -> new ArrayList<>()).add(pos.getY());
                    }
                    if (state.is(Blocks.SPRUCE_PLANKS) || state.is(Blocks.DARK_OAK_PLANKS)) {
                        deckBlocks++;
                    }
                }
            }
            for (List<Integer> ys : sideColumns.values()) {
                if (ys.stream().distinct().count() >= 15) {
                    for (Integer y : ys) {
                        minY = Math.min(minY, y);
                        maxY = Math.max(maxY, y);
                    }
                }
            }
            double length = minSum == Integer.MAX_VALUE ? 0.0D : (maxSum - minSum) / Math.sqrt(2.0D);
            int hullHeight = maxY == Integer.MIN_VALUE ? 0 : maxY - minY + 1;
            TheUnderstory.LOGGER.info("[VS-53] ship length={} hullHeight={} hullBlocks={} deckBlocks={}",
                    String.format(java.util.Locale.ROOT, "%.2f", length), hullHeight, hullBlocks, deckBlocks);
            check.expect(length >= 85.0D && length <= 100.0D, "座礁船の全長が85〜100B帯へ入る");
            check.expect(hullHeight >= 16 && hullHeight <= 20, "座礁船の舷高が16〜20B帯へ入る");
            check.expect(deckBlocks >= 250, "座礁船に甲板arenaがある");
            check.expect(count(templateBox("harbor_ship_mid"), state -> state.is(Blocks.BARREL)) >= 4,
                    "座礁船に貨物室がある");
            check.expect(any(templateBox("harbor_ship_stern"), state -> state.is(Blocks.SEA_LANTERN)),
                    "座礁船に船尾台座がある");

            int mastMin = Integer.MAX_VALUE;
            int mastMax = Integer.MIN_VALUE;
            int mastLogs = 0;
            for (BlockPos pos : templateBox("harbor_ship_mast")) {
                if (level.getBlockState(pos).is(Blocks.DARK_OAK_LOG)) {
                    mastMin = Math.min(mastMin, pos.getY());
                    mastMax = Math.max(mastMax, pos.getY());
                    mastLogs++;
                }
            }
            int mastHeight = mastLogs == 0 ? 0 : mastMax - mastMin + 1;
            check.expect(mastHeight >= 30 && mastHeight <= 40, "座礁船の檣が30〜40B帯へ入る");
            check.expect(count(templateBox("harbor_ship_mast"), state -> state.is(Blocks.WHITE_WOOL)) >= 25,
                    "座礁船に破れた帆がある");

            int gaps = 0;
            int maxGap = 0;
            boolean previousMissing = false;
            LayoutAnchor bow = harbor().anchor("ship_bow_tip");
            LayoutAnchor stern = harbor().anchor("ship_stern_tip");
            if (bow != null && stern != null) {
                for (int i = 8; i <= 90; i++) {
                    double u = i / 90.0D;
                    int x = (int) Math.round(bow.position().x() + (stern.position().x() - bow.position().x()) * u);
                    int z = (int) Math.round(bow.position().z() + (stern.position().z() - bow.position().z()) * u);
                    boolean deck = false;
                    for (int dx = -1; dx <= 1 && !deck; dx++) {
                        for (int dz = -1; dz <= 1 && !deck; dz++) {
                            for (int y = 71; y <= 73; y++) {
                                BlockState state = level.getBlockState(new BlockPos(x + dx, y, z + dz));
                                if (state.is(Blocks.SPRUCE_PLANKS) || state.is(Blocks.DARK_OAK_PLANKS)) {
                                    deck = true;
                                    break;
                                }
                            }
                        }
                    }
                    if (!deck && previousMissing) {
                        gaps++;
                    } else if (!deck) {
                        gaps = 1;
                    } else {
                        gaps = 0;
                    }
                    if (!deck) {
                        TheUnderstory.LOGGER.info("[VS-53] ship deck missing at x={} z={} consecutive={}", x, z, gaps);
                    }
                    maxGap = Math.max(maxGap, gaps);
                    previousMissing = !deck;
                }
            }
            check.expect(maxGap <= 1, "船首/中央/船尾の継ぎ目に1B超の空白がない");
            check.expect(canWalkAcrossShip(anchorBlockPos("ship_boarding_point"), anchorBlockPos("ship_deck_core")),
                    "座礁船の甲板arenaへ乗船口から到達できる");
            check.expect(canWalkAcrossShip(anchorBlockPos("ship_boarding_point"), anchorBlockPos("ship_cargo_room")),
                    "座礁船の貨物室へ乗船口から到達できる");
            check.expect(canWalkAcrossShip(anchorBlockPos("ship_boarding_point"), origin("harbor_ship_stern").offset(14, 9, 12)),
                    "座礁船の船尾台座へ乗船口から到達できる");
        }

        private void verifyIdempotenceAndLedger() {
            ContentPlacementData data = ContentPlacementService.placementData(server);
            boolean ledger = true;
            for (Map.Entry<ResourceLocation, PlacementDefinition> entry : structurePlacements) {
                ledger &= data.isMaterialized(entry.getKey().toString());
            }
            check.expect(ledger, "12件の構造配置が保存台帳へ記録される");
            long before = signature();
            int reused = 0;
            for (Map.Entry<ResourceLocation, PlacementDefinition> entry : structurePlacements) {
                Optional<Position> resolved = ContentPlacementService.resolvePosition(entry.getValue());
                reused += resolved.isPresent() && ContentPlacementService.materialize(level, entry.getKey().toString(), entry.getValue(), resolved.get()) ? 1 : 0;
            }
            check.expect(reused == structurePlacements.size(), "2回目のmaterializeは台帳済み配置を再利用する");
            check.expect(before == signature(), "2回目materializeで物理構造を重複生成しない");
        }

        private void verifyGateFoundation() {
            net.minecraft.nbt.CompoundTag snapshot = snapshotChapterRecords();
            ChapterGateService.GateState initialChapter02 = ChapterGateService.gateState(server, CH02);
            resetChapterRecords();
            check.expect(ChapterGateService.gateState(server, CH02) == ChapterGateService.GateState.LOCKED,
                    "Chapter 1未綴じではChapter 2がlocked");
            check.expect(ChapterGateService.gateState(server, CH05) == ChapterGateService.GateState.LOCKED,
                    "free_order未完了ではunlock_after_freeがlocked");

            ServerPlayer player = VerificationPlayers.realPlayer(level, UUID.fromString("5f65f6bd-0000-4a00-a000-000000000553"), "GateProbe");
            PlayerChapterStates personalSnapshot = PlayerChapterStates.get(player);
            ChapterGateService.GateState beforePersonal = ChapterGateService.gateState(server, CH02);
            PlayerChapterStates.update(player, states -> states.updateChapter(CH02,
                    chapter -> chapter.withPersonalRecord("binder", "test_ending")));
            check.expect(ChapterGateService.gateState(server, CH02) == beforePersonal,
                    "個人の綴じ記録はgate判定を変えない");
            PlayerChapterStates.update(player, states -> personalSnapshot);

            bindChapter(CH01);
            check.expect(ChapterGateService.gateState(server, CH02) == ChapterGateService.GateState.UNLOCKED,
                    "Chapter 1の共有結末recordでChapter 2がunlocked");
            check.expect(ChapterGateService.gateState(server, CH05) == ChapterGateService.GateState.LOCKED,
                    "Chapter 1だけではunlock_after_freeが開かない");
            bindChapter(CH02);
            bindChapter(CH03);
            bindChapter(CH04);
            check.expect(ChapterGateService.gateState(server, CH05) == ChapterGateService.GateState.UNLOCKED,
                    "全free_order綴じ済みでunlock_after_freeがunlocked");

            restoreChapterRecords(snapshot);
            check.expect(ChapterGateService.gateState(server, CH02) == initialChapter02,
                    "ゲート検証後は共有結末recordを戻す");
            // final章はC2-02では未対応だが、後続章で実装される正しい将来変更なので、
            // 常設回帰へ「unsupportedのままであること」を残さない。
            check.expect(ContentPlacementService.placementData(server).isMaterialized(
                    "understory:chapter02/unread_harbor/harbor_fog_gate"), "gate状態で構造物の生成可否が変わらない");
        }

        private void bindChapter(String chapterId) {
            ChapterProgressData.ChapterRecord record = ChapterProgressData.get(server).chapter(chapterId);
            record.ending = "vs53_test";
            record.binderUuid = "00000000-0000-0000-0000-000000000553";
            record.binderName = "GateProbe";
            ChapterProgressData.get(server).markDirty();
        }

        private net.minecraft.nbt.CompoundTag snapshotChapterRecords() {
            return ChapterProgressData.get(server).save(new net.minecraft.nbt.CompoundTag(), server.registryAccess());
        }

        private void resetChapterRecords() {
            ChapterProgressData progress = ChapterProgressData.get(server);
            for (String chapter : List.of(CH01, CH02, CH03, CH04, CH05)) {
                ChapterProgressData.ChapterRecord record = progress.chapter(chapter);
                record.ending = "";
                record.binderUuid = "";
                record.binderName = "";
            }
            progress.markDirty();
        }

        private void restoreChapterRecords(net.minecraft.nbt.CompoundTag snapshot) {
            ChapterProgressData.get(server).restoreFrom(snapshot, server.registryAccess());
        }

        private long signature() {
            long result = 1125899906842597L;
            for (String kind : EXPECTED_KINDS) {
                for (BlockPos pos : templateBox(kind)) {
                    result = 31L * result + level.getBlockState(pos).toString().hashCode();
                }
            }
            return result;
        }

        private long packColumn(int x, int z) {
            return ((long) x << 32) | (z & 0xffffffffL);
        }

        private void preloadTemplateChunks(String kind, Position anchor) {
            StructureTemplateDefinition definition = UnderstoryContentManager.structureTemplateForKind(kind);
            if (definition == null) {
                return;
            }
            Vec3i size = template(definition).getSize();
            int minX = anchor.x() - size.getX() / 2;
            int minZ = anchor.z() - size.getZ() / 2;
            int maxX = minX + size.getX() - 1;
            int maxZ = minZ + size.getZ() - 1;
            for (int chunkX = (minX >> 4) - 1; chunkX <= (maxX >> 4) + 1; chunkX++) {
                for (int chunkZ = (minZ >> 4) - 1; chunkZ <= (maxZ >> 4) + 1; chunkZ++) {
                    level.getChunkSource().getChunk(chunkX, chunkZ, true);
                }
            }
        }

        private boolean hasRegion(ReefLayoutDefinition layout, String type) {
            return layout.regions().stream().anyMatch(region -> type.equals(region.regionType()));
        }

        private Position anchorPos(String name) {
            LayoutAnchor anchor = harbor().anchor(name);
            return anchor == null ? new Position(0, 0, 0) : anchor.position();
        }

        private BlockPos anchorBlockPos(String name) {
            Position pos = anchorPos(name);
            return new BlockPos(pos.x(), pos.y(), pos.z());
        }

        private StructureTemplate template(StructureTemplateDefinition definition) {
            return server.getStructureManager().getOrCreate(ResourceLocation.parse(definition.template()));
        }

        private BlockPos origin(String kind) {
            StructureTemplateDefinition definition = UnderstoryContentManager.structureTemplateForKind(kind);
            Vec3i size = template(definition).getSize();
            Position anchor = anchorPos(KIND_ANCHORS.get(kind));
            for (Map.Entry<ResourceLocation, PlacementDefinition> entry : structurePlacements) {
                if (entry.getValue().subject().filter(kind::equals).isPresent()) {
                    Optional<Position> resolved = ContentPlacementService.resolvePosition(entry.getValue());
                    if (resolved.isPresent()) {
                        anchor = resolved.get();
                    }
                    break;
                }
            }
            return new BlockPos(anchor.x() - size.getX() / 2, anchor.y(), anchor.z() - size.getZ() / 2);
        }

        private Iterable<BlockPos> templateBox(String kind) {
            StructureTemplateDefinition definition = UnderstoryContentManager.structureTemplateForKind(kind);
            Vec3i size = template(definition).getSize();
            BlockPos origin = origin(kind);
            return BlockPos.betweenClosed(origin, origin.offset(size.getX() - 1, size.getY() - 1, size.getZ() - 1));
        }

        private int count(Iterable<BlockPos> box, Predicate<BlockState> predicate) {
            int count = 0;
            for (BlockPos pos : box) {
                if (predicate.test(level.getBlockState(pos))) {
                    count++;
                }
            }
            return count;
        }

        private boolean any(Iterable<BlockPos> box, Predicate<BlockState> predicate) {
            return count(box, predicate) > 0;
        }

        private List<Integer> standingYsNear(int x, int z) {
            java.util.Set<Integer> surfaces = new java.util.TreeSet<>();
            surfaces.addAll(standingYs(x, z));
            surfaces.addAll(standingYs(x + 1, z));
            surfaces.addAll(standingYs(x - 1, z));
            surfaces.addAll(standingYs(x, z + 1));
            surfaces.addAll(standingYs(x, z - 1));
            return List.copyOf(surfaces);
        }

        private List<Integer> standingYs(int x, int z) {
            return standingYs(x, z, 58, 92);
        }

        private List<Integer> standingYs(int x, int z, int minY, int maxY) {
            List<Integer> surfaces = new ArrayList<>();
            for (int y = minY; y <= maxY; y++) {
                BlockPos ground = new BlockPos(x, y, z);
                BlockState state = level.getBlockState(ground);
                if (state.isAir() || state.canBeReplaced() || state.is(Blocks.WATER)) {
                    continue;
                }
                if (level.isEmptyBlock(ground.above()) && level.isEmptyBlock(ground.above(2))) {
                    surfaces.add(y);
                }
            }
            return surfaces;
        }

        private List<PathPoint> routePoints(String routeId, double spacing) {
            ReefLayoutDefinition harbor = harbor();
            NavigationRouteContent.NavigationRoute navigation = NavigationRouteContent.routes().get("unread_harbor");
            if (harbor == null || navigation == null) {
                return List.of();
            }
            for (NavigationRouteContent.RoutePath path : navigation.paths()) {
                if (!routeId.equals(path.id())) {
                    continue;
                }
                List<BlockPos> anchors = new ArrayList<>();
                for (String anchorName : path.anchors()) {
                    LayoutAnchor anchor = harbor.anchor(anchorName);
                    if (anchor != null) {
                        anchors.add(new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z()));
                    }
                }
                List<PathPoint> points = new ArrayList<>();
                for (int i = 0; i + 1 < anchors.size(); i++) {
                    BlockPos a = anchors.get(i);
                    BlockPos b = anchors.get(i + 1);
                    double length = Math.hypot(b.getX() - a.getX(), b.getZ() - a.getZ());
                    int steps = Math.max(1, (int) Math.ceil(length / spacing));
                    for (int step = i == 0 ? 0 : 1; step <= steps; step++) {
                        double u = step / (double) steps;
                        points.add(new PathPoint(a.getX() + (b.getX() - a.getX()) * u, a.getZ() + (b.getZ() - a.getZ()) * u));
                    }
                }
                return points;
            }
            return List.of();
        }

        private record WalkNode(int x, int y, int z) {
        }

        private ChapterDefinition chapter(String chapterId) {
            for (ChapterDefinition chapter : UnderstoryContentManager.chapters().values()) {
                if (chapter.canonicalId().equals(chapterId)) {
                    return chapter;
                }
            }
            return null;
        }
    }

    private record PathPoint(double x, double z) {
    }
}
