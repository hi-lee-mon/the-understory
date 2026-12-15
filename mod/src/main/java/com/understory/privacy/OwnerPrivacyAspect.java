package com.understory.privacy;

/**
 * 所有者限定データの非漏洩を検査する観点（監査問題14の検査表）。
 * 各対象は該当する観点だけを registry へ宣言し、VS-49が宣言どおり検査する。
 */
public enum OwnerPrivacyAspect {
    /** GUIを本人だけが開け、他人には開かせない。 */
    GUI,
    /** 他人視点の描画・ツールチップへ本人データが出ない。クライアント側はVS-49の対象外で手順書確認。 */
    OTHER_VIEW,
    /** ホッパー等の自動搬出入でowner限定内容が読み取られない。 */
    HOPPER,
    /** 他人が破壊してもowner限定内容が破壊者へ渡らない。 */
    BREAK,
    /** 所有者の死亡でowner限定データが失われず他人へも漏れない。 */
    DEATH,
    /** dimension移動を跨いでもowner限定関係が維持される。 */
    DIMENSION,
    /** server再起動でowner情報と内容が保持される。 */
    RESTART,
    /** copyOnDeathする個人attachmentが他人へ複写されない。 */
    COPY_ON_DEATH
}
