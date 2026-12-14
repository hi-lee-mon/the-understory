package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.block.UnderstoryBlocks;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.moonlight.MoonlightCycleData;
import com.understory.moonlight.MoonlightEnvironmentService;
import com.understory.moonlight.MoonlightStreakBlock;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.worldgen.IslandSkeleton;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** S2-11/VS-33 自動検証——月の林の装飾密度、枝路、動的環境。実行：-Dunderstory.vs33verify=true */
public final class Vs33MoonForestDensityVerification {
    private static final List<String> MAIN_WALKING_ROUTE = List.of(
            "letter_path_entrance", "approach_path", "main_turn_before_orchard", "unwritten_orchard",
            "main_turn_before_hut", "moon_view_hut", "main_turn_before_reading", "moon_reading_hill", "picking_hill");
    private static final List<String> SHORTCUT_ROUTE = List.of(
            "unwritten_orchard", "shortcut_mouth", "shortcut_mid1", "shortcut_mid2", "shortcut_exit", "moon_reading_hill");
    private static final List<String> DETOUR_ROUTE = List.of(
            "moon_view_hut", "detour_mouth", "detour_bend", "predecessor_camp", "detour_return", "moon_reading_hill");
    private static final Set<String> CHAPTER01_MATERIAL_ITEMS = Set.of(
            "understory:molder_plank", "understory:moon_dew", "understory:eve_fruit",
            "understory:eve_fruit_seed", "understory:worn_farm_tool", "understory:moon_crystal_shard");
    private static boolean started;
    private static Map<Long, Boolean> forcedBefore = new HashMap<>();

    private Vs33MoonForestDensityVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs33verify", "false"))) {
            return;
        }
        ServerLevel level = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level != null) {
            forcedBefore = forceAreaChunks(level);
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs33verify", "false")) || started) {
            return;
        }
        if (event.getServer().getTickCount() < 30) {
            return;
        }
        started = true;
        event.getServer().tell(new TickTask(event.getServer().getTickCount() + 1, () -> run(event.getServer())));
    }

    private static void run(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS-33", VerificationChecker.Style.LABEL_THEN_STATUS_INFO);
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            check.expect(false, "国次元が存在する");
            finish(server, check);
            return;
        }
        MoonlightCycleData cycle = MoonlightEnvironmentService.cycleData(server);
        CompoundTag cycleBefore = cycle.save(new CompoundTag(), server.registryAccess());
        try {
            verifyContentContract(check);
            materializeMoonForestPlacements(level);
            verifyTerrainAndSurfaces(check, level);
            verifyDecorationDensity(check, level);
            verifyNewMaterialObjects(check, level);
            verifySignsAndCanonCounts(check, level);
            verifyDynamicRoots(check, server, level);
            verifyMoonlightIntensity(check, server, level, cycle);
        } catch (Exception e) {
            check.fail++;
            TheUnderstory.LOGGER.error("[VS-33] 検証で例外: FAIL", e);
        } finally {
            try {
                cycle.restoreFrom(cycleBefore, server.registryAccess());
                restoreForcedChunks(level, forcedBefore);
            } catch (Exception e) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-33] 検証状態の復元で例外: FAIL", e);
            }
        }
        finish(server, check);
    }

    private static void verifyContentContract(VerificationChecker check) {
        ReefLayoutDefinition forest = forest();
        check.expect(forest != null, "月の林配置表を読める");
        if (forest != null) {
            boolean anchors = true;
            for (String name : List.of("main_turn_before_orchard", "main_turn_before_hut", "main_turn_before_reading",
                    "shortcut_mouth", "shortcut_mid1", "shortcut_mid2", "shortcut_exit",
                    "detour_mouth", "detour_bend", "detour_return")) {
                LayoutAnchor anchor = forest.anchor(name);
                anchors &= anchor != null && "detail".equals(anchor.kind());
            }
            check.expect(anchors, "主径折れ点と枝路点が detail アンカーとして地形へ影響する");
        }

        long clusterCount = placementsOfType("structure")
                .filter(entry -> entry.getKey().getPath().startsWith("chapter01/moon_forest/density_"))
                .count();
        long materialCount = forestMaterialPlacements().count();
        long shortcutMaterials = forestMaterialPlacements()
                .filter(entry -> entry.getKey().getPath().contains("shortcut")).count();
        long detourMaterials = forestMaterialPlacements()
                .filter(entry -> entry.getKey().getPath().contains("detour")).count();
        long newEnvironmentTexts = placementsOfType("environment_text")
                .filter(entry -> entry.getKey().getPath().startsWith("chapter01/moon_forest/density_")
                        || entry.getKey().getPath().startsWith("chapter01/moon_forest/material_")).count();
        check.expect(clusterCount == 9, "密度クラスタが主径・近道・寄り道・丘へ9箇所配置される");
        check.expect(materialCount == 20, "月の林の素材系拾得物がN-ECO-602の下限20個へ入る");
        check.expect(shortcutMaterials == 4 && detourMaterials == 4,
                "近道・寄り道へそれぞれ4点の素材得益がある");
        check.expect(newEnvironmentTexts == 0, "S2-11は正典の断片/落書き数を増やさない");
        long existingGraffiti = java.util.stream.Stream.of(
                        "chapter01/moon_forest/tx01_grf01a", "chapter01/moon_forest/tx01_grf01b",
                        "chapter01/moon_forest/tx01_grf01c", "chapter01/moon_forest/tx01_grf01d",
                        "chapter01/moon_forest/tx01_grf02", "chapter01/moon_forest/tx01_grf03",
                        "chapter01/moon_forest/tx01_grf04", "chapter01/moon_forest/tx01_grf05")
                .filter(id -> UnderstoryContentManager.placements()
                        .containsKey(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, id)))
                .count();
        check.expect(existingGraffiti == 8, "前任落書きの既存配置8件を削除していない");

        double mainLength = routeLength(forest, List.of(
                "unwritten_orchard", "main_turn_before_hut", "moon_view_hut", "main_turn_before_reading", "moon_reading_hill"));
        double shortcutLength = routeLength(forest, SHORTCUT_ROUTE);
        double detourLength = routeLength(forest, DETOUR_ROUTE);
        double hutMainLength = routeLength(forest, List.of("moon_view_hut", "main_turn_before_reading", "moon_reading_hill"));
        TheUnderstory.LOGGER.info("[VS-33] route lengths main={} shortcut={} saving={} detourExtra={}",
                mainLength, shortcutLength, mainLength - shortcutLength, detourLength - hutMainLength);
        check.expect(mainLength - shortcutLength >= 14.5D,
                "近道は開放後の移動でおおよそ15m短い");
        check.expect(detourLength - hutMainLength >= 8.0D,
                "寄り道は近道でなく意味のある回り路として残る");

        double branchSeparation = Math.min(
                distanceToMainRoute(forest, "shortcut_mid1"), distanceToMainRoute(forest, "shortcut_mid2"));
        TheUnderstory.LOGGER.info("[VS-33] shortcut main separation={}", branchSeparation);
        check.expect(branchSeparation >= 3.0D,
                "近道の中段は主径の月光と地表材から離れて読める");

    }

    private static java.util.stream.Stream<Map.Entry<ResourceLocation, PlacementDefinition>> placementsOfType(String type) {
        return UnderstoryContentManager.placements().entrySet().stream()
                .filter(entry -> entry.getKey().getNamespace().equals(TheUnderstory.MODID))
                .filter(entry -> type.equals(entry.getValue().type()));
    }

    private static java.util.stream.Stream<Map.Entry<ResourceLocation, PlacementDefinition>> forestMaterialPlacements() {
        return placementsOfType("salvage_object")
                .filter(entry -> CHAPTER01_MATERIAL_ITEMS.contains(entry.getValue().itemId()))
                .filter(entry -> entry.getValue().anchor().isPresent()
                        && "understory:moon_forest".equals(entry.getValue().anchor().orElseThrow().reef()))
                .filter(entry -> !"chapter01/moon_forest/predecessor_treasure".equals(entry.getKey().getPath()));
    }


    private static double distanceToMainRoute(ReefLayoutDefinition forest, String anchorName) {
        LayoutAnchor anchor = forest.anchor(anchorName);
        if (anchor == null) {
            return -1.0D;
        }
        List<String> main = List.of(
                "unwritten_orchard", "main_turn_before_hut", "moon_view_hut", "main_turn_before_reading", "moon_reading_hill");
        double best = Double.MAX_VALUE;
        for (int i = 0; i + 1 < main.size(); i++) {
            LayoutAnchor a = forest.anchor(main.get(i));
            LayoutAnchor b = forest.anchor(main.get(i + 1));
            if (a == null || b == null) {
                continue;
            }
            best = Math.min(best, pointToSegmentDistance(
                    anchor.position().x(), anchor.position().z(),
                    a.position().x(), a.position().z(), b.position().x(), b.position().z()));
        }
        return best;
    }

    private static double pointToSegmentDistance(double px, double pz, double ax, double az, double bx, double bz) {
        double dx = bx - ax;
        double dz = bz - az;
        double lengthSquared = dx * dx + dz * dz;
        if (lengthSquared == 0.0D) {
            return Math.hypot(px - ax, pz - az);
        }
        double t = Math.max(0.0D, Math.min(1.0D, ((px - ax) * dx + (pz - az) * dz) / lengthSquared));
        return Math.hypot(px - (ax + dx * t), pz - (az + dz * t));
    }

    private static double routeLength(ReefLayoutDefinition forest, List<String> names) {
        double total = 0.0D;
        for (int i = 0; i + 1 < names.size(); i++) {
            LayoutAnchor a = forest.anchor(names.get(i));
            LayoutAnchor b = forest.anchor(names.get(i + 1));
            if (a == null || b == null) {
                return -1.0D;
            }
            total += Math.hypot(b.position().x() - a.position().x(), b.position().z() - a.position().z());
        }
        return total;
    }

    private static void materializeMoonForestPlacements(ServerLevel level) {
        List<Map.Entry<ResourceLocation, PlacementDefinition>> entries = new ArrayList<>();
        for (Map.Entry<ResourceLocation, PlacementDefinition> entry : UnderstoryContentManager.placements().entrySet()) {
            if (!entry.getKey().getNamespace().equals(TheUnderstory.MODID)) {
                continue;
            }
            String path = entry.getKey().getPath();
            if (path.startsWith("chapter01/moon_forest/")) {
                entries.add(entry);
            }
        }
        entries.sort(Map.Entry.comparingByKey());
        for (Map.Entry<ResourceLocation, PlacementDefinition> entry : entries) {
            Optional<Position> resolved = ContentPlacementService.resolvePosition(entry.getValue());
            resolved.ifPresent(pos -> ContentPlacementService.materialize(level, entry.getKey().toString(), entry.getValue(), pos));
        }
    }

    private static void verifyTerrainAndSurfaces(VerificationChecker check, ServerLevel level) {
        verifyRoute(check, level, "主径", MAIN_WALKING_ROUTE);
        verifyRoute(check, level, "近道", SHORTCUT_ROUTE);
        verifyRoute(check, level, "寄り道", DETOUR_ROUTE);
        ReefLayoutDefinition forest = forest();
        if (forest == null) {
            return;
        }
        verifyRouteCollisionClearance(check, level, forest, "近道", SHORTCUT_ROUTE);
        verifyRouteCollisionClearance(check, level, forest, "寄り道", DETOUR_ROUTE);
        check.expect(surfaceKindAt(forest, "shortcut_mid1") == 1, "近道は根張りの地表材として判定される");
        check.expect(surfaceKindAt(forest, "detour_bend") == 2, "寄り道は薄い砂利帯として判定される");
        check.expect(surfaceKindAt(forest, "main_turn_before_hut") == 3, "主径は固めた土として判定される");
        BlockState shortcutGround = groundState(level, forest.anchor("shortcut_mid1").position());
        BlockState detourGround = groundState(level, forest.anchor("detour_bend").position());
        BlockState mainGround = groundState(level, forest.anchor("main_turn_before_hut").position());
        check.expect(shortcutGround != null && shortcutGround.is(Blocks.ROOTED_DIRT), "近道の実地表が根張りの土になる");
        check.expect(detourGround != null && (detourGround.is(Blocks.GRAVEL) || detourGround.is(Blocks.PODZOL)),
                "寄り道の実地表が砂利/ポゾル帯になる");
        check.expect(mainGround != null && mainGround.is(Blocks.COARSE_DIRT), "主径の実地表が固めた土になる");
    }

    /** 枝路の地形があっても、根の茂みや小道具で身体の通り道を塞がないことを見る。根の門自体は別検証なので除く。 */
    private static void verifyRouteCollisionClearance(VerificationChecker check, ServerLevel level,
            ReefLayoutDefinition forest, String label, List<String> routeNames) {
        int obstructed = 0;
        StringBuilder positions = new StringBuilder();
        for (PathPoint point : routePoints(forest, routeNames)) {
            int centerX = (int) Math.round(point.x());
            int centerZ = (int) Math.round(point.z());
            boolean clearColumn = false;
            String firstBlocked = "";
            for (int dx = -1; dx <= 1 && !clearColumn; dx++) {
                for (int dz = -1; dz <= 1 && !clearColumn; dz++) {
                    int x = centerX + dx;
                    int z = centerZ + dz;
                    Integer ground = groundY(level, x, z, (int) Math.round(point.y()));
                    if (ground == null) {
                        continue;
                    }
                    boolean blocked = false;
                    for (int dy = 1; dy <= 2; dy++) {
                        BlockPos pos = new BlockPos(x, ground + dy, z);
                        BlockState state = level.getBlockState(pos);
                        if (state.is(UnderstoryBlocks.MOLDER_ROOT.get()) || state.getCollisionShape(level, pos).isEmpty()) {
                            continue;
                        }
                        blocked = true;
                        if (firstBlocked.isEmpty()) {
                            firstBlocked = "(" + x + "," + (ground + dy) + "," + z + ")"
                                    + state.getBlock().builtInRegistryHolder().key().location().getPath();
                        }
                        break;
                    }
                    clearColumn |= !blocked;
                }
            }
            if (!clearColumn) {
                obstructed++;
                positions.append('(').append(centerX).append(',').append(centerZ).append(")->")
                        .append(firstBlocked).append(' ');
            }
        }
        TheUnderstory.LOGGER.info("[VS-33] {} collision obstructed={} positions={}", label, obstructed, positions);
        check.expect(obstructed == 0, label + "の歩行芯を根の茂みや小道具が塞がない");
    }

    private static int surfaceKindAt(ReefLayoutDefinition forest, String anchorName) {
        LayoutAnchor anchor = forest.anchor(anchorName);
        return anchor == null ? -1 : IslandSkeleton.moonForestBranchSurfaceKind(forest, anchor.position().x(), anchor.position().z());
    }

    private static BlockState groundState(ServerLevel level, Position pos) {
        Integer y = groundY(level, pos.x(), pos.z(), pos.y());
        return y == null ? null : level.getBlockState(new BlockPos(pos.x(), y, pos.z()));
    }

    private static void verifyRoute(VerificationChecker check, ServerLevel level, String label, List<String> routeNames) {
        ReefLayoutDefinition forest = forest();
        if (forest == null) {
            check.expect(false, label + "検証に必要な月の林配置表がある");
            return;
        }
        List<PathPoint> points = routePoints(forest, routeNames);
        int walkable = 0;
        int maxUp = 0;
        int maxDrop = 0;
        int worstUpX = 0;
        int worstUpZ = 0;
        int worstDropX = 0;
        int worstDropZ = 0;
        Integer previous = null;
        for (PathPoint point : points) {
            Integer ground = groundY(level, (int) Math.round(point.x()), (int) Math.round(point.z()), (int) Math.round(point.y()));
            if (ground != null && ground >= 62) {
                walkable++;
                if (previous != null) {
                    int step = ground - previous;
                    if (step > maxUp) {
                        maxUp = step;
                        worstUpX = (int) Math.round(point.x());
                        worstUpZ = (int) Math.round(point.z());
                    }
                    if (-step > maxDrop) {
                        maxDrop = -step;
                        worstDropX = (int) Math.round(point.x());
                        worstDropZ = (int) Math.round(point.z());
                    }
                }
                previous = ground;
            }
        }
        TheUnderstory.LOGGER.info("[VS-33] {} walk samples={} walkable={} maxUp={} at=({}, {}) maxDrop={} at=({}, {})",
                label, points.size(), walkable, maxUp, worstUpX, worstUpZ, maxDrop, worstDropX, worstDropZ);
        check.expect(walkable == points.size(), label + "は全試料で歩ける地面を持つ");
        check.expect(maxUp <= 1 && maxDrop <= 3, label + "の高低差は通常の徒歩で越えられる");
    }

    private static List<PathPoint> routePoints(ReefLayoutDefinition forest, List<String> names) {
        List<Position> positions = new ArrayList<>();
        for (String name : names) {
            LayoutAnchor anchor = forest.anchor(name);
            if (anchor == null) {
                return List.of();
            }
            positions.add(anchor.position());
        }
        List<PathPoint> points = new ArrayList<>();
        for (int i = 0; i + 1 < positions.size(); i++) {
            Position a = positions.get(i);
            Position b = positions.get(i + 1);
            int steps = Math.max(1, (int) Math.ceil(Math.hypot(b.x() - a.x(), b.z() - a.z())));
            for (int step = i == 0 ? 0 : 1; step <= steps; step++) {
                double t = step / (double) steps;
                points.add(new PathPoint(
                        a.x() + (b.x() - a.x()) * t,
                        a.y() + (b.y() - a.y()) * t,
                        a.z() + (b.z() - a.z()) * t));
            }
        }
        return points;
    }

    private static Integer groundY(ServerLevel level, int x, int z, int fallbackY) {
        for (int y = fallbackY + 5; y >= fallbackY - 5; y--) {
            BlockState state = level.getBlockState(new BlockPos(x, y, z));
            if (VerificationWorld.isTerrainSurfaceBlock(state) || state.is(Blocks.STONE_BRICKS)
                    || state.is(Blocks.SPRUCE_PLANKS) || state.is(Blocks.COARSE_DIRT)) {
                return y;
            }
        }
        return null;
    }

    private static void verifyDecorationDensity(VerificationChecker check, ServerLevel level) {
        int letters = 0;
        int fruits = 0;
        int fireflies = 0;
        int roots = 0;
        for (BlockPos pos : BlockPos.betweenClosed(new BlockPos(235, 61, -25), new BlockPos(382, 91, 88))) {
            BlockState state = level.getBlockState(pos);
            if (state.is(UnderstoryBlocks.LETTER_LEAF.get())) {
                letters++;
            } else if (state.is(UnderstoryBlocks.UNRIPE_MOON_FRUIT.get())) {
                fruits++;
            } else if (state.is(UnderstoryBlocks.FIREFLY_GLOW.get())) {
                fireflies++;
            } else if (state.is(Blocks.MANGROVE_ROOTS)) {
                roots++;
            }
        }
        TheUnderstory.LOGGER.info("[VS-33] decoration counts letters={} fruits={} fireflies={} rootThickets={}",
                letters, fruits, fireflies, roots);
        check.expect(letters >= 80, "手紙の葉が色だけでなく森の遮蔽密度として見える量ある");
        check.expect(fruits >= 12, "摘めない青い実が果樹園で繰り返し見える");
        check.expect(fireflies >= 25, "枝路の蛍の残光が点列として読める");
        check.expect(roots >= 25, "根口の左右へ根の茂みが続く");
    }


    private static void verifyNewMaterialObjects(VerificationChecker check, ServerLevel level) {
        int presentMaterials = 0;
        int exposedMaterials = 0;
        int totalNewMaterials = 0;
        StringBuilder hidden = new StringBuilder();
        for (Map.Entry<ResourceLocation, PlacementDefinition> entry : UnderstoryContentManager.placements().entrySet()) {
            if (!entry.getKey().getPath().startsWith("chapter01/moon_forest/material_")) {
                continue;
            }
            totalNewMaterials++;
            String placementId = entry.getKey().toString();
            SalvageObjectEntity object = level.getEntitiesOfClass(SalvageObjectEntity.class,
                            new net.minecraft.world.phys.AABB(230, 55, -30, 385, 100, 95),
                            entity -> placementId.equals(entity.placementId()) && !entity.isRemoved())
                    .stream().findFirst().orElse(null);
            if (object == null) {
                hidden.append(entry.getKey().getPath()).append(":missing ");
                continue;
            }
            presentMaterials++;
            if (VerificationWorld.isVisiblyExposed(level, object.blockPosition())) {
                exposedMaterials++;
            } else {
                hidden.append(entry.getKey().getPath()).append("@").append(object.blockPosition().toShortString()).append(' ');
            }
        }
        TheUnderstory.LOGGER.info("[VS-33] new material objects present={}/{} exposed={} hidden={}",
                presentMaterials, totalNewMaterials, exposedMaterials, hidden);
        check.expect(presentMaterials == totalNewMaterials && totalNewMaterials == 14,
                "追加した素材系拾得物14点がすべて世界へ実体化する");
        check.expect(exposedMaterials == totalNewMaterials,
                "追加した素材系拾得物が地面や装飾へ埋まらず見える");
    }

    private static void verifySignsAndCanonCounts(VerificationChecker check, ServerLevel level) {
        ContentPlacementData placements = ContentPlacementService.placementData(level.getServer());
        boolean rotations = true;
        for (String id : List.of("chapter01/moon_forest/tx01_grf02", "chapter01/moon_forest/tx01_grf03", "chapter01/moon_forest/tx01_grf04", "chapter01/moon_forest/tx01_grf05")) {
            PlacementDefinition placement = UnderstoryContentManager.placements()
                    .get(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, id));
            Optional<Long> pos = placements.materializedPosition(TheUnderstory.MODID + ":" + id);
            rotations &= placement != null && placement.subject().isPresent() && pos.isPresent()
                    && level.getBlockState(BlockPos.of(pos.orElseThrow())).is(Blocks.OAK_SIGN)
                    && level.getBlockState(BlockPos.of(pos.orElseThrow())).getValue(StandingSignBlock.ROTATION)
                    == expectedRotation(placement.subject().orElseThrow());
        }
        check.expect(rotations, "前任落書き4箇所が数を変えずに経路向きへ回転する");
        long endings = UnderstoryContentManager.placements().values().stream()
                .filter(placement -> placement.lorePageId().isPresent())
                .filter(placement -> placement.lorePageId().orElseThrow().startsWith("understory:chapter01_end"))
                .count();
        check.expect(endings == 4, "第1章の結末の欠片はCP3+寄り道1の4個のまま");
    }

    private static int expectedRotation(String subject) {
        return switch (subject) {
            case "sign_southwest" -> 2;
            case "sign_west" -> 4;
            case "sign_northwest" -> 6;
            case "sign_north" -> 8;
            case "sign_northeast" -> 10;
            case "sign_east" -> 12;
            case "sign_southeast" -> 14;
            default -> 0;
        };
    }

    private static void verifyDynamicRoots(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        ContentPlacementData placements = ContentPlacementService.placementData(server);
        Map<String, BlockPos> roots = new HashMap<>();
        for (String role : List.of("forced", "shortcut", "detour")) {
            Optional<Long> pos = placements.materializedPosition("understory:chapter01/moon_forest/molder_root_" + role);
            pos.ifPresent(value -> roots.put(role, BlockPos.of(value)));
        }
        check.expect(roots.size() == 3, "没腐の根3節が実体化している");
        if (roots.size() != 3) {
            return;
        }
        ServerPlayer player = VerificationPlayers.realPlayer(level, "vs33_roots");
        for (String role : List.of("forced", "shortcut", "detour")) {
            BlockPos base = roots.get(role);
            player.setPos(base.getX() + 0.5D, base.getY() + 1.0D, base.getZ() + 0.5D);
            MoonlightEnvironmentService.tryOpenRootsForPlayer(level, player);
        }
        boolean glintsVisible = true;
        for (String role : List.of("forced", "shortcut", "detour")) {
            PlacementDefinition rootPlacement = UnderstoryContentManager.placements()
                    .get(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "chapter01/moon_forest/molder_root_" + role));
            glintsVisible &= rootPlacement != null && level.getBlockState(
                    MoonlightEnvironmentService.rootGlintPosition(roots.get(role), rootPlacement))
                    .is(UnderstoryBlocks.MOONLIGHT_STREAK.get());
        }
        check.expect(glintsVisible, "根口の手前に開閉手がかりの小さな月光がある");
        boolean allOpen = roots.values().stream().allMatch(base -> MoonlightEnvironmentService.rootIsOpen(level, base));
        check.expect(allOpen, "枝路へ移した根も根口の月光で開く");
        player.setPos(240.5D, 67.0D, 90.5D);
        long now = server.getTickCount();
        MoonlightEnvironmentService.closeEmptyDynamicRoots(level, now);
        MoonlightEnvironmentService.closeEmptyDynamicRoots(level, now + MoonlightEnvironmentService.closeDelayTicksForVerification());
        check.expect(MoonlightEnvironmentService.rootIsOpen(level, roots.get("forced")),
                "強制節はteachの証跡として開いたまま残る");
        check.expect(!MoonlightEnvironmentService.rootIsOpen(level, roots.get("shortcut"))
                        && !MoonlightEnvironmentService.rootIsOpen(level, roots.get("detour")),
                "近道・寄り道の根は利用者が離れると閉じる");
        player.setPos(roots.get("shortcut").getX() + 0.5D, roots.get("shortcut").getY() + 1.0D, roots.get("shortcut").getZ() + 0.5D);
        MoonlightEnvironmentService.tryOpenRootsForPlayer(level, player);
        check.expect(MoonlightEnvironmentService.rootIsOpen(level, roots.get("shortcut")),
                "閉じた近道の根は再接近で開き直す");
        player.discard();
    }

    private static void verifyMoonlightIntensity(VerificationChecker check, MinecraftServer server, ServerLevel level, MoonlightCycleData cycle) {
        List<BlockPos> streaks = MoonlightEnvironmentService.streakPositions();
        check.expect(!streaks.isEmpty(), "月光の筋の配置座標を計算できる");
        if (streaks.isEmpty()) {
            return;
        }
        BlockPos sample = streaks.stream().filter(level::isLoaded).findFirst().orElse(streaks.getFirst());
        cycle.resetForTest();
        MoonlightEnvironmentService.updateStreakIntensity(level, cycle);
        int inactive = level.getBlockState(sample).getValue(MoonlightStreakBlock.INTENSITY);
        cycle.activate();
        long gameTime = level.getGameTime();
        for (int i = 0; i < 810; i++) {
            cycle.tick(gameTime + i);
        }
        MoonlightEnvironmentService.updateStreakIntensity(level, cycle);
        int full = level.getBlockState(sample).getValue(MoonlightStreakBlock.INTENSITY);
        long timeBefore = level.getGameTime();
        MoonlightEnvironmentService.updateStreakIntensity(level, cycle);
        check.expect(inactive == 1 && full == 2, "月光の筋が非戦闘=標準・満月窓=強光へ変化する");
        check.expect(level.getGameTime() == timeBefore, "月光強度の更新は世界時刻を変えない");
        ServerPlayer noBasket = VerificationPlayers.realPlayer(level, "vs33_no_basket");
        check.expect(!MoonlightEnvironmentService.shouldActivateCombatCycle(noBasket),
                "動的月光はVS-25の戦闘開始条件を素通しで発火させない");
        noBasket.discard();
    }

    private static ReefLayoutDefinition forest() {
        return UnderstoryContentManager.reefLayout(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "moon_forest"));
    }

    private static Map<Long, Boolean> forceAreaChunks(ServerLevel level) {
        Map<Long, Boolean> forced = new HashMap<>();
        for (int cx = 14; cx <= 25; cx++) {
            for (int cz = -2; cz <= 6; cz++) {
                long key = ChunkPos.asLong(cx, cz);
                forced.putIfAbsent(key, level.getForcedChunks().contains(key));
                level.setChunkForced(cx, cz, true);
            }
        }
        return forced;
    }

    private static void restoreForcedChunks(ServerLevel level, Map<Long, Boolean> before) {
        for (Map.Entry<Long, Boolean> entry : before.entrySet()) {
            level.setChunkForced(ChunkPos.getX(entry.getKey()), ChunkPos.getZ(entry.getKey()), entry.getValue());
        }
    }

    private static void finish(MinecraftServer server, VerificationChecker check) {
        TheUnderstory.LOGGER.info("[VS-33] verification end: pass={} fail={}", check.pass, check.fail);
        if (Boolean.parseBoolean(System.getProperty("understory.vs33halt", "true"))) {
            VerificationChecker.haltServerIfGloballyEnabled(server);
        }
    }

    private record PathPoint(double x, double y, double z) {
    }
}
