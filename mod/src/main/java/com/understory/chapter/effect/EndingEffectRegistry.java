package com.understory.chapter.effect;

import com.understory.chapter.effect.handlers.ChoiceWorldDifferenceEffectHandler;
import com.understory.chapter.effect.handlers.EpilogueVisualEffectHandler;
import com.understory.chapter.effect.handlers.FarmStructureEffectHandler;
import com.understory.chapter.effect.handlers.MoonCycleEffectHandler;
import com.understory.chapter.effect.handlers.MoveLettersEffectHandler;
import com.understory.chapter.effect.handlers.UnreadHarborWorldDifferenceEffectHandler;
import com.understory.chapter.effect.handlers.UnreadHarborFogClearEffectHandler;
import com.understory.chapter.effect.handlers.LighthouseKeeperMoveEffectHandler;
import com.understory.chapter.effect.handlers.LetterOfficeOpenEffectHandler;
import com.understory.chapter.effect.handlers.RescuerMolderRescueEffectHandler;
import com.understory.chapter.effect.handlers.RescuerMoveEffectHandler;
import com.understory.chapter.effect.handlers.VillageReportEffectHandler;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * HG-0108d：effect type→handlerのregistry。schemaが宣言するtypeはここへ登録済みでなければならず、
 * 未登録typeはload failへ倒す。contractのactive entryと `ContentRegistries.ENDING_EFFECT_TYPES` を照合する。
 */
public final class EndingEffectRegistry {
    private static final Map<String, EndingEffectHandler> HANDLERS = new LinkedHashMap<>();

    static {
        register(new MoonCycleEffectHandler());
        register(new FarmStructureEffectHandler());
        register(new ChoiceWorldDifferenceEffectHandler());
        register(new RescuerMoveEffectHandler());
        register(new MoveLettersEffectHandler());
        register(new VillageReportEffectHandler());
        register(new EpilogueVisualEffectHandler());
        register(new RescuerMolderRescueEffectHandler());
        register(new UnreadHarborFogClearEffectHandler());
        register(new UnreadHarborWorldDifferenceEffectHandler());
        register(new LighthouseKeeperMoveEffectHandler());
        register(new LetterOfficeOpenEffectHandler());
    }

    private EndingEffectRegistry() {
    }

    private static final java.util.Set<String> PRODUCTION_TYPES = java.util.Set.copyOf(HANDLERS.keySet());

    /** HG-0108g：test章fixture用。VERIFY起動時だけbootから呼ぶこと。本番typeの上書きは禁止。 */
    public static void registerForTest(EndingEffectHandler handler) {
        if (PRODUCTION_TYPES.contains(handler.type())) {
            throw new IllegalStateException("本番effect typeをtest登録で上書きできません: " + handler.type());
        }
        HANDLERS.put(handler.type(), handler);
    }

    /** fixture終了時の後始末。test登録だけを外し、本番typeは残す。 */
    public static void unregisterForTest(String type) {
        if (PRODUCTION_TYPES.contains(type)) {
            throw new IllegalStateException("本番effect typeをtest登録から外せません: " + type);
        }
        HANDLERS.remove(type);
    }

    public static void register(EndingEffectHandler handler) {
        HANDLERS.put(handler.type(), handler);
    }

    public static Optional<EndingEffectHandler> handler(String type) {
        return Optional.ofNullable(HANDLERS.get(type));
    }

    /** 登録済みtype集合。`ContentRegistries.ENDING_EFFECT_TYPES` とlintで突合する。 */
    public static Set<String> registeredTypes() {
        return Set.copyOf(HANDLERS.keySet());
    }
}
