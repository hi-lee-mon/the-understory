package com.understory.salvage;

import net.minecraft.resources.ResourceLocation;

import java.util.Optional;
import java.util.UUID;

/** 動的配置IDの接頭辞と組み立て/分解を一箇所へ集める。新規生成は意味のある接頭辞を使い、散在していた文字列操作だけを共通化する。 */
public final class ContentPlacementIds {
    public static final String DECOR_PREFIX = "decor:";
    public static final String DISCARD_OBJECT_PREFIX = "discard_object:";
    public static final String ORIGIN_DELIVERY_PREFIX = "origin_delivery:";
    public static final String JOURNAL_COPY_PREFIX = "journal_copy:";
    public static final String SPIRIT_MATERIAL_PREFIX = "spirit_material:";
    public static final String RESIDENT_STILLED_PREFIX = "resident_stilled:";
    public static final String COMMON_DISCARD_OBJECT_PREFIX = "common_discard_object:";
    public static final String EDGE_COMPASS_PREFIX = "edge_compass:";
    public static final String MOONLIT_TRIAL_CORE_PLACEMENT_ID = "understory:chapter01/moonlit_islet/moonlit_trial_core";

    private ContentPlacementIds() {
    }

    public static boolean isDecor(String placementId) {
        return placementId != null && placementId.startsWith(DECOR_PREFIX);
    }

    public static String decor(String id) {
        return DECOR_PREFIX + id;
    }

    public static boolean isDiscardObject(String placementId) {
        return placementId != null && placementId.startsWith(DISCARD_OBJECT_PREFIX);
    }

    public static String discardObjectOwnerPrefix(UUID owner) {
        return DISCARD_OBJECT_PREFIX + owner + ":";
    }

    public static String discardObjectBase(UUID owner, String originType, String itemId) {
        return discardObjectOwnerPrefix(owner) + originType + ":" + itemId;
    }


    /**
     * `discard_object:<owner>:<originType>:<namespace>:<path>:<generation>` の厳密な分解。
     * itemId自身の `:` と世代suffixを混同しないよう、owner/種別/resource locationの形を先に確かめる。
     * generationがint範囲を超える場合は overflow=true で返し、呼び出し側がceilingへ無判断で畳み込まないようにする。
     */
    public static Optional<DiscardObjectGeneration> parseDiscardObjectGeneration(String placementId) {
        if (!isDiscardObject(placementId)) {
            return Optional.empty();
        }
        String[] parts = placementId.split(":", -1);
        if (parts.length != 6 || !"discard_object".equals(parts[0])) {
            return Optional.empty();
        }
        try {
            UUID.fromString(parts[1]);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        if (parts[2].isEmpty() || parts[3].isEmpty() || parts[4].isEmpty()
                || ResourceLocation.tryParse(parts[3] + ":" + parts[4]) == null
                || parts[5].isEmpty() || !parts[5].chars().allMatch(Character::isDigit)) {
            return Optional.empty();
        }
        final long parsed;
        try {
            parsed = Long.parseLong(parts[5]);
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
        boolean overflow = parsed > Integer.MAX_VALUE;
        int generation = overflow ? Integer.MAX_VALUE : (int) parsed;
        int suffixStart = placementId.lastIndexOf(':');
        return Optional.of(new DiscardObjectGeneration(placementId.substring(0, suffixStart), generation, overflow));
    }

    public record DiscardObjectGeneration(String baseId, int generation, boolean overflow) {
    }

    /** generationを除く `discard_object:<owner>:<originType>:<namespace>:<path>` 部分の形だけを確かめる。 */
    public static boolean isDiscardObjectBase(String baseId) {
        return baseId != null && parseDiscardObjectGeneration(baseId + ":0").isPresent();
    }

    public static boolean isCommonDiscardObject(String placementId) {
        return placementId != null && placementId.startsWith(COMMON_DISCARD_OBJECT_PREFIX);
    }

    public static boolean isEdgeCompass(String placementId) {
        return placementId != null && placementId.startsWith(EDGE_COMPASS_PREFIX);
    }

    public static String edgeCompass(String siteId, UUID player) {
        return EDGE_COMPASS_PREFIX + siteId + ":" + player;
    }

    public static boolean isOriginDelivery(String placementId) {
        return placementId != null && placementId.startsWith(ORIGIN_DELIVERY_PREFIX);
    }

    public static String originDelivery(String deliveryId) {
        return ORIGIN_DELIVERY_PREFIX + deliveryId;
    }

    public static Optional<String> originDeliveryId(String placementId) {
        return isOriginDelivery(placementId)
                ? Optional.of(placementId.substring(ORIGIN_DELIVERY_PREFIX.length()))
                : Optional.empty();
    }

    public static String originDeliveryOwnerPrefix(UUID owner) {
        return ORIGIN_DELIVERY_PREFIX + owner + ":";
    }

    public static String spiritMaterial(String spiritId) {
        return SPIRIT_MATERIAL_PREFIX + stableToken(spiritId);
    }

    public static String residentStilled(String residentRecordId) {
        return RESIDENT_STILLED_PREFIX + stableToken(residentRecordId);
    }

    /** 動的配置ID内で衝突しない簡潔なtoken。安全文字は残し、それ以外だけhex escapeする。 */
    private static String stableToken(String raw) {
        StringBuilder token = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-') {
                token.append(c);
            } else {
                token.append('~').append(String.format(java.util.Locale.ROOT, "%02x", (int) c));
            }
        }
        return token.toString();
    }

    public static String journalCopy(String chapterId, UUID player) {
        // 手記写しは静的配置ではなく既存worldへ蓄積された動的ID。第1章だけは
        // canonical化前の短縮keyをaliasとして残し、台帳canonical化で再発行しない。
        String dynamicChapterKey = com.understory.chapter.ChapterProgressData.CHAPTER01_CANONICAL.equals(chapterId)
                ? "chapter01" : chapterId;
        return JOURNAL_COPY_PREFIX + dynamicChapterKey + ":" + player;
    }
}
