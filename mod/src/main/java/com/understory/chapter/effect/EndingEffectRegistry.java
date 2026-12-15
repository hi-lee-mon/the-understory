package com.understory.chapter.effect;

import com.understory.chapter.effect.handlers.ChoiceWorldDifferenceEffectHandler;
import com.understory.chapter.effect.handlers.EpilogueVisualEffectHandler;
import com.understory.chapter.effect.handlers.FarmStructureEffectHandler;
import com.understory.chapter.effect.handlers.MoonCycleEffectHandler;
import com.understory.chapter.effect.handlers.MoveLettersEffectHandler;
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
    }

    private EndingEffectRegistry() {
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
