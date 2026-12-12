package com.understory.client;

import com.understory.salvage.SalvageObjectEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.client.event.RenderGuiEvent;

/** 照準時アクション表示。入力説明は出さず、動詞だけを出す。 */
public final class SalvagePickupHud {
    private static final int VERMILION = 0xB5442C;

    private SalvagePickupHud() {
    }

    public static void onRenderGui(RenderGuiEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        String verb = null;
        if (minecraft.crosshairPickEntity instanceof SalvageObjectEntity salvage && salvage.isAlive()) {
            verb = "拾う";
        } else if (minecraft.level != null && minecraft.hitResult instanceof BlockHitResult hit) {
            var state = minecraft.level.getBlockState(hit.getBlockPos());
            if ("understory:the_understory".equals(minecraft.level.dimension().location().toString())
                    && isVillageCore(hit.getBlockPos().getX(), hit.getBlockPos().getZ())) {
                if (state.is(Blocks.LECTERN)) {
                    boolean registrable = minecraft.player != null
                            && com.understory.registry.SalvageRegistryService.isRegistrable(minecraft.player.getMainHandItem());
                    verb = registrable ? "綴じる" : "開ける";
                } else if (state.is(com.understory.block.UnderstoryBlocks.NAMING_STAND.get())) {
                    verb = "名を付ける";
                }
            }
        }
        if (verb == null) {
            return;
        }
        Font font = minecraft.font;
        int x = (minecraft.getWindow().getGuiScaledWidth() - font.width(verb)) / 2;
        int y = minecraft.getWindow().getGuiScaledHeight() / 2 + 10;
        event.getGuiGraphics().drawString(font, verb, x, y, VERMILION, true);
    }

    private static boolean isVillageCore(int x, int z) {
        return x >= -105 && x <= -50 && z >= -25 && z <= 40;
    }
}
