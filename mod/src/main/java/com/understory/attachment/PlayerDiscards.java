package com.understory.attachment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.understory.TheUnderstory;
import com.understory.content.PlacementIdMigration;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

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
        Set<String> discoveredForeignObjects,
        List<DiscardRecord> discardHistory,
        Map<String, Integer> discardStatistics,
        Set<String> acquiredLoreIds,
        Set<String> registeredSalvageKeys,
        InvitationTriggerState invitationTriggers) {

    public static final int CURRENT_SCHEMA_VERSION = 4;

    public static final PlayerDiscards EMPTY = new PlayerDiscards(
            CURRENT_SCHEMA_VERSION,
            false,
            0,
            0,
            Set.of(),
            List.of(),
            Map.of(),
            Set.of(),
            Set.of(),
            InvitationTriggerState.EMPTY);

    public record DiscardRecord(
            String itemId,
            int count,
            long gameTime,
            String originType,
            String chapterAffinity,
            String deliveryOutcome,
            int deliveryOverflowCount,
            String deliveryId) {
        public DiscardRecord(String itemId, int count, long gameTime, String originType, String chapterAffinity) {
            this(itemId, count, gameTime, originType, chapterAffinity, "", 0, "");
        }

        public DiscardRecord(String itemId, int count, long gameTime, String originType, String chapterAffinity, String deliveryOutcome) {
            this(itemId, count, gameTime, originType, chapterAffinity, deliveryOutcome, 0, "");
        }

        public DiscardRecord(String itemId, int count, long gameTime, String originType, String chapterAffinity, String deliveryOutcome, int deliveryOverflowCount) {
            this(itemId, count, gameTime, originType, chapterAffinity, deliveryOutcome, deliveryOverflowCount, "");
        }

        public static final Codec<DiscardRecord> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("item_id").forGetter(DiscardRecord::itemId),
                Codec.INT.fieldOf("count").forGetter(DiscardRecord::count),
                Codec.LONG.fieldOf("game_time").forGetter(DiscardRecord::gameTime),
                Codec.STRING.optionalFieldOf("origin_type", "").forGetter(DiscardRecord::originType),
                Codec.STRING.optionalFieldOf("chapter_affinity", "").forGetter(DiscardRecord::chapterAffinity),
                Codec.STRING.optionalFieldOf("delivery_outcome", "").forGetter(DiscardRecord::deliveryOutcome),
                Codec.INT.optionalFieldOf("delivery_overflow_count", 0).forGetter(DiscardRecord::deliveryOverflowCount),
                Codec.STRING.optionalFieldOf("delivery_id", "").forGetter(DiscardRecord::deliveryId)
        ).apply(instance, DiscardRecord::new));
    }

    /**
     * VS-15/VS-02：招待状トリガー通知と返礼配送の状態。
     * 通知が一度だけ発火したこと、累積64個超過後の次回開封待ち、
     * 他人の箱で発火した返礼を本人の箱へ届ける保留配送を永続化する。
     */
    public record InvitationTriggerState(
            boolean primaryTriggered,
            boolean fallbackPending,
            boolean fallbackTriggered,
            boolean deliveryPending) {
        public static final InvitationTriggerState EMPTY = new InvitationTriggerState(false, false, false, false);

        public static final Codec<InvitationTriggerState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.BOOL.optionalFieldOf("primary_triggered", false).forGetter(InvitationTriggerState::primaryTriggered),
                Codec.BOOL.optionalFieldOf("fallback_pending", false).forGetter(InvitationTriggerState::fallbackPending),
                Codec.BOOL.optionalFieldOf("fallback_triggered", false).forGetter(InvitationTriggerState::fallbackTriggered),
                Codec.BOOL.optionalFieldOf("delivery_pending", false).forGetter(InvitationTriggerState::deliveryPending)
        ).apply(instance, InvitationTriggerState::new));
    }

    private static final Codec<Set<String>> STRING_SET_CODEC = Codec.STRING.listOf().xmap(
            list -> Set.copyOf(list),
            set -> List.copyOf(set));

    private static final int MISSING_SCHEMA_VERSION = -1;
    private static final Set<Integer> WARNED_FUTURE_SCHEMA_VERSIONS = ConcurrentHashMap.newKeySet();

    private static final Codec<PlayerDiscards> BASE_CODEC = RecordCodecBuilder.create(instance -> instance.group(
            // schema_version は保存必須。optionalFieldOf の既定値を現在版にするとエンコード時に省略されるため、
            // 読み込み専用の欠損 sentinel を使い、decode 後に現在版へ正規化する。
            Codec.INT.optionalFieldOf("schema_version", MISSING_SCHEMA_VERSION).forGetter(PlayerDiscards::schemaVersion),
            Codec.BOOL.optionalFieldOf("discard_site_generated", false).forGetter(PlayerDiscards::discardSiteGenerated),
            Codec.INT.optionalFieldOf("molder_degree", 0).forGetter(PlayerDiscards::molderDegree),
            Codec.INT.optionalFieldOf("expansion_stage", 0).forGetter(PlayerDiscards::expansionStage),
            STRING_SET_CODEC.optionalFieldOf("discovered_foreign_objects", Set.of()).forGetter(PlayerDiscards::discoveredForeignObjects),
            DiscardRecord.CODEC.listOf().optionalFieldOf("discard_history", List.of()).forGetter(PlayerDiscards::discardHistory),
            Codec.unboundedMap(Codec.STRING, Codec.INT).optionalFieldOf("discard_statistics", Map.of()).forGetter(PlayerDiscards::discardStatistics),
            STRING_SET_CODEC.optionalFieldOf("acquired_lore_ids", Set.of()).forGetter(PlayerDiscards::acquiredLoreIds),
            STRING_SET_CODEC.optionalFieldOf("registered_salvage_keys", Set.of()).forGetter(PlayerDiscards::registeredSalvageKeys),
            InvitationTriggerState.CODEC.optionalFieldOf("invitation_triggers", InvitationTriggerState.EMPTY).forGetter(PlayerDiscards::invitationTriggers)
    ).apply(instance, PlayerDiscards::new));

    public static final Codec<PlayerDiscards> CODEC = BASE_CODEC.xmap(
            PlayerDiscards::normalizeSchemaVersion,
            value -> value);

    private static PlayerDiscards normalizeSchemaVersion(PlayerDiscards value) {
        if (value.schemaVersion() > CURRENT_SCHEMA_VERSION
                && WARNED_FUTURE_SCHEMA_VERSIONS.add(value.schemaVersion())) {
            TheUnderstory.LOGGER.warn(
                    "PlayerDiscards schema_version {} is newer than supported {}. Preserving the version; fields unknown to this runtime may still be dropped on re-save.",
                    value.schemaVersion(),
                    CURRENT_SCHEMA_VERSION);
        }
        Set<String> registeredSalvageKeys = canonicalizeRegisteredSalvageKeys(value.registeredSalvageKeys());
        Map<String, Integer> statistics = value.discardStatistics();
        if (value.schemaVersion() < 2) {
            Map<String, Integer> migratedStatistics = new java.util.HashMap<>(value.discardStatistics());
            for (DiscardRecord record : value.discardHistory()) {
                migratedStatistics.merge("item:" + record.itemId(), record.count(), Integer::sum);
            }
            statistics = Map.copyOf(migratedStatistics);
        }
        int schemaVersion = Math.max(value.schemaVersion(), CURRENT_SCHEMA_VERSION);
        if (schemaVersion == value.schemaVersion()
                && statistics.equals(value.discardStatistics())
                && registeredSalvageKeys.equals(value.registeredSalvageKeys())) {
            return value;
        }
        return new PlayerDiscards(
                schemaVersion,
                value.discardSiteGenerated(),
                value.molderDegree(),
                value.expansionStage(),
                value.discoveredForeignObjects(),
                value.discardHistory(),
                statistics,
                value.acquiredLoreIds(),
                registeredSalvageKeys,
                value.invitationTriggers());
    }

    /** v4 migration：拾得図鑑へ登録済みの配置IDだけをcanonicalへ揃える。由来指紋や動的IDは触らない。 */
    private static Set<String> canonicalizeRegisteredSalvageKeys(Set<String> keys) {
        Set<String> migrated = new HashSet<>();
        boolean changed = false;
        for (String key : keys) {
            String next = key;
            if (key.startsWith("object:")) {
                String placementId = key.substring("object:".length());
                String canonical = PlacementIdMigration.canonicalize(placementId);
                if (!canonical.equals(placementId)) {
                    next = "object:" + canonical;
                    changed = true;
                }
            }
            migrated.add(next);
        }
        return changed || migrated.size() != keys.size() ? Set.copyOf(migrated) : keys;
    }

    /**
     * owner-only同期用のclient projection。server正本の詳細履歴・統計・登録鍵は送らず、
     * 現在clientが必要とするwhitelistだけを残す。初版のwhitelistはschemaVersionのみ。
     */
    public PlayerDiscards networkProjection() {
        return new PlayerDiscards(
                schemaVersion,
                false,
                0,
                0,
                Set.of(),
                List.of(),
                Map.of(),
                Set.of(),
                Set.of(),
                InvitationTriggerState.EMPTY);
    }

    /**
     * 同期用にも永続化と同じ Codec/schema_version 系を通す。
     * JSON 文字列ではなく NBT を使い、投棄履歴が増えた場合の文字列長上限を避ける。
     * encode対象はserver正本ではなく networkProjection のwhitelist projection。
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
            if (!(CODEC.encodeStart(NbtOps.INSTANCE, value.networkProjection())
                    .result()
                    .orElseThrow(() -> new IllegalStateException("PlayerDiscards の同期用エンコードに失敗")) instanceof CompoundTag tag)) {
                throw new IllegalStateException("PlayerDiscards の同期用エンコードが CompoundTag ではありません");
            }
            ByteBufCodecs.COMPOUND_TAG.encode(buf, tag);
        }
    };

    public PlayerDiscards withDiscardSiteGenerated(boolean generated) {
        return copy(generated, molderDegree, expansionStage, discoveredForeignObjects, discardHistory, discardStatistics, acquiredLoreIds, registeredSalvageKeys, invitationTriggers);
    }

    public PlayerDiscards withMolderDegree(int value) {
        return copy(discardSiteGenerated, value, expansionStage, discoveredForeignObjects, discardHistory, discardStatistics, acquiredLoreIds, registeredSalvageKeys, invitationTriggers);
    }

    public PlayerDiscards withExpansionStage(int value) {
        return copy(discardSiteGenerated, molderDegree, value, discoveredForeignObjects, discardHistory, discardStatistics, acquiredLoreIds, registeredSalvageKeys, invitationTriggers);
    }

    public PlayerDiscards withDiscoveredForeignObject(String foreignObjectId) {
        Set<String> next = new HashSet<>(discoveredForeignObjects);
        next.add(foreignObjectId);
        return copy(discardSiteGenerated, molderDegree, expansionStage, Set.copyOf(next), discardHistory, discardStatistics, acquiredLoreIds, registeredSalvageKeys, invitationTriggers);
    }

    public PlayerDiscards withDiscard(DiscardRecord record) {
        List<DiscardRecord> nextHistory = new ArrayList<>(discardHistory);
        nextHistory.add(record);
        Map<String, Integer> nextStats = new java.util.HashMap<>(discardStatistics);
        nextStats.merge("total_count", record.count(), Integer::sum);
        nextStats.merge("item:" + record.itemId(), record.count(), Integer::sum);
        if (!record.chapterAffinity().isEmpty()) {
            nextStats.merge("chapter_affinity:" + record.chapterAffinity(), record.count(), Integer::sum);
        }
        return copy(discardSiteGenerated, molderDegree, expansionStage, discoveredForeignObjects, List.copyOf(nextHistory), Map.copyOf(nextStats), acquiredLoreIds, registeredSalvageKeys, invitationTriggers);
    }

    public PlayerDiscards withAcquiredLore(String loreId) {
        Set<String> next = new HashSet<>(acquiredLoreIds);
        next.add(loreId);
        return copy(discardSiteGenerated, molderDegree, expansionStage, discoveredForeignObjects, discardHistory, discardStatistics, Set.copyOf(next), registeredSalvageKeys, invitationTriggers);
    }

    public PlayerDiscards withRegisteredSalvageKeys(Set<String> keys) {
        return copy(discardSiteGenerated, molderDegree, expansionStage, discoveredForeignObjects, discardHistory, discardStatistics, acquiredLoreIds, Set.copyOf(keys), invitationTriggers);
    }

    public PlayerDiscards withRegisteredSalvage(String key) {
        Set<String> next = new HashSet<>(registeredSalvageKeys);
        next.add(key);
        return withRegisteredSalvageKeys(next);
    }

    public PlayerDiscards withRegisteredSalvageKeysAdded(Set<String> keys) {
        Set<String> next = new HashSet<>(registeredSalvageKeys);
        next.addAll(keys);
        return withRegisteredSalvageKeys(next);
    }

    public PlayerDiscards withPrimaryInvitationTriggered() {
        InvitationTriggerState next = new InvitationTriggerState(
                true,
                false,
                invitationTriggers.fallbackTriggered(),
                invitationTriggers.deliveryPending());
        return copy(discardSiteGenerated, molderDegree, expansionStage, discoveredForeignObjects, discardHistory, discardStatistics, acquiredLoreIds, registeredSalvageKeys, next);
    }

    public PlayerDiscards withFallbackInvitationPending() {
        InvitationTriggerState next = new InvitationTriggerState(
                invitationTriggers.primaryTriggered(),
                true,
                invitationTriggers.fallbackTriggered(),
                invitationTriggers.deliveryPending());
        return copy(discardSiteGenerated, molderDegree, expansionStage, discoveredForeignObjects, discardHistory, discardStatistics, acquiredLoreIds, registeredSalvageKeys, next);
    }

    public PlayerDiscards withFallbackInvitationTriggered() {
        InvitationTriggerState next = new InvitationTriggerState(
                invitationTriggers.primaryTriggered(),
                false,
                true,
                invitationTriggers.deliveryPending());
        return copy(discardSiteGenerated, molderDegree, expansionStage, discoveredForeignObjects, discardHistory, discardStatistics, acquiredLoreIds, registeredSalvageKeys, next);
    }

    public PlayerDiscards withInvitationDeliveryPending(boolean pending) {
        InvitationTriggerState next = new InvitationTriggerState(
                invitationTriggers.primaryTriggered(),
                invitationTriggers.fallbackPending(),
                invitationTriggers.fallbackTriggered(),
                pending);
        return copy(discardSiteGenerated, molderDegree, expansionStage, discoveredForeignObjects, discardHistory, discardStatistics, acquiredLoreIds, registeredSalvageKeys, next);
    }

    private PlayerDiscards copy(
            boolean generated,
            int degree,
            int expansionStage,
            Set<String> foreignObjects,
            List<DiscardRecord> history,
            Map<String, Integer> stats,
            Set<String> loreIds,
            Set<String> registeredKeys,
            InvitationTriggerState invitationTriggers) {
        return new PlayerDiscards(schemaVersion, generated, degree, expansionStage, foreignObjects, history, stats, loreIds, registeredKeys, invitationTriggers);
    }
}
