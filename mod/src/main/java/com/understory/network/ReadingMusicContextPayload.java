package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * MUS-05：docs/80 §12.1 のreading context hint。PERSONAL privacy——読書行動は個人情報。
 * start/stop protocolではなく、serverが解決した形式のtrack idを開封metadataとして渡すだけ。
 * clientは20tickだけ保持し、対応するbook screenが開いている間だけoverlayを鳴らす。
 */
public record ReadingMusicContextPayload(ResourceLocation trackId) implements CustomPacketPayload {
    public static final Type<ReadingMusicContextPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "reading_music_context"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ReadingMusicContextPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public ReadingMusicContextPayload decode(RegistryFriendlyByteBuf buf) {
            return new ReadingMusicContextPayload(buf.readResourceLocation());
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, ReadingMusicContextPayload value) {
            buf.writeResourceLocation(value.trackId());
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
