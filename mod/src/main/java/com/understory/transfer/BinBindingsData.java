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
 * H-03 スパイク：デカいゴミ箱の両側口——現実側の箱と国側の口の 1 対 1 紐付台帳。
 * 正典（docs/23 §5.1）：箱は現実側に残り、国側に「こちら側の口」が着弾点に現れる——同一の箱が両側に口を持つ。
 * 複数回転移で同一捨て場に複数の口が並ぶ（T-U2-05c）ため、紐付は複数件保持する。
 * 口の状態遷移＝開通→閉塞（拾い上げ/破壊/持ち去りで閉じる——T-U2-05g）。
 */
public class BinBindingsData extends SavedData {

    /** 紐付1件——現実側の箱位置と国側の口位置の対 */
    public record Binding(int id, UUID binOwner, long overworldBinPos, long mouthPos, boolean open) {
    }

    private final List<Binding> bindings = new ArrayList<>();
    private int nextId = 1;

    public static BinBindingsData create() {
        return new BinBindingsData();
    }

    public static BinBindingsData load(CompoundTag tag, HolderLookup.Provider registries) {
        BinBindingsData data = new BinBindingsData();
        data.nextId = tag.getInt("next_id");
        ListTag list = tag.getList("bindings", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag e = list.getCompound(i);
            data.bindings.add(new Binding(
                    e.getInt("id"),
                    e.getUUID("owner"),
                    e.getLong("overworld_bin"),
                    e.getLong("mouth"),
                    e.getBoolean("open")));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("next_id", nextId);
        ListTag list = new ListTag();
        for (Binding b : bindings) {
            CompoundTag e = new CompoundTag();
            e.putInt("id", b.id);
            e.putUUID("owner", b.binOwner);
            e.putLong("overworld_bin", b.overworldBinPos);
            e.putLong("mouth", b.mouthPos);
            e.putBoolean("open", b.open);
            list.add(e);
        }
        tag.put("bindings", list);
        return tag;
    }

    /** 新しい口を開通させる——戻り値は紐付 ID */
    public int openMouth(UUID binOwner, long overworldBinPos, long mouthPos) {
        int id = nextId++;
        bindings.add(new Binding(id, binOwner, overworldBinPos, mouthPos, true));
        setDirty();
        return id;
    }

    /** 口を閉塞させる（拾い上げ/破壊/持ち去り） */
    public void closeMouth(int id) {
        for (int i = 0; i < bindings.size(); i++) {
            Binding b = bindings.get(i);
            if (b.id == id && b.open) {
                bindings.set(i, new Binding(b.id, b.binOwner, b.overworldBinPos, b.mouthPos, false));
                setDirty();
                return;
            }
        }
    }

    /** 検証や移行で、保存済みスナップショットの内容をこのインスタンスへ復元する。 */
    public void restoreFrom(CompoundTag tag, HolderLookup.Provider registries) {
        BinBindingsData snapshot = load(tag, registries);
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
