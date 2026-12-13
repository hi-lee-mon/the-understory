package com.understory.attachment;

import com.understory.save.NbtAttachmentSerializer;
import com.understory.save.SaveSchemaSupport;
import com.understory.save.SerializedItemStack;
import com.understory.save.UnknownTagFields;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** S2-01の異物残置レコード。固定slotとitem NBTを、missing itemでも落とさず保持する。 */
public record PlayerForeignLeftoversState(
        int schemaVersion,
        Map<String, SiteRecord> sites,
        UnknownTagFields unknownFields,
        UnknownTagFields unknownSiteEntries) {
    public static final int CURRENT_SCHEMA_VERSION = 1;
    public static final PlayerForeignLeftoversState EMPTY = new PlayerForeignLeftoversState(
            CURRENT_SCHEMA_VERSION, Map.of(), UnknownTagFields.empty(), UnknownTagFields.empty());
    public static final NbtAttachmentSerializer<PlayerForeignLeftoversState> SERIALIZER = new NbtAttachmentSerializer<>(
            (tag, provider) -> fromTag(tag),
            (value, provider) -> value.toTag());

    private static final Set<String> ROOT_KNOWN_KEYS = Set.of("schema_version", "sites");
    private static final Set<String> SITE_KNOWN_KEYS = Set.of("next_slot", "item_slots");

    /** item_slots内のcompoundだがslotを読めない要素。位置と内容を変えずに再保存する。 */
    public record MalformedItemSlots(List<CompoundTag> values) {
        public static final MalformedItemSlots EMPTY = new MalformedItemSlots(List.of());

        public MalformedItemSlots {
            List<CompoundTag> copied = new ArrayList<>();
            if (values != null) {
                for (CompoundTag value : values) {
                    if (value != null) {
                        copied.add(value.copy());
                    }
                }
            }
            values = List.copyOf(copied);
        }

        @Override
        public List<CompoundTag> values() {
            List<CompoundTag> copied = new ArrayList<>();
            for (CompoundTag value : values) {
                copied.add(value.copy());
            }
            return copied;
        }

        public boolean isEmpty() {
            return values.isEmpty();
        }
    }

    public record SiteRecord(
            int nextSlot,
            Map<Integer, SerializedItemStack> items,
            MalformedItemSlots malformedItemSlots,
            UnknownTagFields unknownFields,
            boolean itemSlotsMalformed) {
        public static final SiteRecord EMPTY = new SiteRecord(0, Map.of(), MalformedItemSlots.EMPTY, UnknownTagFields.empty(), false);

        public SiteRecord {
            items = immutableSlotCopy(items);
            malformedItemSlots = malformedItemSlots == null ? MalformedItemSlots.EMPTY : malformedItemSlots;
            unknownFields = unknownFields == null ? UnknownTagFields.empty() : unknownFields;
            int maxSlot = items.keySet().stream().mapToInt(Integer::intValue).max().orElse(-1);
            nextSlot = Math.max(nextSlot, maxSlot + 1);
        }

        public Optional<ItemStack> stackAt(int slot, HolderLookup.Provider registries) {
            SerializedItemStack serialized = items.get(slot);
            return serialized == null ? Optional.empty() : serialized.parse(registries);
        }

        public SiteRecord withItems(Map<Integer, SerializedItemStack> updatedItems, int updatedNextSlot) {
            return new SiteRecord(updatedNextSlot, updatedItems, malformedItemSlots, unknownFields, itemSlotsMalformed);
        }

        public SiteRecord withoutSlot(int slot) {
            Map<Integer, SerializedItemStack> updated = new LinkedHashMap<>(items);
            updated.remove(slot);
            return new SiteRecord(nextSlot, updated, malformedItemSlots, unknownFields, itemSlotsMalformed);
        }

        private static SiteRecord fromTag(CompoundTag tag) {
            Map<Integer, SerializedItemStack> items = new LinkedHashMap<>();
            List<CompoundTag> malformed = new ArrayList<>();
            Set<String> claimed = new HashSet<>(SITE_KNOWN_KEYS);
            boolean claimItemSlots = false;
            if (tag.contains("item_slots", Tag.TAG_LIST)) {
                ListTag list = (ListTag) tag.get("item_slots");
                if (list != null && (list.isEmpty() || list.getElementType() == Tag.TAG_COMPOUND)) {
                    claimItemSlots = true;
                    for (int index = 0; index < list.size(); index++) {
                        CompoundTag itemTag = list.getCompound(index);
                        if (itemTag.contains("slot", Tag.TAG_INT)) {
                            items.put(itemTag.getInt("slot"), SerializedItemStack.of(itemTag));
                        } else {
                            malformed.add(itemTag);
                        }
                    }
                }
            }
            if (!claimItemSlots) {
                claimed.remove("item_slots");
            }
            return new SiteRecord(
                    tag.getInt("next_slot"),
                    items,
                    new MalformedItemSlots(malformed),
                    UnknownTagFields.capture(tag, claimed),
                    tag.contains("item_slots") && !claimItemSlots);
        }

        private CompoundTag toTag() {
            CompoundTag tag = new CompoundTag();
            tag.putInt("next_slot", nextSlot);
            // 同じNBTキーへcanonical listとraw不正値を両立できない。不正containerは、
            // 有効itemが無い限りcanonical出力を抑えてraw側を優先する。
            if (!itemSlotsMalformed || !items.isEmpty()) {
                ListTag list = new ListTag();
                for (Map.Entry<Integer, SerializedItemStack> entry : items.entrySet()) {
                    list.add(entry.getValue().tag());
                }
                for (CompoundTag malformed : malformedItemSlots.values) {
                    list.add(malformed.copy());
                }
                tag.put("item_slots", list);
            }
            unknownFields.mergeInto(tag);
            return tag;
        }
    }

    public PlayerForeignLeftoversState {
        sites = immutableCopy(sites);
        unknownFields = unknownFields == null ? UnknownTagFields.empty() : unknownFields;
        unknownSiteEntries = unknownSiteEntries == null ? UnknownTagFields.empty() : unknownSiteEntries;
    }

    public static PlayerForeignLeftoversState fromTag(CompoundTag tag) {
        SaveSchemaSupport.VersionRead version = SaveSchemaSupport.readVersion(tag, "player_foreign_leftovers", CURRENT_SCHEMA_VERSION);
        Map<String, SiteRecord> sites = new LinkedHashMap<>();
        UnknownTagFields unknownSiteEntries = UnknownTagFields.empty();
        if (tag.contains("sites", Tag.TAG_COMPOUND)) {
            CompoundTag sitesTag = tag.getCompound("sites");
            Set<String> claimedSiteKeys = new HashSet<>();
            for (String siteKey : sitesTag.getAllKeys()) {
                if (sitesTag.getTagType(siteKey) != Tag.TAG_COMPOUND) {
                    continue;
                }
                sites.put(siteKey, SiteRecord.fromTag(sitesTag.getCompound(siteKey)));
                claimedSiteKeys.add(siteKey);
            }
            unknownSiteEntries = UnknownTagFields.capture(sitesTag, claimedSiteKeys);
        }
        Set<String> rootClaimed = new HashSet<>(ROOT_KNOWN_KEYS);
        if (tag.contains("sites") && !tag.contains("sites", Tag.TAG_COMPOUND)) {
            rootClaimed.remove("sites");
        }
        return new PlayerForeignLeftoversState(
                version.storedVersion(),
                sites,
                UnknownTagFields.capture(tag, rootClaimed),
                unknownSiteEntries);
    }

    public CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        SaveSchemaSupport.writeVersion(tag, schemaVersion);
        if (!sites.isEmpty() || !unknownSiteEntries.isEmpty()) {
            CompoundTag sitesTag = new CompoundTag();
            for (Map.Entry<String, SiteRecord> entry : sites.entrySet()) {
                sitesTag.put(entry.getKey(), entry.getValue().toTag());
            }
            unknownSiteEntries.mergeInto(sitesTag);
            tag.put("sites", sitesTag);
        }
        unknownFields.mergeInto(tag);
        return tag;
    }

    public SiteRecord site(String siteId) {
        return sites.getOrDefault(siteId, SiteRecord.EMPTY);
    }

    public PlayerForeignLeftoversState withSite(String siteId, SiteRecord site) {
        if (siteId == null || siteId.isEmpty() || site == null) {
            return this;
        }
        Map<String, SiteRecord> updated = new LinkedHashMap<>(sites);
        updated.put(siteId, site);
        return new PlayerForeignLeftoversState(schemaVersion, updated, unknownFields, unknownSiteEntries);
    }

    private static Map<Integer, SerializedItemStack> immutableSlotCopy(Map<Integer, SerializedItemStack> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }

    private static <T> Map<String, T> immutableCopy(Map<String, T> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }
}
