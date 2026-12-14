package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** HG-0107a：client観測だけが意味を持つ計測echo。実イベント接続はHG-0107gで行う。 */
public record MeasurementClientEventPayload(String echoType, long clientSendNanos, String data) implements CustomPacketPayload {
    public static final Type<MeasurementClientEventPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "measurement_client_event"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MeasurementClientEventPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public MeasurementClientEventPayload decode(RegistryFriendlyByteBuf buf) {
            return new MeasurementClientEventPayload(buf.readUtf(64), buf.readLong(), buf.readUtf(512));
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, MeasurementClientEventPayload value) {
            buf.writeUtf(value.echoType(), 64);
            buf.writeLong(value.clientSendNanos());
            buf.writeUtf(value.data(), 512);
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
