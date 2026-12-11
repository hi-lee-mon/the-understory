package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** VS-26：幕開け後の色回帰を示す短い擬似着色。最終的な景観差分は後続の演出チケットへ残す。 */
public record EndingVisualPayload(String endingChoice, int durationTicks) implements CustomPacketPayload {
    public static final Type<EndingVisualPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "ending_visual"));

    public static final StreamCodec<RegistryFriendlyByteBuf, EndingVisualPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public EndingVisualPayload decode(RegistryFriendlyByteBuf buf) {
            return new EndingVisualPayload(buf.readUtf(), buf.readVarInt());
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, EndingVisualPayload value) {
            buf.writeUtf(value.endingChoice());
            buf.writeVarInt(value.durationTicks());
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
