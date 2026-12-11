package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** VS-26：結末綴じ画面の選択。確認ダイアログは挟まず、この1送信が確定操作。 */
public record SelectEndingPayload(String endingChoice) implements CustomPacketPayload {
    public static final Type<SelectEndingPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "select_ending"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SelectEndingPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public SelectEndingPayload decode(RegistryFriendlyByteBuf buf) {
            return new SelectEndingPayload(buf.readUtf());
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, SelectEndingPayload value) {
            buf.writeUtf(value.endingChoice());
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
