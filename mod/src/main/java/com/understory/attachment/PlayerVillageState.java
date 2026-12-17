package com.understory.attachment;

import com.understory.save.NbtAttachmentSerializer;
import com.understory.save.SaveSchemaSupport;
import com.understory.save.UnknownTagFields;
import net.minecraft.nbt.CompoundTag;

import java.util.Set;

/** VS-22：村初到達・手記受取・固定NPC面識の個人進行。 */
public record PlayerVillageState(
        int schemaVersion,
        boolean journalReceived,
        boolean elderMet,
        boolean scrapChildMet,
        boolean namelessResidentMet,
        UnknownTagFields unknownFields) {
    public static final int CURRENT_SCHEMA_VERSION = 2;
    public static final PlayerVillageState EMPTY = new PlayerVillageState(
            CURRENT_SCHEMA_VERSION, false, false, false, false, UnknownTagFields.empty());
    public static final NbtAttachmentSerializer<PlayerVillageState> SERIALIZER = new NbtAttachmentSerializer<>(
            (tag, provider) -> fromTag(tag),
            (value, provider) -> value.toTag());

    private static final Set<String> KNOWN_KEYS = Set.of(
            "schema_version", "journal_received", "elder_met", "scrap_child_met", "nameless_resident_met");

    public PlayerVillageState {
        unknownFields = unknownFields == null ? UnknownTagFields.empty() : unknownFields;
    }

    public static PlayerVillageState fromTag(CompoundTag tag) {
        SaveSchemaSupport.VersionRead version = SaveSchemaSupport.readVersion(tag, "player_village", CURRENT_SCHEMA_VERSION);
        return new PlayerVillageState(
                // v2は名を持たない住人との面識を後方互換で足す追加版なので、
                // 未版/初版は既定値falseへ補完してv2として書き直せる。未来版は押し戻さない。
                Math.max(version.storedVersion(), CURRENT_SCHEMA_VERSION),
                tag.getBoolean("journal_received"),
                tag.getBoolean("elder_met"),
                tag.getBoolean("scrap_child_met"),
                tag.getBoolean("nameless_resident_met"),
                UnknownTagFields.capture(tag, KNOWN_KEYS));
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        SaveSchemaSupport.writeVersion(tag, schemaVersion);
        if (journalReceived) {
            tag.putBoolean("journal_received", true);
        }
        if (elderMet) {
            tag.putBoolean("elder_met", true);
        }
        if (scrapChildMet) {
            tag.putBoolean("scrap_child_met", true);
        }
        if (namelessResidentMet) {
            tag.putBoolean("nameless_resident_met", true);
        }
        unknownFields.mergeInto(tag);
        return tag;
    }

    public PlayerVillageState withJournalReceived() {
        return new PlayerVillageState(schemaVersion, true, elderMet, scrapChildMet, namelessResidentMet, unknownFields);
    }

    public PlayerVillageState withElderMet() {
        return new PlayerVillageState(schemaVersion, journalReceived, true, scrapChildMet, namelessResidentMet, unknownFields);
    }

    public PlayerVillageState withScrapChildMet() {
        return new PlayerVillageState(schemaVersion, journalReceived, elderMet, true, namelessResidentMet, unknownFields);
    }

    public PlayerVillageState withNamelessResidentMet() {
        return new PlayerVillageState(schemaVersion, journalReceived, elderMet, scrapChildMet, true, unknownFields);
    }
}
