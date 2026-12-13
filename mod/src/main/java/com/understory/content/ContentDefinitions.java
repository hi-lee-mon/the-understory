package com.understory.content;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.UUIDUtil;

import java.util.List;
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

    public record ChapterDefinition(
            List<String> placeSequence,
            String progression,
            String primaryChannel,
            String rescuer,
            List<String> endingChoices,
            String previewPage) {
        public static final Codec<ChapterDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.listOf().fieldOf("place_sequence").forGetter(ChapterDefinition::placeSequence),
                Codec.STRING.fieldOf("progression").forGetter(ChapterDefinition::progression),
                Codec.STRING.fieldOf("primary_channel").forGetter(ChapterDefinition::primaryChannel),
                Codec.STRING.fieldOf("rescuer").forGetter(ChapterDefinition::rescuer),
                Codec.STRING.listOf().fieldOf("ending_choices").forGetter(ChapterDefinition::endingChoices),
                Codec.STRING.fieldOf("preview_page").forGetter(ChapterDefinition::previewPage)
        ).apply(instance, ChapterDefinition::new));
    }

    public record LorePageDefinition(
            String salvageItemId,
            boolean originFlag,
            PageData pageData,
            String bindTarget) {
        public static final Codec<LorePageDefinition> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("salvage_item_id").forGetter(LorePageDefinition::salvageItemId),
                Codec.BOOL.fieldOf("origin_flag").forGetter(LorePageDefinition::originFlag),
                PageData.CODEC.fieldOf("page_data").forGetter(LorePageDefinition::pageData),
                Codec.STRING.fieldOf("bind_target").forGetter(LorePageDefinition::bindTarget)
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
            boolean verificationOnly) {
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

        private record PlacementTail(String textStyle, Optional<String> verificationId, boolean verificationOnly) {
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
                Codec.BOOL.optionalFieldOf("verification_only", false).forGetter(PlacementTail::verificationOnly)
        ).apply(instance, PlacementTail::new));

        /** 18項目はRecordCodecBuilderの上限を超えるため、同じ平坦JSONへ2つのMapCodecを重ねる。 */
        public static final Codec<PlacementDefinition> CODEC = Codec.mapPair(CORE_CODEC, TAIL_CODEC)
                .xmap(
                        pair -> merge(pair.getFirst(), pair.getSecond()),
                        placement -> Pair.of(splitCore(placement), new PlacementTail(placement.textStyle(), placement.verificationId(), placement.verificationOnly())))
                .codec();

        private static PlacementDefinition merge(PlacementCore core, PlacementTail tail) {
            return new PlacementDefinition(
                    core.type(), core.dimension(), core.position(), core.anchor(), core.itemId(), core.layer(),
                    core.lorePageId(), core.targetUuid(), core.ownerUuid(), core.ownerName(), core.discardedLocation(),
                    core.originType(), core.flavor(), core.text(), core.subject(), tail.textStyle(), tail.verificationId(), tail.verificationOnly());
        }

        private static PlacementCore splitCore(PlacementDefinition placement) {
            return new PlacementCore(
                    placement.type(), placement.dimension(), placement.position(), placement.anchor(), placement.itemId(),
                    placement.layer(), placement.lorePageId(), placement.targetUuid(), placement.ownerUuid(), placement.ownerName(),
                    placement.discardedLocation(), placement.originType(), placement.flavor(), placement.text(), placement.subject());
        }
    }
}
