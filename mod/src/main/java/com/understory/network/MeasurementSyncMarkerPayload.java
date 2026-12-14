package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** HG-0107a：マルチ同時性計測用の時刻同期marker。 */
public record MeasurementSyncMarkerPayload(long serverNanos, long sequence, String markerType) implements CustomPacketPayload {
    public static final Type<MeasurementSyncMarkerPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "measurement_sync_marker"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MeasurementSyncMarkerPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public MeasurementSyncMarkerPayload decode(RegistryFriendlyByteBuf buf) {
            return new MeasurementSyncMarkerPayload(buf.readLong(), buf.readLong(), buf.readUtf(32));
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, MeasurementSyncMarkerPayload value) {
            buf.writeLong(value.serverNanos());
            buf.writeLong(value.sequence());
            buf.writeUtf(value.markerType(), 32);
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
