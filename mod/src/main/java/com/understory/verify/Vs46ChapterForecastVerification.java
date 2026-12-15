package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerChapterStates;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.chapter.ChapterForecastService;
import com.understory.chapter.ChapterProgressData;
import com.understory.content.UnderstoryContentManager;
import com.understory.village.VillageBookService;
import com.understory.village.VillageReportData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * VS-46 自動検証——章forecast・村書物/村報/予告頁のデータ消費（HG-0108e）の受入れ条件。
 * 実行：-Dunderstory.vs46verify=true
 *
 * 検証lore（lore_pages_test/test/vs46）が章02へ2件・章03へ1件ある前提：
 * - 未取得なら章02（欠片2）が最大淀み
 * - 港2件を取得すると章03（欠片1）へ変わる
 * - 全部取得すると同値0でorder昇順の章02へ戻る
 */
public final class Vs46ChapterForecastVerification {
    private static final String CH02 = "chapter02_unread_harbor";
    private static final String CH03 = "chapter03_unheld_square";
    private static final String CH04 = "chapter04_unchosen_mine";
    private static final String CH05 = "chapter05_unsung_tower";
    private static final String HARBOR_A = "understory:test/vs46/harbor_fragment_a";
    private static final String HARBOR_B = "understory:test/vs46/harbor_fragment_b";
    private static final String SQUARE_A = "understory:test/vs46/square_fragment_a";

    private Vs46ChapterForecastVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs46verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        ServerLevel level = server.overworld();
        VerificationChecker check = new VerificationChecker("VS-46", VerificationChecker.Style.LABEL_THEN_STATUS_INFO);

        verifyPureFunctions(check);
        verifyTestLoreLoaded(check);
        verifyPerPlayerForecast(check, server, level);
        verifyCacheInvalidation(check, server, level);
        verifyFallbackAfterFreeOrderCleared(check, server, level);
        verifyCanonTextInBooks(check, server, level);
        verifyReefCenters(check);

        TheUnderstory.LOGGER.info("[VS-46] verification end: pass={} fail={}", check.pass, check.fail);
    }

    private static void verifyPureFunctions(VerificationChecker check) {
        List<ChapterForecastService.CandidateScore> candidates = List.of(
                new ChapterForecastService.CandidateScore("chapter02_unread_harbor", 2, 0, 2),
                new ChapterForecastService.CandidateScore("chapter03_unheld_square", 5, 0, 3),
                new ChapterForecastService.CandidateScore("chapter04_unchosen_mine", 1, 1, 4));
        check.expect("chapter03_unheld_square".equals(ChapterForecastService.chooseTarget(candidates, "fallback")),
                "pure: 合算最大の章が選ばれる");

        List<ChapterForecastService.CandidateScore> tied = List.of(
                new ChapterForecastService.CandidateScore("chapter03_unheld_square", 0, 0, 3),
                new ChapterForecastService.CandidateScore("chapter02_unread_harbor", 0, 0, 2),
                new ChapterForecastService.CandidateScore("chapter04_unchosen_mine", 0, 0, 4));
        check.expect("chapter02_unread_harbor".equals(ChapterForecastService.chooseTarget(tied, "fallback")),
                "pure: 同値ならorder昇順");
        check.expect(!"fallback".equals(ChapterForecastService.chooseTarget(tied, "fallback")),
                "pure: scoreが0でも未完了章は候補に残る");
        check.expect("fallback".equals(ChapterForecastService.chooseTarget(List.of(), "fallback")),
                "pure: 候補が空ならfallbackへ固定");

        check.expect(ChapterForecastService.missingFragmentCount(
                        List.of("understory:a", "understory:b", "understory:c"),
                        Set.of("understory:a", "b")) == 1,
                "pure: 未取得断片数はnamespaced/bare両方の取得表記を解釈する");

        check.expect(ChapterForecastService.countMaterialSources(
                        List.of("understory:moon_fragment", "understory:moon_dew", "understory:unplaced_item"),
                        List.of("understory:moon_fragment", "understory:moon_dew", "minecraft:iron_ingot")) == 2,
                "pure: 素材sourceは配置/loot参照へ現れる章固有itemだけを数える");
        check.expect(ChapterForecastService.countMaterialSources(
                        List.of("understory:moon_fragment"),
                        List.of("minecraft:iron_ingot")) == 0,
                "pure: 章固有でない参照は素材sourceへ入らない");
    }

    private static void verifyTestLoreLoaded(VerificationChecker check) {
        boolean harborA = UnderstoryContentManager.lorePages().containsKey(ResourceLocation.parse(HARBOR_A));
        boolean squareA = UnderstoryContentManager.lorePages().containsKey(ResourceLocation.parse(SQUARE_A));
        check.expect(harborA && squareA,
                "検証loreはvs46 suiteでだけ畳み込まれる");
        var harborLore = UnderstoryContentManager.lorePages().get(ResourceLocation.parse(HARBOR_A));
        check.expect(harborLore != null && CH02.equals(harborLore.contentOwner()),
                "検証loreは模擬対象の章をownerに持つ");
    }

    private static void verifyPerPlayerForecast(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        ServerPlayer playerA = VerificationPlayers.realPlayer(level, UUID.fromString("5f65f6bd-0000-4a00-a000-000000000461"), "ForecastA");
        ServerPlayer playerB = VerificationPlayers.realPlayer(level, UUID.fromString("5f65f6bd-0000-4a00-a000-000000000462"), "ForecastB");
        ServerPlayer playerC = VerificationPlayers.realPlayer(level, UUID.fromString("5f65f6bd-0000-4a00-a000-000000000463"), "ForecastC");

        grantLore(playerB, HARBOR_A, HARBOR_B);
        grantLore(playerC, HARBOR_A, HARBOR_B, SQUARE_A);

        String targetA = ChapterForecastService.forecastTarget(playerA);
        String targetB = ChapterForecastService.forecastTarget(playerB);
        String targetC = ChapterForecastService.forecastTarget(playerC);
        check.expect(CH02.equals(targetA),
                "未取得なら欠片の多い章02が対象（現行どおり港が出るが港固定ではない）");
        check.expect(CH03.equals(targetB),
                "港の断片を取り切ったplayer Bは欠片の残る章03へ変わる");
        check.expect(CH02.equals(targetC),
                "全部取得したplayer Cは同値0でorder昇順の章02へ戻る");
        check.expect(!targetA.equals(targetB),
                "取得断片が違うplayer A/Bでforecast結果が個別に分かれる");
    }

    private static void verifyCacheInvalidation(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        ServerPlayer player = VerificationPlayers.realPlayer(level, UUID.fromString("5f65f6bd-0000-4a00-a000-000000000464"), "ForecastCache");
        String first = ChapterForecastService.forecastTarget(player);
        PlayerChapterStates states = PlayerChapterStates.get(player);
        check.expect(CH02.equals(first) && CH02.equals(states.forecastTarget()) && !states.forecastFingerprint().isEmpty(),
                "forecast結果はfingerprintつきで個別層へcacheされる");
        String cached = ChapterForecastService.forecastTarget(player);
        check.expect(CH02.equals(cached),
                "入力が変わらなければcacheどおりの結果を返す");
        grantLore(player, HARBOR_A, HARBOR_B);
        String recomputed = ChapterForecastService.forecastTarget(player);
        check.expect(CH03.equals(recomputed),
                "断片取得でcacheが古いまま残らず再計算される");
        PlayerChapterStates updated = PlayerChapterStates.get(player);
        check.expect(CH03.equals(updated.forecastTarget())
                        && !updated.forecastFingerprint().equals(states.forecastFingerprint()),
                "再計算後のcacheは新しいfingerprintへ更新される");
    }

    private static void verifyFallbackAfterFreeOrderCleared(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        ServerPlayer player = VerificationPlayers.realPlayer(level, UUID.fromString("5f65f6bd-0000-4a00-a000-000000000465"), "ForecastFallback");
        ChapterProgressData progress = ChapterProgressData.get(server);
        bindChapterForTest(progress, CH02, player);
        bindChapterForTest(progress, CH03, player);
        bindChapterForTest(progress, CH04, player);
        String target = ChapterForecastService.computeTargetUncached(player);
        check.expect(CH05.equals(target),
                "02〜04をすべて綴じると05へ固定される");
        unbindChapterForTest(progress, CH02);
        unbindChapterForTest(progress, CH03);
        unbindChapterForTest(progress, CH04);
    }

    private static void verifyCanonTextInBooks(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        ServerPlayer binder = VerificationPlayers.realPlayer(level, UUID.fromString("5f65f6bd-0000-4a00-a000-000000000466"), "ForecastBinder");
        ChapterProgressData progress = ChapterProgressData.get(server);
        ChapterProgressData.ChapterRecord record = progress.chapter(ChapterProgressData.CHAPTER01_CANONICAL);
        record.binderUuid = binder.getUUID().toString();
        record.binderName = "ForecastBinder";
        record.ending = ChapterProgressData.ENDING_FULL_MOON;
        record.worldEffectsApplied = true;
        progress.markDirty();

        VillageReportData.get(server).issue("rescuer_arrival", ChapterProgressData.CHAPTER01_CANONICAL, "rescuer_arrived",
                "むらだより 第1号", "月の林のおじいさんが村に来てくれました——畑を開きます", List.of(), server.getTickCount());

        List<String> guide = VillageBookService.fallbackGuidebookPages(binder);
        check.expect(guide.stream().anyMatch(page -> page.contains("あんたは月を満ちさせた。")),
                "結末記録の主行は正典どおり（句点つき）");
        check.expect(guide.stream().anyMatch(page -> page.contains("満月の夜、大実の木の実は摘まれた。止まっていた月は、また満ち欠けを始めた。")),
                "結末記録の本文は選択肢schemaのcanonical text");
        check.expect(guide.stream().anyMatch(page -> page.contains("選ばれなかった結末「新月を受け入れる」も、この頁の端に残る。")),
                "結末記録の残響行が載る");
        check.expect(guide.stream().anyMatch(page -> page.contains("むらだより 第1号"))
                        && guide.stream().anyMatch(page -> page.contains("月の林のおじいさんが村に来てくれました——畑を開きます")),
                "村報第1号は正典の紙名・号・見出しで載る");
        check.expect(guide.stream().anyMatch(page -> page.contains("村にまた、新しい話が届きました。"))
                        && guide.stream().anyMatch(page -> page.contains("次号も、また届くはず。")),
                "村報の定型導入・定型結びはframe/templateから組み立てる");

        // 予告頁の再読：交付時に写した文言がそのまま再掲される
        PlayerChapterStates.update(binder, states -> states.updateChapter(ChapterProgressData.CHAPTER01_CANONICAL,
                chapter -> chapter.withPreviewWritten(CH02, "あっちの方角、紙と潮の匂いがするよ\n\n「届けるのが役目です」")));
        List<String> guideWithPreview = VillageBookService.fallbackGuidebookPages(binder);
        check.expect(guideWithPreview.stream().anyMatch(page -> page.contains("あっちの方角、紙と潮の匂いがするよ")),
                "予告頁は交付時の写しで再読できる");

        record.binderUuid = "";
        record.binderName = "";
        record.ending = "";
        record.worldEffectsApplied = false;
        progress.markDirty();
    }

    private static void verifyReefCenters(VerificationChecker check) {
        boolean all = true;
        for (String reef : new String[]{"unread_harbor", "unheld_square", "unchosen_mine"}) {
            var layout = UnderstoryContentManager.reefLayouts().get(
                    ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, reef));
            if (layout == null || (layout.center().x() == 0 && layout.center().z() == 0)) {
                all = false;
            }
        }
        check.expect(all, "予告対象の環礁layout中心は方角cue計算へ使える");

        var preview02 = previewLine("chapter02_unread_harbor");
        var preview03 = previewLine("chapter03_unheld_square");
        var preview04 = previewLine("chapter04_unchosen_mine");
        check.expect("あっちの方角、紙と潮の匂いがするよ".equals(preview02),
                "予告頁02の語り行はdocs/52どおり");
        check.expect("あっちの方角、にぎやかな気配がするよ".equals(preview03),
                "予告頁03の語り行はdocs/52どおり");
        check.expect("あっちの方角、なんか響いてるよ。……鉄っぽい音がするんだ。遠くから、ずっと".equals(preview04),
                "予告頁04の語り行はdocs/52どおり");
    }

    private static String previewLine(String chapterId) {
        var definition = UnderstoryContentManager.previewPages().get(
                ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, chapterId));
        return definition == null ? "" : definition.narratorLine();
    }

    private static void grantLore(ServerPlayer player, String... loreIds) {
        PlayerDiscards discards = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        for (String loreId : loreIds) {
            discards = discards.withAcquiredLore(loreId);
        }
        player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), discards);
    }

    private static void bindChapterForTest(ChapterProgressData progress, String chapterId, ServerPlayer binder) {
        ChapterProgressData.ChapterRecord record = progress.chapter(chapterId);
        record.binderUuid = binder.getUUID().toString();
        record.binderName = binder.getGameProfile().getName();
        record.ending = "test_ending";
        progress.markDirty();
    }

    private static void unbindChapterForTest(ChapterProgressData progress, String chapterId) {
        ChapterProgressData.ChapterRecord record = progress.chapter(chapterId);
        record.binderUuid = "";
        record.binderName = "";
        record.ending = "";
        progress.markDirty();
    }
}
