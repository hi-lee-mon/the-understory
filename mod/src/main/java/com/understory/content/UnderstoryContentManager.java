package com.understory.content;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.understory.TheUnderstory;
import com.understory.content.ContentDefinitions.ChapterAffinityRulesDefinition;
import com.understory.content.ContentDefinitions.ChapterDefinition;
import com.understory.content.ContentDefinitions.ChapterFogRulesDefinition;
import com.understory.content.ContentDefinitions.GuidanceChannelDefinition;
import com.understory.content.ContentDefinitions.LorePageDefinition;
import com.understory.content.ContentDefinitions.MobStatsDefinition;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ContentDefinitions.PortableContainerDefinition;
import com.understory.content.ContentDefinitions.PreviewPageDefinition;
import com.understory.content.ContentDefinitions.StructureTemplateDefinition;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.ReefLayoutDefinitions.SurfaceParameters;
import com.understory.content.ReefLayoutDefinitions.TerrainFeature;
import com.understory.content.ReefLayoutDefinitions.WeightedBlock;
import com.understory.worldgen.UnderstoryBiomes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.neoforge.event.AddReloadListenerEvent;

import java.io.IOException;
import java.io.Reader;
import java.util.HashMap;
import java.util.List;
import java.util.HashSet;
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

    public static Map<ResourceLocation, PreviewPageDefinition> previewPages() {
        return data.previewPages();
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

    public static Map<ResourceLocation, ContentDefinitions.LootTableDefinition> lootTables() {
        return data.lootTables();
    }

    public static ChapterAffinityRulesDefinition affinityRules() {
        return data.affinityRules();
    }

    public static ChapterFogRulesDefinition fogRules() {
        return data.fogRules();
    }

    public static ChapterFogRulesDefinition.FogChapter fogRule(String chapterId) {
        return data.fogRules().chapters().get(chapterId);
    }

    public static ContentDefinitions.LootTableDefinition lootTable(ResourceLocation id) {
        return data.lootTables().get(id);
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
            Map<ResourceLocation, PreviewPageDefinition> previewPages,
            Map<ResourceLocation, MobStatsDefinition> mobStats,
            Map<ResourceLocation, GuidanceChannelDefinition> guidanceChannels,
            Map<ResourceLocation, PortableContainerDefinition> portableContainers,
            Map<ResourceLocation, PlacementDefinition> placements,
            Map<ResourceLocation, ReefLayoutDefinition> reefLayouts,
            Map<ResourceLocation, StructureTemplateDefinition> structureTemplates,
            Map<ResourceLocation, ContentDefinitions.LootTableDefinition> lootTables,
            ChapterAffinityRulesDefinition affinityRules,
            ChapterFogRulesDefinition fogRules,
            PlacementIndex placementIndex) {
        private static final ContentData EMPTY = new ContentData(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
                new ChapterAffinityRulesDefinition(0, List.of(), Map.of()), new ChapterFogRulesDefinition(0, Map.of()), PlacementIndex.EMPTY);
    }

    private record Prepared(Map<String, Map<ResourceLocation, JsonElement>> raw) {
    }

    private static final class Loader extends SimplePreparableReloadListener<Prepared> {
        @Override
        protected Prepared prepare(ResourceManager resourceManager, ProfilerFiller profiler) {
            Map<String, Map<ResourceLocation, JsonElement>> raw = new HashMap<>();
            scan(resourceManager, "chapters", raw);
            if (TestPlacementActivation.testRootIncluded()) {
                scan(resourceManager, "chapters_test", raw);
            }
            scan(resourceManager, "lore_pages", raw);
            scan(resourceManager, "preview_pages", raw);
            scan(resourceManager, "mob_stats", raw);
            scan(resourceManager, "guidance_channels", raw);
            scan(resourceManager, "portable_containers", raw);
            scan(resourceManager, "placements", raw);
            scan(resourceManager, "loot_tables", raw);
            if (TestPlacementActivation.testRootIncluded()) {
                scan(resourceManager, "placements_test", raw);
                scan(resourceManager, "lore_pages_test", raw);
            }
            scan(resourceManager, "reef_layouts", raw);
            scan(resourceManager, "structure_templates", raw);
            Map<ResourceLocation, JsonElement> affinityRaw = new HashMap<>();
            ResourceLocation affinityId = ResourceLocation.fromNamespaceAndPath("understory", "chapter_affinity_rules");
            resourceManager.getResource(ResourceLocation.fromNamespaceAndPath("understory", ROOT + "/chapter_affinity_rules.json"))
                    .ifPresent(resource -> {
                        try (Reader reader = resource.openAsReader()) {
                            affinityRaw.put(affinityId, GSON.fromJson(reader, JsonElement.class));
                        } catch (IOException exception) {
                            throw new IllegalStateException("chapter_affinity_rules.jsonを読めません", exception);
                        }
                    });
            raw.put("chapter_affinity_rules", affinityRaw);
            Map<ResourceLocation, JsonElement> fogRaw = new HashMap<>();
            ResourceLocation fogId = ResourceLocation.fromNamespaceAndPath("understory", "chapter_fog_rules");
            resourceManager.getResource(ResourceLocation.fromNamespaceAndPath("understory", ROOT + "/chapter_fog_rules.json"))
                    .ifPresent(resource -> {
                        try (Reader reader = resource.openAsReader()) {
                            fogRaw.put(fogId, GSON.fromJson(reader, JsonElement.class));
                        } catch (IOException exception) {
                            throw new IllegalStateException("chapter_fog_rules.jsonを読めません", exception);
                        }
                    });
            raw.put("chapter_fog_rules", fogRaw);
            return new Prepared(raw);
        }

        private void scan(ResourceManager resourceManager, String directory, Map<String, Map<ResourceLocation, JsonElement>> raw) {
            Map<ResourceLocation, JsonElement> entries = new HashMap<>();
            SimpleJsonResourceReloadListener.scanDirectory(resourceManager, ROOT + "/" + directory, GSON, entries);
            raw.put(directory, entries);
        }

        @Override
        protected void apply(Prepared prepared, ResourceManager resourceManager, ProfilerFiller profiler) {
            Map<ResourceLocation, LorePageDefinition> lorePages = new java.util.HashMap<>(decode(
                    prepared.raw().getOrDefault("lore_pages", Map.of()), LorePageDefinition.CODEC));
            // 検証loreは選択suiteのtest/<suite>/以下だけを畳み込む。章ownedの検証断片で
            // 未来の章コンテンツを模し、本番・他suiteの検証へは混入しない。
            Map<ResourceLocation, JsonElement> testLoreRaw = prepared.raw().getOrDefault("lore_pages_test", Map.of());
            String suitePrefix = TestPlacementActivation.activeSuite()
                    .map(suite -> "test/" + suite + "/")
                    .orElse("test/~nosuite~");
            Map<ResourceLocation, JsonElement> activeTestLore = new java.util.HashMap<>();
            for (Map.Entry<ResourceLocation, JsonElement> entry : testLoreRaw.entrySet()) {
                if (!entry.getKey().getPath().startsWith("test/")) {
                    throw new IllegalStateException("lore_pages_test には test/<suite>/ 以下のIDだけを置けます: " + entry.getKey());
                }
                if (entry.getKey().getPath().startsWith(suitePrefix)) {
                    activeTestLore.put(entry.getKey(), entry.getValue());
                }
            }
            lorePages.putAll(decode(activeTestLore, LorePageDefinition.CODEC));
            lorePages = Map.copyOf(lorePages);
            Map<ResourceLocation, JsonElement> productionPlacementRaw = prepared.raw().getOrDefault("placements", Map.of());
            Map<ResourceLocation, JsonElement> testPlacementRaw = prepared.raw().getOrDefault("placements_test", Map.of());
            validatePlacementRootSeparation(productionPlacementRaw, testPlacementRaw);
            Map<ResourceLocation, PlacementDefinition> placements = new HashMap<>(decode(
                    productionPlacementRaw, PlacementDefinition.CODEC));
            placements.putAll(decode(testPlacementRaw, PlacementDefinition.CODEC));
            placements = Map.copyOf(placements);
            Map<ResourceLocation, ReefLayoutDefinition> reefLayouts = decode(
                    prepared.raw().getOrDefault("reef_layouts", Map.of()), ReefLayoutDefinition.CODEC);
            validateReefLayouts(reefLayouts);
            validatePlacements(placements, lorePages, reefLayouts);
            Map<ResourceLocation, StructureTemplateDefinition> structureTemplates = decode(
                    prepared.raw().getOrDefault("structure_templates", Map.of()), StructureTemplateDefinition.CODEC);
            validateStructureTemplates(structureTemplates);
            Map<ResourceLocation, ChapterDefinition> chapters = new HashMap<>(decode(
                    prepared.raw().getOrDefault("chapters", Map.of()), ChapterDefinition.CODEC));
            // HG-0108g：chapters_testはVERIFY suite有効時だけ読むoverride root。
            // 本番planned章をtest playable化するときだけ、同じcanonical IDのoverrideとして明示的に差し替える。
            // VERIFYなし本番起動ではscan自体が走らず、test章・test adapter・test effectは登録されない。
            Map<ResourceLocation, JsonElement> testChapterRaw = prepared.raw().getOrDefault("chapters_test", Map.of());
            int testChapterOverrides = 0;
            if (!testChapterRaw.isEmpty()) {
                Map<ResourceLocation, ChapterDefinition> testChapters = decode(testChapterRaw, ChapterDefinition.CODEC);
                java.util.Optional<String> selectedSuite = TestPlacementActivation.activeSuite();
                for (Map.Entry<ResourceLocation, ChapterDefinition> override : testChapters.entrySet()) {
                    ChapterDefinition production = chapters.get(override.getKey());
                    if (production == null) {
                        throw new IllegalStateException("chapters_testのoverride対象が本番chaptersへありません: " + override.getKey());
                    }
                    if (!"planned".equals(production.implementationStatus())) {
                        throw new IllegalStateException("chapters_testはplanned章だけをoverrideできます（playable本番章を勝手に変えない）: " + override.getKey());
                    }
                    // overrideは章が宣言するverification.suitesへ選ばれたsuiteが含まれるときだけ効く。
                    // 無関係なsuite（例：vs11の本番schema検証）ではplannedのまま見え、test fixtureはsuite境界を越えない。
                    java.util.List<String> declaredSuites = override.getValue().verification().suites();
                    boolean activeForSuite = selectedSuite.isPresent()
                            && ("all".equals(selectedSuite.orElseThrow()) || declaredSuites.contains(selectedSuite.orElseThrow()));
                    if (!activeForSuite) {
                        continue;
                    }
                    chapters.put(override.getKey(), override.getValue());
                    testChapterOverrides++;
                }
                chapters = Map.copyOf(chapters);
            }
            validateChapters(chapters, reefLayouts, placements);
            Map<ResourceLocation, PreviewPageDefinition> previewPages = decode(
                    prepared.raw().getOrDefault("preview_pages", Map.of()), PreviewPageDefinition.CODEC);
            validatePreviewPages(previewPages, chapters);
            validateLorePages(lorePages);
            Map<ResourceLocation, ContentDefinitions.LootTableDefinition> lootTables = decode(
                    prepared.raw().getOrDefault("loot_tables", Map.of()), ContentDefinitions.LootTableDefinition.CODEC);
            validateLootTables(lootTables, placements, chapters, lorePages);
            ChapterAffinityRulesDefinition affinityRules = decode(
                    prepared.raw().getOrDefault("chapter_affinity_rules", Map.of()), ChapterAffinityRulesDefinition.CODEC)
                    .getOrDefault(ResourceLocation.fromNamespaceAndPath("understory", "chapter_affinity_rules"),
                            new ChapterAffinityRulesDefinition(0, List.of(), Map.of()));
            validateAffinityRules(affinityRules, reefLayouts, chapters);
            ChapterFogRulesDefinition fogRules = decode(
                    prepared.raw().getOrDefault("chapter_fog_rules", Map.of()), ChapterFogRulesDefinition.CODEC)
                    .getOrDefault(ResourceLocation.fromNamespaceAndPath("understory", "chapter_fog_rules"),
                            new ChapterFogRulesDefinition(0, Map.of()));
            validateFogRules(fogRules, reefLayouts, chapters);
            ContentData loaded = new ContentData(
                    chapters,
                    lorePages,
                    previewPages,
                    decode(prepared.raw().getOrDefault("mob_stats", Map.of()), MobStatsDefinition.CODEC),
                    decode(prepared.raw().getOrDefault("guidance_channels", Map.of()), GuidanceChannelDefinition.CODEC),
                    decode(prepared.raw().getOrDefault("portable_containers", Map.of()), PortableContainerDefinition.CODEC),
                    placements,
                    reefLayouts,
                    structureTemplates,
                    lootTables,
                    affinityRules,
                    fogRules,
                    PlacementIndex.build(placements, reefLayouts));
            data = loaded;
            TheUnderstory.LOGGER.info(
                    "[UnderstoryContent] loaded: chapters={} lorePages={} mobStats={} guidance={} portableContainers={} placements={} reefLayouts={} testChapterOverrides={}",
                    loaded.chapters().size(), loaded.lorePages().size(), loaded.mobStats().size(),
                    loaded.guidanceChannels().size(), loaded.portableContainers().size(), loaded.placements().size(), loaded.reefLayouts().size(),
                    testChapterOverrides);
            TheUnderstory.LOGGER.info("[UnderstoryContent] structureTemplates={} testPlacements={} testPlacementSuite={}",
                    loaded.structureTemplates().size(), testPlacementRaw.size(),
                    TestPlacementActivation.activeSuite().orElse("none"));
        }


        /**
         * HG-0108f：loot tableの正典構造（N-ECO-301〜305）をload failで担保する。
         * 固定枠3〜4・レア枠のtier/tier比・ガラクタ枠1〜2・結末の欠片の混入禁止・
         * 配置参照の整合（detour箱だけ30%、owner一致、loot_chestは必ず参照を持つ）。
         */
        private static void validateLootTables(
                Map<ResourceLocation, ContentDefinitions.LootTableDefinition> lootTables,
                Map<ResourceLocation, PlacementDefinition> placements,
                Map<ResourceLocation, ChapterDefinition> chapters,
                Map<ResourceLocation, LorePageDefinition> lorePages) {
            // 結末の欠片＝章endingのfragment_lore_idsが指すloreのsalvage item。どの枠へも入れない。
            Set<String> endingFragmentItems = new HashSet<>();
            for (ChapterDefinition chapter : chapters.values()) {
                if (chapter.ending().isEmpty()) {
                    continue;
                }
                for (String loreId : chapter.ending().get().fragmentLoreIds()) {
                    LorePageDefinition lore = lorePages.get(ResourceLocation.parse(loreId));
                    if (lore != null && !lore.salvageItemId().isEmpty()) {
                        endingFragmentItems.add(lore.salvageItemId());
                    }
                }
            }
            Set<String> tiers = Set.of("keepsake_tool", "treasure_material", "rare_lore");
            for (Map.Entry<ResourceLocation, ContentDefinitions.LootTableDefinition> entry : lootTables.entrySet()) {
                ContentDefinitions.LootTableDefinition table = entry.getValue();
                if (table.fixedSlots().size() < 3 || table.fixedSlots().size() > 4) {
                    throw new IllegalStateException("loot tableの固定枠は3〜4スロットです（N-ECO-301）: " + entry.getKey());
                }
                if (table.junkSlotMin() < 1 || table.junkSlotMax() > 2 || table.junkSlotMin() > table.junkSlotMax()) {
                    throw new IllegalStateException("loot tableのガラクタ枠は1〜2スロットです（N-ECO-301）: " + entry.getKey());
                }
                if (table.junkPool().isEmpty()) {
                    throw new IllegalStateException("loot tableのガラクタpoolが空です: " + entry.getKey());
                }
                double chance = table.rareSlot().chance();
                if (chance != 0.15D && chance != 0.30D) {
                    throw new IllegalStateException("レア枠の出現率は15%か30%だけです（N-ECO-303）: " + entry.getKey());
                }
                if (table.rareSlot().pool().isEmpty()) {
                    throw new IllegalStateException("レア枠のpoolが空です: " + entry.getKey());
                }
                int keepsake = 0;
                int treasure = 0;
                int loreWeight = 0;
                for (ContentDefinitions.LootTableDefinition.RareEntry rare : table.rareSlot().pool()) {
                    if (!tiers.contains(rare.tier())) {
                        throw new IllegalStateException("レア枠tierが不正です: " + entry.getKey() + " tier=" + rare.tier());
                    }
                    if (rare.weight() <= 0) {
                        throw new IllegalStateException("レア枠weightは正数です: " + entry.getKey());
                    }
                    if ("keepsake_tool".equals(rare.tier())) {
                        keepsake += rare.weight();
                    } else if ("treasure_material".equals(rare.tier())) {
                        treasure += rare.weight();
                    } else {
                        loreWeight += rare.weight();
                    }
                }
                int total = keepsake + treasure + loreWeight;
                // 正典の内容比（50/35/15）をweight合算の比として担保する。多少の丸めは許す。
                if (Math.abs(keepsake * 100.0D / total - 50.0D) > 1.0D
                        || Math.abs(treasure * 100.0D / total - 35.0D) > 1.0D
                        || Math.abs(loreWeight * 100.0D / total - 15.0D) > 1.0D) {
                    throw new IllegalStateException("レア枠の内容比は50/35/15です（N-ECO-304）: " + entry.getKey());
                }
                for (ContentDefinitions.LootTableDefinition.LootSlot slot : table.fixedSlots()) {
                    if (endingFragmentItems.contains(slot.item())) {
                        throw new IllegalStateException("結末の欠片を宝箱へ入れられません（N-ECO-305）: " + entry.getKey() + " item=" + slot.item());
                    }
                    if (slot.minCount() < 1 || slot.maxCount() < slot.minCount()) {
                        throw new IllegalStateException("loot slotの個数レンジが不正です: " + entry.getKey());
                    }
                }
                for (ContentDefinitions.LootTableDefinition.RareEntry rare : table.rareSlot().pool()) {
                    if (endingFragmentItems.contains(rare.item())) {
                        throw new IllegalStateException("結末の欠片を宝箱へ入れられません（N-ECO-305）: " + entry.getKey() + " item=" + rare.item());
                    }
                }
            }
            // 配置側の参照整合：loot_chestは参照必須・参照先存在・owner一致・detourと確率の対応。
            for (Map.Entry<ResourceLocation, PlacementDefinition> placementEntry : placements.entrySet()) {
                PlacementDefinition placement = placementEntry.getValue();
                if (!"loot_chest".equals(placement.type())) {
                    if (placement.lootTable().isPresent()) {
                        throw new IllegalStateException("loot_chest以外へloot_tableを置けません: " + placementEntry.getKey());
                    }
                    continue;
                }
                if (placement.lootTable().isEmpty()) {
                    throw new IllegalStateException("loot_chestへloot_table参照が必要です: " + placementEntry.getKey());
                }
                ResourceLocation tableId = ResourceLocation.parse(placement.lootTable().orElseThrow());
                ContentDefinitions.LootTableDefinition table = lootTables.get(tableId);
                if (table == null) {
                    throw new IllegalStateException("loot_chestが参照するloot tableがありません: " + placementEntry.getKey() + " table=" + tableId);
                }
                if (!table.contentOwner().equals(placement.contentOwner())) {
                    throw new IllegalStateException("loot tableと配置のcontent_ownerが一致しません: " + placementEntry.getKey());
                }
                double chance = table.rareSlot().chance();
                if (placement.detour() && chance != 0.30D) {
                    throw new IllegalStateException("寄り道の箱はレア30%のtableを参照します（N-ECO-303）: " + placementEntry.getKey());
                }
                if (!placement.detour() && chance != 0.15D) {
                    throw new IllegalStateException("本線の箱はレア15%のtableを参照します（N-ECO-303）: " + placementEntry.getKey());
                }
            }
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

        private static void validateChapters(
                Map<ResourceLocation, ChapterDefinition> chapters,
                Map<ResourceLocation, ReefLayoutDefinition> reefLayouts,
                Map<ResourceLocation, PlacementDefinition> placements) {
            Set<String> implementationStatuses = Set.of("playable", "planned", "test");
            Set<String> progressionKinds = Set.of("fixed", "free_order", "unlock_after_free", "final");
            Set<String> narrativeForms = Set.of("picture_book", "letter", "play", "journal", "poem", "design_document");
            for (Map.Entry<ResourceLocation, ChapterDefinition> entry : chapters.entrySet()) {
                ChapterDefinition chapter = entry.getValue();
                if (chapter.schemaVersion() != 2) {
                    throw new IllegalStateException("章schema_version=2が必要です: " + entry.getKey());
                }
                if (!chapter.canonicalId().equals(entry.getKey().getPath())) {
                    throw new IllegalStateException("章canonical_idとファイルIDが一致しません: " + entry.getKey());
                }
                if (!implementationStatuses.contains(chapter.implementationStatus())) {
                    throw new IllegalStateException("章implementation_statusが不正です: " + entry.getKey());
                }
                if (!progressionKinds.contains(chapter.progression().kind())) {
                    throw new IllegalStateException("章progression.kindが不正です: " + entry.getKey());
                }
                if (!narrativeForms.contains(chapter.narrativeForm())) {
                    throw new IllegalStateException("章narrative_formが不正です: " + entry.getKey());
                }
                if (!chapter.primaryChannel().matches("C[1-8]")) {
                    throw new IllegalStateException("章primary_channelが不正です: " + entry.getKey());
                }
                if ("test".equals(chapter.implementationStatus())) {
                    throw new IllegalStateException("test章を本番chaptersへ置けません: " + entry.getKey());
                }
                if ("planned".equals(chapter.implementationStatus()) && chapter.ending().isPresent()) {
                    throw new IllegalStateException("planned章を未完成のplayable章扱いするendingを置けません: " + entry.getKey());
                }
                if ("playable".equals(chapter.implementationStatus()) && chapter.ending().isEmpty()) {
                    throw new IllegalStateException("playable章にはendingが必要です: " + entry.getKey());
                }
                for (String reefId : chapter.reefs()) {
                    requireResourceLocation(entry.getKey(), "reefs[]", reefId);
                    if (!reefLayouts.containsKey(ResourceLocation.parse(reefId))) {
                        throw new IllegalStateException("章が参照するreef layoutがありません: " + entry.getKey() + " reef=" + reefId);
                    }
                }
                chapter.rescuer().ifPresent(rescuer -> {
                    if (!rescuer.behavior().isEmpty() && !ContentRegistries.RESCUER_BEHAVIORS.contains(rescuer.behavior())) {
                        throw new IllegalStateException("rescuer behaviorがregistryへありません: " + entry.getKey() + " behavior=" + rescuer.behavior());
                    }
                    if ("playable".equals(chapter.implementationStatus())) {
                        if (rescuer.role().isEmpty() || !ContentRegistries.NPC_ROLES.contains(rescuer.role())) {
                            throw new IllegalStateException("playable章のrescuer roleがregistryへありません: " + entry.getKey() + " role=" + rescuer.role());
                        }
                        if (rescuer.behavior().isEmpty() || rescuer.sourcePlacement().isEmpty() || rescuer.destinationAnchor().isEmpty()) {
                            throw new IllegalStateException("playable章のrescuer behavior/source/destinationが不足しています: " + entry.getKey());
                        }
                        ResourceLocation sourcePlacement = ResourceLocation.tryParse(rescuer.sourcePlacement());
                        if (!rescuer.sourcePlacement().isEmpty() && (sourcePlacement == null || !placements.containsKey(sourcePlacement))) {
                            throw new IllegalStateException("rescuer source_placementを解決できません: " + entry.getKey() + " placement=" + rescuer.sourcePlacement());
                        }
                    }
                    if (!rescuer.homeStructure().isEmpty() && !ContentRegistries.STRUCTURE_KINDS.contains(rescuer.homeStructure())) {
                        throw new IllegalStateException("rescuer home_structureがregistryへありません: " + entry.getKey() + " structure=" + rescuer.homeStructure());
                    }
                    rescuer.destinationAnchor().ifPresent(destination -> {
                        ReefLayoutDefinition reef = reefLayouts.get(ResourceLocation.tryParse(destination.reef()));
                        boolean resolved = reef != null && reef.anchors().stream().anyMatch(anchor -> anchor.name().equals(destination.name()));
                        if (!resolved) {
                            throw new IllegalStateException("rescuer destination_anchorを解決できません: " + entry.getKey() + " anchor=" + destination.reef() + "/" + destination.name());
                        }
                    });
                });
                chapter.ending().ifPresent(ending -> {
                    if (ending.fragmentCount() != ending.fragmentLoreIds().size()) {
                        throw new IllegalStateException("ending fragment数とlore参照件数が一致しません: " + entry.getKey());
                    }
                    if (ending.blackout().durationTicks() < 1 || ending.blackout().soundIntervalTicks() < 1
                            || ending.blackout().soundIntervalTicks() > ending.blackout().durationTicks()) {
                        throw new IllegalStateException("ending blackout ticksが不正です: " + entry.getKey());
                    }
                    java.util.Set<String> choiceIds = new java.util.HashSet<>();
                    ending.choices().forEach(choice -> choiceIds.add(choice.id()));
                    java.util.Set<String> effectIds = new java.util.HashSet<>();
                    chapter.effects().forEach(effect -> effectIds.add(effect.id()));
                    for (var effect : chapter.effects()) {
                        if (effect.targetChoices().isEmpty() || !choiceIds.containsAll(effect.targetChoices())) {
                            throw new IllegalStateException("effect target_choicesをending choicesへ解決できません: " + entry.getKey() + " effect=" + effect.id());
                        }
                        // 未登録typeはload fail——planned仮値のまま実行系へ流れないようにする（checklist D129）。
                        if (com.understory.chapter.effect.EndingEffectRegistry.handler(effect.type()).isEmpty()) {
                            throw new IllegalStateException("effect typeがregistryへ未登録です: " + entry.getKey() + " effect=" + effect.id() + " type=" + effect.type());
                        }
                        if (!effectIds.containsAll(effect.dependsOn())) {
                            throw new IllegalStateException("effect depends_onを同じ章のeffectへ解決できません: " + entry.getKey() + " effect=" + effect.id());
                        }
                    }
                });
            }
        }

        private static void validatePreviewPages(
                Map<ResourceLocation, PreviewPageDefinition> previewPages,
                Map<ResourceLocation, ChapterDefinition> chapters) {
            for (Map.Entry<ResourceLocation, PreviewPageDefinition> entry : previewPages.entrySet()) {
                PreviewPageDefinition preview = entry.getValue();
                ResourceLocation target = ResourceLocation.tryParse(preview.targetChapter());
                if (target == null || !chapters.containsKey(target)) {
                    throw new IllegalStateException("preview target章が未定義です: " + entry.getKey() + " target=" + preview.targetChapter());
                }
                if (!entry.getKey().equals(target)) {
                    throw new IllegalStateException("preview target章とファイルIDが一致しません: " + entry.getKey() + " target=" + target);
                }
                if ("non_text_sound".equals(preview.textForm()) && (preview.soundCue().isEmpty() || !preview.voiceFragment().isEmpty())) {
                    throw new IllegalStateException("non_text_sound previewにはsound_cueが必要で引用行を置けません: " + entry.getKey());
                }
                if ("all_hiragana".equals(preview.textForm()) && preview.pages().isEmpty()) {
                    throw new IllegalStateException("all_hiragana previewにはpagesが必要です: " + entry.getKey());
                }
                if (!preview.cue().isJsonObject()
                        || !preview.cue().getAsJsonObject().has("particle")
                        || !preview.cue().getAsJsonObject().has("strength")
                        || !preview.cue().getAsJsonObject().has("duration_ticks")) {
                    throw new IllegalStateException("preview cueにparticle/strength/duration_ticksが必要です: " + entry.getKey());
                }
                var cue = preview.cue().getAsJsonObject();
                if (!Set.of("気配", "示唆", "明示").contains(cue.get("strength").getAsString())
                        || cue.get("duration_ticks").getAsInt() < 1
                        || preview.palette().isEmpty() || preview.scene().isEmpty()) {
                    throw new IllegalStateException("preview palette/scene/cue値が不正です: " + entry.getKey());
                }
                if (preview.canonicalTextIds().isEmpty()) {
                    throw new IllegalStateException("preview canonical_text_idsが空です: " + entry.getKey());
                }
                if (!Set.of("normal", "non_text_sound", "all_hiragana").contains(preview.textForm())) {
                    throw new IllegalStateException("preview text_formが不正です: " + entry.getKey());
                }
                if (!Set.of("planned", "ready").contains(preview.illustration().assetState())) {
                    throw new IllegalStateException("preview illustration asset_stateが不正です: " + entry.getKey());
                }
            }
        }

        private static void validateLorePages(Map<ResourceLocation, LorePageDefinition> lorePages) {
            for (Map.Entry<ResourceLocation, LorePageDefinition> entry : lorePages.entrySet()) {
                if (!isKnownContentOwner(entry.getValue().contentOwner())) {
                    throw new IllegalStateException("loreのcontent_ownerが不正です: " + entry.getKey() + " owner=" + entry.getValue().contentOwner());
                }
            }
        }

        private static boolean isKnownContentOwner(String owner) {
            return "prologue".equals(owner) || "shared".equals(owner) || "test".equals(owner)
                    || "final_seat".equals(owner) || owner.matches("chapter0[1-5]_[a-z0-9_]+");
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

        /** C2-01：slice layoutのbiome/地表材/地形featureを起動時validationで担保する。 */
        private static void validateReefLayouts(Map<ResourceLocation, ReefLayoutDefinition> reefLayouts) {
            Set<String> featureTypes = Set.of("path", "ellipse_flat", "ellipse_rise", "basin");
            for (Map.Entry<ResourceLocation, ReefLayoutDefinition> entry : reefLayouts.entrySet()) {
                ReefLayoutDefinition layout = entry.getValue();
                if (!"slice_layout".equals(layout.generationStatus())) {
                    continue;
                }
                String biome = layout.terrain().biome();
                ResourceLocation biomeId = ResourceLocation.tryParse(biome);
                if (biomeId == null || !"understory".equals(biomeId.getNamespace())
                        || !UnderstoryBiomes.LAYOUT_BIOME_PATHS.contains(biomeId.getPath())) {
                    throw new IllegalStateException("slice layoutのterrain.biomeが未登録です: " + entry.getKey() + " biome=" + biome);
                }
                validateSurface(entry.getKey(), layout.terrain().surface());
                if (!layout.terrain().features().isEmpty() && layout.terrain().navigationReef().isEmpty()) {
                    throw new IllegalStateException("地形featureを持つlayoutにはnavigation_reefが必要です: " + entry.getKey());
                }
                for (TerrainFeature feature : layout.terrain().features()) {
                    if (!featureTypes.contains(feature.type())) {
                        throw new IllegalStateException("未知のterrain feature typeです: " + entry.getKey() + " type=" + feature.type());
                    }
                    if (!Double.isFinite(feature.strength()) || feature.strength() <= 0.0
                            || !Double.isFinite(feature.noise()) || feature.noise() < 0.0
                            || !Double.isFinite(feature.heightOffset())) {
                        throw new IllegalStateException("terrain featureのstrength/noise/height_offsetが不正です: " + entry.getKey());
                    }
                    if ("path".equals(feature.type())) {
                        if (feature.route().isEmpty() || feature.coreWidth() <= 0.0
                                || feature.edgeWidth() < feature.coreWidth()) {
                            throw new IllegalStateException("path terrain featureのroute/core_width/edge_widthが不正です: " + entry.getKey());
                        }
                        continue;
                    }
                    if (feature.anchor().isEmpty() || layout.anchor(feature.anchor()) == null) {
                        throw new IllegalStateException("terrain featureが未知anchorを参照しています: " + entry.getKey() + " anchor=" + feature.anchor());
                    }
                    if (feature.radiusX() <= 0.0 || feature.radiusZ() <= 0.0) {
                        throw new IllegalStateException("ellipse/basin terrain featureのradiusが不正です: " + entry.getKey());
                    }
                    if ("ellipse_rise".equals(feature.type()) && feature.heightDelta() <= 0.0) {
                        throw new IllegalStateException("ellipse_riseには正のheight_deltaが必要です: " + entry.getKey());
                    }
                    if ("basin".equals(feature.type()) && feature.depth() <= 0.0) {
                        throw new IllegalStateException("basinには正のdepthが必要です: " + entry.getKey());
                    }
                }
            }
        }

        private static void validateSurface(ResourceLocation layoutId, SurfaceParameters surface) {
            for (Map.Entry<String, java.util.List<WeightedBlock>> material : surface.materials().entrySet()) {
                if (material.getValue().isEmpty()) {
                    throw new IllegalStateException("surface materialが空です: " + layoutId + " key=" + material.getKey());
                }
                for (WeightedBlock block : material.getValue()) {
                    ResourceLocation blockId = ResourceLocation.tryParse(block.block());
                    if (blockId == null || !BuiltInRegistries.BLOCK.containsKey(blockId)) {
                        throw new IllegalStateException("surface materialのblock IDがregistryへありません: " + layoutId
                                + " key=" + material.getKey() + " block=" + block.block());
                    }
                    if (block.weight() <= 0) {
                        throw new IllegalStateException("surface materialのweightは正数です: " + layoutId + " key=" + material.getKey());
                    }
                }
            }
            if (!surface.materials().containsKey(surface.subsurfaceLand())
                    || !surface.materials().containsKey(surface.subsurfaceUnderwater())) {
                throw new IllegalStateException("surfaceのsubsurface keyがmaterialsへありません: " + layoutId);
            }
        }

        public static void validatePlacements(
                Map<ResourceLocation, PlacementDefinition> placements,
                Map<ResourceLocation, LorePageDefinition> lorePages,
                Map<ResourceLocation, ReefLayoutDefinition> reefLayouts) {
            Set<String> layers = Set.of("world_unique", "individual", "shared_origin", "personal_instance");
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
                boolean sealedLetter = "sealed_letter".equals(placement.type());
                if (!salvageObject && !environmentText && !structure && !npc && !lootChest
                        && !moonlightStreak && !molderRoot && !waitingBeast && !sealedLetter) {
                    throw new IllegalStateException("配置 type が不正です: " + entry.getKey() + " type=" + placement.type());
                }
                if (!isKnownContentOwner(placement.contentOwner())) {
                    throw new IllegalStateException("配置のcontent_ownerが不正です: " + entry.getKey() + " owner=" + placement.contentOwner());
                }
                boolean testRootPlacement = entry.getKey().getPath().startsWith("test/");
                if (testRootPlacement != "test".equals(placement.contentOwner())) {
                    throw new IllegalStateException("配置のcontent_ownerがroot境界と一致しません: " + entry.getKey() + " owner=" + placement.contentOwner());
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
                    if (placement.subject().isEmpty() || !ContentRegistries.STRUCTURE_KINDS.contains(placement.subject().orElseThrow())) {
                        throw new IllegalStateException("structure の subject が未定義の構造種別です: " + entry.getKey());
                    }
                }
                if (npc) {
                    if (placement.subject().isEmpty() || !ContentRegistries.NPC_ROLES.contains(placement.subject().orElseThrow())) {
                        throw new IllegalStateException("npc の subject が未定義の役割です: " + entry.getKey());
                    }
                }
                if (sealedLetter) {
                    if (!"personal_instance".equals(placement.layer())) {
                        throw new IllegalStateException("sealed_letter の layer は personal_instance です: " + entry.getKey() + " layer=" + placement.layer());
                    }
                    if (!"understory:unread_letter".equals(placement.itemId())) {
                        throw new IllegalStateException("sealed_letter の item_id は understory:unread_letter です: " + entry.getKey());
                    }
                    if (placement.lorePageId().isPresent() || placement.targetUuid().isPresent() || placement.lootTable().isPresent()
                            || placement.text().isPresent() || placement.subject().isPresent()) {
                        throw new IllegalStateException("sealed_letter へ lore/target/loot/text/subject は置けません: " + entry.getKey());
                    }
                }
                if (salvageObject) {
                    if (!layers.contains(placement.layer())) {
                        throw new IllegalStateException("salvage_object の layer が不正です: " + entry.getKey() + " layer=" + placement.layer());
                    }
                    if ("individual".equals(placement.layer()) && placement.targetUuid().isEmpty()) {
                        throw new IllegalStateException("individual の salvage_object には target_uuid が必要です: " + entry.getKey());
                    }
                    if ("personal_instance".equals(placement.layer()) && placement.targetUuid().isPresent()) {
                        throw new IllegalStateException("personal_instance の salvage_object に target_uuid は使えません: " + entry.getKey());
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

        private static void validateAffinityRules(
                ChapterAffinityRulesDefinition definition,
                Map<ResourceLocation, ReefLayoutDefinition> reefLayouts,
                Map<ResourceLocation, ChapterDefinition> chapters) {
            if (definition.rules().isEmpty() && definition.destinations().isEmpty()) {
                return;
            }
            if (definition.schemaVersion() != 1) {
                throw new IllegalStateException("chapter_affinity_rulesのschema_versionは1です: " + definition.schemaVersion());
            }
            Set<String> ruleIds = new HashSet<>();
            for (ChapterAffinityRulesDefinition.AffinityRule rule : definition.rules()) {
                if (!ruleIds.add(rule.id())) {
                    throw new IllegalStateException("chapter_affinity_rulesのrule idが重複しています: " + rule.id());
                }
                if (!definition.destinations().containsKey(rule.destination())) {
                    throw new IllegalStateException("chapter_affinity_rulesのdestinationが未定義です: " + rule.destination());
                }
                boolean chapterKnown = chapters.values().stream().anyMatch(chapter -> chapter.canonicalId().equals(rule.chapter()));
                if (!chapterKnown) {
                    throw new IllegalStateException("chapter_affinity_rulesのchapterが未定義です: " + rule.chapter());
                }
                for (String itemId : rule.match().itemIds()) {
                    if (ResourceLocation.tryParse(itemId) == null) {
                        throw new IllegalStateException("chapter_affinity_rulesのitem_idがResourceLocationではありません: " + itemId);
                    }
                }
                for (String itemTag : rule.match().itemTags()) {
                    if (ResourceLocation.tryParse(itemTag) == null) {
                        throw new IllegalStateException("chapter_affinity_rulesのitem_tagがResourceLocationではありません: " + itemTag);
                    }
                }
            }
            for (Map.Entry<String, ChapterAffinityRulesDefinition.AffinityDestination> entry : definition.destinations().entrySet()) {
                ChapterAffinityRulesDefinition.AffinityDestination destination = entry.getValue();
                ReefLayoutDefinition reef = reefLayouts.get(ResourceLocation.tryParse(destination.reef()));
                if (reef == null) {
                    throw new IllegalStateException("chapter_affinity_rulesのreefが未定義です: " + entry.getKey() + " reef=" + destination.reef());
                }
                if (!Set.of("orchard", "path_corner", "stagnation").contains(destination.fallback())) {
                    throw new IllegalStateException("chapter_affinity_rulesのfallbackが不正です: " + entry.getKey() + " fallback=" + destination.fallback());
                }
                Set<String> slotIds = new HashSet<>();
                int guaranteeFirstCount = 0;
                for (ChapterAffinityRulesDefinition.AffinitySlot slot : destination.slots()) {
                    if (!slotIds.add(slot.id())) {
                        throw new IllegalStateException("chapter_affinity_rulesのslot idが重複しています: " + entry.getKey() + "/" + slot.id());
                    }
                    if (slot.weight() <= 0) {
                        throw new IllegalStateException("chapter_affinity_rulesのslot weightは1以上です: " + entry.getKey() + "/" + slot.id());
                    }
                    if (reef.anchor(slot.anchor()) == null) {
                        throw new IllegalStateException("chapter_affinity_rulesのslot anchorが未定義です: " + entry.getKey() + "/" + slot.anchor());
                    }
                    if (slot.capacityPerOwner() < 0 || slot.maxPerOwner() < 0) {
                        throw new IllegalStateException("chapter_affinity_rulesのslot容量は0以上です: " + entry.getKey() + "/" + slot.id());
                    }
                    if (slot.guaranteeFirst()) {
                        guaranteeFirstCount++;
                    }
                }
                if (slotIds.isEmpty()) {
                    throw new IllegalStateException("chapter_affinity_rulesのdestinationにはslotが必要です: " + entry.getKey());
                }
                if (guaranteeFirstCount > 1) {
                    throw new IllegalStateException("chapter_affinity_rulesのguarantee_firstはdestinationごとに1件までです: " + entry.getKey());
                }
            }
        }

        private static void validateFogRules(
                ChapterFogRulesDefinition definition,
                Map<ResourceLocation, ReefLayoutDefinition> reefLayouts,
                Map<ResourceLocation, ChapterDefinition> chapters) {
            if (definition.chapters().isEmpty()) {
                return;
            }
            if (definition.schemaVersion() != 1) {
                throw new IllegalStateException("chapter_fog_rulesのschema_versionは1です: " + definition.schemaVersion());
            }
            for (Map.Entry<String, ChapterFogRulesDefinition.FogChapter> entry : definition.chapters().entrySet()) {
                String chapterId = entry.getKey();
                ChapterFogRulesDefinition.FogChapter fog = entry.getValue();
                boolean chapterKnown = chapters.values().stream().anyMatch(chapter -> chapter.canonicalId().equals(chapterId));
                if (!chapterKnown) {
                    throw new IllegalStateException("chapter_fog_rulesのchapterが未定義です: " + chapterId);
                }
                ResourceLocation reefId = ResourceLocation.tryParse(fog.reef());
                if (reefId == null || !reefLayouts.containsKey(reefId)) {
                    throw new IllegalStateException("chapter_fog_rulesのreefが未定義です: " + chapterId + " reef=" + fog.reef());
                }
                if (fog.cellSize() != 16) {
                    throw new IllegalStateException("chapter_fog_rulesのcell_sizeは16です: " + chapterId);
                }
                // FogCellSyncPayloadは256cellまで。(2r+1)^2 <= 256 を満たす最大は7。
                if (fog.syncRadiusCells() < 1 || fog.syncRadiusCells() > 7) {
                    throw new IllegalStateException("chapter_fog_rulesのsync_radius_cellsは1〜7です: " + chapterId);
                }
                validateFogRect(chapterId, "active_region", fog.activeRegion());
                for (ChapterFogRulesDefinition.FogRect rect : fog.initialClearRegions()) {
                    validateFogRect(chapterId, "initial_clear_regions", rect);
                    requireInsideFogRect(chapterId, fog.activeRegion(), rect, "initial_clear_regions");
                    if (!hasFogCellCenter(rect, fog.cellSize())) {
                        throw new IllegalStateException("chapter_fog_rulesの初期clearはcell中心を1件以上含む必要があります: " + chapterId + "/" + rect.id());
                    }
                }
                for (ChapterFogRulesDefinition.FogDensityRegion region : fog.densityRegions()) {
                    validateFogRect(chapterId, "density_regions", new ChapterFogRulesDefinition.FogRect(region.id(), region.x(), region.z(), region.width(), region.length()));
                    requireInsideFogRect(chapterId, fog.activeRegion(), new ChapterFogRulesDefinition.FogRect(region.id(), region.x(), region.z(), region.width(), region.length()), "density_regions");
                    if (region.density() < 1 || region.density() > 3) {
                        throw new IllegalStateException("chapter_fog_rulesのdensityは1〜3です: " + chapterId + "/" + region.id());
                    }
                }
                int totalMaxGroups = 0;
                Set<String> spawnIds = new HashSet<>();
                for (ChapterFogRulesDefinition.FogSpawnZone zone : fog.spawnZones()) {
                    if (!spawnIds.add(zone.id())) {
                        throw new IllegalStateException("chapter_fog_rulesのspawn zone idが重複しています: " + chapterId + "/" + zone.id());
                    }
                    validateFogRect(chapterId, "spawn_zones", new ChapterFogRulesDefinition.FogRect(zone.id(), zone.x(), zone.z(), zone.width(), zone.length()));
                    requireInsideFogRect(chapterId, fog.activeRegion(), new ChapterFogRulesDefinition.FogRect(zone.id(), zone.x(), zone.z(), zone.width(), zone.length()), "spawn_zones");
                    if (zone.maxGroups() != 1) {
                        throw new IllegalStateException("chapter_fog_rulesのspawn zone max_groupsは現行1です: " + chapterId + "/" + zone.id());
                    }
                    totalMaxGroups += zone.maxGroups();
                }
                if (totalMaxGroups < 2 || totalMaxGroups > 4) {
                    throw new IllegalStateException("chapter_fog_rulesの同時spawn群は2〜4です: " + chapterId + " total=" + totalMaxGroups);
                }
                if (fog.renewableMaterials().isEmpty()) {
                    throw new IllegalStateException("chapter_fog_rulesのrenewable_materialsが空です: " + chapterId);
                }
                for (String itemId : fog.renewableMaterials()) {
                    if (ResourceLocation.tryParse(itemId) == null) {
                        throw new IllegalStateException("chapter_fog_rulesのrenewable materialがResourceLocationではありません: " + chapterId + " item=" + itemId);
                    }
                }
                ChapterFogRulesDefinition.FogMob mob = fog.mob();
                if (!"understory:unread_character".equals(mob.entityId())) {
                    throw new IllegalStateException("chapter_fog_rulesのmob entity_idは現行understory:unread_characterです: " + chapterId);
                }
                if (mob.hp() <= 0.0D || mob.groupMin() < 1 || mob.groupMax() < mob.groupMin()
                        || mob.molderGroupBonus() < 0 || mob.contactDamage() <= 0.0D
                        || mob.maxLandedLettersPerZone() < 1 || mob.respawnTicks() < 1 || mob.scanRadius() < 8) {
                    throw new IllegalStateException("chapter_fog_rulesのmob数値が不正です: " + chapterId);
                }
                if (mob.paperPieceDropChance() < 0.0D || mob.paperPieceDropChance() > 1.0D
                        || mob.unansweredLetterDropChance() < 0.0D || mob.unansweredLetterDropChance() > 1.0D) {
                    throw new IllegalStateException("chapter_fog_rulesのdrop率は0〜1です: " + chapterId);
                }
            }
        }

        private static boolean hasFogCellCenter(ChapterFogRulesDefinition.FogRect rect, int cellSize) {
            int half = cellSize / 2;
            int minCellX = Math.floorDiv(rect.x(), cellSize) - 1;
            int maxCellX = Math.floorDiv(rect.x() + rect.width() - 1, cellSize) + 1;
            int minCellZ = Math.floorDiv(rect.z(), cellSize) - 1;
            int maxCellZ = Math.floorDiv(rect.z() + rect.length() - 1, cellSize) + 1;
            for (int cellX = minCellX; cellX <= maxCellX; cellX++) {
                int centerX = cellX * cellSize + half;
                if (centerX < rect.x() || centerX >= rect.x() + rect.width()) {
                    continue;
                }
                for (int cellZ = minCellZ; cellZ <= maxCellZ; cellZ++) {
                    int centerZ = cellZ * cellSize + half;
                    if (centerZ >= rect.z() && centerZ < rect.z() + rect.length()) {
                        return true;
                    }
                }
            }
            return false;
        }

        private static void validateFogRect(String chapterId, String field, ChapterFogRulesDefinition.FogRect rect) {
            if (rect.width() <= 0 || rect.length() <= 0) {
                throw new IllegalStateException("chapter_fog_rulesの矩形サイズは正数です: " + chapterId + " " + field + "/" + rect.id());
            }
        }

        private static void requireInsideFogRect(
                String chapterId,
                ChapterFogRulesDefinition.FogRect outer,
                ChapterFogRulesDefinition.FogRect inner,
                String field) {
            boolean inside = inner.x() >= outer.x() && inner.z() >= outer.z()
                    && inner.x() + inner.width() <= outer.x() + outer.width()
                    && inner.z() + inner.length() <= outer.z() + outer.length();
            if (!inside) {
                throw new IllegalStateException("chapter_fog_rulesの矩形がactive_region外へ出ています: " + chapterId + " " + field + "/" + inner.id());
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
