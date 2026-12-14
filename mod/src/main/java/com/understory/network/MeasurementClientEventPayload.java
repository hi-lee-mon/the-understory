package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * client観測echoの固定wire形式。自由JSONやclient時計は載せず、
 * kindごとの意味をserver側で数値・ResourceLocationへ検査する。
 */
public record MeasurementClientEventPayload(
        EchoKind kind,
        long primaryLong,
        long secondaryLong,
        int intValue,
        boolean flag,
        String resourceKey) implements CustomPacketPayload {
    public static final Type<MeasurementClientEventPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "measurement_client_event"));

    public enum EchoKind {
        FPS_SAMPLE,
        UI_BIND_CLOSE,
        INSPECT_LORE,
        SE_FIRED,
        SYNC_ECHO
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, MeasurementClientEventPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public MeasurementClientEventPayload decode(RegistryFriendlyByteBuf buf) {
            int ordinal = buf.readVarInt();
            EchoKind[] kinds = EchoKind.values();
            if (ordinal < 0 || ordinal >= kinds.length) {
                throw new IllegalArgumentException("unknown measurement echo kind");
            }
            return new MeasurementClientEventPayload(
                    kinds[ordinal], buf.readLong(), buf.readLong(), buf.readVarInt(), buf.readBoolean(), buf.readUtf(128));
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, MeasurementClientEventPayload value) {
            buf.writeVarInt(value.kind().ordinal());
            buf.writeLong(value.primaryLong());
            buf.writeLong(value.secondaryLong());
            buf.writeVarInt(value.intValue());
            buf.writeBoolean(value.flag());
            buf.writeUtf(value.resourceKey() == null ? "" : value.resourceKey(), 128);
        }
    };

    public MeasurementClientEventPayload {
        resourceKey = resourceKey == null ? "" : resourceKey;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
