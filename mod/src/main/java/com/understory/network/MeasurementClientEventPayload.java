package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * client観測echoの固定wire形式。自由JSONやclient時計は載せず、
 * kindごとの意味をserver側で数値・ResourceLocationへ検査する。
 * kind ordinalはwire上の未知値も落とさず受け取り、server側でdrop計測できるようにする。
 */
public record MeasurementClientEventPayload(
        int kindWireId,
        long primaryLong,
        long secondaryLong,
        int intValue,
        boolean flag,
        String resourceKey) implements CustomPacketPayload {
    public static final Type<MeasurementClientEventPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "measurement_client_event"));

    public enum EchoKind {
        FPS_SAMPLE(1),
        UI_BIND_CLOSE(2),
        INSPECT_LORE(3),
        SE_FIRED(4),
        SYNC_ECHO(5);

        private final int wireId;

        EchoKind(int wireId) {
            this.wireId = wireId;
        }
    }

    public static MeasurementClientEventPayload of(EchoKind kind, long primaryLong, long secondaryLong,
                                                   int intValue, boolean flag, String resourceKey) {
        return new MeasurementClientEventPayload(kind.wireId, primaryLong, secondaryLong, intValue, flag, resourceKey);
    }

    public EchoKind kind() {
        for (EchoKind kind : EchoKind.values()) {
            if (kind.wireId == kindWireId) {
                return kind;
            }
        }
        return null;
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, MeasurementClientEventPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public MeasurementClientEventPayload decode(RegistryFriendlyByteBuf buf) {
            return new MeasurementClientEventPayload(
                    buf.readVarInt(), buf.readLong(), buf.readLong(), buf.readVarInt(), buf.readBoolean(), buf.readUtf(128));
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, MeasurementClientEventPayload value) {
            buf.writeVarInt(value.kindWireId());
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
