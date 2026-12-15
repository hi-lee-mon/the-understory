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
        pages.add("序章節　漂着浜");
        appendLoreSection(pages, discards, "prologue_f", "understory:prologue/lore");
        pages.add("第一章節　月の林");
        appendLoreSection(pages, discards, "chapter01_", "understory:chapter01/");
        pages.add("あんた宛ての手紙節");
        LorePageDefinition invitation = UnderstoryContentManager.lorePage(ResourceLocation.parse("understory:prologue_invitation"));
        if (invitation != null) {
            pages.add(invitation.pageData().title());
            pages.add(invitation.pageData().body());
        } else {
            pages.add("——綴じ目の空き。まだ頁がある。");
        }
        pages.add("結末節");
        pages.add("——綴じ目の空き。まだ頁がある。");
        return limitPages(pages);
    }

    private static void appendLoreSection(List<String> output, PlayerDiscards discards, String idPrefix, String bindPrefix) {
        List<Map.Entry<ResourceLocation, LorePageDefinition>> entries = UnderstoryContentManager.lorePages().entrySet().stream()
                .filter(entry -> entry.getKey().getNamespace().equals("understory"))
                .filter(entry -> entry.getKey().getPath().startsWith(idPrefix)
                        || entry.getValue().bindTarget().startsWith(bindPrefix))
                .sorted(Comparator.comparing(entry -> entry.getKey().toString()))
                .toList();
        for (Map.Entry<ResourceLocation, LorePageDefinition> entry : entries) {
            if (!discards.acquiredLoreIds().contains(entry.getKey().toString())) {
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
        openGuidebook(player, false);
    }

    /** Y-12：交付時は図鑑の1頁目でなく、綴じられた予告頁そのものを開いて提示する。 */
    public static void openGuidebookAtForecastPage(ServerPlayer player) {
        openGuidebook(player, true);
    }

    private static void openGuidebook(ServerPlayer player, boolean openForecastPage) {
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
        int initialPage = 0;
        if (openForecastPage) {
            for (int i = 0; i < pages.size(); i++) {
                if (pages.get(i).startsWith("予告頁")) {
                    initialPage = i;
                    break;
                }
            }
        }
        PacketDistributor.sendToPlayer(player, new OpenBookPayload(pages, initialPage));
        com.understory.measurement.MeasurementGameplayService.recordGuidebookOpened(player);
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
        pages.add("あんたが拾ったものを記す本。——拾得図鑑。拾うたび、頁が増える。");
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
        com.understory.chapter.ChapterProgressData.ChapterRecord chapter01 = progress.chapter(com.understory.chapter.ChapterProgressData.CHAPTER01_CANONICAL);
        if (chapter01.isBound()) {
            String endingText = com.understory.chapter.ChapterProgressData.ENDING_FULL_MOON.equals(chapter01.ending)
                    ? "月を満ちさせる" : "新月を受け入れる";
            pages.add(chapter01.binderName + "が綴じた結末：" + endingText);
            boolean binder = player.getUUID().toString().equals(chapter01.binderUuid);
            if (binder) {
                pages.add(com.understory.chapter.ChapterProgressData.ENDING_FULL_MOON.equals(chapter01.ending)
                        ? "あんたは月を満ちさせた" : "あんたは新月を受け入れた");
            }
            pages.add("見届けた者：" + (chapter01.witnessNames.isEmpty() ? "なし" : String.join("、", chapter01.witnessNames)));
        } else {
            pages.add("記録済みの結末：0件");
        }
        pages.add("村報（むらだより）");
        pages.add("村のできごと、小さな良いこと。号は掲示板にも貼られる。");
        VillageReportData reports = VillageReportData.get(player.server);
        if (reports.find(com.understory.chapter.ChapterProgressData.CHAPTER01_CANONICAL, "rescuer_arrived") != null) {
            pages.add("村報 第1号：月見翁が村へ戻った。農園には新しい苗が並び、手紙の束は翁の机へ移された。村の灯りがひとつ増えた。");
            pages.add("発行済みの号：" + reports.entryCount() + "件");
        } else {
            pages.add("発行済みの号：0件");
        }
        var chapterState = com.understory.attachment.PlayerChapterStates.get(player)
                .chapter(com.understory.chapter.ChapterProgressData.CHAPTER01_CANONICAL);
        if (chapterState.previewDeliveries().values().stream().anyMatch(com.understory.attachment.PlayerChapterStates.PreviewDelivery::written)) {
            pages.add("予告頁\n\n封を切られなかった手紙が積もっている。東の淀みに、港めいた灯りの気配がある。");
        }
        return limitPages(pages);
    }

    public static void openBulletinBoard(ServerPlayer player) {
        List<String> pages = new ArrayList<>(List.of(
                "村の掲示板",
                "「雑貨は交換ね。持ってきた物は棚に並べるよ」——拾い子",
                "「共同箱に入れるものは、自分の物だけにしましょう」——拾い人の翁"));
        if (VillageReportData.get(player.server).find(com.understory.chapter.ChapterProgressData.CHAPTER01_CANONICAL, "rescuer_arrived") != null) {
            pages.add("村報 第1号");
            pages.add("月見翁が村へ戻った。農園は開かれ、手紙の束は翁の机にある。村の灯りがひとつ増えた。帰り道は、いつもどおり村の共同箱だ。");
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
