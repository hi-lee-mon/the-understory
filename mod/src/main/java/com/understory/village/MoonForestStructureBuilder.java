package com.understory.village;

import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.worldgen.IslandSkeleton;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Random;

/** VS-23：月の林の場所骨格を決定論的に組み立てる。最終的な樹形・内装・劣化表現は後続チケット。 */
public final class MoonForestStructureBuilder {
    private MoonForestStructureBuilder() {
    }

    public static BlockPos build(ServerLevel level, BlockPos anchor, String kind) {
        BlockPos floor = new BlockPos(anchor.getX(), anchor.getY(), anchor.getZ());
        switch (kind) {
            case "moon_letter_entrance" -> buildLetterEntrance(level, floor);
            case "moon_approach_path" -> buildApproachPath(level, floor);
            case "moon_orchard" -> buildOrchard(level, floor);
            case "moon_view_hut" -> buildMoonViewHut(level, floor);
            case "moon_twice_storage" -> buildTwiceStorage(level, floor);
            case "moon_predecessor_camp" -> buildPredecessorCamp(level, floor);
            case "moon_reading_hill_stone" -> buildReadingHillStone(level, floor);
            case "moon_arena_pedestal" -> buildArenaPedestal(level, floor);
            case "moon_islet_shrine" -> buildMoonlitShrine(level, floor);
            case "moon_shallows_marker" -> buildMoonlitShallowsMarker(level, floor);
            case "moon_forest_shallows_driftage" -> buildForestShallowsDriftage(level, floor);
            case "moon_density_main", "moon_density_orchard_edge", "moon_density_shortcut",
                    "moon_density_detour", "moon_density_hill" -> buildDensityCluster(level, floor, kind);
            default -> throw new IllegalStateException("未知の月の林構造種別です: " + kind);
        }
        return floor;
    }

    private static void buildLetterEntrance(ServerLevel level, BlockPos center) {
        clear(level, center.getX() - 4, center.getX() + 4, center.getY() + 1, center.getY() + 7,
                center.getZ() - 4, center.getZ() + 4);
        fill(level, center.getX() - 4, center.getX() + 4, center.getY(), center.getY(),
                center.getZ() - 4, center.getZ() + 4, Blocks.COARSE_DIRT.defaultBlockState());
        for (int x : new int[]{center.getX() - 2, center.getX() + 2}) {
            fill(level, x, x, center.getY() + 1, center.getY() + 3, center.getZ(), center.getZ(),
                    Blocks.SPRUCE_LOG.defaultBlockState());
        }
        fill(level, center.getX() - 2, center.getX() + 2, center.getY() + 4, center.getY() + 4,
                center.getZ(), center.getZ(), Blocks.SPRUCE_LOG.defaultBlockState());
        set(level, center.getX(), center.getY() + 3, center.getZ(), Blocks.LANTERN.defaultBlockState().setValue(net.minecraft.world.level.block.LanternBlock.HANGING, true));

        int treeX = center.getX() + 3;
        int treeZ = center.getZ() - 2;
        fill(level, treeX, treeX, center.getY() + 1, center.getY() + 4, treeZ, treeZ, Blocks.OAK_LOG.defaultBlockState());
        for (int x = treeX - 2; x <= treeX + 2; x++) {
            for (int z = treeZ - 2; z <= treeZ + 2; z++) {
                for (int y = center.getY() + 3; y <= center.getY() + 5; y++) {
                    if (!(x == treeX && z == treeZ && y <= center.getY() + 4)
                            && Math.abs(x - treeX) + Math.abs(z - treeZ) + Math.max(0, y - center.getY() - 4) <= 3) {
                        set(level, x, y, z, Blocks.OAK_LEAVES.defaultBlockState());
                    }
                }
            }
        }
    }

    private static void buildApproachPath(ServerLevel level, BlockPos center) {
        clear(level, center.getX() - 4, center.getX() + 4, center.getY() + 1, center.getY() + 4,
                center.getZ() - 3, center.getZ() + 3);
        fill(level, center.getX() - 4, center.getX() + 4, center.getY(), center.getY(),
                center.getZ() - 1, center.getZ() + 1, Blocks.COARSE_DIRT.defaultBlockState());
        for (int x = center.getX() - 3; x <= center.getX() + 3; x += 3) {
            for (int z : new int[]{center.getZ() - 2, center.getZ() + 2}) {
                fill(level, x, x, center.getY() + 1, center.getY() + 2, z, z, Blocks.STONE_BRICK_WALL.defaultBlockState());
            }
        }
        set(level, center.getX(), center.getY() + 3, center.getZ() - 2, Blocks.LANTERN.defaultBlockState());
    }

    private static void buildOrchard(ServerLevel level, BlockPos center) {
        clear(level, center.getX() - 6, center.getX() + 6, center.getY() + 1, center.getY() + 7,
                center.getZ() - 5, center.getZ() + 5);
        fill(level, center.getX() - 6, center.getX() + 6, center.getY(), center.getY(),
                center.getZ() - 5, center.getZ() + 5, Blocks.GRASS_BLOCK.defaultBlockState());
        // 南北の入口から中央へ抜ける歩行線を残しつつ、行ごとに木をずらす。
        for (int z : new int[]{center.getZ() - 3, center.getZ() + 3}) {
            for (int x : new int[]{center.getX() - 4, center.getX() + 4}) {
                buildSmallTree(level, x, center.getY(), z);
            }
        }
        for (int x : new int[]{center.getX() - 2, center.getX() + 2}) {
            buildSmallTree(level, x, center.getY(), center.getZ());
        }
        for (int x = center.getX() - 6; x <= center.getX() + 6; x++) {
            for (int z : new int[]{center.getZ() - 5, center.getZ() + 5}) {
                if (x != center.getX()) {
                    set(level, x, center.getY() + 1, z, Blocks.OAK_FENCE.defaultBlockState());
                }
            }
        }
    }

    private static void buildSmallTree(ServerLevel level, int x, int floorY, int z) {
        fill(level, x, x, floorY + 1, floorY + 3, z, z, Blocks.OAK_LOG.defaultBlockState());
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = 3; dy <= 4; dy++) {
                    if (!(dx == 0 && dz == 0 && dy == 3)
                            && Math.abs(dx) + Math.abs(dz) + (dy - 3) <= 2) {
                        set(level, x + dx, floorY + dy, z + dz, Blocks.OAK_LEAVES.defaultBlockState());
                    }
                }
            }
        }
        // 果樹園の木は「葉の代わりに手紙が揺れる」森の中でも、硬い青い実を残す区画。
        // 実は拾得物ではなく、摘めないことを触る前に形で伝える装飾として扱う。
        int seed = x * 7349 + z * 9161;
        Random random = new Random(seed);
        for (int i = 0; i < 3; i++) {
            int dx = random.nextInt(3) - 1;
            int dz = random.nextInt(3) - 1;
            int dy = 3 + random.nextInt(2);
            if (dx != 0 || dz != 0) {
                // 実は葉の外側へ浮かせるのでなく、葉へ食い込んだ硬い実として見せる。
                set(level, x + dx, floorY + dy, z + dz,
                        com.understory.block.UnderstoryBlocks.UNRIPE_MOON_FRUIT.get().defaultBlockState());
            }
        }
        for (int i = 0; i < 2; i++) {
            int dx = random.nextInt(3) - 1;
            int dz = random.nextInt(3) - 1;
            if (dx != 0 || dz != 0) {
                setIfReplaceable(level, x + dx, floorY + 3 + random.nextInt(2), z + dz,
                        com.understory.block.UnderstoryBlocks.LETTER_LEAF.get().defaultBlockState());
            }
        }
    }

    private static void buildMoonViewHut(ServerLevel level, BlockPos center) {
        int halfX = 3;
        int halfZ = 2;
        clear(level, center.getX() - halfX, center.getX() + halfX, center.getY() + 1, center.getY() + 5,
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
                        boolean window = y == center.getY() + 2 && !corner && (x == center.getX() - 2 || x == center.getX() + 2);
                        set(level, x, y, z, (window ? Blocks.GLASS : corner ? Blocks.SPRUCE_LOG : Blocks.OAK_PLANKS).defaultBlockState());
                    } else {
                        set(level, x, y, z, Blocks.AIR.defaultBlockState());
                    }
                }
            }
        }
        fill(level, center.getX() - halfX - 1, center.getX() + halfX + 1, center.getY() + 4, center.getY() + 4,
                center.getZ() - halfZ - 1, center.getZ() + halfZ + 1, Blocks.SPRUCE_SLAB.defaultBlockState());
        set(level, center.getX() - 1, center.getY() + 1, center.getZ() - 1, Blocks.BOOKSHELF.defaultBlockState());
        set(level, center.getX() + 1, center.getY() + 1, center.getZ() - 1, Blocks.CARTOGRAPHY_TABLE.defaultBlockState());
        set(level, center.getX() + 2, center.getY() + 1, center.getZ(), Blocks.BARREL.defaultBlockState());
        set(level, center.getX(), center.getY() + 3, center.getZ(), Blocks.LANTERN.defaultBlockState().setValue(net.minecraft.world.level.block.LanternBlock.HANGING, true));
    }

    private static void buildTwiceStorage(ServerLevel level, BlockPos center) {
        clear(level, center.getX() - 2, center.getX() + 2, center.getY() + 1, center.getY() + 4,
                center.getZ() - 2, center.getZ() + 2);
        fill(level, center.getX() - 2, center.getX() + 2, center.getY(), center.getY(),
                center.getZ() - 2, center.getZ() + 2, Blocks.COARSE_DIRT.defaultBlockState());
        for (int x : new int[]{center.getX() - 2, center.getX() + 2}) {
            for (int z : new int[]{center.getZ() - 2, center.getZ() + 2}) {
                fill(level, x, x, center.getY() + 1, center.getY() + 3, z, z, Blocks.SPRUCE_FENCE.defaultBlockState());
            }
        }
        fill(level, center.getX() - 2, center.getX() + 2, center.getY() + 4, center.getY() + 4,
                center.getZ() - 2, center.getZ() + 2, Blocks.SPRUCE_SLAB.defaultBlockState());
        set(level, center.getX(), center.getY() + 1, center.getZ(), Blocks.BARREL.defaultBlockState());
        set(level, center.getX() - 1, center.getY() + 1, center.getZ() - 1, Blocks.BARREL.defaultBlockState());
        set(level, center.getX() + 1, center.getY() + 1, center.getZ() - 1, Blocks.BARREL.defaultBlockState());
    }

    private static void buildPredecessorCamp(ServerLevel level, BlockPos center) {
        clear(level, center.getX() - 3, center.getX() + 3, center.getY() + 1, center.getY() + 4,
                center.getZ() - 3, center.getZ() + 3);
        fill(level, center.getX() - 3, center.getX() + 3, center.getY(), center.getY(),
                center.getZ() - 3, center.getZ() + 3, Blocks.COARSE_DIRT.defaultBlockState());
        set(level, center.getX(), center.getY() + 1, center.getZ(), Blocks.CAMPFIRE.defaultBlockState());
        set(level, center.getX() - 2, center.getY() + 1, center.getZ() + 1, Blocks.HAY_BLOCK.defaultBlockState());
        set(level, center.getX() + 2, center.getY() + 1, center.getZ() - 1, Blocks.BARREL.defaultBlockState());
        for (int z = center.getZ() - 2; z <= center.getZ() + 2; z += 4) {
            fill(level, center.getX() - 1, center.getX() + 1, center.getY() + 1, center.getY() + 1,
                    z, z, Blocks.SPRUCE_FENCE.defaultBlockState());
        }
    }

    private static void buildReadingHillStone(ServerLevel level, BlockPos center) {
        clear(level, center.getX() - 3, center.getX() + 3, center.getY() + 1, center.getY() + 3,
                center.getZ() - 3, center.getZ() + 3);
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                if (Math.abs(dx) + Math.abs(dz) <= 5) {
                    set(level, center.getX() + dx, center.getY(), center.getZ() + dz, Blocks.STONE_BRICKS.defaultBlockState());
                }
            }
        }
        for (int dx : new int[]{-2, 2}) {
            for (int dz : new int[]{-2, 2}) {
                set(level, center.getX() + dx, center.getY() + 1, center.getZ() + dz, Blocks.STONE_BRICK_WALL.defaultBlockState());
            }
        }
        set(level, center.getX(), center.getY() + 1, center.getZ(), Blocks.STONE_BRICK_SLAB.defaultBlockState());
    }

    private static void buildArenaPedestal(ServerLevel level, BlockPos center) {
        clear(level, center.getX() - 3, center.getX() + 3, center.getY() + 1, center.getY() + 4,
                center.getZ() - 3, center.getZ() + 3);
        fill(level, center.getX() - 3, center.getX() + 3, center.getY(), center.getY(),
                center.getZ() - 3, center.getZ() + 3, Blocks.STONE_BRICKS.defaultBlockState());
        fill(level, center.getX() - 1, center.getX() + 1, center.getY() + 1, center.getY() + 1,
                center.getZ() - 1, center.getZ() + 1, Blocks.STONE_BRICK_SLAB.defaultBlockState());
        set(level, center.getX(), center.getY() + 2, center.getZ(), Blocks.CHISELED_STONE_BRICKS.defaultBlockState());
    }

    /** S2-04：祠は地形を整地せず、地表の上へ小さな石組みだけを乗せる。 */
    private static void buildMoonlitShrine(ServerLevel level, BlockPos center) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int distance = Math.abs(dx) + Math.abs(dz);
                if (distance == 3 || (distance == 2 && Math.abs(dx) == 1 && Math.abs(dz) == 1)) {
                    setIfReplaceable(level, center.getX() + dx, center.getY() + 1, center.getZ() + dz,
                            Blocks.STONE_BRICK_SLAB.defaultBlockState());
                }
            }
        }
        for (int[] offset : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            setIfReplaceable(level, center.getX() + offset[0], center.getY() + 1, center.getZ() + offset[1],
                    Blocks.STONE_BRICK_SLAB.defaultBlockState());
        }
        setIfReplaceable(level, center.getX(), center.getY() + 1, center.getZ(),
                Blocks.CHISELED_STONE_BRICKS.defaultBlockState());
        for (int[] offset : new int[][]{{2, 0}, {-2, 0}, {0, 2}, {0, -2}}) {
            setIfReplaceable(level, center.getX() + offset[0], center.getY() + 1, center.getZ() + offset[1],
                    Blocks.COBBLESTONE_WALL.defaultBlockState());
        }
    }

    /** S2-04：林側の着岸点へ、拾得経済へ入らない小さな漂着物集積を置く。 */
    private static void buildForestShallowsDriftage(ServerLevel level, BlockPos center) {
        setIfReplaceable(level, center.getX(), center.getY() + 1, center.getZ(), Blocks.SPRUCE_LOG.defaultBlockState());
        setIfReplaceable(level, center.getX() + 1, center.getY() + 1, center.getZ(), Blocks.OAK_LOG.defaultBlockState());
        setIfReplaceable(level, center.getX(), center.getY() + 1, center.getZ() + 1, Blocks.SPRUCE_SLAB.defaultBlockState());
    }

    /** S2-04：泳ぎ経路の立てる浅瀬へ、灯りを持たない漂着物の標を1点だけ立てる。 */
    private static void buildMoonlitShallowsMarker(ServerLevel level, BlockPos center) {
        for (int y = center.getY(); y <= center.getY() + 3; y++) {
            setIfReplaceable(level, center.getX(), y, center.getZ(), Blocks.SPRUCE_LOG.defaultBlockState());
        }
        // 1本柱だけでは泳ぎ途中の息継ぎ場として読めない。正典の「立てる漂着物」へ、
        // 水面へ半分乗る程度の小さい流木いかだを添える。
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if ((dx == 0 && dz == 0) || Math.abs(dx) + Math.abs(dz) > 3) {
                    continue;
                }
                var slab = Math.abs(dx) == 2 ? Blocks.OAK_SLAB.defaultBlockState() : Blocks.SPRUCE_SLAB.defaultBlockState();
                setIfReplaceable(level, center.getX() + dx, center.getY() + 3, center.getZ() + dz, slab);
            }
        }
        // 水面から直接上がれるよう、往路/復路の両側へ半段低い踏み板を添える。
        setIfReplaceable(level, center.getX() - 1, center.getY() + 2, center.getZ() + 1, Blocks.SPRUCE_SLAB.defaultBlockState());
        setIfReplaceable(level, center.getX() + 1, center.getY() + 2, center.getZ() - 1, Blocks.SPRUCE_SLAB.defaultBlockState());
        setIfReplaceable(level, center.getX(), center.getY() + 4, center.getZ(), Blocks.SPRUCE_SLAB.defaultBlockState());
        setIfReplaceable(level, center.getX() + 1, center.getY() + 2, center.getZ(), Blocks.OAK_LOG.defaultBlockState());
    }


    /** S2-11：主径/枝路の局所装飾。地形を削らず、手紙の木・残光・根の茂みだけを足す。 */
    private static void buildDensityCluster(ServerLevel level, BlockPos center, String kind) {
        long seed = center.getX() * 341873128712L + center.getZ() * 132897987541L + kind.hashCode();
        Random random = new Random(seed);
        boolean shortcut = kind.contains("shortcut");
        boolean detour = kind.contains("detour");
        boolean hill = kind.contains("hill");
        int treeCount = shortcut ? 2 : detour ? 3 : hill ? 5 : 4;
        int lettersPerTree = hill ? 9 : detour ? 7 : 5;
        for (int i = 0; i < treeCount; i++) {
            int x = center.getX();
            int z = center.getZ();
            boolean clearOfRoute = false;
            for (int attempt = 0; attempt < 4 && !clearOfRoute; attempt++) {
                double angle = random.nextDouble() * Math.PI * 2.0D;
                double radius = 3.2D + random.nextDouble() * 3.4D;
                x = center.getX() + (int) Math.round(Math.cos(angle) * radius);
                z = center.getZ() + (int) Math.round(Math.sin(angle) * radius);
                clearOfRoute = !onMoonForestWalkingRoute(x, z);
            }
            if (!clearOfRoute) {
                continue;
            }
            int ground = groundY(level, x, z, center.getY());
            buildLetterTree(level, x, ground, z, random, lettersPerTree, hill);
        }

        int fireflies = shortcut ? 7 : detour ? 6 : 3;
        for (int i = 0; i < fireflies; i++) {
            double angle = random.nextDouble() * Math.PI * 2.0D;
            double radius = 1.8D + random.nextDouble() * 5.0D;
            int x = center.getX() + (int) Math.round(Math.cos(angle) * radius);
            int z = center.getZ() + (int) Math.round(Math.sin(angle) * radius);
            int ground = groundY(level, x, z, center.getY());
            setIfReplaceable(level, x, ground + 1 + random.nextInt(2), z,
                    com.understory.block.UnderstoryBlocks.FIREFLY_GLOW.get().defaultBlockState());
        }

        if (shortcut || detour) {
            buildRootThicket(level, center, random, shortcut);
        }
        if (detour) {
            // 寄り道には座り跡と読み散らかした紙だけを足す。新しいロア量ではなく、露営へ続く気配。
            int seatGround = groundY(level, center.getX() + 3, center.getZ() + 1, center.getY());
            int bowlGround = groundY(level, center.getX() - 3, center.getZ(), center.getY());
            setIfReplaceable(level, center.getX() + 3, seatGround + 1, center.getZ() + 1,
                    Blocks.OAK_STAIRS.defaultBlockState());
            setIfReplaceable(level, center.getX() - 3, bowlGround + 1, center.getZ(),
                    Blocks.FLOWER_POT.defaultBlockState());
        }
    }

    private static void buildLetterTree(ServerLevel level, int x, int floorY, int z, Random random, int letters, boolean oldDense) {
        int height = 3 + random.nextInt(2);
        for (int y = floorY + 1; y <= floorY + height; y++) {
            setIfReplaceable(level, x, y, z, Blocks.OAK_LOG.defaultBlockState());
        }
        int top = floorY + height;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = 0; dy <= 2; dy++) {
                    int distance = Math.abs(dx) + Math.abs(dz) + dy;
                    if (distance <= 3 && !(dx == 0 && dz == 0 && dy == 0)
                            && !onMoonForestWalkingRoute(x + dx, z + dz)) {
                        setIfReplaceable(level, x + dx, top + dy, z + dz, Blocks.OAK_LEAVES.defaultBlockState());
                    }
                }
            }
        }
        for (int i = 0; i < letters; i++) {
            boolean oldLetter = oldDense && i < letters / 3;
            int dx = random.nextInt(5) - 2;
            int dz = random.nextInt(5) - 2;
            if (dx == 0 && dz == 0) {
                dx = 1;
            }
            int y = oldLetter ? floorY + 1 + random.nextInt(Math.max(1, height - 1)) : top + random.nextInt(3);
            setIfReplaceable(level, x + dx, y, z + dz,
                    com.understory.block.UnderstoryBlocks.LETTER_LEAF.get().defaultBlockState());
        }
    }

    private static void buildRootThicket(ServerLevel level, BlockPos center, Random random, boolean dense) {
        int count = dense ? 13 : 10;
        for (int i = 0; i < count; i++) {
            double angle = random.nextDouble() * Math.PI * 2.0D;
            double radius = 2.6D + random.nextDouble() * 2.3D;
            int x = center.getX() + (int) Math.round(Math.cos(angle) * radius);
            int z = center.getZ() + (int) Math.round(Math.sin(angle) * radius);
            if (onMoonForestWalkingRoute(x, z)) {
                continue;
            }
            int ground = groundY(level, x, z, center.getY());
            setIfReplaceable(level, x, ground + 1, z, Blocks.MANGROVE_ROOTS.defaultBlockState());
            if (random.nextBoolean()) {
                setIfReplaceable(level, x, ground + 2, z, Blocks.MANGROVE_ROOTS.defaultBlockState());
            }
        }
    }

    /** 根の茂みは枝口を挟む脇へ置き、主径/枝路の歩行芯そのものは塞がない。 */
    private static boolean onMoonForestWalkingRoute(int x, int z) {
        ReefLayoutDefinition forest = UnderstoryContentManager.reefLayout(
                ResourceLocation.fromNamespaceAndPath("understory", "moon_forest"));
        return forest != null && IslandSkeleton.moonForestBranchSurfaceKind(forest, x, z) != 0;
    }

    private static int groundY(ServerLevel level, int x, int z, int fallbackY) {
        for (int y = fallbackY + 3; y >= fallbackY - 5; y--) {
            BlockState state = level.getBlockState(new BlockPos(x, y, z));
            if (state.is(Blocks.GRASS_BLOCK) || state.is(Blocks.DIRT) || state.is(Blocks.PODZOL)
                    || state.is(Blocks.COARSE_DIRT) || state.is(Blocks.ROOTED_DIRT) || state.is(Blocks.GRAVEL)
                    || state.is(Blocks.SAND) || state.is(Blocks.STONE) || state.is(Blocks.STONE_BRICKS)) {
                return y;
            }
        }
        return fallbackY;
    }

    private static void setIfReplaceable(ServerLevel level, int x, int y, int z, BlockState state) {
        BlockPos pos = new BlockPos(x, y, z);
        BlockState existing = level.getBlockState(pos);
        if (existing.isAir() || existing.canBeReplaced() || existing.is(Blocks.WATER)) {
            set(level, x, y, z, state);
        }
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
        BlockPos pos = new BlockPos(x, y, z);
        BlockState existing = level.getBlockState(pos);
        // コンテンツ配置の実体（宝箱・看板・没腐の根）を後から建つ骨格で消さない。
        // 月光の筋はクリアの空気では残し、石座や床など実体骨格が同じ列を使う時は骨格を優先する。
        boolean streakProtectedFromClear = state.isAir()
                && existing.is(com.understory.block.UnderstoryBlocks.MOONLIGHT_STREAK.get());
        if (!state.is(existing.getBlock()) && (existing.is(Blocks.CHEST) || existing.is(Blocks.OAK_SIGN)
                || existing.is(com.understory.block.UnderstoryBlocks.MOLDER_ROOT.get())
                || streakProtectedFromClear)) {
            return;
        }
        level.setBlock(pos, state, 3);
    }
}
