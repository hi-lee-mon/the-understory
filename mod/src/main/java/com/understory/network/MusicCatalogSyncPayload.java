package com.understory.network;

import com.understory.TheUnderstory;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/** MUS-01：docs/80 §7.2 のtrack catalog metadata同期。SHARED privacy——全員同一の公開情報。 */
public record MusicCatalogSyncPayload(
        long revision,
        List<Entry> entries) implements CustomPacketPayload {
    public static final Type<MusicCatalogSyncPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "music_catalog_sync"));

    public record Entry(
            ResourceLocation trackId,
            int familyOrdinal,
            float volume,
            List<SegmentEntry> segments) {
    }

    public record SegmentEntry(
            int keyOrdinal,
            ResourceLocation sound,
            int durationTicks,
            boolean looping) {
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, MusicCatalogSyncPayload> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public MusicCatalogSyncPayload decode(RegistryFriendlyByteBuf buf) {
            long revision = buf.readVarLong();
            int count = buf.readVarInt();
            List<Entry> entries = new java.util.ArrayList<>();
            for (int i = 0; i < count; i++) {
                ResourceLocation trackId = buf.readResourceLocation();
                int familyOrdinal = buf.readVarInt();
                float volume = buf.readFloat();
                int segmentCount = buf.readVarInt();
                List<SegmentEntry> segments = new java.util.ArrayList<>();
                for (int j = 0; j < segmentCount; j++) {
                    segments.add(new SegmentEntry(buf.readVarInt(), buf.readResourceLocation(), buf.readVarInt(), buf.readBoolean()));
                }
                entries.add(new Entry(trackId, familyOrdinal, volume, List.copyOf(segments)));
            }
            return new MusicCatalogSyncPayload(revision, List.copyOf(entries));
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, MusicCatalogSyncPayload value) {
            buf.writeVarLong(value.revision());
            buf.writeVarInt(value.entries().size());
            for (Entry entry : value.entries()) {
                buf.writeResourceLocation(entry.trackId());
                buf.writeVarInt(entry.familyOrdinal());
                buf.writeFloat(entry.volume());
                buf.writeVarInt(entry.segments().size());
                for (SegmentEntry segment : entry.segments()) {
                    buf.writeVarInt(segment.keyOrdinal());
                    buf.writeResourceLocation(segment.sound());
                    buf.writeVarInt(segment.durationTicks());
                    buf.writeBoolean(segment.looping());
                }
            }
        }
    };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
