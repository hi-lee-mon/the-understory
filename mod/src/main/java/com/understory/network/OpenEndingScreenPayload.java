package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** VS-26：白紙の最終頁を開き、正典2択と欠片数だけを表示するための同期。 */
public record OpenEndingScreenPayload(
        String endingChoice,
        String binderName,
        int fragmentCount,
        int fragmentTotal,
        boolean canChoose) implements CustomPacketPayload {
    public static final Type<OpenEndingScreenPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "open_ending_screen"));

    public static final StreamCodec<RegistryFriendlyByteBuf, OpenEndingScreenPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public OpenEndingScreenPayload decode(RegistryFriendlyByteBuf buf) {
            return new OpenEndingScreenPayload(buf.readUtf(), buf.readUtf(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean());
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, OpenEndingScreenPayload value) {
            buf.writeUtf(value.endingChoice());
            buf.writeUtf(value.binderName());
            buf.writeVarInt(value.fragmentCount());
            buf.writeVarInt(value.fragmentTotal());
            buf.writeBoolean(value.canChoose());
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
