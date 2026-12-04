package com.understory.transfer;

import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;
import java.util.UUID;

/**
 * H-03 スパイク：転移骨格——デカいゴミ箱往復（系統A）の転移解決ロジック。
 *
 * 正典（docs/23 §5.1）：
 *  - 自分の箱に入る→自分の捨て場（未生成なら漂着浜）
 *  - 他人の箱から入ると他人の捨て場に落ちる（面白い事故）
 *  - 国側の口は着弾点に現れ、現実側の箱と 1 対 1 紐付——帰りは口から元の箱へ
 *  - リスポーン優先順位＝①自分の捨て場→②拾い人の村→③漂着浜の共同堆積（57-U2-Q7）
 *    ——②村は③が常時成立するため厳格適用では実質到達不能（57 T-U2-05e 表の注記）
 *
 * スパイクの簡略化（本実装で置き換える部分）：
 *  - 捨て場の位置＝所有者 UUID からの決定論的導出（本実装では環礁アンカー配置表＝12-U1-Q2 から来る）
 *  - 捨て場の「生成済み」判定＝アタッチメントの expansionStage>0 をプロキシに使用
 *  - 口はデータ上の位置のみ（物理ブロック・インタラクションはクライアント実装工程で）
 *  - 現実側の箱消失時フォールバック＝オーバーワールドのスポーン（村共同箱は村機構の実装待ち）
 */
public final class TransferService {

    /** 漂着浜の共同堆積——常時フォールバック着弾点（スパイク固定値。本実装では配置表から） */
    private static final BlockPos BEACH_DEPOSIT = new BlockPos(0, 0, 0); // Y は着弾時に地表解決

    private TransferService() {
    }

    /** 所有者 UUID から捨て場の区画中心を決定論的に導出（スパイク——本実装は 12-U1-Q2 の配置表） */
    public static BlockPos discardSiteCenter(UUID owner) {
        long h = owner.getMostSignificantBits() ^ owner.getLeastSignificantBits();
        int gx = (int) (Math.abs(h % 9) - 4);   // -4..4
        int gz = (int) (Math.abs((h / 9) % 9) - 4);
        return new BlockPos(gx * 96 + 48, 0, gz * 96 + 48);
    }

    /**
     * 地表 Y の解決——チャンクを明示生成してから heightmap を読む（H-01 の教訓：未生成はフォールバック値）。
     * 水中着弾の回避（実機検証で溺死を観測）：MOTION_BLOCKING は水底を返すため、水面より下なら
     * 周囲を螺旋走査して海面より上の陸地を探す。見つからなければ海面+1に置く（スパイクの簡易措置——
     * 本実装では着弾点は漂着浜の設計地形であり固定着地点として整備される）。
     */
    private static BlockPos surfacePos(ServerLevel level, BlockPos base) {
        int seaLevel = level.getChunkSource().getGenerator().getSeaLevel();
        for (int radius = 0; radius <= 32; radius += 4) {
            for (int dx = -radius; dx <= radius; dx += 4) {
                for (int dz = -radius; dz <= radius; dz += 4) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                        continue;
                    }
                    int x = base.getX() + dx;
                    int z = base.getZ() + dz;
                    level.getChunkSource().getChunk(x >> 4, z >> 4, true);
                    int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                    if (y > seaLevel) {
                        return new BlockPos(x, y + 1, z);
                    }
                }
            }
        }
        level.getChunkSource().getChunk(base.getX() >> 4, base.getZ() >> 4, true);
        return new BlockPos(base.getX(), seaLevel + 1, base.getZ());
    }

    /** 捨て場が生成済みか（スパイク——expansionStage>0 をプロキシに） */
    public static boolean isSiteGenerated(ServerPlayer siteOwner) {
        return siteOwner.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).expansionStage() > 0;
    }

    /** 往路着弾先の純粋解決——箱の所有者の捨て場（生成済みなら）か漂着浜。検証用に分離 */
    public static BlockPos resolveOutboundLanding(UUID binOwner, boolean ownerSiteGenerated) {
        return ownerSiteGenerated ? discardSiteCenter(binOwner) : BEACH_DEPOSIT;
    }

    /** 復路着弾先の純粋解決——元の箱。消失時はフォールバック（スパイク＝スポーン） */
    public static BlockPos resolveReturnTarget(long overworldBinPos, boolean binMissing, BlockPos spawnPos) {
        return binMissing ? spawnPos : BlockPos.of(overworldBinPos);
    }

    /**
     * 系統A 往路：現実側のデカいゴミ箱に入る→国の捨て場（または漂着浜）へ。
     * binOwner＝箱の所有者（自分の箱なら自分——他人の箱なら他人の捨て場に落ちる＝正典の事故）。
     * 戻り値＝開通した口の紐付 ID。転移しなかった場合（次元なし等）は empty。
     */
    public static Optional<Integer> enterBin(ServerPlayer traveler, UUID binOwner, BlockPos overworldBinPos, MinecraftServer server) {
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (country == null) {
            return Optional.empty();
        }

        // 着弾先の解決——箱の所有者の捨て場。所有者の捨て場が未生成なら漂着浜の共同堆積
        ServerPlayer ownerPlayer = server.getPlayerList().getPlayer(binOwner);
        boolean siteGenerated = ownerPlayer != null && isSiteGenerated(ownerPlayer);
        // 所有者がオフラインでも決定論的に同じ結論になるよう、所有者本人のアタッチメントを直接読む設計は
        // 本実装の課題——スパイクでは所有者がオンライン（または本人転移）のケースを検証する
        boolean selfTransfer = traveler.getUUID().equals(binOwner);
        if (selfTransfer) {
            siteGenerated = isSiteGenerated(traveler);
        }

        BlockPos base = siteGenerated ? discardSiteCenter(binOwner) : BEACH_DEPOSIT;
        BlockPos landing = surfacePos(country, base);

        // 転移実行——PLACE_PORTAL_TICKET で着弾チャンクの読み込みチケットを置く
        Vec3 dest = Vec3.atBottomCenterOf(landing);
        DimensionTransition transition = new DimensionTransition(
                country, dest, Vec3.ZERO, traveler.getYRot(), traveler.getXRot(),
                DimensionTransition.PLACE_PORTAL_TICKET);
        var result = traveler.changeDimension(transition);
        if (result == null) {
            return Optional.empty();
        }

        // 国側の口を開通——着弾点に現れ、現実側の箱と 1 対 1 紐付（複数回で複数口が並ぶ＝T-U2-05c）
        BinBindingsData bindings = server.overworld().getDataStorage()
                .computeIfAbsent(BinBindingsData.factory(), "understory_bin_bindings");
        int id = bindings.openMouth(binOwner, overworldBinPos.asLong(), landing.asLong());
        return Optional.of(id);
    }

    /**
     * 系統A 復路：国側の口に入る→元の現実側の箱へ。
     * 現実側の箱が消失している場合はフォールバック（スパイク＝オーバーワールドスポーン——村共同箱は村機構待ち）。
     * 「帰れない状態を作らない」（docs/32 §2.2）——いかなる状態でも必ずどこかへ着地させる。
     */
    public static boolean enterMouth(ServerPlayer traveler, int bindingId, MinecraftServer server, boolean overworldBinMissing) {
        BinBindingsData bindings = server.overworld().getDataStorage().computeIfAbsent(BinBindingsData.factory(), "understory_bin_bindings");
        Optional<BinBindingsData.Binding> found = bindings.find(bindingId);
        if (found.isEmpty() || !found.get().open()) {
            return false; // 閉塞済みの口は機能しない（T-U2-05g）
        }
        BinBindingsData.Binding binding = found.get();

        ServerLevel overworld = server.overworld();
        BlockPos target;
        if (overworldBinMissing) {
            // フォールバック——帰れない状態を作らない（スパイク＝スポーン。本実装＝村共同箱）
            target = surfacePos(overworld, overworld.getSharedSpawnPos());
        } else {
            target = surfacePos(overworld, BlockPos.of(binding.overworldBinPos()));
        }

        DimensionTransition transition = new DimensionTransition(
                overworld, Vec3.atBottomCenterOf(target), Vec3.ZERO, traveler.getYRot(), traveler.getXRot(),
                DimensionTransition.PLACE_PORTAL_TICKET);
        return traveler.changeDimension(transition) != null;
    }

    /**
     * リスポーン出現先の解決（57-U2-Q7 の優先順位——T-U2-05e の4セル表）。
     * ①自分の捨て場（生成済みなら村の有無に関わらず）→③漂着浜の共同堆積。
     * ②村は③が常時成立するため厳格適用では到達不能（カード表の注記どおり）。
     */
    public static BlockPos resolveRespawn(boolean siteGenerated, UUID playerUuid) {
        if (siteGenerated) {
            return discardSiteCenter(playerUuid); // ①
        }
        return BEACH_DEPOSIT; // ③（②村は常時成立する③に吸収される）
    }
}
