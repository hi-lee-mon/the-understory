package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** VS-24：戦闘スコープの月齢を VS-14 の空表示へ重ねるための同期。 */
public record MoonlightCycleSyncPayload(
        boolean active,
        int phase,
        int phaseTicks,
        int cycleTicks) implements CustomPacketPayload {
    public static final Type<MoonlightCycleSyncPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "moonlight_cycle_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MoonlightCycleSyncPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public MoonlightCycleSyncPayload decode(RegistryFriendlyByteBuf buf) {
            return new MoonlightCycleSyncPayload(buf.readBoolean(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt());
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, MoonlightCycleSyncPayload value) {
            buf.writeBoolean(value.active());
            buf.writeVarInt(value.phase());
            buf.writeVarInt(value.phaseTicks());
            buf.writeVarInt(value.cycleTicks());
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
