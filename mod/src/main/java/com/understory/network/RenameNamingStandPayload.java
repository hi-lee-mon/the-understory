package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** S2-03：命名台の名前行入力。vanilla anvil ではなく命名台メニューだけへ届ける。 */
public record RenameNamingStandPayload(String name) implements CustomPacketPayload {
    public static final Type<RenameNamingStandPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "rename_naming_stand"));

    public static final StreamCodec<RegistryFriendlyByteBuf, RenameNamingStandPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public RenameNamingStandPayload decode(RegistryFriendlyByteBuf buf) {
            return new RenameNamingStandPayload(buf.readUtf());
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, RenameNamingStandPayload value) {
            buf.writeUtf(value.name());
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
