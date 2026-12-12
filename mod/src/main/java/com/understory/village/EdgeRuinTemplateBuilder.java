package com.understory.village;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.templatesystem.AlwaysTrueTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockRotProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.ProcessorRule;
import net.minecraft.world.level.levelgen.structure.templatesystem.RandomBlockMatchTest;
import net.minecraft.world.level.levelgen.structure.templatesystem.RuleProcessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.List;

/** S2-06：縁の地の固定遺構パーツプールと劣化processorプロファイル。 */
public final class EdgeRuinTemplateBuilder {
    public static final int PART_COUNT = 4;

    private EdgeRuinTemplateBuilder() {
    }

    public static void place(ServerLevel level, BlockPos center, int index) {
        String kind = kindFor(index);
        var definition = com.understory.content.UnderstoryContentManager.structureTemplateForKind(kind);
        if (definition == null) {
            throw new IllegalStateException("縁の地遺構テンプレート定義がありません: " + kind);
        }
        ResourceLocation id = ResourceLocation.parse(definition.template());
        StructureTemplate template = level.getServer().getStructureManager().getOrCreate(id);
        BlockPos origin = center.offset(-template.getSize().getX() / 2, 0, -template.getSize().getZ() / 2);
        StructurePlaceSettings settings = new StructurePlaceSettings()
                .setIgnoreEntities(true)
                .setKnownShape(true);
        String profile = profileFor(index);
        if ("missing_patch".equals(profile)) {
            settings.addProcessor(new BlockRotProcessor(0.78F));
        } else if ("weathered".equals(profile)) {
            settings.addProcessor(new BlockRotProcessor(0.93F));
        }
        settings.addProcessor(new RuleProcessor(List.of(
                new ProcessorRule(new RandomBlockMatchTest(Blocks.MOSSY_STONE_BRICKS, 0.35F), AlwaysTrueTest.INSTANCE,
                        Blocks.CRACKED_STONE_BRICKS.defaultBlockState()),
                new ProcessorRule(new RandomBlockMatchTest(Blocks.CRACKED_STONE_BRICKS, 0.25F), AlwaysTrueTest.INSTANCE,
                        Blocks.MOSSY_COBBLESTONE.defaultBlockState()),
                new ProcessorRule(new RandomBlockMatchTest(Blocks.CALCITE, 0.20F), AlwaysTrueTest.INSTANCE,
                        Blocks.GRAVEL.defaultBlockState()))));
        template.placeInWorld(level, origin, origin, settings, level.getRandom(), 3);
        if ("scattered".equals(profile)) {
            scatterGravel(level, center);
        }
    }

    public static String profileFor(int index) {
        var definition = com.understory.content.UnderstoryContentManager.structureTemplateForKind(kindFor(index));
        if (definition == null) {
            throw new IllegalStateException("縁の地遺構テンプレート定義がありません: " + kindFor(index));
        }
        return definition.processor();
    }

    private static String kindFor(int index) {
        return "edge_ruin_part_" + Math.floorMod(index, PART_COUNT);
    }

    private static void scatterGravel(ServerLevel level, BlockPos center) {
        for (int i = 0; i < 7; i++) {
            double angle = i * Math.PI * 2.0D / 7.0D;
            int x = center.getX() + (int) Math.round(Math.cos(angle) * 2.0D);
            int z = center.getZ() + (int) Math.round(Math.sin(angle) * 2.0D);
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            BlockPos pos = new BlockPos(x, y, z);
            if (level.isEmptyBlock(pos) || level.getBlockState(pos).canBeReplaced()) {
                level.setBlock(pos, i % 2 == 0 ? Blocks.GRAVEL.defaultBlockState() : Blocks.COARSE_DIRT.defaultBlockState(), 3);
            }
        }
    }
}
