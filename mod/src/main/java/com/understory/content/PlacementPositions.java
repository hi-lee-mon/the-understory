package com.understory.content;

import com.understory.content.ContentDefinitions.PlacementAnchor;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.Optional;

/** 配置JSONと環礁アンカーだけから決まる基準座標の解決。world依存の支持面補正はここへ入れない。 */
public final class PlacementPositions {
    private PlacementPositions() {
    }

    public static Optional<Position> resolve(
            PlacementDefinition placement,
            Map<ResourceLocation, ReefLayoutDefinition> reefLayouts) {
        if (placement.position().isPresent() == placement.anchor().isPresent()) {
            return Optional.empty();
        }
        if (placement.position().isPresent()) {
            return placement.position();
        }
        PlacementAnchor anchorRef = placement.anchor().orElseThrow();
        ReefLayoutDefinition reef = reefLayouts.get(ResourceLocation.parse(anchorRef.reef()));
        if (reef == null) {
            return Optional.empty();
        }
        LayoutAnchor anchor = reef.anchor(anchorRef.name());
        if (anchor == null) {
            return Optional.empty();
        }
        Position base = anchor.position();
        Position offset = anchorRef.offset();
        return Optional.of(new Position(base.x() + offset.x(), base.y() + offset.y(), base.z() + offset.z()));
    }
}
