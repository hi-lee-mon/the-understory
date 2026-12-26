package com.understory.music;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.neoforge.event.AddReloadListenerEvent;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * MUS-01：docs/80 §7.2 のtrack catalog正本。server datapackの `data/understory/music_tracks/*.json`
 * を読み、login/OnDatapackSyncでclientへ送るmetadataの元になる。OGG素材そのものは同期しない。
 */
public final class MusicTrackCatalog {
    private static volatile Map<ResourceLocation, Track> tracks = Map.of();
    private static volatile long revision = 0L;

    private MusicTrackCatalog() {
    }

    public enum TrackFamily {
        EXPLORATION,
        BOSS,
        READING;

        public static TrackFamily byName(String name) {
            for (TrackFamily family : values()) {
                if (family.name().equalsIgnoreCase(name)) {
                    return family;
                }
            }
            throw new JsonParseException("unknown music track family: " + name);
        }
    }

    public enum SegmentKey {
        INTRO,
        LOOP,
        OUTRO,
        BODY;

        public static SegmentKey byName(String name) {
            for (SegmentKey key : values()) {
                if (key.name().equalsIgnoreCase(name)) {
                    return key;
                }
            }
            throw new JsonParseException("unknown music segment key: " + name);
        }
    }

    public record Segment(ResourceLocation sound, int durationTicks, boolean looping) {
    }

    public record Track(ResourceLocation id, TrackFamily family, float volume, Map<SegmentKey, Segment> segments) {
        public Track {
            segments = Map.copyOf(segments);
        }

        public Optional<Segment> segment(SegmentKey key) {
            return Optional.ofNullable(segments.get(key));
        }
    }

    public static void onAddReloadListener(AddReloadListenerEvent event) {
        event.addListener(new Loader());
    }

    public static Map<ResourceLocation, Track> tracks() {
        return tracks;
    }

    public static Optional<Track> track(ResourceLocation id) {
        return Optional.ofNullable(tracks.get(id));
    }

    /** reloadごとに増えるserver runtime上の版数。episode serialとは無関係（docs/80 §7.3）。 */
    public static long revision() {
        return revision;
    }

    /** 検証用——applyと同じ検証+revision増分を現在のtracksへ行う。reload配線の増分検証に使う。 */
    public static long applyIncrementForVerification() {
        for (Track track : tracks.values()) {
            Loader.validate(track);
        }
        revision++;
        return revision;
    }

    /** 検証用——reloadを通さず直接catalogを差し込む。本番経路では使わない。 */
    public static void installForVerification(Map<ResourceLocation, Track> replacement, long replacementRevision) {
        tracks = Map.copyOf(replacement);
        revision = replacementRevision;
    }

    private static final class Loader extends SimplePreparableReloadListener<Map<ResourceLocation, Track>> {
        @Override
        protected Map<ResourceLocation, Track> prepare(ResourceManager resourceManager, ProfilerFiller profiler) {
            Map<ResourceLocation, Track> loaded = new LinkedHashMap<>();
            resourceManager.listResources("music_tracks", id -> id.getPath().endsWith(".json")).forEach((id, resource) -> {
                try (var reader = new InputStreamReader(resource.open(), StandardCharsets.UTF_8)) {
                    Track track = parse(id, JsonParser.parseReader(reader));
                    if (loaded.put(track.id(), track) != null) {
                        throw new JsonParseException("duplicate music track: " + track.id());
                    }
                } catch (IOException e) {
                    throw new JsonParseException("failed to read music track " + id, e);
                }
            });
            return Map.copyOf(loaded);
        }

        @Override
        protected void apply(Map<ResourceLocation, Track> prepared, ResourceManager resourceManager, ProfilerFiller profiler) {
            for (Track track : prepared.values()) {
                validate(track);
            }
            tracks = prepared;
            revision++;
        }

        private static void validate(Track track) {
            switch (track.family()) {
                case BOSS -> {
                    require(track, SegmentKey.LOOP);
                    if (!track.segments().get(SegmentKey.LOOP).looping()) {
                        throw new JsonParseException("boss track loop segment must be looping: " + track.id());
                    }
                }
                case EXPLORATION -> require(track, SegmentKey.BODY);
                case READING -> {
                    require(track, SegmentKey.LOOP);
                    if (!track.segments().get(SegmentKey.LOOP).looping()) {
                        throw new JsonParseException("reading track loop segment must be looping: " + track.id());
                    }
                }
            }
            for (Map.Entry<SegmentKey, Segment> entry : track.segments().entrySet()) {
                if (entry.getValue().durationTicks() <= 0) {
                    throw new JsonParseException("music track segment duration must be positive: " + track.id() + " " + entry.getKey());
                }
            }
        }

        private static void require(Track track, SegmentKey key) {
            if (!track.segments().containsKey(key)) {
                throw new JsonParseException("music track lacks required segment " + key + ": " + track.id());
            }
        }
    }

    private static Track parse(ResourceLocation fileId, JsonElement json) {
        JsonObject root = json.getAsJsonObject();
        if (!root.has("schema_version") || root.get("schema_version").getAsInt() != 1) {
            throw new JsonParseException("music track schema_version must be 1: " + fileId);
        }
        // data/understory/music_tracks/boss01.json → understory:boss01
        String path = fileId.getPath();
        String name = path.substring("music_tracks/".length(), path.length() - ".json".length());
        ResourceLocation trackId = ResourceLocation.fromNamespaceAndPath(fileId.getNamespace(), name);
        TrackFamily family = TrackFamily.byName(root.get("family").getAsString());
        float volume = root.get("volume").getAsFloat();
        Map<SegmentKey, Segment> segments = new EnumMap<>(SegmentKey.class);
        for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("segments").entrySet()) {
            SegmentKey key = SegmentKey.byName(entry.getKey());
            JsonObject segmentJson = entry.getValue().getAsJsonObject();
            ResourceLocation sound = ResourceLocation.parse(segmentJson.get("sound").getAsString());
            int durationTicks = segmentJson.get("duration_ticks").getAsInt();
            boolean looping = segmentJson.get("looping").getAsBoolean();
            if (segments.put(key, new Segment(sound, durationTicks, looping)) != null) {
                throw new JsonParseException("duplicate segment key: " + fileId + " " + key);
            }
        }
        return new Track(trackId, family, volume, segments);
    }
}
