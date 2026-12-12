package com.understory.encounter;

/**
 * VS-21：小遭遇で先に閉じる簡易ボス状態機械。
 * 月欠狼以降でも使えるよう、実体のAIや描画へ依存せず状態遷移だけを持つ。
 */
public final class EncounterStateMachine {
    public enum Phase {
        WAITING,
        ENGAGED,
        WINDUP,
        STILLED,
        COMPLETED,
        ALERT,
        HOSTILE;

        public static Phase byName(String name) {
            for (Phase phase : values()) {
                if (phase.name().equalsIgnoreCase(name)) {
                    return phase;
                }
            }
            return WAITING;
        }
    }

    private Phase phase = Phase.WAITING;
    private int phaseTicks;

    public Phase phase() {
        return phase;
    }

    public int phaseTicks() {
        return phaseTicks;
    }

    public void tick() {
        phaseTicks++;
    }

    public void transitionTo(Phase next) {
        if (phase == next) {
            return;
        }
        phase = next;
        phaseTicks = 0;
    }

    public void restore(Phase saved, int ticks) {
        phase = saved;
        phaseTicks = Math.max(0, ticks);
    }

    public boolean inCombat() {
        return phase == Phase.WAITING || phase == Phase.ENGAGED || phase == Phase.WINDUP || phase == Phase.ALERT || phase == Phase.HOSTILE;
    }
}
