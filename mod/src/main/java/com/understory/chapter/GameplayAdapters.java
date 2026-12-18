package com.understory.chapter;

import com.understory.content.ContentDefinitions;
import com.understory.content.UnderstoryContentManager;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * HG-0108c：gameplay adapterの実行registry。本番adapterはstatic初期化で登録し、
 * test adapterはVERIFY起動のfixtureだけがregisterForTestで差し込める（本番では無効）。
 */
public final class GameplayAdapters {
    private static final Map<String, GameplayAdapter> ADAPTERS = new LinkedHashMap<>();
    private static final java.util.Set<String> PRODUCTION_IDS = new java.util.HashSet<>();

    static {
        register(new MoonForestChapterAdapter());
        register(new UnreadShipChapterAdapter());
    }

    private GameplayAdapters() {
    }

    public static void register(GameplayAdapter adapter) {
        ADAPTERS.put(adapter.id(), adapter);
        PRODUCTION_IDS.add(adapter.id());
    }

    /** HG-0108gのtest章fixture用。本番bootからは呼ばないこと。 */
    public static void registerForTest(GameplayAdapter adapter) {
        ADAPTERS.put(adapter.id(), adapter);
    }

    /** 検証の後始末でtest adapterだけを外す。本番adapter idを指定しても外れない。 */
    public static void unregisterForTest(String adapterId) {
        if (!PRODUCTION_IDS.contains(adapterId)) {
            ADAPTERS.remove(adapterId);
        }
    }

    public static Optional<GameplayAdapter> resolve(String adapterId) {
        return Optional.ofNullable(ADAPTERS.get(adapterId));
    }

    /**
     * 結末lifecycleを回すべき章—— playable で boss/ending/adapterが揃ったものだけ。
     * planned shellや最終章のようなbossを持たない章はここへ載らない。
     */
    public static List<ChapterContext> activeChapters(MinecraftServer server) {
        List<ChapterContext> result = new ArrayList<>();
        for (ContentDefinitions.ChapterDefinition chapter : UnderstoryContentManager.chapters().values()) {
            if (!"playable".equals(chapter.implementationStatus()) || chapter.boss().isEmpty() || chapter.ending().isEmpty()) {
                continue;
            }
            Optional<GameplayAdapter> adapter = resolve(chapter.boss().get().adapter());
            if (adapter.isPresent()) {
                result.add(new ChapterContext(chapter, adapter.get()));
            }
        }
        return result;
    }

    public static Optional<ChapterContext> chapterContext(MinecraftServer server, String chapterId) {
        for (ChapterContext context : activeChapters(server)) {
            if (context.chapter().canonicalId().equals(chapterId)) {
                return Optional.of(context);
            }
        }
        return Optional.empty();
    }

    public record ChapterContext(ContentDefinitions.ChapterDefinition chapter, GameplayAdapter adapter) {
    }
}
