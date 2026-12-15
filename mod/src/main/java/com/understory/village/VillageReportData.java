package com.understory.village;

import com.understory.chapter.ChapterProgressData;
import com.understory.save.UnknownTagFields;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/** HG-0108b：発行時の表示内容をsnapshotする村報ledger。templateは後の号を作る入力で、過去号の正本ではない。 */
public class VillageReportData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final String DATA_NAME = "understory_village_reports";

    private static final Set<String> ROOT_KEYS = Set.of(
            "schema_version", "next_issue_number", "legacy_chapter01_migrated", "entries");
    private static final Set<String> ENTRY_KEYS = Set.of(
            "issue_number", "report_type", "chapter_id", "trigger", "title", "headline", "body_pages", "created_tick");

    public record ReportEntry(
            int issueNumber,
            String reportType,
            String chapterId,
            String trigger,
            String title,
            String headline,
            List<String> bodyPages,
            long createdTick,
            UnknownTagFields unknownFields) {
        public ReportEntry {
            bodyPages = List.copyOf(bodyPages);
        }
    }

    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private int nextIssueNumber = 1;
    private boolean legacyChapter01Migrated;
    private final List<ReportEntry> entries = new ArrayList<>();
    private UnknownTagFields unknownFields = UnknownTagFields.empty();

    public VillageReportData() {
    }

    public static VillageReportData create() {
        return new VillageReportData();
    }

    public static VillageReportData get(MinecraftServer server) {
        VillageReportData data = server.overworld().getDataStorage().computeIfAbsent(factory(), DATA_NAME);
        data.migrateLegacyChapter01(server);
        return data;
    }

    public static VillageReportData load(CompoundTag tag, HolderLookup.Provider registries) {
        VillageReportData data = new VillageReportData();
        int loadedVersion = tag.contains("schema_version") ? tag.getInt("schema_version") : 1;
        data.schemaVersion = Math.max(loadedVersion, CURRENT_SCHEMA_VERSION);
        data.nextIssueNumber = Math.max(1, tag.getInt("next_issue_number"));
        data.legacyChapter01Migrated = tag.getBoolean("legacy_chapter01_migrated");
        data.unknownFields = UnknownTagFields.capture(tag, ROOT_KEYS);
        ListTag rows = tag.getList("entries", Tag.TAG_COMPOUND);
        for (int index = 0; index < rows.size(); index++) {
            CompoundTag row = rows.getCompound(index);
            ListTag bodyTag = row.getList("body_pages", Tag.TAG_STRING);
            List<String> bodyPages = new ArrayList<>();
            for (int page = 0; page < bodyTag.size(); page++) {
                bodyPages.add(bodyTag.getString(page));
            }
            data.entries.add(new ReportEntry(
                    row.getInt("issue_number"),
                    row.getString("report_type"),
                    ChapterProgressData.canonicalChapterId(row.getString("chapter_id")),
                    row.getString("trigger"),
                    row.getString("title"),
                    row.getString("headline"),
                    bodyPages,
                    row.getLong("created_tick"),
                    UnknownTagFields.capture(row, ENTRY_KEYS)));
        }
        data.entries.sort(java.util.Comparator.comparingInt(ReportEntry::issueNumber));
        int highest = data.entries.stream().mapToInt(ReportEntry::issueNumber).max().orElse(0);
        data.nextIssueNumber = Math.max(data.nextIssueNumber, highest + 1);
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        schemaVersion = Math.max(schemaVersion, CURRENT_SCHEMA_VERSION);
        tag.putInt("schema_version", schemaVersion);
        tag.putInt("next_issue_number", nextIssueNumber);
        tag.putBoolean("legacy_chapter01_migrated", legacyChapter01Migrated);
        ListTag rows = new ListTag();
        for (ReportEntry entry : entries) {
            CompoundTag row = new CompoundTag();
            row.putInt("issue_number", entry.issueNumber());
            row.putString("report_type", entry.reportType());
            row.putString("chapter_id", entry.chapterId());
            row.putString("trigger", entry.trigger());
            row.putString("title", entry.title());
            row.putString("headline", entry.headline());
            ListTag bodyPages = new ListTag();
            for (String page : entry.bodyPages()) {
                bodyPages.add(StringTag.valueOf(page));
            }
            row.put("body_pages", bodyPages);
            row.putLong("created_tick", entry.createdTick());
            entry.unknownFields().mergeInto(row);
            rows.add(row);
        }
        tag.put("entries", rows);
        unknownFields.mergeInto(tag);
        return tag;
    }

    /** 発行済みなら既存entryを返し、未発行なら次号を採番する。号数は章やtriggerへ固定しない。 */
    public ReportEntry issue(String reportType, String chapterId, String trigger, String title, String headline,
                             List<String> bodyPages, long createdTick) {
        String canonicalChapterId = ChapterProgressData.canonicalChapterId(chapterId);
        ReportEntry existing = find(reportType, canonicalChapterId, trigger);
        if (existing != null) {
            return existing;
        }
        ReportEntry entry = new ReportEntry(nextIssueNumber, reportType, canonicalChapterId, trigger,
                title, headline, bodyPages, createdTick, UnknownTagFields.empty());
        entries.add(entry);
        nextIssueNumber++;
        setDirty();
        return entry;
    }

    /** 種別が違う号は同じtriggerでも別entryとして扱う。UI互換のtrigger検索は最初の1件だけ返す。 */
    public ReportEntry find(String reportType, String chapterId, String trigger) {
        String canonicalChapterId = ChapterProgressData.canonicalChapterId(chapterId);
        for (ReportEntry entry : entries) {
            if (reportType.equals(entry.reportType()) && canonicalChapterId.equals(entry.chapterId())
                    && trigger.equals(entry.trigger())) {
                return entry;
            }
        }
        return null;
    }

    public ReportEntry find(String chapterId, String trigger) {
        String canonicalChapterId = ChapterProgressData.canonicalChapterId(chapterId);
        for (ReportEntry entry : entries) {
            if (canonicalChapterId.equals(entry.chapterId()) && trigger.equals(entry.trigger())) {
                return entry;
            }
        }
        return null;
    }

    public boolean hasEntries() {
        return !entries.isEmpty();
    }

    public int entryCount() {
        return entries.size();
    }

    public List<ReportEntry> entries() {
        return Collections.unmodifiableList(entries);
    }

    public int nextIssueNumber() {
        return nextIssueNumber;
    }

    public boolean legacyChapter01Migrated() {
        return legacyChapter01Migrated;
    }

    public int schemaVersion() {
        return schemaVersion;
    }

    public UnknownTagFields unknownFields() {
        return unknownFields;
    }

    private void migrateLegacyChapter01(MinecraftServer server) {
        if (legacyChapter01Migrated) {
            return;
        }
        legacyChapter01Migrated = true;
        ChapterProgressData.ChapterRecord record = ChapterProgressData.get(server)
                .existingChapter(ChapterProgressData.CHAPTER01_CANONICAL);
        if (record == null || !record.effectFlag("village_report_first", "issued")
                || find("rescuer_arrival", ChapterProgressData.CHAPTER01_CANONICAL, "rescuer_arrived") != null) {
            setDirty();
            return;
        }
        issue("rescuer_arrival", ChapterProgressData.CHAPTER01_CANONICAL, "rescuer_arrived",
                "むらだより 第1号",
                "月の林のおじいさんが村に来てくれました——畑を開きます",
                List.of(),
                record.boundAt >= 0L ? record.boundAt : server.overworld().getGameTime());
    }

    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        VillageReportData snapshot = load(tag, registries);
        schemaVersion = snapshot.schemaVersion;
        nextIssueNumber = snapshot.nextIssueNumber;
        legacyChapter01Migrated = snapshot.legacyChapter01Migrated;
        unknownFields = snapshot.unknownFields;
        entries.clear();
        entries.addAll(snapshot.entries);
        setDirty();
    }

    public static Factory<VillageReportData> factory() {
        return new Factory<>(VillageReportData::create, VillageReportData::load);
    }
}
