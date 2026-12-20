package com.understory.foreign;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * 縁の地・異物サイトの位置決め、地形捕捉、worldgen段階生成を担当する内部service。
 * 公開入口は従来どおりForeignChunkServiceへ残し、ここでは地形と生成順序だけを扱う。
 */
final class ForeignSiteTerrainService {
    private static final String SHARED_EDGE_ID = "edge_spawn_guarantee";
    private static final String SHARED_FOREIGN_ID = "foreign_shared_spawn";
    private static final int FOREIGN_RADIUS = 20;
    private static final int EDGE_RADIUS = 9;
    private static final int WORLDGEN_STAGE_COLUMNS_PER_TICK = 1;

    private static final ConcurrentLinkedQueue<PendingWorldgenSeed> PENDING_WORLDGEN_SEEDS = new ConcurrentLinkedQueue<>();

    private record PendingWorldgenSeed(MinecraftServer server, BlockPos center, boolean useLandFallback) {
    }

    private ForeignSiteTerrainService() {
    }

    static ForeignWorldData data(MinecraftServer server) {
        return server.overworld().getDataStorage()
                .computeIfAbsent(ForeignWorldData.factory(), ForeignWorldData.DATA_NAME);
    }

    /** スポーン圏内に保証された共有縁の地。番人などの現実側接続NPCが同じ正本位置を引く。 */
    static Optional<ForeignWorldData.ForeignSite> sharedEdgeLand(MinecraftServer server) {
        return data(server).site(SHARED_EDGE_ID);
    }

    /** 検証・後方互換用に、fallbackを許可した共有サイト保証を行う。 */
    public static void ensureSharedSites(MinecraftServer server) {
        ensureSharedSites(server, true);
    }

    /** 共有ワールド生成分と、必要なら異物fallbackを用意する。 */
    static void ensureSharedSites(MinecraftServer server, boolean allowForeignFallback) {
        ForeignWorldData data = data(server);
        if (data.site(SHARED_EDGE_ID).isEmpty()) {
            createEdgeLand(server, SHARED_EDGE_ID, plannedSharedEdgePosition(server));
        }
        if (allowForeignFallback && data.site(SHARED_FOREIGN_ID).isEmpty()) {
            // biome modifier登録自体が欠けた環境でも生成保証を落とさない。
            seedSharedForeignFallback(server);
        }
    }

    static boolean foreignWorldgenModifierAvailable(MinecraftServer server) {
        return server.registryAccess()
                .registryOrThrow(net.neoforged.neoforge.registries.NeoForgeRegistries.Keys.BIOME_MODIFIERS)
                .containsKey(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("understory", "foreign_object"));
    }

    /** 生成前の検証が同じ座標を先取りして地形を保存できるよう、保証生成の計算を公開する。 */
    public static BlockPos plannedSharedEdgePosition(MinecraftServer server) {
        return findOpenLandPosition(server.overworld(), server.overworld().getSharedSpawnPos(), 96, hashCode("edge", server.overworld().getSeed()));
    }

    public static BlockPos plannedSharedForeignPosition(MinecraftServer server) {
        return plannedSharedForeignPlanarPosition(server);
    }

    /** worldgen中に高さ探索せず比較できる、共有異物のシード決定論平面位置。 */
    public static BlockPos plannedSharedForeignPlanarPosition(MinecraftServer server) {
        BlockPos spawn = server.overworld().getSharedSpawnPos();
        long hash = hashCode("foreign_worldgen_plan", server.overworld().getSeed());
        double angle = Math.floorMod(hash, 360) * Math.PI / 180.0D;
        int radius = 112 + Math.floorMod((int) (hash >>> 8), 5) * 8;
        int x = spawn.getX() + (int) Math.round(Math.cos(angle) * radius);
        int z = spawn.getZ() + (int) Math.round(Math.sin(angle) * radius);
        return new BlockPos(x, spawn.getY(), z);
    }

    /** biome modifierを拾えなかった環境や、目標chunk不適地の評価後に使うfallback。こちらはS1と同じ陸地探索を使う。 */
    private static boolean seedSharedForeignFallback(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        BlockPos center = findLandPosition(overworld, overworld.getSharedSpawnPos(), 112,
                hashCode("foreign", overworld.getSeed()), occupiedSiteCenters(server), 64);
        return seedSharedForeignAt(server, center);
    }

    /**
     * worldgenスレッドではSavedDataへ触れず、論理位置だけをserver tickへ引き渡す。
     * ここでチャンク要求や台帳走査をすると、生成スレッドとサーバー本体が相互に止まりうる。
     */
    public static boolean queueSharedForeignFromWorldgen(MinecraftServer server, int surfaceY) {
        BlockPos planar = plannedSharedForeignPlanarPosition(server);
        int centerY = surfaceY;
        if (centerY <= server.overworld().getMinBuildHeight()) {
            centerY = planar.getY();
        }
        PENDING_WORLDGEN_SEEDS.add(new PendingWorldgenSeed(server, new BlockPos(planar.getX(), centerY, planar.getZ()), false));
        return true;
    }

    /** 目標chunkへ到達したが海上/水底だったとき、worldgen評価後にだけ従来の陸地探索へ逃がす。 */
    public static boolean queueSharedForeignFallbackFromWorldgen(MinecraftServer server) {
        PENDING_WORLDGEN_SEEDS.add(new PendingWorldgenSeed(server, BlockPos.ZERO, true));
        return true;
    }

    /** server tick本体と起動時検証の双方が、worldgenスレッドからの引き渡しを同じ順序で消費する。 */
    public static void processQueuedWorldgenSeeds(MinecraftServer server) {
        PendingWorldgenSeed pending;
        while ((pending = PENDING_WORLDGEN_SEEDS.poll()) != null) {
            if (pending.server() == server) {
                if (pending.useLandFallback()) {
                    seedSharedForeignFallback(server);
                } else {
                    seedSharedForeignAt(server, pending.center());
                }
            }
        }
    }

    private static boolean seedSharedForeignAt(MinecraftServer server, BlockPos center) {
        ForeignWorldData data = data(server);
        if (data.site(SHARED_FOREIGN_ID).isPresent()) {
            return false;
        }
        int variant = Math.floorMod(hashCode(SHARED_FOREIGN_ID, server.overworld().getSeed()), 2);
        data.putSite(SHARED_FOREIGN_ID, ForeignWorldData.KIND_FOREIGN, center, FOREIGN_RADIUS, variant, null,
                ForeignWorldData.GENERATION_WORLDGEN_STAGED);
        return true;
    }

    static BlockPos plannedPersonalForeignPosition(MinecraftServer server, String id) {
        return findLandPosition(server.overworld(), server.overworld().getSharedSpawnPos(), 104,
                hashCode(id, server.overworld().getSeed()), occupiedSiteCenters(server), 64);
    }

    public static ForeignWorldData.ForeignSite createForeignSite(MinecraftServer server, String id, BlockPos center, UUID owner) {
        long startNanos = System.nanoTime();
        ForeignWorldData data = data(server);
        int variant = Math.floorMod(hashCode(id, server.overworld().getSeed()), 2);
        ForeignWorldData.ForeignSite site = data.putSite(id, ForeignWorldData.KIND_FOREIGN, center, FOREIGN_RADIUS, variant, owner);
        generateForeignOverlay(server.overworld(), site);
        data.setDirty();
        com.understory.measurement.MeasurementGameplayService.recordForeignSiteGeneration(
                server, "foreign_overlay_capture_wall", System.nanoTime() - startNanos);
        return site;
    }

    public static ForeignWorldData.ForeignSite createEdgeLand(MinecraftServer server, String id, BlockPos center) {
        long startNanos = System.nanoTime();
        ForeignWorldData data = data(server);
        ForeignWorldData.ForeignSite site = data.putSite(id, ForeignWorldData.KIND_EDGE_LAND, center, EDGE_RADIUS, 0, null);
        buildEdgeLand(server.overworld(), site);
        site.edgeBuilt = true;
        data.setDirty();
        com.understory.measurement.MeasurementGameplayService.recordForeignSiteGeneration(
                server, "edge_land_build_wall", System.nanoTime() - startNanos);
        return site;
    }

    private static List<BlockPos> occupiedSiteCenters(MinecraftServer server) {
        List<BlockPos> centers = new ArrayList<>();
        for (ForeignWorldData.ForeignSite site : data(server).sites().values()) {
            centers.add(site.centerPos());
        }
        return centers;
    }

    static BlockPos findLandPosition(ServerLevel level, BlockPos base, int preferredRadius, long hash) {
        return findLandPosition(level, base, preferredRadius, hash, List.of(), 0);
    }

    private static BlockPos findLandPosition(
            ServerLevel level,
            BlockPos base,
            int preferredRadius,
            long hash,
            List<BlockPos> avoidCenters,
            int avoidRadius) {
        int seaLevel = level.getChunkSource().getGenerator().getSeaLevel();
        double baseAngle = Math.floorMod(hash, 360) * Math.PI / 180.0;
        for (int attempt = 0; attempt < 96; attempt++) {
            double angle = baseAngle + attempt * Math.PI / 8.0;
            int radius = Math.min(152, preferredRadius + (attempt / 16) * 24 + (attempt % 2) * 8);
            int x = base.getX() + (int) Math.round(Math.cos(angle) * radius);
            int z = base.getZ() + (int) Math.round(Math.sin(angle) * radius);
            level.getChunkSource().getChunk(x >> 4, z >> 4, true);
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            BlockPos ground = findTopSolid(level, x, y - 1, z);
            if (ground != null && ground.getY() + 1 > seaLevel && isClearOf(ground.above(), avoidCenters, avoidRadius)) {
                return ground.above();
            }
        }
        int x = base.getX() + preferredRadius;
        int z = base.getZ();
        level.getChunkSource().getChunk(x >> 4, z >> 4, true);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        BlockPos ground = findTopSolid(level, x, y - 1, z);
        BlockPos fallback = ground == null ? new BlockPos(x, y, z) : ground.above();
        return fallback;
    }

    private static boolean isClearOf(BlockPos pos, List<BlockPos> avoidCenters, int avoidRadius) {
        if (avoidCenters.isEmpty() || avoidRadius <= 0) {
            return true;
        }
        long limit = (long) avoidRadius * avoidRadius;
        for (BlockPos avoid : avoidCenters) {
            long dx = pos.getX() - avoid.getX();
            long dz = pos.getZ() - avoid.getZ();
            if (dx * dx + dz * dz < limit) {
                return false;
            }
        }
        return true;
    }

    /** 縁の地は最初の安全な探索場なので、崖面や樹冠へ潰れない平らな開地を優先する。 */
    private static BlockPos findOpenLandPosition(ServerLevel level, BlockPos base, int preferredRadius, long hash) {
        int seaLevel = level.getChunkSource().getGenerator().getSeaLevel();
        double baseAngle = Math.floorMod(hash, 360) * Math.PI / 180.0;
        for (int attempt = 0; attempt < 48; attempt++) {
            double angle = baseAngle + attempt * Math.PI / 12.0;
            int radius = preferredRadius + (attempt % 4) * 16;
            int x = base.getX() + (int) Math.round(Math.cos(angle) * radius);
            int z = base.getZ() + (int) Math.round(Math.sin(angle) * radius);
            level.getChunkSource().getChunk(x >> 4, z >> 4, true);
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            if (y > seaLevel && isOpenFlatLand(level, x, y, z)) {
                return new BlockPos(x, y, z);
            }
        }
        return findLandPosition(level, base, preferredRadius, hash);
    }

    private static boolean isOpenFlatLand(ServerLevel level, int centerX, int centerY, int centerZ) {
        int minY = centerY;
        int maxY = centerY;
        int foliage = 0;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                int x = centerX + dx;
                int z = centerZ + dz;
                level.getChunkSource().getChunk(x >> 4, z >> 4, true);
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
                for (int dy = -1; dy <= 7; dy++) {
                    BlockState state = level.getBlockState(new BlockPos(x, y + dy, z));
                    if (state.is(net.minecraft.tags.BlockTags.LEAVES) || state.is(net.minecraft.tags.BlockTags.LOGS)) {
                        foliage++;
                    }
                }
            }
        }
        return maxY - minY <= 3 && foliage <= 2;
    }

    private record ScanCell(int dx, int dz, boolean central) {
    }

    /** 中央3x3を先に、外周を後に走査する。中央が円形走査へ重複して通常材で上書きされないよう外側では除外する。 */
    private static List<ScanCell> foreignScanCells(ForeignWorldData.ForeignSite site) {
        List<ScanCell> cells = new ArrayList<>();
        Set<Long> seen = new LinkedHashSet<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                cells.add(new ScanCell(dx, dz, true));
                seen.add(packCell(dx, dz));
            }
        }
        for (int dx = -site.radius; dx <= site.radius; dx += 3) {
            for (int dz = -site.radius; dz <= site.radius; dz += 3) {
                double distance = Math.sqrt(dx * dx + dz * dz);
                if (distance > site.radius || seen.contains(packCell(dx, dz))) {
                    continue;
                }
                long hash = hashCode(site.id + ":" + dx + ":" + dz, site.variant);
                if (Math.floorMod(hash, 100) < 34) {
                    continue;
                }
                cells.add(new ScanCell(dx, dz, false));
            }
        }
        return cells;
    }

    private static long packCell(int dx, int dz) {
        return ((long) dx + 1024L) * 4096L + (long) dz + 1024L;
    }

    private static void captureForeignOverlayCell(ServerLevel level, ForeignWorldData.ForeignSite site, ScanCell cell) {
        BlockPos center = site.centerPos();
        int x = center.getX() + cell.dx();
        int z = center.getZ() + cell.dz();
        level.getChunkSource().getChunk(x >> 4, z >> 4, true);
        int airY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        BlockPos solid = findTopSolid(level, x, airY - 1, z);
        if (solid == null) {
            return;
        }
        BlockState fake;
        if (cell.central()) {
            fake = (cell.dx() == 0 && cell.dz() == 0)
                    ? Blocks.CRYING_OBSIDIAN.defaultBlockState()
                    : Blocks.TINTED_GLASS.defaultBlockState();
        } else {
            long hash = hashCode(site.id + ":" + cell.dx() + ":" + cell.dz(), site.variant);
            fake = foreignSurfaceState(site.variant, hash);
        }
        site.overlayBlocks.put(solid, new ForeignWorldData.OverlayBlock(level.getBlockState(solid), fake));
    }

    private static void generateForeignOverlay(ServerLevel level, ForeignWorldData.ForeignSite site) {
        for (ScanCell cell : foreignScanCells(site)) {
            captureForeignOverlayCell(level, site, cell);
        }
    }

    /** worldgen発生分の地表捕捉を少量ずつ進める。完了通知は呼び出し側へ委ね、責務を地形捕捉へ限定する。 */
    static boolean processWorldgenStaging(
            MinecraftServer server,
            java.util.function.Consumer<ForeignWorldData.ForeignSite> readyCallback) {
        ForeignWorldData data = data(server);
        ServerLevel overworld = server.overworld();
        boolean didWork = false;
        for (ForeignWorldData.ForeignSite site : data.sites().values()) {
            if (!site.isForeign() || !ForeignWorldData.GENERATION_WORLDGEN_STAGED.equals(site.generationMode)) {
                continue;
            }
            List<ScanCell> cells = foreignScanCells(site);
            int end = Math.min(cells.size(), site.overlayCursor + WORLDGEN_STAGE_COLUMNS_PER_TICK);
            if (!cells.isEmpty()) {
                didWork = true;
            }
            for (int i = site.overlayCursor; i < end; i++) {
                captureForeignOverlayCell(overworld, site, cells.get(i));
            }
            if (end >= cells.size()) {
                data.markWorldgenReady(site);
                readyCallback.accept(site);
            } else {
                data.markStagingProgress(site, end);
            }
        }
        return didWork;
    }

    static BlockPos findTopSolid(ServerLevel level, int x, int startY, int z) {
        for (int y = startY; y >= startY - 24 && y >= level.getMinBuildHeight(); y--) {
            BlockPos pos = new BlockPos(x, y, z);
            BlockState state = level.getBlockState(pos);
            if (state.is(net.minecraft.tags.BlockTags.LOGS) || state.is(net.minecraft.tags.BlockTags.LEAVES)) {
                continue;
            }
            if (!state.isAir() && !state.canBeReplaced() && state.getFluidState().isEmpty()) {
                return pos;
            }
        }
        return null;
    }

    private static BlockState foreignSurfaceState(int variant, long hash) {
        if (variant == 0) {
            return switch (Math.floorMod((int) hash, 4)) {
                case 0 -> Blocks.END_STONE.defaultBlockState();
                case 1 -> Blocks.PURPUR_BLOCK.defaultBlockState();
                case 2 -> Blocks.CRYING_OBSIDIAN.defaultBlockState();
                default -> Blocks.TINTED_GLASS.defaultBlockState();
            };
        }
        return switch (Math.floorMod((int) hash, 4)) {
            case 0 -> Blocks.CALCITE.defaultBlockState();
            case 1 -> Blocks.BONE_BLOCK.defaultBlockState();
            case 2 -> Blocks.WHITE_STAINED_GLASS.defaultBlockState();
            default -> Blocks.SMOOTH_QUARTZ.defaultBlockState();
        };
    }

    private static void buildEdgeLand(ServerLevel level, ForeignWorldData.ForeignSite site) {
        BlockPos center = site.centerPos();
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) > 4) {
                    continue;
                }
                int x = center.getX() + dx;
                int z = center.getZ() + dz;
                level.getChunkSource().getChunk(x >> 4, z >> 4, true);
                int airY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                BlockPos floor = new BlockPos(x, airY - 1, z);
                BlockState existing = level.getBlockState(floor);
                if (isNaturalTerrain(existing)) {
                    boolean edge = Math.max(Math.abs(dx), Math.abs(dz)) >= 3;
                    level.setBlock(floor, edge
                            ? Blocks.GRAVEL.defaultBlockState()
                            : Blocks.COARSE_DIRT.defaultBlockState(), 3);
                }
                for (int dy = 0; dy <= 2; dy++) {
                    BlockPos clear = new BlockPos(x, airY + dy, z);
                    if (isReplaceableNatural(level.getBlockState(clear))) {
                        level.removeBlock(clear, false);
                    }
                }
            }
        }
        // S2-06：縁の地の遺構は固定パーツプールへ移し、劣化はprocessorプロファイルで付ける。
        // 4箇所の見え方だけを変え、宝箱や導線などの機能差は作らない。
        for (int i = 0; i < 4; i++) {
            double angle = i * Math.PI * 2.0 / 4.0 + 0.35;
            int x = center.getX() + (int) Math.round(Math.cos(angle) * 3.0);
            int z = center.getZ() + (int) Math.round(Math.sin(angle) * 3.0);
            int airY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            com.understory.village.EdgeRuinTemplateBuilder.place(level, new BlockPos(x, airY, z), i + site.variant);
        }
        // 小規模・安全な寄り道として読めるよう、中心部だけは低い照度を確保する。
        // 完全な mob-proof 施設にはせず、初手で松明を置ける素材も宝箱へ添える骨格に留める。
        int[][] torchOffsets = {{2, 0}, {-2, 0}, {0, 2}, {0, -2}};
        for (int[] offset : torchOffsets) {
            int x = center.getX() + offset[0];
            int z = center.getZ() + offset[1];
            int airY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            BlockPos torch = new BlockPos(x, airY, z);
            if ((level.isEmptyBlock(torch) || isReplaceableNatural(level.getBlockState(torch)))
                    && !level.getBlockState(torch.below()).isAir()) {
                level.setBlock(torch, Blocks.TORCH.defaultBlockState(), 3);
            }
        }
        // 色抜けした破片を外周へまき、遠くでは白い違和感、近くでは廃墟という三段発見の前段にする。
        for (int i = 0; i < 14; i++) {
            double angle = i * Math.PI * 2.0 / 14.0 + (site.centerPos().getX() % 7) * 0.03;
            double radius = 6.0 + (i % 3);
            int x = center.getX() + (int) Math.round(Math.cos(angle) * radius);
            int z = center.getZ() + (int) Math.round(Math.sin(angle) * radius);
            level.getChunkSource().getChunk(x >> 4, z >> 4, true);
            int airY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            BlockPos fragment = new BlockPos(x, airY, z);
            if ((level.isEmptyBlock(fragment) || isReplaceableNatural(level.getBlockState(fragment)))
                    && isNaturalTerrain(level.getBlockState(fragment.below()))) {
                level.setBlock(fragment, i % 2 == 0
                        ? Blocks.CALCITE.defaultBlockState()
                        : Blocks.BONE_BLOCK.defaultBlockState(), 3);
            }
        }
        int chestX = center.getX() + 1;
        int chestZ = center.getZ();
        int chestY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, chestX, chestZ);
        BlockPos chestPos = new BlockPos(chestX, chestY, chestZ);
        level.setBlock(chestPos, Blocks.CHEST.defaultBlockState(), 3);
        if (level.getBlockEntity(chestPos) instanceof ChestBlockEntity chest) {
            chest.setItem(0, new ItemStack(Items.OAK_LOG, 12));
            chest.setItem(1, new ItemStack(Items.COAL, 6));
            chest.setItem(2, new ItemStack(Items.BREAD, 4));
            chest.setItem(3, new ItemStack(Items.COBBLESTONE, 8));
            chest.setItem(4, new ItemStack(Items.TORCH, 8));
            chest.setChanged();
        }
    }

    private static boolean isNaturalTerrain(BlockState state) {
        return state.is(Blocks.GRASS_BLOCK)
                || state.is(Blocks.DIRT)
                || state.is(Blocks.COARSE_DIRT)
                || state.is(Blocks.PODZOL)
                || state.is(Blocks.SAND)
                || state.is(Blocks.GRAVEL)
                || state.is(Blocks.STONE)
                || state.is(Blocks.CLAY);
    }

    private static boolean isReplaceableNatural(BlockState state) {
        return state.isAir()
                || state.canBeReplaced()
                || state.is(Blocks.SHORT_GRASS)
                || state.is(Blocks.TALL_GRASS)
                || state.is(Blocks.FERN)
                || state.is(Blocks.LARGE_FERN)
                || state.is(Blocks.DEAD_BUSH);
    }

    static long hashCode(String value, long salt) {
        long hash = 1125899906842597L;
        for (int i = 0; i < value.length(); i++) {
            hash = 31 * hash + value.charAt(i);
        }
        hash ^= salt * 0x9E3779B97F4A7C15L;
        hash ^= hash >>> 29;
        hash *= 0xbf58476d1ce4e5b9L;
        hash ^= hash >>> 32;
        return hash;
    }
}
