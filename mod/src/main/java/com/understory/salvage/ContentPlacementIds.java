package com.understory.salvage;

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
        return JOURNAL_COPY_PREFIX + chapterId + ":" + player;
    }
}
