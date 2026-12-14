package com.understory.attachment;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 投棄recordをheap統計・実物漂着・小選択へ分ける共通規則。 */
public final class DiscardClassification {
    public static final String ORIGIN_OBJECT = "origin_object";
    public static final String OVERSIZED = "oversized";
    public static final Set<String> PHYSICAL_ORIGIN_TYPES = Set.of(
            "molder_material", "unclassifiable", "l1_bin", "l2_bin");
    public static final List<String> HEAP_CATEGORIES = List.of("wood", "soil", "stone", "fiber", "misc");

    private DiscardClassification() {
    }

    public static boolean isOriginRecord(String originType) {
        return ORIGIN_OBJECT.equals(originType);
    }

    /** 個別記憶へ入らなかった由来物は、名前を失ったガラクタとして集約の量へ戻す。 */
    public static boolean isAggregateOriginFallback(String originType, int deliveryOverflowCount) {
        return isOriginRecord(originType) && deliveryOverflowCount > 0;
    }

    public static boolean isPhysicalRecord(String originType) {
        return PHYSICAL_ORIGIN_TYPES.contains(originType);
    }

    /** 特大物は座行きであり、浜の集約漂着や増築カウントへ載せない。 */
    public static boolean isSeatRecord(String originType) {
        return OVERSIZED.equals(originType);
    }

    public static boolean isSmallChoiceType(String originType) {
        return PHYSICAL_ORIGIN_TYPES.contains(originType);
    }

    public static String heapCategoryOf(String itemId) {
        String id = itemId.toLowerCase(Locale.ROOT);
        if (id.contains("log") || id.contains("plank") || id.contains("stick") || id.contains("wood") || id.contains("bamboo")) {
            return "wood";
        }
        if (id.contains("dirt") || id.contains("gravel") || id.contains("sand") || id.contains("mud") || id.contains("clay")) {
            return "soil";
        }
        if (id.contains("stone") || id.contains("cobble") || id.contains("ore") || id.contains("iron") || id.contains("gold") || id.contains("copper") || id.contains("coal")) {
            return "stone";
        }
        if (id.contains("paper") || id.contains("book") || id.contains("string") || id.contains("wool") || id.contains("leather") || id.contains("feather")) {
            return "fiber";
        }
        return "misc";
    }
}
