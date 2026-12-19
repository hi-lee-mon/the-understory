package com.understory.verify;

import com.mojang.authlib.GameProfile;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.PlayerPrologueState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.block.UnderstoryBlocks;
import com.understory.discard.DiscardHeapService;
import com.understory.discard.OriginDeliveryData;
import com.understory.discard.OriginDeliveryService;
import com.understory.encounter.EncounterStateMachine;
import com.understory.encounter.MolderMassService;
import com.understory.encounter.MoonWolfData;
import com.understory.encounter.MoonWolfService;
import com.understory.encounter.SmallEncounterData;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.salvage.SalvagePickupService;
import com.understory.trashbin.L1TrashBinBlockEntity;
import com.understory.trashbin.L2TrashBinBlockEntity;
import com.understory.trashbin.L1TrashBinService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WritableBookContent;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * VS-18 検証ハーネス——由来物スナップショット、章アフィニティ配達、返却状態、記憶上限を確認する。
 * 実行：-Dunderstory.vs18verify=true
 */
public final class Vs18OriginDeliveryVerification {
    private static final UUID OWNER = UUID.fromString("58185818-5818-4518-8518-581858185818");
    private static final UUID VISITOR = UUID.fromString("58195819-5819-4519-8519-581958195819");
    private static final BlockPos BIN_POS = new BlockPos(5300, 200, 5300);
    private static final BlockPos MEMORY_BIN_POS = new BlockPos(5304, 200, 5300);
    private static final BlockPos OVERSIZE_BIN_POS = new BlockPos(5308, 200, 5300);
    private static final BlockPos L2_BIN_POS = new BlockPos(5312, 200, 5300);

    private Vs18OriginDeliveryVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs18verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        VerificationTickScheduler.schedule(server, 5, () -> new Run(server).start());
    }

    private static final class Run {
        private final MinecraftServer server;
        private final ServerLevel overworld;
        private final ServerLevel country;
        private final VerificationChecker check = new VerificationChecker("VS-18", VerificationChecker.Style.LABEL_THEN_STATUS_INFO);
        private ServerPlayer owner;
        private ServerPlayer visitor;
        private PlayerDiscards ownerBefore;
        private PlayerDiscards visitorBefore;
        private OriginDeliveryData deliveries;
        private ContentPlacementData placements;
        private CompoundTag deliveriesBefore;
        private CompoundTag placementsBefore;
        private final java.util.Map<BlockPos, BlockState> binStatesBefore = new java.util.LinkedHashMap<>();
        private final java.util.Map<BlockPos, CompoundTag> binTagsBefore = new java.util.LinkedHashMap<>();
        private final java.util.Map<Long, Boolean> forcedDeliveryChunksBefore = new java.util.HashMap<>();
        private String memoryDeviceKey;
        private String oversizeDeviceKey;
        private Path ownerPlayerDataPath;
        private byte[] ownerPlayerDataBefore;

        private Run(MinecraftServer server) {
            this.server = server;
            this.overworld = server.overworld();
            this.country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        }

        private void start() {
            try {
                prepare();
                schedule(4, () -> {
                    performInitialDiscards();
                    schedule(10, this::verifyInitialDelivery);
                });
            } catch (Exception e) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-18] 検証の開始で例外: FAIL", e);
                finish();
            }
        }

        private void prepare() throws IOException {
            if (country == null) {
                throw new IllegalStateException("The Understory 次元がありません");
            }
            deliveries = OriginDeliveryService.deliveryData(server);
            placements = ContentPlacementService.placementData(server);
            deliveriesBefore = new CompoundTag();
            deliveries.save(deliveriesBefore, server.registryAccess());
            placementsBefore = new CompoundTag();
            placements.save(placementsBefore, server.registryAccess());
            for (BlockPos pos : List.of(BIN_POS, MEMORY_BIN_POS, OVERSIZE_BIN_POS, L2_BIN_POS)) {
                binStatesBefore.put(pos, overworld.getBlockState(pos));
                binTagsBefore.put(pos, overworld.getBlockEntity(pos) != null
                        ? overworld.getBlockEntity(pos).saveCustomOnly(overworld.registryAccess())
                        : null);
            }

            owner = FakePlayerFactory.get(overworld, new GameProfile(OWNER, "vs18_owner"));
            visitor = FakePlayerFactory.get(overworld, new GameProfile(VISITOR, "vs18_visitor"));
            ownerPlayerDataPath = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(OWNER + ".dat");
            ownerPlayerDataBefore = Files.exists(ownerPlayerDataPath) ? Files.readAllBytes(ownerPlayerDataPath) : null;
            Files.deleteIfExists(ownerPlayerDataPath);
            ownerBefore = owner.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
            visitorBefore = visitor.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
            owner.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), PlayerDiscards.EMPTY);
            visitor.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), PlayerDiscards.EMPTY);
            deliveries.clearOwnerRecords(OWNER);
            placements.clearPlacementPrefixForVerification("origin_delivery:" + OWNER + ":");
            discardStaleOwnerEntities();
            placeBin(BIN_POS, false);
            placeBin(MEMORY_BIN_POS, false);
            placeBin(OVERSIZE_BIN_POS, false);
            placeL2Bin(L2_BIN_POS);
        }

        private void performInitialDiscards() {
            useBin(BIN_POS, named(Items.WHEAT_SEEDS, 1, "呼び水の種"));
            useBin(BIN_POS, named(Items.WHEAT_SEEDS, 1, "畑の種"));
            useBin(BIN_POS, named(Items.STONE, 1, "庭の石"));
        }

        private void verifyInitialDelivery() {
            try {
                int synced = OriginDeliveryService.syncNow(server);
                check.expect(synced >= 3, "所有者オフラインでも共有未配達キューから配達実体を再構成できる");

                List<OriginDeliveryData.DeliveryRecord> rows = ownerRows().stream().limit(3).toList();
                boolean destinations = rows.size() == 3
                        && OriginDeliveryService.DESTINATION_STAGNATION.equals(rows.get(0).destination)
                        && rows.get(0).invitationBait
                        && OriginDeliveryService.DESTINATION_ORCHARD.equals(rows.get(1).destination)
                        && !rows.get(1).invitationBait
                        && OriginDeliveryService.DESTINATION_PATH_CORNER.equals(rows.get(2).destination);
                check.expect(destinations, "呼び水だけ淀み待機、種は果樹園、非合致は径の隅へ分かれる");

                boolean positions = rows.size() == 3
                        && near(rows.get(0), -5, 55, 6)
                        && near(rows.get(1), 286, 33, 9)
                        && near(rows.get(2), 260, 50, 9);
                check.expect(positions, "配達実体が淀み・果樹園・径の隅の各アンカーへ着地する");

                List<SalvageObjectEntity> entities = OriginDeliveryService.materializedForTest(OWNER);
                boolean shared = entities.size() >= 3
                        && entities.stream().allMatch(entity -> SalvageObjectData.SHARED_ORIGIN.equals(entity.layer())
                                && entity.broadcastToPlayer(owner)
                                && entity.broadcastToPlayer(visitor));
                check.expect(shared, "同じ由来物実体が全員に見える");

                List<PlayerDiscards.DiscardRecord> history = owner.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).discardHistory();
                boolean referenceIds = history.size() >= 3
                        && rows.size() == 3
                        && rows.stream().allMatch(row -> history.stream().anyMatch(discard -> row.id.equals(discard.deliveryId())));
                check.expect(referenceIds, "個人層には実体でなく投入履歴と配達参照IDだけが残る");

                boolean originKept = entities.stream()
                        .map(SalvageObjectEntity::carriedItem)
                        .map(stack -> stack.get(UnderstoryDataComponents.ORIGIN.get()))
                        .allMatch(origin -> origin != null
                                && origin.ownerUuid().map(OWNER::equals).orElse(false)
                                && "vs18_owner".equals(origin.ownerName()));
                check.expect(originKept, "由来札の所有者情報がスナップショットから実体へ保持される");

                verifySaveRoundtrip(rows);
                verifyPickupAndReconstruction(rows);
            } catch (Exception e) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-18] 初期配達検証で例外: FAIL", e);
                finish();
            }
        }

        private void verifySaveRoundtrip(List<OriginDeliveryData.DeliveryRecord> rows) {
            CompoundTag saved = new CompoundTag();
            deliveries.save(saved, server.registryAccess());
            OriginDeliveryData loaded = OriginDeliveryData.load(saved, server.registryAccess());
            boolean roundtrip = rows.size() == 3
                    && rows.stream().allMatch(row -> loaded.record(row.id)
                            .map(copy -> copy.destination.equals(row.destination)
                                    && copy.itemTag.equals(row.itemTag)
                                    && OWNER.equals(copy.ownerUuid))
                            .orElse(false));
            check.expect(roundtrip, "由来物スナップショットが共有層の保存往復で失われない");
        }

        private void verifyPickupAndReconstruction(List<OriginDeliveryData.DeliveryRecord> rows) {
            if (rows.size() < 3) {
                check.expect(false, "拾得検証に必要な3件の配達が揃う");
                finish();
                return;
            }
            OriginDeliveryData.DeliveryRecord orchard = rows.get(1);
            OriginDeliveryData.DeliveryRecord path = rows.get(2);
            SalvageObjectEntity orchardEntity = entityFor(orchard);
            SalvageObjectEntity pathEntity = entityFor(path);
            boolean pickedByOwner = orchardEntity != null && SalvagePickupService.tryPickup(owner, orchardEntity);
            ItemStack ownerStack = inventoryStack(owner, orchard.placementId());
            boolean ownerReturned = pickedByOwner
                    && "returned_to_owner".equals(ownerStack.get(UnderstoryDataComponents.ORIGIN_DELIVERY_STATE.get()))
                    && deliveries.record(orchard.id).map(record -> OriginDeliveryData.STATUS_RETURNED_TO_OWNER.equals(record.status)).orElse(false)
                    && placements.placementIdsWithPrefix(orchard.placementId()).isEmpty()
                    && OriginDeliveryService.isTerminalPlacement(server, orchard.placementId());
            check.expect(ownerReturned, "所有者が拾うと由来を保ったまま所有者へ戻った状態がcompact archiveへ保存されplacement terminal行は残らない");

            boolean pickedByVisitor = pathEntity != null && SalvagePickupService.tryPickup(visitor, pathEntity);
            ItemStack visitorStack = inventoryStack(visitor, path.placementId());
            OriginData origin = visitorStack.get(UnderstoryDataComponents.ORIGIN.get());
            boolean heldForReturn = pickedByVisitor
                    && origin != null
                    && origin.ownerUuid().map(OWNER::equals).orElse(false)
                    && "held_for_return".equals(visitorStack.get(UnderstoryDataComponents.ORIGIN_DELIVERY_STATE.get()))
                    && deliveries.record(path.id).map(record -> OriginDeliveryData.STATUS_HELD_FOR_RETURN.equals(record.status)
                            && VISITOR.equals(record.heldBy)).orElse(false)
                    && placements.placementIdsWithPrefix(path.placementId()).isEmpty()
                    && OriginDeliveryService.isTerminalPlacement(server, path.placementId());
            check.expect(heldForReturn, "他人が拾っても由来が残り届ける/返す状態がcompact archiveへ保存されplacement terminal行は残らない");

            OriginDeliveryService.syncNow(server);
            boolean noRespawn = entityFor(path) == null && entityFor(orchard) == null;
            check.expect(noRespawn, "拾われた由来物はplacement行を失ってもcompact archiveの終端で再湧きしない");

            SalvageObjectEntity bait = entityFor(rows.get(0));
            String baitPlacement = bait != null ? bait.placementId() : "";
            if (bait != null) {
                bait.discard();
            }
            OriginDeliveryService.syncNow(server);
            SalvageObjectEntity reconstructed = entityFor(rows.get(0));
            boolean reconstructedOnce = reconstructed != null
                    && baitPlacement.equals(reconstructed.placementId())
                    && !reconstructed.isRemoved();
            check.expect(reconstructedOnce, "保存された共有スナップショットだけから欠けた配達実体を再構成できる");

            int rowsBeforeRediscard = ownerRows().size();
            useBin(BIN_POS, visitor, visitorStack.copy());
            OriginDeliveryData.DeliveryRecord redelivered = ownerRows().stream()
                    .max(Comparator.comparingInt(row -> row.sequence))
                    .orElse(null);
            boolean rediscardKeepsOrigin = redelivered != null
                    && ownerRows().size() == rowsBeforeRediscard + 1
                    && OWNER.equals(redelivered.ownerUuid)
                    && ItemStack.parse(country.registryAccess(), redelivered.itemTag.copy())
                            .map(stack -> !stack.has(UnderstoryDataComponents.ORIGIN_DELIVERY_STATE.get())
                                    && !stack.has(UnderstoryDataComponents.SALVAGE_OBJECT.get()))
                            .orElse(false);
            check.expect(rediscardKeepsOrigin, "拾われた由来物を他人が再投棄しても元の由来だけが残り返却状態と旧配置IDは持ち越さない");

            schedule(2, this::verifyMemoryLimitsAndDefense);
        }

        private void verifyMemoryLimitsAndDefense() {
            try {
                boolean capacityValues = OriginDeliveryService.memoryCapacity("l1", false) == 64
                        && OriginDeliveryService.memoryCapacity("l1", true) == 128
                        && OriginDeliveryService.memoryCapacity("l2", false) == 256
                        && OriginDeliveryService.memoryCapacity("l2", true) == 512;
                check.expect(capacityValues, "L1/L2・名づけ版の個別記憶上限が正典値になる");

                memoryDeviceKey = OriginDeliveryService.deviceKey(overworld, MEMORY_BIN_POS, "l1");
                String seedId = seedMemory(memoryDeviceKey, "l1", 64, false);
                useBin(MEMORY_BIN_POS, named(Items.STONE, 1, "新しい石"));
                PlayerDiscards.DiscardRecord partial = lastDiscard();
                OriginDeliveryData.DeliveryRecord seeded = deliveries.record(seedId).orElse(null);
                OriginDeliveryData.DeliveryRecord firstNew = latestMemoryRow(memoryDeviceKey, seedId);
                boolean unitDegrade = partial.deliveryOverflowCount() == 0
                        && seeded != null
                        && firstNew != null
                        && firstNew.memoryCount == 1
                        && seeded.memoryCount == 64
                        && seeded.activeMemoryCount == 63
                        && seeded.degradedCount == 1
                        && seeded.itemTag.getInt("count") == 63
                        && deliveries.countForDevice(memoryDeviceKey) == 64;
                check.expect(unitDegrade, "64個入りrecordは新しい1個のために全個消えず必要な1個だけdegradeする");

                useBin(MEMORY_BIN_POS, named(Items.STONE, 64, "さらに新しい石"));
                OriginDeliveryData.DeliveryRecord seededAfterCascade = deliveries.record(seedId).orElse(null);
                OriginDeliveryData.DeliveryRecord firstNewAfterCascade = firstNew == null ? null : deliveries.record(firstNew.id).orElse(null);
                OriginDeliveryData.DeliveryRecord newest = latestMemoryRow(memoryDeviceKey, seedId);
                boolean oldestFirst = seededAfterCascade != null
                        && firstNewAfterCascade != null
                        && newest != null
                        && newest.memoryCount == 64
                        && OriginDeliveryData.STATUS_DEGRADED.equals(seededAfterCascade.status)
                        && seededAfterCascade.degradedCount == 64
                        && OriginDeliveryData.STATUS_DEGRADED.equals(firstNewAfterCascade.status)
                        && firstNewAfterCascade.degradedCount == 1
                        && deliveries.countForDevice(memoryDeviceKey) == 64;
                check.expect(oldestFirst, "容量超過では古いactive memoryから順に個数単位でdegradeし新しい物を流れへ残す");

                if (newest != null) {
                    deliveries.markPicked(newest.id, OWNER, true);
                }
                check.expect(deliveries.countForDevice(memoryDeviceKey) == 0,
                        "custodyへ進んだrecordは装置容量を占有しない");

                String protectedSeedId = seedMemory(memoryDeviceKey, "l1", 64, true);
                int rowsBeforeProtected = ownerRows().size();
                useBin(MEMORY_BIN_POS, named(Items.STONE, 1, "保護で溢れる石"));
                boolean protectedBait = lastDiscard().deliveryOverflowCount() == 1
                        && ownerRows().size() == rowsBeforeProtected
                        && deliveries.countForDevice(memoryDeviceKey) == 64
                        && deliveries.record(protectedSeedId).map(row -> row.activeMemoryCount == 64 && row.degradedCount == 0).orElse(false);
                check.expect(protectedBait, "序章完了前のinvitationBaitはdegradeされず新規分だけ集約漂着へ落ちる");

                if (overworld.getBlockEntity(MEMORY_BIN_POS) instanceof L1TrashBinBlockEntity memoryBin) {
                    memoryBin.setNamedDevice(true);
                }
                useBin(MEMORY_BIN_POS, named(Items.STONE, 64, "名づけ装置へ入る石"));
                boolean namedCapacityDoubled = lastDiscard().deliveryOverflowCount() == 0
                        && latestMemoryRow(memoryDeviceKey, protectedSeedId) != null
                        && deliveries.countForDevice(memoryDeviceKey) == 128;
                check.expect(namedCapacityDoubled, "名づけ版L1は保護中64個を残したまま128個まで個別記憶へ入る");

                writeOwnerPrologueCompleted();
                useBin(MEMORY_BIN_POS, named(Items.STONE, 1, "序章完了後の石"));
                OriginDeliveryData.DeliveryRecord unprotectedBait = deliveries.record(protectedSeedId).orElse(null);
                boolean completedBaitCanDegrade = unprotectedBait != null
                        && unprotectedBait.activeMemoryCount == 63
                        && unprotectedBait.degradedCount == 1
                        && lastDiscard().deliveryOverflowCount() == 0;
                check.expect(completedBaitCanDegrade, "序章完了後のinvitationBaitは通常active memoryとしてdegradeされる");

                String encounterDeviceKey = "vs18_encounter_device";
                String coreSeedId = seedMemory(encounterDeviceKey, "l1", 64, false);
                OriginDeliveryData.DeliveryRecord coreSeed = deliveries.record(coreSeedId).orElse(null);
                if (coreSeed != null) {
                    coreSeed.destination = OriginDeliveryService.DESTINATION_STAGNATION;
                    deliveries.put(coreSeed);
                }
                SmallEncounterData encounter = MolderMassService.data(server);
                CompoundTag encounterBefore = encounter.save(new CompoundTag(), server.registryAccess());
                OriginDeliveryService.EnqueueResult coreProtectedResult;
                OriginDeliveryService.EnqueueResult pickupLockedResult;
                try {
                    encounter.resetForTest();
                    encounter.selectDeliveryCore(coreSeedId);
                    encounter.transition(EncounterStateMachine.Phase.WAITING);
                    coreProtectedResult = OriginDeliveryService.enqueue(
                            owner, encounterDeviceKey, "l1", false, new ItemStack(Items.STONE, 1), false, server.overworld().getGameTime());
                    encounter.resetForTest();
                    pickupLockedResult = OriginDeliveryService.enqueue(
                            owner, encounterDeviceKey, "l1", false, new ItemStack(Items.STONE, 1), false, server.overworld().getGameTime());
                } finally {
                    encounter.restoreFrom(encounterBefore, server.registryAccess());
                }
                boolean activeCoreProtected = coreProtectedResult.overflowCount() == 1
                        && coreProtectedResult.individualCount() == 0
                        && deliveries.record(coreSeedId).map(row -> row.activeMemoryCount == 64 && row.degradedCount == 0).orElse(false);
                boolean pickupLockedProtected = pickupLockedResult.overflowCount() == 1
                        && pickupLockedResult.individualCount() == 0
                        && deliveries.record(coreSeedId).map(row -> row.activeMemoryCount == 64 && row.degradedCount == 0).orElse(false);
                check.expect(activeCoreProtected && pickupLockedProtected,
                        "active core参照中またはpickup lockedの遭遇コアはdegradeされない");

                String arenaDeviceKey = "vs18_arena_device";
                String arenaSeedId = seedMemory(arenaDeviceKey, "l1", 64, false);
                OriginDeliveryData.DeliveryRecord arenaSeed = deliveries.record(arenaSeedId).orElse(null);
                if (arenaSeed != null) {
                    arenaSeed.hasPosition = true;
                    arenaSeed.position = MoonWolfService.arenaCenter().asLong();
                    deliveries.put(arenaSeed);
                }
                MoonWolfData wolfData = MoonWolfService.data(server);
                MoonWolfData.CombatState wolfStateBefore = wolfData.state();
                wolfData.state(MoonWolfData.CombatState.ENGAGED);
                OriginDeliveryService.EnqueueResult arenaProtectedResult = OriginDeliveryService.enqueue(
                        owner, arenaDeviceKey, "l1", false, new ItemStack(Items.STONE, 1), false, server.overworld().getGameTime());
                boolean arenaProtected = arenaProtectedResult.overflowCount() == 1
                        && arenaProtectedResult.individualCount() == 0
                        && deliveries.record(arenaSeedId).map(row -> row.activeMemoryCount == 64 && row.degradedCount == 0).orElse(false);
                wolfData.state(wolfStateBefore);
                OriginDeliveryService.EnqueueResult arenaUnprotectedResult = OriginDeliveryService.enqueue(
                        owner, arenaDeviceKey, "l1", false, new ItemStack(Items.STONE, 1), false, server.overworld().getGameTime());
                boolean arenaUnprotectedAfterCombat = arenaUnprotectedResult.individualCount() == 1
                        && deliveries.record(arenaSeedId).map(row -> row.activeMemoryCount == 63 && row.degradedCount == 1).orElse(false);
                check.expect(arenaProtected && arenaUnprotectedAfterCombat,
                        "月欠狼の進行中に拾得抑止される領域のactive memoryはdegradeされず戦闘後は通常扱いへ戻る");

                String l2Key = OriginDeliveryService.deviceKey(overworld, L2_BIN_POS, "l2");
                List<String> l2SeedIds = new ArrayList<>();
                for (int i = 0; i < 4; i++) {
                    l2SeedIds.add(seedMemory(l2Key, "l2", 64, false));
                }
                useBin(L2_BIN_POS, named(Items.STONE, 2, "大きな箱の石"));
                OriginDeliveryData.DeliveryRecord oldestL2Seed = deliveries.record(l2SeedIds.get(0)).orElse(null);
                OriginDeliveryData.DeliveryRecord l2New = ownerRows().stream()
                        .filter(row -> l2Key.equals(row.deviceKey))
                        .filter(row -> !l2SeedIds.contains(row.id))
                        .findFirst()
                        .orElse(null);
                boolean l2PartialDegrade = lastDiscard().deliveryOverflowCount() == 0
                        && oldestL2Seed != null
                        && oldestL2Seed.activeMemoryCount == 62
                        && oldestL2Seed.degradedCount == 2
                        && l2SeedIds.stream().skip(1)
                                .map(id -> deliveries.record(id).orElse(null))
                                .allMatch(row -> row != null && row.activeMemoryCount == 64 && row.degradedCount == 0)
                        && l2New != null
                        && l2New.memoryCount == 2
                        && deliveries.countForDevice(l2Key) == 256;
                check.expect(l2PartialDegrade, "L2でも古いactive memoryから必要な2個だけdegradeし新規投入は個別記憶へ入る");

                verifyMaterializedDegradation();
            } catch (Exception e) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-18] 記憶上限検証で例外: FAIL", e);
                finish();
            }
        }

        private void verifyMaterializedDegradation() {
            oversizeDeviceKey = OriginDeliveryService.deviceKey(overworld, OVERSIZE_BIN_POS, "l1");
            int rowsBefore = ownerRows().size();
            useBin(OVERSIZE_BIN_POS, named(Items.STONE, 64, "実体化される石"));
            OriginDeliveryData.DeliveryRecord materializedRow = latestMemoryRow(oversizeDeviceKey, "");
            check.expect(materializedRow != null && ownerRows().size() == rowsBefore + 1,
                    "degrade実体検証の64個recordを作れる");
            if (materializedRow == null) {
                finishMemoryVerification();
                return;
            }
            OriginDeliveryService.syncNow(server);
            SalvageObjectEntity materialized = entityFor(materializedRow);
            boolean initiallyMaterialized = materialized != null
                    && materialized.carriedItem().getCount() == 64;
            check.expect(initiallyMaterialized, "degrade前の実体化stack countは64になる");

            useBin(OVERSIZE_BIN_POS, named(Items.STONE, 1, "押し出す石"));
            OriginDeliveryService.syncNow(server);
            OriginDeliveryData.DeliveryRecord partially = deliveries.record(materializedRow.id).orElse(null);
            boolean stackReduced = partially != null
                    && partially.activeMemoryCount == 63
                    && materialized != null
                    && !materialized.isRemoved()
                    && materialized.carriedItem().getCount() == 63;
            check.expect(stackReduced, "実体化済みstack countがdegrade量だけ減る");

            if (materialized != null && !materialized.isRemoved()) {
                ItemStack stale = materialized.carriedItem();
                stale.setCount(64);
                materialized.configure(materialized.placementId(), materialized.layer(), materialized.lorePageId(), materialized.targetUuid(), stale);
                boolean picked = SalvagePickupService.tryPickup(owner, materialized);
                ItemStack pickedStack = inventoryStack(owner, materializedRow.placementId());
                check.expect(picked && pickedStack.getCount() == 63,
                        "hiddenに残った過剰stackは拾得時に配達台帳のactive memory量へ補正される");
            } else {
                check.expect(false, "hidden過剰stack補正の対象実体が残る");
            }

            OriginDeliveryData.DeliveryRecord pusherRow = ownerRows().stream()
                    .filter(row -> oversizeDeviceKey.equals(row.deviceKey))
                    .filter(row -> !row.id.equals(materializedRow.id))
                    .filter(row -> OriginDeliveryData.isActiveInFlow(row.status))
                    .min(Comparator.comparingInt(row -> row.sequence))
                    .orElse(null);
            OriginDeliveryService.syncNow(server);
            schedule(1, () -> verifyMaterializedDegradationAfterPusherVisible(pusherRow));
        }

        private void verifyMaterializedDegradationAfterPusherVisible(OriginDeliveryData.DeliveryRecord pusherRow) {
            try {
                SalvageObjectEntity pusherEntity = pusherRow == null ? null : entityFor(pusherRow);
                useBin(OVERSIZE_BIN_POS, named(Items.STONE, 64, "押し切る石"));
                OriginDeliveryData.DeliveryRecord closed = pusherRow == null ? null : deliveries.record(pusherRow.id).orElse(null);
                boolean zeroRemoved = closed != null
                        && OriginDeliveryData.STATUS_DEGRADED.equals(closed.status)
                        && closed.activeMemoryCount == 0
                        && placements.placementIdsWithPrefix(closed.placementId()).isEmpty()
                        && (pusherEntity == null || pusherEntity.isRemoved());
                check.expect(zeroRemoved, "active memoryが0になった実体は残らない"
                        + " status=" + (closed == null ? "null" : closed.status)
                        + " active=" + (closed == null ? "null" : closed.activeMemoryCount)
                        + " placementRows=" + (closed == null ? "null" : placements.placementIdsWithPrefix(closed.placementId()).size())
                        + " entity=" + (pusherEntity == null ? "null" : pusherEntity.isRemoved()));

                OriginDeliveryData.DeliveryRecord hiddenRow = latestMemoryRow(oversizeDeviceKey, "");
                OriginDeliveryService.syncNow(server);
                SalvageObjectEntity hiddenEntity = hiddenRow == null ? null : entityFor(hiddenRow);
                boolean hiddenCountReconciled = false;
                boolean hiddenTerminalRemoved = false;
                if (hiddenRow != null && hiddenEntity != null) {
                    // 台帳だけを直接縮退し、hidden chunkへ残って実体更新を受けられなかった状態を再現する。
                    deliveries.degradeMemory(hiddenRow.id, 1);
                    OriginDeliveryService.reconcileOriginDeliveryEntity(country, hiddenEntity);
                    hiddenCountReconciled = !hiddenEntity.isRemoved()
                            && hiddenEntity.carriedItem().getCount() == hiddenRow.activeMemoryCount - 1;
                    int remaining = deliveries.record(hiddenRow.id).map(row -> row.activeMemoryCount).orElse(0);
                    deliveries.degradeMemory(hiddenRow.id, remaining);
                    OriginDeliveryService.reconcileOriginDeliveryEntity(country, hiddenEntity);
                    hiddenTerminalRemoved = hiddenEntity.isRemoved();
                }
                check.expect(hiddenCountReconciled && hiddenTerminalRemoved,
                        "hidden chunkから戻った実体はjoin/reconcile時にactive量へ合わせ全量degrade済みなら残らない");

                useBin(OVERSIZE_BIN_POS, named(Items.STONE, 64, "custody済みの石"));
                OriginDeliveryData.DeliveryRecord custodyRow = latestMemoryRow(oversizeDeviceKey, "");
                OriginDeliveryService.syncNow(server);
                SalvageObjectEntity custodyEntity = custodyRow == null ? null : entityFor(custodyRow);
                boolean custodyHiddenRemoved = custodyRow != null
                        && custodyEntity != null
                        && deliveries.markPicked(custodyRow.id, VISITOR, false)
                        && OriginDeliveryService.reconcileOriginDeliveryEntity(country, custodyEntity)
                        && custodyEntity.isRemoved();
                check.expect(custodyHiddenRemoved,
                        "hidden chunkへ残った実体はcustody確定後も再表示せずjoin/reconcileで除去する");
                finishMemoryVerification();
            } catch (Exception e) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-18] 実体化degrade検証で例外: FAIL", e);
                finish();
            }
        }

        private void finishMemoryVerification() {
            try {
                verifyAggregateFallback();
                verifyOversizeAndInvalidSnapshot();
            } catch (Exception e) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-18] 集約縮退・不正snapshot検証で例外: FAIL", e);
                finish();
            }
        }

        private void writeOwnerPrologueCompleted() throws IOException {
            CompoundTag root = new CompoundTag();
            CompoundTag attachments = new CompoundTag();
            attachments.put("understory:player_prologue", PlayerPrologueState.EMPTY.complete(
                    "vs18", 1L, false, List.of()).toTag());
            root.put("neoforge:attachments", attachments);
            Files.createDirectories(ownerPlayerDataPath.getParent());
            NbtIo.writeCompressed(root, ownerPlayerDataPath);
        }

        private OriginDeliveryData.DeliveryRecord latestMemoryRow(String deviceKey, String excludedId) {
            return ownerRows().stream()
                    .filter(row -> deviceKey.equals(row.deviceKey))
                    .filter(row -> excludedId == null || excludedId.isEmpty() || !excludedId.equals(row.id))
                    .max(Comparator.comparingInt(row -> row.sequence))
                    .orElse(null);
        }

        private void verifyAggregateFallback() {
            int fiber = DiscardHeapService.aggregateCategoriesForTest(
                            owner.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()),
                            deliveries.degradedAggregateForOwner(OWNER))
                    .getOrDefault("FIBER", 0);
            check.expect(fiber >= 3, "集約漂着へ縮退した由来物とdegrade分は正確な物品列でなく種類×量の景観へ戻る");
        }

        private void verifyOversizeAndInvalidSnapshot() {
            oversizeDeviceKey = OriginDeliveryService.deviceKey(overworld, OVERSIZE_BIN_POS, "l1");
            int recordsBefore = ownerRows().size();
            useBin(OVERSIZE_BIN_POS, oversizedBook());
            PlayerDiscards.DiscardRecord oversized = lastDiscard();
            boolean oversizeFallback = oversized.deliveryOverflowCount() == 1
                    && ownerRows().size() == recordsBefore;
            check.expect(oversizeFallback, "64KiBを超えるNBTスナップショットは保存せず集約漂着へ縮退する");

            OriginDeliveryData.DeliveryRecord corrupt = deliveries.createRecord(OWNER + ":corrupt");
            corrupt.ownerUuid = OWNER;
            corrupt.ownerName = "vs18_owner";
            corrupt.destination = OriginDeliveryService.DESTINATION_PATH_CORNER;
            corrupt.deviceKey = "vs18_corrupt_device";
            corrupt.itemTag = new CompoundTag();
            corrupt.destination = "broken_destination";
            deliveries.put(corrupt);
            OriginDeliveryService.syncNow(server);
            boolean invalidIsolated = deliveries.record(corrupt.id)
                    .map(record -> OriginDeliveryData.STATUS_INVALID.equals(record.status))
                    .orElse(false);
            check.expect(invalidIsolated, "不正スナップショットは1件だけ無効化され台帳やサーバーを壊さない");
            finish();
        }

        private void finish() {
            try {
                for (SalvageObjectEntity entity : OriginDeliveryService.materializedForTest(OWNER)) {
                    entity.discard();
                }
                owner.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), ownerBefore);
                visitor.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), visitorBefore);
                for (BlockPos pos : List.of(BIN_POS, MEMORY_BIN_POS, OVERSIZE_BIN_POS, L2_BIN_POS)) {
                    if (overworld.getBlockEntity(pos) instanceof L1TrashBinBlockEntity bin) {
                        for (int slot = 0; slot < bin.getContainerSize(); slot++) {
                            bin.setItem(slot, ItemStack.EMPTY);
                        }
                    }
                    overworld.setBlock(pos, binStatesBefore.get(pos), 3);
                    CompoundTag tag = binTagsBefore.get(pos);
                    if (tag != null && overworld.getBlockEntity(pos) != null) {
                        overworld.getBlockEntity(pos).loadCustomOnly(tag, overworld.registryAccess());
                    }
                }
                for (java.util.Map.Entry<Long, Boolean> entry : forcedDeliveryChunksBefore.entrySet()) {
                    country.setChunkForced(
                            net.minecraft.world.level.ChunkPos.getX(entry.getKey()),
                            net.minecraft.world.level.ChunkPos.getZ(entry.getKey()),
                            entry.getValue());
                }
                forcedDeliveryChunksBefore.clear();
                placements.restoreFrom(placementsBefore, server.registryAccess());
                deliveries.restoreFrom(deliveriesBefore, server.registryAccess());
                if (ownerPlayerDataPath != null) {
                    if (ownerPlayerDataBefore == null) {
                        Files.deleteIfExists(ownerPlayerDataPath);
                    } else {
                        Files.write(ownerPlayerDataPath, ownerPlayerDataBefore);
                    }
                }
            } catch (Exception e) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-18] 検証状態の復元で例外: FAIL", e);
            }
            TheUnderstory.LOGGER.info("[VS-18] verification end: pass={} fail={}", check.pass, check.fail);
            if (Boolean.parseBoolean(System.getProperty("understory.vs18halt", "true"))) {
                VerificationChecker.haltServerIfGloballyEnabled(server);
            }
        }

        private void discardStaleOwnerEntities() {
            String prefix = "origin_delivery:" + OWNER + ":";
            for (BlockPos anchor : List.of(new BlockPos(286, 66, 33), new BlockPos(260, 67, 50), new BlockPos(-5, 62, 55))) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        int chunkX = (anchor.getX() >> 4) + dx;
                        int chunkZ = (anchor.getZ() >> 4) + dz;
                        long chunkKey = net.minecraft.world.level.ChunkPos.asLong(chunkX, chunkZ);
                        forcedDeliveryChunksBefore.putIfAbsent(chunkKey, country.getForcedChunks().contains(chunkKey));
                        country.setChunkForced(chunkX, chunkZ, true);
                        country.getChunkSource().getChunk(chunkX, chunkZ, true);
                        // 配達実体のdegradeはvisible entity scanで行う。block chunkだけでは
                        // fresh entityがentity sectionへ見えないまま残り、待機修正後の実時間で誤FAILする。
                        country.entityManager.updateChunkStatus(
                                new net.minecraft.world.level.ChunkPos(chunkX, chunkZ),
                                net.minecraft.server.level.FullChunkStatus.ENTITY_TICKING);
                    }
                }
                for (SalvageObjectEntity entity : country.getEntitiesOfClass(SalvageObjectEntity.class, new net.minecraft.world.phys.AABB(anchor).inflate(12.0D))) {
                    if (entity.placementId().startsWith(prefix)) {
                        entity.discard();
                    }
                }
            }
        }

        private void placeBin(BlockPos pos, boolean namedDevice) {
            overworld.setBlock(pos, UnderstoryBlocks.L1_TRASH_BIN.get().defaultBlockState(), 3);
            if (overworld.getBlockEntity(pos) instanceof L1TrashBinBlockEntity bin) {
                bin.setOwner(OWNER, "vs18_owner");
                bin.setNamedDevice(namedDevice);
            }
        }

        private void placeL2Bin(BlockPos pos) {
            overworld.setBlock(pos, UnderstoryBlocks.L2_TRASH_BIN.get().defaultBlockState(), 3);
            if (overworld.getBlockEntity(pos) instanceof L2TrashBinBlockEntity bin) {
                bin.setOwner(OWNER, "vs18_owner");
                bin.setNamedDevice(false);
            }
        }

        private String seedMemory(String deviceKey, String deviceType, int units, boolean invitationBait) {
            OriginDeliveryData.DeliveryRecord record = deliveries.createRecord(OWNER + ":memory_seed");
            record.ownerUuid = OWNER;
            record.ownerName = "vs18_owner";
            record.destination = OriginDeliveryService.DESTINATION_PATH_CORNER;
            record.status = OriginDeliveryData.STATUS_MATERIALIZED;
            record.deviceKey = deviceKey;
            record.deviceType = deviceType;
            record.invitationBait = invitationBait;
            record.memoryCount = units;
            record.activeMemoryCount = units;
            record.itemId = "minecraft:paper";
            ItemStack paper = new ItemStack(Items.PAPER, units);
            if (paper.save(overworld.registryAccess()) instanceof CompoundTag tag) {
                record.itemTag = tag;
            }
            deliveries.put(record);
            return record.id;
        }

        private List<OriginDeliveryData.DeliveryRecord> ownerRows() {
            return deliveries.recordsView().values().stream()
                    .filter(row -> OWNER.equals(row.ownerUuid))
                    .filter(row -> !row.id.contains("memory_seed"))
                    .sorted(Comparator.comparingInt(row -> row.sequence))
                    .toList();
        }

        private boolean near(OriginDeliveryData.DeliveryRecord row, int x, int z, int radius) {
            if (!row.hasPosition) {
                return false;
            }
            BlockPos pos = BlockPos.of(row.position);
            return Math.abs(pos.getX() - x) <= radius && Math.abs(pos.getZ() - z) <= radius;
        }

        private SalvageObjectEntity entityFor(OriginDeliveryData.DeliveryRecord row) {
            for (SalvageObjectEntity entity : OriginDeliveryService.materializedForTest(OWNER)) {
                if (!entity.isRemoved() && row.placementId().equals(entity.placementId())) {
                    return entity;
                }
            }
            return null;
        }

        private ItemStack inventoryStack(ServerPlayer player, String placementId) {
            for (ItemStack stack : player.getInventory().items) {
                SalvageObjectData data = stack.get(UnderstoryDataComponents.SALVAGE_OBJECT.get());
                if (data != null && placementId.equals(data.placementId())) {
                    return stack;
                }
            }
            return ItemStack.EMPTY;
        }

        private PlayerDiscards.DiscardRecord lastDiscard() {
            return owner.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).discardHistory().getLast();
        }

        private void useBin(BlockPos pos, ItemStack held) {
            useBin(pos, owner, held);
        }

        private void useBin(BlockPos pos, ServerPlayer player, ItemStack held) {
            overworld.getBlockState(pos).useItemOn(
                    held,
                    overworld,
                    player,
                    InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
        }

        private ItemStack named(Item item, int count, String name) {
            ItemStack stack = new ItemStack(item, count);
            stack.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal(name));
            return stack;
        }

        private ItemStack oversizedBook() {
            ItemStack stack = new ItemStack(Items.WRITABLE_BOOK, 1);
            List<Filterable<String>> pages = new ArrayList<>();
            String page = "あ".repeat(1024);
            for (int i = 0; i < 100; i++) {
                pages.add(Filterable.passThrough(page));
            }
            stack.set(net.minecraft.core.component.DataComponents.WRITABLE_BOOK_CONTENT, new WritableBookContent(pages));
            return stack;
        }

        private void schedule(int delay, Runnable runnable) {
            VerificationTickScheduler.schedule(server, delay, runnable);
        }
    }

}
