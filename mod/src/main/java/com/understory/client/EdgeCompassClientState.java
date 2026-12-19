package com.understory.client;

import com.understory.network.EdgeCompassTargetPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;

/** S2-01：縁の羅針盤の同期済み指し先。接続を切ったら残さない。 */
public final class EdgeCompassClientState {
    private static volatile boolean hasTarget;
    private static volatile BlockPos target = BlockPos.ZERO;
    private static volatile int targetType = EdgeCompassTargetPayload.TYPE_EDGE_LAND;

    private EdgeCompassClientState() {
    }

    public static void handlePayload(EdgeCompassTargetPayload payload) {
        hasTarget = payload.hasTarget();
        target = payload.target();
        targetType = payload.targetType();
    }

    public static void clear() {
        hasTarget = false;
        target = BlockPos.ZERO;
        targetType = EdgeCompassTargetPayload.TYPE_EDGE_LAND;
    }

    public static GlobalPos targetGlobalPos() {
        return hasTarget ? GlobalPos.of(EdgeCompassTargetPayload.dimensionForTargetType(targetType), target) : null;
    }

    public static float targetTypeValue() {
        return targetType;
    }
}
