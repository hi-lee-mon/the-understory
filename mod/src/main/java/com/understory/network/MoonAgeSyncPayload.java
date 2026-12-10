package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** VS-24：戦闘スコープ月齢のクライアント同期。表示層はこの状態を VS-14 の空へ重ねる。 */
public record MoonAgeSyncPayload(boolean active, int phase, long cycleTick, long cycleLength) implements CustomPacketPayload {
    public static final Type<MoonAgeSyncPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "moon_age_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MoonAgeSyncPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public MoonAgeSyncPayload decode(RegistryFriendlyByteBuf buf) {
            return new MoonAgeSyncPayload(buf.readBoolean(), buf.readVarInt(), buf.readVarLong(), buf.readVarLong());
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, MoonAgeSyncPayload value) {
            buf.writeBoolean(value.active());
            buf.writeVarInt(value.phase());
            buf.writeVarLong(value.cycleTick());
            buf.writeVarLong(value.cycleLength());
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
