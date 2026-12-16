package com.understory.transfer;

import com.understory.block.UnderstoryBlocks;
import com.understory.discard.DiscardSiteService;
import com.understory.trashbin.L2TrashBinBlockEntity;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 転移サービス——デカいゴミ箱往復（系統A）と公共フォールバックの転移解決ロジック。
 *
 * 正典（docs/23 §5.1）：
 *  - 自分の箱に入る→自分の捨て場（未生成なら漂着浜）
 *  - 他人の箱から入ると他人の捨て場に落ちる（面白い事故）
 *  - 国側の口は着弾点に現れ、現実側の箱と 1 対 1 紐付——帰りは口から元の箱へ
 *  - リスポーン優先順位＝①自分の捨て場→②村成立時は拾い人の村→③漂着浜の共同堆積（57-U2-Q7）
 *
 * VS-12 で本実装化済み：
 *  - 捨て場の位置＝VS-06 の環礁アンカー配置表にある割当領域と共有層の UUID→座標割当
 *  - 捨て場の「生成済み」判定＝個別層の discard_site_generated（オフライン時は playerdata 保存値）
 *
 * VS-03 で口の物理ブロック化・冪等紐付・村共同箱フォールバックを本実装化した。
 * 現実側の箱消失時は口を自動リダイレクトせず不通にする。村共同箱だけが公共の帰還経路。
 */
public final class TransferService {

    private TransferService() {
    }

    /**
     * 地表 Y の解決——チャンクを明示生成してから heightmap を読む（H-01 の教訓：未生成はフォールバック値）。
     * 水中着弾の回避（実機検証で溺死を観測）：MOTION_BLOCKING は水底を返すため、水面より下なら
     * 周囲を螺旋走査して海面より上の陸地を探す。見つからなければ海面+1に置く（スパイクの簡易措置——
     * 本実装では着弾点は漂着浜の設計地形であり固定着地点として整備される）。
     */
    public static BlockPos surfacePos(ServerLevel level, BlockPos base) {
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

    /**
     * 系統A 往路：現実側のデカいゴミ箱に入る→国の捨て場（または漂着浜）へ。
     * binOwner＝箱の所有者（自分の箱なら自分——他人の箱なら他人の捨て場に落ちる＝正典の事故）。
     * 戻り値＝開通した口の紐付 ID。転移しなかった場合（次元なし等）は empty。
     */
    public static Optional<Integer> enterBin(ServerPlayer traveler, UUID binOwner, BlockPos overworldBinPos, MinecraftServer server) {
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        // FakePlayer はクライアント主導の次元転移手続きを踏めないため、自動化/検証由来の疑似プレイヤーは転移させない。
        if (country == null
                || traveler.isFakePlayer()
                || !traveler.level().dimension().equals(server.overworld().dimension())) {
            return Optional.empty();
        }

        long transferBurstStartNanos = System.nanoTime();
        String ownerRelation = binOwner != null && binOwner.equals(traveler.getUUID()) ? "self" : "other";
        String transferRoute = "self".equals(ownerRelation) ? "dustbin_self" : "dustbin_large";
        com.understory.measurement.MeasurementService.of(server).beginTransferBurst(
                traveler, transferRoute, country.dimension(), transferBurstStartNanos);
        // VS-12：着弾先は箱の所有者の捨て場生成状態から解決する。
        // 侵入したプレイヤー自身ではなく箱所有者を見るため、他人の箱では他人の捨て場へ落ちる。
        BlockPos base = DiscardSiteService.resolveBinTransferLanding(server, traveler.getUUID(), binOwner);
        BlockPos landing = DiscardSiteService.isSiteGenerated(server, binOwner)
                ? DiscardSiteService.resolveSiteArrival(country, base)
                : surfacePos(country, base);
        com.understory.measurement.MeasurementService.of(server).noteTransferBurstDestination(traveler, landing);

        // 口の設置先は転移前に決める。設置不能が分かってからプレイヤーだけを送り込み、
        // 帰還口のない着弾を作らないため。既存の口そのものも再配置候補に含める。
        BinBindingsData bindings = server.overworld().getDataStorage()
                .computeIfAbsent(BinBindingsData.factory(), "understory_bin_bindings");
        long existingMouthPos = bindings.findByBin(binOwner, overworldBinPos.asLong())
                .map(BinBindingsData.Binding::mouthPos)
                .orElse(0L);
        Optional<BlockPos> placement = findMouthPlacement(country, landing, existingMouthPos);
        if (placement.isEmpty()) {
            com.understory.measurement.MeasurementService.of(server).cancelTransferBurst(traveler);
            return Optional.empty();
        }

        // 転移実行——PLACE_PORTAL_TICKET で着弾チャンクの読み込みチケットを置く
        Vec3 dest = Vec3.atBottomCenterOf(landing);
        DimensionTransition transition = new DimensionTransition(
                country, dest, Vec3.ZERO, traveler.getYRot(), traveler.getXRot(),
                DimensionTransition.PLACE_PORTAL_TICKET);
        PacketDistributor.sendToPlayer(traveler, new com.understory.network.TransferFxPayload(
                TransferFxTimeline.ENTER_UNDERSTORY, TransferFxTimeline.ENTER_DURATION_TICKS));
        com.understory.measurement.MeasurementService.of(server).sendSyncMarker(List.of(traveler), "scene_start");
        net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> fromDimension = traveler.level().dimension();
        var result = traveler.changeDimension(transition);
        if (result == null) {
            com.understory.measurement.MeasurementService.of(server).cancelTransferBurst(traveler);
            return Optional.empty();
        }
        com.understory.measurement.MeasurementGameplayService.recordTransferEnter(
                traveler,
                transferRoute,
                ownerRelation,
                fromDimension);

        // 国側の口を着弾点の隣へ物理生成する。真下へ置くと接触進入で即座に現実へ戻るため、
        // プレイヤーの立つ位置とは重ねない。同一箱では台帳レコードを再利用し、旧い口を畳む。
        Optional<Integer> mouth = materializeMouth(country, bindings, binOwner, overworldBinPos, placement.get());
        return mouth;
    }

    /**
     * 系統A 復路：国側の口に入る→元の現実側の箱の隣へ。
     * 現実側の箱が消失している場合は不通として何もしない。自動リダイレクトはしない（docs/23 §5.1③）。
     */
    public static boolean enterMouth(ServerPlayer traveler, int bindingId, MinecraftServer server) {
        if (traveler.isFakePlayer() || !traveler.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return false;
        }
        BinBindingsData bindings = server.overworld().getDataStorage().computeIfAbsent(BinBindingsData.factory(), "understory_bin_bindings");
        Optional<BinBindingsData.Binding> found = bindings.find(bindingId);
        if (found.isEmpty()) {
            return false;
        }
        BinBindingsData.Binding binding = found.get();
        ServerLevel overworld = server.overworld();
        BlockPos binPos = BlockPos.of(binding.overworldBinPos());
        if (!isRealityBinPresent(overworld, binding)) {
            return false;
        }

        long transferBurstStartNanos = System.nanoTime();
        String ownerRelation = binding.binOwner() != null && binding.binOwner().equals(traveler.getUUID()) ? "self" : "other";
        String transferRoute = "self".equals(ownerRelation) ? "dustbin_self" : "dustbin_large";
        com.understory.measurement.MeasurementService.of(server).beginTransferBurst(
                traveler, transferRoute, overworld.dimension(), transferBurstStartNanos);
        ServerLevel country = (ServerLevel) traveler.level();
        BlockPos mouthPos = BlockPos.of(binding.mouthPos());
        ReturnFilterPreparation filter = applyReturnFilter(traveler);
        BlockPos target = findAdjacentArrival(overworld, binPos);
        com.understory.measurement.MeasurementService.of(server).noteTransferBurstDestination(traveler, target);
        DimensionTransition transition = new DimensionTransition(
                overworld, Vec3.atBottomCenterOf(target), Vec3.ZERO, traveler.getYRot(), traveler.getXRot(),
                DimensionTransition.PLACE_PORTAL_TICKET);
        PacketDistributor.sendToPlayer(traveler, new com.understory.network.TransferFxPayload(
                TransferFxTimeline.RETURN_OVERWORLD, TransferFxTimeline.RETURN_DURATION_TICKS));
        com.understory.measurement.MeasurementService.of(server).sendSyncMarker(List.of(traveler), "scene_start");
        net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> fromDimension = traveler.level().dimension();
        boolean transferred = traveler.changeDimension(transition) != null;
        if (!transferred) {
            com.understory.measurement.MeasurementService.of(server).cancelTransferBurst(traveler);
            rollbackReturnFilter(traveler, filter);
            return false;
        }
        com.understory.measurement.MeasurementGameplayService.recordTransferExit(
                traveler,
                transferRoute,
                "return_mouth",
                fromDimension,
                ownerRelation);
        placeStrandedItems(country, mouthPos, filter.leftovers());
        com.understory.prologue.PrologueService.onReturned(traveler, "own_mouth");
        return true;
    }

    /** 村の共同箱からの公共フォールバック。現実側着地は共有スポーンの安全な地表で、残置位置は接触した共同箱の足下。 */
    public static boolean enterVillageCommonBin(ServerPlayer traveler, MinecraftServer server, BlockPos sourcePos) {
        if (traveler.isFakePlayer() || !traveler.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return false;
        }
        long transferBurstStartNanos = System.nanoTime();
        ServerLevel country = (ServerLevel) traveler.level();
        ServerLevel overworld = server.overworld();
        com.understory.measurement.MeasurementService.of(server).beginTransferBurst(
                traveler, "joint_bin", overworld.dimension(), transferBurstStartNanos);
        ReturnFilterPreparation filter = applyReturnFilter(traveler);
        BlockPos target = surfaceArrival(overworld, overworld.getSharedSpawnPos());
        com.understory.measurement.MeasurementService.of(server).noteTransferBurstDestination(traveler, target);
        DimensionTransition transition = new DimensionTransition(
                overworld, Vec3.atBottomCenterOf(target), Vec3.ZERO, traveler.getYRot(), traveler.getXRot(),
                DimensionTransition.PLACE_PORTAL_TICKET);
        PacketDistributor.sendToPlayer(traveler, new com.understory.network.TransferFxPayload(
                TransferFxTimeline.RETURN_OVERWORLD, TransferFxTimeline.RETURN_DURATION_TICKS));
        com.understory.measurement.MeasurementService.of(server).sendSyncMarker(List.of(traveler), "scene_start");
        net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> fromDimension = traveler.level().dimension();
        boolean transferred = traveler.changeDimension(transition) != null;
        if (!transferred) {
            com.understory.measurement.MeasurementService.of(server).cancelTransferBurst(traveler);
            rollbackReturnFilter(traveler, filter);
            return false;
        }
        com.understory.measurement.MeasurementGameplayService.recordTransferExit(
                traveler, "joint_bin", "village_common_bin", fromDimension);
        placeStrandedItems(country, sourcePos, filter.leftovers());
        com.understory.prologue.PrologueService.onReturned(traveler, "village_common_bin");
        return true;
    }

    private record ReturnFilterPreparation(
            List<ItemStack> inventoryBefore,
            List<ItemStack> enderChestBefore,
            List<ItemStack> leftovers) {
    }

    private static ReturnFilterPreparation applyReturnFilter(ServerPlayer traveler) {
        // カーソル上の品やクラフト欄は通常インベントリに入らないため、先に画面を閉じて所持品へ戻す。
        traveler.closeContainer();
        List<ItemStack> inventoryBefore = snapshotContainer(traveler.getInventory());
        List<ItemStack> enderChestBefore = snapshotContainer(traveler.getEnderChestInventory());
        java.util.function.Predicate<ItemStack> registered = stack ->
                com.understory.registry.SalvageRegistryService.isRegistered(traveler, stack);
        List<ItemStack> leftovers = new ArrayList<>(CarryFilter.applyReturnFilter(traveler.getInventory(), registered).leftovers());
        leftovers.addAll(CarryFilter.applyReturnFilter(traveler.getEnderChestInventory(), registered).leftovers());
        return new ReturnFilterPreparation(inventoryBefore, enderChestBefore, List.copyOf(leftovers));
    }

    private static void rollbackReturnFilter(ServerPlayer traveler, ReturnFilterPreparation filter) {
        restoreContainer(traveler.getInventory(), filter.inventoryBefore());
        restoreContainer(traveler.getEnderChestInventory(), filter.enderChestBefore());
    }

    private static List<ItemStack> snapshotContainer(net.minecraft.world.Container container) {
        List<ItemStack> snapshot = new ArrayList<>();
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            snapshot.add(container.getItem(slot).copy());
        }
        return snapshot;
    }

    private static void restoreContainer(net.minecraft.world.Container container, List<ItemStack> snapshot) {
        for (int slot = 0; slot < container.getContainerSize() && slot < snapshot.size(); slot++) {
            container.setItem(slot, snapshot.get(slot).copy());
        }
    }

    /** 復路で弾かれた品を口の足下の残置キャッシュへ入れる。置けない異常地形だけ期限なし物品へ退かす。 */
    private static void placeStrandedItems(ServerLevel level, BlockPos sourcePos, List<ItemStack> leftovers) {
        if (leftovers.isEmpty()) {
            return;
        }
        level.getChunkSource().getChunk(sourcePos.getX() >> 4, sourcePos.getZ() >> 4, true);
        Optional<BlockPos> cachePos = findStrandedCachePosition(level, sourcePos);
        if (cachePos.isPresent()) {
            BlockPos pos = cachePos.get();
            if (!level.getBlockState(pos).is(UnderstoryBlocks.STRANDED_ITEMS.get())) {
                level.setBlock(pos, UnderstoryBlocks.STRANDED_ITEMS.get().defaultBlockState(), 3);
            }
            if (level.getBlockEntity(pos) instanceof StrandedItemsBlockEntity stranded) {
                List<ItemStack> overflow = stranded.addItems(leftovers);
                overflow.forEach(stack -> com.understory.itemcache.PersistentItemCaches.spawnForever(level, pos, stack));
                return;
            }
        }
        leftovers.forEach(stack -> com.understory.itemcache.PersistentItemCaches.spawnForever(level, sourcePos, stack));
    }

    private static Optional<BlockPos> findStrandedCachePosition(ServerLevel level, BlockPos sourcePos) {
        for (int radius = 1; radius <= 3; radius++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                            continue;
                        }
                        BlockPos candidate = sourcePos.offset(dx, dy, dz);
                        if (level.getBlockState(candidate).is(UnderstoryBlocks.STRANDED_ITEMS.get())) {
                            return Optional.of(candidate);
                        }
                    }
                }
            }
        }
        for (int radius = 1; radius <= 3; radius++) {
            for (int dy = 0; dy >= -1; dy--) {
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                            continue;
                        }
                        BlockPos candidate = sourcePos.offset(dx, dy, dz);
                        if (isInsideWorld(level, candidate)
                                && (level.isEmptyBlock(candidate) || level.getBlockState(candidate).canBeReplaced())) {
                            return Optional.of(candidate);
                        }
                    }
                }
            }
        }
        for (int radius = 1; radius <= 3; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                        continue;
                    }
                    BlockPos candidate = sourcePos.offset(dx, 1, dz);
                    if (isInsideWorld(level, candidate) && level.isEmptyBlock(candidate)) {
                        return Optional.of(candidate);
                    }
                }
            }
        }
        return Optional.empty();
    }

    /**
     * プレイヤーが稼働中の個人帰還路（現実側の箱と国側の口が両方残る紐付）を1つでも持つか。
     * 紐付が無い（異物経由の到着・未クラフト）場合も false——TX-00-NOMI01⑦のフォールバック誘導は
     * 「箱が無い」全状態（喪失・未所有）を対象にする正典なので、区別は発火側で扱わずここでは稼働のみを見る。
     */
    public static boolean hasWorkingPersonalReturnPath(ServerPlayer traveler, MinecraftServer server) {
        BinBindingsData bindings = server.overworld().getDataStorage().computeIfAbsent(BinBindingsData.factory(), "understory_bin_bindings");
        java.util.List<BinBindingsData.Binding> own = bindings.findByOwner(traveler.getUUID());
        if (own.isEmpty()) {
            return false;
        }
        ServerLevel overworld = server.overworld();
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (country == null) {
            return false;
        }
        for (BinBindingsData.Binding binding : own) {
            boolean mouthPresent = binding.mouthPos() != 0
                    && country.getBlockState(BlockPos.of(binding.mouthPos())).is(UnderstoryBlocks.RETURN_MOUTH.get());
            if (mouthPresent && isRealityBinPresent(overworld, binding)) {
                return true;
            }
        }
        return false;
    }

    /** スプリント1の現実側箱の生存判定——同じ所有者の L2 が同じ座標にあること。 */
    public static boolean isRealityBinPresent(ServerLevel overworld, BinBindingsData.Binding binding) {
        BlockPos binPos = BlockPos.of(binding.overworldBinPos());
        overworld.getChunkSource().getChunk(binPos.getX() >> 4, binPos.getZ() >> 4, true);
        if (!overworld.getBlockState(binPos).is(UnderstoryBlocks.L2_TRASH_BIN.get())) {
            return false;
        }
        return overworld.getBlockEntity(binPos) instanceof L2TrashBinBlockEntity bin
                && bin.ownerUuid().map(binding.binOwner()::equals).orElse(false);
    }

    private static Optional<Integer> materializeMouth(ServerLevel country, BinBindingsData bindings, UUID binOwner, BlockPos overworldBinPos, BlockPos mouthPos) {
        Optional<BinBindingsData.Binding> existing = bindings.findByBin(binOwner, overworldBinPos.asLong());
        boolean alreadyThere = country.getBlockState(mouthPos).is(UnderstoryBlocks.RETURN_MOUTH.get());
        if (!alreadyThere && !country.setBlock(mouthPos, UnderstoryBlocks.RETURN_MOUTH.get().defaultBlockState(), 3)) {
            return Optional.empty();
        }
        BinBindingsData.MouthOpenResult opened = bindings.openOrReuseMouth(binOwner, overworldBinPos.asLong(), mouthPos.asLong());

        // 先に台帳を新しい口へ付け替えてから旧ブロックを畳む。逆順だと onRemove が
        // 再利用中のレコードを一度閉じてしまい、冪等な付け替えが閉塞/再開の往復になる。
        if (existing.isPresent() && existing.get().mouthPos() != mouthPos.asLong()) {
            BlockPos oldPos = BlockPos.of(existing.get().mouthPos());
            country.getChunkSource().getChunk(oldPos.getX() >> 4, oldPos.getZ() >> 4, true);
            if (country.getBlockState(oldPos).is(UnderstoryBlocks.RETURN_MOUTH.get())) {
                country.removeBlock(oldPos, false);
            }
        }
        return Optional.of(opened.id());
    }

    /** 着弾者と重ならない隣接位置を探す。床・2ブロック分の空間がある場所を優先する。 */
    private static Optional<BlockPos> findMouthPlacement(ServerLevel level, BlockPos landing, long reusableMouthPos) {
        for (int radius = 1; radius <= 3; radius++) {
            for (int dy = 0; dy <= 1; dy++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                            continue;
                        }
                        BlockPos candidate = landing.offset(dx, dy, dz);
                        if (hasStandingSpace(level, candidate, reusableMouthPos)) {
                            return Optional.of(candidate);
                        }
                    }
                }
            }
        }
        // 床の条件だけでは置けない洞窟・増築済み捨て場でも、既存ブロックは壊さず空気だけを使う。
        for (int radius = 1; radius <= 4; radius++) {
            for (int dy = 0; dy <= 2; dy++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                            continue;
                        }
                        BlockPos candidate = landing.offset(dx, dy, dz);
                        if (isInsideWorld(level, candidate)
                                && (level.isEmptyBlock(candidate) || isReusableMouthAt(level, candidate, reusableMouthPos))
                                && hasReusableMouthHeadroom(level, candidate, reusableMouthPos)) {
                            return Optional.of(candidate);
                        }
                    }
                }
            }
        }
        return Optional.empty();
    }

    /** 村共同箱の現実側着地点。水上や別の箱の中へ直接落とさず、立てる地表を優先する。 */
    private static BlockPos surfaceArrival(ServerLevel level, BlockPos base) {
        // まず高さ表どおりの地表だけを広く探す。最初の列を下へ掘って洞窟へ入るより、
        // 隣の安全な地表を選ぶ方が帰還として自然なため、浅い探索は地表がない時だけにする。
        for (int scanDepth = 0; scanDepth <= 6; scanDepth += 6) {
            for (int radius = 0; radius <= 16; radius++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                            continue;
                        }
                        int x = base.getX() + dx;
                        int z = base.getZ() + dz;
                        level.getChunkSource().getChunk(x >> 4, z >> 4, true);
                        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                        BlockPos candidate = findColumnArrival(level, x, z, y + 1, scanDepth);
                        if (candidate != null) {
                            return candidate;
                        }
                    }
                }
            }
        }
        return surfacePos(level, base);
    }

    private static BlockPos findColumnArrival(ServerLevel level, int x, int z, int startY, int scanDepth) {
        int top = Math.min(startY, level.getMaxBuildHeight() - 2);
        int bottom = Math.max(level.getMinBuildHeight() + 2, top - scanDepth);
        for (int y = top; y >= bottom; y--) {
            BlockPos candidate = new BlockPos(x, y, z);
            if (hasStandingSpace(level, candidate)) {
                return candidate;
            }
        }
        return null;
    }

    /** 元の箱と重ならない帰還位置。接触進入での即時往復ループを防ぐ。 */
    private static BlockPos findAdjacentArrival(ServerLevel level, BlockPos center) {
        level.getChunkSource().getChunk(center.getX() >> 4, center.getZ() >> 4, true);
        for (int radius = 1; radius <= 3; radius++) {
            for (int dy = 0; dy <= 1; dy++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                            continue;
                        }
                        BlockPos candidate = center.offset(dx, dy, dz);
                        if (hasStandingSpace(level, candidate)) {
                            return candidate;
                        }
                    }
                }
            }
        }
        return surfaceArrival(level, center.offset(1, 0, 0));
    }

    private static boolean hasStandingSpace(ServerLevel level, BlockPos pos, long reusableMouthPos) {
        return isInsideWorld(level, pos)
                && (level.isEmptyBlock(pos) || isReusableMouthAt(level, pos, reusableMouthPos))
                && hasReusableMouthHeadroom(level, pos, reusableMouthPos)
                && hasFloor(level, pos);
    }

    /** 人サイズ転移ブロックは上半分の当たり用ブロックを伴う。既存の口を再利用する時だけ、その上半分を空地扱いする。 */
    private static boolean hasReusableMouthHeadroom(ServerLevel level, BlockPos pos, long reusableMouthPos) {
        if (level.isEmptyBlock(pos.above())) {
            return true;
        }
        BlockState above = level.getBlockState(pos.above());
        return isReusableMouthAt(level, pos, reusableMouthPos)
                && above.is(UnderstoryBlocks.RETURN_MOUTH.get())
                && above.getValue(com.understory.trashbin.PassageBlock.HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER;
    }

    private static boolean isReusableMouthAt(ServerLevel level, BlockPos pos, long reusableMouthPos) {
        return pos.asLong() == reusableMouthPos
                && level.getBlockState(pos).is(UnderstoryBlocks.RETURN_MOUTH.get());
    }

    private static boolean hasStandingSpace(ServerLevel level, BlockPos pos) {
        return isInsideWorld(level, pos)
                && level.isEmptyBlock(pos)
                && level.isEmptyBlock(pos.above())
                && hasFloor(level, pos);
    }

    private static boolean hasFloor(ServerLevel level, BlockPos pos) {
        BlockState floor = level.getBlockState(pos.below());
        return !floor.getCollisionShape(level, pos.below()).isEmpty()
                && floor.getFluidState().isEmpty();
    }

    private static boolean isInsideWorld(ServerLevel level, BlockPos pos) {
        return pos.getY() > level.getMinBuildHeight()
                && pos.getY() + 1 < level.getMaxBuildHeight()
                && level.getWorldBorder().isWithinBounds(pos);
    }

    /**
     * リスポーン出現先の解決（57-U2-Q7 の優先順位——T-U2-05e の4セル表）。
     * ①自分の捨て場（生成済みなら村の有無に関わらず）→③漂着浜の共同堆積。
     * ②村は③が常時成立するため厳格適用では到達不能（カード表の注記どおり）。
     */
    public static BlockPos resolveRespawn(MinecraftServer server, UUID playerUuid) {
        return DiscardSiteService.resolveRespawnBase(server, playerUuid);
    }

    /** 57-U2-Q7のリスポーン地点種別。DeathRespawnServiceと計測が同じ判定を二重実装しないための正本。 */
    public static String resolveRespawnPointKind(MinecraftServer server, UUID playerUuid) {
        if (DiscardSiteService.isSiteGenerated(server, playerUuid)) {
            return "own_discard";
        }
        return DiscardSiteService.sharedData(server).villageEstablished() ? "village" : "beach_common";
    }

    /** リスポーンの実着地点。生成済み捨て場は区画内、村/共同堆積はアンカー周辺の立てる地表へ置く。 */
    public static BlockPos resolveRespawnArrival(MinecraftServer server, UUID playerUuid) {
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (country == null) {
            return server.overworld().getSharedSpawnPos();
        }
        BlockPos base = resolveRespawn(server, playerUuid);
        if (DiscardSiteService.isSiteGenerated(server, playerUuid)) {
            return DiscardSiteService.resolveSiteArrival(country, base);
        }
        return surfaceArrival(country, base);
    }
}
