package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** 招待状の閲覧ページを開かせるクライアント向けパケット。 */
public record OpenInvitationPayload(List<String> pages) implements CustomPacketPayload {
    public static final Type<OpenInvitationPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "open_invitation"));

    public static final StreamCodec<RegistryFriendlyByteBuf, OpenInvitationPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public OpenInvitationPayload decode(RegistryFriendlyByteBuf buf) {
            int count = buf.readVarInt();
            if (count < 0 || count > 16) {
                throw new IllegalArgumentException("招待状ページ数が不正です: " + count);
            }
            List<String> pages = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                pages.add(buf.readUtf(2048));
            }
            return new OpenInvitationPayload(List.copyOf(pages));
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, OpenInvitationPayload value) {
            buf.writeVarInt(value.pages.size());
            value.pages.forEach(page -> buf.writeUtf(page, 2048));
        }
    };

    public OpenInvitationPayload {
        pages = List.copyOf(pages);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
