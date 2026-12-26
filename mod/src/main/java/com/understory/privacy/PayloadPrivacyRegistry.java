package com.understory.privacy;

import java.util.List;

/**
 * server→client（playToClient）payload型ごとのプライバシー区分宣言（監査問題14・HG-0110c）。
 * client→serverはbroadcast漏洩の構造がないため対象外（権限検証はmenu/行為側の検査表で扱う）。
 * scripts/check_payload_privacy.py がUnderstoryNetworkの登録とこの台帳を相互照合し、
 * personal区分payloadのbroadcast送信を静的に落とす。
 *
 * <p>現行の送信はすべてsendToPlayerのdirected送信でbroadcast混在はない（HG-0110設計時に実測確認済み）。
 * この台帳の主眼は未来の混入を防ぐことと、どのpayloadが個人データを運ぶかを判定可能にすること。
 */
public final class PayloadPrivacyRegistry {

    public enum PrivacyClass {
        /** 受信者個人のデータを運ぶ——他人へ届くと漏洩。broadcastは禁止。 */
        PERSONAL,
        /** 全員に同一の内容——共有層の状態やイベント。broadcastしても漏洩にならない。 */
        SHARED
    }

    /**
     * @param payloadSimpleName payloadクラスの単純名
     * @param privacyClass 内容のプライバシー区分
     * @param note 判定の根拠
     */
    public record Row(String payloadSimpleName, PrivacyClass privacyClass, String note) {
    }

    public static final List<Row> ROWS = List.of(
            new Row("OpenBookPayload", PrivacyClass.PERSONAL,
                    "書物を読むUIの起動は読者個人の進行——他人の読書状態は見えない"),
            new Row("OpenInvitationPayload", PrivacyClass.PERSONAL,
                    "招待状は所有者の箱にのみ届き1人1通——他人が開けても所有者にのみ見える正典（docs/32 §3.3）"),
            new Row("InvitationVisibilityPayload", PrivacyClass.PERSONAL,
                    "招待状の可視性は本人限定の情報"),
            new Row("EdgeCompassTargetPayload", PrivacyClass.PERSONAL,
                    "羅針盤の指し先は個人の対象（自身の没腐遺留物を含む）——他人の死亡地点は見せない"),
            new Row("DistantSilhouetteSyncPayload", PrivacyClass.PERSONAL,
                    "個別層の遠望シルエットは観測者別の内容"),
            new Row("TransferFxPayload", PrivacyClass.PERSONAL,
                    "転移演出は転移者本人の個別層演出——音の層割当はdocs/19 §3.2"),
            new Row("OpenEndingScreenPayload", PrivacyClass.SHARED,
                    "結末画面の内容は共有層の歴史で個人秘密を含まない——綴じた者以外も見届けられる"),
            new Row("EndingVisualPayload", PrivacyClass.SHARED,
                    "結末演出は共有層イベント（全員同時配信——ADR-0008 D-3）"),
            new Row("EndingBlackoutPayload", PrivacyClass.SHARED,
                    "暗転は共有層イベント"),
            new Row("MoonlightCycleSyncPayload", PrivacyClass.SHARED,
                    "月齢周期は共有層の世界状態で全員同一"),
            new Row("FogCellSyncPayload", PrivacyClass.SHARED,
                    "霧cellのclear状態は共有層の世界状態で個人情報を含まない"),
            new Row("MusicCatalogSyncPayload", PrivacyClass.SHARED,
                    "track定義は全員同一の公開metadata——OGG本体は含まない（docs/80 §7.1）"),
            new Row("MusicDirectionSyncPayload", PrivacyClass.PERSONAL,
                    "player個別の音楽scene/episode——参加状態と位置を推測できる（docs/80 §7.1）"),
            new Row("ReadingMusicContextPayload", PrivacyClass.PERSONAL,
                    "読書行動そのものが個人情報——誰がどの形式を読んだかを推測できる（docs/80 §12.1）"),
            new Row("PortableContainerSyncPayload", PrivacyClass.SHARED,
                    "携行品容量の正本はデータパック由来で全員同一"),
            new Row("MeasurementControlPayload", PrivacyClass.PERSONAL,
                    "計測制御は検証対象個別"),
            new Row("MeasurementSyncMarkerPayload", PrivacyClass.PERSONAL,
                    "同期マーカーは検証対象個別"));

    private PayloadPrivacyRegistry() {
    }

    public static Row row(String payloadSimpleName) {
        return ROWS.stream()
                .filter(row -> row.payloadSimpleName().equals(payloadSimpleName))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("未登録のpayload: " + payloadSimpleName));
    }

    /** broadcastが許されるか——SHARED区分のみ。 */
    public static boolean broadcastable(String payloadSimpleName) {
        return row(payloadSimpleName).privacyClass() == PrivacyClass.SHARED;
    }
}
