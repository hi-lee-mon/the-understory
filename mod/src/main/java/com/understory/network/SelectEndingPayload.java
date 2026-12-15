package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** HG-0108c：結末綴じ画面の選択。章IDと画面generationを添え、serverが古い画面・別章への送信を拒否できるようにする。 */
public record SelectEndingPayload(String chapterId, String endingChoice, long generation) implements CustomPacketPayload {
    public static final Type<SelectEndingPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "select_ending"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SelectEndingPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public SelectEndingPayload decode(RegistryFriendlyByteBuf buf) {
            return new SelectEndingPayload(buf.readUtf(), buf.readUtf(), buf.readVarLong());
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, SelectEndingPayload value) {
            buf.writeUtf(value.chapterId());
            buf.writeUtf(value.endingChoice());
            buf.writeVarLong(value.generation());
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
