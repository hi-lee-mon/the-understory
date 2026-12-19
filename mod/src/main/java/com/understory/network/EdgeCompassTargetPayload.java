package com.understory.network;

import com.understory.TheUnderstory;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/** S2-01：縁の羅針盤が指す最寄り対象を所持者のクライアントへ同期する。 */
public record EdgeCompassTargetPayload(boolean hasTarget, BlockPos target, int targetType) implements CustomPacketPayload {
    public static final int TYPE_EDGE_LAND = 0;
    public static final int TYPE_FOREIGN = 1;
    /** 港風装備の死亡遺留物案内用に予約する。第2章sliceでは送信しない。 */
    public static final int TYPE_DEATH_LEFTOVER = 2;
    public static final int TYPE_AFFINITY_DELIVERY = 3;

    /** payloadへdimensionを増やさず、target typeの意味からclient側dimensionを一意に引く。 */
    public static ResourceKey<Level> dimensionForTargetType(int targetType) {
        return targetType == TYPE_DEATH_LEFTOVER || targetType == TYPE_AFFINITY_DELIVERY
                ? UnderstoryLevelStems.THE_UNDERSTORY_LEVEL
                : Level.OVERWORLD;
    }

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
