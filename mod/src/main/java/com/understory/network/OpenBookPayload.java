package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** VS-22：手記・図鑑・掲示板など、サーバー生成の可変書物を開かせる汎用パケット。 */
public record OpenBookPayload(List<String> pages) implements CustomPacketPayload {
    public static final Type<OpenBookPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "open_book"));

    public static final StreamCodec<RegistryFriendlyByteBuf, OpenBookPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public OpenBookPayload decode(RegistryFriendlyByteBuf buf) {
            int count = buf.readVarInt();
            if (count < 0 || count > 80) {
                throw new IllegalArgumentException("書物ページ数が不正です: " + count);
            }
            List<String> pages = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                pages.add(buf.readUtf(2048));
            }
            return new OpenBookPayload(List.copyOf(pages));
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, OpenBookPayload value) {
            buf.writeVarInt(value.pages.size());
            value.pages.forEach(page -> buf.writeUtf(page, 2048));
        }
    };

    public OpenBookPayload {
        pages = List.copyOf(pages);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
