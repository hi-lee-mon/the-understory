package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** VS-26：約10秒の幕切れ。クライアントは画面だけを暗転し、サーバーは綴じ音だけを刻む。 */
public record EndingBlackoutPayload(int durationTicks) implements CustomPacketPayload {
    public static final Type<EndingBlackoutPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "ending_blackout"));

    public static final StreamCodec<RegistryFriendlyByteBuf, EndingBlackoutPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public EndingBlackoutPayload decode(RegistryFriendlyByteBuf buf) {
            return new EndingBlackoutPayload(buf.readVarInt());
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, EndingBlackoutPayload value) {
            buf.writeVarInt(value.durationTicks());
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
