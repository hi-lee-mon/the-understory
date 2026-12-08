package com.understory.attachment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * VS-11：個別層プレイヤーデータの本番スキーマ。
 *
 * 保持対象：捨て場生成状態・個人没腐度・異物の発見者集合（個人が発見済みの異物ID）・
 * 投棄履歴/投棄統計・拾得履歴。断片/頁ロアの取得状態は JSON 側に置かず、必ずこの個別層へ置く。
 *
 * 読み替え規則（12-U2-Q1）：schema_version を必ず保存する。後方互換拡張はフィールド追加のみとし、
 * 旧データに無い追加フィールドは optionalFieldOf の既定値で読む。既存フィールドの意味を変える破壊的変更は
 * 新 schema_version と移行手続きを同時に用意する。スパイク時代の未知フィールドは読み捨て、読み込み失敗では扱わない。
 */
public record PlayerDiscards(
        int schemaVersion,
        boolean discardSiteGenerated,
        int molderDegree,
        int expansionStage,
        boolean invitationTriggered,
        Set<String> discoveredForeignObjects,
        List<DiscardRecord> discardHistory,
        Map<String, Integer> discardStatistics,
        Set<String> acquiredLoreIds) {

    public static final int CURRENT_SCHEMA_VERSION = 1;

    public static final PlayerDiscards EMPTY = new PlayerDiscards(
            CURRENT_SCHEMA_VERSION,
            false,
            0,
            0,
            false,
            Set.of(),
            List.of(),
            Map.of(),
            Set.of());

    public record DiscardRecord(
            String itemId,
            int count,
            long gameTime,
            String originType,
            String chapterAffinity,
            CompoundTag itemNbt) {
        public DiscardRecord {
            itemNbt = itemNbt.copy();
        }

        /** VS-15 より前の検証・旧データ向けの五項コンストラクタ。 */
        public DiscardRecord(String itemId, int count, long gameTime, String originType, String chapterAffinity) {
            this(itemId, count, gameTime, originType, chapterAffinity, new CompoundTag());
        }

        @Override
        public CompoundTag itemNbt() {
            return itemNbt.copy();
        }

        public static final Codec<DiscardRecord> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("item_id").forGetter(DiscardRecord::itemId),
                Codec.INT.fieldOf("count").forGetter(DiscardRecord::count),
                Codec.LONG.fieldOf("game_time").forGetter(DiscardRecord::gameTime),
                Codec.STRING.optionalFieldOf("origin_type", "").forGetter(DiscardRecord::originType),
                Codec.STRING.optionalFieldOf("chapter_affinity", "").forGetter(DiscardRecord::chapterAffinity),
                CompoundTag.CODEC.optionalFieldOf("item_nbt", new CompoundTag()).forGetter(DiscardRecord::itemNbt)
        ).apply(instance, DiscardRecord::new));
    }

    private static final Codec<Set<String>> STRING_SET_CODEC = Codec.STRING.listOf().xmap(
            list -> Set.copyOf(list),
            set -> List.copyOf(set));

    private static final int MISSING_SCHEMA_VERSION = -1;

    private static final Codec<PlayerDiscards> BASE_CODEC = RecordCodecBuilder.create(instance -> instance.group(
            // schema_version は保存必須。optionalFieldOf の既定値を現在版にするとエンコード時に省略されるため、
            // 読み込み専用の欠損 sentinel を使い、decode 後に現在版へ正規化する。
            Codec.INT.optionalFieldOf("schema_version", MISSING_SCHEMA_VERSION).forGetter(PlayerDiscards::schemaVersion),
            Codec.BOOL.optionalFieldOf("discard_site_generated", false).forGetter(PlayerDiscards::discardSiteGenerated),
            Codec.INT.optionalFieldOf("molder_degree", 0).forGetter(PlayerDiscards::molderDegree),
            Codec.INT.optionalFieldOf("expansion_stage", 0).forGetter(PlayerDiscards::expansionStage),
            Codec.BOOL.optionalFieldOf("invitation_triggered", false).forGetter(PlayerDiscards::invitationTriggered),
            STRING_SET_CODEC.optionalFieldOf("discovered_foreign_objects", Set.of()).forGetter(PlayerDiscards::discoveredForeignObjects),
            DiscardRecord.CODEC.listOf().optionalFieldOf("discard_history", List.of()).forGetter(PlayerDiscards::discardHistory),
            Codec.unboundedMap(Codec.STRING, Codec.INT).optionalFieldOf("discard_statistics", Map.of()).forGetter(PlayerDiscards::discardStatistics),
            STRING_SET_CODEC.optionalFieldOf("acquired_lore_ids", Set.of()).forGetter(PlayerDiscards::acquiredLoreIds)
    ).apply(instance, PlayerDiscards::new));

    public static final Codec<PlayerDiscards> CODEC = BASE_CODEC.xmap(
            PlayerDiscards::normalizeMissingSchemaVersion,
            value -> value);

    private static PlayerDiscards normalizeMissingSchemaVersion(PlayerDiscards value) {
        if (value.schemaVersion() != MISSING_SCHEMA_VERSION) {
            return value;
        }
        return new PlayerDiscards(
                CURRENT_SCHEMA_VERSION,
                value.discardSiteGenerated(),
                value.molderDegree(),
                value.expansionStage(),
                value.invitationTriggered(),
                value.discoveredForeignObjects(),
                value.discardHistory(),
                value.discardStatistics(),
                value.acquiredLoreIds());
    }

    /**
     * 同期用にも永続化と同じ Codec/schema_version 系を通す。
     * JSON 文字列ではなく NBT を使い、投棄履歴が増えた場合の文字列長上限を避ける。
     */
    public static final StreamCodec<RegistryFriendlyByteBuf, PlayerDiscards> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public PlayerDiscards decode(RegistryFriendlyByteBuf buf) {
            return CODEC.parse(NbtOps.INSTANCE, ByteBufCodecs.COMPOUND_TAG.decode(buf))
                    .result()
                    .orElse(EMPTY);
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, PlayerDiscards value) {
            if (!(CODEC.encodeStart(NbtOps.INSTANCE, value)
                    .result()
                    .orElseThrow(() -> new IllegalStateException("PlayerDiscards の同期用エンコードに失敗")) instanceof CompoundTag tag)) {
                throw new IllegalStateException("PlayerDiscards の同期用エンコードが CompoundTag ではありません");
            }
            ByteBufCodecs.COMPOUND_TAG.encode(buf, tag);
        }
    };

    public PlayerDiscards withDiscardSiteGenerated(boolean generated) {
        return copy(generated, molderDegree, expansionStage, invitationTriggered, discoveredForeignObjects, discardHistory, discardStatistics, acquiredLoreIds);
    }

    public PlayerDiscards withMolderDegree(int value) {
        return copy(discardSiteGenerated, value, expansionStage, invitationTriggered, discoveredForeignObjects, discardHistory, discardStatistics, acquiredLoreIds);
    }

    public PlayerDiscards withExpansionStage(int value) {
        return copy(discardSiteGenerated, molderDegree, value, invitationTriggered, discoveredForeignObjects, discardHistory, discardStatistics, acquiredLoreIds);
    }

    public PlayerDiscards withDiscoveredForeignObject(String foreignObjectId) {
        Set<String> next = new HashSet<>(discoveredForeignObjects);
        next.add(foreignObjectId);
        return copy(discardSiteGenerated, molderDegree, expansionStage, invitationTriggered, Set.copyOf(next), discardHistory, discardStatistics, acquiredLoreIds);
    }

    public PlayerDiscards withDiscard(DiscardRecord record) {
        List<DiscardRecord> nextHistory = new ArrayList<>(discardHistory);
        nextHistory.add(record);
        Map<String, Integer> nextStats = new HashMap<>(discardStatistics);
        nextStats.merge("total_count", record.count(), Integer::sum);
        if (!record.chapterAffinity().isEmpty()) {
            nextStats.merge("chapter_affinity:" + record.chapterAffinity(), record.count(), Integer::sum);
        }
        return copy(discardSiteGenerated, molderDegree, expansionStage, invitationTriggered, discoveredForeignObjects, List.copyOf(nextHistory), Map.copyOf(nextStats), acquiredLoreIds);
    }

    /** ガラクタは個別履歴へ残さず、正典どおり種類×量の集約統計だけへ記録する。 */
    public PlayerDiscards withGarbage(String itemId, int count) {
        Map<String, Integer> nextStats = new HashMap<>(discardStatistics);
        nextStats.merge("total_count", count, Integer::sum);
        nextStats.merge("garbage_count", count, Integer::sum);
        nextStats.merge("garbage_item:" + itemId, count, Integer::sum);
        return copy(discardSiteGenerated, molderDegree, expansionStage, invitationTriggered, discoveredForeignObjects, discardHistory, Map.copyOf(nextStats), acquiredLoreIds);
    }

    public PlayerDiscards withInvitationTriggered() {
        return copy(discardSiteGenerated, molderDegree, expansionStage, true, discoveredForeignObjects, discardHistory, discardStatistics, acquiredLoreIds);
    }

    public PlayerDiscards withAcquiredLore(String loreId) {
        Set<String> next = new HashSet<>(acquiredLoreIds);
        next.add(loreId);
        return copy(discardSiteGenerated, molderDegree, expansionStage, invitationTriggered, discoveredForeignObjects, discardHistory, discardStatistics, Set.copyOf(next));
    }

    private PlayerDiscards copy(
            boolean generated,
            int degree,
            int expansionStage,
            boolean invitationTriggered,
            Set<String> foreignObjects,
            List<DiscardRecord> history,
            Map<String, Integer> stats,
            Set<String> loreIds) {
        return new PlayerDiscards(CURRENT_SCHEMA_VERSION, generated, degree, expansionStage, invitationTriggered, foreignObjects, history, stats, loreIds);
    }
}
