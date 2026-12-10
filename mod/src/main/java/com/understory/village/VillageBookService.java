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
        if (ModList.get().isLoaded("patchouli")) {
            openPatchouliGuidebook(player);
            return;
        }
        PacketDistributor.sendToPlayer(player, new OpenBookPayload(fallbackGuidebookPages(player)));
    }

    /** Patchouli API への参照を分離し、Patchouli 非導入環境でクラス解決されないようにする。 */
    private static void openPatchouliGuidebook(ServerPlayer player) {
        vazkii.patchouli.api.PatchouliAPI.get().openBookGUI(player, PATCHOULI_BOOK_ID);
    }

    public static List<String> fallbackGuidebookPages(ServerPlayer player) {
        PlayerDiscards discards = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        List<String> pages = new ArrayList<>();
        pages.add("拾得図鑑");
        pages.add("あんたが拾ったものを記す本。——拾得図鑑。拾うたび、頁が増える。");
        pages.add("拾得物項");
        pages.add("あんたが拾ったもの。由来は、物が覚えている。");
        pages.add("記録済みの頁：" + discards.acquiredLoreIds().size() + "項");
        discards.acquiredLoreIds().stream().sorted().limit(8).forEach(id -> {
            LorePageDefinition lore = UnderstoryContentManager.lorePage(ResourceLocation.parse(id));
            pages.add("・" + (lore == null ? id : lore.pageData().title()));
        });
        pages.add("あなたが捨てたもの");
        pages.add("あんたが捨てたもの。捨てた側の記録も、ここにある。");
        pages.add("記録済みの投棄：" + discards.discardHistory().size() + "件");
        discards.discardHistory().stream().limit(8).forEach(record ->
                pages.add("・" + record.itemId() + " ×" + record.count()));
        pages.add("結末の記録");
        pages.add("選んだ結末と、選ばなかった結末。両方が、ここに残る。");
        pages.add("記録済みの結末：0件");
        pages.add("村報（むらだより）");
        pages.add("村のできごと、小さな良いこと。号は掲示板にも貼られる。");
        pages.add("発行済みの号：0件");
        return limitPages(pages);
    }

    public static void openBulletinBoard(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new OpenBookPayload(List.of(
                "村の掲示板",
                "「雑貨は交換ね。持ってきた物は棚に並べるよ」——拾い子",
                "「共同箱に入れるものは、自分の物だけにしましょう」——拾い人の翁")));
    }

    public static void openNamingStand(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new OpenBookPayload(List.of(
                "名付けの台",
                "名を選んでやる。——名を持たないものに、名を与える。",
                "　")));
    }

    private static List<String> limitPages(List<String> pages) {
        return pages.stream()
                .map(page -> page.length() <= 2000 ? page : page.substring(0, 2000))
                .limit(80)
                .toList();
    }
}
