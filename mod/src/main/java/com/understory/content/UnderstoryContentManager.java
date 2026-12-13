package com.understory.content;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.understory.TheUnderstory;
import com.understory.content.ContentDefinitions.ChapterDefinition;
import com.understory.content.ContentDefinitions.GuidanceChannelDefinition;
import com.understory.content.ContentDefinitions.LorePageDefinition;
import com.understory.content.ContentDefinitions.MobStatsDefinition;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ContentDefinitions.PortableContainerDefinition;
import com.understory.content.ContentDefinitions.StructureTemplateDefinition;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.neoforge.event.AddReloadListenerEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * 静的コンテンツのデータ駆動ローダー。
 * data/understory/understory_content/ 配下の JSON を読み、章・頁・数値・導線・携行品容量・
 * 環礁アンカー配置の定義を登録する。章や環礁を足すときは骨格コードではなく JSON を足す。
 *
 * ロア取得状態・プレイヤー進行などの動的状態はここに置かない。
 */
public final class UnderstoryContentManager {
    private static final Gson GSON = new Gson();
    private static final String ROOT = "understory_content";

    private static volatile ContentData data = ContentData.EMPTY;

    private UnderstoryContentManager() {
    }

    public static void onAddReloadListener(AddReloadListenerEvent event) {
        event.addListener(new Loader());
    }

    public static Map<ResourceLocation, ChapterDefinition> chapters() {
        return data.chapters();
    }

    public static Map<ResourceLocation, LorePageDefinition> lorePages() {
        return data.lorePages();
    }

    public static Map<ResourceLocation, MobStatsDefinition> mobStats() {
        return data.mobStats();
    }

    public static Map<ResourceLocation, GuidanceChannelDefinition> guidanceChannels() {
        return data.guidanceChannels();
    }

    public static Map<ResourceLocation, PortableContainerDefinition> portableContainers() {
        return data.portableContainers();
    }

    public static Map<ResourceLocation, PlacementDefinition> placements() {
        return data.placements();
    }

    public static PlacementIndex placementIndex() {
        return data.placementIndex();
    }

    public static Map<ResourceLocation, ReefLayoutDefinition> reefLayouts() {
        return data.reefLayouts();
    }

    public static Map<ResourceLocation, StructureTemplateDefinition> structureTemplates() {
        return data.structureTemplates();
    }

    public static StructureTemplateDefinition structureTemplateForKind(String kind) {
        for (StructureTemplateDefinition definition : data.structureTemplates().values()) {
            if (definition.kind().equals(kind)) {
                return definition;
            }
        }
        return null;
    }

    public static ChapterDefinition chapter(ResourceLocation id) {
        return data.chapters().get(id);
    }

    public static LorePageDefinition lorePage(ResourceLocation id) {
        return data.lorePages().get(id);
    }

    public static PortableContainerDefinition portableContainer(ResourceLocation itemId) {
        String id = itemId.toString();
        for (PortableContainerDefinition definition : data.portableContainers().values()) {
            if (definition.itemId().equals(id)) {
                return definition;
            }
        }
        return null;
    }


    /** 配置validationを検証からも直接確認できる公開入口。実運用のloaderと同じ手続きを呼ぶ。 */
    public static void validatePlacements(
            Map<ResourceLocation, PlacementDefinition> placements,
            Map<ResourceLocation, LorePageDefinition> lorePages,
            Map<ResourceLocation, ReefLayoutDefinition> reefLayouts) {
        Loader.validatePlacements(placements, lorePages, reefLayouts);
    }

    public static ReefLayoutDefinition reefLayout(ResourceLocation id) {
        return data.reefLayouts().get(id);
    }

    public record ContentData(
            Map<ResourceLocation, ChapterDefinition> chapters,
            Map<ResourceLocation, LorePageDefinition> lorePages,
            Map<ResourceLocation, MobStatsDefinition> mobStats,
            Map<ResourceLocation, GuidanceChannelDefinition> guidanceChannels,
            Map<ResourceLocation, PortableContainerDefinition> portableContainers,
            Map<ResourceLocation, PlacementDefinition> placements,
            Map<ResourceLocation, ReefLayoutDefinition> reefLayouts,
            Map<ResourceLocation, StructureTemplateDefinition> structureTemplates,
            PlacementIndex placementIndex) {
        private static final ContentData EMPTY = new ContentData(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), PlacementIndex.EMPTY);
    }

    private record Prepared(Map<String, Map<ResourceLocation, JsonElement>> raw) {
    }

    private static final class Loader extends SimplePreparableReloadListener<Prepared> {
        @Override
        protected Prepared prepare(ResourceManager resourceManager, ProfilerFiller profiler) {
            Map<String, Map<ResourceLocation, JsonElement>> raw = new HashMap<>();
            scan(resourceManager, "chapters", raw);
            scan(resourceManager, "lore_pages", raw);
            scan(resourceManager, "mob_stats", raw);
            scan(resourceManager, "guidance_channels", raw);
            scan(resourceManager, "portable_containers", raw);
            scan(resourceManager, "placements", raw);
            if (TestPlacementActivation.testRootIncluded()) {
                scan(resourceManager, "placements_test", raw);
            }
            scan(resourceManager, "reef_layouts", raw);
            scan(resourceManager, "structure_templates", raw);
            return new Prepared(raw);
        }

        private void scan(ResourceManager resourceManager, String directory, Map<String, Map<ResourceLocation, JsonElement>> raw) {
            Map<ResourceLocation, JsonElement> entries = new HashMap<>();
            SimpleJsonResourceReloadListener.scanDirectory(resourceManager, ROOT + "/" + directory, GSON, entries);
            raw.put(directory, entries);
        }

        @Override
        protected void apply(Prepared prepared, ResourceManager resourceManager, ProfilerFiller profiler) {
            Map<ResourceLocation, LorePageDefinition> lorePages = decode(
                    prepared.raw().getOrDefault("lore_pages", Map.of()), LorePageDefinition.CODEC);
            Map<ResourceLocation, JsonElement> productionPlacementRaw = prepared.raw().getOrDefault("placements", Map.of());
            Map<ResourceLocation, JsonElement> testPlacementRaw = prepared.raw().getOrDefault("placements_test", Map.of());
            validatePlacementRootSeparation(productionPlacementRaw, testPlacementRaw);
            Map<ResourceLocation, PlacementDefinition> placements = new HashMap<>(decode(
                    productionPlacementRaw, PlacementDefinition.CODEC));
            placements.putAll(decode(testPlacementRaw, PlacementDefinition.CODEC));
            placements = Map.copyOf(placements);
            Map<ResourceLocation, ReefLayoutDefinition> reefLayouts = decode(
                    prepared.raw().getOrDefault("reef_layouts", Map.of()), ReefLayoutDefinition.CODEC);
            validatePlacements(placements, lorePages, reefLayouts);
            Map<ResourceLocation, StructureTemplateDefinition> structureTemplates = decode(
                    prepared.raw().getOrDefault("structure_templates", Map.of()), StructureTemplateDefinition.CODEC);
            validateStructureTemplates(structureTemplates);
            ContentData loaded = new ContentData(
                    decode(prepared.raw().getOrDefault("chapters", Map.of()), ChapterDefinition.CODEC),
                    lorePages,
                    decode(prepared.raw().getOrDefault("mob_stats", Map.of()), MobStatsDefinition.CODEC),
                    decode(prepared.raw().getOrDefault("guidance_channels", Map.of()), GuidanceChannelDefinition.CODEC),
                    decode(prepared.raw().getOrDefault("portable_containers", Map.of()), PortableContainerDefinition.CODEC),
                    placements,
                    reefLayouts,
                    structureTemplates,
                    PlacementIndex.build(placements, reefLayouts));
            data = loaded;
            TheUnderstory.LOGGER.info(
                    "[UnderstoryContent] loaded: chapters={} lorePages={} mobStats={} guidance={} portableContainers={} placements={} reefLayouts={}",
                    loaded.chapters().size(), loaded.lorePages().size(), loaded.mobStats().size(),
                    loaded.guidanceChannels().size(), loaded.portableContainers().size(), loaded.placements().size(), loaded.reefLayouts().size());
            TheUnderstory.LOGGER.info("[UnderstoryContent] structureTemplates={} testPlacements={} testPlacementSuite={}",
                    loaded.structureTemplates().size(), testPlacementRaw.size(),
                    TestPlacementActivation.selectedSuite().orElse("none"));
        }

        private static void validatePlacementRootSeparation(
                Map<ResourceLocation, JsonElement> productionRaw,
                Map<ResourceLocation, JsonElement> testRaw) {
            for (ResourceLocation id : productionRaw.keySet()) {
                if (testRaw.containsKey(id)) {
                    throw new IllegalStateException("本番配置と検証配置のIDが衝突しています: " + id);
                }
                if (id.getPath().startsWith("test/")) {
                    throw new IllegalStateException("検証配置を本番placements rootへ入れられません: " + id);
                }
            }
            for (ResourceLocation id : testRaw.keySet()) {
                if (!id.getPath().startsWith("test/")) {
                    throw new IllegalStateException("placements_test には test/<suite>/ 以下のIDだけを置けます: " + id);
                }
            }
        }

        private static void validateStructureTemplates(Map<ResourceLocation, StructureTemplateDefinition> definitions) {
            Set<String> kinds = new java.util.HashSet<>();
            Set<String> processors = Set.of("none", "village_none", "weathered", "missing_patch", "scattered");
            for (Map.Entry<ResourceLocation, StructureTemplateDefinition> entry : definitions.entrySet()) {
                StructureTemplateDefinition definition = entry.getValue();
                if (definition.kind().isBlank() || !kinds.add(definition.kind())) {
                    throw new IllegalStateException("structure_template の kind が空または重複しています: " + entry.getKey() + " kind=" + definition.kind());
                }
                requireResourceLocation(entry.getKey(), "template", definition.template());
                if (!processors.contains(definition.processor())) {
                    throw new IllegalStateException("structure_template の processor が未定義です: " + entry.getKey() + " processor=" + definition.processor());
                }
            }
        }

        public static void validatePlacements(
                Map<ResourceLocation, PlacementDefinition> placements,
                Map<ResourceLocation, LorePageDefinition> lorePages,
                Map<ResourceLocation, ReefLayoutDefinition> reefLayouts) {
            Set<String> layers = Set.of("world_unique", "individual", "shared_origin");
            for (Map.Entry<ResourceLocation, PlacementDefinition> entry : placements.entrySet()) {
                PlacementDefinition placement = entry.getValue();
                boolean salvageObject = "salvage_object".equals(placement.type());
                boolean environmentText = "environment_text".equals(placement.type());
                boolean structure = "structure".equals(placement.type());
                boolean npc = "npc".equals(placement.type());
                boolean lootChest = "loot_chest".equals(placement.type());
                boolean moonlightStreak = "moonlight_streak".equals(placement.type());
                boolean molderRoot = "molder_root".equals(placement.type());
                boolean waitingBeast = "waiting_beast".equals(placement.type());
                if (!salvageObject && !environmentText && !structure && !npc && !lootChest
                        && !moonlightStreak && !molderRoot && !waitingBeast) {
                    throw new IllegalStateException("配置 type が不正です: " + entry.getKey() + " type=" + placement.type());
                }
                if (placement.position().isPresent() == placement.anchor().isPresent()) {
                    throw new IllegalStateException("配置は position か anchor のどちらか一方だけが必要です: " + entry.getKey());
                }
                requireResourceLocation(entry.getKey(), "dimension", placement.dimension());
                if (!Set.of("normal", "faded").contains(placement.textStyle())) {
                    throw new IllegalStateException("配置の text_style が不正です: " + entry.getKey() + " text_style=" + placement.textStyle());
                }
                if ("faded".equals(placement.textStyle()) && !environmentText) {
                    throw new IllegalStateException("faded text_style は environment_text 専用です: " + entry.getKey());
                }
                boolean testPlacement = entry.getKey().getPath().startsWith("test/");
                if (placement.verificationId().isPresent()) {
                    String verificationId = placement.verificationId().orElseThrow();
                    if (!verificationId.matches("[a-z0-9_-]+") || "all".equals(verificationId)) {
                        throw new IllegalStateException("verification_id はall以外のsuite名である必要があります: " + entry.getKey() + " value=" + verificationId);
                    }
                }
                if (testPlacement) {
                    String[] segments = entry.getKey().getPath().split("/");
                    if (!placement.verificationOnly() || placement.verificationId().isEmpty()) {
                        throw new IllegalStateException("test配置には verification_only=true と verification_id が必要です: " + entry.getKey());
                    }
                    if (segments.length < 3 || !segments[1].equals(placement.verificationId().orElseThrow())) {
                        throw new IllegalStateException("test配置の verification_id はID上のsuiteと一致する必要があります: " + entry.getKey()
                                + " verification_id=" + placement.verificationId().orElseThrow());
                    }
                } else if (placement.verificationOnly() || placement.verificationId().isPresent()) {
                    throw new IllegalStateException("検証配置は placements_test/test/<suite>/ へ置く必要があります: " + entry.getKey());
                }
                if (environmentText) {
                    if (placement.text().isEmpty() || placement.text().orElseThrow().isEmpty()) {
                        throw new IllegalStateException("environment_text には text が必要です: " + entry.getKey());
                    }
                }
                if (structure) {
                    Set<String> structureKinds = Set.of(
                            "common_bin_shelter", "common_discard_site", "archive", "newspaper_office",
                            "bulletin_board", "listening_place", "edge_resident_home", "visitor_lodging",
                            "training_hall", "training_ground", "naming_stand",
                            "moon_letter_entrance", "moon_approach_path", "moon_orchard", "moon_view_hut",
                            "moon_twice_storage", "moon_predecessor_camp", "moon_reading_hill_stone", "moon_arena_pedestal",
                            "moon_islet_shrine", "moon_shallows_marker", "moon_forest_shallows_driftage",
                            "moon_density_main", "moon_density_orchard_edge", "moon_density_shortcut",
                            "moon_density_detour", "moon_density_hill");
                    if (placement.subject().isEmpty() || !structureKinds.contains(placement.subject().orElseThrow())) {
                        throw new IllegalStateException("structure の subject が未定義の構造種別です: " + entry.getKey());
                    }
                }
                if (npc) {
                    Set<String> npcRoles = Set.of(
                            "village_elder", "scrap_child", "moon_viewing_elder",
                            "reef_resident_flee", "reef_resident_watch", "reef_resident_pick");
                    if (placement.subject().isEmpty() || !npcRoles.contains(placement.subject().orElseThrow())) {
                        throw new IllegalStateException("npc の subject が未定義の役割です: " + entry.getKey());
                    }
                }
                if (salvageObject) {
                    if (!layers.contains(placement.layer())) {
                        throw new IllegalStateException("salvage_object の layer が不正です: " + entry.getKey() + " layer=" + placement.layer());
                    }
                    if ("individual".equals(placement.layer()) && placement.targetUuid().isEmpty()) {
                        throw new IllegalStateException("individual の salvage_object には target_uuid が必要です: " + entry.getKey());
                    }
                    requireResourceLocation(entry.getKey(), "item_id", placement.itemId());
                    placement.lorePageId().ifPresent(lore -> {
                        requireResourceLocation(entry.getKey(), "lore_page_id", lore);
                        if (!lorePages.containsKey(ResourceLocation.parse(lore))) {
                            throw new IllegalStateException("salvage_object の lore_page_id が未定義です: " + entry.getKey() + " value=" + lore);
                        }
                    });
                }
                placement.anchor().ifPresent(anchor -> {
                    requireResourceLocation(entry.getKey(), "anchor.reef", anchor.reef());
                    ReefLayoutDefinition reef = reefLayouts.get(ResourceLocation.parse(anchor.reef()));
                    if (reef == null || reef.anchor(anchor.name()) == null) {
                        throw new IllegalStateException("salvage_object の anchor が未定義です: " + entry.getKey() + " anchor=" + anchor.reef() + "/" + anchor.name());
                    }
                });
            }
        }

        private static void requireResourceLocation(ResourceLocation placementId, String field, String value) {
            if (ResourceLocation.tryParse(value) == null) {
                throw new IllegalStateException("salvage_object の " + field + " がResourceLocationではありません: " + placementId + " value=" + value);
            }
        }

        private static <T> Map<ResourceLocation, T> decode(Map<ResourceLocation, JsonElement> raw, Codec<T> codec) {
            Map<ResourceLocation, T> decoded = new HashMap<>();
            for (Map.Entry<ResourceLocation, JsonElement> entry : raw.entrySet()) {
                T value = codec.parse(JsonOps.INSTANCE, entry.getValue())
                        .result()
                        .orElseThrow(() -> new IllegalStateException("Understory コンテンツJSONの読み込みに失敗: " + entry.getKey()));
                decoded.put(entry.getKey(), value);
            }
            return Map.copyOf(decoded);
        }
    }
}
