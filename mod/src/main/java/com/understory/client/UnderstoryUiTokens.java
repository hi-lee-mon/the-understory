package com.understory.client;

import net.minecraft.ChatFormatting;

/**
 * HG-0109c：docs/18 §1 のUIデザイントークン中央集約。色のhex直書きを画面クラスへ散在させない。
 * 正典の確定値（18-U1-Q3 承認済み）のみをここへ置く——見た目の変更は正典変更でありこのクラスで行わない。
 * フォントidは com.understory.font.UnderstoryFonts が正（こちらは色・形・動き）。
 */
public final class UnderstoryUiTokens {
    // 基調トークン（docs/18 §1.1.1——器の骨格・全UI共通）
    /** 墨——本文・罫線・枠線・確定した記述。 */
    public static final int UI_INK = 0xFF2B2E33;
    /** 月白——頁の地・主面・ハイライト背景。 */
    public static final int UI_PAPER = 0xFFE6E1D3;
    /** 灰青——背景地・器の外縁・暗い下地。 */
    public static final int UI_GROUND = 0xFF3E4A52;
    /** 古金——見出し・装飾線・綴じ糸・重要項目の強調枠。 */
    public static final int UI_GILT = 0xFF8F7B4F;

    // アクセントトークン（docs/18 §1.1.2——予約色。使い途を限定し泛用選択色等へ使わない）
    /** 拾得の朱——拾える物の標識・拾得系動作の選択表示に限定。 */
    public static final int UI_VERMILION = 0xFFB5442C;
    /** 灯りの琥珀——読める物を兼ねる拾得物・灯火のUI反映に限定。 */
    public static final int UI_AMBER = 0xFFB98A44;

    // かすれ階調（docs/18 §1.1.3）
    /** かすれ——封印済み・まだ読めない頁の表示（頁上では墨の灰化 #6A6E70 相当）。 */
    public static final int UI_FADED = 0xFF6A6E70;
    /** 余白——まだ綴じられていない頁・欠頁の余白。 */
    public static final int UI_BLANK = 0xFFEFE9DC;

    // 幕・結末演出の重なり色——結末綴じの幕・palette重なりで使う実装色。
    // 正典は幕の時間規格（docs/18 §1.3）までで色は未確定——章schemaのpaletteキー（amber/moonlight）へ対応する重なり色としてここへ集約する。
    /** 幕布——両端から閉じる厚い幕の生地色（黒へ逃がさない暗青）。 */
    public static final int CURTAIN_FABRIC = 0xFF111923;
    /** 幕の重なり（全面一度だけ敷く暗転の黒）。 */
    public static final int BLACKOUT_VEIL = 0xF0000000;
    /** 結末palette「amber」の重なり色。 */
    public static final int ENDING_OVERLAY_AMBER = 0x40B46A32;
    /** 結末palette「moonlight」の重なり色。 */
    public static final int ENDING_OVERLAY_MOONLIGHT = 0x405F7FA8;
    /** 結末palette既定の重なり色。 */
    public static final int ENDING_OVERLAY_DEFAULT = 0x405A636B;

    // 派生装飾色——正典トークンから画面が引く装飾値。トークンでないが散在を防ぐためここへ集約する。
    /** 紙の陰——非hover時のボタン面（ui_paperを一段沈めた装飾値）。 */
    public static final int UI_PAPER_SHADOWED = 0xFFD8D0BA;
    /** 空き孔——欠片スロットの空き（綴じ糸の抜けた状態の装飾値）。 */
    public static final int UI_EMPTY_SOCKET = 0xFFACA694;
    /** 綴じ穴の陰——綴じ目の孔の暗色（古金の陰として使う装飾値）。 */
    public static final int UI_BINDING_HOLE = 0xAA6B5A38;

    private UnderstoryUiTokens() {
    }

    /** 色のRGBを保ったままアルファだけ変える（0x00〜0xFF）。下地への滲み・枠の透過に使う。 */
    public static int withAlpha(int argb, int alpha) {
        return (alpha << 24) | (argb & 0x00FFFFFF);
    }

    // モーションプリミティブ（docs/18 §1.3.1——確定値。ミリ秒）
    /** かすれて現れる——0.45s ease-out。 */
    public static final int MOTION_FADE_IN_MS = 450;
    /** 欠片が綴じられる——0.9s。 */
    public static final int MOTION_BIND_MS = 900;
    /** 頁めくり——0.30s/頁。 */
    public static final int MOTION_PAGE_TURN_MS = 300;
    /** 連続めくり最短——0.18s/頁。 */
    public static final int MOTION_PAGE_TURN_MIN_MS = 180;
    /** 巻き戻る——0.25s。 */
    public static final int MOTION_REWIND_MS = 250;
    /** 沈む——0.4s・下方4px。 */
    public static final int MOTION_SINK_MS = 400;
    public static final int MOTION_SINK_PX = 4;

    // ツールチップの書式（OriginTooltipHandler用）——バニラtooltipはChatFormatting近似でしか出せないため、
    // 意味ごとの選択をここへ集約する。正典のhexが直接使えないバニラ制約の矛先を1箇所へ閉じ込める。
    /** 自分の由来表示——AQUA近似（照準ヒントの慣例に倣う既存選択）。 */
    public static final ChatFormatting[] TOOLTIP_ORIGIN_OWN = {ChatFormatting.AQUA};
    /** 他人の由来表示——YELLOW近似。 */
    public static final ChatFormatting[] TOOLTIP_ORIGIN_OTHER = {ChatFormatting.YELLOW};
    /** かすれ仮表現——GRAY+ITALIC（まだ読めない項）。 */
    public static final ChatFormatting[] TOOLTIP_FADED = {ChatFormatting.GRAY, ChatFormatting.ITALIC};
    /** 没腐の滲み——DARK_GRAY+ITALIC。 */
    public static final ChatFormatting[] TOOLTIP_MOLDER = {ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC};
    /** 帰還文——GOLD（琥珀のバニラ近似）。 */
    public static final ChatFormatting TOOLTIP_RETURN = ChatFormatting.GOLD;
}
