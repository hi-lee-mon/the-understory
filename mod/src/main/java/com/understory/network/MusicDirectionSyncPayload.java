package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.Optional;

/**
 * MUS-01：docs/80 §7.4 のplayer個別音楽direction。PERSONAL privacy——参加状態と位置を推測できる。
 * ordinalは `MusicDirectionService.Scene` / `Suppression` / `EntryMode` の宣言順と一致させる。
 */
public record MusicDirectionSyncPayload(
        int sceneOrdinal,
        int suppressionOrdinal,
        Optional<ResourceLocation> trackId,
        int episodeSerial,
        int entryModeOrdinal,
        int episodeElapsedTicks) implements CustomPacketPayload {
    public static final Type<MusicDirectionSyncPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "music_direction_sync"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MusicDirectionSyncPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public MusicDirectionSyncPayload decode(RegistryFriendlyByteBuf buf) {
            int scene = buf.readVarInt();
            int suppression = buf.readVarInt();
            Optional<ResourceLocation> trackId = buf.readOptional(b -> b.readResourceLocation());
            int serial = buf.readVarInt();
            int entryMode = buf.readVarInt();
            int elapsed = buf.readVarInt();
            return new MusicDirectionSyncPayload(scene, suppression, trackId, serial, entryMode, elapsed);
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, MusicDirectionSyncPayload value) {
            buf.writeVarInt(value.sceneOrdinal());
            buf.writeVarInt(value.suppressionOrdinal());
            buf.writeOptional(value.trackId(), (b, id) -> b.writeResourceLocation(id));
            buf.writeVarInt(value.episodeSerial());
            buf.writeVarInt(value.entryModeOrdinal());
            buf.writeVarInt(value.episodeElapsedTicks());
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
