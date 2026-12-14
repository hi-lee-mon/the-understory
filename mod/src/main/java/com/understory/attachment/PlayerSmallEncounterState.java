package com.understory.attachment;

import com.understory.content.PlacementIdMigration;
import com.understory.save.NbtAttachmentSerializer;
import com.understory.save.SaveSchemaSupport;
import com.understory.save.UnknownTagFields;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** 小遭遇の個人層記録。`sites` を正本索引、rootは最新siteの後方互換投影として保持する。 */
public record PlayerSmallEncounterState(
        int schemaVersion,
        String latestSite,
        long lastSmallCompassGameTime,
        Map<String, EncounterRecord> sites,
        UnknownTagFields unknownFields,
        UnknownTagFields unknownSiteEntries) {
    public static final int CURRENT_SCHEMA_VERSION = 2;
    public static final PlayerSmallEncounterState EMPTY = new PlayerSmallEncounterState(
            CURRENT_SCHEMA_VERSION, "", 0L, Map.of(), UnknownTagFields.empty(), UnknownTagFields.empty());
    public static final NbtAttachmentSerializer<PlayerSmallEncounterState> SERIALIZER = new NbtAttachmentSerializer<>(
            (tag, provider) -> fromTag(tag),
            (value, provider) -> value.toTag());

    private static final Set<String> ROOT_KNOWN_KEYS = Set.of(
            "schema_version", "site", "result", "choice", "unfinished_page", "fallback_core", "fixed_core",
            "core_delivery_id", "completed_game_time", "unfinished_since_game_time", "last_small_compass_game_time", "sites");
    private static final Set<String> SITE_KNOWN_KEYS = Set.of(
            "site", "result", "choice", "unfinished_page", "fallback_core", "fixed_core",
            "core_delivery_id", "completed_game_time", "unfinished_since_game_time", "last_small_compass_game_time");

    public record EncounterRecord(
            String site,
            String result,
            String choice,
            boolean unfinishedPage,
            boolean fallbackCore,
            boolean fixedCore,
            String coreDeliveryId,
            long completedGameTime,
            long unfinishedSinceGameTime,
            long lastSmallCompassGameTime,
            UnknownTagFields unknownFields) {
        public static final EncounterRecord EMPTY = new EncounterRecord(
                "", "", "", false, false, false, "", 0L, 0L, 0L, UnknownTagFields.empty());

        public EncounterRecord {
            site = site == null ? "" : site;
            result = result == null ? "" : result;
            choice = choice == null ? "" : choice;
            coreDeliveryId = coreDeliveryId == null ? "" : coreDeliveryId;
            unknownFields = unknownFields == null ? UnknownTagFields.empty() : unknownFields;
        }

        public static EncounterRecord empty(String site) {
            return new EncounterRecord(site, "", "", false, false, false, "", 0L, 0L, 0L, UnknownTagFields.empty());
        }

        public boolean meaningful() {
            return !result.isEmpty() || !choice.isEmpty() || unfinishedPage || fallbackCore || fixedCore
                    || !coreDeliveryId.isEmpty() || completedGameTime != 0L || unfinishedSinceGameTime != 0L;
        }

        public EncounterRecord withSite(String newSite) {
            return new EncounterRecord(newSite, result, choice, unfinishedPage, fallbackCore, fixedCore,
                    coreDeliveryId, completedGameTime, unfinishedSinceGameTime, lastSmallCompassGameTime, unknownFields);
        }

        public EncounterRecord withLastSmallCompassGameTime(long gameTime) {
            return new EncounterRecord(site, result, choice, unfinishedPage, fallbackCore, fixedCore,
                    coreDeliveryId, completedGameTime, unfinishedSinceGameTime, gameTime, unknownFields);
        }

        private EncounterRecord withUnknownFields(UnknownTagFields newUnknownFields) {
            return new EncounterRecord(site, result, choice, unfinishedPage, fallbackCore, fixedCore,
                    coreDeliveryId, completedGameTime, unfinishedSinceGameTime, lastSmallCompassGameTime, newUnknownFields);
        }

        private EncounterRecord withLifecycleTimes(long newCompletedGameTime, long newUnfinishedSinceGameTime) {
            return new EncounterRecord(site, result, choice, unfinishedPage, fallbackCore, fixedCore,
                    coreDeliveryId, newCompletedGameTime, newUnfinishedSinceGameTime, lastSmallCompassGameTime, unknownFields);
        }

        private static EncounterRecord fromTag(CompoundTag tag, boolean captureUnknown) {
            Set<String> claimed = captureUnknown ? SITE_KNOWN_KEYS : Set.of();
            return new EncounterRecord(
                    tag.getString("site"),
                    tag.getString("result"),
                    tag.getString("choice"),
                    tag.getBoolean("unfinished_page"),
                    tag.getBoolean("fallback_core"),
                    tag.getBoolean("fixed_core"),
                    canonicalFixedCoreDelivery(tag.getBoolean("fixed_core"), tag.getString("core_delivery_id")),
                    tag.getLong("completed_game_time"),
                    tag.getLong("unfinished_since_game_time"),
                    tag.getLong("last_small_compass_game_time"),
                    captureUnknown ? UnknownTagFields.capture(tag, claimed) : UnknownTagFields.empty());
        }

        private void writeInto(CompoundTag tag, boolean includeCompassTime) {
            if (!site.isEmpty()) {
                tag.putString("site", site);
            }
            if (!result.isEmpty()) {
                tag.putString("result", result);
            }
            if (!choice.isEmpty()) {
                tag.putString("choice", choice);
            }
            if (unfinishedPage) {
                tag.putBoolean("unfinished_page", true);
            }
            if (fallbackCore) {
                tag.putBoolean("fallback_core", true);
            }
            if (fixedCore) {
                tag.putBoolean("fixed_core", true);
            }
            if (!coreDeliveryId.isEmpty()) {
                tag.putString("core_delivery_id", coreDeliveryId);
            }
            if (completedGameTime != 0L) {
                tag.putLong("completed_game_time", completedGameTime);
            }
            if (unfinishedSinceGameTime != 0L) {
                tag.putLong("unfinished_since_game_time", unfinishedSinceGameTime);
            }
            if (includeCompassTime && lastSmallCompassGameTime != 0L) {
                tag.putLong("last_small_compass_game_time", lastSmallCompassGameTime);
            }
        }

        private CompoundTag toTag() {
            CompoundTag tag = new CompoundTag();
            writeInto(tag, true);
            unknownFields.mergeInto(tag);
            return tag;
        }

        private long recencyTime() {
            return Math.max(completedGameTime, unfinishedSinceGameTime);
        }
    }

    public PlayerSmallEncounterState {
        latestSite = latestSite == null ? "" : latestSite;
        sites = immutableCopy(sites);
        unknownFields = unknownFields == null ? UnknownTagFields.empty() : unknownFields;
        unknownSiteEntries = unknownSiteEntries == null ? UnknownTagFields.empty() : unknownSiteEntries;
    }

    public EncounterRecord latest() {
        return sites.getOrDefault(latestSite, EncounterRecord.empty(latestSite));
    }

    public static PlayerSmallEncounterState fromTag(CompoundTag tag) {
        SaveSchemaSupport.VersionRead version = SaveSchemaSupport.readVersion(tag, "player_small_encounter", CURRENT_SCHEMA_VERSION);
        EncounterRecord rootRecord = EncounterRecord.fromTag(tag, false);
        Map<String, EncounterRecord> sites = new LinkedHashMap<>();
        UnknownTagFields unknownSiteEntries = UnknownTagFields.empty();
        if (tag.contains("sites", Tag.TAG_COMPOUND)) {
            CompoundTag sitesTag = tag.getCompound("sites");
            Set<String> claimedSiteKeys = new HashSet<>();
            for (String siteKey : sitesTag.getAllKeys()) {
                if (sitesTag.getTagType(siteKey) != Tag.TAG_COMPOUND) {
                    continue;
                }
                CompoundTag entryTag = sitesTag.getCompound(siteKey);
                String entrySite = entryTag.getString("site");
                if (!entrySite.isEmpty() && !entrySite.equals(siteKey)) {
                    continue;
                }
                EncounterRecord entry = EncounterRecord.fromTag(entryTag, true).withSite(siteKey);
                sites.put(siteKey, entry);
                claimedSiteKeys.add(siteKey);
            }
            unknownSiteEntries = UnknownTagFields.capture(sitesTag, claimedSiteKeys);
        }

        Map<String, EncounterRecord> migratedSites = new LinkedHashMap<>(sites);
        String indicatedSite = rootRecord.site();
        if (indicatedSite.isEmpty() && rootRecord.meaningful()) {
            indicatedSite = "stagnant_hollow";
            rootRecord = rootRecord.withSite(indicatedSite);
        }
        if (rootRecord.meaningful() && !indicatedSite.isEmpty() && !migratedSites.containsKey(indicatedSite)) {
            migratedSites.put(indicatedSite, rootRecord);
        }
        String latestSite = selectLatestSite(migratedSites);
        EncounterRecord latestRecord = migratedSites.getOrDefault(latestSite, EncounterRecord.EMPTY);
        EncounterRecord indicatedRecord = migratedSites.get(indicatedSite);
        if (indicatedRecord != null && !isBetter(latestRecord, indicatedRecord)) {
            latestSite = indicatedSite;
        }
        Set<String> rootClaimed = new HashSet<>(ROOT_KNOWN_KEYS);
        if (tag.contains("sites") && !tag.contains("sites", Tag.TAG_COMPOUND)) {
            rootClaimed.remove("sites");
        }
        return new PlayerSmallEncounterState(
                Math.max(version.storedVersion(), CURRENT_SCHEMA_VERSION),
                latestSite,
                tag.getLong("last_small_compass_game_time"),
                migratedSites,
                UnknownTagFields.capture(tag, rootClaimed),
                unknownSiteEntries);
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        SaveSchemaSupport.writeVersion(tag, schemaVersion);
        latest().writeInto(tag, false);
        if (lastSmallCompassGameTime != 0L) {
            tag.putLong("last_small_compass_game_time", lastSmallCompassGameTime);
        }
        if (!sites.isEmpty() || !unknownSiteEntries.isEmpty()) {
            CompoundTag sitesTag = new CompoundTag();
            for (Map.Entry<String, EncounterRecord> entry : sites.entrySet()) {
                sitesTag.put(entry.getKey(), entry.getValue().toTag());
            }
            unknownSiteEntries.mergeInto(sitesTag);
            tag.put("sites", sitesTag);
        }
        unknownFields.mergeInto(tag);
        return tag;
    }


    /** 固定核として保存された配置IDだけをcanonical化する。由来配送の動的IDには触れない。 */
    private static String canonicalFixedCoreDelivery(boolean fixedCore, String coreDeliveryId) {
        return fixedCore ? PlacementIdMigration.canonicalize(coreDeliveryId) : coreDeliveryId;
    }

    public PlayerSmallEncounterState withSiteRecord(EncounterRecord record) {
        if (record == null || record.site().isEmpty()) {
            return this;
        }
        Map<String, EncounterRecord> updated = new LinkedHashMap<>(sites);
        EncounterRecord existing = updated.get(record.site());
        if (existing == null && record.site().equals(latestSite)) {
            existing = latest();
        }
        EncounterRecord replacement = existing == null ? record : record.withUnknownFields(existing.unknownFields());
        if (existing != null) {
            // v1のwriterは状態遷移で反対側の時刻を消さなかった。0は未設定として既存値を引き継ぐ。
            replacement = replacement.withLifecycleTimes(
                    replacement.completedGameTime() != 0L ? replacement.completedGameTime() : existing.completedGameTime(),
                    replacement.unfinishedSinceGameTime() != 0L ? replacement.unfinishedSinceGameTime() : existing.unfinishedSinceGameTime());
        }
        updated.put(record.site(), replacement);
        return new PlayerSmallEncounterState(schemaVersion, replacement.site(), lastSmallCompassGameTime, updated, unknownFields, unknownSiteEntries);
    }

    public PlayerSmallEncounterState withCompassEmitted(String site, long gameTime) {
        Map<String, EncounterRecord> updated = new LinkedHashMap<>(sites);
        EncounterRecord record = updated.get(site);
        if (record == null && site != null && site.equals(latestSite)) {
            record = latest();
        }
        if (record != null) {
            updated.put(site, record.withLastSmallCompassGameTime(gameTime));
        }
        return new PlayerSmallEncounterState(schemaVersion, latestSite, gameTime, updated, unknownFields, unknownSiteEntries);
    }

    public EncounterRecord recordFor(String site) {
        if (site == null || site.isEmpty()) {
            return EncounterRecord.EMPTY;
        }
        EncounterRecord indexed = sites.get(site);
        if (indexed != null) {
            return indexed;
        }
        if (site.equals(latestSite) || (latestSite.isEmpty() && "stagnant_hollow".equals(site))) {
            return latest();
        }
        return EncounterRecord.empty(site);
    }

    private static String selectLatestSite(Map<String, EncounterRecord> sites) {
        String selectedSite = "";
        EncounterRecord selected = EncounterRecord.EMPTY;
        for (Map.Entry<String, EncounterRecord> entry : sites.entrySet()) {
            if (isBetter(entry.getValue(), selected)) {
                selectedSite = entry.getKey();
                selected = entry.getValue();
            }
        }
        return selectedSite;
    }

    private static boolean isBetter(EncounterRecord candidate, EncounterRecord current) {
        if (candidate.meaningful() != current.meaningful()) {
            return candidate.meaningful();
        }
        return candidate.recencyTime() > current.recencyTime();
    }

    private static <T> Map<String, T> immutableCopy(Map<String, T> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }
}
