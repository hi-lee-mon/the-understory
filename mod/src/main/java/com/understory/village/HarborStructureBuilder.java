package com.understory.village;

import com.understory.content.ContentDefinitions.StructureTemplateDefinition;
import com.understory.content.ReefLayoutDefinitions;
import com.understory.content.UnderstoryContentManager;
import com.understory.navigation.NavigationRouteContent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * C2-02：読まれなかった港の大型構造ビルダー。
 * 村の小構造と違い、矩形全面の基礎均しをしない。交差chunkを先に読み、
 * 一次導線の3B幅だけは配置前の状態へ戻すことで構造が主線を塞がないようにする。
 */
public final class HarborStructureBuilder {
    private HarborStructureBuilder() {
    }

    public static boolean supports(String kind) {
        return kind != null && kind.startsWith("harbor_")
                && UnderstoryContentManager.structureTemplateForKind(kind) != null;
    }

    public static BlockPos build(ServerLevel level, BlockPos anchor, String kind) {
        StructureTemplateDefinition definition = definition(kind);
        StructureTemplate template = template(level, definition);
        Vec3i size = template.getSize();
        BlockPos origin = anchor.offset(-size.getX() / 2, 0, -size.getZ() / 2);
        prepareIntersectingChunks(level, origin, size);
        Map<BlockPos, BlockState> routeBlocks = ownsRouteTraversal(kind)
                ? Map.of()
                : snapshotNavigationCorridor(level, origin, size);
        StructurePlaceSettings settings = new StructurePlaceSettings()
                .setIgnoreEntities(true)
                .setKnownShape(true)
                .setRandom(level.getRandom());
        template.placeInWorld(level, origin, origin, settings, level.getRandom(), 3);
        if (!"harbor_ship_mast".equals(kind)) {
            seatContactSupports(level, origin, size);
        }
        restoreNavigationCorridor(level, routeBlocks);
        return anchor;
    }

    /** 船乗船口と灯台階は、構造そのものが一次導線の通行面になる。地形復帰で意図した階を消さない。 */
    private static boolean ownsRouteTraversal(String kind) {
        return kind.startsWith("harbor_ship_")
                || "harbor_keeper_stairs".equals(kind)
                || "harbor_lighthouse".equals(kind);
    }

    private static StructureTemplateDefinition definition(String kind) {
        StructureTemplateDefinition definition = UnderstoryContentManager.structureTemplateForKind(kind);
        if (definition == null) {
            throw new IllegalStateException("港構造テンプレート定義がありません: " + kind);
        }
        return definition;
    }

    private static StructureTemplate template(ServerLevel level, StructureTemplateDefinition definition) {
        ResourceLocation id = ResourceLocation.parse(definition.template());
        return level.getServer().getStructureManager().getOrCreate(id);
    }

    /** 構造が跨ぐchunkへ暗黙書き込みさせず、配置前に明示的に生成/読込する。 */
    private static void prepareIntersectingChunks(ServerLevel level, BlockPos origin, Vec3i size) {
        int minChunkX = (origin.getX() >> 4) - 1;
        int maxChunkX = ((origin.getX() + size.getX() - 1) >> 4) + 1;
        int minChunkZ = (origin.getZ() >> 4) - 1;
        int maxChunkZ = ((origin.getZ() + size.getZ() - 1) >> 4) + 1;
        for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                level.getChunkSource().getChunk(chunkX, chunkZ, true);
            }
        }
    }

    /**
     * navigation routeの中心線から横1Bまでを保存する。3B幅の歩行帯を構造が食わないための保護で、
     * 15Bの案内圏全体を更地へ戻すものではない。
     */
    private static Map<BlockPos, BlockState> snapshotNavigationCorridor(ServerLevel level, BlockPos origin, Vec3i size) {
        Set<Long> columns = navigationCorridorColumns(origin, size);
        Map<BlockPos, BlockState> snapshot = new HashMap<>();
        for (long column : columns) {
            int x = (int) (column >> 32);
            int z = (int) column;
            int minY = Math.max(level.getMinBuildHeight(), origin.getY() - 2);
            int maxY = Math.min(origin.getY() + size.getY() - 1, origin.getY() + 6);
            for (int y = minY; y <= maxY; y++) {
                BlockPos pos = new BlockPos(x, y, z);
                snapshot.put(pos, level.getBlockState(pos));
            }
        }
        return snapshot;
    }

    private static Set<Long> navigationCorridorColumns(BlockPos origin, Vec3i size) {
        NavigationRouteContent.NavigationRoute navigation = NavigationRouteContent.routes().get("unread_harbor");
        ReefLayoutDefinitions.ReefLayoutDefinition layout = UnderstoryContentManager.reefLayout(
                ResourceLocation.fromNamespaceAndPath("understory", "unread_harbor"));
        if (navigation == null || layout == null) {
            return Set.of();
        }
        Set<Long> columns = new HashSet<>();
        int minX = origin.getX() - 2;
        int maxX = origin.getX() + size.getX() + 1;
        int minZ = origin.getZ() - 2;
        int maxZ = origin.getZ() + size.getZ() + 1;
        for (NavigationRouteContent.RoutePath path : navigation.paths()) {
            List<BlockPos> points = path.anchors().stream()
                    .map(layout::anchor)
                    .filter(java.util.Objects::nonNull)
                    .map(anchor -> new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z()))
                    .toList();
            for (int i = 0; i + 1 < points.size(); i++) {
                BlockPos a = points.get(i);
                BlockPos b = points.get(i + 1);
                int steps = Math.max(1, (int) Math.ceil(Math.max(Math.abs(b.getX() - a.getX()), Math.abs(b.getZ() - a.getZ())) * 2.0D));
                for (int step = 0; step <= steps; step++) {
                    double u = step / (double) steps;
                    int x = (int) Math.round(a.getX() + (b.getX() - a.getX()) * u);
                    int z = (int) Math.round(a.getZ() + (b.getZ() - a.getZ()) * u);
                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            int cx = x + dx;
                            int cz = z + dz;
                            if (cx >= minX && cx <= maxX && cz >= minZ && cz <= maxZ) {
                                columns.add(packColumn(cx, cz));
                            }
                        }
                    }
                }
            }
        }
        return columns;
    }

    private static long packColumn(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }

    private static void restoreNavigationCorridor(ServerLevel level, Map<BlockPos, BlockState> snapshot) {
        for (Map.Entry<BlockPos, BlockState> entry : snapshot.entrySet()) {
            BlockState placed = level.getBlockState(entry.getKey());
            if (placed.getBlock() instanceof net.minecraft.world.level.block.StairBlock) {
                continue;
            }
            level.setBlock(entry.getKey(), entry.getValue(), 3);
        }
    }

    /** 接地している柱・壁・床の下だけを埋める。全面 foundation ではなく、既に固い地面へは触らない。 */
    private static void seatContactSupports(ServerLevel level, BlockPos origin, Vec3i size) {
        for (int x = 0; x < size.getX(); x++) {
            for (int z = 0; z < size.getZ(); z++) {
                boolean edgeOrRib = x == 0 || z == 0 || x == size.getX() - 1 || z == size.getZ() - 1
                        || (x % 3 == 0 && z % 3 == 0);
                if (!edgeOrRib) {
                    continue;
                }
                int scanDepth = Math.min(size.getY(), 6);
                for (int y = 0; y < scanDepth; y++) {
                    BlockPos structural = origin.offset(x, y, z);
                    BlockState state = level.getBlockState(structural);
                    if (state.isAir() || state.canBeReplaced()) {
                        continue;
                    }
                    fillSupportBelow(level, structural.below());
                    break;
                }
            }
        }
    }

    private static void fillSupportBelow(ServerLevel level, BlockPos start) {
        int filled = 0;
        BlockPos.MutableBlockPos cursor = start.mutable();
        while (filled < 4) {
            BlockState current = level.getBlockState(cursor);
            if (!current.isAir() && !current.canBeReplaced() && !current.is(Blocks.WATER)) {
                return;
            }
            level.setBlock(cursor, Blocks.MOSSY_STONE_BRICKS.defaultBlockState(), 3);
            cursor.move(0, -1, 0);
            filled++;
        }
    }
}
