package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** VS-27：VS-03転移へ接続する擬似転調FXの開始通知。 */
public record TransferFxPayload(String direction, int durationTicks) implements CustomPacketPayload {
    public static final Type<TransferFxPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "transfer_fx"));

    public static final StreamCodec<RegistryFriendlyByteBuf, TransferFxPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public TransferFxPayload decode(RegistryFriendlyByteBuf buf) {
            return new TransferFxPayload(buf.readUtf(), buf.readVarInt());
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, TransferFxPayload value) {
            buf.writeUtf(value.direction());
            buf.writeVarInt(value.durationTicks());
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
