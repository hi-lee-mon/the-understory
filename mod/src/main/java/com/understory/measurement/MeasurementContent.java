package com.understory.measurement;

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
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** HG-0107d：moment trigger表と拾得物分類表。gameplay正典を増やさず、docs/40/41を実装向けへ機械可読化したものだけを持つ。 */
public final class MeasurementContent {
    private static final Set<String> CATEGORIES = Set.of("fragment", "graffiti", "kehan_cp", "kehan_side", "material", "treasure");
    private static final Set<String> MOMENT_TYPES = Set.of("domain_hook", "anchor_proximity");
    private static final Set<String> LAYERS = Set.of("individual", "shared");
    private static final Set<String> SOUND_LAYERS = Set.of("ui", "world", "event", "ambient", "mob", "music");
    // triggerデータだけ先行しても発火しないよう、実装済みfeature ownerだけを有効化する。
    // scripts/check_measurement_content.py がこの集合とlint側owner集合の同期を検査する。
    private static final Set<String> IMPLEMENTED_OWNERS = Set.of("hg0107d", "hg0107e", "c204", "c205", "c206", "c207", "c208", "c209");

    private static volatile Data data = Data.empty();

    private MeasurementContent() {
    }

    public static void onAddReloadListener(AddReloadListenerEvent event) {
        event.addListener(new Loader());
    }

    public static List<MomentTrigger> implementedTriggers() {
        return data.implementedTriggers();
    }

    public static List<MomentTrigger> domainHook(String hook) {
        List<MomentTrigger> matches = new ArrayList<>();
        for (MomentTrigger trigger : data.implementedTriggers()) {
            if (hook.equals(trigger.hook())) {
                matches.add(trigger);
            }
        }
        return List.copyOf(matches);
    }

    public static Optional<MomentTrigger> trigger(String momentId) {
        return Optional.ofNullable(data.triggers().get(momentId));
    }

    public static Optional<PickupEntry> pickupEntry(String placementId) {
        return Optional.ofNullable(data.pickupEntries().get(placementId));
    }

    public static Optional<SoundEntry> soundEntry(String soundId) {
        return Optional.ofNullable(data.soundEntries().get(soundId));
    }

    public static String fallbackPickupCategory(String placementId) {
        if (com.understory.salvage.ContentPlacementIds.isOriginDelivery(placementId)) {
            return "treasure";
        }
        return "material";
    }

    public record MomentTrigger(
            String momentId,
            String type,
            String hook,
            String reef,
            String anchor,
            double radius,
            int dwellTicks,
            String layer,
            String placementId,
            String owner) {
    }

    public record PickupEntry(String category, String locationId) {
    }

    public record SoundEntry(String layer) {
    }

    private record Data(
            Map<String, MomentTrigger> triggers,
            List<MomentTrigger> implementedTriggers,
            Map<String, PickupEntry> pickupEntries,
            Map<String, SoundEntry> soundEntries) {
        private static Data empty() {
            return new Data(Map.of(), List.of(), Map.of(), Map.of());
        }
    }

    private static final class Loader extends SimplePreparableReloadListener<MeasurementContent.Data> {
        @Override
        protected MeasurementContent.Data prepare(ResourceManager resourceManager, ProfilerFiller profiler) {
            Map<String, MomentTrigger> triggers = new LinkedHashMap<>();
            for (Map.Entry<ResourceLocation, JsonElement> entry : scanJsonDirectory(resourceManager, "measurement_triggers").entrySet()) {
                if (!entry.getValue().isJsonObject()) {
                    throw new JsonParseException("measurement trigger file is not an object: " + entry.getKey());
                }
                JsonObject root = entry.getValue().getAsJsonObject();
                requireSchema(root, entry.getKey().toString());
                for (JsonElement rowElement : root.getAsJsonArray("triggers")) {
                    MomentTrigger trigger = parseTrigger(rowElement, entry.getKey());
                    if (triggers.put(trigger.momentId(), trigger) != null) {
                        throw new JsonParseException("duplicate measurement trigger moment_id: " + trigger.momentId());
                    }
                }
            }

            Map<String, PickupEntry> pickups = new HashMap<>();
            ResourceLocation pickupMapId = ResourceLocation.fromNamespaceAndPath("understory", "measurement_item_pickup_map.json");
            try (var reader = new InputStreamReader(resourceManager.getResourceOrThrow(pickupMapId).open(), StandardCharsets.UTF_8)) {
                JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
                requireSchema(root, pickupMapId.toString());
                JsonObject entries = root.getAsJsonObject("entries");
                for (Map.Entry<String, JsonElement> entry : entries.entrySet()) {
                    JsonObject row = entry.getValue().getAsJsonObject();
                    String category = requiredString(row, "category", pickupMapId);
                    String location = requiredString(row, "location_id", pickupMapId);
                    if (!CATEGORIES.contains(category)) {
                        throw new JsonParseException("unknown measurement item category " + category + " for " + entry.getKey());
                    }
                    if (location.isEmpty() || location.indexOf(' ') >= 0) {
                        throw new JsonParseException("invalid measurement pickup location_id for " + entry.getKey());
                    }
                    pickups.put(entry.getKey(), new PickupEntry(category, location));
                }
            } catch (IOException e) {
                throw new JsonParseException("failed to read " + pickupMapId, e);
            }

            Map<String, SoundEntry> sounds = new HashMap<>();
            ResourceLocation soundCatalogId = ResourceLocation.fromNamespaceAndPath("understory", "measurement_sound_catalog.json");
            try (var reader = new InputStreamReader(resourceManager.getResourceOrThrow(soundCatalogId).open(), StandardCharsets.UTF_8)) {
                JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
                requireSchema(root, soundCatalogId.toString());
                JsonObject entries = root.getAsJsonObject("entries");
                for (Map.Entry<String, JsonElement> entry : entries.entrySet()) {
                    if (ResourceLocation.tryParse(entry.getKey()) == null) {
                        throw new JsonParseException("invalid measurement sound id " + entry.getKey());
                    }
                    JsonObject row = entry.getValue().getAsJsonObject();
                    String layer = requiredString(row, "layer", soundCatalogId);
                    if (!SOUND_LAYERS.contains(layer)) {
                        throw new JsonParseException("unknown measurement sound layer " + layer + " for " + entry.getKey());
                    }
                    sounds.put(entry.getKey(), new SoundEntry(layer));
                }
            } catch (IOException e) {
                throw new JsonParseException("failed to read " + soundCatalogId, e);
            }

            List<MomentTrigger> implemented = new ArrayList<>();
            for (MomentTrigger trigger : triggers.values()) {
                if (IMPLEMENTED_OWNERS.contains(trigger.owner())) {
                    implemented.add(trigger);
                }
            }
            return new Data(Collections.unmodifiableMap(triggers), List.copyOf(implemented), Collections.unmodifiableMap(pickups), Collections.unmodifiableMap(sounds));
        }

        @Override
        protected void apply(MeasurementContent.Data prepared, ResourceManager resourceManager, ProfilerFiller profiler) {
            data = prepared;
        }
    }

    private static Map<ResourceLocation, JsonElement> scanJsonDirectory(ResourceManager resourceManager, String directory) {
        Map<ResourceLocation, JsonElement> found = new LinkedHashMap<>();
        resourceManager.listResources(directory, id -> id.getPath().endsWith(".json")).forEach((id, resource) -> {
            try (var reader = new InputStreamReader(resource.open(), StandardCharsets.UTF_8)) {
                found.put(id, JsonParser.parseReader(reader));
            } catch (IOException e) {
                throw new JsonParseException("failed to read measurement content " + id, e);
            }
        });
        return found;
    }

    private static MomentTrigger parseTrigger(JsonElement element, ResourceLocation source) {
        if (!element.isJsonObject()) {
            throw new JsonParseException("measurement trigger row is not an object in " + source);
        }
        JsonObject row = element.getAsJsonObject();
        String momentId = requiredString(row, "moment_id", source);
        String type = requiredString(row, "type", source);
        String layer = requiredString(row, "layer", source);
        String owner = requiredString(row, "owner", source);
        if (!MOMENT_TYPES.contains(type)) {
            throw new JsonParseException("unknown measurement trigger type " + type + " for " + momentId);
        }
        if (!LAYERS.contains(layer)) {
            throw new JsonParseException("unknown measurement trigger layer " + layer + " for " + momentId);
        }
        String hook = optionalString(row, "hook");
        String reef = optionalString(row, "reef");
        String anchor = optionalString(row, "anchor");
        String placementId = optionalString(row, "placement_id");
        double radius = row.has("radius") ? row.get("radius").getAsDouble() : 0.0D;
        int dwellTicks = row.has("dwell_ticks") ? row.get("dwell_ticks").getAsInt() : 0;
        if ("domain_hook".equals(type) && hook.isEmpty()) {
            throw new JsonParseException("domain_hook trigger lacks hook: " + momentId);
        }
        if ("anchor_proximity".equals(type)
                && (reef.isEmpty() || anchor.isEmpty() || radius <= 0.0D || dwellTicks < 0)) {
            throw new JsonParseException("anchor_proximity trigger lacks reef/anchor/radius/dwell_ticks: " + momentId);
        }
        if ("pickup_placement".equals(hook) && placementId.isEmpty()) {
            throw new JsonParseException("pickup_placement trigger lacks placement_id: " + momentId);
        }
        return new MomentTrigger(momentId, type, hook, reef, anchor, radius, dwellTicks, layer, placementId, owner);
    }

    private static void requireSchema(JsonObject root, String source) {
        if (!root.has("schema_version") || root.get("schema_version").getAsInt() != 1) {
            throw new JsonParseException("measurement content schema_version must be 1: " + source);
        }
    }

    private static String requiredString(JsonObject object, String key, Object source) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive() || object.get(key).getAsString().isEmpty()) {
            throw new JsonParseException("measurement content lacks non-empty " + key + " in " + source);
        }
        return object.get(key).getAsString();
    }

    private static String optionalString(JsonObject object, String key) {
        return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsString() : "";
    }
}
