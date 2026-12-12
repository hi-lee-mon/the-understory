package com.understory.village;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** VS-22：村中核棟の骨格を決定論的に組み立てる。最終的な装飾・素材は後続チケット。 */
public final class VillageStructureBuilder {
    private VillageStructureBuilder() {
    }

    public static BlockPos build(ServerLevel level, BlockPos anchor, String kind) {
        // 村プロットのアンカー高さを正本にする。既存構造物や灯りを Heightmap 経由で拾うと、
        // 台帳喪失後の再構成が自分の屋根の上へ乗り上げる。
        int floorY = anchor.getY();
        BlockPos floor = new BlockPos(anchor.getX(), floorY, anchor.getZ());
        switch (kind) {
            case "common_bin_shelter" -> buildOpenShelter(level, floor, false);
            case "common_discard_site" -> buildOpenShelter(level, floor, true);
            case "bulletin_board" -> buildNoticeBoard(level, floor);
            case "naming_stand" -> buildNamingStand(level, floor);
            case "listening_place" -> buildListeningPlace(level, floor);
            case "training_ground" -> buildTrainingGround(level, floor);
            case "archive", "newspaper_office", "edge_resident_home", "visitor_lodging", "training_hall" -> buildHut(level, floor, kind);
            default -> throw new IllegalStateException("未知の村構造種別です: " + kind);
        }
        return floor;
    }

    private static void buildHut(ServerLevel level, BlockPos center, String kind) {
        int halfX = "visitor_lodging".equals(kind) || "edge_resident_home".equals(kind) ? 3 : 2;
        int halfZ = 2;
        clear(level, center.getX() - halfX, center.getX() + halfX, center.getY(), center.getY() + 5,
                center.getZ() - halfZ, center.getZ() + halfZ);
        fill(level, center.getX() - halfX, center.getX() + halfX, center.getY(), center.getY(),
                center.getZ() - halfZ, center.getZ() + halfZ, Blocks.SPRUCE_PLANKS.defaultBlockState());
        fillAirFoundation(level, center.getX() - halfX, center.getX() + halfX, center.getY() - 1,
                center.getZ() - halfZ, center.getZ() + halfZ);
        for (int y = center.getY() + 1; y <= center.getY() + 3; y++) {
            for (int x = center.getX() - halfX; x <= center.getX() + halfX; x++) {
                for (int z = center.getZ() - halfZ; z <= center.getZ() + halfZ; z++) {
                    boolean edge = x == center.getX() - halfX || x == center.getX() + halfX
                            || z == center.getZ() - halfZ || z == center.getZ() + halfZ;
                    boolean door = z == center.getZ() + halfZ && x == center.getX() && y <= center.getY() + 2;
                    if (edge && !door) {
                        boolean corner = (x == center.getX() - halfX || x == center.getX() + halfX)
                                && (z == center.getZ() - halfZ || z == center.getZ() + halfZ);
                        set(level, x, y, z, (corner ? Blocks.SPRUCE_LOG : Blocks.OAK_PLANKS).defaultBlockState());
                    } else {
                        set(level, x, y, z, Blocks.AIR.defaultBlockState());
                    }
                }
            }
        }
        fill(level, center.getX() - halfX - 1, center.getX() + halfX + 1, center.getY() + 4, center.getY() + 4,
                center.getZ() - halfZ - 1, center.getZ() + halfZ + 1, Blocks.SPRUCE_SLAB.defaultBlockState());
        switch (kind) {
            case "archive" -> {
                set(level, center.getX(), center.getY() + 1, center.getZ(), Blocks.LECTERN.defaultBlockState());
                set(level, center.getX() - 1, center.getY() + 1, center.getZ() - 1, Blocks.BOOKSHELF.defaultBlockState());
                set(level, center.getX() + 1, center.getY() + 1, center.getZ() - 1, Blocks.BOOKSHELF.defaultBlockState());
                set(level, center.getX() - 1, center.getY() + 2, center.getZ() - 1, Blocks.BOOKSHELF.defaultBlockState());
            }
            case "newspaper_office" -> {
                set(level, center.getX(), center.getY() + 1, center.getZ(), Blocks.LECTERN.defaultBlockState());
                set(level, center.getX() - 1, center.getY() + 1, center.getZ(), Blocks.CARTOGRAPHY_TABLE.defaultBlockState());
                set(level, center.getX() + 1, center.getY() + 1, center.getZ(), Blocks.BARREL.defaultBlockState());
            }
            case "edge_resident_home" -> {
                set(level, center.getX() - 1, center.getY() + 1, center.getZ(), Blocks.CHEST.defaultBlockState());
                set(level, center.getX() + 1, center.getY() + 1, center.getZ(), Blocks.HAY_BLOCK.defaultBlockState());
            }
            case "visitor_lodging" -> {
                set(level, center.getX() - 1, center.getY() + 1, center.getZ(), Blocks.HAY_BLOCK.defaultBlockState());
                set(level, center.getX() + 1, center.getY() + 1, center.getZ(), Blocks.HAY_BLOCK.defaultBlockState());
                set(level, center.getX(), center.getY() + 1, center.getZ() - 1, Blocks.CHEST.defaultBlockState());
            }
            case "training_hall" -> {
                set(level, center.getX(), center.getY() + 1, center.getZ(), com.understory.block.UnderstoryBlocks.SALVAGE_FORGE.get().defaultBlockState());
                set(level, center.getX() - 1, center.getY() + 1, center.getZ(), Blocks.BLAST_FURNACE.defaultBlockState());
            }
            default -> {
            }
        }
    }

    private static void buildOpenShelter(ServerLevel level, BlockPos center, boolean discardSite) {
        if (discardSite) {
            clear(level, center.getX() - 2, center.getX() + 2, center.getY(), center.getY() + 5,
                    center.getZ() - 2, center.getZ() + 2);
            fill(level, center.getX() - 2, center.getX() + 2, center.getY(), center.getY(),
                    center.getZ() - 2, center.getZ() + 2, Blocks.COARSE_DIRT.defaultBlockState());
        } else {
            // 共同箱は VS-10 の機能接触点。骨格屋根を足すだけで、箱そのものは消さない。
            clear(level, center.getX() - 2, center.getX() + 2, center.getY() + 2, center.getY() + 5,
                    center.getZ() - 2, center.getZ() + 2);
            for (int x = center.getX() - 2; x <= center.getX() + 2; x++) {
                for (int z = center.getZ() - 2; z <= center.getZ() + 2; z++) {
                    if (x != center.getX() || z != center.getZ()) {
                        set(level, x, center.getY(), z, Blocks.COARSE_DIRT.defaultBlockState());
                    }
                }
            }
        }
        for (int x : new int[]{center.getX() - 2, center.getX() + 2}) {
            for (int z : new int[]{center.getZ() - 2, center.getZ() + 2}) {
                fill(level, x, x, center.getY() + 1, center.getY() + 3, z, z, Blocks.SPRUCE_FENCE.defaultBlockState());
            }
        }
        fill(level, center.getX() - 3, center.getX() + 3, center.getY() + 4, center.getY() + 4,
                center.getZ() - 3, center.getZ() + 3, Blocks.SPRUCE_SLAB.defaultBlockState());
        if (discardSite) {
            set(level, center.getX(), center.getY() + 1, center.getZ(), Blocks.COMPOSTER.defaultBlockState());
        }
    }

    private static void buildNoticeBoard(ServerLevel level, BlockPos center) {
        clear(level, center.getX() - 1, center.getX() + 1, center.getY(), center.getY() + 4,
                center.getZ() - 1, center.getZ() + 1);
        fill(level, center.getX() - 1, center.getX() + 1, center.getY(), center.getY(),
                center.getZ(), center.getZ(), Blocks.SPRUCE_PLANKS.defaultBlockState());
        fill(level, center.getX() - 1, center.getX() + 1, center.getY() + 1, center.getY() + 2,
                center.getZ(), center.getZ(), Blocks.OAK_PLANKS.defaultBlockState());
        set(level, center.getX(), center.getY() + 3, center.getZ(), Blocks.SPRUCE_SLAB.defaultBlockState());
        set(level, center.getX(), center.getY() + 1, center.getZ() + 1, Blocks.LECTERN.defaultBlockState());
    }

    private static void buildNamingStand(ServerLevel level, BlockPos center) {
        clear(level, center.getX() - 2, center.getX() + 2, center.getY(), center.getY() + 4,
                center.getZ() - 2, center.getZ() + 2);
        fill(level, center.getX() - 2, center.getX() + 2, center.getY(), center.getY(),
                center.getZ() - 2, center.getZ() + 2, Blocks.STONE_BRICKS.defaultBlockState());
        set(level, center.getX(), center.getY() + 1, center.getZ(), com.understory.block.UnderstoryBlocks.NAMING_STAND.get().defaultBlockState());
        for (int x = center.getX() - 1; x <= center.getX() + 1; x += 2) {
            for (int z = center.getZ() - 1; z <= center.getZ() + 1; z += 2) {
                set(level, x, center.getY() + 1, z, Blocks.BOOKSHELF.defaultBlockState());
            }
        }
    }

    private static void buildListeningPlace(ServerLevel level, BlockPos center) {
        clear(level, center.getX() - 2, center.getX() + 2, center.getY(), center.getY() + 4,
                center.getZ() - 2, center.getZ() + 2);
        fill(level, center.getX() - 2, center.getX() + 2, center.getY(), center.getY(),
                center.getZ() - 2, center.getZ() + 2, Blocks.OAK_PLANKS.defaultBlockState());
        set(level, center.getX(), center.getY() + 1, center.getZ(), Blocks.JUKEBOX.defaultBlockState());
        set(level, center.getX() - 1, center.getY() + 1, center.getZ() + 1, Blocks.OAK_STAIRS.defaultBlockState());
        set(level, center.getX() + 1, center.getY() + 1, center.getZ() + 1, Blocks.OAK_STAIRS.defaultBlockState());
        for (int x : new int[]{center.getX() - 2, center.getX() + 2}) {
            for (int z : new int[]{center.getZ() - 2, center.getZ() + 2}) {
                fill(level, x, x, center.getY() + 1, center.getY() + 3, z, z, Blocks.SPRUCE_FENCE.defaultBlockState());
            }
        }
        fill(level, center.getX() - 3, center.getX() + 3, center.getY() + 4, center.getY() + 4,
                center.getZ() - 3, center.getZ() + 3, Blocks.SPRUCE_SLAB.defaultBlockState());
    }

    private static void buildTrainingGround(ServerLevel level, BlockPos center) {
        clear(level, center.getX() - 3, center.getX() + 3, center.getY(), center.getY() + 3,
                center.getZ() - 3, center.getZ() + 3);
        fill(level, center.getX() - 3, center.getX() + 3, center.getY(), center.getY(),
                center.getZ() - 3, center.getZ() + 3, Blocks.COARSE_DIRT.defaultBlockState());
        for (int x = center.getX() - 3; x <= center.getX() + 3; x++) {
            for (int z = center.getZ() - 3; z <= center.getZ() + 3; z++) {
                boolean edge = x == center.getX() - 3 || x == center.getX() + 3 || z == center.getZ() - 3 || z == center.getZ() + 3;
                boolean gate = z == center.getZ() - 3 && x == center.getX();
                if (edge && !gate) {
                    set(level, x, center.getY() + 1, z, Blocks.OAK_FENCE.defaultBlockState());
                }
            }
        }
        set(level, center.getX(), center.getY() + 1, center.getZ(), com.understory.block.UnderstoryBlocks.SALVAGE_FORGE.get().defaultBlockState());
    }

    private static void fillAirFoundation(ServerLevel level, int x1, int x2, int y, int z1, int z2) {
        for (int x = x1; x <= x2; x++) {
            for (int z = z1; z <= z2; z++) {
                for (int depth = 0; depth < 3; depth++) {
                    BlockPos pos = new BlockPos(x, y - depth, z);
                    if (!level.getBlockState(pos).isAir() && !level.getBlockState(pos).canBeReplaced()) {
                        break;
                    }
                    set(level, x, y - depth, z, Blocks.SPRUCE_PLANKS.defaultBlockState());
                }
            }
        }
    }

    private static void clear(ServerLevel level, int x1, int x2, int y1, int y2, int z1, int z2) {
        fill(level, x1, x2, y1, y2, z1, z2, Blocks.AIR.defaultBlockState());
    }

    private static void fill(ServerLevel level, int x1, int x2, int y1, int y2, int z1, int z2, BlockState state) {
        for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++) {
            for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++) {
                for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++) {
                    set(level, x, y, z, state);
                }
            }
        }
    }

    private static void set(ServerLevel level, int x, int y, int z, BlockState state) {
        level.setBlock(new BlockPos(x, y, z), state, 3);
    }
}
