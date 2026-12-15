package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** HG-0108c：幕開け後の色回帰。章ID・結末ID・schema由来のpaletteキーと時間を運び、clientは結末ID固定色を持たない。 */
public record EndingVisualPayload(String chapterId, String endingChoice, String palette, int durationTicks) implements CustomPacketPayload {
    public static final Type<EndingVisualPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "ending_visual"));

    public static final StreamCodec<RegistryFriendlyByteBuf, EndingVisualPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public EndingVisualPayload decode(RegistryFriendlyByteBuf buf) {
            return new EndingVisualPayload(buf.readUtf(), buf.readUtf(), buf.readUtf(), buf.readVarInt());
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, EndingVisualPayload value) {
            buf.writeUtf(value.chapterId());
            buf.writeUtf(value.endingChoice());
            buf.writeUtf(value.palette());
            buf.writeVarInt(value.durationTicks());
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
