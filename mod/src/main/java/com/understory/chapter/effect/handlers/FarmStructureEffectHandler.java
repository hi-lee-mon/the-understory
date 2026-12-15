package com.understory.chapter.effect.handlers;

import com.understory.chapter.ChapterProgressData;
import com.understory.chapter.effect.EndingEffectHandler;
import com.understory.chapter.effect.EndingEffectWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

/**
 * 農園構造物effect。村の拡張区画へ結末別の作物列を持つ農園を置く。
 * 構造物は内部layout version（`farm_schema_version`）を持ち、完了済みでも
 * versionが古ければ骨格を壊さず隙間だけを埋めるrepair reconcileへ進む。
 */
public class FarmStructureEffectHandler implements EndingEffectHandler {
    public static final String TYPE = "farm_structure";
    public static final int CURRENT_LAYOUT_VERSION = 2;

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public boolean needsRepair(Context context) {
        if (EndingEffectHandler.super.needsRepair(context)) {
            return true;
        }
        // layout versionはeffect schema versionとは別系統——旧骨格のupgrade判定に使う。
        return context.state().getInt("farm_schema_version") < CURRENT_LAYOUT_VERSION;
    }

    @Override
    public boolean reconcile(Context context) {
        boolean done = reconcileFarm(context.level(), context.record(), context.effect().id());
        if (done) {
        }
        return done;
    }

    /** 農園のdesired-state reconcile。完了済みならlayout versionのupgradeだけを行う。 */
    public static boolean reconcileFarm(ServerLevel level, ChapterProgressData.ChapterRecord record, String effectId) {
        BlockPos center = EndingEffectWorld.driftAnchor("village_farm_expansion_plot").orElse(new BlockPos(-89, 64, 33));
        level.getChunk(center.getX() >> 4, center.getZ() >> 4);
        boolean built = record.effectFlag(effectId, "built");
        int layoutVersion = record.effectInt(effectId, "farm_schema_version");
        if (built) {
            if (layoutVersion < CURRENT_LAYOUT_VERSION) {
                upgradeLegacyFarm(level, center, record);
                record.setEffectInt(effectId, "farm_schema_version", CURRENT_LAYOUT_VERSION);
            }
            return record.effectInt(effectId, "farm_schema_version") >= CURRENT_LAYOUT_VERSION;
        }
        com.understory.village.ModularStructureAssembler.placeCentered(
                level,
                center,
                net.minecraft.resources.ResourceLocation.parse("understory:village/farm_core"),
                (target, direction, depth) -> switch (target) {
                    case "understory:farm_row" -> net.minecraft.resources.ResourceLocation.parse(
                            ChapterProgressData.ENDING_FULL_MOON.equals(record.ending)
                                    ? "understory:village/farm_row_fullmoon"
                                    : "understory:village/farm_row_eve");
                    case "understory:farm_storage" -> net.minecraft.resources.ResourceLocation.parse("understory:village/farm_storage");
                    default -> null;
                },
                1);
        // 結末差分は作物モジュール側が持つ。ここでは農園が村の灯りとして読める灯りだけを保証する。
        BlockPos lightPost = new BlockPos(center.getX() + 4, center.getY() + 1, center.getZ() - 3);
        level.setBlock(lightPost, Blocks.OAK_FENCE.defaultBlockState(), 3);
        level.setBlock(lightPost.above(), Blocks.LANTERN.defaultBlockState(), 3);
        record.setEffectFlag(effectId, "village_light_added", true);
        record.setEffectFlag(effectId, "built", true);
        record.setEffectInt(effectId, "farm_schema_version", CURRENT_LAYOUT_VERSION);
        return true;
    }

    /** 旧骨格の畑を壊さず、欠けた縁・灯り・物置と、空きへだけ作物列を補う既存ワールド移行。 */
    private static void upgradeLegacyFarm(ServerLevel level, BlockPos center, ChapterProgressData.ChapterRecord record) {
        for (int x = center.getX() - 5; x <= center.getX() + 5; x++) {
            for (int z = center.getZ() - 4; z <= center.getZ() + 4; z++) {
                boolean edge = x == center.getX() - 5 || x == center.getX() + 5
                        || z == center.getZ() - 4 || z == center.getZ() + 4;
                boolean gate = z == center.getZ() - 4 && x == center.getX();
                if (edge && !gate) {
                    EndingEffectWorld.placeIfReplaceable(level, new BlockPos(x, center.getY() + 1, z), Blocks.OAK_FENCE.defaultBlockState());
                }
            }
        }
        var cropState = ChapterProgressData.ENDING_FULL_MOON.equals(record.ending)
                ? com.understory.block.UnderstoryBlocks.FULL_MOON_CROP.get().defaultBlockState()
                : com.understory.block.UnderstoryBlocks.EVE_FRUIT_CROP.get().defaultBlockState();
        for (int x = center.getX() - 3; x <= center.getX() + 3; x++) {
            for (int z : new int[]{center.getZ() - 1, center.getZ() + 1}) {
                BlockPos cropPos = new BlockPos(x, center.getY() + 1, z);
                BlockPos soilPos = cropPos.below();
                var soil = level.getBlockState(soilPos);
                var currentCrop = level.getBlockState(cropPos);
                if ((currentCrop.isAir() || currentCrop.canBeReplaced())
                        && (soil.is(Blocks.FARMLAND) || soil.is(Blocks.GRASS_BLOCK) || soil.is(Blocks.DIRT))) {
                    if (!soil.is(Blocks.FARMLAND)) {
                        level.setBlock(soilPos, Blocks.FARMLAND.defaultBlockState(), 3);
                    }
                    EndingEffectWorld.placeIfReplaceable(level, cropPos, cropState);
                }
            }
        }
        EndingEffectWorld.placeIfReplaceable(level, center.offset(3, 1, 3), Blocks.COMPOSTER.defaultBlockState());
        EndingEffectWorld.placeIfReplaceable(level, center.offset(4, 1, 3), Blocks.BARREL.defaultBlockState());
        EndingEffectWorld.placeIfReplaceable(level, center.offset(-4, 1, 3), Blocks.CHEST.defaultBlockState());
        BlockPos lightPost = center.offset(4, 1, -3);
        EndingEffectWorld.placeIfReplaceable(level, lightPost, Blocks.OAK_FENCE.defaultBlockState());
        if (level.getBlockState(lightPost).is(Blocks.OAK_FENCE)) {
            EndingEffectWorld.placeIfReplaceable(level, lightPost.above(), Blocks.LANTERN.defaultBlockState());
        }
    }
}
