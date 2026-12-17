package com.understory.village;

import net.neoforged.bus.api.Event;

/** TX-VIL-SER10の反応が実際に発火した通知。検証と将来の計測が同じ発火事実を見る。 */
public class VillagerReactionEvent extends Event {
    private final VillagerReactionService.Reaction reaction;

    public VillagerReactionEvent(VillagerReactionService.Reaction reaction) {
        this.reaction = reaction;
    }

    public VillagerReactionService.Reaction reaction() {
        return reaction;
    }
}
