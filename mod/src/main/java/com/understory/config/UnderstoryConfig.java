package com.understory.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * docs/63 §2 正本表の実装——アクセシビリティ・コンフィグ層。
 *
 * <p>CLIENT（understory-client.toml）10項目＝表示・演出・個人補助で同期なし。
 * SERVER（understory-server.toml）5項目＝ワールド機構値でサーバー→クライアント同期。
 * COMMONは置かない（G-AC-08——同期しないCOMMONは片側ずれの温床）。</p>
 *
 * <p>各画面・serviceはこのクラスのaccessor経由でのみ読む。直接configファイルやspec値へ触れない。</p>
 *
 * <p>合格条件（docs/63 §1.3）：既定値（全OFF/標準）で全プレイヤーが情報面で不利にならない。
 * コンフィグは上乗せであり、多重化を削らない。</p>
 */
public final class UnderstoryConfig {
    private UnderstoryConfig() {
    }

    // ---- enums（範囲はdocs/63 §2正本表どおり） ----

    /** #1 字幕の表示名・粒度。meaningful_only＝19 §3.6台帳登録名のみ。 */
    public enum SubtitleNameScope implements net.minecraft.util.StringRepresentable {
        MEANINGFUL_ONLY, ALL, OFF;
        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** #2 字幕・テキストのサイズ。倍率は63-U1-Q3承認値。 */
    public enum SubtitleScale implements net.minecraft.util.StringRepresentable {
        SMALL(0.75f), STANDARD(1.0f), LARGE(1.5f), EXTRA_LARGE(2.0f);
        public final float factor;
        SubtitleScale(float factor) { this.factor = factor; }
        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** #3 点滅・ノイズ演出の抑制。 */
    public enum FlashSuppress implements net.minecraft.util.StringRepresentable { STANDARD, REDUCED ;
        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** #5a 読み合い支援（応答窓——CLIENT個人側）。ONで×1.5（63-U1-Q2承認）。 */
    public enum ResponseWindow implements net.minecraft.util.StringRepresentable { OFF, ON ;
        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** #6 聴覚補助の強度。 */
    public enum HearingAssist implements net.minecraft.util.StringRepresentable { STANDARD, ENHANCED ;
        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** #7 配信モード／演出抑制。shortened＝暗転のみ短縮（係数0.6、57-U2-Q10承認）。 */
    public enum EffectCompression implements net.minecraft.util.StringRepresentable { NORMAL, SHORTENED ;
        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** #10 テキスト速度。倍率＝τ倍率（63-U1-Q1承認——slow ×1.5 / standard ×1.0 / fast ×0.7）。 */
    public enum ReadingPace implements net.minecraft.util.StringRepresentable {
        SLOW(1.5f), STANDARD(1.0f), FAST(0.7f);
        public final float factor;
        ReadingPace(float factor) { this.factor = factor; }
        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** S-5 迷子補助感度。enhanced＝最終段閾値を270s→180sへ早める（63-U2-Q1承認）。 */
    public enum LostAssistLevel implements net.minecraft.util.StringRepresentable { STANDARD, ENHANCED ;
        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    // ---- CLIENT spec（understory-client.toml——同期なし・自分の画面のみ） ----

    private static final ModConfigSpec.EnumValue<SubtitleNameScope> SUBTITLE_NAME_SCOPE;
    private static final ModConfigSpec.EnumValue<SubtitleScale> SUBTITLE_SCALE;
    private static final ModConfigSpec.EnumValue<FlashSuppress> FLASH_SUPPRESS;
    private static final ModConfigSpec.BooleanValue CONTRAST_BOOST;
    private static final ModConfigSpec.EnumValue<ResponseWindow> RESPONSE_WINDOW;
    private static final ModConfigSpec.EnumValue<HearingAssist> HEARING_ASSIST;
    private static final ModConfigSpec.EnumValue<EffectCompression> EFFECT_COMPRESSION;
    private static final ModConfigSpec.BooleanValue MOLDER_STAGE_NAMES;
    private static final ModConfigSpec.BooleanValue ORIGIN_ALWAYS;
    private static final ModConfigSpec.EnumValue<ReadingPace> READING_PACE;
    private static final ModConfigSpec.DoubleValue DUCKING_AMOUNT_DB;
    private static final ModConfigSpec.IntValue DUCKING_RELEASE_MS;
    public static final ModConfigSpec CLIENT_SPEC;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("subtitles");
        SUBTITLE_NAME_SCOPE = b.comment("字幕の表示名・粒度（docs/63 #1）。meaningful_only=意味を持つSEに限定 / all / off。バニラ字幕OFFは上書きしない")
                .defineEnum("name_scope", SubtitleNameScope.MEANINGFUL_ONLY);
        b.pop();
        b.push("effects");
        FLASH_SUPPRESS = b.comment("点滅・ノイズ演出の抑制（docs/63 #3）。reduced=明滅は一拍限定・連続閃光除去・粒子密度低減")
                .defineEnum("flash_suppress", FlashSuppress.STANDARD);
        CONTRAST_BOOST = b.comment("色彩・コントラスト強化（docs/63 #4）").define("contrast_boost", false);
        HEARING_ASSIST = b.comment("聴覚補助の強度（docs/63 #6）").defineEnum("hearing_assist", HearingAssist.STANDARD);
        b.pop();
        b.push("assist");
        RESPONSE_WINDOW = b.comment("読み合い支援——応答窓をx1.5へ拡大（docs/63 #5a・63-U1-Q2承認）。入力受付のみで世界時間は変えない")
                .defineEnum("response_window", ResponseWindow.OFF);
        b.pop();
        b.push("stream");
        EFFECT_COMPRESSION = b.comment("配信モード——shortenedは暗転のみ短縮x0.6（docs/63 #7・57-U2-Q10承認）。多重化は削らない")
                .defineEnum("effect_compression", EffectCompression.NORMAL);
        b.pop();
        b.push("hud");
        MOLDER_STAGE_NAMES = b.comment("個人没腐度の段階名表示（docs/63 #8）。段階名のみで数値は出さない")
                .define("molder_stage_names", false);
        ORIGIN_ALWAYS = b.comment("由来表示の常時化（docs/63 #9）。off=ホバー/接近時 / on=全由来物に常時表示")
                .define("origin_always", false);
        b.pop();
        b.push("text");
        SUBTITLE_SCALE = b.comment("字幕・テキストのサイズ（docs/63 #2）。small 0.75x / standard 1.0x / large 1.5x / extra_large 2.0x")
                .defineEnum("subtitle_scale", SubtitleScale.STANDARD);
        READING_PACE = b.comment("テキスト速度——tau倍率（docs/63 #10・63-U1-Q1承認。slow x1.5 / standard x1.0 / fast x0.7。式そのものは変えない）")
                .defineEnum("reading_pace", ReadingPace.STANDARD);
        b.pop();
        b.push("audio");
        DUCKING_AMOUNT_DB = b.comment("ducking量dB（docs/80 §13・docs/63暫定値-8dB）。重要音の受理時に音楽バスだけを絞る量")
                .defineInRange("ducking_amount_db", -8.0, -24.0, 0.0);
        DUCKING_RELEASE_MS = b.comment("duckingのrelease ms（docs/80 §13・docs/63暫定値1500ms）。床から1.0へ戻る時間")
                .defineInRange("ducking_release_ms", 1500, 100, 6000);
        b.pop();
        CLIENT_SPEC = b.build();
    }

    // ---- SERVER spec（understory-server.toml——サーバー→クライアント同期・ワールド別serverconfig上書き可） ----

    private static final ModConfigSpec.DoubleValue TELEGRAPH_SCALE;
    private static final ModConfigSpec.DoubleValue BOSS_HP_SCALE;
    private static final ModConfigSpec.DoubleValue BOSS_DAMAGE_SCALE;
    private static final ModConfigSpec.DoubleValue MOLDER_PERSONAL_RATE;
    private static final ModConfigSpec.EnumValue<LostAssistLevel> LOST_ASSIST_LEVEL;
    public static final ModConfigSpec SERVER_SPEC;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("assist");
        TELEGRAPH_SCALE = b.comment("テレグラフ予告時間の延長係数（docs/63 S-1・63-U1-Q4承認）。全員に同じ世界時間を保つためSERVER側")
                .defineInRange("telegraph_scale", 1.0, 1.0, 1.5);
        b.pop();
        b.push("difficulty");
        BOSS_HP_SCALE = b.comment("ボスHP係数（docs/63 S-2・63-U2-Q3承認）")
                .defineInRange("boss_hp_scale", 1.0, 0.5, 1.5);
        BOSS_DAMAGE_SCALE = b.comment("ボス与ダメージ係数（docs/63 S-3・63-U2-Q3承認）")
                .defineInRange("boss_damage_scale", 1.0, 0.5, 1.5);
        b.pop();
        b.push("molder");
        MOLDER_PERSONAL_RATE = b.comment("個人没腐度の上昇率係数（docs/63 S-4・63-U2-Q3承認）")
                .defineInRange("personal_rate", 1.0, 0.5, 2.0);
        b.pop();
        b.push("navigation");
        LOST_ASSIST_LEVEL = b.comment("迷子補助感度（docs/63 S-5・63-U2-Q1承認）。enhanced=最終段閾値を270sから180sへ早める")
                .defineEnum("lost_assist_level", LostAssistLevel.STANDARD);
        b.pop();
        SERVER_SPEC = b.build();
    }

    // ---- accessor API（consumerはここだけを読む） ----

    private static boolean usable(ModConfigSpec spec) {
        return spec != null && spec.isLoaded();
    }

    /** #1 字幕粒度。config未load時は正本既定meaningful_onlyへ倒す（既定で不利にならない）。 */
    public static SubtitleNameScope subtitleNameScope() {
        return usable(CLIENT_SPEC) ? SUBTITLE_NAME_SCOPE.get() : SubtitleNameScope.MEANINGFUL_ONLY;
    }

    /** #2 字幕サイズ倍率。 */
    public static float subtitleScaleFactor() {
        return (usable(CLIENT_SPEC) ? SUBTITLE_SCALE.get() : SubtitleScale.STANDARD).factor;
    }

    /** ducking量dB（docs/80 §13）。config未load時は暫定値-8dBへ倒す。 */
    public static double duckingAmountDb() {
        return usable(CLIENT_SPEC) ? DUCKING_AMOUNT_DB.get() : -8.0;
    }

    /** duckingのrelease ms。 */
    public static long duckingReleaseMs() {
        return usable(CLIENT_SPEC) ? DUCKING_RELEASE_MS.get() : 1500L;
    }

    /** #3 点滅抑制がreducedか。 */
    public static boolean flashSuppressReduced() {
        return usable(CLIENT_SPEC) && FLASH_SUPPRESS.get() == FlashSuppress.REDUCED;
    }

    /** #4 コントラスト強化がonか。 */
    public static boolean contrastBoost() {
        return usable(CLIENT_SPEC) && CONTRAST_BOOST.get();
    }

    /** #5a 応答窓の拡大係数（off=1.0 / on=1.5——63-U1-Q2承認）。 */
    public static float responseWindowFactor() {
        return usable(CLIENT_SPEC) && RESPONSE_WINDOW.get() == ResponseWindow.ON ? 1.5f : 1.0f;
    }

    /** #6 聴覚補助がenhancedか。 */
    public static boolean hearingAssistEnhanced() {
        return usable(CLIENT_SPEC) && HEARING_ASSIST.get() == HearingAssist.ENHANCED;
    }

    /** #7 暗転の短縮係数（normal=1.0 / shortened=0.6——57-U2-Q10承認。暗転だけに効かせ多重化は削らない）。 */
    public static float blackoutCompressionFactor() {
        return usable(CLIENT_SPEC) && EFFECT_COMPRESSION.get() == EffectCompression.SHORTENED ? 0.6f : 1.0f;
    }

    /** #8 没腐度段階名の表示がonか。 */
    public static boolean molderStageNames() {
        return usable(CLIENT_SPEC) && MOLDER_STAGE_NAMES.get();
    }

    /** #9 由来表示の常時化がonか。 */
    public static boolean originAlways() {
        return usable(CLIENT_SPEC) && ORIGIN_ALWAYS.get();
    }

    /** #10 テキスト速度のtau倍率。 */
    public static float readingPaceFactor() {
        return (usable(CLIENT_SPEC) ? READING_PACE.get() : ReadingPace.STANDARD).factor;
    }

    /** S-1 テレグラフ予告時間の延長係数（SERVER——世界時間）。 */
    public static double telegraphScale() {
        return usable(SERVER_SPEC) ? TELEGRAPH_SCALE.get() : 1.0;
    }

    /** S-2 ボスHP係数。 */
    public static double bossHpScale() {
        return usable(SERVER_SPEC) ? BOSS_HP_SCALE.get() : 1.0;
    }

    /** S-3 ボス与ダメージ係数。 */
    public static double bossDamageScale() {
        return usable(SERVER_SPEC) ? BOSS_DAMAGE_SCALE.get() : 1.0;
    }

    /** S-4 個人没腐度の上昇率係数。 */
    public static double molderPersonalRate() {
        return usable(SERVER_SPEC) ? MOLDER_PERSONAL_RATE.get() : 1.0;
    }

    /** S-5 迷子最終段の発火閾値（秒——standard 270 / enhanced 180。63-U2-Q1承認）。 */
    public static int lostFinalStageThresholdSeconds() {
        return usable(SERVER_SPEC) && LOST_ASSIST_LEVEL.get() == LostAssistLevel.ENHANCED ? 180 : 270;
    }
}
