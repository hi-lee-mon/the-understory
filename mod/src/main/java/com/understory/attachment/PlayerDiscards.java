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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * VS-11：個別層プレイヤーデータの本番スキーマ。
 *
 * 保持対象：捨て場生成状態・個人没腐度・異物の発見者集合（個人が発見済みの異物ID）・
 * 投棄履歴（直近32件ring）/生涯投棄統計・拾得履歴。断片/頁ロアの取得状態は JSON 側に置かず、必ずこの個別層へ置く。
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

    public static final int CURRENT_SCHEMA_VERSION = 5;
    public static final int DISCARD_HISTORY_RING_LIMIT = 32;
    public static final String STAT_TOTAL_COUNT = "total_count";
    public static final String STAT_DISCARD_EVENT_COUNT = "discard_event_count";
    public static final String STAT_HEAP_NON_ORIGIN_COUNT = "heap_non_origin_count";
    public static final String STAT_ORIGIN_INDIVIDUAL_COUNT = "origin_individual_count";
    public static final String PREFIX_ITEM = "item:";
    public static final String PREFIX_CHAPTER_AFFINITY = "chapter_affinity:";
    public static final String PREFIX_HEAP_CATEGORY = "heap_category:";
    public static final String PREFIX_HEAP_PHYSICAL = "heap_physical:";
    public static final String PREFIX_SMALL_CHOICE = "small_choice:";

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
        List<DiscardRecord> history = value.discardHistory();
        if (value.schemaVersion() < 5) {
            // v5 migrationは旧履歴の全量を先に読み、base統計の補完→heap統計構築→ring化の順で行う。
            // base統計は加算せず大きい方で補完し、v5新規keyは全量履歴からの導出値へ置き換えて二重計上を防ぐ。
            Map<String, Integer> migratedStatistics = new HashMap<>(value.discardStatistics());
            supplementBaseStatistics(migratedStatistics, history);
            Map<String, Integer> derivedHeapStatistics = new HashMap<>();
            ensureHeapStatisticKeys(derivedHeapStatistics);
            deriveHeapStatistics(derivedHeapStatistics, history);
            replaceHeapStatistics(migratedStatistics, derivedHeapStatistics);
            statistics = Map.copyOf(migratedStatistics);
            history = ringHistory(history);
        }
        int schemaVersion = Math.max(value.schemaVersion(), CURRENT_SCHEMA_VERSION);
        if (schemaVersion == value.schemaVersion()
                && statistics.equals(value.discardStatistics())
                && history.equals(value.discardHistory())
                && registeredSalvageKeys.equals(value.registeredSalvageKeys())) {
            return value;
        }
        return new PlayerDiscards(
                schemaVersion,
                value.discardSiteGenerated(),
                value.molderDegree(),
                value.expansionStage(),
                value.discoveredForeignObjects(),
                history,
                statistics,
                value.acquiredLoreIds(),
                registeredSalvageKeys,
                value.invitationTriggers());
    }

    private static void supplementBaseStatistics(Map<String, Integer> statistics, List<DiscardRecord> history) {
        Map<String, Integer> derived = new HashMap<>();
        for (DiscardRecord record : history) {
            int count = Math.max(0, record.count());
            addSaturating(derived, STAT_TOTAL_COUNT, count);
            addSaturating(derived, PREFIX_ITEM + record.itemId(), count);
            if (!record.chapterAffinity().isEmpty()) {
                addSaturating(derived, PREFIX_CHAPTER_AFFINITY + record.chapterAffinity(), count);
            }
        }
        addSaturating(derived, STAT_DISCARD_EVENT_COUNT, history.size());
        mergeMax(statistics, derived);
        // discard_event_countもv5で初めて入る。schema<5の同名keyは信用せず、旧履歴件数へ正確に置き換える。
        statistics.put(STAT_DISCARD_EVENT_COUNT, history.size());
    }

    private static void deriveHeapStatistics(Map<String, Integer> statistics, List<DiscardRecord> history) {
        for (DiscardRecord record : history) {
            accumulateHeapRecord(statistics, record);
        }
    }

    /** heap消費者が欠損keyを特別扱いしないよう、分類数で止まる0keyだけは初期化する。itemId連結keyは実際の投入時だけ足す。 */
    private static void ensureHeapStatisticKeys(Map<String, Integer> statistics) {
        mergeMax(statistics, STAT_HEAP_NON_ORIGIN_COUNT, 0);
        mergeMax(statistics, STAT_ORIGIN_INDIVIDUAL_COUNT, 0);
        for (String category : DiscardClassification.HEAP_CATEGORIES) {
            mergeMax(statistics, heapCategoryKey(category), 0);
        }
        for (String originType : DiscardClassification.PHYSICAL_ORIGIN_TYPES) {
            mergeMax(statistics, smallChoiceKey(originType), 0);
        }
    }

    private static void accumulateHeapRecord(Map<String, Integer> statistics, DiscardRecord record) {
        int count = Math.max(0, record.count());
        if (DiscardClassification.isSmallChoiceType(record.originType())) {
            mergeMax(statistics, PREFIX_SMALL_CHOICE + record.originType(), 1);
        }
        if (DiscardClassification.isSeatRecord(record.originType())) {
            return;
        }
        if (DiscardClassification.isPhysicalRecord(record.originType())) {
            addSaturating(statistics, heapPhysicalKey(record.originType(), record.itemId()), count);
        }
        int heapCount;
        if (DiscardClassification.isOriginRecord(record.originType())) {
            int overflow = Math.max(0, Math.min(count, record.deliveryOverflowCount()));
            boolean legacyWithoutDeliveryOutcome = record.deliveryOutcome().isEmpty();
            int individualCount = legacyWithoutDeliveryOutcome ? count : Math.max(0, count - overflow);
            addSaturating(statistics, STAT_ORIGIN_INDIVIDUAL_COUNT, individualCount);
            // outcome空の旧履歴には配達分解がない。不正にoverflowだけある行で同じ個数を個別と集約へ二重計上しない。
            heapCount = legacyWithoutDeliveryOutcome || !DiscardClassification.isAggregateOriginFallback(record.originType(), record.deliveryOverflowCount()) ? 0 : overflow;
        } else {
            heapCount = count;
        }
        addSaturating(statistics, STAT_HEAP_NON_ORIGIN_COUNT, heapCount);
        if (!DiscardClassification.isPhysicalRecord(record.originType()) && heapCount > 0) {
            addSaturating(statistics, heapCategoryKey(DiscardClassification.heapCategoryOf(record.itemId())), heapCount);
        }
    }

    /** heap keyはv5で初めて入る。schema<5に残った同名keyは開発中データか壊れた写しなので、全量履歴からの導出値へ置き換える。 */
    private static void replaceHeapStatistics(Map<String, Integer> target, Map<String, Integer> derived) {
        target.keySet().removeIf(key -> PlayerDiscards.STAT_HEAP_NON_ORIGIN_COUNT.equals(key)
                || PlayerDiscards.STAT_ORIGIN_INDIVIDUAL_COUNT.equals(key)
                || key.startsWith(PREFIX_HEAP_CATEGORY)
                || key.startsWith(PREFIX_HEAP_PHYSICAL)
                || key.startsWith(PREFIX_SMALL_CHOICE));
        target.putAll(derived);
    }

    private static List<DiscardRecord> ringHistory(List<DiscardRecord> history) {
        if (history.size() <= DISCARD_HISTORY_RING_LIMIT) {
            return List.copyOf(history);
        }
        return List.copyOf(history.subList(history.size() - DISCARD_HISTORY_RING_LIMIT, history.size()));
    }

    private static void mergeMax(Map<String, Integer> target, Map<String, Integer> derived) {
        for (Map.Entry<String, Integer> entry : derived.entrySet()) {
            mergeMax(target, entry.getKey(), entry.getValue());
        }
    }

    private static void mergeMax(Map<String, Integer> target, String key, int value) {
        target.merge(key, Math.max(0, value), Math::max);
    }

    private static void addSaturating(Map<String, Integer> target, String key, int delta) {
        if (delta <= 0) {
            return;
        }
        int current = Math.max(0, target.getOrDefault(key, 0));
        long next = (long) current + delta;
        target.put(key, next >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) next);
    }

    public static String heapCategoryKey(String category) {
        return PREFIX_HEAP_CATEGORY + category;
    }

    public static String heapPhysicalKey(String originType, String itemId) {
        return PREFIX_HEAP_PHYSICAL + originType + "|" + itemId;
    }

    public static String smallChoiceKey(String originType) {
        return PREFIX_SMALL_CHOICE + originType;
    }

    /** lint/検証用の現行キー形。将来キーを足すときは許可形とselftestを同時に更新する。 */
    public static boolean isSupportedStatisticsKey(String key) {
        if (STAT_TOTAL_COUNT.equals(key)
                || STAT_DISCARD_EVENT_COUNT.equals(key)
                || STAT_HEAP_NON_ORIGIN_COUNT.equals(key)
                || STAT_ORIGIN_INDIVIDUAL_COUNT.equals(key)) {
            return true;
        }
        if (key.startsWith(PREFIX_ITEM) || key.startsWith(PREFIX_CHAPTER_AFFINITY)) {
            String suffix = key.substring(key.indexOf(':') + 1);
            return !suffix.isEmpty() && suffix.indexOf('|') < 0 && !key.matches(".*:\\d+$");
        }
        if (key.startsWith(PREFIX_HEAP_CATEGORY)) {
            return DiscardClassification.HEAP_CATEGORIES.contains(key.substring(PREFIX_HEAP_CATEGORY.length()));
        }
        if (key.startsWith(PREFIX_HEAP_PHYSICAL)) {
            String suffix = key.substring(PREFIX_HEAP_PHYSICAL.length());
            String[] parts = suffix.split("\\|", -1);
            return parts.length == 2
                    && DiscardClassification.PHYSICAL_ORIGIN_TYPES.contains(parts[0])
                    && !parts[1].isEmpty()
                    && !key.matches(".*:\\d+$");
        }
        if (key.startsWith(PREFIX_SMALL_CHOICE)) {
            return DiscardClassification.PHYSICAL_ORIGIN_TYPES.contains(key.substring(PREFIX_SMALL_CHOICE.length()));
        }
        return false;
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
        Map<String, Integer> nextStats = new HashMap<>(discardStatistics);
        int count = Math.max(0, record.count());
        addSaturating(nextStats, STAT_TOTAL_COUNT, count);
        addSaturating(nextStats, PREFIX_ITEM + record.itemId(), count);
        if (!record.chapterAffinity().isEmpty()) {
            addSaturating(nextStats, PREFIX_CHAPTER_AFFINITY + record.chapterAffinity(), count);
        }
        // 詳細履歴ringと生涯統計は同じimmutable更新で進める。統計だけ失われてheap表示が巻き戻る形を防ぐ。
        ensureHeapStatisticKeys(nextStats);
        addSaturating(nextStats, STAT_DISCARD_EVENT_COUNT, 1);
        accumulateHeapRecord(nextStats, record);
        return copy(discardSiteGenerated, molderDegree, expansionStage, discoveredForeignObjects, ringHistory(nextHistory), Map.copyOf(nextStats), acquiredLoreIds, registeredSalvageKeys, invitationTriggers);
    }

    public int statistic(String key) {
        return Math.max(0, discardStatistics.getOrDefault(key, 0));
    }

    public int discardEventCount() {
        return statistic(STAT_DISCARD_EVENT_COUNT);
    }

    public boolean hasEverDiscarded() {
        return discardEventCount() > 0 || !discardHistory.isEmpty();
    }

    public int heapNonOriginCount() {
        return statistic(STAT_HEAP_NON_ORIGIN_COUNT);
    }

    public int originIndividualCount() {
        return statistic(STAT_ORIGIN_INDIVIDUAL_COUNT);
    }

    /** 新しい順の直近履歴。表示用で、永続正本そのものではない。 */
    public List<DiscardRecord> recentDiscardHistory(int limit) {
        int size = Math.min(Math.max(0, limit), discardHistory.size());
        List<DiscardRecord> recent = new ArrayList<>(size);
        for (int index = discardHistory.size() - 1; index >= discardHistory.size() - size; index--) {
            recent.add(discardHistory.get(index));
        }
        return List.copyOf(recent);
    }

    /** flag化後は初出順を復元できないため、少なくとも実行環境でぶれない辞書順で返す。 */
    public Set<String> smallChoiceTypes() {
        TreeSet<String> types = new TreeSet<>();
        for (Map.Entry<String, Integer> entry : discardStatistics.entrySet()) {
            if (entry.getKey().startsWith(PREFIX_SMALL_CHOICE) && entry.getValue() > 0) {
                types.add(entry.getKey().substring(PREFIX_SMALL_CHOICE.length()));
            }
        }
        return java.util.Collections.unmodifiableSortedSet(types);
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
