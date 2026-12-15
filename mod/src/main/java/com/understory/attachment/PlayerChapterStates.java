package com.understory.attachment;

import com.understory.chapter.ChapterProgressData;
import com.understory.content.PlacementIdMigration;
import com.understory.save.NbtAttachmentSerializer;
import com.understory.save.SaveSchemaSupport;
import com.understory.save.UnknownTagFields;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** HG-0108b：章IDごとの個人状態と、配置ID keyedなinteraction stateの正本。 */
public record PlayerChapterStates(
        int schemaVersion,
        boolean legacyChapter01Migrated,
        Map<String, ChapterState> chapters,
        Map<String, InteractionRecord> interactions,
        String forecastTarget,
        String forecastFingerprint,
        UnknownTagFields unknownFields) {
    public static final int CURRENT_SCHEMA_VERSION = 2;
    public static final PlayerChapterStates EMPTY = new PlayerChapterStates(
            CURRENT_SCHEMA_VERSION, false, Map.of(), Map.of(), "", "", UnknownTagFields.empty());
    public static final NbtAttachmentSerializer<PlayerChapterStates> SERIALIZER = new NbtAttachmentSerializer<>(
            (tag, provider) -> fromTag(tag),
            (value, provider) -> value.toTag());

    private static final Set<String> ROOT_KEYS = Set.of(
            "schema_version", "legacy_chapter01_migrated", "chapters", "interactions",
            "forecast_target", "forecast_fingerprint");
    private static final Set<String> CHAPTER_KEYS = Set.of(
            "final_page_received", "final_page_overflow_dropped", "ending_screen_auto_opened",
            "ending_role", "ending", "record_written", "registry_state", "forecast_target",
            "preview_deliveries", "hook_states");
    private static final Set<String> PREVIEW_KEYS = Set.of("written", "line");
    private static final Set<String> INTERACTION_KEYS = Set.of("opened", "first_item");

    public record PreviewDelivery(boolean written, String line, UnknownTagFields unknownFields) {
        public PreviewDelivery {
            line = line == null ? "" : line;
            unknownFields = unknownFields == null ? UnknownTagFields.empty() : unknownFields;
        }
    }

    public record InteractionRecord(boolean opened, String firstItem, UnknownTagFields unknownFields) {
        public InteractionRecord {
            firstItem = firstItem == null ? "" : firstItem;
            unknownFields = unknownFields == null ? UnknownTagFields.empty() : unknownFields;
        }

        public InteractionRecord openedWith(String first) {
            return new InteractionRecord(true, first == null ? "" : first, unknownFields);
        }
    }

    public record ChapterState(
            boolean finalPageReceived,
            boolean finalPageOverflowDropped,
            boolean endingScreenAutoOpened,
            String endingRole,
            String ending,
            boolean recordWritten,
            String registryState,
            String forecastTarget,
            Map<String, PreviewDelivery> previewDeliveries,
            CompoundTag hookStates,
            UnknownTagFields unknownFields) {
        public static final ChapterState EMPTY = new ChapterState(
                false, false, false, "", "", false, "", "", Map.of(), new CompoundTag(), UnknownTagFields.empty());

        public ChapterState {
            endingRole = endingRole == null ? "" : endingRole;
            ending = ending == null ? "" : ending;
            registryState = registryState == null ? "" : registryState;
            forecastTarget = forecastTarget == null ? "" : forecastTarget;
            previewDeliveries = immutableCopy(previewDeliveries);
            hookStates = hookStates == null ? new CompoundTag() : hookStates.copy();
            unknownFields = unknownFields == null ? UnknownTagFields.empty() : unknownFields;
        }

        @Override
        public CompoundTag hookStates() {
            return hookStates.copy();
        }

        public boolean previewWritten(String targetChapter) {
            PreviewDelivery delivery = previewDeliveries.get(targetChapter);
            return delivery != null && delivery.written();
        }

        public String previewLine(String targetChapter) {
            PreviewDelivery delivery = previewDeliveries.get(targetChapter);
            return delivery == null ? "" : delivery.line();
        }

        public boolean hookFlag(String key) {
            return hookStates.getBoolean(key);
        }

        public ChapterState withFinalPage(boolean overflowDropped) {
            return new ChapterState(true, finalPageOverflowDropped || overflowDropped, endingScreenAutoOpened,
                    endingRole, ending, recordWritten, registryState, forecastTarget,
                    previewDeliveries, hookStates, unknownFields);
        }

        public ChapterState withEndingScreenAutoOpened() {
            return new ChapterState(finalPageReceived, finalPageOverflowDropped, true,
                    endingRole, ending, recordWritten, registryState, forecastTarget,
                    previewDeliveries, hookStates, unknownFields);
        }

        public ChapterState withPersonalRecord(String role, String endingId) {
            return new ChapterState(finalPageReceived, finalPageOverflowDropped, endingScreenAutoOpened,
                    role, endingId, true, registryState, forecastTarget,
                    previewDeliveries, hookStates, unknownFields);
        }

        public ChapterState withRegistry(String registry, String target) {
            return new ChapterState(finalPageReceived, finalPageOverflowDropped, endingScreenAutoOpened,
                    endingRole, ending, recordWritten, registry, target,
                    previewDeliveries, hookStates, unknownFields);
        }

        public ChapterState withPreviewWritten(String targetChapter, String line) {
            Map<String, PreviewDelivery> updated = new LinkedHashMap<>(previewDeliveries);
            PreviewDelivery existing = updated.get(targetChapter);
            UnknownTagFields unknown = existing == null ? UnknownTagFields.empty() : existing.unknownFields();
            updated.put(targetChapter, new PreviewDelivery(true, line, unknown));
            return new ChapterState(finalPageReceived, finalPageOverflowDropped, endingScreenAutoOpened,
                    endingRole, ending, recordWritten, registryState, forecastTarget,
                    updated, hookStates, unknownFields);
        }

        public ChapterState withHookFlag(String key, boolean value) {
            CompoundTag hooks = hookStates.copy();
            hooks.putBoolean(key, value);
            return new ChapterState(finalPageReceived, finalPageOverflowDropped, endingScreenAutoOpened,
                    endingRole, ending, recordWritten, registryState, forecastTarget,
                    previewDeliveries, hooks, unknownFields);
        }
    }

    public PlayerChapterStates {
        chapters = immutableCopy(chapters);
        interactions = immutableCopy(interactions);
        forecastTarget = forecastTarget == null ? "" : forecastTarget;
        forecastFingerprint = forecastFingerprint == null ? "" : forecastFingerprint;
        unknownFields = unknownFields == null ? UnknownTagFields.empty() : unknownFields;
    }

    /** HG-0108e：forecast cacheの書き戻し。正本は常に現在の入力で、cacheはfingerprintつきの写し。 */
    public PlayerChapterStates withForecast(String target, String fingerprint) {
        return new PlayerChapterStates(schemaVersion, legacyChapter01Migrated, chapters, interactions,
                target == null ? "" : target, fingerprint == null ? "" : fingerprint, unknownFields);
    }

    public static PlayerChapterStates get(ServerPlayer player) {
        PlayerChapterStates state = player.getData(UnderstoryAttachments.PLAYER_CHAPTER_STATES.get());
        if (state.legacyChapter01Migrated()) {
            return state;
        }
        PlayerChapter01State legacy = player.getData(UnderstoryAttachments.PLAYER_CHAPTER01.get());
        PlayerChapterStates migrated = state.migrateLegacyChapter01(legacy);
        player.setData(UnderstoryAttachments.PLAYER_CHAPTER_STATES.get(), migrated);
        // NeoForge 21.1のAttachmentHolderはremoveDataを持つ。既知値も未知keyも新stateへ移した後は、
        // 旧keyを保存へ残し続けず、registry登録だけを旧world読込用へ残す。
        player.removeData(UnderstoryAttachments.PLAYER_CHAPTER01.get());
        return migrated;
    }

    public static void update(ServerPlayer player, Function<PlayerChapterStates, PlayerChapterStates> updater) {
        player.setData(UnderstoryAttachments.PLAYER_CHAPTER_STATES.get(), updater.apply(get(player)));
    }

    public static PlayerChapterStates fromTag(CompoundTag tag) {
        SaveSchemaSupport.VersionRead version = SaveSchemaSupport.readVersion(tag, "player_chapter_states", CURRENT_SCHEMA_VERSION);
        Map<String, ChapterState> chapters = new LinkedHashMap<>();
        CompoundTag chapterRows = tag.getCompound("chapters");
        for (String chapterId : chapterRows.getAllKeys()) {
            String canonicalChapterId = ChapterProgressData.canonicalChapterId(chapterId);
            ChapterState loaded = chapterFromTag(chapterRows.getCompound(chapterId));
            ChapterState existing = chapters.get(canonicalChapterId);
            if (existing == null) {
                chapters.put(canonicalChapterId, loaded);
            } else if (canonicalChapterId.equals(chapterId)) {
                chapters.put(canonicalChapterId, mergeChapterState(loaded, existing));
            } else {
                chapters.put(canonicalChapterId, mergeChapterState(existing, loaded));
            }
        }
        Map<String, InteractionRecord> interactions = new LinkedHashMap<>();
        CompoundTag interactionRows = tag.getCompound("interactions");
        for (String placementId : interactionRows.getAllKeys()) {
            String canonicalPlacementId = PlacementIdMigration.canonicalize(placementId);
            InteractionRecord loaded = interactionFromTag(interactionRows.getCompound(placementId));
            InteractionRecord existing = interactions.get(canonicalPlacementId);
            if (existing == null) {
                interactions.put(canonicalPlacementId, loaded);
            } else if (canonicalPlacementId.equals(placementId)) {
                interactions.put(canonicalPlacementId, mergeInteractionRecord(loaded, existing));
            } else {
                interactions.put(canonicalPlacementId, mergeInteractionRecord(existing, loaded));
            }
        }
        return new PlayerChapterStates(
                Math.max(version.storedVersion(), CURRENT_SCHEMA_VERSION),
                tag.getBoolean("legacy_chapter01_migrated"),
                chapters,
                interactions,
                tag.getString("forecast_target"),
                tag.getString("forecast_fingerprint"),
                UnknownTagFields.capture(tag, ROOT_KEYS));
    }

    private static ChapterState chapterFromTag(CompoundTag row) {
        Map<String, PreviewDelivery> previews = new LinkedHashMap<>();
        CompoundTag previewRows = row.getCompound("preview_deliveries");
        for (String target : previewRows.getAllKeys()) {
            CompoundTag previewRow = previewRows.getCompound(target);
            previews.put(target, new PreviewDelivery(
                    previewRow.getBoolean("written"),
                    previewRow.getString("line"),
                    UnknownTagFields.capture(previewRow, PREVIEW_KEYS)));
        }
        return new ChapterState(
                row.getBoolean("final_page_received"),
                row.getBoolean("final_page_overflow_dropped"),
                row.getBoolean("ending_screen_auto_opened"),
                row.getString("ending_role"),
                row.getString("ending"),
                row.getBoolean("record_written"),
                row.getString("registry_state"),
                row.getString("forecast_target"),
                previews,
                row.getCompound("hook_states"),
                UnknownTagFields.capture(row, CHAPTER_KEYS));
    }

    private static InteractionRecord interactionFromTag(CompoundTag row) {
        return new InteractionRecord(
                row.getBoolean("opened"),
                row.getString("first_item"),
                UnknownTagFields.capture(row, INTERACTION_KEYS));
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        SaveSchemaSupport.writeVersion(tag, schemaVersion);
        tag.putBoolean("legacy_chapter01_migrated", legacyChapter01Migrated);
        CompoundTag chapterRows = new CompoundTag();
        for (Map.Entry<String, ChapterState> entry : chapters.entrySet()) {
            chapterRows.put(entry.getKey(), chapterToTag(entry.getValue()));
        }
        tag.put("chapters", chapterRows);
        CompoundTag interactionRows = new CompoundTag();
        for (Map.Entry<String, InteractionRecord> entry : interactions.entrySet()) {
            CompoundTag row = new CompoundTag();
            row.putBoolean("opened", entry.getValue().opened());
            if (!entry.getValue().firstItem().isEmpty()) {
                row.putString("first_item", entry.getValue().firstItem());
            }
            entry.getValue().unknownFields().mergeInto(row);
            interactionRows.put(entry.getKey(), row);
        }
        tag.put("interactions", interactionRows);
        if (!forecastTarget.isEmpty()) {
            tag.putString("forecast_target", forecastTarget);
            tag.putString("forecast_fingerprint", forecastFingerprint);
        }
        unknownFields.mergeInto(tag);
        return tag;
    }

    private static CompoundTag chapterToTag(ChapterState state) {
        CompoundTag row = new CompoundTag();
        if (state.finalPageReceived()) {
            row.putBoolean("final_page_received", true);
        }
        if (state.finalPageOverflowDropped()) {
            row.putBoolean("final_page_overflow_dropped", true);
        }
        if (state.endingScreenAutoOpened()) {
            row.putBoolean("ending_screen_auto_opened", true);
        }
        if (!state.endingRole().isEmpty()) {
            row.putString("ending_role", state.endingRole());
        }
        if (!state.ending().isEmpty()) {
            row.putString("ending", state.ending());
        }
        if (state.recordWritten()) {
            row.putBoolean("record_written", true);
        }
        if (!state.registryState().isEmpty()) {
            row.putString("registry_state", state.registryState());
        }
        if (!state.forecastTarget().isEmpty()) {
            row.putString("forecast_target", state.forecastTarget());
        }
        CompoundTag previews = new CompoundTag();
        for (Map.Entry<String, PreviewDelivery> preview : state.previewDeliveries().entrySet()) {
            CompoundTag previewRow = new CompoundTag();
            previewRow.putBoolean("written", preview.getValue().written());
            if (!preview.getValue().line().isEmpty()) {
                previewRow.putString("line", preview.getValue().line());
            }
            preview.getValue().unknownFields().mergeInto(previewRow);
            previews.put(preview.getKey(), previewRow);
        }
        row.put("preview_deliveries", previews);
        row.put("hook_states", state.hookStates().copy());
        state.unknownFields().mergeInto(row);
        return row;
    }

    /** legacy attachmentと新schemaが両方あるpartial migrationでも、booleanはOR、scalarは新schema優先でmergeする。 */
    public PlayerChapterStates migrateLegacyChapter01(PlayerChapter01State legacy) {
        if (!hasLegacyGameplayState(legacy)) {
            return new PlayerChapterStates(schemaVersion, true, chapters, interactions,
                    forecastTarget, forecastFingerprint,
                    legacy.unknownFields().mergedWithPriority(unknownFields));
        }
        ChapterState legacyChapter = legacyChapterState(legacy);
        Map<String, ChapterState> updatedChapters = new LinkedHashMap<>(chapters);
        ChapterState existing = updatedChapters.get(ChapterProgressData.CHAPTER01_CANONICAL);
        updatedChapters.put(ChapterProgressData.CHAPTER01_CANONICAL,
                existing == null ? legacyChapter : mergeChapterState(existing, legacyChapter));

        Map<String, InteractionRecord> updatedInteractions = new LinkedHashMap<>();
        for (Map.Entry<String, PlayerChapter01State.ChestRecord> chest : legacy.chests().entrySet()) {
            updatedInteractions.put(chest.getKey(), new InteractionRecord(
                    chest.getValue().opened(), chest.getValue().firstItem(), UnknownTagFields.empty()));
        }
        for (Map.Entry<String, InteractionRecord> current : interactions.entrySet()) {
            InteractionRecord legacyRecord = updatedInteractions.get(current.getKey());
            if (legacyRecord == null) {
                updatedInteractions.put(current.getKey(), current.getValue());
                continue;
            }
            String firstItem = current.getValue().firstItem().isEmpty()
                    ? legacyRecord.firstItem() : current.getValue().firstItem();
            UnknownTagFields unknown = legacyRecord.unknownFields().mergedWithPriority(current.getValue().unknownFields());
            updatedInteractions.put(current.getKey(), new InteractionRecord(
                    current.getValue().opened() || legacyRecord.opened(), firstItem, unknown));
        }
        return new PlayerChapterStates(schemaVersion, true, updatedChapters, updatedInteractions,
                forecastTarget, forecastFingerprint,
                legacy.unknownFields().mergedWithPriority(unknownFields));
    }


    private static boolean hasLegacyGameplayState(PlayerChapter01State legacy) {
        return legacy.blankFinalPageReceived()
                || legacy.blankFinalPageOverflowDropped()
                || legacy.endingScreenAutoOpened()
                || !legacy.chapter01EndingRole().isEmpty()
                || !legacy.chapter01Ending().isEmpty()
                || legacy.chapter01RecordWritten()
                || !legacy.chapterRegistryChapter01().isEmpty()
                || !legacy.forecastTarget().isEmpty()
                || legacy.forecastHarborWritten()
                || !legacy.forecastHarborLine().isEmpty()
                || legacy.farmRevealSeen()
                || !legacy.chests().isEmpty();
    }

    private static ChapterState legacyChapterState(PlayerChapter01State legacy) {
        String target = legacy.forecastTarget();
        if (target.isEmpty() && (legacy.forecastHarborWritten() || !legacy.forecastHarborLine().isEmpty())) {
            target = "chapter02_unread_harbor";
        }
        Map<String, PreviewDelivery> previews = new LinkedHashMap<>();
        if (legacy.forecastHarborWritten() || !legacy.forecastHarborLine().isEmpty()) {
            previews.put(target, new PreviewDelivery(legacy.forecastHarborWritten(), legacy.forecastHarborLine(), UnknownTagFields.empty()));
        }
        CompoundTag hooks = new CompoundTag();
        if (legacy.farmRevealSeen()) {
            hooks.putBoolean("farm_reveal_seen", true);
        }
        return new ChapterState(
                legacy.blankFinalPageReceived(),
                legacy.blankFinalPageOverflowDropped(),
                legacy.endingScreenAutoOpened(),
                legacy.chapter01EndingRole(),
                legacy.chapter01Ending(),
                legacy.chapter01RecordWritten(),
                legacy.chapterRegistryChapter01(),
                target,
                previews,
                hooks,
                UnknownTagFields.empty());
    }

    private static ChapterState mergeChapterState(ChapterState current, ChapterState legacy) {
        Map<String, PreviewDelivery> previews = new LinkedHashMap<>(legacy.previewDeliveries());
        for (Map.Entry<String, PreviewDelivery> currentPreview : current.previewDeliveries().entrySet()) {
            PreviewDelivery legacyPreview = previews.get(currentPreview.getKey());
            if (legacyPreview == null) {
                previews.put(currentPreview.getKey(), currentPreview.getValue());
            } else {
                String line = currentPreview.getValue().line().isEmpty()
                        ? legacyPreview.line() : currentPreview.getValue().line();
                previews.put(currentPreview.getKey(), new PreviewDelivery(
                        currentPreview.getValue().written() || legacyPreview.written(), line,
                        legacyPreview.unknownFields().mergedWithPriority(currentPreview.getValue().unknownFields())));
            }
        }
        CompoundTag hooks = legacy.hookStates().copy();
        mergeHookTag(hooks, current.hookStates());
        return new ChapterState(
                current.finalPageReceived() || legacy.finalPageReceived(),
                current.finalPageOverflowDropped() || legacy.finalPageOverflowDropped(),
                current.endingScreenAutoOpened() || legacy.endingScreenAutoOpened(),
                current.endingRole().isEmpty() ? legacy.endingRole() : current.endingRole(),
                current.ending().isEmpty() ? legacy.ending() : current.ending(),
                current.recordWritten() || legacy.recordWritten(),
                current.registryState().isEmpty() ? legacy.registryState() : current.registryState(),
                current.forecastTarget().isEmpty() ? legacy.forecastTarget() : current.forecastTarget(),
                previews,
                hooks,
                legacy.unknownFields().mergedWithPriority(current.unknownFields()));
    }

    private static void mergeHookTag(CompoundTag base, CompoundTag priority) {
        for (String key : priority.getAllKeys()) {
            Tag priorityValue = priority.get(key);
            if (priorityValue == null) {
                continue;
            }
            Tag baseValue = base.get(key);
            if (baseValue == null) {
                base.put(key, priorityValue.copy());
            } else if (baseValue instanceof CompoundTag baseCompound && priorityValue instanceof CompoundTag priorityCompound) {
                mergeHookTag(baseCompound, priorityCompound);
            } else if (baseValue.getId() == Tag.TAG_BYTE && priorityValue.getId() == Tag.TAG_BYTE) {
                base.putBoolean(key, base.getBoolean(key) || priority.getBoolean(key));
            } else {
                base.put(key, priorityValue.copy());
            }
        }
    }

    public ChapterState chapter(String chapterId) {
        return chapters.getOrDefault(ChapterProgressData.canonicalChapterId(chapterId), ChapterState.EMPTY);
    }

    public PlayerChapterStates withChapter(String chapterId, ChapterState state) {
        Map<String, ChapterState> updated = new LinkedHashMap<>(chapters);
        updated.put(ChapterProgressData.canonicalChapterId(chapterId), state);
        return new PlayerChapterStates(schemaVersion, legacyChapter01Migrated, updated, interactions,
                forecastTarget, forecastFingerprint, unknownFields);
    }

    public PlayerChapterStates updateChapter(String chapterId, Function<ChapterState, ChapterState> updater) {
        String canonical = ChapterProgressData.canonicalChapterId(chapterId);
        return withChapter(canonical, updater.apply(chapter(canonical)));
    }

    private static InteractionRecord mergeInteractionRecord(InteractionRecord priority, InteractionRecord secondary) {
        String firstItem = priority.firstItem().isEmpty() ? secondary.firstItem() : priority.firstItem();
        return new InteractionRecord(priority.opened() || secondary.opened(), firstItem,
                secondary.unknownFields().mergedWithPriority(priority.unknownFields()));
    }

    public boolean interactionOpened(String placementId) {
        InteractionRecord record = interactions.get(PlacementIdMigration.canonicalize(placementId));
        return record != null && record.opened();
    }

    public InteractionRecord interaction(String placementId) {
        return interactions.getOrDefault(PlacementIdMigration.canonicalize(placementId),
                new InteractionRecord(false, "", UnknownTagFields.empty()));
    }

    public PlayerChapterStates withInteractionOpened(String placementId, String firstItem) {
        String canonicalPlacementId = PlacementIdMigration.canonicalize(placementId);
        Map<String, InteractionRecord> updated = new LinkedHashMap<>(interactions);
        InteractionRecord existing = updated.getOrDefault(canonicalPlacementId,
                new InteractionRecord(false, "", UnknownTagFields.empty()));
        updated.put(canonicalPlacementId, existing.openedWith(firstItem));
        return new PlayerChapterStates(schemaVersion, legacyChapter01Migrated, chapters, updated,
                forecastTarget, forecastFingerprint, unknownFields);
    }

    private static <T> Map<String, T> immutableCopy(Map<String, T> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }
}
