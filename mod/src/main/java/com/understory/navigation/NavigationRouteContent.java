package com.understory.navigation;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.understory.content.ReefLayoutDefinitions;
import com.understory.content.UnderstoryContentManager;
import com.understory.world.ZoneResolver;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.Level;
import net.minecraft.resources.ResourceKey;
import net.neoforged.neoforge.event.AddReloadListenerEvent;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * NAV-01：一次導線の勾配圏を定義する実装データ。場所系列の新正典ではなく、
 * 正典の一次導線概念を現行slice layoutのanchor列とcorridor半径へ写す。
 */
public final class NavigationRouteContent {
    private static volatile Map<String, NavigationRoute> routes = Map.of();

    private NavigationRouteContent() {
    }

    public static void onAddReloadListener(AddReloadListenerEvent event) {
        event.addListener(new Loader());
    }

    public static Map<String, NavigationRoute> routes() {
        return routes;
    }

    public static boolean insidePrimaryCorridor(MinecraftServer server, ResourceKey<Level> dimension, BlockPos pos) {
        if (!dimension.equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return false;
        }
        String reefId = ZoneResolver.resolveReefId(server, dimension, pos);
        if (reefId == null) {
            return false;
        }
        NavigationRoute route = routes.get(reefId);
        ReefLayoutDefinitions.ReefLayoutDefinition layout = UnderstoryContentManager.reefLayout(
                ResourceLocation.fromNamespaceAndPath("understory", reefId));
        if (route == null || layout == null) {
            return false;
        }
        for (RoutePath path : route.paths()) {
            List<BlockPos> points = new ArrayList<>();
            for (String anchorName : path.anchors()) {
                ReefLayoutDefinitions.LayoutAnchor anchor = layout.anchor(anchorName);
                if (anchor != null) {
                    ReefLayoutDefinitions.Position position = anchor.position();
                    points.add(new BlockPos(position.x(), position.y(), position.z()));
                }
            }
            for (int i = 0; i + 1 < points.size(); i++) {
                if (horizontalDistanceToSegment(pos, points.get(i), points.get(i + 1)) <= route.corridorRadius()) {
                    return true;
                }
            }
        }
        return false;
    }

    private static double horizontalDistanceToSegment(BlockPos pos, BlockPos start, BlockPos end) {
        double px = pos.getX() + 0.5D;
        double pz = pos.getZ() + 0.5D;
        double ax = start.getX() + 0.5D;
        double az = start.getZ() + 0.5D;
        double bx = end.getX() + 0.5D;
        double bz = end.getZ() + 0.5D;
        double dx = bx - ax;
        double dz = bz - az;
        double lengthSqr = dx * dx + dz * dz;
        if (lengthSqr < 1.0E-6) {
            return Math.hypot(px - ax, pz - az);
        }
        double t = ((px - ax) * dx + (pz - az) * dz) / lengthSqr;
        t = Math.max(0.0D, Math.min(1.0D, t));
        return Math.hypot(px - (ax + dx * t), pz - (az + dz * t));
    }

    /** siltEncountersは周回迷子の条件へ使う主線側の淀み小遭遇。補助環礁の寄り道小遭遇を自動混入しない。 */
    public record NavigationRoute(String reef, double corridorRadius, List<SiltEncounter> siltEncounters, List<RoutePath> paths) {
        public NavigationRoute {
            siltEncounters = List.copyOf(siltEncounters);
            paths = List.copyOf(paths);
        }
    }

    /** 淀み小遭遇の論理keyと、遭遇が活性化した後に共有世界の消化状態を読むSavedData名。 */
    public record SiltEncounter(String encounter, String dataName) {
    }

    public record RoutePath(String id, List<String> anchors) {
        public RoutePath {
            anchors = List.copyOf(anchors);
        }
    }

    private static final class Loader extends SimplePreparableReloadListener<Map<String, NavigationRoute>> {
        @Override
        protected Map<String, NavigationRoute> prepare(ResourceManager resourceManager, ProfilerFiller profiler) {
            Map<String, NavigationRoute> loaded = new LinkedHashMap<>();
            resourceManager.listResources("navigation_routes", id -> id.getPath().endsWith(".json")).forEach((id, resource) -> {
                try (var reader = new InputStreamReader(resource.open(), StandardCharsets.UTF_8)) {
                    NavigationRoute route = parse(id, JsonParser.parseReader(reader));
                    if (loaded.put(route.reef(), route) != null) {
                        throw new JsonParseException("duplicate navigation route reef: " + route.reef());
                    }
                } catch (IOException e) {
                    throw new JsonParseException("failed to read navigation route " + id, e);
                }
            });
            return Map.copyOf(loaded);
        }

        @Override
        protected void apply(Map<String, NavigationRoute> prepared, ResourceManager resourceManager, ProfilerFiller profiler) {
            for (Map.Entry<ResourceLocation, ReefLayoutDefinitions.ReefLayoutDefinition> entry
                    : UnderstoryContentManager.reefLayouts().entrySet()) {
                if ("slice_layout".equals(entry.getValue().generationStatus())
                        && !prepared.containsKey(entry.getKey().getPath())) {
                    throw new JsonParseException("slice reef lacks navigation route: " + entry.getKey().getPath());
                }
            }
            java.util.Set<String> siltEncounterOwners = new java.util.HashSet<>();
            java.util.Set<String> siltDataOwners = new java.util.HashSet<>();
            for (NavigationRoute route : prepared.values()) {
                for (SiltEncounter encounter : route.siltEncounters()) {
                    if (!siltEncounterOwners.add(encounter.encounter())) {
                        throw new JsonParseException("navigation route silt encounter is declared twice: " + encounter.encounter());
                    }
                    if (!siltDataOwners.add(encounter.dataName())) {
                        throw new JsonParseException("navigation route silt encounter data is shared by two keys: " + encounter.dataName());
                    }
                }
                ReefLayoutDefinitions.ReefLayoutDefinition layout = UnderstoryContentManager.reefLayout(
                        ResourceLocation.fromNamespaceAndPath("understory", route.reef()));
                if (layout == null) {
                    throw new JsonParseException("navigation route references unknown reef: " + route.reef());
                }
                for (RoutePath path : route.paths()) {
                    for (String anchor : path.anchors()) {
                        if (layout.anchor(anchor) == null) {
                            throw new JsonParseException("navigation route references unknown anchor: "
                                    + route.reef() + "/" + path.id() + "/" + anchor);
                        }
                    }
                }
            }
            for (Map.Entry<ResourceLocation, ReefLayoutDefinitions.ReefLayoutDefinition> entry
                    : UnderstoryContentManager.reefLayouts().entrySet()) {
                if (!"slice_layout".equals(entry.getValue().generationStatus())) {
                    continue;
                }
                for (var feature : entry.getValue().terrain().features()) {
                    if (!"path".equals(feature.type())) {
                        continue;
                    }
                    String navigationReef = entry.getValue().terrain().navigationReef();
                    if (!entry.getKey().getPath().equals(navigationReef)) {
                        throw new JsonParseException("terrain path feature must use its own reef navigation routes: "
                                + entry.getKey() + " navigation_reef=" + navigationReef);
                    }
                    NavigationRoute navigation = prepared.get(navigationReef);
                    boolean routeExists = navigation != null && navigation.paths().stream()
                            .anyMatch(path -> path.id().equals(feature.route()));
                    if (!routeExists) {
                        throw new JsonParseException("terrain path feature references unknown navigation route: "
                                + entry.getKey() + "/" + feature.route());
                    }
                }
            }
            routes = prepared;
        }

        private static NavigationRoute parse(ResourceLocation source, JsonElement element) {
            if (!element.isJsonObject()) {
                throw new JsonParseException("navigation route file is not an object: " + source);
            }
            JsonObject root = element.getAsJsonObject();
            if (!root.has("schema_version") || root.get("schema_version").getAsInt() != 1) {
                throw new JsonParseException("navigation route schema_version must be 1: " + source);
            }
            String reef = requiredString(root, "reef", source);
            if (reef.isEmpty() || reef.indexOf(':') >= 0 || reef.indexOf('/') >= 0) {
                throw new JsonParseException("navigation route reef must be a namespace-less reef id: " + source);
            }
            String expectedFile = "navigation_routes/" + reef + ".json";
            if (!expectedFile.equals(source.getPath())) {
                throw new JsonParseException("navigation route reef must match its file name: " + source);
            }
            double radius = root.has("corridor_radius") ? root.get("corridor_radius").getAsDouble() : 0.0D;
            if (!Double.isFinite(radius) || radius <= 0.0D) {
                throw new JsonParseException("navigation route corridor_radius must be positive: " + source);
            }
            if (!root.has("silt_encounters") || !root.get("silt_encounters").isJsonArray()) {
                throw new JsonParseException("navigation route silt_encounters must be an array: " + source);
            }
            List<SiltEncounter> siltEncounters = new ArrayList<>();
            java.util.Set<String> siltEncounterKeys = new java.util.HashSet<>();
            for (JsonElement encounterElement : root.getAsJsonArray("silt_encounters")) {
                if (!encounterElement.isJsonObject()) {
                    throw new JsonParseException("navigation route silt encounter must be an object: " + source);
                }
                JsonObject encounterObject = encounterElement.getAsJsonObject();
                String encounterKey = requiredString(encounterObject, "encounter", source);
                String dataName = requiredString(encounterObject, "data", source);
                if (encounterKey.isEmpty() || !dataName.matches("[a-z0-9_]+")) {
                    throw new JsonParseException("navigation route silt encounter needs non-empty encounter and safe lowercase data: " + source);
                }
                if (!siltEncounterKeys.add(encounterKey)) {
                    throw new JsonParseException("navigation route silt encounter is duplicated in one reef: " + source);
                }
                siltEncounters.add(new SiltEncounter(encounterKey, dataName));
            }
            if (!root.has("routes") || !root.get("routes").isJsonArray()) {
                throw new JsonParseException("navigation route routes must be an array: " + source);
            }
            List<RoutePath> paths = new ArrayList<>();
            java.util.Set<String> pathIds = new java.util.HashSet<>();
            for (JsonElement pathElement : root.getAsJsonArray("routes")) {
                if (!pathElement.isJsonObject()) {
                    throw new JsonParseException("navigation route row is not an object: " + source);
                }
                JsonObject pathObject = pathElement.getAsJsonObject();
                String pathId = requiredString(pathObject, "id", source);
                if (!pathObject.has("anchors") || !pathObject.get("anchors").isJsonArray()) {
                    throw new JsonParseException("navigation route anchors must be an array: " + source);
                }
                List<String> anchors = new ArrayList<>();
                for (JsonElement anchorElement : pathObject.getAsJsonArray("anchors")) {
                    if (!anchorElement.isJsonPrimitive()) {
                        throw new JsonParseException("navigation route anchor must be a string: " + source);
                    }
                    anchors.add(anchorElement.getAsString());
                }
                if (pathId.isEmpty() || !pathIds.add(pathId) || anchors.size() < 2) {
                    throw new JsonParseException("navigation route path needs unique id and at least two anchors: " + source);
                }
                paths.add(new RoutePath(pathId, anchors));
            }
            if (paths.isEmpty()) {
                throw new JsonParseException("navigation route has no routes: " + source);
            }
            return new NavigationRoute(reef, radius, siltEncounters, paths);
        }

        private static String requiredString(JsonObject object, String key, ResourceLocation source) {
            if (!object.has(key) || !object.get(key).isJsonPrimitive()) {
                throw new JsonParseException("navigation route lacks " + key + ": " + source);
            }
            return object.get(key).getAsString();
        }
    }
}
