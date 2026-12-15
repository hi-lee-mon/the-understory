package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** HG-0108c：幕切れ。章IDとschema由来の時間を運び、クライアントは画面だけを暗転する。 */
public record EndingBlackoutPayload(String chapterId, int durationTicks) implements CustomPacketPayload {
    public static final Type<EndingBlackoutPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "ending_blackout"));

    public static final StreamCodec<RegistryFriendlyByteBuf, EndingBlackoutPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public EndingBlackoutPayload decode(RegistryFriendlyByteBuf buf) {
            return new EndingBlackoutPayload(buf.readUtf(), buf.readVarInt());
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, EndingBlackoutPayload value) {
            buf.writeUtf(value.chapterId());
            buf.writeVarInt(value.durationTicks());
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
