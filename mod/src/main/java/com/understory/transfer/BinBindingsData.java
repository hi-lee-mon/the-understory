package com.understory.transfer;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * デカいゴミ箱の両側口——現実側の箱と国側の口の 1 対 1 紐付台帳。
 * 正典（docs/23 §5.1）：箱は現実側に残り、国側に「こちら側の口」が着弾点に現れる——同一の箱が両側に口を持つ。
 * VS-03 本実装では、複数の口が並ぶのは複数の別箱で転移した場合だけに限る。
 * 同一箱では既存レコードを再利用して最新の着弾点へ付け替え、転移回数だけ台帳が育たないようにする。
 * 口は拾い上げ/破壊/持ち去りで閉じる（T-U2-05g）。閉塞は除去で表し、台帳には開いた口だけを残す。
 */
public class BinBindingsData extends SavedData {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    private static final int UNVERSIONED_SCHEMA_VERSION = 1;

    /** 紐付1件——現実側の箱位置と国側の口位置の対 */
    public record Binding(int id, UUID binOwner, long overworldBinPos, long mouthPos) {
    }

    /** 口を開いた結果。previousMouthPos は同一箱の付け替え前の位置、なければ 0。 */
    public record MouthOpenResult(int id, long previousMouthPos, boolean reused) {
    }

    private final List<Binding> bindings = new ArrayList<>();
    private int schemaVersion = CURRENT_SCHEMA_VERSION;
    private int nextId = 1;

    public static BinBindingsData create() {
        return new BinBindingsData();
    }

    public static BinBindingsData load(CompoundTag tag, HolderLookup.Provider registries) {
        BinBindingsData data = new BinBindingsData();
        data.schemaVersion = tag.contains("schema_version") ? tag.getInt("schema_version") : UNVERSIONED_SCHEMA_VERSION;
        data.nextId = tag.getInt("next_id");
        ListTag list = tag.getList("bindings", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag e = list.getCompound(i);
            boolean open = !e.contains("open") || e.getBoolean("open");
            if (open) {
                data.bindings.add(new Binding(
                        e.getInt("id"),
                        e.getUUID("owner"),
                        e.getLong("overworld_bin"),
                        e.getLong("mouth")));
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("schema_version", schemaVersion);
        tag.putInt("next_id", nextId);
        ListTag list = new ListTag();
        for (Binding b : bindings) {
            CompoundTag e = new CompoundTag();
            e.putInt("id", b.id);
            e.putUUID("owner", b.binOwner);
            e.putLong("overworld_bin", b.overworldBinPos);
            e.putLong("mouth", b.mouthPos);
            list.add(e);
        }
        tag.put("bindings", list);
        return tag;
    }

    private int createMouth(UUID binOwner, long overworldBinPos, long mouthPos) {
        int id = nextId++;
        bindings.add(new Binding(id, binOwner, overworldBinPos, mouthPos));
        setDirty();
        return id;
    }

    /**
     * 同一箱では既存レコードを再利用して口を開く。VS-02 以前の重複が残っていれば先頭へ畳み込む。
     * これにより往復反復で台帳が無制限へ増えない（docs/42 R-46）。
     */
    public MouthOpenResult openOrReuseMouth(UUID binOwner, long overworldBinPos, long mouthPos) {
        int index = -1;
        long previous = 0;
        for (int i = 0; i < bindings.size(); i++) {
            Binding b = bindings.get(i);
            if (b.binOwner.equals(binOwner) && b.overworldBinPos == overworldBinPos) {
                if (index < 0) {
                    index = i;
                    previous = b.mouthPos;
                } else {
                    bindings.remove(i);
                    i--;
                }
            }
        }
        if (index >= 0) {
            Binding existing = bindings.get(index);
            bindings.set(index, new Binding(existing.id, binOwner, overworldBinPos, mouthPos));
            setDirty();
            return new MouthOpenResult(existing.id, previous, true);
        }
        int id = createMouth(binOwner, overworldBinPos, mouthPos);
        return new MouthOpenResult(id, 0, false);
    }

    /** 口を閉塞させる（拾い上げ/破壊/持ち去り）。閉塞レコードは残さず除去する。 */
    public void closeMouth(int id) {
        boolean removed = bindings.removeIf(b -> b.id == id);
        if (removed) {
            setDirty();
        }
    }

    /** 指定座標にあった開通済みの口を閉塞させる。 */
    public void closeMouthAt(long mouthPos) {
        boolean removed = bindings.removeIf(b -> b.mouthPos == mouthPos);
        if (removed) {
            setDirty();
        }
    }

    public Optional<Binding> findByMouthPos(long mouthPos) {
        return bindings.stream().filter(b -> b.mouthPos == mouthPos).findFirst();
    }

    public Optional<Binding> findByBin(UUID binOwner, long overworldBinPos) {
        return bindings.stream()
                .filter(b -> b.binOwner.equals(binOwner) && b.overworldBinPos == overworldBinPos)
                .findFirst();
    }

    /** 持ち主の全紐付——箱を複数作り直したプレイヤーは複数持ちうる。 */
    public java.util.List<Binding> findByOwner(UUID binOwner) {
        return bindings.stream().filter(b -> b.binOwner.equals(binOwner)).toList();
    }

    /** 検証や移行で、保存済みスナップショットの内容をこのインスタンスへ復元する。 */
    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        BinBindingsData snapshot = load(tag, registries);
        schemaVersion = snapshot.schemaVersion;
        nextId = snapshot.nextId;
        bindings.clear();
        bindings.addAll(snapshot.bindings);
        setDirty();
    }

    public Optional<Binding> find(int id) {
        return bindings.stream().filter(b -> b.id == id).findFirst();
    }

    public List<Binding> all() {
        return List.copyOf(bindings);
    }

    public static Factory<BinBindingsData> factory() {
        return new Factory<>(BinBindingsData::create, BinBindingsData::load);
    }
}
