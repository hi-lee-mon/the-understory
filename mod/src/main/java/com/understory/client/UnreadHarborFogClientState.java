package com.understory.client;

import com.understory.letter.UnreadHarborFogData;
import com.understory.letter.UnreadHarborFogMath;
import com.understory.letter.UnreadHarborFogService;
import com.understory.network.FogCellSyncPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.material.FogType;
import net.neoforged.neoforge.client.event.ViewportEvent;

import java.util.HashMap;
import java.util.Map;

/** C2-04：共有霧cell同期のclient側ビュー。個人cellは持たず、受信した共有cellだけを見る。 */
public final class UnreadHarborFogClientState {
    private static final Map<Long, FogCellSyncPayload.Entry> CELLS = new HashMap<>();
    private static String mode = "";
    private static int cellSize = 16;

    private UnreadHarborFogClientState() {
    }

    public static void handlePayload(FogCellSyncPayload payload) {
        if (!UnreadHarborFogService.CHAPTER_ID.equals(payload.chapterId())) {
            return;
        }
        mode = payload.mode();
        cellSize = payload.cellSize();
        for (FogCellSyncPayload.Entry entry : payload.cells()) {
            CELLS.put(UnreadHarborFogData.key(entry.cellX(), entry.cellZ()), entry);
        }
    }

    public static void reset() {
        CELLS.clear();
        mode = "";
    }

    public static void onRenderFog(ViewportEvent.RenderFog event) {
        if (event.getType() != FogType.NONE || event.isCanceled() || TransferFxClient.active()) {
            return;
        }
        if (UnreadHarborFogService.MODE_CLEARED.equals(mode) || mode.isEmpty()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || !minecraft.level.dimension().location().equals(com.understory.worldgen.UnderstoryLevelStems.THE_UNDERSTORY_LEVEL.location())) {
            return;
        }
        FogCellSyncPayload.Entry cell = currentCell();
        if (cell == null || cell.cleared() || cell.density() <= 0) {
            return;
        }
        float farScale = fogFarScale(cell.density());
        event.scaleFarPlaneDistance(farScale);
        event.scaleNearPlaneDistance(nearScale(cell.density()));
        event.setCanceled(true);
    }

    public static void onComputeFogColor(ViewportEvent.ComputeFogColor event) {
        if (event.getCamera().getFluidInCamera() != FogType.NONE) {
            return;
        }
        FogCellSyncPayload.Entry cell = currentCell();
        if (cell == null || cell.cleared() || cell.density() <= 0
                || UnreadHarborFogService.MODE_CLEARED.equals(mode) || mode.isEmpty()) {
            return;
        }
        // density3ほど紙の白さを失う灰色。shaderなしでも「読まれなかった港」の色が残る。
        float brightness = switch (cell.density()) {
            case 3 -> 0.34F;
            case 2 -> 0.44F;
            default -> 0.56F;
        };
        event.setRed(brightness);
        event.setGreen(brightness * 1.02F);
        event.setBlue(brightness * 1.05F);
    }

    private static FogCellSyncPayload.Entry currentCell() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null
                || !minecraft.level.dimension().location().equals(com.understory.worldgen.UnderstoryLevelStems.THE_UNDERSTORY_LEVEL.location())) {
            return null;
        }
        int cellX = UnreadHarborFogMath.cellCoord(minecraft.player.blockPosition().getX(), cellSize);
        int cellZ = UnreadHarborFogMath.cellCoord(minecraft.player.blockPosition().getZ(), cellSize);
        return CELLS.get(UnreadHarborFogData.key(cellX, cellZ));
    }

    /** shader/postchainへ依存しないvanilla fog距離係数。VS-55がclientなしでも検証する。 */
    public static float fogFarScale(int density) {
        return UnreadHarborFogMath.fogFarScale(density);
    }

    public static float nearScale(int density) {
        return switch (density) {
            case 3 -> 0.58F;
            case 2 -> 0.74F;
            case 1 -> 0.90F;
            default -> 1.0F;
        };
    }

    public static String modeForVerification() {
        return mode;
    }
}
