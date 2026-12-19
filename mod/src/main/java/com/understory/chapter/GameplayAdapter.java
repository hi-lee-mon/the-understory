package com.understory.chapter;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * HG-0108c/d：章schemaの `boss.adapter` から解決する章固有gameplayの境界。
 * 本体（ChapterEndingService）はboss・参加者・アリーナをここ経由でだけ触り、
 * 章IDや具体的なボス実装へ依存しない。結末effectはtyped effect lifecycle
 * （`com.understory.chapter.effect.EndingEffectService`）がschemaから直接駆動する。
 */
public interface GameplayAdapter {
    String id();

    /** 章ボスが完了状態か。結末綴じの前提判定に使う。 */
    boolean bossCompleted(MinecraftServer server);

    /** ボス戦参加者のUUID集合。最終頁の配布対象。 */
    Set<UUID> participants(MinecraftServer server);

    boolean isParticipant(MinecraftServer server, UUID playerId);

    /** witness判定に使うアリーナ中心。章によっては存在しないこともある。 */
    Optional<BlockPos> arenaCenter(MinecraftServer server);

    /** アリーナ中心からwitnessとみなす半径（ブロック）。 */
    default double witnessRadius() {
        return 48.0D;
    }

    /** 結末後も必要な章固有tick（救出の位置enforceなど）。内部でrate-limitすること。 */
    default void tickChapter(MinecraftServer server, ChapterProgressData progress,
                             com.understory.content.ContentDefinitions.ChapterDefinition chapter,
                             ChapterProgressData.ChapterRecord record) {
    }

    /** 結末直後の章固有対話が進行中か。trueの間は次章予告の交付を送らせ、台詞を混ぜない。 */
    default boolean hasPendingPostClearDialogue(ServerPlayer player, ChapterProgressData.ChapterRecord record) {
        return false;
    }

    /** 結末後のプレイヤー評価フック（初回到着の演出など）。 */
    default void evaluatePlayer(ServerPlayer player, ChapterProgressData.ChapterRecord record) {
    }
}
