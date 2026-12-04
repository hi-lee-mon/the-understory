package com.understory.data;

import net.neoforged.neoforge.data.event.GatherDataEvent;

public final class UnderstoryDataGenerators {
    private UnderstoryDataGenerators() {
    }

    public static void gatherData(GatherDataEvent event) {
        var generator = event.getGenerator();
        generator.addProvider(
                event.includeServer(),
                new UnderstoryDatapackProvider(generator.getPackOutput(), event.getLookupProvider()));
    }
}
