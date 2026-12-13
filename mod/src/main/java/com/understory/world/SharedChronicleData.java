package com.understory.world;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.List;

/**
 * H-15 スパイク：共有層の SavedData——全員に同一のワールド記録。
 * 本実装では章結末・村成立度・猫の不在・先着拘束の結果・月の状態等が入る（T-U2-02b）。
 * スパイクでは永続化と共有性の検証に足る最小幅（記録リスト＋カウンタ）のみ保持する。
 */
public class SharedChronicleData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    private static final int UNVERSIONED_SCHEMA_VERSION = 1;

    private final List<String> entries = new ArrayList<>();
    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private int counter;

    public static SharedChronicleData create() {
        return new SharedChronicleData();
    }

    public static SharedChronicleData get(net.minecraft.server.MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(factory(), "understory_chronicle");
    }

    public static SharedChronicleData load(CompoundTag tag, HolderLookup.Provider registries) {
        SharedChronicleData data = new SharedChronicleData();
        data.schemaVersion = tag.contains("schema_version") ? tag.getInt("schema_version") : UNVERSIONED_SCHEMA_VERSION;
        data.counter = tag.getInt("counter");
        ListTag list = tag.getList("entries", Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            data.entries.add(list.getString(i));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("schema_version", schemaVersion);
        tag.putInt("counter", counter);
        ListTag list = new ListTag();
        for (String entry : entries) {
            list.add(StringTag.valueOf(entry));
        }
        tag.put("entries", list);
        return tag;
    }

    public void addEntry(String entry) {
        entries.add(entry);
        counter++;
        setDirty();
    }

    /** 検証や移行で、保存済みスナップショットの内容をこのインスタンスへ復元する。 */
    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        SharedChronicleData snapshot = load(tag, registries);
        entries.clear();
        entries.addAll(snapshot.entries);
        schemaVersion = snapshot.schemaVersion;
        counter = snapshot.counter;
        setDirty();
    }

    public List<String> entries() {
        return List.copyOf(entries);
    }

    public int counter() {
        return counter;
    }

    public static Factory<SharedChronicleData> factory() {
        return new Factory<>(SharedChronicleData::create, SharedChronicleData::load);
    }
}
