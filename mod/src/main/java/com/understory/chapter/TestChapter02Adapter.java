package com.understory.chapter;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * HG-0108g：test playable `chapter02_unread_harbor` のための検証専用gameplay adapter。
 * boss完了と参加者をfixtureから注入できるようにし、MoonWolfなど第1章の実装へ寄らない。
 * VERIFY起動のfixtureだけが `GameplayAdapters.registerForTest` で登録し、本番では解決されない。
 */
public final class TestChapter02Adapter implements GameplayAdapter {
    public static final String ID = "chapter02_test";

    private static boolean bossCompleted;
    private static final Set<UUID> PARTICIPANTS = new HashSet<>();

    /** fixture用——boss完了と参加者をリセットして初期状態へ戻す。 */
    public static void resetForTest() {
        bossCompleted = false;
        PARTICIPANTS.clear();
    }

    /** fixture用——boss完了を注入する。 */
    public static void completeBossForTest() {
        bossCompleted = true;
    }

    /** fixture用——ボス戦参加者を注入する。 */
    public static void addParticipantForTest(UUID playerId) {
        PARTICIPANTS.add(playerId);
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean bossCompleted(MinecraftServer server) {
        return bossCompleted;
    }

    @Override
    public Set<UUID> participants(MinecraftServer server) {
        return Set.copyOf(PARTICIPANTS);
    }

    @Override
    public boolean isParticipant(MinecraftServer server, UUID playerId) {
        return PARTICIPANTS.contains(playerId);
    }

    @Override
    public Optional<BlockPos> arenaCenter(MinecraftServer server) {
        // 港reef layoutの既存centerをアリーナとみなす。実地形がなくても進行骨格を検証できる。
        var reef = com.understory.content.UnderstoryContentManager.reefLayout(
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("understory", "unread_harbor"));
        if (reef == null) {
            return Optional.empty();
        }
        return Optional.of(new BlockPos(reef.center().x(), reef.center().y(), reef.center().z()));
    }
}
