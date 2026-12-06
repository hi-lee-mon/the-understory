package com.understory.content;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.List;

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

    public record PageData(String title, String body, String pageType) {
        public static final Codec<PageData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("title").forGetter(PageData::title),
                Codec.STRING.fieldOf("body").forGetter(PageData::body),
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
}
