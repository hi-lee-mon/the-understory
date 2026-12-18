package com.understory.discard;

import com.understory.content.ContentDefinitions.ChapterAffinityRulesDefinition;
import com.understory.content.UnderstoryContentManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * C2-03：章アフィニティルールの一致と着弾slot選択。
 * slot選択はownerとこれまでの配達履歴だけから決まる。乱数を保存しないので再起動後も同じ系列を辿る。
 */
public final class ChapterAffinityService {
    private static final String SLOT_SEPARATOR = "/";

    private ChapterAffinityService() {
    }

    public static Optional<ChapterAffinityRulesDefinition.AffinityRule> ruleFor(ItemStack stack) {
        ChapterAffinityRulesDefinition definition = UnderstoryContentManager.affinityRules();
        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return definition.rules().stream()
                .sorted((left, right) -> Integer.compare(right.priority(), left.priority()))
                .filter(rule -> matches(rule.match(), stack, itemId))
                .findFirst();
    }

    private static boolean matches(ChapterAffinityRulesDefinition.AffinityMatch match, ItemStack stack, String itemId) {
        boolean itemMatched = match.itemIds().contains(itemId);
        boolean tagMatched = false;
        for (String tagId : match.itemTags()) {
            ResourceLocation parsed = ResourceLocation.tryParse(tagId);
            if (parsed != null && stack.is(TagKey.create(Registries.ITEM, parsed))) {
                tagMatched = true;
                break;
            }
        }
        return itemMatched || tagMatched;
    }

    public static String encodeDestination(String destinationId, String slotId) {
        return destinationId + SLOT_SEPARATOR + slotId;
    }

    public static boolean isAffinityDestination(String encoded) {
        return decode(encoded).isPresent();
    }

    public static Optional<DecodedDestination> decode(String encoded) {
        int separator = encoded.lastIndexOf(SLOT_SEPARATOR);
        if (separator <= 0 || separator == encoded.length() - 1) {
            return Optional.empty();
        }
        String destinationId = encoded.substring(0, separator);
        String slotId = encoded.substring(separator + 1);
        ChapterAffinityRulesDefinition.AffinityDestination destination = UnderstoryContentManager.affinityRules().destinations().get(destinationId);
        if (destination == null) {
            return Optional.empty();
        }
        for (ChapterAffinityRulesDefinition.AffinitySlot slot : destination.slots()) {
            if (slot.id().equals(slotId)) {
                return Optional.of(new DecodedDestination(destinationId, destination, slot));
            }
        }
        return Optional.empty();
    }

    /**
     * ownerの配達履歴からslotを返す。どのslotも受けられない場合はemptyで、呼び出し側が従来fallbackへ縮退する。
     */
    public static Optional<ChapterAffinityRulesDefinition.AffinitySlot> selectSlot(
            String destinationId,
            UUID owner,
            OriginDeliveryData data) {
        ChapterAffinityRulesDefinition.AffinityDestination destination = UnderstoryContentManager.affinityRules().destinations().get(destinationId);
        if (destination == null || destination.slots().isEmpty()) {
            return Optional.empty();
        }
        // guarantee_firstの主展示が容量へ達したら、別slotをoverflow受けへしない。
        // 独立展示や郵便受けは主展示に空きがある間だけの通常配布先で、溢れた分は呼び出し側の集約漂着へ落ちる。
        for (ChapterAffinityRulesDefinition.AffinitySlot slot : destination.slots()) {
            if (slot.guaranteeFirst() && slot.capacityPerOwner() > 0 && isFull(destinationId, slot, owner, data)) {
                return Optional.empty();
            }
        }
        List<ChapterAffinityRulesDefinition.AffinitySlot> eligible = new ArrayList<>();
        for (ChapterAffinityRulesDefinition.AffinitySlot slot : destination.slots()) {
            if (!isFull(destinationId, slot, owner, data)) {
                eligible.add(slot);
            }
        }
        if (eligible.isEmpty()) {
            return Optional.empty();
        }
        int priorCount = destinationRecordCount(destinationId, owner, data, false);
        if (priorCount == 0) {
            for (ChapterAffinityRulesDefinition.AffinitySlot slot : eligible) {
                if (slot.guaranteeFirst()) {
                    return Optional.of(slot);
                }
            }
        }
        // max_per_ownerを持つ独立展示は、少ない投棄数でも一度は姿を見せる。
        // 拾われて空いただけでは常に同じ場所へ集中しないよう、「まだ一度も配達していない」時だけ優先する。
        if (priorCount > 0) {
            for (ChapterAffinityRulesDefinition.AffinitySlot slot : eligible) {
                if (slot.maxPerOwner() > 0 && slotRecordCount(destinationId, slot, owner, data, false) == 0) {
                    return Optional.of(slot);
                }
            }
        }
        int totalWeight = 0;
        for (ChapterAffinityRulesDefinition.AffinitySlot slot : eligible) {
            totalWeight += slot.weight();
        }
        int cursor = Math.floorMod((int) stableHash(owner) + priorCount, totalWeight);
        for (ChapterAffinityRulesDefinition.AffinitySlot slot : eligible) {
            cursor -= slot.weight();
            if (cursor < 0) {
                return Optional.of(slot);
            }
        }
        return Optional.of(eligible.get(eligible.size() - 1));
    }

    public static boolean isFull(
            String destinationId,
            ChapterAffinityRulesDefinition.AffinitySlot slot,
            UUID owner,
            OriginDeliveryData data) {
        return remainingCapacity(destinationId, slot, owner, data) <= 0;
    }

    /** capacity/max両方を独立に見た残り受入個数。上限なしはint最大値を返す。 */
    public static int remainingCapacity(
            String destinationId,
            ChapterAffinityRulesDefinition.AffinitySlot slot,
            UUID owner,
            OriginDeliveryData data) {
        int active = slotRecordCount(destinationId, slot, owner, data, true);
        int remaining = Integer.MAX_VALUE;
        if (slot.capacityPerOwner() > 0) {
            remaining = Math.min(remaining, slot.capacityPerOwner() - active);
        }
        if (slot.maxPerOwner() > 0) {
            remaining = Math.min(remaining, slot.maxPerOwner() - active);
        }
        return remaining;
    }

    private static int destinationRecordCount(String destinationId, UUID owner, OriginDeliveryData data, boolean activeOnly) {
        int count = 0;
        String prefix = destinationId + SLOT_SEPARATOR;
        for (OriginDeliveryData.DeliveryRecord record : data.recordsForOwner(owner)) {
            if (record.destination != null && record.destination.startsWith(prefix) && (!activeOnly || isActive(record))) {
                // slot巡回は「配達record何件目か」で決める。物品stackの個数まで数えると、
                // 同じ重み付けが紙16枚の1回へ過剰に傾く。
                count++;
            }
        }
        return count;
    }

    private static int slotRecordCount(
            String destinationId,
            ChapterAffinityRulesDefinition.AffinitySlot slot,
            UUID owner,
            OriginDeliveryData data,
            boolean activeOnly) {
        int count = 0;
        String encoded = encodeDestination(destinationId, slot.id());
        for (OriginDeliveryData.DeliveryRecord record : data.recordsForOwner(owner)) {
            if (encoded.equals(record.destination) && (!activeOnly || isActive(record))) {
                count += Math.max(1, record.activeMemoryCount);
            }
        }
        return count;
    }

    private static boolean isActive(OriginDeliveryData.DeliveryRecord record) {
        return OriginDeliveryData.isActiveInFlow(record.status) && record.activeMemoryCount > 0;
    }

    private static long stableHash(UUID owner) {
        long value = owner.getMostSignificantBits() ^ owner.getLeastSignificantBits();
        value ^= value >>> 33;
        value *= 0xff51afd7ed558ccdL;
        value ^= value >>> 33;
        value *= 0xc4ceb9fe1a85ec53L;
        value ^= value >>> 33;
        return value;
    }

    public record DecodedDestination(
            String destinationId,
            ChapterAffinityRulesDefinition.AffinityDestination destination,
            ChapterAffinityRulesDefinition.AffinitySlot slot) {
    }
}
