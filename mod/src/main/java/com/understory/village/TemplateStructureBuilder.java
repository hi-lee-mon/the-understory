package com.understory.village;

import com.understory.content.ContentDefinitions.StructureTemplateDefinition;
import com.understory.content.UnderstoryContentManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.Set;

/**
 * S2-06：村の固定構造をNBTテンプレートで実体化する量産ビルダー。
 * アンカーは床中心を意味し続け、テンプレートは奇数幅でその中心へ合わせる。
 */
public final class TemplateStructureBuilder {
    private TemplateStructureBuilder() {
    }

    public static boolean supports(String kind) {
        return UnderstoryContentManager.structureTemplateForKind(kind) != null;
    }

    public static BlockPos build(ServerLevel level, BlockPos anchor, String kind) {
        StructureTemplateDefinition definition = definition(kind);
        StructureTemplate template = template(level, definition);
        Vec3i size = template.getSize();
        BlockPos origin = anchor.offset(-size.getX() / 2, 0, -size.getZ() / 2);
        prepareFoundation(level, origin, size);
        StructurePlaceSettings settings = new StructurePlaceSettings()
                .setIgnoreEntities(true)
                .setKnownShape(true)
                .setRandom(level.getRandom());
        template.placeInWorld(level, origin, origin, settings, level.getRandom(), 3);
        ensureSouthEntranceAccess(level, anchor, kind);
        if ("common_bin_shelter".equals(kind)) {
            // 共同箱は屋根より先に存在するS1の機能接触点。床中心を抜いたNBTでも、
            // テンプレート側の床材で上下半分を消さないよう必ず座り直させる。
            com.understory.transfer.VillageCommonBinService.ensurePlaced(level);
        }
        return anchor;
    }

    /** 旧schemaの骨格を壊さず、空いている場所へだけ内装を補う既存ワールド移行。 */
    public static boolean upgradeExisting(ServerLevel level, BlockPos anchor, String kind) {
        boolean changed = false;
        changed |= ensureSouthEntranceAccess(level, anchor, kind);
        switch (kind) {
            case "archive" -> {
                changed |= placeIfReplaceable(level, anchor.offset(-2, 1, 0), Blocks.BARREL.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(2, 1, 0), Blocks.CHEST.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(-1, 1, 1), Blocks.BLUE_CARPET.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(1, 1, 1), Blocks.BLUE_CARPET.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(0, 3, 0), Blocks.LANTERN.defaultBlockState());
            }
            case "newspaper_office" -> {
                changed |= placeIfReplaceable(level, anchor.offset(-2, 1, -1), Blocks.CHEST.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(2, 1, -2), Blocks.COMPOSTER.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(0, 1, 1), Blocks.YELLOW_CARPET.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(0, 3, 0), Blocks.LANTERN.defaultBlockState());
            }
            case "training_hall" -> {
                changed |= placeIfReplaceable(level, anchor.offset(1, 1, 0), Blocks.ANVIL.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(-2, 1, -2), Blocks.GRINDSTONE.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(2, 1, -2), Blocks.SMITHING_TABLE.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(2, 1, 2), Blocks.CHEST.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(0, 3, 0), Blocks.LANTERN.defaultBlockState());
            }
            case "edge_resident_home" -> {
                changed |= placeIfReplaceable(level, anchor.offset(-2, 1, -2), Blocks.COMPOSTER.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(2, 1, -2), Blocks.BARREL.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(0, 1, 1), Blocks.BROWN_CARPET.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(0, 3, 0), Blocks.LANTERN.defaultBlockState());
            }
            case "visitor_lodging" -> {
                changed |= placeIfReplaceable(level, anchor.offset(-1, 1, 0), Blocks.CRAFTING_TABLE.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(1, 1, 0), Blocks.BARREL.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(0, 1, 1), Blocks.WHITE_CARPET.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(0, 3, 0), Blocks.LANTERN.defaultBlockState());
            }
            case "naming_stand" -> {
                changed |= placeIfReplaceable(level, anchor.offset(0, 1, 1), Blocks.PURPLE_CARPET.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(0, 3, 0), Blocks.LANTERN.defaultBlockState());
            }
            case "listening_place" -> {
                changed |= placeIfReplaceable(level, anchor.offset(0, 1, 2), Blocks.OAK_STAIRS.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(-1, 1, 1), Blocks.OAK_SLAB.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(1, 1, 1), Blocks.OAK_SLAB.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(0, 3, 0), Blocks.LANTERN.defaultBlockState());
            }
            case "common_bin_shelter" -> {
                changed |= placeIfReplaceable(level, anchor.offset(-2, 1, -1), Blocks.OAK_SLAB.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(2, 1, -1), Blocks.OAK_SLAB.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(0, 3, 0), Blocks.LANTERN.defaultBlockState());
            }
            case "common_discard_site" -> {
                changed |= placeIfReplaceable(level, anchor.offset(-1, 1, 0), Blocks.COARSE_DIRT.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(1, 1, 0), Blocks.ROOTED_DIRT.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(0, 3, 0), Blocks.LANTERN.defaultBlockState());
            }
            case "bulletin_board" -> {
                changed |= placeIfReplaceable(level, anchor.offset(-1, 1, -1), Blocks.OAK_FENCE.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(1, 1, -1), Blocks.OAK_FENCE.defaultBlockState());
                changed |= placeIfReplaceable(level, anchor.offset(0, 3, 1), Blocks.LANTERN.defaultBlockState());
            }
            default -> {
                return false;
            }
        }
        return changed;
    }

    /** 村構造の南入口へ、既存ワールドからも冪等に使える歩行補修を行う。 */
    public static boolean ensureSouthEntranceAccess(ServerLevel level, BlockPos anchor, String kind) {
        if (!hasSouthDoor(kind)) {
            return false;
        }
        return prepareSouthEntranceAccess(level, anchor);
    }

    private static boolean hasSouthDoor(String kind) {
        return Set.of("archive", "newspaper_office", "letter_office", "training_hall", "edge_resident_home", "visitor_lodging").contains(kind);
    }

    /** 南入口の外側に1段ずつ下りる小さな足場を補う。既存ブロックは壊さず、空洞だけを埋める。 */
    private static boolean prepareSouthEntranceAccess(ServerLevel level, BlockPos anchor) {
        boolean changed = false;
        int doorFootY = anchor.getY() + 1;
        for (int distance = 1; distance <= 3; distance++) {
            int desiredFootY = doorFootY - distance;
            BlockPos column = new BlockPos(anchor.getX(), desiredFootY, anchor.getZ() + 3 + distance);
            for (int y = desiredFootY - 1; y >= desiredFootY - 3; y--) {
                BlockPos pos = new BlockPos(column.getX(), y, column.getZ());
                BlockState current = level.getBlockState(pos);
                if (!current.isAir() && !current.canBeReplaced()) {
                    break;
                }
                changed |= level.setBlock(pos, Blocks.SPRUCE_PLANKS.defaultBlockState(), 3);
            }
        }
        return changed;
    }

    private static StructureTemplateDefinition definition(String kind) {
        StructureTemplateDefinition definition = UnderstoryContentManager.structureTemplateForKind(kind);
        if (definition == null) {
            throw new IllegalStateException("構造テンプレート定義がありません: " + kind);
        }
        return definition;
    }

    private static StructureTemplate template(ServerLevel level, StructureTemplateDefinition definition) {
        ResourceLocation id = ResourceLocation.parse(definition.template());
        return level.getServer().getStructureManager().getOrCreate(id);
    }

    private static void prepareFoundation(ServerLevel level, BlockPos origin, Vec3i size) {
        for (int x = 0; x < size.getX(); x++) {
            for (int z = 0; z < size.getZ(); z++) {
                for (int depth = 1; depth <= 3; depth++) {
                    BlockPos pos = origin.offset(x, -depth, z);
                    BlockState current = level.getBlockState(pos);
                    if (!current.isAir() && !current.canBeReplaced()) {
                        break;
                    }
                    level.setBlock(pos, Blocks.SPRUCE_PLANKS.defaultBlockState(), 3);
                }
            }
        }
    }

    private static boolean placeIfReplaceable(ServerLevel level, BlockPos pos, BlockState state) {
        BlockState current = level.getBlockState(pos);
        if (!current.isAir() && !current.canBeReplaced()) {
            return false;
        }
        return level.setBlock(pos, state, 3);
    }
}
