package com.understory.content;

import com.google.gson.JsonElement;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.UUIDUtil;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * VS-11：章量産のための静的コンテンツ定義スキーマ。
 * これらは「世界にどんな章・頁・数値・導線があるか」の定義であり、
 * プレイヤーが取得したか等の動的状態は含めない（取得状態は個別層 PlayerDiscards）。
 */
public final class ContentDefinitions {
    private ContentDefinitions() {
    }

    private static final Codec<JsonElement> JSON_CODEC = Codec.PASSTHROUGH.xmap(
            dynamic -> dynamic.convert(JsonOps.INSTANCE).getValue(),
            json -> new Dynamic<>(JsonOps.INSTANCE, json));

    /** HG-0108a：章量産 schema v2。進行骨格だけを宣言し、章固有AI/地形はadapter/effect側へ逃がす。 */
    public record ChapterDefinition(
            int schemaVersion,
            String implementationStatus,
            String canonicalId,
            Progression progression,
            String narrativeForm,
            String displayName,
            String primaryChannel,
            List<String> reefs,
            List<String> placeSequence,
            Optional<BossDefinition> boss,
            Optional<RescuerDefinition> rescuer,
            Optional<EndingDefinition> ending,
            List<EffectDefinition> effects,
            Optional<PostClearDefinition> postClear,
            ContentMetricsDefinition contentMetrics,
            VerificationDefinition verification) {
        public static final Codec<ChapterDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.optionalFieldOf("schema_version", 2).forGetter(ChapterDefinition::schemaVersion),
                Codec.STRING.fieldOf("implementation_status").forGetter(ChapterDefinition::implementationStatus),
                Codec.STRING.fieldOf("canonical_id").forGetter(ChapterDefinition::canonicalId),
                Progression.CODEC.fieldOf("progression").forGetter(ChapterDefinition::progression),
                Codec.STRING.fieldOf("narrative_form").forGetter(ChapterDefinition::narrativeForm),
                Codec.STRING.optionalFieldOf("display_name", "").forGetter(ChapterDefinition::displayName),
                Codec.STRING.fieldOf("primary_channel").forGetter(ChapterDefinition::primaryChannel),
                Codec.STRING.listOf().optionalFieldOf("reefs", List.of()).forGetter(ChapterDefinition::reefs),
                Codec.STRING.listOf().optionalFieldOf("place_sequence", List.of()).forGetter(ChapterDefinition::placeSequence),
                BossDefinition.CODEC.optionalFieldOf("boss").forGetter(ChapterDefinition::boss),
                RescuerDefinition.CODEC.optionalFieldOf("rescuer").forGetter(ChapterDefinition::rescuer),
                EndingDefinition.CODEC.optionalFieldOf("ending").forGetter(ChapterDefinition::ending),
                EffectDefinition.CODEC.listOf().optionalFieldOf("effects", List.of()).forGetter(ChapterDefinition::effects),
                PostClearDefinition.CODEC.optionalFieldOf("post_clear").forGetter(ChapterDefinition::postClear),
                ContentMetricsDefinition.CODEC.optionalFieldOf("content_metrics", new ContentMetricsDefinition(List.of())).forGetter(ChapterDefinition::contentMetrics),
                VerificationDefinition.CODEC.optionalFieldOf("verification", new VerificationDefinition(List.of(), List.of(), List.of(), "")).forGetter(ChapterDefinition::verification)
        ).apply(instance, ChapterDefinition::new));

        /** 旧consumer向けの読み替え。schema v2の正本は ending.choices 側のrich definition。 */
        public List<String> endingChoices() {
            return ending.map(value -> value.choices().stream().map(EndingChoiceDefinition::id).toList()).orElse(List.of());
        }
    }

    public record Progression(String kind, int order) {
        public static final Codec<Progression> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("kind").forGetter(Progression::kind),
                Codec.INT.fieldOf("order").forGetter(Progression::order)
        ).apply(instance, Progression::new));
    }

    public record AnchorReference(String reef, String name) {
        public static final Codec<AnchorReference> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("reef").forGetter(AnchorReference::reef),
                Codec.STRING.fieldOf("name").forGetter(AnchorReference::name)
        ).apply(instance, AnchorReference::new));
    }

    public record BossDefinition(String adapter, String entityId, Optional<AnchorReference> arenaAnchor, String completionEvent) {
        public static final Codec<BossDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("adapter").forGetter(BossDefinition::adapter),
                Codec.STRING.fieldOf("entity_id").forGetter(BossDefinition::entityId),
                AnchorReference.CODEC.optionalFieldOf("arena_anchor").forGetter(BossDefinition::arenaAnchor),
                Codec.STRING.optionalFieldOf("completion_event", "victory").forGetter(BossDefinition::completionEvent)
        ).apply(instance, BossDefinition::new));
    }

    public record RescuerDefinition(
            String id,
            String displayName,
            String role,
            String behavior,
            String sourcePlacement,
            String homeStructure,
            Optional<AnchorReference> destinationAnchor) {
        public static final Codec<RescuerDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("id").forGetter(RescuerDefinition::id),
                Codec.STRING.fieldOf("display_name").forGetter(RescuerDefinition::displayName),
                Codec.STRING.optionalFieldOf("role", "").forGetter(RescuerDefinition::role),
                Codec.STRING.optionalFieldOf("behavior", "").forGetter(RescuerDefinition::behavior),
                Codec.STRING.optionalFieldOf("source_placement", "").forGetter(RescuerDefinition::sourcePlacement),
                Codec.STRING.optionalFieldOf("home_structure", "").forGetter(RescuerDefinition::homeStructure),
                AnchorReference.CODEC.optionalFieldOf("destination_anchor").forGetter(RescuerDefinition::destinationAnchor)
        ).apply(instance, RescuerDefinition::new));
    }

    public record EndingDefinition(
            int fragmentCount,
            List<String> fragmentLoreIds,
            BlackoutDefinition blackout,
            FinalPageDefinition finalPage,
            List<EndingChoiceDefinition> choices) {
        public static final Codec<EndingDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.fieldOf("fragment_count").forGetter(EndingDefinition::fragmentCount),
                Codec.STRING.listOf().optionalFieldOf("fragment_lore_ids", List.of()).forGetter(EndingDefinition::fragmentLoreIds),
                BlackoutDefinition.CODEC.optionalFieldOf("blackout", new BlackoutDefinition(200, 40)).forGetter(EndingDefinition::blackout),
                FinalPageDefinition.CODEC.fieldOf("final_page").forGetter(EndingDefinition::finalPage),
                EndingChoiceDefinition.CODEC.listOf().fieldOf("choices").forGetter(EndingDefinition::choices)
        ).apply(instance, EndingDefinition::new));
    }

    public record BlackoutDefinition(int durationTicks, int soundIntervalTicks) {
        public static final Codec<BlackoutDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.fieldOf("duration_ticks").forGetter(BlackoutDefinition::durationTicks),
                Codec.INT.optionalFieldOf("sound_interval_ticks", 40).forGetter(BlackoutDefinition::soundIntervalTicks)
        ).apply(instance, BlackoutDefinition::new));
    }

    public record FinalPageDefinition(String itemId, String title, String bindTarget) {
        public static final Codec<FinalPageDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("item_id").forGetter(FinalPageDefinition::itemId),
                Codec.STRING.fieldOf("title").forGetter(FinalPageDefinition::title),
                Codec.STRING.fieldOf("bind_target").forGetter(FinalPageDefinition::bindTarget)
        ).apply(instance, FinalPageDefinition::new));
    }

    public record EndingChoiceDefinition(
            String id,
            String label,
            String axis,
            String canonicalTextId,
            String recordMainLine,
            List<String> bodyPages,
            String unchosenEcho,
            JsonElement visual,
            List<String> effects,
            String hint) {
        public static final Codec<EndingChoiceDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("id").forGetter(EndingChoiceDefinition::id),
                Codec.STRING.fieldOf("label").forGetter(EndingChoiceDefinition::label),
                Codec.STRING.fieldOf("axis").forGetter(EndingChoiceDefinition::axis),
                Codec.STRING.fieldOf("canonical_text_id").forGetter(EndingChoiceDefinition::canonicalTextId),
                Codec.STRING.fieldOf("record_main_line").forGetter(EndingChoiceDefinition::recordMainLine),
                Codec.STRING.listOf().fieldOf("body_pages").forGetter(EndingChoiceDefinition::bodyPages),
                Codec.STRING.fieldOf("unchosen_echo").forGetter(EndingChoiceDefinition::unchosenEcho),
                JSON_CODEC.optionalFieldOf("visual", new com.google.gson.JsonObject()).forGetter(EndingChoiceDefinition::visual),
                Codec.STRING.listOf().optionalFieldOf("effects", List.of()).forGetter(EndingChoiceDefinition::effects),
                Codec.STRING.optionalFieldOf("hint", "").forGetter(EndingChoiceDefinition::hint)
        ).apply(instance, EndingChoiceDefinition::new));
    }

    public record EffectDefinition(
            String id,
            String type,
            int schemaVersion,
            List<String> targetChoices,
            List<String> dependsOn,
            JsonElement config) {
        public static final Codec<EffectDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("id").forGetter(EffectDefinition::id),
                Codec.STRING.fieldOf("type").forGetter(EffectDefinition::type),
                Codec.INT.optionalFieldOf("schema_version", 1).forGetter(EffectDefinition::schemaVersion),
                Codec.STRING.listOf().optionalFieldOf("target_choices", List.of()).forGetter(EffectDefinition::targetChoices),
                Codec.STRING.listOf().optionalFieldOf("depends_on", List.of()).forGetter(EffectDefinition::dependsOn),
                JSON_CODEC.optionalFieldOf("config", new com.google.gson.JsonObject()).forGetter(EffectDefinition::config)
        ).apply(instance, EffectDefinition::new));
    }

    public record PostClearDefinition(
            JsonElement arrivalVisual,
            JsonElement measurementHooks,
            List<VillageReportTemplateDefinition> villageReportTemplates) {
        public static final Codec<PostClearDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                JSON_CODEC.optionalFieldOf("arrival_visual", new com.google.gson.JsonObject()).forGetter(PostClearDefinition::arrivalVisual),
                JSON_CODEC.optionalFieldOf("measurement_hooks", new com.google.gson.JsonObject()).forGetter(PostClearDefinition::measurementHooks),
                VillageReportTemplateDefinition.CODEC.listOf().optionalFieldOf("village_report_templates", List.of()).forGetter(PostClearDefinition::villageReportTemplates)
        ).apply(instance, PostClearDefinition::new));
    }

    public record VillageReportTemplateDefinition(
            String id,
            String canonicalTextId,
            String frameTextId,
            String trigger,
            String issueLabel,
            String headline,
            List<String> bodyPages,
            List<String> publishTargets,
            VillageReportFrameDefinition frame) {
        public static final Codec<VillageReportTemplateDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("id").forGetter(VillageReportTemplateDefinition::id),
                Codec.STRING.fieldOf("canonical_text_id").forGetter(VillageReportTemplateDefinition::canonicalTextId),
                Codec.STRING.fieldOf("frame_text_id").forGetter(VillageReportTemplateDefinition::frameTextId),
                Codec.STRING.fieldOf("trigger").forGetter(VillageReportTemplateDefinition::trigger),
                Codec.STRING.fieldOf("issue_label").forGetter(VillageReportTemplateDefinition::issueLabel),
                Codec.STRING.fieldOf("headline").forGetter(VillageReportTemplateDefinition::headline),
                Codec.STRING.listOf().optionalFieldOf("body_pages", List.of()).forGetter(VillageReportTemplateDefinition::bodyPages),
                Codec.STRING.listOf().optionalFieldOf("publish_targets", List.of()).forGetter(VillageReportTemplateDefinition::publishTargets),
                VillageReportFrameDefinition.CODEC.fieldOf("frame").forGetter(VillageReportTemplateDefinition::frame)
        ).apply(instance, VillageReportTemplateDefinition::new));
    }

    public record VillageReportFrameDefinition(
            String paperName,
            String issuer,
            String intro,
            List<String> sections,
            String closing) {
        public static final Codec<VillageReportFrameDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("paper_name").forGetter(VillageReportFrameDefinition::paperName),
                Codec.STRING.fieldOf("issuer").forGetter(VillageReportFrameDefinition::issuer),
                Codec.STRING.fieldOf("intro").forGetter(VillageReportFrameDefinition::intro),
                Codec.STRING.listOf().fieldOf("sections").forGetter(VillageReportFrameDefinition::sections),
                Codec.STRING.fieldOf("closing").forGetter(VillageReportFrameDefinition::closing)
        ).apply(instance, VillageReportFrameDefinition::new));
    }

    public record ContentMetricsDefinition(List<String> chapterItemIds) {
        public static final Codec<ContentMetricsDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.listOf().optionalFieldOf("chapter_item_ids", List.of()).forGetter(ContentMetricsDefinition::chapterItemIds)
        ).apply(instance, ContentMetricsDefinition::new));
    }

    public record VerificationDefinition(
            List<String> suites,
            List<String> fixtures,
            List<String> measurementTriggerFiles,
            String notes) {
        public static final Codec<VerificationDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.listOf().optionalFieldOf("suites", List.of()).forGetter(VerificationDefinition::suites),
                Codec.STRING.listOf().optionalFieldOf("fixtures", List.of()).forGetter(VerificationDefinition::fixtures),
                Codec.STRING.listOf().optionalFieldOf("measurement_trigger_files", List.of()).forGetter(VerificationDefinition::measurementTriggerFiles),
                Codec.STRING.optionalFieldOf("notes", "").forGetter(VerificationDefinition::notes)
        ).apply(instance, VerificationDefinition::new));
    }

    /** HG-0108a：target章ごとの予告頁定義。source chapterへ文言を複写しない。 */
    public record PreviewPageDefinition(
            String targetChapter,
            List<String> canonicalTextIds,
            String narratorLine,
            String voiceFragment,
            String baseVocabulary,
            List<String> pages,
            String textForm,
            String palette,
            String scene,
            JsonElement cue,
            Optional<String> soundCue,
            Optional<String> bindingNote,
            IllustrationDefinition illustration,
            List<PreviewConditionalVariant> conditionalVariants) {
        public static final Codec<PreviewPageDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("target_chapter").forGetter(PreviewPageDefinition::targetChapter),
                Codec.STRING.listOf().fieldOf("canonical_text_ids").forGetter(PreviewPageDefinition::canonicalTextIds),
                Codec.STRING.optionalFieldOf("narrator_line", "").forGetter(PreviewPageDefinition::narratorLine),
                Codec.STRING.optionalFieldOf("voice_fragment", "").forGetter(PreviewPageDefinition::voiceFragment),
                Codec.STRING.optionalFieldOf("base_vocabulary", "").forGetter(PreviewPageDefinition::baseVocabulary),
                Codec.STRING.listOf().optionalFieldOf("pages", List.of()).forGetter(PreviewPageDefinition::pages),
                Codec.STRING.fieldOf("text_form").forGetter(PreviewPageDefinition::textForm),
                Codec.STRING.optionalFieldOf("palette", "").forGetter(PreviewPageDefinition::palette),
                Codec.STRING.optionalFieldOf("scene", "").forGetter(PreviewPageDefinition::scene),
                JSON_CODEC.optionalFieldOf("cue", new com.google.gson.JsonObject()).forGetter(PreviewPageDefinition::cue),
                Codec.STRING.optionalFieldOf("sound_cue").forGetter(PreviewPageDefinition::soundCue),
                Codec.STRING.optionalFieldOf("binding_note").forGetter(PreviewPageDefinition::bindingNote),
                IllustrationDefinition.CODEC.fieldOf("illustration").forGetter(PreviewPageDefinition::illustration),
                PreviewConditionalVariant.CODEC.listOf().optionalFieldOf("conditional_variants", List.of()).forGetter(PreviewPageDefinition::conditionalVariants)
        ).apply(instance, PreviewPageDefinition::new));
    }

    public record IllustrationDefinition(String assetId, String assetState, Optional<String> edgeAssetId) {
        public static final Codec<IllustrationDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("asset_id").forGetter(IllustrationDefinition::assetId),
                Codec.STRING.fieldOf("asset_state").forGetter(IllustrationDefinition::assetState),
                Codec.STRING.optionalFieldOf("edge_asset_id").forGetter(IllustrationDefinition::edgeAssetId)
        ).apply(instance, IllustrationDefinition::new));
    }

    public record PreviewConditionalVariant(
            List<String> requiredLoreIds,
            String narratorLine,
            Optional<String> edgeAssetId) {
        public static final Codec<PreviewConditionalVariant> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.listOf().fieldOf("required_lore_ids").forGetter(PreviewConditionalVariant::requiredLoreIds),
                Codec.STRING.optionalFieldOf("narrator_line", "").forGetter(PreviewConditionalVariant::narratorLine),
                Codec.STRING.optionalFieldOf("edge_asset_id").forGetter(PreviewConditionalVariant::edgeAssetId)
        ).apply(instance, PreviewConditionalVariant::new));
    }

    public record LorePageDefinition(
            String salvageItemId,
            boolean originFlag,
            PageData pageData,
            String bindTarget,
            String contentOwner,
            java.util.Optional<String> canonId,
            java.util.Optional<String> readingForm) {
        public static final Codec<LorePageDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("salvage_item_id").forGetter(LorePageDefinition::salvageItemId),
                Codec.BOOL.fieldOf("origin_flag").forGetter(LorePageDefinition::originFlag),
                PageData.CODEC.fieldOf("page_data").forGetter(LorePageDefinition::pageData),
                Codec.STRING.fieldOf("bind_target").forGetter(LorePageDefinition::bindTarget),
                Codec.STRING.fieldOf("content_owner").forGetter(LorePageDefinition::contentOwner),
                // 正典トレーサビリティ（HG-0109a）——docs/52・64のTX-ID。実装→正典→検証を機械的に追うための紐。
                Codec.STRING.optionalFieldOf("canon_id").forGetter(LorePageDefinition::canonId),
                // MUS-05：reading BGMの形式解決（docs/80 §12.3）。additive optional——未指定時は
                // content_ownerが章ならその章のnarrative_formへ倒す。prologueは章formへ倒せないため明示値が必須。
                Codec.STRING.optionalFieldOf("reading_form").forGetter(LorePageDefinition::readingForm)
        ).apply(instance, LorePageDefinition::new));
    }

    public record PageData(String title, String body, List<String> pages, String pageType) {
        public static final Codec<PageData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("title").forGetter(PageData::title),
                Codec.STRING.optionalFieldOf("body", "").forGetter(PageData::body),
                Codec.STRING.listOf().optionalFieldOf("pages", List.of()).forGetter(PageData::pages),
                Codec.STRING.fieldOf("page_type").forGetter(PageData::pageType)
        ).apply(instance, PageData::new));
    }

    public record MobStatsDefinition(
            String entityId,
            double hp,
            double multiplayerCoefficient,
            List<Double> phaseThresholds,
            List<String> rewards) {
        public static final Codec<MobStatsDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("entity_id").forGetter(MobStatsDefinition::entityId),
                Codec.DOUBLE.fieldOf("hp").forGetter(MobStatsDefinition::hp),
                Codec.DOUBLE.fieldOf("multiplayer_coefficient").forGetter(MobStatsDefinition::multiplayerCoefficient),
                Codec.DOUBLE.listOf().fieldOf("phase_thresholds").forGetter(MobStatsDefinition::phaseThresholds),
                Codec.STRING.listOf().fieldOf("rewards").forGetter(MobStatsDefinition::rewards)
        ).apply(instance, MobStatsDefinition::new));
    }

    /** docs/45/04 §3.1-3.2 のチャネル割当を機械検査可能にする宣言形。 */
    public record GuidanceChannelDefinition(
            String importance,
            String strength,
            List<String> primaryChannels,
            List<String> secondaryChannels) {
        public static final Codec<GuidanceChannelDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("importance").forGetter(GuidanceChannelDefinition::importance),
                Codec.STRING.fieldOf("strength").forGetter(GuidanceChannelDefinition::strength),
                Codec.STRING.listOf().fieldOf("primary_channels").forGetter(GuidanceChannelDefinition::primaryChannels),
                Codec.STRING.listOf().fieldOf("secondary_channels").forGetter(GuidanceChannelDefinition::secondaryChannels)
        ).apply(instance, GuidanceChannelDefinition::new));
    }

    /** 携行品の静的容量定義。器中身の未登録・未加工判定はスタック内容の動的検査側で行う。 */
    public record PortableContainerDefinition(String itemId, int capacity) {
        public static final Codec<PortableContainerDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("item_id").forGetter(PortableContainerDefinition::itemId),
                Codec.INT.fieldOf("capacity").forGetter(PortableContainerDefinition::capacity)
        ).apply(instance, PortableContainerDefinition::new));
    }

    /** S2-06：構造kindとNBTテンプレート/運用地点を結ぶ量産定義。配置意味はplacement側へ残す。 */
    public record StructureTemplateDefinition(
            String kind,
            String template,
            String processor,
            String operationSite) {
        public static final Codec<StructureTemplateDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("kind").forGetter(StructureTemplateDefinition::kind),
                Codec.STRING.fieldOf("template").forGetter(StructureTemplateDefinition::template),
                Codec.STRING.optionalFieldOf("processor", "none").forGetter(StructureTemplateDefinition::processor),
                Codec.STRING.optionalFieldOf("operation_site", "").forGetter(StructureTemplateDefinition::operationSite)
        ).apply(instance, StructureTemplateDefinition::new));
    }

    /** VS-16：`salvage_object` 配置のアンカー参照。position か anchor のどちらか一方を使う。 */
    public record PlacementAnchor(String reef, String name, ReefLayoutDefinitions.Position offset) {
        public static final Codec<PlacementAnchor> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("reef").forGetter(PlacementAnchor::reef),
                Codec.STRING.fieldOf("name").forGetter(PlacementAnchor::name),
                ReefLayoutDefinitions.Position.CODEC.optionalFieldOf("offset", new ReefLayoutDefinitions.Position(0, 0, 0)).forGetter(PlacementAnchor::offset)
        ).apply(instance, PlacementAnchor::new));
    }

    /**
     * VS-16：コンテンツ配置層の最初の型 `salvage_object`。
     * 定点の世界一意品・個別層コピー・由来実体共有を同じ配置スキーマで宣言し、
     * 取得状態は配置データへ、ロア既読は個別層へ分ける。
     */
    public record PlacementDefinition(
            String type,
            String dimension,
            Optional<ReefLayoutDefinitions.Position> position,
            Optional<PlacementAnchor> anchor,
            String itemId,
            String layer,
            Optional<String> lorePageId,
            Optional<UUID> targetUuid,
            Optional<UUID> ownerUuid,
            String ownerName,
            String discardedLocation,
            String originType,
            String flavor,
            Optional<String> text,
            Optional<String> subject,
            String textStyle,
            Optional<String> verificationId,
            boolean verificationOnly,
            String contentOwner,
            Optional<String> lootTable,
            boolean detour) {
        private record PlacementCore(
                String type,
                String dimension,
                Optional<ReefLayoutDefinitions.Position> position,
                Optional<PlacementAnchor> anchor,
                String itemId,
                String layer,
                Optional<String> lorePageId,
                Optional<UUID> targetUuid,
                Optional<UUID> ownerUuid,
                String ownerName,
                String discardedLocation,
                String originType,
                String flavor,
                Optional<String> text,
                Optional<String> subject) {
        }

        private record PlacementTail(String textStyle, Optional<String> verificationId, boolean verificationOnly, String contentOwner,
                                     Optional<String> lootTable, boolean detour) {
        }

        private static final MapCodec<PlacementCore> CORE_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                Codec.STRING.fieldOf("type").forGetter(PlacementCore::type),
                Codec.STRING.optionalFieldOf("dimension", "understory:the_understory").forGetter(PlacementCore::dimension),
                ReefLayoutDefinitions.Position.CODEC.optionalFieldOf("position").forGetter(PlacementCore::position),
                PlacementAnchor.CODEC.optionalFieldOf("anchor").forGetter(PlacementCore::anchor),
                Codec.STRING.optionalFieldOf("item_id", "minecraft:paper").forGetter(PlacementCore::itemId),
                Codec.STRING.optionalFieldOf("layer", "world_unique").forGetter(PlacementCore::layer),
                Codec.STRING.optionalFieldOf("lore_page_id").forGetter(PlacementCore::lorePageId),
                UUIDUtil.STRING_CODEC.optionalFieldOf("target_uuid").forGetter(PlacementCore::targetUuid),
                UUIDUtil.STRING_CODEC.optionalFieldOf("owner_uuid").forGetter(PlacementCore::ownerUuid),
                Codec.STRING.optionalFieldOf("owner_name", "").forGetter(PlacementCore::ownerName),
                Codec.STRING.optionalFieldOf("discarded_location", "").forGetter(PlacementCore::discardedLocation),
                Codec.STRING.optionalFieldOf("origin_type", "").forGetter(PlacementCore::originType),
                Codec.STRING.optionalFieldOf("flavor", "").forGetter(PlacementCore::flavor),
                Codec.STRING.optionalFieldOf("text").forGetter(PlacementCore::text),
                Codec.STRING.optionalFieldOf("subject").forGetter(PlacementCore::subject)
        ).apply(instance, PlacementCore::new));

        private static final MapCodec<PlacementTail> TAIL_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
                Codec.STRING.optionalFieldOf("text_style", "normal").forGetter(PlacementTail::textStyle),
                Codec.STRING.optionalFieldOf("verification_id").forGetter(PlacementTail::verificationId),
                Codec.BOOL.optionalFieldOf("verification_only", false).forGetter(PlacementTail::verificationOnly),
                Codec.STRING.fieldOf("content_owner").forGetter(PlacementTail::contentOwner),
                Codec.STRING.optionalFieldOf("loot_table").forGetter(PlacementTail::lootTable),
                Codec.BOOL.optionalFieldOf("detour", false).forGetter(PlacementTail::detour)
        ).apply(instance, PlacementTail::new));

        /** 18項目はRecordCodecBuilderの上限を超えるため、同じ平坦JSONへ2つのMapCodecを重ねる。 */
        public static final Codec<PlacementDefinition> CODEC = Codec.mapPair(CORE_CODEC, TAIL_CODEC)
                .xmap(
                        pair -> merge(pair.getFirst(), pair.getSecond()),
                        placement -> Pair.of(splitCore(placement), new PlacementTail(placement.textStyle(), placement.verificationId(), placement.verificationOnly(), placement.contentOwner(), placement.lootTable(), placement.detour())))
                .codec();

        private static PlacementDefinition merge(PlacementCore core, PlacementTail tail) {
            return new PlacementDefinition(
                    core.type(), core.dimension(), core.position(), core.anchor(), core.itemId(), core.layer(),
                    core.lorePageId(), core.targetUuid(), core.ownerUuid(), core.ownerName(), core.discardedLocation(),
                    core.originType(), core.flavor(), core.text(), core.subject(), tail.textStyle(), tail.verificationId(), tail.verificationOnly(), tail.contentOwner(),
                    tail.lootTable(), tail.detour());
        }

        private static PlacementCore splitCore(PlacementDefinition placement) {
            return new PlacementCore(
                    placement.type(), placement.dimension(), placement.position(), placement.anchor(), placement.itemId(),
                    placement.layer(), placement.lorePageId(), placement.targetUuid(), placement.ownerUuid(), placement.ownerName(),
                    placement.discardedLocation(), placement.originType(), placement.flavor(), placement.text(), placement.subject());
        }
    }
    /**
     * HG-0108f：宝箱loot table。正典N-ECO-301〜305——固定枠3〜4・レア枠1・ガラクタ枠1〜2を
     * 構造として表す。レアpoolのweight比はtier（keepsake_tool 50%・treasure_material 35%・rare_lore 15%）の
     * 正典配分をそのまま重みへ写し、結末の欠片はいかなる枠にも入れない。
     */
    public record LootTableDefinition(
            String contentOwner,
            List<LootSlot> fixedSlots,
            RareSlot rareSlot,
            List<LootSlot> junkPool,
            int junkSlotMin,
            int junkSlotMax) {
        public record LootSlot(String item, int minCount, int maxCount, int weight, String flavor) {
            public static final Codec<LootSlot> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Codec.STRING.fieldOf("item").forGetter(LootSlot::item),
                    Codec.INT.optionalFieldOf("min_count", 1).forGetter(LootSlot::minCount),
                    Codec.INT.optionalFieldOf("max_count", 1).forGetter(LootSlot::maxCount),
                    Codec.INT.optionalFieldOf("weight", 1).forGetter(LootSlot::weight),
                    Codec.STRING.optionalFieldOf("flavor", "").forGetter(LootSlot::flavor)
            ).apply(instance, LootSlot::new));
        }

        public record RareEntry(String item, int count, int weight, String tier, String flavor) {
            public static final Codec<RareEntry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Codec.STRING.fieldOf("item").forGetter(RareEntry::item),
                    Codec.INT.optionalFieldOf("count", 1).forGetter(RareEntry::count),
                    Codec.INT.fieldOf("weight").forGetter(RareEntry::weight),
                    Codec.STRING.fieldOf("tier").forGetter(RareEntry::tier),
                    Codec.STRING.optionalFieldOf("flavor", "").forGetter(RareEntry::flavor)
            ).apply(instance, RareEntry::new));
        }

        public record RareSlot(double chance, List<RareEntry> pool) {
            public static final Codec<RareSlot> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Codec.DOUBLE.fieldOf("chance").forGetter(RareSlot::chance),
                    RareEntry.CODEC.listOf().fieldOf("pool").forGetter(RareSlot::pool)
            ).apply(instance, RareSlot::new));
        }

        public static final Codec<LootTableDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("content_owner").forGetter(LootTableDefinition::contentOwner),
                LootSlot.CODEC.listOf().fieldOf("fixed_slots").forGetter(LootTableDefinition::fixedSlots),
                RareSlot.CODEC.fieldOf("rare_slot").forGetter(LootTableDefinition::rareSlot),
                LootSlot.CODEC.listOf().fieldOf("junk_pool").forGetter(LootTableDefinition::junkPool),
                Codec.INT.optionalFieldOf("junk_slot_min", 1).forGetter(LootTableDefinition::junkSlotMin),
                Codec.INT.optionalFieldOf("junk_slot_max", 2).forGetter(LootTableDefinition::junkSlotMax)
        ).apply(instance, LootTableDefinition::new));
    }
/**
     * C2-03：章アフィニティ配達の静的ルール。item/tag一致からdestinationを引き、
     * destination側の重み付きslotとアンカーでcanonical着弾位置を決める。
     */
    public record ChapterAffinityRulesDefinition(
            int schemaVersion,
            List<AffinityRule> rules,
            Map<String, AffinityDestination> destinations) {
        public record AffinityRule(String id, int priority, AffinityMatch match, String chapter, String destination) {
            public static final Codec<AffinityRule> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Codec.STRING.fieldOf("id").forGetter(AffinityRule::id),
                    Codec.INT.optionalFieldOf("priority", 0).forGetter(AffinityRule::priority),
                    AffinityMatch.CODEC.fieldOf("match").forGetter(AffinityRule::match),
                    Codec.STRING.fieldOf("chapter").forGetter(AffinityRule::chapter),
                    Codec.STRING.fieldOf("destination").forGetter(AffinityRule::destination)
            ).apply(instance, AffinityRule::new));
        }

        public record AffinityMatch(List<String> itemIds, List<String> itemTags) {
            public static final Codec<AffinityMatch> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Codec.STRING.listOf().optionalFieldOf("item_ids", List.of()).forGetter(AffinityMatch::itemIds),
                    Codec.STRING.listOf().optionalFieldOf("item_tags", List.of()).forGetter(AffinityMatch::itemTags)
            ).apply(instance, AffinityMatch::new));
        }

        public record AffinityDestination(String reef, String fallback, boolean deferUntilChunkLoad, List<AffinitySlot> slots) {
            public static final Codec<AffinityDestination> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Codec.STRING.fieldOf("reef").forGetter(AffinityDestination::reef),
                    Codec.STRING.optionalFieldOf("fallback", "path_corner").forGetter(AffinityDestination::fallback),
                    Codec.BOOL.optionalFieldOf("defer_until_chunk_load", false).forGetter(AffinityDestination::deferUntilChunkLoad),
                    AffinitySlot.CODEC.listOf().fieldOf("slots").forGetter(AffinityDestination::slots)
            ).apply(instance, AffinityDestination::new));
        }

        public record AffinitySlot(
                String id,
                String anchor,
                int weight,
                int capacityPerOwner,
                int maxPerOwner,
                boolean guaranteeFirst) {
            public static final Codec<AffinitySlot> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Codec.STRING.fieldOf("id").forGetter(AffinitySlot::id),
                    Codec.STRING.fieldOf("anchor").forGetter(AffinitySlot::anchor),
                    Codec.INT.optionalFieldOf("weight", 1).forGetter(AffinitySlot::weight),
                    Codec.INT.optionalFieldOf("capacity_per_owner", 0).forGetter(AffinitySlot::capacityPerOwner),
                    Codec.INT.optionalFieldOf("max_per_owner", 0).forGetter(AffinitySlot::maxPerOwner),
                    Codec.BOOL.optionalFieldOf("guarantee_first", false).forGetter(AffinitySlot::guaranteeFirst)
            ).apply(instance, AffinitySlot::new));
        }

        public static final Codec<ChapterAffinityRulesDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.fieldOf("schema_version").forGetter(ChapterAffinityRulesDefinition::schemaVersion),
                AffinityRule.CODEC.listOf().fieldOf("rules").forGetter(ChapterAffinityRulesDefinition::rules),
                Codec.unboundedMap(Codec.STRING, AffinityDestination.CODEC).fieldOf("destinations").forGetter(ChapterAffinityRulesDefinition::destinations)
        ).apply(instance, ChapterAffinityRulesDefinition::new));
    }

    /**
     * C2-04：章霧cellと読まれなかった文字の静的ルール。
     * x/z矩形だけを扱い、yはcell分割へ使わない。霧の見せ場は構造layoutではなくこの定義を正本にする。
     */
    public record ChapterFogRulesDefinition(
            int schemaVersion,
            Map<String, FogChapter> chapters) {
        public record FogRect(String id, int x, int z, int width, int length) {
            public static final Codec<FogRect> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Codec.STRING.optionalFieldOf("id", "").forGetter(FogRect::id),
                    Codec.INT.fieldOf("x").forGetter(FogRect::x),
                    Codec.INT.fieldOf("z").forGetter(FogRect::z),
                    Codec.INT.fieldOf("width").forGetter(FogRect::width),
                    Codec.INT.fieldOf("length").forGetter(FogRect::length)
            ).apply(instance, FogRect::new));

            public boolean containsXZ(int x, int z) {
                return x >= this.x && x < this.x + width && z >= this.z && z < this.z + length;
            }
        }

        public record FogDensityRegion(String id, int x, int z, int width, int length, int density) {
            public static final Codec<FogDensityRegion> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Codec.STRING.optionalFieldOf("id", "").forGetter(FogDensityRegion::id),
                    Codec.INT.fieldOf("x").forGetter(FogDensityRegion::x),
                    Codec.INT.fieldOf("z").forGetter(FogDensityRegion::z),
                    Codec.INT.fieldOf("width").forGetter(FogDensityRegion::width),
                    Codec.INT.fieldOf("length").forGetter(FogDensityRegion::length),
                    Codec.INT.fieldOf("density").forGetter(FogDensityRegion::density)
            ).apply(instance, FogDensityRegion::new));

            public boolean containsXZ(int x, int z) {
                return x >= this.x && x < this.x + width && z >= this.z && z < this.z + length;
            }
        }

        public record FogSpawnZone(String id, int x, int z, int width, int length, int maxGroups) {
            public static final Codec<FogSpawnZone> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Codec.STRING.fieldOf("id").forGetter(FogSpawnZone::id),
                    Codec.INT.fieldOf("x").forGetter(FogSpawnZone::x),
                    Codec.INT.fieldOf("z").forGetter(FogSpawnZone::z),
                    Codec.INT.fieldOf("width").forGetter(FogSpawnZone::width),
                    Codec.INT.fieldOf("length").forGetter(FogSpawnZone::length),
                    Codec.INT.optionalFieldOf("max_groups", 1).forGetter(FogSpawnZone::maxGroups)
            ).apply(instance, FogSpawnZone::new));

            public boolean containsXZ(int x, int z) {
                return x >= this.x && x < this.x + width && z >= this.z && z < this.z + length;
            }
        }

        public record FogMob(
                String entityId,
                double hp,
                int groupMin,
                int groupMax,
                int molderGroupBonus,
                double contactDamage,
                int maxLandedLettersPerZone,
                double paperPieceDropChance,
                double unansweredLetterDropChance,
                int respawnTicks,
                int scanRadius) {
            public static final Codec<FogMob> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Codec.STRING.fieldOf("entity_id").forGetter(FogMob::entityId),
                    Codec.DOUBLE.fieldOf("hp").forGetter(FogMob::hp),
                    Codec.INT.optionalFieldOf("group_min", 5).forGetter(FogMob::groupMin),
                    Codec.INT.optionalFieldOf("group_max", 8).forGetter(FogMob::groupMax),
                    Codec.INT.optionalFieldOf("molder_group_bonus", 2).forGetter(FogMob::molderGroupBonus),
                    Codec.DOUBLE.optionalFieldOf("contact_damage", 2.0D).forGetter(FogMob::contactDamage),
                    Codec.INT.optionalFieldOf("max_landed_letters_per_zone", 8).forGetter(FogMob::maxLandedLettersPerZone),
                    Codec.DOUBLE.optionalFieldOf("paper_piece_drop_chance", 0.8D).forGetter(FogMob::paperPieceDropChance),
                    Codec.DOUBLE.optionalFieldOf("unanswered_letter_drop_chance", 0.02D).forGetter(FogMob::unansweredLetterDropChance),
                    Codec.INT.optionalFieldOf("respawn_ticks", 600).forGetter(FogMob::respawnTicks),
                    Codec.INT.optionalFieldOf("scan_radius", 96).forGetter(FogMob::scanRadius)
            ).apply(instance, FogMob::new));
        }

        public record FogChapter(
                String reef,
                int cellSize,
                int syncRadiusCells,
                FogRect activeRegion,
                List<FogRect> initialClearRegions,
                List<FogDensityRegion> densityRegions,
                List<FogSpawnZone> spawnZones,
                List<String> renewableMaterials,
                FogMob mob) {
            public static final Codec<FogChapter> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Codec.STRING.fieldOf("reef").forGetter(FogChapter::reef),
                    Codec.INT.optionalFieldOf("cell_size", 16).forGetter(FogChapter::cellSize),
                    Codec.INT.optionalFieldOf("sync_radius_cells", 5).forGetter(FogChapter::syncRadiusCells),
                    FogRect.CODEC.fieldOf("active_region").forGetter(FogChapter::activeRegion),
                    FogRect.CODEC.listOf().optionalFieldOf("initial_clear_regions", List.of()).forGetter(FogChapter::initialClearRegions),
                    FogDensityRegion.CODEC.listOf().optionalFieldOf("density_regions", List.of()).forGetter(FogChapter::densityRegions),
                    FogSpawnZone.CODEC.listOf().optionalFieldOf("spawn_zones", List.of()).forGetter(FogChapter::spawnZones),
                    Codec.STRING.listOf().optionalFieldOf("renewable_materials", List.of()).forGetter(FogChapter::renewableMaterials),
                    FogMob.CODEC.fieldOf("mob").forGetter(FogChapter::mob)
            ).apply(instance, FogChapter::new));
        }

        public static final Codec<ChapterFogRulesDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.fieldOf("schema_version").forGetter(ChapterFogRulesDefinition::schemaVersion),
                Codec.unboundedMap(Codec.STRING, FogChapter.CODEC).fieldOf("chapters").forGetter(ChapterFogRulesDefinition::chapters)
        ).apply(instance, ChapterFogRulesDefinition::new));
    }

}
