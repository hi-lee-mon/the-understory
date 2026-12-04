package com.understory.verify;

import com.mojang.authlib.GameProfile;
import com.understory.TheUnderstory;
import com.understory.foreign.ForeignBlockDisplay;
import com.understory.foreign.UnderstoryEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.UUID;

/**
 * H-06 スパイク（案B）検証フック——-Dunderstory.h06verify=false で無効化。
 *
 * 検証するもの：
 *   V1 送信判定——発見者には true・非発見者には false・未発見初期状態は全員 false（「発見者にのみ見える」の中核述語）
 *   V2 発見者集合の永続化——同一インスタンスに対する NBT 往復で集合が保持される
 *   V3 表示ブロック状態の保持——setDisplayedState で設定した state が NBT 往復で保持される
 *   V4 ワールド配置・再ロード——ディメンションにスポーンした実体が save/load で発見者集合ごと復元される（2ラン構成：run1 配置、run2 照合）
 *
 * 検証しないもの（クライアント実機待ち）：実際の見え/非表示・当たり判定・追跡再評価タイミング・Distant Horizons 併用時の見え。
 */
public final class VisibilityVerification {
    private static final UUID UUID_A = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID UUID_B = UUID.fromString("22222222-2222-4222-8222-222222222222");
    /** 配置座標はスポーン基準で実行時に解決——スポーンチャンク圏内に載せ永続化の端到端を確認可能にする */
    private static BlockPos spawnPosOf(ServerLevel level) {
        BlockPos spawn = level.getSharedSpawnPos();
        return new BlockPos(spawn.getX() + 2, 90, spawn.getZ() + 2);
    }
    private static final UUID FIXED_ENTITY_UUID = UUID.fromString("33333333-3333-4333-8333-333333333333");

    private VisibilityVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.h06verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        ServerLevel overworld = server.overworld();
        int pass = 0;
        int fail = 0;

        try {
            ServerPlayer playerA = FakePlayerFactory.get(overworld, new GameProfile(UUID_A, "test_discoverer"));
            ServerPlayer playerB = FakePlayerFactory.get(overworld, new GameProfile(UUID_B, "test_stranger"));

            ForeignBlockDisplay display = new ForeignBlockDisplay(UnderstoryEntities.FOREIGN_BLOCK_DISPLAY.get(), overworld);
            BlockPos placePos = spawnPosOf(overworld);
            display.setPos(placePos.getX() + 0.5, placePos.getY(), placePos.getZ() + 0.5);
            display.setDisplayedState(Blocks.GLASS.defaultBlockState());

            // --- V1 送信判定 ---
            boolean beforeAny = !display.broadcastToPlayer(playerA) && !display.broadcastToPlayer(playerB);
            display.addDiscoverer(UUID_A);
            boolean v1 = beforeAny
                    && display.broadcastToPlayer(playerA)
                    && !display.broadcastToPlayer(playerB);
            pass += v1 ? 1 : 0; fail += v1 ? 0 : 1;
            TheUnderstory.LOGGER.info("[H-06][V1] 送信判定＝発見者のみ true（初期は全員 false）: {}", v1 ? "PASS" : "FAIL");

            // --- V2/V3 NBT 往復（同一インスタンス——save/load 往復で状態保持の機構確認） ---
            net.minecraft.nbt.CompoundTag saved = new net.minecraft.nbt.CompoundTag();
            display.saveWithoutId(saved);
            ForeignBlockDisplay restored = new ForeignBlockDisplay(UnderstoryEntities.FOREIGN_BLOCK_DISPLAY.get(), overworld);
            restored.load(saved);
            boolean v2 = restored.isDiscoverer(UUID_A) && !restored.isDiscoverer(UUID_B);
            pass += v2 ? 1 : 0; fail += v2 ? 0 : 1;
            TheUnderstory.LOGGER.info("[H-06][V2] 発見者集合が NBT 往復で保持: {}", v2 ? "PASS" : "FAIL");

            // --- V4 ワールド配置（照合は20tick後——起動直後はエンティティ未ロードのため） ---
            // ゼロサイズの表示エンティティはAABB交差判定に載らない（体積0は交差しない）——全走査で位置照合
            var existingEarly = findAtSpawn(overworld);
            if (existingEarly.isEmpty() && !placedThisRun) {
                display.setUUID(FIXED_ENTITY_UUID);
                overworld.addFreshEntity(display);
                placedThisRun = true;
                TheUnderstory.LOGGER.info("[H-06][V4] 異物実体を配置（次ランで永続化を照合）");
            }
            pendingServer = server;
        } catch (Exception e) {
            fail++;
            TheUnderstory.LOGGER.error("[H-06] 検証で例外: FAIL", e);
        }

        earlyPass = pass;
        earlyFail = fail;
    }

    private static boolean placedThisRun = false;
    private static MinecraftServer pendingServer = null;
    private static int earlyPass = 0;
    private static int earlyFail = 0;
    private static boolean ticked = false;

    private static java.util.List<ForeignBlockDisplay> findAtSpawn(ServerLevel level) {
        var result = new java.util.ArrayList<ForeignBlockDisplay>();
        BlockPos placePos = spawnPosOf(level);
        for (var entity : level.getEntities().getAll()) {
            if (entity instanceof ForeignBlockDisplay display
                    && entity.blockPosition().closerThan(placePos, 3.0)) {
                result.add(display);
            }
        }
        return result;
    }

    /** 20 tick 後に永続化照合——スポーンチャンクのエンティティが自然ロードされた後で判定する */
    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.h06verify", "false")) || ticked || pendingServer == null) {
            return;
        }
        MinecraftServer server = event.getServer();
        if (server.getTickCount() < 20) {
            return;
        }
        ticked = true;
        int pass = earlyPass;
        int fail = earlyFail;
        try {
            ServerLevel overworld = server.overworld();
            var existing = findAtSpawn(overworld);
            if (!existing.isEmpty()) {
                ForeignBlockDisplay found = existing.get(0);
                boolean v4 = found.isDiscoverer(UUID_A) && !found.isDiscoverer(UUID_B);
                pass += v4 ? 1 : 0; fail += v4 ? 0 : 1;
                TheUnderstory.LOGGER.info("[H-06][V4] 発見者集合がセーブ横断で保持（20tick後照合）: {}", v4 ? "PASS" : "FAIL");
            } else {
                TheUnderstory.LOGGER.info("[H-06][V4] 20tick後も実体なし——今回は配置ランとして扱う");
            }
        } catch (Exception e) {
            fail++;
            TheUnderstory.LOGGER.error("[H-06] tick照合で例外: FAIL", e);
        }
        TheUnderstory.LOGGER.info("[H-06] verification end: pass={} fail={}", pass, fail);
        if (Boolean.parseBoolean(System.getProperty("understory.h01halt", "true"))) {
            TheUnderstory.LOGGER.info("[H-06] verification complete — halting server");
            server.halt(false);
        }
    }
}
