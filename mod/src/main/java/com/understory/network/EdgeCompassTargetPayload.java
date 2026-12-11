package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** S2-01：縁の羅針盤が指す最寄り対象を所持者のクライアントへ同期する。 */
public record EdgeCompassTargetPayload(boolean hasTarget, BlockPos target, int targetType) implements CustomPacketPayload {
    public static final int TYPE_EDGE_LAND = 0;
    public static final int TYPE_FOREIGN = 1;

    public static final Type<EdgeCompassTargetPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "edge_compass_target"));

    public static final StreamCodec<RegistryFriendlyByteBuf, EdgeCompassTargetPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public EdgeCompassTargetPayload decode(RegistryFriendlyByteBuf buf) {
            boolean hasTarget = buf.readBoolean();
            BlockPos target = buf.readBlockPos();
            int targetType = buf.readVarInt();
            return new EdgeCompassTargetPayload(hasTarget, target, targetType);
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, EdgeCompassTargetPayload value) {
            buf.writeBoolean(value.hasTarget());
            buf.writeBlockPos(value.target());
            buf.writeVarInt(value.targetType());
        }
    };

    public static EdgeCompassTargetPayload empty() {
        return new EdgeCompassTargetPayload(false, BlockPos.ZERO, TYPE_EDGE_LAND);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
