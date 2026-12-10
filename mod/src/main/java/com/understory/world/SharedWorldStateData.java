package com.understory.world;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * VS-11：共有層の本番スキーマ。
 * 口紐付台帳・捨て場位置割当・村成立状態をワールド共有データとして保存する。
 *
 * 読み替え規則（12-U2-Q1）：schema_version を必ず保存し、追加フィールドは旧データでは既定値へ読み替える。
 * 破壊的変更をする場合は新 schema_version と同版の移行手続きを用意する。未知フィールドは読み捨てる。
 */
public class SharedWorldStateData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final String DATA_NAME = "understory_shared_world_state";

    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private final Map<String, String> mouthLinks = new HashMap<>();
    private final Map<UUID, Long> discardSiteAssignments = new HashMap<>();
    private final Map<UUID, Long> communalPlotAssignments = new HashMap<>();
    private boolean villageEstablished;
    private int villageLevel;

    public static SharedWorldStateData create() {
        return new SharedWorldStateData();
    }

    public static SharedWorldStateData load(CompoundTag tag, HolderLookup.Provider registries) {
        SharedWorldStateData data = new SharedWorldStateData();
        data.schemaVersion = tag.contains("schema_version") ? tag.getInt("schema_version") : CURRENT_SCHEMA_VERSION;

        ListTag mouths = tag.getList("mouth_links", Tag.TAG_COMPOUND);
        for (int i = 0; i < mouths.size(); i++) {
            CompoundTag entry = mouths.getCompound(i);
            data.mouthLinks.put(entry.getString("mouth_id"), entry.getString("binding_id"));
        }

        ListTag assignments = tag.getList("discard_site_assignments", Tag.TAG_COMPOUND);
        for (int i = 0; i < assignments.size(); i++) {
            CompoundTag entry = assignments.getCompound(i);
            try {
                data.discardSiteAssignments.put(UUID.fromString(entry.getString("player_uuid")), entry.getLong("pos"));
            } catch (IllegalArgumentException ignored) {
                // 壊れた1行だけで全体を読み落とさない。後続バージョンで移行対象にする。
            }
        }

        ListTag communalPlots = tag.getList("communal_plot_assignments", Tag.TAG_COMPOUND);
        for (int i = 0; i < communalPlots.size(); i++) {
            CompoundTag entry = communalPlots.getCompound(i);
            try {
                data.communalPlotAssignments.put(UUID.fromString(entry.getString("player_uuid")), entry.getLong("pos"));
            } catch (IllegalArgumentException ignored) {
                // 壊れた1行だけで全体を読み落とさない。
            }
        }

        data.villageEstablished = tag.getBoolean("village_established");
        data.villageLevel = tag.getInt("village_level");
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("schema_version", schemaVersion);

        ListTag mouths = new ListTag();
        for (Map.Entry<String, String> entry : mouthLinks.entrySet()) {
            CompoundTag row = new CompoundTag();
            row.putString("mouth_id", entry.getKey());
            row.putString("binding_id", entry.getValue());
            mouths.add(row);
        }
        tag.put("mouth_links", mouths);

        ListTag assignments = new ListTag();
        for (Map.Entry<UUID, Long> entry : discardSiteAssignments.entrySet()) {
            CompoundTag row = new CompoundTag();
            row.putString("player_uuid", entry.getKey().toString());
            row.putLong("pos", entry.getValue());
            assignments.add(row);
        }
        tag.put("discard_site_assignments", assignments);

        ListTag communalPlots = new ListTag();
        for (Map.Entry<UUID, Long> entry : communalPlotAssignments.entrySet()) {
            CompoundTag row = new CompoundTag();
            row.putString("player_uuid", entry.getKey().toString());
            row.putLong("pos", entry.getValue());
            communalPlots.add(row);
        }
        tag.put("communal_plot_assignments", communalPlots);

        tag.putBoolean("village_established", villageEstablished);
        tag.putInt("village_level", villageLevel);
        return tag;
    }

    /** 検証や移行で、保存済みスナップショットの内容をこのインスタンスへ復元する。 */
    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        SharedWorldStateData snapshot = load(tag, registries);
        schemaVersion = snapshot.schemaVersion;
        mouthLinks.clear();
        mouthLinks.putAll(snapshot.mouthLinks);
        discardSiteAssignments.clear();
        discardSiteAssignments.putAll(snapshot.discardSiteAssignments);
        communalPlotAssignments.clear();
        communalPlotAssignments.putAll(snapshot.communalPlotAssignments);
        villageEstablished = snapshot.villageEstablished;
        villageLevel = snapshot.villageLevel;
        setDirty();
    }

    public void linkMouth(String mouthId, String bindingId) {
        mouthLinks.put(mouthId, bindingId);
        setDirty();
    }

    public void assignDiscardSite(UUID playerId, long packedPos) {
        discardSiteAssignments.put(playerId, packedPos);
        setDirty();
    }

    public void assignCommunalPlot(UUID playerId, long packedPos) {
        communalPlotAssignments.put(playerId, packedPos);
        setDirty();
    }

    /** 検証が汚れた開発ワールドで繰り返し立つよう、対象者の区画割当だけを隔離して消す。 */
    public void clearPlayerDiscardAssignments(UUID playerId) {
        if (discardSiteAssignments.remove(playerId) != null || communalPlotAssignments.remove(playerId) != null) {
            setDirty();
        }
    }

    public void setVillageState(boolean established, int level) {
        villageEstablished = established;
        villageLevel = level;
        setDirty();
    }

    public int schemaVersion() {
        return schemaVersion;
    }

    public Map<String, String> mouthLinks() {
        return Map.copyOf(mouthLinks);
    }

    public Map<UUID, Long> discardSiteAssignments() {
        return Map.copyOf(discardSiteAssignments);
    }

    public Map<UUID, Long> communalPlotAssignments() {
        return Map.copyOf(communalPlotAssignments);
    }

    public boolean villageEstablished() {
        return villageEstablished;
    }

    public int villageLevel() {
        return villageLevel;
    }

    public static Factory<SharedWorldStateData> factory() {
        return new Factory<>(SharedWorldStateData::create, SharedWorldStateData::load);
    }
}
