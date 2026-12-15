package com.understory.village;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * S2-06：NBT内のjigsaw接続点を使う小さなモジュラー構成器。
 * vanilla jigsaw全体へ依存せず、村の固定アンカー下で水平接続だけを決定論的に解く。
 */
public final class ModularStructureAssembler {
    private record Connector(BlockPos localPos, String name, String target, BlockState finalState) {
    }

    private record Placed(List<Connector> connectors, BlockPos origin, Vec3i size) {
    }

    public interface ModuleResolver {
        ResourceLocation resolve(String target, Direction parentDirection, int depth);
    }

    private ModularStructureAssembler() {
    }

    /** 床中心を持つ固定アンカーのルートモジュールを置き、jigsaw targetを depth まで展開する。 */
    public static List<Connector> placeCentered(
            ServerLevel level,
            BlockPos center,
            ResourceLocation rootId,
            ModuleResolver resolver,
            int maxDepth) {
        long startNanos = System.nanoTime();
        try {
            return placeCenteredInternal(level, center, rootId, resolver, maxDepth);
        } finally {
            com.understory.measurement.MeasurementGameplayService.recordGenerationWall(
                    level.getServer(), "structure_module_wall", "structure_module", System.nanoTime() - startNanos);
        }
    }

    private static List<Connector> placeCenteredInternal(
            ServerLevel level,
            BlockPos center,
            ResourceLocation rootId,
            ModuleResolver resolver,
            int maxDepth) {
        StructureTemplate template = template(level, rootId);
        Vec3i size = template.getSize();
        BlockPos origin = center.offset(-size.getX() / 2, 0, -size.getZ() / 2);
        Placed root = placeRaw(level, template, origin);
        List<Connector> unresolved = new ArrayList<>();
        for (Connector connector : root.connectors()) {
            Direction direction = outwardDirection(connector.localPos(), size);
            if (direction == null || "understory:none".equals(connector.target())) {
                replaceConnector(level, root.origin(), connector);
                continue;
            }
            if (maxDepth <= 0 || !expand(level, root, connector, direction, resolver, 1, maxDepth)) {
                unresolved.add(connector);
            }
        }
        return unresolved;
    }

    private static boolean expand(
            ServerLevel level,
            Placed parent,
            Connector parentConnector,
            Direction direction,
            ModuleResolver resolver,
            int depth,
            int maxDepth) {
        ResourceLocation childId = resolver.resolve(parentConnector.target(), direction, depth);
        if (childId == null) {
            return false;
        }
        StructureTemplate childTemplate = template(level, childId);
        Optional<Connector> entry = entryConnector(childTemplate, direction);
        if (entry.isEmpty()) {
            return false;
        }
        BlockPos parentWorld = parent.origin().offset(parentConnector.localPos());
        BlockPos desiredEntryWorld = parentWorld.relative(direction);
        Connector entryConnector = entry.orElseThrow();
        BlockPos childOrigin = desiredEntryWorld.subtract(entryConnector.localPos());
        Placed child = placeRaw(level, childTemplate, childOrigin);
        replaceConnector(level, parent.origin(), parentConnector);
        replaceConnector(level, child.origin(), entryConnector);
        if (depth < maxDepth) {
            for (Connector connector : child.connectors()) {
                if (entryConnector.equals(connector) || "understory:none".equals(connector.target())) {
                    replaceConnector(level, child.origin(), connector);
                    continue;
                }
                Direction childDirection = outwardDirection(connector.localPos(), child.size());
                if (childDirection == null || !expand(level, child, connector, childDirection, resolver, depth + 1, maxDepth)) {
                    replaceConnector(level, child.origin(), connector);
                }
            }
        } else {
            for (Connector connector : child.connectors()) {
                if (!entryConnector.equals(connector)) {
                    replaceConnector(level, child.origin(), connector);
                }
            }
        }
        return true;
    }

    private static Placed placeRaw(ServerLevel level, StructureTemplate template, BlockPos origin) {
        List<Connector> connectors = connectors(template);
        StructurePlaceSettings settings = new StructurePlaceSettings()
                .setIgnoreEntities(true)
                .setKnownShape(true)
                .setRandom(level.getRandom());
        template.placeInWorld(level, origin, origin, settings, level.getRandom(), 3);
        return new Placed(connectors, origin, template.getSize());
    }

    private static List<Connector> connectors(StructureTemplate template) {
        List<Connector> result = new ArrayList<>();
        for (StructureTemplate.StructureBlockInfo info : template.filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), Blocks.JIGSAW, false)) {
            if (info.nbt() == null) {
                continue;
            }
            String name = info.nbt().getString("name");
            String target = info.nbt().getString("target");
            BlockState finalState = parseFinalState(info.nbt().getString("final_state"));
            result.add(new Connector(info.pos(), name, target, finalState));
        }
        return result;
    }

    private static Optional<Connector> entryConnector(StructureTemplate template, Direction parentOutward) {
        String wanted = switch (parentOutward) {
            case WEST -> "understory:entry_east";
            case EAST -> "understory:entry_west";
            case NORTH -> "understory:entry_south";
            case SOUTH -> "understory:entry_north";
            default -> "";
        };
        return connectors(template).stream()
                .filter(connector -> connector.name().equals(wanted))
                .findFirst();
    }

    private static Direction outwardDirection(BlockPos local, Vec3i size) {
        if (local.getX() == 0) {
            return Direction.WEST;
        }
        if (local.getX() == size.getX() - 1) {
            return Direction.EAST;
        }
        if (local.getZ() == 0) {
            return Direction.NORTH;
        }
        if (local.getZ() == size.getZ() - 1) {
            return Direction.SOUTH;
        }
        return null;
    }

    private static void replaceConnector(ServerLevel level, BlockPos origin, Connector connector) {
        level.setBlock(origin.offset(connector.localPos()), connector.finalState(), 3);
    }

    private static BlockState parseFinalState(String id) {
        if (id == null || id.isEmpty()) {
            return Blocks.AIR.defaultBlockState();
        }
        Block block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
        return block == null ? Blocks.AIR.defaultBlockState() : block.defaultBlockState();
    }

    private static StructureTemplate template(ServerLevel level, ResourceLocation id) {
        return level.getServer().getStructureManager().getOrCreate(id);
    }
}
