package com.understory.chapter.effect.handlers;

import com.understory.chapter.effect.EndingEffectHandler;
import com.understory.chapter.effect.EndingEffectWorld;
import com.understory.item.UnderstoryItems;
import com.understory.content.ContentDefinitions;
import com.understory.content.UnderstoryContentManager;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.salvage.ContentPlacementService;
import com.understory.village.LighthouseKeeperService;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;

/** C2-06：村の手紙屋を開いた状態へする。建物自体は事前にあり、開放では灯りと受け取る気配を足す。 */
public class LetterOfficeOpenEffectHandler implements EndingEffectHandler {
    public static final String TYPE = "letter_office_open";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public boolean reconcile(Context context) {
        ServerLevel level = context.level();
        BlockPos office = LighthouseKeeperService.officeAnchor();
        if (!ensureOfficeStructure(level)) {
            // 村を未訪問のまま結末へ来た例外経路でも、開放後に閉店templateが遅れて生える二重状態へしない。
            return false;
        }
        level.getChunk(office.getX() >> 4, office.getZ() >> 4);
        if (!context.record().effectFlag(context.effect().id(), "opened")) {
            // 開店前の仮留めを外し、入口内側と店内へ灯りを足す。既存ワールドやプレイヤー改変では無理に壊さない。
            boolean closureRemoved = false;
            for (int dy = 1; dy <= 2; dy++) {
                BlockPos closure = new BlockPos(office.getX(), office.getY() + dy, office.getZ() + 3);
                if (level.getBlockState(closure).is(Blocks.SPRUCE_FENCE)) {
                    level.setBlock(closure, Blocks.AIR.defaultBlockState(), 3);
                    closureRemoved = true;
                }
            }
            context.record().setEffectFlag(context.effect().id(), "closure_removed", closureRemoved);
            // 開放の灯りは入口内側の屋根へ吊る。店外の足場へ浮いたlanternを置かない。
            EndingEffectWorld.placeIfReplaceable(level, new BlockPos(office.getX(), office.getY() + 3, office.getZ() + 2),
                    Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
            // 店内の光は分類台の脇へ寄せ、入口から中央へ入る歩行線を塞がない。
            EndingEffectWorld.placeIfReplaceable(level, new BlockPos(office.getX() + 1, office.getY() + 2, office.getZ()),
                    Blocks.END_ROD.defaultBlockState());
            EndingEffectWorld.spawnDisplayItem(level, "decor:chapter02_letter_office_first_letters", office.above(2),
                    new ItemStack(UnderstoryItems.DELIVERED_LETTER.get()));
            context.record().setEffectFlag(context.effect().id(), "opened", true);
            for (ServerPlayer player : EndingEffectWorld.playersInUnderstory(context.server())) {
                MeasurementGameplayService.fireMomentsForHook(player, "chapter02_letter_office_opened");
            }
        }
        return true;
    }

    private static boolean ensureOfficeStructure(ServerLevel level) {
        ResourceLocation placementId = ResourceLocation.parse(LighthouseKeeperService.PLACEMENT_ID);
        ContentDefinitions.PlacementDefinition placement = UnderstoryContentManager.placements().get(placementId);
        if (placement == null) {
            return false;
        }
        return ContentPlacementService.resolvePosition(placement)
                .map(pos -> ContentPlacementService.materialize(level, LighthouseKeeperService.PLACEMENT_ID, placement, pos))
                .orElse(false);
    }
}
