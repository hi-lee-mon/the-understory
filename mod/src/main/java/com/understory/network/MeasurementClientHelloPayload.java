package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** HG-0107a：計測対象clientからの描画・アクセシビリティ状態通知。 */
public record MeasurementClientHelloPayload(
        String shaderState,
        String shaderName,
        int renderDistance,
        boolean subtitlesEnabled,
        String a11yStatus,
        boolean configUpdate) implements CustomPacketPayload {
    public static final Type<MeasurementClientHelloPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "measurement_client_hello"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MeasurementClientHelloPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public MeasurementClientHelloPayload decode(RegistryFriendlyByteBuf buf) {
            return new MeasurementClientHelloPayload(
                    buf.readUtf(16), buf.readUtf(64), buf.readVarInt(), buf.readBoolean(), buf.readUtf(32), buf.readBoolean());
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, MeasurementClientHelloPayload value) {
            buf.writeUtf(value.shaderState(), 16);
            buf.writeUtf(value.shaderName(), 64);
            buf.writeVarInt(value.renderDistance());
            buf.writeBoolean(value.subtitlesEnabled());
            buf.writeUtf(value.a11yStatus(), 32);
            buf.writeBoolean(value.configUpdate());
        }
    };

    public MeasurementClientHelloPayload {
        shaderState = clamp(shaderState, 16);
        shaderName = clamp(shaderName, 64);
        a11yStatus = clamp(a11yStatus, 32);
    }

    private static String clamp(String value, int maxLength) {
        String safe = value == null ? "" : value;
        return safe.length() <= maxLength ? safe : safe.substring(0, maxLength);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
