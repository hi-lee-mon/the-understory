package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** HG-0107a：server計測が有効な接続だけclient echoへ伝える制御通知。 */
public record MeasurementControlPayload(boolean enabled, String serverBuild) implements CustomPacketPayload {
    public static final Type<MeasurementControlPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "measurement_control"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MeasurementControlPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public MeasurementControlPayload decode(RegistryFriendlyByteBuf buf) {
            return new MeasurementControlPayload(buf.readBoolean(), buf.readUtf(64));
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, MeasurementControlPayload value) {
            buf.writeBoolean(value.enabled());
            buf.writeUtf(value.serverBuild(), 64);
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
