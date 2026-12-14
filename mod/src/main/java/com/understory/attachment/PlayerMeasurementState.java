package com.understory.attachment;

import com.understory.save.NbtAttachmentSerializer;
import com.understory.save.SaveSchemaSupport;
import com.understory.save.UnknownTagFields;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** HG-0107a：継続/session跨ぎdedupに必要な最小限の計測状態。clientへ同期しない。 */
public record PlayerMeasurementState(
        int schemaVersion,
        Set<String> firedMoments,
        Map<String, Integer> isleVisits,
        boolean uiBindOpen,
        long uiBindOpenedWallMs,
        UnknownTagFields unknownFields) {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final PlayerMeasurementState EMPTY = new PlayerMeasurementState(
            CURRENT_SCHEMA_VERSION, Set.of(), Map.of(), false, 0L, UnknownTagFields.empty());
    public static final NbtAttachmentSerializer<PlayerMeasurementState> SERIALIZER = new NbtAttachmentSerializer<>(
            (tag, provider) -> fromTag(tag),
            (value, provider) -> value.toTag());

    private static final Set<String> KNOWN_KEYS = Set.of(
            "schema_version", "fired_moments", "isle_visits", "ui_bind_open", "ui_bind_opened_wall_ms");

    public PlayerMeasurementState {
        firedMoments = firedMoments == null ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(firedMoments));
        isleVisits = immutableIntMap(isleVisits);
        unknownFields = unknownFields == null ? UnknownTagFields.empty() : unknownFields;
    }

    public static PlayerMeasurementState fromTag(CompoundTag tag) {
        SaveSchemaSupport.VersionRead version = SaveSchemaSupport.readVersion(tag, "player_measurement", CURRENT_SCHEMA_VERSION);
        Set<String> moments = new LinkedHashSet<>();
        ListTag list = tag.getList("fired_moments", Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            moments.add(list.getString(i));
        }
        Map<String, Integer> visits = new LinkedHashMap<>();
        CompoundTag visitsTag = tag.getCompound("isle_visits");
        for (String key : visitsTag.getAllKeys()) {
            if (isNumericTag(visitsTag.getTagType(key))) {
                visits.put(key, visitsTag.getInt(key));
            }
        }
        return new PlayerMeasurementState(
                Math.max(version.storedVersion(), CURRENT_SCHEMA_VERSION),
                moments,
                visits,
                tag.getBoolean("ui_bind_open"),
                tag.getLong("ui_bind_opened_wall_ms"),
                captureUnknownOrMalformed(tag));
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        if (!unknownFields.has("schema_version")) {
            SaveSchemaSupport.writeVersion(tag, schemaVersion);
        }
        if (!unknownFields.has("fired_moments")) {
            ListTag moments = new ListTag();
            for (String moment : firedMoments) {
                moments.add(StringTag.valueOf(moment));
            }
            tag.put("fired_moments", moments);
        }
        if (!unknownFields.has("isle_visits")) {
            CompoundTag visits = new CompoundTag();
            for (Map.Entry<String, Integer> entry : isleVisits.entrySet()) {
                visits.putInt(entry.getKey(), entry.getValue());
            }
            tag.put("isle_visits", visits);
        }
        if (!unknownFields.has("ui_bind_open")) {
            tag.putBoolean("ui_bind_open", uiBindOpen);
        }
        if (!unknownFields.has("ui_bind_opened_wall_ms")) {
            tag.putLong("ui_bind_opened_wall_ms", uiBindOpenedWallMs);
        }
        unknownFields.mergeInto(tag);
        return tag;
    }

    public PlayerMeasurementState withMoment(String momentId) {
        Set<String> updated = new LinkedHashSet<>(firedMoments);
        updated.add(momentId);
        return new PlayerMeasurementState(schemaVersion, updated, isleVisits, uiBindOpen, uiBindOpenedWallMs, unknownFields.without("fired_moments"));
    }

    public PlayerMeasurementState incrementIsleVisit(String isleId) {
        Map<String, Integer> updated = new LinkedHashMap<>(isleVisits);
        updated.put(isleId, updated.getOrDefault(isleId, 0) + 1);
        return new PlayerMeasurementState(schemaVersion, firedMoments, updated, uiBindOpen, uiBindOpenedWallMs, unknownFields.without("isle_visits"));
    }

    public PlayerMeasurementState openUiBind(long wallMs) {
        return new PlayerMeasurementState(schemaVersion, firedMoments, isleVisits, true, wallMs, unknownFields.without("ui_bind_open").without("ui_bind_opened_wall_ms"));
    }

    public PlayerMeasurementState closeUiBind() {
        return new PlayerMeasurementState(schemaVersion, firedMoments, isleVisits, false, 0L, unknownFields.without("ui_bind_open").without("ui_bind_opened_wall_ms"));
    }


    private static UnknownTagFields captureUnknownOrMalformed(CompoundTag source) {
        CompoundTag captured = new CompoundTag();
        for (String key : source.getAllKeys()) {
            if (source.get(key) == null) {
                continue;
            }
            if ("schema_version".equals(key)) {
                continue;
            }
            if (!KNOWN_KEYS.contains(key) || !hasValidKnownFieldType(source, key)) {
                captured.put(key, source.get(key).copy());
            }
        }
        return UnknownTagFields.of(captured);
    }

    private static boolean hasValidKnownFieldType(CompoundTag source, String key) {
        return switch (key) {
            case "schema_version", "ui_bind_open", "ui_bind_opened_wall_ms" -> isNumericTag(source.getTagType(key));
            case "fired_moments" -> source.get(key) instanceof ListTag list
                    && (list.isEmpty() || list.getElementType() == Tag.TAG_STRING);
            case "isle_visits" -> source.getTagType(key) == Tag.TAG_COMPOUND;
            default -> true;
        };
    }

    private static boolean isNumericTag(byte tagType) {
        return tagType >= Tag.TAG_BYTE && tagType <= Tag.TAG_DOUBLE;
    }

    private static Map<String, Integer> immutableIntMap(Map<String, Integer> input) {
        if (input == null || input.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(input));
    }
}
