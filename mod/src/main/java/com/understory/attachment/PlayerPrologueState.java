package com.understory.attachment;

import com.understory.save.NbtAttachmentSerializer;
import com.understory.save.SaveSchemaSupport;
import com.understory.save.UnknownTagFields;
import net.minecraft.nbt.CompoundTag;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** VS-20：序章の小選択・命名機会・初回帰還の個人進行。 */
public record PlayerPrologueState(
        int schemaVersion,
        boolean completed,
        long completedGameTime,
        String firstReturnRoute,
        boolean nameTagOpportunity,
        boolean nomiNamed,
        boolean nameTagAvailableAtCompletion,
        List<String> reclaimedTypes,
        List<String> leftTypes,
        UnknownTagFields unknownFields) {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final PlayerPrologueState EMPTY = new PlayerPrologueState(
            CURRENT_SCHEMA_VERSION, false, 0L, "", false, false, false,
            List.of(), List.of(), UnknownTagFields.empty());
    public static final NbtAttachmentSerializer<PlayerPrologueState> SERIALIZER = new NbtAttachmentSerializer<>(
            (tag, provider) -> fromTag(tag),
            (value, provider) -> value.toTag());

    private static final Set<String> KNOWN_KEYS = Set.of(
            "schema_version", "completed", "completed_game_time", "first_return_route",
            "name_tag_opportunity", "nomi_named", "name_tag_available_at_completion",
            "reclaimed_types", "left_types");

    public PlayerPrologueState {
        firstReturnRoute = firstReturnRoute == null ? "" : firstReturnRoute;
        reclaimedTypes = orderedUniqueCopy(reclaimedTypes);
        leftTypes = orderedUniqueCopy(leftTypes);
        unknownFields = unknownFields == null ? UnknownTagFields.empty() : unknownFields;
    }

    public static PlayerPrologueState fromTag(CompoundTag tag) {
        SaveSchemaSupport.VersionRead version = SaveSchemaSupport.readVersion(tag, "player_prologue", CURRENT_SCHEMA_VERSION);
        return new PlayerPrologueState(
                version.storedVersion(),
                tag.getBoolean("completed"),
                tag.getLong("completed_game_time"),
                tag.getString("first_return_route"),
                tag.getBoolean("name_tag_opportunity"),
                tag.getBoolean("nomi_named"),
                tag.getBoolean("name_tag_available_at_completion"),
                csv(tag.getString("reclaimed_types")),
                csv(tag.getString("left_types")),
                UnknownTagFields.capture(tag, KNOWN_KEYS));
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        SaveSchemaSupport.writeVersion(tag, schemaVersion);
        if (completed) {
            tag.putBoolean("completed", true);
            tag.putLong("completed_game_time", completedGameTime);
        }
        if (!firstReturnRoute.isEmpty()) {
            tag.putString("first_return_route", firstReturnRoute);
        }
        if (nameTagOpportunity) {
            tag.putBoolean("name_tag_opportunity", true);
        }
        if (nomiNamed) {
            tag.putBoolean("nomi_named", true);
        }
        if (nameTagAvailableAtCompletion) {
            tag.putBoolean("name_tag_available_at_completion", true);
        }
        if (!reclaimedTypes.isEmpty()) {
            tag.putString("reclaimed_types", String.join(",", reclaimedTypes));
        }
        if (!leftTypes.isEmpty()) {
            tag.putString("left_types", String.join(",", leftTypes));
        }
        unknownFields.mergeInto(tag);
        return tag;
    }

    public PlayerPrologueState withNameTagOpportunity() {
        if (nameTagOpportunity) {
            return this;
        }
        return new PlayerPrologueState(schemaVersion, completed, completedGameTime, firstReturnRoute,
                true, nomiNamed, nameTagAvailableAtCompletion, reclaimedTypes, leftTypes, unknownFields);
    }

    public PlayerPrologueState withNomiNamed() {
        if (nomiNamed) {
            return this;
        }
        return new PlayerPrologueState(schemaVersion, completed, completedGameTime, firstReturnRoute,
                nameTagOpportunity, true, nameTagAvailableAtCompletion, reclaimedTypes, leftTypes, unknownFields);
    }

    public PlayerPrologueState withReclaimedType(String type) {
        if (reclaimedTypes.contains(type)) {
            return this;
        }
        List<String> updated = new ArrayList<>(reclaimedTypes);
        updated.add(type);
        return new PlayerPrologueState(schemaVersion, completed, completedGameTime, firstReturnRoute,
                nameTagOpportunity, nomiNamed, nameTagAvailableAtCompletion, updated, leftTypes, unknownFields);
    }

    public PlayerPrologueState complete(String route, long gameTime, boolean availableAtCompletion, List<String> newlyLeftTypes) {
        LinkedHashSet<String> mergedLeft = new LinkedHashSet<>(leftTypes);
        mergedLeft.addAll(newlyLeftTypes);
        return new PlayerPrologueState(
                schemaVersion,
                true,
                gameTime,
                route,
                nameTagOpportunity,
                nomiNamed,
                availableAtCompletion,
                reclaimedTypes,
                List.copyOf(mergedLeft),
                unknownFields);
    }

    private static List<String> orderedUniqueCopy(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return List.copyOf(new LinkedHashSet<>(values));
    }

    private static List<String> csv(String raw) {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        for (String value : raw.split(",")) {
            if (!value.isEmpty()) {
                result.add(value);
            }
        }
        return List.copyOf(result);
    }
}
