package com.understory.music;

import com.understory.network.MusicCatalogSyncPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** MUS-01：docs/80 §7.2/§7.5——catalog metadataをlogin時とdatapack sync時にclientへ送る。 */
public final class MusicCatalogSyncService {
    private MusicCatalogSyncService() {
    }

    public static void onDatapackSync(OnDatapackSyncEvent event) {
        MusicCatalogSyncPayload payload = createPayload();
        event.getRelevantPlayers().forEach(player -> PacketDistributor.sendToPlayer(player, payload));
    }

    /** 検証でも使う同期ペイロードの正本。 */
    public static MusicCatalogSyncPayload createPayload() {
        List<MusicCatalogSyncPayload.Entry> entries = new ArrayList<>();
        MusicTrackCatalog.tracks().values().stream()
                .sorted(Comparator.comparing(MusicTrackCatalog.Track::id))
                .forEach(track -> {
                    List<MusicCatalogSyncPayload.SegmentEntry> segments = new ArrayList<>();
                    track.segments().forEach((key, segment) -> segments.add(new MusicCatalogSyncPayload.SegmentEntry(
                            key.ordinal(), segment.sound(), segment.durationTicks(), segment.looping())));
                    segments.sort(Comparator.comparingInt(MusicCatalogSyncPayload.SegmentEntry::keyOrdinal));
                    entries.add(new MusicCatalogSyncPayload.Entry(
                            track.id(), track.family().ordinal(), track.volume(), List.copyOf(segments)));
                });
        return new MusicCatalogSyncPayload(MusicTrackCatalog.revision(), List.copyOf(entries));
    }

    /** client側の保持。world unload/logoutで破棄する。 */
    public static final class ClientCatalog {
        public record ClientSegment(ResourceLocation sound, int durationTicks, boolean looping) {
        }

        public record ClientTrack(MusicTrackCatalog.TrackFamily family, float volume,
                                  java.util.Map<MusicTrackCatalog.SegmentKey, ClientSegment> segments) {
        }

        private static volatile long revision = -1L;
        private static volatile java.util.Map<ResourceLocation, ClientTrack> tracks = java.util.Map.of();

        private ClientCatalog() {
        }

        public static void install(MusicCatalogSyncPayload payload) {
            java.util.Map<ResourceLocation, ClientTrack> installed = new java.util.HashMap<>();
            for (MusicCatalogSyncPayload.Entry entry : payload.entries()) {
                java.util.Map<MusicTrackCatalog.SegmentKey, ClientSegment> segments = new java.util.EnumMap<>(MusicTrackCatalog.SegmentKey.class);
                for (MusicCatalogSyncPayload.SegmentEntry segment : entry.segments()) {
                    segments.put(MusicTrackCatalog.SegmentKey.values()[segment.keyOrdinal()],
                            new ClientSegment(segment.sound(), segment.durationTicks(), segment.looping()));
                }
                installed.put(entry.trackId(), new ClientTrack(
                        MusicTrackCatalog.TrackFamily.values()[entry.familyOrdinal()], entry.volume(), java.util.Map.copyOf(segments)));
            }
            revision = payload.revision();
            tracks = java.util.Map.copyOf(installed);
        }

        public static long revision() {
            return revision;
        }

        public static ClientTrack track(ResourceLocation id) {
            return tracks.get(id);
        }

        public static boolean arrived() {
            return revision >= 0L;
        }

        public static void clear() {
            revision = -1L;
            tracks = java.util.Map.of();
        }
    }
}
