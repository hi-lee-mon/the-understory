package com.understory.chapter;

import com.understory.attachment.PlayerChapterStates;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ContentDefinitions;
import com.understory.content.UnderstoryContentManager;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * HG-0108e：予告対象を個別計算するforecast service。N-ECO-901の淀み指標——
 * 未攻略の順不同章のうち「未取得断片数＋章固有素材見込み数」の合算が最大の章、同値はorder昇順。
 * 02〜04がすべて綴じ済みなら05（unlock_after_free）へ固定する。
 *
 * 個別層cache：結果と入力fingerprintを`PlayerChapterStates`へ保存し、読み出し時に
 * fingerprintが変わっていれば再計算する。断片取得・章完了・素材source変化で
 * 古い結果を返さないためのinvalidation契約はこのfingerprintだけに依存する。
 * cacheはあくまで再計算を省くためのもので、正本は常に現在の入力である。
 */
public final class ChapterForecastService {
    private ChapterForecastService() {
    }

    /** 1章分のforecast入力とスコア。pure functionの入出力として検証fixtureからも使う。 */
    public record CandidateScore(String chapterId, int missingFragments, int materialSources, int order) {
        public int total() {
            return missingFragments + materialSources;
        }
    }

    /**
     * pureな選択本体。候補が空ならfallback（通常は05）を返す。
     * scoreが0でも候補は落とさない——未着手の章にも淀みはある。同値はorder昇順。
     */
    public static String chooseTarget(List<CandidateScore> candidates, String fallbackChapterId) {
        CandidateScore best = null;
        for (CandidateScore candidate : candidates) {
            if (best == null
                    || candidate.total() > best.total()
                    || (candidate.total() == best.total() && candidate.order() < best.order())) {
                best = candidate;
            }
        }
        return best == null ? fallbackChapterId : best.chapterId();
    }

    /** pureな未取得断片カウント。章へownedされるloreのうち、プレイヤーが未取得のものの数。 */
    public static int missingFragmentCount(Collection<String> chapterLoreIds, Set<String> acquiredLoreIds) {
        int missing = 0;
        for (String loreId : chapterLoreIds) {
            String bare = loreId.contains(":") ? loreId.substring(loreId.indexOf(':') + 1) : loreId;
            if (!acquiredLoreIds.contains(loreId) && !acquiredLoreIds.contains(bare)) {
                missing++;
            }
        }
        return missing;
    }

    /** 本番入力からプレイヤーごとの候補スコアを計算する。fixtureからも直接呼べる。 */
    public static List<CandidateScore> scoreCandidates(ServerPlayer player) {
        ChapterProgressData progress = ChapterProgressData.get(player.server);
        Set<String> acquired = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).acquiredLoreIds();
        List<CandidateScore> candidates = new ArrayList<>();
        for (ContentDefinitions.ChapterDefinition chapter : UnderstoryContentManager.chapters().values()) {
            if (!"free_order".equals(chapter.progression().kind())) {
                continue;
            }
            if (progress.chapter(chapter.canonicalId()).isBound()) {
                continue;
            }
            candidates.add(new CandidateScore(
                    chapter.canonicalId(),
                    missingFragmentCount(chapterLoreIds(chapter.canonicalId()), acquired),
                    materialSources(player, chapter),
                    chapter.progression().order()));
        }
        return candidates;
    }

    /** 02〜04がすべて綴じ済みのときの固定先。unlock_after_freeの章（現行は05）をschemaから引く。 */
    public static String fallbackChapterId() {
        return UnderstoryContentManager.chapters().values().stream()
                .filter(chapter -> "unlock_after_free".equals(chapter.progression().kind()))
                .min(java.util.Comparator.comparingInt(chapter -> chapter.progression().order()))
                .map(ContentDefinitions.ChapterDefinition::canonicalId)
                .orElse("");
    }

    /**
     * 予告頁と将来の没腐コンパスが共用する入口。個別層cacheをfingerprintで検証し、
     * 入力が変わっていれば再計算して書き戻す。cacheがなければ常に計算する。
     */
    public static String forecastTarget(ServerPlayer player) {
        PlayerChapterStates states = PlayerChapterStates.get(player);
        String fingerprint = currentFingerprint(player);
        if (!states.forecastTarget().isEmpty() && states.forecastFingerprint().equals(fingerprint)) {
            return states.forecastTarget();
        }
        String target = chooseTarget(scoreCandidates(player), fallbackChapterId());
        String finalTarget = target;
        PlayerChapterStates.update(player, current -> current.withForecast(finalTarget, fingerprint));
        return target;
    }

    /** 検証用：cacheを介さず現在入力だけで対象を計算する。 */
    public static String computeTargetUncached(ServerPlayer player) {
        return chooseTarget(scoreCandidates(player), fallbackChapterId());
    }

    /** fingerprintはスコア入力全体の写し——断片取得・章完了・素材source消費・content reloadのどれが変わっても値が変わる。 */
    private static String currentFingerprint(ServerPlayer player) {
        Set<String> acquired = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).acquiredLoreIds();
        ChapterProgressData progress = ChapterProgressData.get(player.server);
        int clearedHash = 0;
        for (Map.Entry<String, ChapterProgressData.ChapterRecord> entry : progress.chaptersView().entrySet()) {
            if (entry.getValue().isBound()) {
                clearedHash = 31 * clearedHash + entry.getKey().hashCode();
            }
        }
        return acquired.hashCode() + ":" + clearedHash + ":" + contentFingerprint() + ":" + materialAvailabilityFingerprint(player);
    }

    /** 章ownedなloreと素材参照はreloadでしか変わらない。全件の同一性hashで表す。 */
    private static int contentFingerprint() {
        int hash = 0;
        for (Map.Entry<net.minecraft.resources.ResourceLocation, ContentDefinitions.LorePageDefinition> entry
                : UnderstoryContentManager.lorePages().entrySet()) {
            hash = 31 * hash + entry.getKey().hashCode() + entry.getValue().contentOwner().hashCode();
        }
        for (ContentDefinitions.ChapterDefinition chapter : UnderstoryContentManager.chapters().values()) {
            hash = 31 * hash + chapter.canonicalId().hashCode() + chapter.contentMetrics().chapterItemIds().hashCode();
        }
        return hash;
    }

    private static List<String> chapterLoreIds(String chapterId) {
        List<String> loreIds = new ArrayList<>();
        for (Map.Entry<net.minecraft.resources.ResourceLocation, ContentDefinitions.LorePageDefinition> entry
                : UnderstoryContentManager.lorePages().entrySet()) {
            if (chapterId.equals(entry.getValue().contentOwner())) {
                loreIds.add(entry.getKey().toString());
            }
        }
        return loreIds;
    }

    private static int materialSources(ServerPlayer player, ContentDefinitions.ChapterDefinition chapter) {
        int count = 0;
        for (String itemId : chapter.contentMetrics().chapterItemIds()) {
            if (hasAvailableMaterialSource(player, chapter.canonicalId(), itemId)) {
                count++;
            }
        }
        return count;
    }

    /**
     * 章固有item 1種へまだ届くsourceが残るか。source種別ではなくitem種別を数えるのは、
     * 同じ素材を10箇所へ置いた章が5種の章へ過剰に傾かないようにするため。
     */
    public static boolean hasAvailableMaterialSource(ServerPlayer player, String chapterId, String itemId) {
        for (Map.Entry<ResourceLocation, ContentDefinitions.PlacementDefinition> entry : UnderstoryContentManager.placements().entrySet()) {
            ContentDefinitions.PlacementDefinition placement = entry.getValue();
            if (!chapterId.equals(placement.contentOwner())) {
                continue;
            }
            String placementId = entry.getKey().toString();
            if ("sealed_letter".equals(placement.type())) {
                if (placementYieldsMaterialSource(placement, itemId) && directMaterialSourceAvailable(player, placementId, placement)) {
                    return true;
                }
                continue;
            }
            if (placementYieldsMaterialSource(placement, itemId) && directMaterialSourceAvailable(player, placementId, placement)) {
                return true;
            }
            if (lootChestSourceAvailable(player, placementId, placement, itemId)) {
                return true;
            }
        }
        return com.understory.letter.UnreadHarborFogService.CHAPTER_ID.equals(chapterId)
                && com.understory.letter.UnreadHarborFogService.renewableMaterialAvailable(player.server, itemId);
    }

    /** sealed_letterの表示itemと開封成果を分けるpure判定。VS-55がforecastの誤計上境界を直接検証する。 */
    public static boolean placementYieldsMaterialSource(ContentDefinitions.PlacementDefinition placement, String itemId) {
        if ("sealed_letter".equals(placement.type())) {
            return "understory:delivered_letter".equals(itemId);
        }
        return itemId.equals(placement.itemId());
    }

    private static boolean directMaterialSourceAvailable(
            ServerPlayer player,
            String placementId,
            ContentDefinitions.PlacementDefinition placement) {
        ContentPlacementData placements = ContentPlacementService.placementData(player.server);
        if (SalvageObjectData.PERSONAL_INSTANCE.equals(placement.layer())) {
            return !ContentPlacementService.hasPersonalInstanceAcquired(player.server, placementId, player.getUUID());
        }
        if (SalvageObjectData.INDIVIDUAL.equals(placement.layer())) {
            return placement.targetUuid().map(target -> target.equals(player.getUUID())).orElse(false)
                    && !placements.hasAcquired(placementId, player.getUUID());
        }
        return !placements.isTaken(placementId) && !placements.hasAcquired(placementId, player.getUUID());
    }

    private static boolean lootChestSourceAvailable(
            ServerPlayer player,
            String placementId,
            ContentDefinitions.PlacementDefinition placement,
            String itemId) {
        if (!"loot_chest".equals(placement.type()) || placement.lootTable().isEmpty()
                || PlayerChapterStates.get(player).interactionOpened(placementId)) {
            return false;
        }
        ContentDefinitions.LootTableDefinition table = UnderstoryContentManager.lootTable(ResourceLocation.parse(placement.lootTable().orElseThrow()));
        return table != null && lootTableContains(table, itemId);
    }

    private static boolean lootTableContains(ContentDefinitions.LootTableDefinition table, String itemId) {
        return table.fixedSlots().stream().anyMatch(slot -> itemId.equals(slot.item()))
                || table.rareSlot().pool().stream().anyMatch(slot -> itemId.equals(slot.item()))
                || table.junkPool().stream().anyMatch(slot -> itemId.equals(slot.item()));
    }

    private static int materialAvailabilityFingerprint(ServerPlayer player) {
        int hash = 0;
        for (ContentDefinitions.ChapterDefinition chapter : UnderstoryContentManager.chapters().values()) {
            if (!"free_order".equals(chapter.progression().kind())) {
                continue;
            }
            for (String itemId : chapter.contentMetrics().chapterItemIds()) {
                hash = 31 * hash + (chapter.canonicalId() + "|" + itemId + "|"
                        + hasAvailableMaterialSource(player, chapter.canonicalId(), itemId)).hashCode();
            }
        }
        return hash;
    }
}
