package com.understory.village;

import com.understory.attachment.UnderstoryAttachments;
import com.understory.encounter.MoonWolfData;
import com.understory.encounter.MoonWolfService;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * TX-VIL-SER系の住人対話——役割ごとの行プールと物語反応の解禁条件の正本。
 * 正典は発火条件を行ごとに明記しないため、解禁の写像はここに閉じ込める:
 * 日常系は常時ローテーション、物語反応は進行状態で解禁されプールへ合流する。
 * 正典本文は改変せず引用する——語りlint（check_canon_traceability.py）が行単位で突合する。
 */
public final class VillagerDialogueService {
    private VillagerDialogueService() {
    }

    /** 物語反応行の解禁条件。 */
    public enum Gate {
        /** 月狼救出後——村へ人が戻り始めたことへの反応。 */
        RESCUED,
        /** 拾得の登録経験あり——あんたの物が流れ着く感触を拾い子が持つ条件。 */
        REGISTERED_SALVAGE,
        /** そのプレイヤーの捨て場生成済み——残ったものの往路を番人が個人経験として語れる条件。 */
        DISCARD_SITE_GENERATED
    }

    private record GatedLine(String line, Gate gate) {
    }

    private record SpeakerLines(
            String speaker,
            String firstLine,
            List<String> rotation,
            List<GatedLine> gated,
            boolean eventReactions) {
        private SpeakerLines(String speaker, String firstLine, List<String> rotation, List<GatedLine> gated) {
            this(speaker, firstLine, rotation, gated, true);
        }
    }

    private static final Map<String, SpeakerLines> TABLES = Map.of(
            "village_elder", new SpeakerLines(
                    "拾い人の翁",
                    // TX-VIL-SER01・日常——村の原点を語る核。初回の挨拶として残す。
                    "ここは、捨てられた者が拾った村だよ。あんたも、その一人さ。",
                    List.of(
                            // TX-VIL-SER01・日常
                            "家が増えるたび、集まる者が増える。——いい村だろう。",
                            // TX-VIL-SER01・伏線口漏らし——外のことを知らない村の長。
                            "村のことなら何でも聞いてくれ。外のことは、おれもよく知らない。"),
                    List.of(
                            // TX-VIL-SER01・物語反応——連れてきた人が増えるたび。
                            new GatedLine("あんたが連れてきた人が増えるたび、灯りがひとつ増えるんだよ。", Gate.RESCUED))),
            "scrap_child", new SpeakerLines(
                    "拾い子",
                    // TX-VIL-SER02・日常——確定口癖を改変せず引用。
                    "これ、あんたの世界から流れてきたやつだよ！",
                    List.of(
                            // TX-VIL-SER02・日常
                            "棚の物、全部ひとつずつ由来があるんだからね。",
                            // TX-VIL-SER02・関係——月見翁の口癖への言及。
                            "おじいさん、また畑で『もうすぐ』って言ってる。"),
                    List.of(
                            // TX-VIL-SER02・物語反応——あんたの捨てた物は届くか。
                            new GatedLine("あんたの捨てた物、うちの店にも届くかなあ。", Gate.REGISTERED_SALVAGE))),
            LighthouseKeeperService.ROLE, new SpeakerLines(
                    "灯台守",
                    // TX-02-SER02は共有の初回開放セレモニーで出す。個別右クリック初回へ複写しない。
                    null,
                    List.of(
                            // TX-VIL-SER04・日常
                            "届けるのが役目です。——あんたの手紙は、読みますよ。",
                            // TX-VIL-SER04・日常
                            "宛名のあるものは届けます。宛名のないものも……届けたかった。",
                            // TX-VIL-SER04・伏線
                            "自分の手紙は、一度しか書いていません。……届きませんでした。"),
                    List.of(),
                    false),
            "moon_viewing_elder", new SpeakerLines(
                    "月見翁",
                    // 救出前の応答はMoonForestContentService側の書き置き行——ここでは救出後のみを扱う。
                    null,
                    List.of(
                            // TX-VIL-SER03・日常——口癖の転位。実が実る状況で初めて「真」になる。
                            "もうすぐですよ。——今度は、ほんとうにもうすぐですよ。",
                            // TX-VIL-SER03・日常
                            "この実は、あんたが届けてくれた種でできました。"),
                    List.of(
                            // TX-VIL-SER03・物語反応——救出された者だから言える転位。
                            new GatedLine("待つのは得意でねえ。……ああ、得意です。", Gate.RESCUED))),
            "nameless_resident", new SpeakerLines(
                    "名を持たない住人",
                    // TX-VIL-SER09・日常——個人名を持たないことを最初に示す役割の言葉。
                    "物を置く仕事をしています。……名は、まだないです。",
                    List.of(
                            // TX-VIL-SER09・日常——2行だけの平坦な語り。初回行もローテーションへ残す。
                            "物を置く仕事をしています。……名は、まだないです。",
                            "この棚は、わたしが並べています。"),
                    List.of(),
                    // 名付け前は役割の言葉だけ——SER10の定型リアクションへは混ぜない。
                    false),
            EdgeResidentVisitService.ROLE, new SpeakerLines(
                    "縁の民",
                    // TX-VIL-SER08・日常——縁の地と現実側の接続を最初に示す向き合わせ行。
                    "縁の地は、あんたの世界の側にある場所だよ。",
                    List.of(
                            // TX-VIL-SER08・日常——2行だけの訪問客語り。初回行も日常ローテーションへ残す。
                            "縁の地は、あんたの世界の側にある場所だよ。",
                            "うちの捨て場も、ここと同じ匂いがするね。"),
                    List.of()),
            EdgeDumpKeeperService.ROLE, new SpeakerLines(
                    "捨て場の番人",
                    // TX-VIL-SER12・日常——現実側の縁の地と往復の安心感を最初に示す確定口癖。
                    "あんたの世界の捨て場を守ってるよ。——うちも、守ってもらったからね。",
                    List.of(
                            // TX-VIL-SER12・日常——2行だけの最小台詞量。初回行も日常ローテーションへ残す。
                            "あんたの世界の捨て場を守ってるよ。——うちも、守ってもらったからね。",
                            "こっち側の捨て場は、お婆さんが見てる。安心してお行き。"),
                    List.of(
                            // TX-VIL-SER12・物語反応——本人の捨て場ができた後に、戻る秩序を確かめる。
                            new GatedLine("捨て場に残ったものは、いつか持ち主のところへ戻るんだよ。", Gate.DISCARD_SITE_GENERATED)),
                    // 現実側で独立して出る番人を、村の投棄イベント定型反応へは混ぜない。
                    false));

    /** 初回の挨拶——行を持たない役割（救出後のみの月見翁等）では empty。 */
    public static Optional<String> firstLine(String role) {
        SpeakerLines table = TABLES.get(role);
        if (table == null || table.firstLine() == null) {
            return Optional.empty();
        }
        return Optional.of(table.speaker() + "「" + table.firstLine() + "」");
    }

    /** 村イベント等で発話者名だけ必要な系のための表示名。 */
    public static Optional<String> speakerName(String role) {
        SpeakerLines table = TABLES.get(role);
        return table == null ? Optional.empty() : Optional.of(table.speaker());
    }

    /** 投棄イベント等の定型反応をこの役割へ割り当ててよいか。 */
    public static boolean speaksEventReactions(String role) {
        SpeakerLines table = TABLES.get(role);
        return table != null && table.eventReactions();
    }

    /** ローテーションの1行——解禁された物語反応を常時構成員へ合流させたプールから選ぶ。 */
    public static Optional<String> rotationLine(String role, ServerPlayer player, RandomSource random) {
        SpeakerLines table = TABLES.get(role);
        if (table == null) {
            return Optional.empty();
        }
        List<String> pool = new ArrayList<>(table.rotation());
        for (GatedLine gated : table.gated()) {
            if (unlocked(gated.gate(), player)) {
                pool.add(gated.line());
            }
        }
        if (pool.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(table.speaker() + "「" + pool.get(random.nextInt(pool.size())) + "」");
    }

    /** 検証用——解禁状態だけを独立に見る。 */
    public static boolean unlocked(Gate gate, ServerPlayer player) {
        return switch (gate) {
            case RESCUED -> player.getServer() != null
                    && MoonWolfService.data(player.getServer()).state() == MoonWolfData.CombatState.COMPLETED;
            case REGISTERED_SALVAGE -> !player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get())
                    .registeredSalvageKeys().isEmpty();
            case DISCARD_SITE_GENERATED -> player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get())
                    .discardSiteGenerated();
        };
    }
}
