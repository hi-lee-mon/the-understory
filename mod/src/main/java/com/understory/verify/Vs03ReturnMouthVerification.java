package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.block.UnderstoryBlocks;
import com.understory.discard.DiscardSiteService;
import com.understory.item.UnderstoryItems;
import com.understory.transfer.BinBindingsData;
import com.understory.transfer.TransferSafetyService;
import com.understory.transfer.TransferService;
import com.understory.transfer.VillageCommonBinService;
import com.understory.trashbin.L2TrashBinBlockEntity;
import com.understory.world.SharedWorldStateData;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** VS-03 自動検証——国側の口の物理生成・帰還・閉塞・不通化・村共同箱。 */
public final class Vs03ReturnMouthVerification {
    private static final BlockPos BIN_A = new BlockPos(6100, 80, 6100);
    private static final BlockPos BIN_B = new BlockPos(6104, 80, 6100);
    private static final BlockPos BIN_OFFLINE = new BlockPos(6108, 80, 6100);
    private static final BlockPos CLOSE_A = new BlockPos(6120, 100, 6100);
    private static final BlockPos CLOSE_B = new BlockPos(6122, 100, 6100);
    private static final BlockPos CLOSE_C = new BlockPos(6130, 100, 6100);
    private static final List<BlockPos> OVERWORLD_POSITIONS = List.of(BIN_A, BIN_B, BIN_OFFLINE);
    private static final List<BlockPos> COUNTRY_POSITIONS = List.of(
            CLOSE_A, CLOSE_B, CLOSE_C, CLOSE_C.east(), CLOSE_C.west(), CLOSE_C.west().west());

    private Vs03ReturnMouthVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs03verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        ServerLevel overworld = server.overworld();
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        VerificationChecker check = new VerificationChecker("VS-03", VerificationChecker.Style.LABEL_THEN_STATUS_INFO);
        Set<BlockPos> createdCountryBlocks = new LinkedHashSet<>();
        Map<BlockPos, Snapshot> overworldSnapshots = snapshotBinSites(overworld);
        Map<BlockPos, Snapshot> countrySnapshots = snapshotCountryTestColumns(country);
        List<ServerPlayer> players = new ArrayList<>();
        List<Path> temporaryPlayerFiles = new ArrayList<>();
        BinBindingsData bindings = overworld.getDataStorage()
                .computeIfAbsent(BinBindingsData.factory(), "understory_bin_bindings");
        CompoundTag bindingsBefore = new CompoundTag();
        bindings.save(bindingsBefore, overworld.registryAccess());
        SharedWorldStateData shared = DiscardSiteService.sharedData(server);
        CompoundTag sharedBefore = new CompoundTag();
        shared.save(sharedBefore, server.registryAccess());

        try {
            Method checkInsideBlocks = net.minecraft.world.entity.Entity.class.getDeclaredMethod("checkInsideBlocks");
            checkInsideBlocks.setAccessible(true);

            ServerPlayer owner = VerificationPlayers.realPlayer(overworld, "vs03_owner");
            ServerPlayer second = VerificationPlayers.realPlayer(overworld, "vs03_second");
            ServerPlayer offlineIntruder = VerificationPlayers.realPlayer(overworld, "vs03_offline_intruder");
            players.addAll(List.of(owner, second, offlineIntruder));
            players.stream()
                    .map(player -> server.getWorldPath(LevelResource.PLAYER_STATS_DIR).resolve(player.getUUID() + ".json"))
                    .forEach(temporaryPlayerFiles::add);
            players.stream()
                    .map(player -> server.getWorldPath(LevelResource.PLAYER_ADVANCEMENTS_DIR).resolve(player.getUUID() + ".json"))
                    .forEach(temporaryPlayerFiles::add);

            for (BlockPos pos : OVERWORLD_POSITIONS) {
                prepareBinSite(overworld, pos);
            }
            for (BlockPos pos : COUNTRY_POSITIONS) {
                prepareAirColumn(country, pos);
            }

            verifyCommonBin(check, country);
            verifyBindingPersistence(check, overworld);
            verifyRoundTripAndIdempotence(check, overworld, country, bindings, owner, checkInsideBlocks, createdCountryBlocks, temporaryPlayerFiles);
            verifyMultipleBins(check, overworld, bindings, owner, second, checkInsideBlocks, createdCountryBlocks);
            verifyClosurePaths(check, overworld, country, bindings, owner, second, checkInsideBlocks);
            verifyRealityMissingAndCommonBin(check, overworld, country, bindings, owner, second, checkInsideBlocks);
            verifyOfflineOwnerResolution(check, overworld, bindings, offlineIntruder, checkInsideBlocks, temporaryPlayerFiles, createdCountryBlocks);
            verifyLandingSafety(check, overworld, players);
        } catch (Exception e) {
            check.expect(false, "検証で例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-03] verification exception", e);
        } finally {
            for (ServerPlayer player : players) {
                player.discard();
            }
            createdCountryBlocks.forEach(pos -> country.removeBlock(pos, false));
            restoreSnapshots(overworld, overworldSnapshots);
            restoreSnapshots(country, countrySnapshots);
            bindings.restoreFrom(bindingsBefore, overworld.registryAccess());
            shared.restoreFrom(sharedBefore, server.registryAccess());
            for (Path path : temporaryPlayerFiles) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException e) {
                    TheUnderstory.LOGGER.warn("[VS-03] 検証用プレイヤーファイルを削除できませんでした: {}", path, e);
                }
            }
        }

        TheUnderstory.LOGGER.info("[VS-03] verification end: pass={} fail={}", check.pass, check.fail);
        if (Boolean.parseBoolean(System.getProperty("understory.vs03halt", "true"))) {
            VerificationChecker.haltServerIfGloballyEnabled(server);
        }
    }

    private static void verifyCommonBin(VerificationChecker check, ServerLevel country) {
        BlockPos anchor = VillageCommonBinService.anchorPos();
        boolean placed = country.getBlockState(anchor).is(UnderstoryBlocks.VILLAGE_COMMON_BIN.get());
        check.expect(placed, "村共同箱が配置表アンカーへ最小実体として登録・配置される");
    }

    private static void verifyBindingPersistence(VerificationChecker check, ServerLevel level) {
        BinBindingsData data = BinBindingsData.create();
        int id = data.openOrReuseMouth(UUID.randomUUID(), BIN_A.asLong(), 12345L).id();
        CompoundTag tag = new CompoundTag();
        data.save(tag, level.registryAccess());
        BinBindingsData loaded = BinBindingsData.load(tag, level.registryAccess());
        boolean persisted = loaded.find(id).isPresent() && loaded.all().size() == 1;
        check.expect(persisted, "開いた口の紐付がSavedDataの保存/読込で失われない");
    }

    private static void verifyRoundTripAndIdempotence(
            VerificationChecker check,
            ServerLevel overworld,
            ServerLevel country,
            BinBindingsData bindings,
            ServerPlayer owner,
            Method checkInsideBlocks,
            Set<BlockPos> createdCountryBlocks,
            List<Path> temporaryPlayerFiles) throws ReflectiveOperationException, IOException {
        placeL2(overworld, BIN_A, owner.getUUID());
        int recordsBefore = bindings.all().size();
        moveAndContact(owner, BIN_A, checkInsideBlocks);
        var first = bindings.findByBin(owner.getUUID(), BIN_A.asLong());
        boolean outbound = owner.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)
                && first.map(binding -> country.getBlockState(BlockPos.of(binding.mouthPos())).is(UnderstoryBlocks.RETURN_MOUTH.get())
                        && horizontalDistance(BlockPos.of(binding.mouthPos()), owner.blockPosition()) >= 0.9)
                .orElse(false)
                && bindings.all().size() == recordsBefore + 1;
        check.expect(outbound, "往路転移で着弾点の隣に口ブロックが物理生成され1対1で紐付く");
        first.ifPresent(binding -> createdCountryBlocks.add(BlockPos.of(binding.mouthPos())));
        if (first.isEmpty()) {
            return;
        }

        BlockPos mouthPos = BlockPos.of(first.get().mouthPos());
        moveAndContact(owner, mouthPos, checkInsideBlocks);
        boolean returned = owner.level().dimension().equals(Level.OVERWORLD)
                && !owner.blockPosition().equals(BIN_A)
                && horizontalDistance(owner.blockPosition(), BIN_A) <= 4.0;
        check.expect(returned, "開通した口に入ると元の現実側の箱の隣へ帰還する");

        moveAndContact(owner, BIN_A, checkInsideBlocks);
        var repeated = bindings.findByBin(owner.getUUID(), BIN_A.asLong());
        boolean idempotent = owner.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)
                && repeated.map(binding -> binding.id() == first.get().id()
                        && binding.mouthPos() == first.get().mouthPos()).orElse(false)
                && bindings.all().size() == recordsBefore + 1
                && country.getBlockState(BlockPos.of(repeated.orElseThrow().mouthPos())).is(UnderstoryBlocks.RETURN_MOUTH.get());
        repeated.ifPresent(binding -> createdCountryBlocks.add(BlockPos.of(binding.mouthPos())));
        check.expect(idempotent, "同一箱での往復反復では口も台帳レコードも増えない");
        if (repeated.isEmpty()) {
            return;
        }

        // 同じ着弾点では動かさない一方、捨て場生成後の新しい着弾点へは同じレコードのまま移し直す。
        moveAndContact(owner, BlockPos.of(repeated.get().mouthPos()), checkInsideBlocks);
        BlockPos assigned = DiscardSiteService.assignSite(overworld.getServer(), owner.getUUID());
        temporaryPlayerFiles.add(writeOfflineGenerated(overworld.getServer(), owner.getUUID()));
        moveAndContact(owner, BIN_A, checkInsideBlocks);
        var relocated = bindings.findByBin(owner.getUUID(), BIN_A.asLong());
        boolean movedToLatestLanding = relocated.map(binding -> binding.id() == first.get().id()
                        && binding.mouthPos() != first.get().mouthPos()
                        && horizontalDistance(BlockPos.of(binding.mouthPos()), assigned) <= 6.0
                        && !country.getBlockState(mouthPos).is(UnderstoryBlocks.RETURN_MOUTH.get())
                        && country.getBlockState(BlockPos.of(binding.mouthPos())).is(UnderstoryBlocks.RETURN_MOUTH.get()))
                .orElse(false)
                && bindings.all().size() == recordsBefore + 1;
        relocated.ifPresent(binding -> createdCountryBlocks.add(BlockPos.of(binding.mouthPos())));
        check.expect(movedToLatestLanding, "同一箱の開いた口は最新の着弾点へ同じレコードで移し直される");
    }

    private static void verifyMultipleBins(
            VerificationChecker check,
            ServerLevel overworld,
            BinBindingsData bindings,
            ServerPlayer owner,
            ServerPlayer second,
            Method checkInsideBlocks,
            Set<BlockPos> createdCountryBlocks) throws ReflectiveOperationException {
        placeL2(overworld, BIN_B, owner.getUUID());
        int recordsBefore = bindings.all().size();
        List<Integer> openIdsBefore = bindings.all().stream()
                .map(BinBindingsData.Binding::id)
                .toList();
        moveAndContact(second, BIN_B, checkInsideBlocks);
        var secondBinding = bindings.findByBin(owner.getUUID(), BIN_B.asLong());
        boolean multiple = secondBinding.map(binding -> !openIdsBefore.contains(binding.id())
                        && openIdsBefore.stream().allMatch(id -> bindings.find(id).isPresent())
                        && countryHasMouth(overworld.getServer(), binding)
                        && bindings.all().size() == recordsBefore + 1)
                .orElse(false);
        secondBinding.ifPresent(binding -> createdCountryBlocks.add(BlockPos.of(binding.mouthPos())));
        check.expect(multiple, "複数の別箱で転移した場合だけ複数の開いた口が並ぶ");
        if (secondBinding.isPresent()) {
            moveAndContact(second, BlockPos.of(secondBinding.get().mouthPos()), checkInsideBlocks);
            boolean correctReturn = second.level().dimension().equals(Level.OVERWORLD)
                    && horizontalDistance(second.blockPosition(), BIN_B) <= 4.0
                    && horizontalDistance(second.blockPosition(), BIN_B) < horizontalDistance(second.blockPosition(), BIN_A);
            check.expect(correctReturn, "複数口はそれぞれ対応する正しい現実側の箱へ帰す");
            moveAndContact(second, BIN_B, checkInsideBlocks);
        }
    }

    private static void verifyClosurePaths(
            VerificationChecker check,
            ServerLevel overworld,
            ServerLevel country,
            BinBindingsData bindings,
            ServerPlayer owner,
            ServerPlayer second,
            Method checkInsideBlocks) throws ReflectiveOperationException {
        int recordsBefore = bindings.all().size();
        // (a) プレイヤー破壊＋アイテム化——残滓は落ちるが口は閉じ、再転移できない。
        var recovered = bindings.openOrReuseMouth(owner.getUUID(), BIN_A.asLong(), CLOSE_A.asLong());
        country.setBlock(CLOSE_A, UnderstoryBlocks.RETURN_MOUTH.get().defaultBlockState(), 3);
        BlockState state = country.getBlockState(CLOSE_A);
        List<ItemStack> drops = Block.getDrops(state, country, CLOSE_A, null);
        country.destroyBlock(CLOSE_A, true);
        List<ItemEntity> droppedRemnants = country.getEntitiesOfClass(ItemEntity.class, new AABB(CLOSE_A).inflate(2.0))
                .stream()
                .filter(entity -> entity.getItem().is(UnderstoryItems.CLOSED_MOUTH.get()))
                .toList();
        boolean remnantDrop = drops.stream().anyMatch(stack -> stack.is(UnderstoryItems.CLOSED_MOUTH.get()))
                && drops.stream().noneMatch(stack -> stack.is(UnderstoryItems.L2_TRASH_BIN_ITEM.get()))
                && !(UnderstoryItems.CLOSED_MOUTH.get() instanceof BlockItem)
                && !droppedRemnants.isEmpty();
        droppedRemnants.forEach(ItemEntity::discard);
        moveAndContact(second, CLOSE_A, checkInsideBlocks);
        boolean recoveryClosed = remnantDrop
                && bindings.find(recovered.id()).isEmpty()
                && second.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        check.expect(recoveryClosed, "口の回収で残滓は落ちるが口は閉じ再転移もL2複製もできない");

        // (b) 非回収破壊。
        var destroyed = bindings.openOrReuseMouth(owner.getUUID(), BIN_A.asLong(), CLOSE_B.asLong());
        country.setBlock(CLOSE_B, UnderstoryBlocks.RETURN_MOUTH.get().defaultBlockState(), 3);
        country.destroyBlock(CLOSE_B, false);
        boolean destructionClosed = bindings.find(destroyed.id()).isEmpty();
        check.expect(destructionClosed, "口の非回収破壊でも閉塞する");

        // (c) 実ピストン移動——ブロックがずれても紐付は本来位置のままなので、移動先の残滓は機能しない。
        var moved = bindings.openOrReuseMouth(owner.getUUID(), BIN_A.asLong(), CLOSE_C.asLong());
        country.setBlock(CLOSE_C, UnderstoryBlocks.RETURN_MOUTH.get().defaultBlockState(), 3);
        BlockPos pistonPos = CLOSE_C.west();
        country.setBlock(pistonPos.west(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
        country.setBlock(pistonPos, Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST), 3);
        country.getBlockState(pistonPos).triggerEvent(country, pistonPos, 0, Direction.EAST.get3DDataValue());
        if (country.getBlockEntity(CLOSE_C.east()) instanceof PistonMovingBlockEntity moving) {
            moving.finalTick();
        }
        if (country.getBlockEntity(CLOSE_C) instanceof PistonMovingBlockEntity sourceHead) {
            sourceHead.finalTick();
        }
        boolean physicallyMoved = !country.getBlockState(CLOSE_C).is(UnderstoryBlocks.RETURN_MOUTH.get())
                && country.getBlockState(CLOSE_C.east()).is(UnderstoryBlocks.RETURN_MOUTH.get());
        moveAndContact(second, CLOSE_C.east(), checkInsideBlocks);
        boolean movingClosed = physicallyMoved
                && bindings.find(moved.id()).isEmpty()
                && second.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        check.expect(movingClosed, "口の持ち去り/実ピストン移動で閉塞し移動先の残滓は機能しない");
        check.expect(bindings.all().size() <= recordsBefore, "閉塞と再開を繰り返しても同一箱の台帳レコードは増えない");
    }

    private static void verifyRealityMissingAndCommonBin(
            VerificationChecker check,
            ServerLevel overworld,
            ServerLevel country,
            BinBindingsData bindings,
            ServerPlayer owner,
            ServerPlayer second,
            Method checkInsideBlocks) throws ReflectiveOperationException {
        var binding = bindings.findByBin(owner.getUUID(), BIN_B.asLong());
        if (binding.isEmpty()) {
            check.expect(false, "不通化検証の前提となる口が開いている");
            return;
        }
        overworld.destroyBlock(BIN_B, false);
        BlockPos mouthPos = BlockPos.of(binding.get().mouthPos());
        moveAndContact(second, mouthPos, checkInsideBlocks);
        boolean blocked = second.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)
                && bindings.find(binding.get().id()).isPresent();
        check.expect(blocked, "現実側の箱消失時は口が開いたまま不通になり自動リダイレクトしない");

        moveAndContact(second, VillageCommonBinService.anchorPos(), checkInsideBlocks);
        BlockPos arrival = second.blockPosition();
        boolean commonReturn = second.level().dimension().equals(Level.OVERWORLD)
                && horizontalDistance(arrival, overworld.getSharedSpawnPos()) < 40.0
                && overworld.isEmptyBlock(arrival)
                && overworld.isEmptyBlock(arrival.above())
                && !overworld.isEmptyBlock(arrival.below())
                && overworld.getFluidState(arrival.below()).isEmpty();
        check.expect(commonReturn, "不通の後でも村共同箱から現実の共有スポーン側へ帰還できる");
    }

    private static void verifyOfflineOwnerResolution(
            VerificationChecker check,
            ServerLevel overworld,
            BinBindingsData bindings,
            ServerPlayer intruder,
            Method checkInsideBlocks,
            List<Path> temporaryPlayerFiles,
            Set<BlockPos> createdCountryBlocks) throws IOException, ReflectiveOperationException {
        UUID offlineOwner = UUID.randomUUID();
        BlockPos assigned = DiscardSiteService.assignSite(overworld.getServer(), offlineOwner);
        temporaryPlayerFiles.add(writeOfflineGenerated(overworld.getServer(), offlineOwner));
        placeL2(overworld, BIN_OFFLINE, offlineOwner);
        moveAndContact(intruder, BIN_OFFLINE, checkInsideBlocks);
        var binding = bindings.findByBin(offlineOwner, BIN_OFFLINE.asLong());
        boolean resolved = binding.map(value -> {
                    BlockPos mouth = BlockPos.of(value.mouthPos());
                    return horizontalDistance(mouth, assigned) <= 6.0
                            && horizontalDistance(mouth, DiscardSiteService.resolveDriftBeachAnchor("landing_point")) > 20.0;
                }).orElse(false)
                && intruder.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        binding.ifPresent(value -> createdCountryBlocks.add(BlockPos.of(value.mouthPos())));
        check.expect(resolved, "所有者オフラインでもplayerdataの生成状態から他人の箱の着弾先を解決する");
    }

    private static void placeL2(ServerLevel level, BlockPos pos, UUID owner) {
        level.setBlock(pos, UnderstoryBlocks.L2_TRASH_BIN.get().defaultBlockState(), 3);
        if (level.getBlockEntity(pos) instanceof L2TrashBinBlockEntity bin) {
            bin.setOwner(owner, "vs03-owner");
        }
    }

    private record Snapshot(BlockState state, CompoundTag entityTag) {
    }

    private static Map<BlockPos, Snapshot> snapshotBinSites(ServerLevel level) {
        Map<BlockPos, Snapshot> snapshots = new LinkedHashMap<>();
        for (BlockPos center : OVERWORLD_POSITIONS) {
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    for (int dy = -1; dy <= 2; dy++) {
                        BlockPos pos = center.offset(dx, dy, dz);
                        snapshots.put(pos, snapshot(level, pos));
                    }
                }
            }
        }
        return snapshots;
    }

    private static Map<BlockPos, Snapshot> snapshotCountryTestColumns(ServerLevel level) {
        Map<BlockPos, Snapshot> snapshots = new LinkedHashMap<>();
        for (BlockPos center : COUNTRY_POSITIONS) {
            for (int dy = -1; dy <= 2; dy++) {
                BlockPos pos = center.offset(0, dy, 0);
                snapshots.put(pos, snapshot(level, pos));
            }
        }
        return snapshots;
    }

    private static Snapshot snapshot(ServerLevel level, BlockPos pos) {
        level.getChunkSource().getChunk(pos.getX() >> 4, pos.getZ() >> 4, true);
        var entity = level.getBlockEntity(pos);
        return new Snapshot(level.getBlockState(pos), entity != null ? entity.saveCustomOnly(level.registryAccess()) : null);
    }

    private static void restoreSnapshots(ServerLevel level, Map<BlockPos, Snapshot> snapshots) {
        for (Map.Entry<BlockPos, Snapshot> entry : snapshots.entrySet()) {
            level.setBlock(entry.getKey(), entry.getValue().state(), 3);
            var restored = level.getBlockEntity(entry.getKey());
            if (restored != null && entry.getValue().entityTag() != null) {
                restored.loadCustomOnly(entry.getValue().entityTag(), level.registryAccess());
            }
        }
    }

    private static void prepareBinSite(ServerLevel level, BlockPos pos) {
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                level.setBlock(pos.offset(dx, -1, dz), Blocks.COARSE_DIRT.defaultBlockState(), 3);
                for (int dy = 0; dy <= 2; dy++) {
                    level.setBlock(pos.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
    }

    private static void prepareAirColumn(ServerLevel level, BlockPos pos) {
        for (int dy = -1; dy <= 2; dy++) {
            level.setBlock(pos.offset(0, dy, 0), Blocks.AIR.defaultBlockState(), 3);
        }
    }

    private static boolean countryHasMouth(MinecraftServer server, BinBindingsData.Binding binding) {
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        return country != null && country.getBlockState(BlockPos.of(binding.mouthPos())).is(UnderstoryBlocks.RETURN_MOUTH.get());
    }

    private static void moveAndContact(ServerPlayer player, BlockPos pos, Method checkInsideBlocks) throws ReflectiveOperationException {
        player.setPos(pos.getX() + 0.5, pos.getY() + 0.1, pos.getZ() + 0.5);
        checkInsideBlocks.invoke(player);
    }

    private static Path writeOfflineGenerated(MinecraftServer server, UUID owner) throws IOException {
        Path path = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(owner + ".dat");
        Files.createDirectories(path.getParent());
        CompoundTag root = new CompoundTag();
        CompoundTag attachments = new CompoundTag();
        PlayerDiscards data = PlayerDiscards.EMPTY.withDiscardSiteGenerated(true).withExpansionStage(1);
        Tag encoded = PlayerDiscards.CODEC.encodeStart(NbtOps.INSTANCE, data).result()
                .orElseThrow(() -> new IllegalStateException("個別層の NBT エンコードに失敗しました"));
        attachments.put("understory:player_discards", encoded);
        root.put("neoforge:attachments", attachments);
        NbtIo.writeCompressed(root, path);
        return path;
    }

    /**
     * 転移着地後の安全検査（Issue #581）——頭部が窒息材へ埋まったplayerは近傍の安全な空きへ再配置され、
     * 埋まっていないplayerは動かされない。検証harnessから同期実行できるようcheckAndRelocateを直接呼ぶ。
     */
    private static void verifyLandingSafety(VerificationChecker check, ServerLevel overworld, List<ServerPlayer> players) {
        BlockPos spot = new BlockPos(6120, 80, 6120);
        Map<BlockPos, Snapshot> snapshots = new LinkedHashMap<>();
        ServerPlayer victim = VerificationPlayers.realPlayer(overworld, "vs03_safety_victim");
        ServerPlayer freeStanding = VerificationPlayers.realPlayer(overworld, "vs03_safety_free");
        players.add(victim);
        players.add(freeStanding);
        try {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    for (int dy = -1; dy <= 3; dy++) {
                        BlockPos pos = spot.offset(dx, dy, dz);
                        snapshots.put(pos, snapshot(overworld, pos));
                        overworld.setBlock(pos, dy == -1
                                ? Blocks.COARSE_DIRT.defaultBlockState()
                                : Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }
            victim.setPos(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5);
            // 頭部（眼の高さが入るブロック＝足元+1）を窒息材で埋める
            BlockPos headBlock = spot.above();
            overworld.setBlock(headBlock, Blocks.STONE.defaultBlockState(), 3);
            boolean relocated = TransferSafetyService.checkAndRelocate(victim, overworld, spot, "vs03_test");
            net.minecraft.core.BlockPos eyeAfter = net.minecraft.core.BlockPos.containing(
                    victim.getX(), victim.getEyeY(), victim.getZ());
            boolean headFreeAfter = !overworld.getBlockState(eyeAfter).isSuffocating(overworld, eyeAfter);
            check.expect(relocated && headFreeAfter,
                    "転移着地で頭部が窒息材に埋まったplayerは安全な空きへ再配置される（#581）");

            freeStanding.setPos(spot.getX() + 1.5, spot.getY(), spot.getZ() + 1.5);
            double freeX = freeStanding.getX();
            boolean falsePositive = TransferSafetyService.checkAndRelocate(freeStanding, overworld, spot, "vs03_test");
            check.expect(!falsePositive && freeStanding.getX() == freeX,
                    "頭部の空いているplayerは着地安全検査で動かされない（#581）");

            // 頭の端だけの埋没（眼の中心は空気・隣接ブロックへ食い込み）でも救出されること——
            // vanillaは眼の周囲 幅×0.8 の範囲で窒息判定するため、中心だけ見るとこの症例を逃す（PR #583 Review指摘）
            overworld.setBlock(headBlock, Blocks.AIR.defaultBlockState(), 3);
            BlockPos edgeStone = new BlockPos(spot.getX() + 1, spot.getY() + 1, spot.getZ());
            overworld.setBlock(edgeStone, Blocks.STONE.defaultBlockState(), 3);
            victim.setPos(spot.getX() + 0.85, spot.getY(), spot.getZ() + 0.5);
            boolean edgeRelocated = TransferSafetyService.checkAndRelocate(victim, overworld, spot, "vs03_test");
            check.expect(edgeRelocated,
                    "眼の中心が空気でも頭の端が窒息材へ食い込むplayerは救出される（#581）");
            overworld.setBlock(edgeStone, Blocks.AIR.defaultBlockState(), 3);

            // 溶岩床の真上は救出先に選ばれないこと——溶岩も「空気でないブロック」なので、
            // 流体を床として認めると救出直後に焼死する（PR #583 Review指摘）
            BlockPos lavaSpot = new BlockPos(spot.getX() + 16, spot.getY(), spot.getZ());
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    for (int dy = -1; dy <= 3; dy++) {
                        BlockPos pos = lavaSpot.offset(dx, dy, dz);
                        snapshots.put(pos, snapshot(overworld, pos));
                        overworld.setBlock(pos, dy == -1
                                ? Blocks.LAVA.defaultBlockState()
                                : Blocks.AIR.defaultBlockState(), 3);
                    }
                }
            }
            BlockPos solidTile = lavaSpot.offset(2, -1, 2);
            overworld.setBlock(solidTile, Blocks.COARSE_DIRT.defaultBlockState(), 3);
            victim.setPos(lavaSpot.getX() + 0.5, lavaSpot.getY(), lavaSpot.getZ() + 0.5);
            overworld.setBlock(lavaSpot.above(), Blocks.STONE.defaultBlockState(), 3);
            boolean lavaRelocated = TransferSafetyService.checkAndRelocate(victim, overworld, lavaSpot, "vs03_test");
            BlockPos feetBelow = BlockPos.containing(victim.getX(), victim.getY() - 1.0, victim.getZ());
            boolean onSolidFloor = overworld.getBlockState(feetBelow).is(Blocks.COARSE_DIRT)
                    && overworld.getBlockState(feetBelow).getFluidState().isEmpty();
            check.expect(lavaRelocated && onSolidFloor,
                    "救出先に溶岩の真上は選ばれず流体でない固体床へ再配置される（#581）");
        } finally {
            for (Map.Entry<BlockPos, Snapshot> entry : snapshots.entrySet()) {
                overworld.setBlock(entry.getKey(), entry.getValue().state(), 3);
            }
        }
    }

    private static double horizontalDistance(BlockPos a, BlockPos b) {
        int dx = a.getX() - b.getX();
        int dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

}
