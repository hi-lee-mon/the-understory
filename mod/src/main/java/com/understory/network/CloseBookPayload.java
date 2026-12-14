package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** NAV-01：clientが書物画面を閉じたことをserverへ知らせる小さな通知。 */
public record CloseBookPayload() implements CustomPacketPayload {
    public static final Type<CloseBookPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "close_book"));

    public static final StreamCodec<RegistryFriendlyByteBuf, CloseBookPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public CloseBookPayload decode(RegistryFriendlyByteBuf buf) {
            return new CloseBookPayload();
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, CloseBookPayload value) {
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
