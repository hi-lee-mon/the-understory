package com.understory.music;

import com.understory.content.ContentDefinitions;
import com.understory.content.UnderstoryContentManager;
import com.understory.network.ReadingMusicContextPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Map;
import java.util.Optional;

/**
 * MUS-05：docs/80 §12 のserver側形式解決。lore→narrative formの正本はserver datapackにあり
 * clientへ同期されないため、形式解決はserverだけが行い、clientへtrack idのcontext hintを送る。
 * clientは受け取ったcontextをmixerへ流すだけ——検証はpayload一本で網羅する。
 */
public final class ReadingMusicService {
    /** docs/80 §12.3 の形式→logical track対応。sound eventはcatalog側が解決する。 */
    private static final Map<String, ResourceLocation> TRACK_BY_FORM = Map.of(
            "picture_book", ResourceLocation.fromNamespaceAndPath("understory", "reading_ehon"),
            "letter", ResourceLocation.fromNamespaceAndPath("understory", "reading_shokan"),
            "play", ResourceLocation.fromNamespaceAndPath("understory", "reading_gikyoku"),
            "journal", ResourceLocation.fromNamespaceAndPath("understory", "reading_nisshi"),
            "poem", ResourceLocation.fromNamespaceAndPath("understory", "reading_aria"),
            "design_document", ResourceLocation.fromNamespaceAndPath("understory", "reading_sekkei"));

    private ReadingMusicService() {
    }

    public static Optional<ResourceLocation> trackForForm(String form) {
        return Optional.ofNullable(TRACK_BY_FORM.get(form));
    }

    /**
     * loreの読書形式を解決する。明示の `reading_form` を優先し、未指定時はcontent_ownerが章なら
     * その章のnarrative_formへ倒す（docs/80 §12.3）。prologueは章formへ倒せない——lintが明示値を要求する。
     */
    public static Optional<String> resolveForm(ResourceLocation loreId) {
        ContentDefinitions.LorePageDefinition lore = UnderstoryContentManager.lorePages().get(loreId);
        if (lore == null) {
            return Optional.empty();
        }
        if (lore.readingForm().isPresent()) {
            return lore.readingForm();
        }
        ResourceLocation chapterId = ResourceLocation.fromNamespaceAndPath("understory", lore.contentOwner());
        ContentDefinitions.ChapterDefinition chapter = UnderstoryContentManager.chapters().get(chapterId);
        if (chapter == null) {
            return Optional.empty();
        }
        return Optional.of(chapter.narrativeForm());
    }

    /** lore idから形式を解決し、対象playerへreading contextを送る。形式を解決できなければ送らない。 */
    public static void sendForLore(ServerPlayer player, ResourceLocation loreId) {
        resolveForm(loreId).flatMap(ReadingMusicService::trackForForm)
                .ifPresent(trackId -> sendContext(player, trackId));
    }

    /** 形式が分かっている開封経路（F11・招待状・予告頁）からの明示送信。 */
    public static void sendForForm(ServerPlayer player, String form) {
        trackForForm(form).ifPresent(trackId -> sendContext(player, trackId));
    }

    public static void sendContext(ServerPlayer player, ResourceLocation trackId) {
        PacketDistributor.sendToPlayer(player, new ReadingMusicContextPayload(trackId));
    }

    /**
     * 手持ち・讲台のバニラWRITTEN_BOOK開封時の統一検出（docs/80 §12.2）。
     * componentを見て3系統へ分ける——拾得lore（SalvageObjectData.lorePageId）・返信（REPLY_LETTER＝letter）・
     * 手記の写し（JOURNAL_COPY＋placementIdから原本章のnarrative form）。いずれでもない arbitrary written book
     * では鳴らさない。guidebook・掲示板・名付け台はこの経路へ入らない。
     */
    public static void noteWrittenBookOpened(ServerPlayer player, net.minecraft.world.item.ItemStack stack) {
        com.understory.salvage.SalvageObjectData salvage = stack.get(
                com.understory.item.UnderstoryDataComponents.SALVAGE_OBJECT.get());
        if (salvage != null && salvage.lorePageId().isPresent()) {
            ResourceLocation loreId = ResourceLocation.tryParse(salvage.lorePageId().get());
            if (loreId != null) {
                sendForLore(player, loreId);
                return;
            }
        }
        if (Boolean.TRUE.equals(stack.get(com.understory.item.UnderstoryDataComponents.REPLY_LETTER.get()))) {
            sendForForm(player, "letter");
            return;
        }
        if (Boolean.TRUE.equals(stack.get(com.understory.item.UnderstoryDataComponents.JOURNAL_COPY.get()))
                && salvage != null) {
            String chapterKey = chapterKeyFromJournalCopyPlacement(salvage.placementId());
            if (chapterKey != null) {
                ContentDefinitions.ChapterDefinition chapter = UnderstoryContentManager.chapters().get(
                        ResourceLocation.fromNamespaceAndPath("understory", chapterKey));
                if (chapter != null) {
                    sendForForm(player, chapter.narrativeForm());
                }
            }
        }
    }

    /** 讲台の開封——PlayerContainerEvent.OpenがLecternMenuのときmenu内のbookをitem経路と同じ規則で見る。 */
    public static void onContainerOpen(net.neoforged.neoforge.event.entity.player.PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) {
            return;
        }
        if (event.getContainer() instanceof net.minecraft.world.inventory.LecternMenu menu) {
            net.minecraft.world.item.ItemStack book = menu.getSlot(0).getItem();
            if (!book.isEmpty()) {
                noteWrittenBookOpened(player, book);
            }
        }
    }

    /** `journal_copy:<chapterKey>:<uuid>` からchapter keyを取り出す。chapter01は短縮keyをcanonicalへ倒す。 */
    private static String chapterKeyFromJournalCopyPlacement(String placementId) {
        String prefix = com.understory.salvage.ContentPlacementIds.JOURNAL_COPY_PREFIX;
        if (!placementId.startsWith(prefix)) {
            return null;
        }
        String rest = placementId.substring(prefix.length());
        int colon = rest.indexOf(':');
        if (colon <= 0) {
            return null;
        }
        String key = rest.substring(0, colon);
        // 第1章だけはcanonical化前の短縮keyがaliasとして残る（ContentPlacementIds.journalCopy）
        if ("chapter01".equals(key)) {
            return com.understory.chapter.ChapterProgressData.CHAPTER01_CANONICAL;
        }
        return key;
    }
}
