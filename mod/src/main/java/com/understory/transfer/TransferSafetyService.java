package com.understory.transfer;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 転移着地後の安全検査（Issue #581）。着地位置は転移前に選定するが、選定後〜着地後にブロックが
 * 置かれる競合（チャンク生成の完了・実体化の遅延）で頭部が埋まる窒息死が実機で1回観測された。
 * vanillaのポータル到着処理と同型に、着地直後〜数秒後の複数回で頭部の自由を検査し、
 * 埋まっていたら近傍の安全な空きへ再配置する。死因の確定を待たず症状クラスごと潰す防御的強化。
 * 検査は数tickの一過性処理なので永続化しない——ワールド再読込で検査が落ちても実害はない。
 */
public final class TransferSafetyService {
    private static final Logger LOGGER = LoggerFactory.getLogger(TransferSafetyService.class);
    private static final int[] CHECK_DELAYS = {5, 20, 60};

    private record PendingCheck(UUID playerUuid, ResourceKey<Level> dimension,
            double x, double y, double z, int dueTick, String route) {
    }

    private static final List<PendingCheck> PENDING = new ArrayList<>();

    private TransferSafetyService() {
    }

    /** 転移直後に呼ぶ。着地点の座標系で、頭部窒息の有無を5/20/60tick後に検査する。 */
    public static void scheduleVerification(ServerPlayer player, ServerLevel level, Vec3 landing, String route) {
        MinecraftServer server = level.getServer();
        int now = server.getTickCount();
        for (int delay : CHECK_DELAYS) {
            PENDING.add(new PendingCheck(player.getUUID(), level.dimension(),
                    landing.x(), landing.y(), landing.z(), now + delay, route));
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (PENDING.isEmpty()) {
            return;
        }
        runDueChecks(event.getServer(), event.getServer().getTickCount());
    }

    /** 期限の来た検査を処理する本体。検証harnessが同期実行できるよう tick listener から分離している。 */
    public static void runDueChecks(MinecraftServer server, int now) {
        Iterator<PendingCheck> iterator = PENDING.iterator();
        while (iterator.hasNext()) {
            PendingCheck check = iterator.next();
            if (check.dueTick() > now) {
                continue;
            }
            iterator.remove();
            ServerPlayer player = server.getPlayerList().getPlayer(check.playerUuid());
            if (player == null || player.isDeadOrDying()) {
                continue;
            }
            if (!player.level().dimension().equals(check.dimension())) {
                continue;
            }
            ServerLevel level = server.getLevel(check.dimension());
            if (level == null) {
                continue;
            }
            checkAndRelocate(player, level,
                    BlockPos.containing(check.x(), check.y(), check.z()), check.route());
        }
    }

    /**
     * 頭部が埋まっていれば近傍の安全な空きへ再配置する。検証harnessが直接呼べるよう公開——
     * 戻り値は再配置を行ったかどうか。
     */
    public static boolean checkAndRelocate(ServerPlayer player, ServerLevel level, BlockPos landing, String route) {
        if (!headBuried(player, level)) {
            return false;
        }
        Optional<Vec3> safe = findSafeSpace(level, landing);
        if (safe.isPresent()) {
            LOGGER.warn("転移着地で頭部が埋まっていたため再配置: player={} route={} landing={} to={}",
                    player.getUUID(), route, landing, safe.get());
            player.teleportTo(safe.get().x(), safe.get().y(), safe.get().z());
        } else {
            // 近傍に安全な空きがない異常状態では、窒息させないことを優先して真上へ逃がす。
            LOGGER.warn("転移着地で頭部が埋まり近傍に安全な空きもないため真上へ退避: player={} route={}",
                    player.getUUID(), route);
            player.teleportTo(player.getX(), player.getY() + 4.0, player.getZ());
        }
        return true;
    }

    /**
     * vanillaの窒息判定とまったく同じ基準で頭部が埋まっているかを見る。
     * 眼の中心ブロックだけでなく、vanillaは眼の周囲（幅×0.8）へ頭の端が食い込んだ
     * 場合も窒息とみなすため、Entity#isInWall へ揃える（Review指摘——端だけの埋没を逃す）。
     */
    private static boolean headBuried(ServerPlayer player, ServerLevel level) {
        return player.isInWall();
    }

    /** 着地点の近傍で立てる空き（足元空・頭上空・下が床）を螺旋走査する。 */
    private static Optional<Vec3> findSafeSpace(ServerLevel level, BlockPos near) {
        int minY = Math.max(level.getMinBuildHeight() + 2, near.getY() - 4);
        int maxY = Math.min(level.getMaxBuildHeight() - 2, near.getY() + 16);
        for (int y = near.getY(); y <= maxY; y++) {
            Optional<Vec3> found = scanRing(level, near, y);
            if (found.isPresent()) {
                return found;
            }
        }
        for (int y = near.getY() - 1; y >= minY; y--) {
            Optional<Vec3> found = scanRing(level, near, y);
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }

    private static Optional<Vec3> scanRing(ServerLevel level, BlockPos near, int y) {
        for (int radius = 0; radius <= 4; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                        continue;
                    }
                    BlockPos candidate = new BlockPos(near.getX() + dx, y, near.getZ() + dz);
                    if (level.isEmptyBlock(candidate)
                            && level.isEmptyBlock(candidate.above())
                            && isSafeFloor(level, candidate.below())) {
                        return Optional.of(Vec3.atBottomCenterOf(candidate));
                    }
                }
            }
        }
        return Optional.empty();
    }

    /**
     * 救出先の床として安全か。溶岩や水は「空気でない」だけでは床足りえず、
     * 溶岩の真上へ救出すると焼死へ逆戻りする（Review指摘）ため、流体でない固体床だけを認める。
     */
    private static boolean isSafeFloor(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.isSolid() && state.getFluidState().isEmpty();
    }

    /** 検証用——保留中の検査件数を返す。 */
    public static int pendingCount() {
        return PENDING.size();
    }
}
