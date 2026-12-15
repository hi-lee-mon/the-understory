package com.understory.chapter.effect;

import com.understory.chapter.ChapterProgressData;
import com.understory.content.ContentDefinitions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

/**
 * HG-0108d：typed ending effectの実行単位。各effectは一回きりの命令ではなく、
 * 望む世界状態へ何度でも近付けるdesired-state reconciliationとして書く。
 * 完了判定はeffect stateの `status`/`applied_schema_version` が正本で、
 * 章専用booleanをservice本体が見ることはない。
 */
public interface EndingEffectHandler {
    String type();

    /**
     * effectの望む状態を世界へ適用し、完了したときだけtrueを返す。
     * 失敗・deferred・途中停止ならfalse——完了flagを立てず後続tickで安全に再試行される。
     * 再実行は冪等であること：既に適用済みの部分を壊したり重複させたりしない。
     */
    boolean reconcile(Context context);

    /**
     * 完了済みeffectでもrepairが必要か。既定はeffect schema versionの更新だけを見る。
     * 内部構造物versionのように独自のrepair条件を持つtypeはoverrideする。
     */
    default boolean needsRepair(Context context) {
        return appliedSchemaVersion(context) < context.effect().schemaVersion();
    }

    /** effect stateに書かれた適用済みschema version。未適用なら0。 */
    static int appliedSchemaVersion(Context context) {
        return context.record().effectInt(context.effect().id(), "applied_schema_version");
    }

    /** effect 1件の実行文脈。state()はliveなmutable tagで、handlerはここへ途中経過を書いてよい。 */
    record Context(MinecraftServer server, ServerLevel level, ContentDefinitions.ChapterDefinition chapter,
                   ChapterProgressData.ChapterRecord record, ContentDefinitions.EffectDefinition effect) {

        /** このeffectのlive state tag。書き込みはそのまま保存対象になる。 */
        public CompoundTag state() {
            return record.effectStateForWrite(effect.id());
        }

        public boolean completed() {
            return "completed".equals(record.effectState(effect.id()).getString("status"));
        }

        /** 完了を確定する。dispatcherがreconcile成功後に呼ぶ——handlerは自分で呼ばない。 */
        public void markCompleted() {
            CompoundTag state = state();
            state.putString("status", "completed");
            state.putInt("applied_schema_version", effect.schemaVersion());
        }

        public String configString(String key, String fallback) {
            return effect.config().isJsonObject() && effect.config().getAsJsonObject().has(key)
                    ? effect.config().getAsJsonObject().get(key).getAsString() : fallback;
        }
    }
}
