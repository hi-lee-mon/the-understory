package com.understory.privacy;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * 所有者限定のcontainer/装置/データを宣言的に登録する台帳（監査問題14）。
 * 新しい所有者限定対象を追加するときはここへ行を足し、VS-49の検査表を通すことを受入条件とする。
 * scripts/check_owner_privacy.py がowner保持クラスとこの台帳の登録漏れを相互に検査する。
 *
 * <p>各行は対象のクラス単純名・適用される検査観点・適用外観点の理由・プライバシー区分の正典判定を持つ。
 * SERVER_TESTABLEな観点はVS-49が自動検査し、CLIENT_MANUALな観点は手順書側で確認する。
 *
 * <p>正典判定の基準はADR-0008 D-2——国の物は「他人の物も由来を保持したまま取れる」が正典であり、
 * 他人が拾えること自体は漏洩ではない。漏洩とは由来が剥がれる・個別層が共有層へ出る・
 * 本人限定のもの（招待状・ポストの届きもの）が他人へ見えること。
 */
public final class OwnerPrivacyRegistry {

    /** 対象のプライバシー区分の正典判定。 */
    public enum PrivacyClass {
        /** 本人限定——他人へ見せる・渡すと漏洩になるもの（L1ポスト・招待状等）。 */
        OWNER_EXCLUSIVE,
        /** 由来保持つき共有——国の物は他人が拾えるが由来が残り「届ける/返す」の物語が発生する正典（ADR-0008 D-2系統3）。 */
        PROVENANCE_SHARED,
        /** 公共——そもそも個人データを持たないもの（村の共同箱等）。 */
        PUBLIC
    }

    /**
     * @param targetId 台帳上の識別子
     * @param privacyClass 正典判定によるプライバシー区分
     * @param ownerClassSimpleNames owner限定情報を保持するクラスの単純名（lintが実在と相互照合する）
     * @param serverTestedAspects VS-49が自動検査する観点
     * @param clientManualAspects クライアント側で手順確認する観点
     * @param notApplicableReasons 適用外観点とその理由
     * @param externallyVerifiedNote 他fixture（VS-05等）で検査済みの観点とその参照
     */
    public record Row(
            String targetId,
            PrivacyClass privacyClass,
            List<String> ownerClassSimpleNames,
            EnumSet<OwnerPrivacyAspect> serverTestedAspects,
            EnumSet<OwnerPrivacyAspect> clientManualAspects,
            java.util.Map<OwnerPrivacyAspect, String> notApplicableReasons,
            String externallyVerifiedNote) {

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
                    PrivacyClass.OWNER_EXCLUSIVE,
                    List.of("L1TrashBinBlockEntity", "L1TrashBinMenu"),
                    EnumSet.of(
                            OwnerPrivacyAspect.GUI,
                            OwnerPrivacyAspect.HOPPER,
                            OwnerPrivacyAspect.BREAK,
                            OwnerPrivacyAspect.RESTART),
                    EnumSet.of(OwnerPrivacyAspect.OTHER_VIEW),
                    java.util.Map.of(
                            OwnerPrivacyAspect.DEATH, "ポスト欄は世界に固定された装置で所有者死亡に連動しない",
                            OwnerPrivacyAspect.DIMENSION, "次元移動しても装置は現実側に残りowner紐付けは位置で変わらない",
                            OwnerPrivacyAspect.COPY_ON_DEATH, "attachmentではなくblock entityなのでcopyOnDeathを持たない"),
                    ""),
            new Row(
                    "l2_trash_bin",
                    PrivacyClass.OWNER_EXCLUSIVE,
                    List.of("L2TrashBinBlockEntity"),
                    EnumSet.of(OwnerPrivacyAspect.RESTART),
                    EnumSet.of(OwnerPrivacyAspect.OTHER_VIEW),
                    java.util.Map.of(
                            OwnerPrivacyAspect.GUI, "ポスト欄を持たず開くGUIがない（入り口装置）",
                            OwnerPrivacyAspect.HOPPER, "item slotを持たないため自動搬出入の対象がない",
                            OwnerPrivacyAspect.BREAK, "owner限定の内容物を持たず破壊で漏れうるものがない",
                            OwnerPrivacyAspect.DEATH, "所有者死亡に連動するデータを持たない",
                            OwnerPrivacyAspect.DIMENSION, "装置は現実側に固定でowner紐付けは位置で変わらない",
                            OwnerPrivacyAspect.COPY_ON_DEATH, "attachmentではなくblock entityなのでcopyOnDeathを持たない"),
                    "入口としての帰属はVS-05/VS-12系の転移fixtureが通す"),
            new Row(
                    "stranded_items",
                    PrivacyClass.PROVENANCE_SHARED,
                    List.of("StrandedItemsBlockEntity"),
                    EnumSet.of(
                            OwnerPrivacyAspect.BREAK,
                            OwnerPrivacyAspect.RESTART),
                    EnumSet.of(OwnerPrivacyAspect.OTHER_VIEW),
                    java.util.Map.of(
                            OwnerPrivacyAspect.GUI, "開くGUIがなくクリック回収——他人が拾えるのは正典（ADR-0008 D-2系統3）で漏洩でない",
                            OwnerPrivacyAspect.HOPPER, "由来はitem componentとして物品に乗るため自動搬出で剥がれない",
                            OwnerPrivacyAspect.DEATH, "世界に固定された残置物で所有者死亡に連動しない",
                            OwnerPrivacyAspect.DIMENSION, "国側に固定された残置物で次元移動の対象でない",
                            OwnerPrivacyAspect.COPY_ON_DEATH, "attachmentではなくblock entityなのでcopyOnDeathを持たない"),
                    "他人が拾った際のheld_for_return付与はVS-18が検査済み"),
            new Row(
                    "molder_remains",
                    PrivacyClass.PROVENANCE_SHARED,
                    List.of("MolderRemainsBlockEntity"),
                    EnumSet.of(
                            OwnerPrivacyAspect.BREAK,
                            OwnerPrivacyAspect.RESTART),
                    EnumSet.of(OwnerPrivacyAspect.OTHER_VIEW),
                    java.util.Map.of(
                            OwnerPrivacyAspect.GUI, "開くGUIがなくクリック回収——取りに戻る物語の担い手で他人回収も正典の物語分岐",
                            OwnerPrivacyAspect.HOPPER, "由来はitem componentとして物品に乗るため自動搬出で剥がれない",
                            OwnerPrivacyAspect.DEATH, "遺留物自体が死亡の産物で二重の死亡連動はない",
                            OwnerPrivacyAspect.DIMENSION, "死亡地点に固定された遺留物で次元移動の対象でない",
                            OwnerPrivacyAspect.COPY_ON_DEATH, "attachmentではなくblock entityなのでcopyOnDeathを持たない"),
                    "死亡時の喪失対象選定（未登録25%+携行品の中身）はVS-04系が検査済み"),
            new Row(
                    "portable_container",
                    PrivacyClass.OWNER_EXCLUSIVE,
                    List.of("PortableContainerItem"),
                    EnumSet.of(OwnerPrivacyAspect.RESTART),
                    EnumSet.of(OwnerPrivacyAspect.OTHER_VIEW),
                    java.util.Map.of(
                            OwnerPrivacyAspect.GUI, "本人インベントリ内のbundle itemで他人は開けない（インベントリ不可侵）",
                            OwnerPrivacyAspect.HOPPER, "blockではなくitemなので自動搬出入の対象でない",
                            OwnerPrivacyAspect.BREAK, "blockでないため破壊の観点はない",
                            OwnerPrivacyAspect.DEATH, "死亡時の中身喪失は正典の喪失設計で漏洩ではない——VS-04系で検査済み",
                            OwnerPrivacyAspect.DIMENSION, "持ち物として次元をまたぐもので器自体の紐付けは変わらない",
                            OwnerPrivacyAspect.COPY_ON_DEATH, "itemスタックはattachmentでなくcopyOnDeathの対象外"),
                    "容量計上・正典容量表示・残置連動はVS-05が検査済み"),
            new Row(
                    "salvage_forge",
                    PrivacyClass.PUBLIC,
                    List.of("SalvageForgeMenu"),
                    EnumSet.noneOf(OwnerPrivacyAspect.class),
                    EnumSet.noneOf(OwnerPrivacyAspect.class),
                    java.util.Map.of(
                            OwnerPrivacyAspect.GUI, "鍛錬の庭は村の共用施設——その場で自分の品を加工するだけで個人データを蓄えない",
                            OwnerPrivacyAspect.OTHER_VIEW, "個人データを持たないため描画分岐がない",
                            OwnerPrivacyAspect.HOPPER, "加工スロットは個人データでなく自動搬出入の制限対象でない",
                            OwnerPrivacyAspect.BREAK, "個人データを蓄えない",
                            OwnerPrivacyAspect.DEATH, "個人データを持たない",
                            OwnerPrivacyAspect.DIMENSION, "個人データを持たない",
                            OwnerPrivacyAspect.RESTART, "永続化する個人データを持たない",
                            OwnerPrivacyAspect.COPY_ON_DEATH, "個人データを持たない"),
                    "menu開放は共用施設の正典——加工成果は利用者のインベントリへ直接入る"),
            new Row(
                    "naming_stand",
                    PrivacyClass.PUBLIC,
                    List.of("NamingStandMenu"),
                    EnumSet.noneOf(OwnerPrivacyAspect.class),
                    EnumSet.noneOf(OwnerPrivacyAspect.class),
                    java.util.Map.of(
                            OwnerPrivacyAspect.GUI, "名付けの台はその場で自分の品を命名する装置で個人データを蓄えない",
                            OwnerPrivacyAspect.OTHER_VIEW, "個人データを持たないため描画分岐がない",
                            OwnerPrivacyAspect.HOPPER, "命名スロットは個人データでなく制限対象でない",
                            OwnerPrivacyAspect.BREAK, "個人データを蓄えない",
                            OwnerPrivacyAspect.DEATH, "個人データを持たない",
                            OwnerPrivacyAspect.DIMENSION, "個人データを持たない",
                            OwnerPrivacyAspect.RESTART, "永続化する個人データを持たない",
                            OwnerPrivacyAspect.COPY_ON_DEATH, "個人データを持たない"),
                    "命名結果は利用者のインベントリの品へ直接反映される"),
            new Row(
                    "village_common_bin",
                    PrivacyClass.PUBLIC,
                    List.of(),
                    EnumSet.noneOf(OwnerPrivacyAspect.class),
                    EnumSet.noneOf(OwnerPrivacyAspect.class),
                    java.util.Map.of(
                            OwnerPrivacyAspect.GUI, "公共の帰還経路で個人データを持たない（GUIなし）",
                            OwnerPrivacyAspect.OTHER_VIEW, "個人データを持たないため描画分岐がない",
                            OwnerPrivacyAspect.HOPPER, "item slotを持たない",
                            OwnerPrivacyAspect.BREAK, "個人データを持たず破壊で漏れうるものがない",
                            OwnerPrivacyAspect.DEATH, "個人データを持たない",
                            OwnerPrivacyAspect.DIMENSION, "入口装置で転移の対象でない",
                            OwnerPrivacyAspect.RESTART, "永続化する個人データを持たない",
                            OwnerPrivacyAspect.COPY_ON_DEATH, "個人データを持たない"),
                    "公共の帰還経路としての転移はVS-05/VS-12系が通す——登録は検査表の網羅性のため"));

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
