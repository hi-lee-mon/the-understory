package com.understory.privacy;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * 所有者限定のcontainer/装置/データを宣言的に登録する台帳（監査問題14）。
 * 新しい所有者限定対象を追加するときはここへ行を足し、VS-49の検査表を通すことを受入条件とする。
 * scripts/check_owner_privacy.py がowner保持クラスとこの台帳の登録漏れを相互に検査する。
 *
 * <p>各行は対象のクラス単純名・適用される検査観点・適用外観点の理由を持つ。
 * SERVER_TESTABLEな観点はVS-49が自動検査し、CLIENT_MANUALな観点は手順書側で確認する。
 */
public final class OwnerPrivacyRegistry {

    /**
     * @param targetId 台帳上の識別子
     * @param ownerClassSimpleNames owner限定情報を保持するクラスの単純名（lintが実在と相互照合する）
     * @param serverTestedAspects VS-49が自動検査する観点
     * @param clientManualAspects クライアント側で手順確認する観点
     * @param notApplicableReasons 適用外観点とその理由
     */
    public record Row(
            String targetId,
            List<String> ownerClassSimpleNames,
            EnumSet<OwnerPrivacyAspect> serverTestedAspects,
            EnumSet<OwnerPrivacyAspect> clientManualAspects,
            java.util.Map<OwnerPrivacyAspect, String> notApplicableReasons) {

        public Row {
            ownerClassSimpleNames = List.copyOf(ownerClassSimpleNames);
            notApplicableReasons = java.util.Map.copyOf(notApplicableReasons);
            for (OwnerPrivacyAspect aspect : OwnerPrivacyAspect.values()) {
                int coverage = (serverTestedAspects.contains(aspect) ? 1 : 0)
                        + (clientManualAspects.contains(aspect) ? 1 : 0)
                        + (notApplicableReasons.containsKey(aspect) ? 1 : 0);
                if (coverage != 1) {
                    throw new IllegalArgumentException(
                            targetId + ": 観点 " + aspect + " の分類が重複または未宣言です（各観点はtested/manual/naのどれか1つ）");
                }
            }
        }
    }

    public static final List<Row> ROWS = List.of(
            new Row(
                    "l1_trash_bin",
                    List.of("L1TrashBinBlockEntity"),
                    EnumSet.of(
                            OwnerPrivacyAspect.GUI,
                            OwnerPrivacyAspect.HOPPER,
                            OwnerPrivacyAspect.BREAK,
                            OwnerPrivacyAspect.RESTART),
                    EnumSet.of(OwnerPrivacyAspect.OTHER_VIEW),
                    java.util.Map.of(
                            OwnerPrivacyAspect.DEATH, "ポスト欄は世界に固定された装置で所有者死亡に連動しない",
                            OwnerPrivacyAspect.DIMENSION, "次元移動しても装置は現実側に残りowner紐付けは位置で変わらない",
                            OwnerPrivacyAspect.COPY_ON_DEATH, "attachmentではなくblock entityなのでcopyOnDeathを持たない")),
            new Row(
                    "l2_trash_bin",
                    List.of("L2TrashBinBlockEntity"),
                    EnumSet.of(OwnerPrivacyAspect.RESTART),
                    EnumSet.of(OwnerPrivacyAspect.OTHER_VIEW),
                    java.util.Map.of(
                            OwnerPrivacyAspect.GUI, "ポスト欄を持たず開くGUIがない（入り口装置）",
                            OwnerPrivacyAspect.HOPPER, "item slotを持たないため自動搬出入の対象がない",
                            OwnerPrivacyAspect.BREAK, "owner限定の内容物を持たず破壊で漏れうるものがない",
                            OwnerPrivacyAspect.DEATH, "所有者死亡に連動するデータを持たない",
                            OwnerPrivacyAspect.DIMENSION, "装置は現実側に固定でowner紐付けは位置で変わらない",
                            OwnerPrivacyAspect.COPY_ON_DEATH, "attachmentではなくblock entityなのでcopyOnDeathを持たない")));

    private OwnerPrivacyRegistry() {
    }

    public static Row row(String targetId) {
        return ROWS.stream()
                .filter(row -> row.targetId().equals(targetId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("未登録の対象: " + targetId));
    }

    /** lint用——登録された全クラス単純名。 */
    public static Set<String> registeredClassSimpleNames() {
        java.util.Set<String> names = new java.util.HashSet<>();
        for (Row row : ROWS) {
            names.addAll(row.ownerClassSimpleNames());
        }
        return names;
    }
}
