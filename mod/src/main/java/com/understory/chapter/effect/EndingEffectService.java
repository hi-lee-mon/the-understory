package com.understory.chapter.effect;

import com.understory.chapter.ChapterProgressData;
import com.understory.content.ContentDefinitions;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * HG-0108d：章schemaのeffect列を宣言順と`depends_on`に従ってreconcileするdispatcher。
 * 章IDやeffectの中身は知らず、handler registryへ渡すだけ——章固有性はhandler側へ閉じる。
 *
 * 寿命の構造：
 * - blackout countdownとeffect reconcileは分離している。blackoutが終わるとreconcileが始まる。
 * - reconcile途中でサーバーが止まっても、完了していないeffectは次回起動後のtickで再開する。
 * - 完了済みeffectは再適用しない。schema versionが上がったものだけrepair reconcileへ回す。
 * - legacy世界（d以前に`worldEffectsApplied`へ達した記録）は、適用済みと分かるeffectへ
 *   completedを補記して二重発火を防ぐ。
 */
public final class EndingEffectService {
    private static final Logger LOGGER = LoggerFactory.getLogger(EndingEffectService.class);
    /** このtick数だけ未完が続くと診断ログを出す。blackout状態が無限に残る事故を検出するため。 */
    private static final long STALLED_EFFECT_LOG_INTERVAL = 1200L;

    private EndingEffectService() {
    }

    /** 選択された結末へ適用されるeffect一覧。宣言順を保つ。 */
    public static List<ContentDefinitions.EffectDefinition> applicableEffects(ContentDefinitions.ChapterDefinition chapter, String ending) {
        List<ContentDefinitions.EffectDefinition> effects = new ArrayList<>();
        for (ContentDefinitions.EffectDefinition effect : chapter.effects()) {
            if (effect.targetChoices().isEmpty() || effect.targetChoices().contains(ending)) {
                effects.add(effect);
            }
        }
        return effects;
    }

    /**
     * legacy世界のeffect stateを解釈する。d以前は`worldEffectsApplied=true`が
     * 一回きり適用の済んだ証拠なので、status未記入の適用effectへcompletedを補記する。
     * 冪等——statusが既にあるentryは触らない。
     */
    public static boolean migrateLegacyStates(ContentDefinitions.ChapterDefinition chapter, ChapterProgressData.ChapterRecord record) {
        if (!record.worldEffectsApplied || !record.isBound()) {
            return false;
        }
        boolean migrated = false;
        for (ContentDefinitions.EffectDefinition effect : applicableEffects(chapter, record.ending)) {
            var state = record.effectStateForWrite(effect.id());
            if (!state.contains("status")) {
                state.putString("status", "completed");
                state.putInt("applied_schema_version", effect.schemaVersion());
                migrated = true;
            }
        }
        return migrated;
    }

    /**
     * effectを依存順へreconcileし、すべて完了したらtrue。
     * 宣言順を基本とし、依存が未完のeffectは飛ばす。依存が後から完了すれば次のpassで再開できる。
     * 1tick内で依存連鎖が尽きるまで繰り返す（宣言順が前後していても完了できる限り進める）。
     */
    public static boolean reconcileChapter(MinecraftServer server, ContentDefinitions.ChapterDefinition chapter,
                                           ChapterProgressData.ChapterRecord record) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return false;
        }
        List<ContentDefinitions.EffectDefinition> effects = applicableEffects(chapter, record.ending);
        boolean progressed = true;
        while (progressed) {
            progressed = false;
            for (ContentDefinitions.EffectDefinition effect : effects) {
                var handlerOpt = EndingEffectRegistry.handler(effect.type());
                if (handlerOpt.isEmpty()) {
                    // 未登録typeはload fail設計だが、万一runtimeへ来たら完了扱いせず診断へ残す。
                    continue;
                }
                EndingEffectHandler.Context context = new EndingEffectHandler.Context(server, level, chapter, record, effect);
                if (context.completed() && !handlerOpt.get().needsRepair(context)) {
                    continue;
                }
                if (!dependenciesCompleted(effects, record, effect)) {
                    continue;
                }
                if (handlerOpt.get().reconcile(context)) {
                    // 完了確定はdispatcherの責務——handlerが忘れてもループが止まり、versionも必ず揃う。
                    context.markCompleted();
                    progressed = true;
                }
            }
        }
        boolean allComplete = true;
        for (ContentDefinitions.EffectDefinition effect : effects) {
            if (!"completed".equals(record.effectState(effect.id()).getString("status"))) {
                allComplete = false;
                break;
            }
        }
        return allComplete;
    }

    /**
     * 完了済みの章へ行う保守pass。legacy migrationと、schema versionが上がったeffectのrepairだけを行う。
     * 完結した世界の状態を静かに現在schemaへ寄せるための経路で、新規適用はここでは起きない。
     */
    public static void maintainChapter(MinecraftServer server, ContentDefinitions.ChapterDefinition chapter,
                                       ChapterProgressData.ChapterRecord record) {
        if (!record.isBound()) {
            return;
        }
        boolean dirty = migrateLegacyStates(chapter, record);
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level != null) {
            for (ContentDefinitions.EffectDefinition effect : applicableEffects(chapter, record.ending)) {
                var handlerOpt = EndingEffectRegistry.handler(effect.type());
                if (handlerOpt.isEmpty()) {
                    continue;
                }
                EndingEffectHandler.Context context = new EndingEffectHandler.Context(server, level, chapter, record, effect);
                if (context.completed() && handlerOpt.get().needsRepair(context)) {
                    if (handlerOpt.get().reconcile(context)) {
                        context.markCompleted();
                        dirty = true;
                    }
                }
            }
        }
        if (dirty) {
            ChapterProgressData.get(server).markDirty();
        }
    }

    /** 未完effectが長く残っているときの診断ログ。blackout後にeffectが進まない事故を見える化する。 */
    public static void diagnoseStalled(MinecraftServer server, ContentDefinitions.ChapterDefinition chapter,
                                       ChapterProgressData.ChapterRecord record) {
        if (!record.isBound() || record.worldEffectsApplied || record.blackoutTicksRemaining > 0) {
            return;
        }
        if (server.getTickCount() % STALLED_EFFECT_LOG_INTERVAL != 0) {
            return;
        }
        List<String> incomplete = new ArrayList<>();
        List<ContentDefinitions.EffectDefinition> effects = applicableEffects(chapter, record.ending);
        for (ContentDefinitions.EffectDefinition effect : effects) {
            if (!"completed".equals(record.effectState(effect.id()).getString("status"))) {
                String deps = dependenciesCompleted(effects, record, effect) ? "deps-ready" : "deps-waiting";
                incomplete.add(effect.id() + "(" + effect.type() + "," + deps + ")");
            }
        }
        if (!incomplete.isEmpty()) {
            LOGGER.warn("chapter {} の結末effectが完了していません: {}", chapter.canonicalId(), incomplete);
        }
    }

    private static boolean dependenciesCompleted(List<ContentDefinitions.EffectDefinition> effects,
                                                 ChapterProgressData.ChapterRecord record,
                                                 ContentDefinitions.EffectDefinition effect) {
        for (String dep : effect.dependsOn()) {
            if (!"completed".equals(record.effectState(dep).getString("status"))) {
                return false;
            }
        }
        return true;
    }
}
