package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** デカいゴミ箱レシピの JEI 表示可否をクライアントへ同期する。 */
public record InvitationVisibilityPayload(boolean unlocked) implements CustomPacketPayload {
    public static final Type<InvitationVisibilityPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "invitation_visibility"));

    public static final StreamCodec<RegistryFriendlyByteBuf, InvitationVisibilityPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public InvitationVisibilityPayload decode(RegistryFriendlyByteBuf buf) {
            return new InvitationVisibilityPayload(buf.readBoolean());
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, InvitationVisibilityPayload value) {
            buf.writeBoolean(value.unlocked);
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
