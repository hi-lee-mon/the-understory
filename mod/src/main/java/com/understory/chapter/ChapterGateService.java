package com.understory.chapter;

import com.understory.content.ContentDefinitions.ChapterDefinition;
import com.understory.content.ReefLayoutDefinitions.LayoutRegion;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import net.minecraft.server.MinecraftServer;

/**
 * C2-02：第2〜4章の通行ゲート判定。共有結末recordだけを見る。
 * 個人の綴じ/見届け記録（PlayerChapterStates）へは触れない。
 */
public final class ChapterGateService {
    public enum GateState {
        LOCKED,
        UNLOCKED,
        UNSUPPORTED
    }

    private ChapterGateService() {
    }

    public static GateState gateState(MinecraftServer server, String chapterId) {
        ChapterDefinition target = chapter(chapterId);
        if (target == null) {
            return GateState.UNSUPPORTED;
        }
        String kind = target.progression().kind();
        if ("final".equals(kind)) {
            return GateState.UNSUPPORTED;
        }
        ChapterProgressData progress = ChapterProgressData.get(server);
        if (isBound(progress, target.canonicalId())) {
            return GateState.UNLOCKED;
        }
        return switch (kind) {
            case "fixed" -> GateState.UNLOCKED;
            case "free_order" -> fixedPrerequisitesBound(progress, target) ? GateState.UNLOCKED : GateState.LOCKED;
            case "unlock_after_free" -> allFreeOrderBound(progress) ? GateState.UNLOCKED : GateState.LOCKED;
            default -> GateState.UNSUPPORTED;
        };
    }

    public static boolean isUnlocked(MinecraftServer server, String chapterId) {
        return gateState(server, chapterId) == GateState.UNLOCKED;
    }

    private static boolean fixedPrerequisitesBound(ChapterProgressData progress, ChapterDefinition target) {
        for (ChapterDefinition chapter : UnderstoryContentManager.chapters().values()) {
            if (!"fixed".equals(chapter.progression().kind())) {
                continue;
            }
            if (chapter.progression().order() < target.progression().order() && !isBound(progress, chapter.canonicalId())) {
                return false;
            }
        }
        return true;
    }

    private static boolean allFreeOrderBound(ChapterProgressData progress) {
        for (ChapterDefinition chapter : UnderstoryContentManager.chapters().values()) {
            if ("free_order".equals(chapter.progression().kind()) && !isBound(progress, chapter.canonicalId())) {
                return false;
            }
        }
        return true;
    }

    private static boolean isBound(ChapterProgressData progress, String chapterId) {
        ChapterProgressData.ChapterRecord record = progress.existingChapter(chapterId);
        return record != null && record.isBound();
    }

    private static ChapterDefinition chapter(String chapterId) {
        for (ChapterDefinition chapter : UnderstoryContentManager.chapters().values()) {
            if (chapter.canonicalId().equals(ChapterProgressData.canonicalChapterId(chapterId))) {
                return chapter;
            }
        }
        return null;
    }


    /**
     * 章contentの活性抑制。抑制帯はlayoutの *_content_suppression regionだけを見る。
     * 構造物・地形の表示判定には使わず、拾得物/宝箱/環境文字/将来のmob系activationへ限定する。
     */
    public static boolean isContentSuppressed(MinecraftServer server, String chapterId, Position position) {
        ChapterDefinition target = chapter(chapterId);
        if (target == null || isUnlocked(server, chapterId)) {
            return false;
        }
        for (String reefId : target.reefs()) {
            ReefLayoutDefinition layout = UnderstoryContentManager.reefLayouts().get(net.minecraft.resources.ResourceLocation.tryParse(reefId));
            if (layout == null) {
                continue;
            }
            for (LayoutRegion region : layout.regions()) {
                if (!region.regionType().endsWith("_content_suppression")) {
                    continue;
                }
                if (insideRegionBounds(region, position)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean insideRegionBounds(LayoutRegion region, Position position) {
        Position origin = region.origin();
        Position size = region.size();
        return position.x() >= origin.x() && position.x() < origin.x() + size.x()
                && position.y() >= origin.y() && position.y() < origin.y() + size.y()
                && position.z() >= origin.z() && position.z() < origin.z() + size.z();
    }

    /** layoutへデータ化した抑制帯の包含判定。C2-03以降のactivation制御が座標直書きを避けるための境界。 */
    public static boolean insideRegion(ReefLayoutDefinition layout, String regionType, Position position) {
        if (layout == null) {
            return false;
        }
        for (LayoutRegion region : layout.regions()) {
            if (!regionType.equals(region.regionType())) {
                continue;
            }
            Position origin = region.origin();
            Position size = region.size();
            if (position.x() >= origin.x() && position.x() < origin.x() + size.x()
                    && position.y() >= origin.y() && position.y() < origin.y() + size.y()
                    && position.z() >= origin.z() && position.z() < origin.z() + size.z()) {
                return true;
            }
        }
        return false;
    }
}
