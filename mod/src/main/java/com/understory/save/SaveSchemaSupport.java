package com.understory.save;

import com.understory.TheUnderstory;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** 保存schema_versionの欠損・不正・未来版を一貫して扱う小さな共通部品。 */
public final class SaveSchemaSupport {
    // class literal参照ではTheUnderstoryのstatic初期化が走らないため、logger名を保ったまま単体testできる。
    private static final Logger LOGGER = LoggerFactory.getLogger(TheUnderstory.class);
    public static final int UNVERSIONED_SCHEMA_VERSION = 1;
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    private SaveSchemaSupport() {
    }

    /**
     * @param readVersion 既知フィールドを読むときに使う版
     * @param storedVersion 再保存時に保つ版
     * @param malformed 型または値が不正で初版へ読み替えた場合true
     */
    public record VersionRead(int readVersion, int storedVersion, boolean malformed) {
    }

    public static VersionRead readVersion(CompoundTag tag, String owner, int currentVersion) {
        if (!tag.contains("schema_version")) {
            return new VersionRead(UNVERSIONED_SCHEMA_VERSION, UNVERSIONED_SCHEMA_VERSION, false);
        }
        Tag raw = tag.get("schema_version");
        if (raw instanceof IntTag intTag) {
            int stored = intTag.getAsInt();
            if (stored >= 1) {
                if (stored > currentVersion && WARNED.add(owner + ":future")) {
                    LOGGER.warn("{} schema_version {} is newer than supported {}. Preserving the version and reading known v{} fields only.",
                            owner, stored, currentVersion, currentVersion);
                }
                return new VersionRead(Math.min(stored, currentVersion), stored, false);
            }
        }
        if (WARNED.add(owner + ":malformed")) {
            LOGGER.warn("{} schema_version is malformed ({}). Treating it as unversioned v{} data and repairing it on the next save.",
                    owner, raw, UNVERSIONED_SCHEMA_VERSION);
        }
        return new VersionRead(UNVERSIONED_SCHEMA_VERSION, UNVERSIONED_SCHEMA_VERSION, true);
    }

    public static void writeVersion(CompoundTag tag, int schemaVersion) {
        tag.putInt("schema_version", schemaVersion);
    }
}
