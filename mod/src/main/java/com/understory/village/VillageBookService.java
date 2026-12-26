package com.understory.village;

import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ContentDefinitions.LorePageDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.network.OpenBookPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** VS-22：手記・図鑑・掲示板・名付けの台の最小書物UIを組み立てる。 */
public final class VillageBookService {
    public static final ResourceLocation PATCHOULI_BOOK_ID = ResourceLocation.fromNamespaceAndPath("understory", "salvage_guide");

    private VillageBookService() {
    }

    public static void openJournal(ServerPlayer player) {
        com.understory.nomi.NomiService.noteReadingObserved(player);
        PacketDistributor.sendToPlayer(player, new OpenBookPayload(journalPages(player)));
    }

    public static List<String> journalPages(ServerPlayer player) {
        PlayerDiscards discards = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        List<String> pages = new ArrayList<>();
        pages.add("拾い人の手記");
        pages.add("あんたが歩いたことを、おれが頁に綴じる。　——拾い人の手記。読み返すたび、道は伸びる。");
        // 章節はcontent_ownerの横断生成——prologueを序、あとは章のprogression order順。
        // loreを持たない章は節を立てない（まだ物語へ入っていない章を空の節で予告しない）。
        appendOwnerLoreSection(pages, discards, "prologue", "序章節　漂着浜");
        UnderstoryContentManager.chapters().values().stream()
                .sorted(Comparator.comparingInt(chapter -> chapter.progression().order()))
                .forEach(chapter -> appendOwnerLoreSection(pages, discards, chapter.canonicalId(), chapterSectionTitle(chapter)));
        pages.add("あんた宛ての手紙節");
        LorePageDefinition invitation = UnderstoryContentManager.lorePage(ResourceLocation.parse("understory:prologue_invitation"));
        if (invitation != null) {
            pages.add(invitation.pageData().title());
            // TX-00-LET01は正典4頁——招待状の写しは頁をそのまま綴じる（body時代の1行要約ではない）。
            if (!invitation.pageData().pages().isEmpty()) {
                pages.addAll(invitation.pageData().pages());
            } else if (!invitation.pageData().body().isEmpty()) {
                pages.add(invitation.pageData().body());
            }
        } else {
            pages.add("——綴じ目の空き。まだ頁がある。");
        }
        pages.add("結末節");
        pages.add("——綴じ目の空き。まだ頁がある。");
        return limitPages(pages);
    }

    private static final String[] KANJI_NUMERALS = {"", "一", "二", "三", "四", "五", "六"};

    private static String chapterSectionTitle(com.understory.content.ContentDefinitions.ChapterDefinition chapter) {
        int order = chapter.progression().order();
        String numeral = order >= 1 && order < KANJI_NUMERALS.length ? KANJI_NUMERALS[order] : String.valueOf(order);
        String name = chapter.displayName().isEmpty() ? chapter.canonicalId() : chapter.displayName();
        return "第" + numeral + "章節　" + name;
    }

    /** owner 1件分の節を組み立てる。ownerへloreが1件もなければ節自体を立てない。 */
    private static void appendOwnerLoreSection(List<String> output, PlayerDiscards discards, String ownerId, String sectionTitle) {
        // guide系（招待状など）は章節へ入れない——あんた宛ての手紙節など専用の節が担う。
        List<Map.Entry<ResourceLocation, LorePageDefinition>> entries = UnderstoryContentManager.lorePages().entrySet().stream()
                .filter(entry -> ownerId.equals(entry.getValue().contentOwner()))
                .filter(entry -> !"guide".equals(entry.getValue().pageData().pageType()))
                .sorted(Comparator.comparing(entry -> entry.getKey().toString()))
                .toList();
        if (entries.isEmpty()) {
            return;
        }
        output.add(sectionTitle);
        for (Map.Entry<ResourceLocation, LorePageDefinition> entry : entries) {
            String loreId = entry.getKey().toString();
            String bare = entry.getKey().getPath();
            if (!discards.acquiredLoreIds().contains(loreId) && !discards.acquiredLoreIds().contains(bare)) {
                output.add("——綴じ目の空き。まだ頁がある。");
                continue;
            }
            LorePageDefinition page = entry.getValue();
            output.add(page.pageData().title());
            if (!page.pageData().pages().isEmpty()) {
                output.addAll(page.pageData().pages());
            } else if (!page.pageData().body().isEmpty()) {
                output.add(page.pageData().body());
            }
        }
    }

    public static void openGuidebook(ServerPlayer player) {
        openGuidebook(player, false, null);
    }

    /** Y-12：交付時は図鑑の1頁目でなく、綴じられた予告頁そのものを開いて提示する。 */
    public static void openGuidebookAtForecastPage(ServerPlayer player) {
        openGuidebook(player, true, null);
    }

    /**
     * 交付の瞬間に開く版。deliveredLineは今回書き写した予告本文——書物内の頁順は
     * 章entryの格納順であって交付順ではないため「最終頁＝最新」は成り立たない
     * （chapter02結末で古いchapter02予告が最終頁へ来てしまったIssue #606実機検証）。
     * 交付した本文そのものを頁から探して開く。
     */
    public static void openGuidebookAtForecastPage(ServerPlayer player, String deliveredLine) {
        openGuidebook(player, true, deliveredLine);
    }

    private static void openGuidebook(ServerPlayer player, boolean openForecastPage, String deliveredLine) {
        com.understory.nomi.NomiService.noteReadingObserved(player);
        // VS-26骨格：章の結末・村報・予告頁は進行依存の動的頁。Patchouli側の雛形へ
        // 後続で移植するまで、第1章完了後は自前書物器へフォールバックして確実に載せる。
        boolean chapter01Reported = VillageReportData.get(player.server)
                .find(com.understory.chapter.ChapterProgressData.CHAPTER01_CANONICAL, "rescuer_arrived") != null;
        boolean hasRegisteredSalvage = !player.getData(com.understory.attachment.UnderstoryAttachments.PLAYER_DISCARDS.get())
                .registeredSalvageKeys().isEmpty();
        if (ModList.get().isLoaded("patchouli") && !chapter01Reported && !hasRegisteredSalvage) {
            openPatchouliGuidebook(player);
            return;
        }
        List<String> pages = fallbackGuidebookPages(player);
        int initialPage = openForecastPage ? forecastInitialPage(pages, deliveredLine) : 0;
        PacketDistributor.sendToPlayer(player, new OpenBookPayload(pages, initialPage));
        com.understory.measurement.MeasurementGameplayService.recordGuidebookOpened(player);
    }

    /**
     * 交付の瞬間に開く頁の選定。deliveredLine（今回書き写した予告本文）があればその頁を直接開く——
     * 書物内の頁順は章entryの格納順であって交付順ではないため「最終頁＝最新」は成り立たない
     * （chapter02結末で古いchapter02予告が最終頁へ来たIssue #606実機検証）。
     * 見つからない場合は題字の次の本文頁へ退く（題字だけの頁で開くと空に見える——chapter01結末の実機検証）。
     */
    public static int forecastInitialPage(List<String> pages, String deliveredLine) {
        if (deliveredLine != null) {
            int idx = pages.indexOf(deliveredLine);
            if (idx >= 0) {
                return idx;
            }
        }
        for (int i = 0; i < pages.size(); i++) {
            if (pages.get(i).startsWith("予告頁")) {
                return i + 1 < pages.size() ? i + 1 : i;
            }
        }
        return 0;
    }

    /** Patchouli API への参照を分離し、Patchouli 非導入環境でクラス解決されないようにする。 */
    private static void openPatchouliGuidebook(ServerPlayer player) {
        vazkii.patchouli.api.PatchouliAPI.get().openBookGUI(player, PATCHOULI_BOOK_ID);
    }

    /** 村の書物の投棄節。件数は生涯統計、明細は詳細履歴ringの新しい順8件だけを使う。 */
    public static void appendDiscardPages(List<String> pages, PlayerDiscards discards) {
        pages.add("あなたが捨てたもの");
        pages.add("あんたが捨てたもの。捨てた側の記録も、ここにある。");
        pages.add("記録済みの投棄：" + discards.discardEventCount() + "件");
        discards.recentDiscardHistory(8).forEach(record ->
                pages.add("・" + record.itemId() + " ×" + record.count()));
    }

    public static List<String> fallbackGuidebookPages(ServerPlayer player) {
        PlayerDiscards discards = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        List<String> pages = new ArrayList<>();
        pages.add("拾得図鑑");
        // TX-00-REC01（図鑑・第一篇）——ノミの記録開始で自動綴じされる正典の2頁。
        // 動的生成の冒頭へ常に置くことで「記録開始から走る」性質を満たす。
        pages.add("あんたは、この国に流れ着いた。浜で初めて物を拾い、ノミが記し始めた。");
        pages.add("この頁は、あんたの足跡のはじまり。この図鑑は、拾うほど頁が増える——全部は、まだ埋まっていない。");
        pages.add("拾得物項");
        pages.add("あんたが拾ったもの。由来は、物が覚えている。");
        pages.add("記録済みの頁：" + discards.acquiredLoreIds().size() + "項");
        pages.add("登録済みの拾得物：" + discards.registeredSalvageKeys().size() + "件");
        discards.registeredSalvageKeys().stream().sorted().limit(8).forEach(key ->
                pages.add("・" + describeRegisteredSalvageKey(key)));
        discards.acquiredLoreIds().stream().sorted().limit(8).forEach(id -> {
            LorePageDefinition lore = UnderstoryContentManager.lorePage(ResourceLocation.parse(id));
            pages.add("・" + (lore == null ? id : lore.pageData().title()));
        });
        appendDiscardPages(pages, discards);
        pages.add("結末の記録");
        pages.add("選んだ結末と、選ばなかった結末。両方が、ここに残る。");
        com.understory.chapter.ChapterProgressData progress = com.understory.chapter.ChapterProgressData.get(player.server);
        // 完了した全章を対象に、選択肢schemaのcanonical text（主行・本文・残響行）で綴じる。
        int recordedEndings = 0;
        List<com.understory.content.ContentDefinitions.ChapterDefinition> orderedChapters = new ArrayList<>(UnderstoryContentManager.chapters().values());
        orderedChapters.sort(Comparator.comparingInt(chapter -> chapter.progression().order()));
        for (com.understory.content.ContentDefinitions.ChapterDefinition chapter : orderedChapters) {
            com.understory.chapter.ChapterProgressData.ChapterRecord record = progress.chapter(chapter.canonicalId());
            if (!record.isBound() || chapter.ending().isEmpty()) {
                continue;
            }
            com.understory.content.ContentDefinitions.EndingChoiceDefinition choice = null;
            for (com.understory.content.ContentDefinitions.EndingChoiceDefinition candidate : chapter.ending().get().choices()) {
                if (candidate.id().equals(record.ending)) {
                    choice = candidate;
                    break;
                }
            }
            if (choice == null) {
                continue;
            }
            recordedEndings++;
            pages.add(record.binderName + "が綴じた結末：" + choice.label());
            boolean binder = player.getUUID().toString().equals(record.binderUuid);
            if (binder && !choice.recordMainLine().isEmpty()) {
                pages.add(choice.recordMainLine());
            }
            pages.addAll(choice.bodyPages());
            if (!choice.unchosenEcho().isEmpty()) {
                pages.add(choice.unchosenEcho());
            }
            pages.add("見届けた者：" + (record.witnessNames.isEmpty() ? "なし" : String.join("、", record.witnessNames)));
        }
        if (recordedEndings == 0) {
            pages.add("記録済みの結末：0件");
        }
        pages.add("村報（むらだより）");
        pages.add("村のできごと、小さな良いこと。号は掲示板にも貼られる。");
        VillageReportData reports = VillageReportData.get(player.server);
        if (reports.entryCount() > 0) {
            for (VillageReportData.ReportEntry entry : reports.entries()) {
                appendReportPages(pages, entry);
            }
            pages.add("発行済みの号：" + reports.entryCount() + "件");
        } else {
            pages.add("発行済みの号：0件");
        }
        // 予告頁は交付時に個人stateへ写した文言をそのまま再掲する——閉じても再読できる。
        var playerStates = com.understory.attachment.PlayerChapterStates.get(player);
        List<String> previewLines = new ArrayList<>();
        for (var chapterEntry : playerStates.chapters().entrySet()) {
            for (var delivery : chapterEntry.getValue().previewDeliveries().entrySet()) {
                if (delivery.getValue().written() && !delivery.getValue().line().isEmpty()) {
                    previewLines.add(delivery.getValue().line());
                }
            }
        }
        if (!previewLines.isEmpty()) {
            pages.add("予告頁");
            pages.addAll(previewLines);
        }
        return limitPages(pages);
    }

    public static void openBulletinBoard(ServerPlayer player) {
        List<String> pages = new ArrayList<>(List.of(
                "村の掲示板",
                "「雑貨は交換ね。持ってきた物は棚に並べるよ」——拾い子",
                "「共同箱に入れるものは、自分の物だけにしましょう」——拾い人の翁"));
        VillageReportData boardReports = VillageReportData.get(player.server);
        for (VillageReportData.ReportEntry entry : boardReports.entries()) {
            pages.add(entry.title());
            pages.add(entry.headline());
            for (String bodyPage : entry.bodyPages()) {
                pages.add(bodyPage);
            }
        }
        com.understory.nomi.NomiService.noteReadingObserved(player);
        PacketDistributor.sendToPlayer(player, new OpenBookPayload(pages));
    }

    public static void openNamingStand(ServerPlayer player) {
        com.understory.nomi.NomiService.noteReadingObserved(player);
        PacketDistributor.sendToPlayer(player, new OpenBookPayload(List.of(
                "名付けの台",
                "名を選んでやる。——名を持たないものに、名を与える。",
                "　")));
    }

    /**
     * 号の写し（title/headline/body）はledgerが正本。frameは定型器なのでtemplateから組み立てる——
     * frameが将来変わるときは号ではなくtemplate側の改訂として扱う。
     */
    private static void appendReportPages(List<String> pages, VillageReportData.ReportEntry entry) {
        pages.add(entry.title());
        com.understory.content.ContentDefinitions.VillageReportFrameDefinition frame = resolveReportFrame(entry);
        if (frame != null && !frame.intro().isEmpty()) {
            pages.add(frame.intro());
        }
        if (!entry.headline().isEmpty()) {
            pages.add(entry.headline());
        }
        for (String bodyPage : entry.bodyPages()) {
            pages.add(bodyPage);
        }
        if (frame != null && !frame.closing().isEmpty()) {
            pages.add(frame.closing());
        }
    }

    /** 号のchapter/triggerから発行元templateのframeを引く。templateが消えても号の写しは残る。 */
    private static com.understory.content.ContentDefinitions.VillageReportFrameDefinition resolveReportFrame(
            VillageReportData.ReportEntry entry) {
        var chapter = UnderstoryContentManager.chapter(
                ResourceLocation.fromNamespaceAndPath("understory", entry.chapterId()));
        if (chapter == null || chapter.postClear().isEmpty()) {
            return null;
        }
        for (com.understory.content.ContentDefinitions.VillageReportTemplateDefinition template
                : chapter.postClear().get().villageReportTemplates()) {
            if (template.trigger().equals(entry.trigger())) {
                return template.frame();
            }
        }
        return null;
    }

    private static String describeRegisteredSalvageKey(String key) {
        if (key.startsWith("object:")) {
            return "拾った物：" + key.substring("object:".length());
        }
        if (key.startsWith("material:")) {
            return "没素材：" + key.substring("material:".length());
        }
        if (key.startsWith("named:")) {
            String[] parts = key.split(":", 3);
            return parts.length == 3 ? "名付けた物：" + parts[2] : "名付けた物";
        }
        if (key.startsWith("origin|")) {
            String[] parts = key.split("\\|");
            return parts.length > 1 ? "由来のある物：" + parts[1] : "由来のある物";
        }
        return key;
    }

    private static List<String> limitPages(List<String> pages) {
        return pages.stream()
                .map(page -> page.length() <= 2000 ? page : page.substring(0, 2000))
                .limit(80)
                .toList();
    }
}
