package com.understory.save;

import net.minecraft.nbt.CompoundTag;

import java.util.Set;

/** 型付きrecordが解釈しなかったNBTキーを、再保存まで落とさず運ぶ入れ物。 */
public final class UnknownTagFields {
    private static final UnknownTagFields EMPTY = new UnknownTagFields(new CompoundTag());

    private final CompoundTag values;

    private UnknownTagFields(CompoundTag values) {
        this.values = values.copy();
    }

    public static UnknownTagFields empty() {
        return EMPTY;
    }

    public static UnknownTagFields capture(CompoundTag source, Set<String> claimedKeys) {
        CompoundTag captured = new CompoundTag();
        for (String key : source.getAllKeys()) {
            if (!claimedKeys.contains(key) && source.get(key) != null) {
                captured.put(key, source.get(key).copy());
            }
        }
        return captured.isEmpty() ? EMPTY : new UnknownTagFields(captured);
    }

    public static UnknownTagFields of(CompoundTag source) {
        return source == null || source.isEmpty() ? EMPTY : new UnknownTagFields(source);
    }

    public UnknownTagFields without(String key) {
        if (!values.contains(key)) {
            return this;
        }
        CompoundTag updated = values.copy();
        updated.remove(key);
        return updated.isEmpty() ? EMPTY : new UnknownTagFields(updated);
    }

    /** 同じキーが衝突したらpriority側を残しつつ、双方の未知キーを合併する。 */
    public UnknownTagFields mergedWithPriority(UnknownTagFields priority) {
        CompoundTag merged = values.copy();
        for (String key : priority.values.getAllKeys()) {
            if (priority.values.get(key) != null) {
                merged.put(key, priority.values.get(key).copy());
            }
        }
        return merged.isEmpty() ? EMPTY : new UnknownTagFields(merged);
    }

    public void mergeInto(CompoundTag target) {
        for (String key : values.getAllKeys()) {
            if (!target.contains(key) && values.get(key) != null) {
                target.put(key, values.get(key).copy());
            }
        }
    }

    public boolean isEmpty() {
        return values.isEmpty();
    }

    public boolean has(String key) {
        return values.contains(key);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof UnknownTagFields fields && values.equals(fields.values);
    }

    @Override
    public int hashCode() {
        return values.hashCode();
    }
}
