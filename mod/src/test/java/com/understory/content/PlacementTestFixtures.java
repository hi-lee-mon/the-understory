package com.understory.content;

import com.understory.content.ContentDefinitions.PlacementAnchor;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.ReefLayoutDefinitions.TerrainParameters;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Map;
import java.util.Optional;

final class PlacementTestFixtures {
    private PlacementTestFixtures() {
    }

    static PlacementDefinition placement(Optional<Position> position, Optional<PlacementAnchor> anchor) {
        return new PlacementDefinition(
                "salvage_object",
                "understory:the_understory",
                position,
                anchor,
                "minecraft:paper",
                "world_unique",
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                "",
                "",
                "",
                "",
                Optional.empty(),
                Optional.empty(),
                "normal",
                Optional.empty(),
                false,
                "chapter01",
                Optional.empty(),
                false);
    }

    static Map<ResourceLocation, ReefLayoutDefinition> reefs() {
        LayoutAnchor dock = new LayoutAnchor("dock", "structure", 1, new Position(100, 64, 200), "small");
        ReefLayoutDefinition reef = new ReefLayoutDefinition(
                "chapter01",
                "test",
                "generated",
                new Position(0, 64, 0),
                "small",
                List.of(dock),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                TerrainParameters.DEFAULT);
        return Map.of(ResourceLocation.parse("understory:test_reef"), reef);
    }
}
