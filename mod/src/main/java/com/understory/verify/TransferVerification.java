package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.transfer.BinBindingsData;
import com.understory.discard.DiscardSiteService;
import com.understory.transfer.TransferService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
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
 * スパイク時点では FakePlayer では物理転移を検証できないと分かっていたが、VS-02 では
 * 内向き接続を持つ通常 ServerPlayer でサーバー側実転移を検証できるようになった。
 * このハーネスは従来の2層を確認する：
 *   機構層＝非プレイヤーエンティティ（豚）による DimensionTransition 転移の成立
 *   解決層＝着弾先・紐付・フォールバック・リスポーンの純粋ロジック
 */
public final class TransferVerification {
    private static final UUID UUID_A = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID UUID_B = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID UUID_H03_UNGENERATED = UUID.fromString("33333333-3333-4333-8333-333333333333");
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
            BlockPos landingA = DiscardSiteService.resolveTransferLanding(server, UUID_H03_UNGENERATED);
            int y = country.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, landingA.getX(), landingA.getZ());
            Vec3 dest = Vec3.atBottomCenterOf(new BlockPos(landingA.getX(), Math.max(y + 1, country.getMinBuildHeight() + 1), landingA.getZ()));
            var moved = pig.changeDimension(new DimensionTransition(country, dest, Vec3.ZERO, 0f, 0f,
                    DimensionTransition.PLACE_PORTAL_TICKET));
            boolean m1 = moved != null
                    && moved.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)
                    && horizontalDistance(moved.blockPosition(), landingA) < 8.0;
            pass += m1 ? 1 : 0; fail += m1 ? 0 : 1;
            TheUnderstory.LOGGER.info("[H-03][M1] DimensionTransition で国へ転移・着弾: {} (pos={}, site={})",
                    m1 ? "PASS" : "FAIL", moved != null ? moved.blockPosition() : null, landingA);

            // --- M2 機構層：復路——同じエンティティが現実へ戻れるか（往復完結） ---
            boolean m2 = false;
            if (moved != null) {
                var back = moved.changeDimension(new DimensionTransition(overworld,
                        Vec3.atBottomCenterOf(BIN_POS), Vec3.ZERO, 0f, 0f, DimensionTransition.PLACE_PORTAL_TICKET));
                m2 = back != null && back.level().dimension().equals(Level.OVERWORLD)
                        && horizontalDistance(back.blockPosition(), BIN_POS) < 4.0;
                if (back != null && back != moved) {
                    back.discard();
                }
            }
            pass += m2 ? 1 : 0; fail += m2 ? 0 : 1;
            TheUnderstory.LOGGER.info("[H-03][M2] 復路転移——往復完結: {}", m2 ? "PASS" : "FAIL");
            if (moved != null) {
                moved.discard();
            }

            // --- R1 解決層：未生成所有者は共通の漂着浜着弾点へ解決される ---
            // 生成済み所有者・他人の箱所有者の分岐は VS-12 ハーネスが専用に検証する。
            boolean r1 = DiscardSiteService.resolveTransferLanding(server, UUID_H03_UNGENERATED)
                    .equals(DiscardSiteService.resolveTransferLanding(server, UUID_B));
            pass += r1 ? 1 : 0; fail += r1 ? 0 : 1;
            TheUnderstory.LOGGER.info("[H-03][R1] 往路着弾先——未生成時の共通フォールバック: {}", r1 ? "PASS" : "FAIL");

            // --- R2 解決層：紐付ライフサイクル——複数の別箱なら複数口同居、閉塞は個別 ---
            BinBindingsData bindings = overworld.getDataStorage()
                    .computeIfAbsent(BinBindingsData.factory(), "understory_bin_bindings");
            CompoundTag bindingsBeforeTag = new CompoundTag();
            bindings.save(bindingsBeforeTag, overworld.registryAccess());
            boolean multiple;
            boolean closed;
            boolean otherOpen;
            try {
                int before = bindings.all().size();
                UUID lifecycleOwner = UUID.randomUUID();
                int id1 = bindings.openOrReuseMouth(lifecycleOwner, BIN_POS.asLong(), landingA.asLong()).id();
                int id2 = bindings.openOrReuseMouth(lifecycleOwner, BIN_POS.east().asLong(), landingA.east().asLong()).id();
                multiple = id1 != id2 && bindings.all().size() == before + 2;
                bindings.closeMouth(id1);
                closed = bindings.find(id1).isEmpty();
                otherOpen = bindings.find(id2).isPresent();
            } finally {
                bindings.restoreFrom(bindingsBeforeTag, overworld.registryAccess());
            }
            boolean r2 = multiple && closed && otherOpen;
            pass += r2 ? 1 : 0; fail += r2 ? 0 : 1;
            TheUnderstory.LOGGER.info("[H-03][R2] 紐付——複数口同居・閉塞で他口は開通維持: {}", r2 ? "PASS" : "FAIL");

            // --- R3 解決層：現実側の箱不在は口の不通判定になる（自動リダイレクトしない） ---
            boolean r3 = !TransferService.isRealityBinPresent(overworld,
                    new BinBindingsData.Binding(-1, UUID_A, BIN_POS.asLong(), landingA.asLong()));
            pass += r3 ? 1 : 0; fail += r3 ? 0 : 1;
            TheUnderstory.LOGGER.info("[H-03][R3] 復路解決——現実側箱不在の不通判定: {}", r3 ? "PASS" : "FAIL");

            // --- R4 解決層：リスポーンの未生成フォールバック（生成済み分岐は VS-12 が検証） ---
            boolean r4 = TransferService.resolveRespawn(server, UUID_H03_UNGENERATED)
                    .equals(TransferService.resolveRespawn(server, UUID_B));
            pass += r4 ? 1 : 0; fail += r4 ? 0 : 1;
            TheUnderstory.LOGGER.info("[H-03][R4] リスポーン——未生成時の共同堆積フォールバック: {}", r4 ? "PASS" : "FAIL");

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
