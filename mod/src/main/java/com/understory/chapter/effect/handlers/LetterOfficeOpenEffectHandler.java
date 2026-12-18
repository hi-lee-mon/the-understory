package com.understory.chapter.effect.handlers;

import com.understory.chapter.effect.EndingEffectHandler;
import com.understory.chapter.effect.EndingEffectWorld;
import com.understory.item.UnderstoryItems;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.village.LighthouseKeeperService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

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
        level.getChunk(office.getX() >> 4, office.getZ() >> 4);
        if (!context.record().effectFlag(context.effect().id(), "opened")) {
            // 南入口の外側に灯りを足し、店内のカウンターへ届いた手紙の気配を置く。
            EndingEffectWorld.placeIfReplaceable(level, new BlockPos(office.getX(), office.getY() + 1, office.getZ() + 4),
                    Blocks.LANTERN.defaultBlockState());
            EndingEffectWorld.placeIfReplaceable(level, new BlockPos(office.getX(), office.getY() + 2, office.getZ() + 1),
                    Blocks.END_ROD.defaultBlockState());
            EndingEffectWorld.spawnDisplayItem(level, "decor:chapter02_letter_office_first_letters", office.above(1),
                    new ItemStack(UnderstoryItems.DELIVERED_LETTER.get()));
            context.record().setEffectFlag(context.effect().id(), "opened", true);
            for (ServerPlayer player : EndingEffectWorld.playersInUnderstory(context.server())) {
                MeasurementGameplayService.fireMomentsForHook(player, "chapter02_letter_office_opened");
            }
        }
        return true;
    }
}
