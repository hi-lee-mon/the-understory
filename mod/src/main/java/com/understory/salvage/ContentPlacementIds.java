package com.understory.salvage;

import java.util.Optional;
import java.util.UUID;

/** 動的配置IDの接頭辞と組み立て/分解を一箇所へ集める。ID形式を変えず、散在していた文字列操作だけを共通化する。 */
public final class ContentPlacementIds {
    public static final String DECOR_PREFIX = "decor:";
    public static final String DISCARD_OBJECT_PREFIX = "discard_object:";
    public static final String ORIGIN_DELIVERY_PREFIX = "origin_delivery:";
    public static final String JOURNAL_COPY_PREFIX = "journal_copy:";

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

    public static String journalCopy(String chapterId, UUID player) {
        return JOURNAL_COPY_PREFIX + chapterId + ":" + player;
    }
}
