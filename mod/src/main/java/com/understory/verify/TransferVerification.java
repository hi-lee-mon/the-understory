package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.transfer.BinBindingsData;
import com.understory.transfer.TransferService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.Optional;
import java.util.UUID;

/**
 * H-03 スパイク検証フック——転移骨格（系統A デカいゴミ箱往復）。-Dunderstory.h03verify=false で無効化。
 *
 * スパイクで判明した実装事実：ServerPlayer.changeDimension はクライアント接続のパケット駆動
 * （sendLevelInfo 等）で、接続を持たない FakePlayer では物理転移を検証できない——
 * プレイヤー転移の端到端はクライアント実機検証工程に帰属する。
 * このハーネスは検証可能な2層に分離して確認する：
 *   機構層＝非プレイヤーエンティティ（豚）による DimensionTransition 転移の成立
 *   解決層＝着弾先・紐付・フォールバック・リスポーンの純粋ロジック
 */
public final class TransferVerification {
    private static final UUID UUID_A = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID UUID_B = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final BlockPos BIN_POS = new BlockPos(16, 80, 16);

    private TransferVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.h03verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        ServerLevel overworld = server.overworld();
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        int pass = 0;
        int fail = 0;

        try {
            // --- M1 機構層：非プレイヤーエンティティが DimensionTransition で国へ転移できるか ---
            Pig pig = EntityType.PIG.create(overworld);
            pig.setPos(BIN_POS.getX() + 0.5, BIN_POS.getY(), BIN_POS.getZ() + 0.5);
            overworld.addFreshEntity(pig);
            BlockPos siteA = TransferService.discardSiteCenter(UUID_A);
            int y = country.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, siteA.getX(), siteA.getZ());
            Vec3 dest = Vec3.atBottomCenterOf(new BlockPos(siteA.getX(), Math.max(y + 1, country.getMinBuildHeight() + 1), siteA.getZ()));
            var moved = pig.changeDimension(new DimensionTransition(country, dest, Vec3.ZERO, 0f, 0f,
                    DimensionTransition.PLACE_PORTAL_TICKET));
            boolean m1 = moved != null
                    && moved.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)
                    && horizontalDistance(moved.blockPosition(), siteA) < 8.0;
            pass += m1 ? 1 : 0; fail += m1 ? 0 : 1;
            TheUnderstory.LOGGER.info("[H-03][M1] DimensionTransition で国へ転移・着弾: {} (pos={}, site={})",
                    m1 ? "PASS" : "FAIL", moved != null ? moved.blockPosition() : null, siteA);

            // --- M2 機構層：復路——同じエンティティが現実へ戻れるか（往復完結） ---
            boolean m2 = false;
            if (moved != null) {
                var back = moved.changeDimension(new DimensionTransition(overworld,
                        Vec3.atBottomCenterOf(BIN_POS), Vec3.ZERO, 0f, 0f, DimensionTransition.PLACE_PORTAL_TICKET));
                m2 = back != null && back.level().dimension().equals(Level.OVERWORLD)
                        && horizontalDistance(back.blockPosition(), BIN_POS) < 4.0;
            }
            pass += m2 ? 1 : 0; fail += m2 ? 0 : 1;
            TheUnderstory.LOGGER.info("[H-03][M2] 復路転移——往復完結: {}", m2 ? "PASS" : "FAIL");

            // --- R1 解決層：往路着弾先は箱の所有者由来——自分の箱=自分の捨て場／他人の箱=他人の捨て場 ---
            boolean r1 = TransferService.resolveOutboundLanding(UUID_A, true).equals(TransferService.discardSiteCenter(UUID_A))
                    && TransferService.resolveOutboundLanding(UUID_A, false).equals(TransferService.resolveOutboundLanding(UUID_B, false))
                    && !TransferService.resolveOutboundLanding(UUID_A, true).equals(TransferService.discardSiteCenter(UUID_B));
            pass += r1 ? 1 : 0; fail += r1 ? 0 : 1;
            TheUnderstory.LOGGER.info("[H-03][R1] 往路着弾先＝所有者由来（捨て場/漂着浜の分岐）: {}", r1 ? "PASS" : "FAIL");

            // --- R2 解決層：紐付ライフサイクル——開通・複数口同居・閉塞 ---
            BinBindingsData bindings = overworld.getDataStorage()
                    .computeIfAbsent(BinBindingsData.factory(), "understory_bin_bindings");
            int before = bindings.all().size();
            int id1 = bindings.openMouth(UUID_A, BIN_POS.asLong(), siteA.asLong());
            int id2 = bindings.openMouth(UUID_A, BIN_POS.asLong(), siteA.asLong());
            boolean multiple = id1 != id2 && bindings.all().size() == before + 2;
            bindings.closeMouth(id1);
            boolean closed = bindings.find(id1).map(b -> !b.open()).orElse(false);
            boolean otherOpen = bindings.find(id2).map(BinBindingsData.Binding::open).orElse(false);
            boolean r2 = multiple && closed && otherOpen;
            pass += r2 ? 1 : 0; fail += r2 ? 0 : 1;
            TheUnderstory.LOGGER.info("[H-03][R2] 紐付——複数口同居・閉塞で他口は開通維持: {}", r2 ? "PASS" : "FAIL");

            // --- R3 解決層：復路フォールバック——箱消失でも着地先が必ず解決される ---
            BlockPos spawn = overworld.getSharedSpawnPos();
            boolean r3 = TransferService.resolveReturnTarget(BIN_POS.asLong(), false, spawn).equals(BIN_POS)
                    && TransferService.resolveReturnTarget(BIN_POS.asLong(), true, spawn).equals(spawn);
            pass += r3 ? 1 : 0; fail += r3 ? 0 : 1;
            TheUnderstory.LOGGER.info("[H-03][R3] 復路解決——元箱/消失フォールバック（帰れない状態なし）: {}", r3 ? "PASS" : "FAIL");

            // --- R4 解決層：リスポーン優先順位 4セル（T-U2-05e 表） ---
            boolean r4 = TransferService.resolveRespawn(true, UUID_A).equals(TransferService.discardSiteCenter(UUID_A))
                    && TransferService.resolveRespawn(true, UUID_B).equals(TransferService.discardSiteCenter(UUID_B))
                    && TransferService.resolveRespawn(false, UUID_A).equals(TransferService.resolveRespawn(false, UUID_B));
            pass += r4 ? 1 : 0; fail += r4 ? 0 : 1;
            TheUnderstory.LOGGER.info("[H-03][R4] リスポーン優先順位 4セル解決: {}", r4 ? "PASS" : "FAIL");

        } catch (Exception e) {
            fail++;
            TheUnderstory.LOGGER.error("[H-03] 検証で例外: FAIL", e);
        }

        TheUnderstory.LOGGER.info("[H-03] verification end: pass={} fail={}", pass, fail);
        if (Boolean.parseBoolean(System.getProperty("understory.h01halt", "true"))) {
            TheUnderstory.LOGGER.info("[H-03] verification complete — halting server");
            server.halt(false);
        }
    }

    private static double horizontalDistance(BlockPos a, BlockPos b) {
        int dx = a.getX() - b.getX();
        int dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }
}
