package com.understory.chapter;

import com.understory.content.ContentDefinitions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * HG-0108c：章schemaの `boss.adapter` から解決する章固有gameplayの境界。
 * 本体（ChapterEndingService）はboss・参加者・アリーナ・結末effectをここ経由でだけ触り、
 * 章IDや具体的なボス実装へ依存しない。effect実行はHG-0108dのtyped effectへ移すまでの間、
 * このadapterへ委譲する。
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

    /**
     * 結末effect適用の委譲境界。HG-0108dでtyped effect lifecycleへ置き換わるまで、
     * 章固有の世界差分（月・農園・救出・村報など）はここで実行する。
     * 冪等であること——effect stateのflagで二度適用を防ぐのはadapter側の責務。
     */
    void applyEndingEffects(MinecraftServer server, ChapterProgressData progress,
                            ContentDefinitions.ChapterDefinition chapter, ChapterProgressData.ChapterRecord record);

    /** 結末後も必要な章固有tick（救出の遅延reconcileなど）。内部でrate-limitすること。 */
    default void tickChapter(MinecraftServer server, ChapterProgressData progress,
                             ContentDefinitions.ChapterDefinition chapter, ChapterProgressData.ChapterRecord record) {
    }

    /** 結末後のプレイヤー評価フック（初回到着の演出など）。 */
    default void evaluatePlayer(ServerPlayer player, ChapterProgressData.ChapterRecord record) {
    }

    /** 既存worldのlegacy補正（旧schemaで建った構造物のupgradeなど）。必要なければ何もしない。 */
    default void ensureLegacyMigrations(MinecraftServer server, ChapterProgressData progress,
                                        ChapterProgressData.ChapterRecord record) {
    }
}
