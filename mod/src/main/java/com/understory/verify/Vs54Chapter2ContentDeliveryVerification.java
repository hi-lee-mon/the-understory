package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerChapterStates;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.chapter.ChapterGateService;
import com.understory.chapter.ChapterProgressData;
import com.understory.content.ContentDefinitions;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.UnderstoryContentManager;
import com.understory.discard.ChapterAffinityService;
import com.understory.discard.OriginDeliveryData;
import com.understory.discard.OriginDeliveryService;
import com.understory.item.OriginData;
import com.understory.item.OriginLabel;
import com.understory.item.UnderstoryDataComponents;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.salvage.SalvagePickupService;
import com.understory.village.LootChestService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * VS-54：第2章の個別層配置・宝箱・章アフィニティ配達・未クリアゲート抑制。
 * 実行：-Dunderstory.vs54verify=true
 */
public final class Vs54Chapter2ContentDeliveryVerification {
    private static final String PREFIX = "chapter02/unread_harbor/";
    private static final String CH01 = ChapterProgressData.CHAPTER01_CANONICAL;
    private static final String CH02 = "chapter02_unread_harbor";
    private static final String LOCKED_MESSAGE = "この港の手紙は、まだ読めない";
    private static final UUID OWNER = UUID.fromString("54545454-5454-4545-8454-545454545454");
    private static final UUID VISITOR = UUID.fromString("54555455-5455-4555-8555-545554555455");
    private static final UUID FIRST = UUID.fromString("54565456-5456-4556-8656-545654565456");
    private static final UUID SECOND = UUID.fromString("54575457-5457-4557-8757-545754575457");
    private static final UUID MAIL_OWNER = UUID.fromString("54585458-5458-4558-8858-000000000008");
    private static final UUID FALLBACK_OWNER = UUID.fromString("54595459-5459-4559-8959-545954595459");
    private static final String END1 = "understory:chapter02/unread_harbor/tx02_end01";
    private static final String MATERIAL1 = "understory:chapter02/unread_harbor/unread_letter_1";
    private static final String CHEST = "understory:chapter02/unread_harbor/cargo_mountain_maze_chest";
    private static final String UNREAD_LETTER_FLAVOR = "封は切られていない。差出人の名は読めるが、宛名の端が水で滲んでいる。";
    private static final AABB HARBOR_BOX = new AABB(330.0D, 35.0D, -290.0D, 620.0D, 150.0D, -60.0D);
    private static final TicketType<ChunkPos> LOAD_TEST_TICKET = TicketType.create(
            "understory_vs54_chunk_load", java.util.Comparator.comparingLong(ChunkPos::toLong));

    private Vs54Chapter2ContentDeliveryVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs54verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        server.tell(new TickTask(server.getTickCount() + 1, () -> new Run(server).run()));
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, path);
    }

    private static final class Run {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final VerificationChecker check = new VerificationChecker("VS-54", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
        private final CompoundTag chapterBefore;
        private final CompoundTag placementsBefore;
        private final CompoundTag deliveriesBefore;
        private final Map<BlockPos, VerificationWorld.BlockSnapshot> blockSnapshots = new HashMap<>();
        private final List<ChunkPos> loadTestTickets = new ArrayList<>();
        private SalvageObjectEntity affinityResidual;

        private Run(MinecraftServer server) {
            this.server = server;
            this.level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
            this.chapterBefore = ChapterProgressData.get(server).save(new CompoundTag(), server.registryAccess());
            this.placementsBefore = new CompoundTag();
            ContentPlacementService.placementData(server).save(placementsBefore, server.registryAccess());
            this.deliveriesBefore = new CompoundTag();
            OriginDeliveryService.deliveryData(server).save(deliveriesBefore, server.registryAccess());
        }

        private void run() {
            try {
                if (level == null) {
                    check.expect(false, "国次元がVS-54へ登録される");
                    check.finish("vs54");
                    return;
                }
                verifyStaticDefinitions();
                verifyAffinityDelivery();
                snapshotContentBlocks();
                verifyLockedSuppressionAndResponses();
                verifyMaterializationAndContent();
                restoreState();
            } catch (Exception exception) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-54] 検証で例外: FAIL", exception);
                try {
                    restoreState();
                } catch (Exception restoreFailure) {
                    TheUnderstory.LOGGER.warn("[VS-54] state復元に失敗", restoreFailure);
                }
            }
            check.finish("vs54");
        }

        private void snapshotContentBlocks() {
            for (Map.Entry<ResourceLocation, ContentDefinitions.PlacementDefinition> entry : chapter2Placements()) {
                ContentDefinitions.PlacementDefinition placement = entry.getValue();
                if (!"loot_chest".equals(placement.type()) && !"environment_text".equals(placement.type())) {
                    continue;
                }
                Optional<Position> resolved = ContentPlacementService.resolvePosition(placement);
                if (resolved.isEmpty()) {
                    continue;
                }
                Position pos = resolved.get();
                blockSnapshots.putAll(VerificationWorld.snapshotArea(level, new BlockPos(pos.x(), pos.y() + 1, pos.z()), 1, -1, 2));
            }
        }

        private List<Map.Entry<ResourceLocation, ContentDefinitions.PlacementDefinition>> chapter2Placements() {
            return UnderstoryContentManager.placements().entrySet().stream()
                    .filter(entry -> entry.getKey().getPath().startsWith(PREFIX))
                    .sorted(Map.Entry.comparingByKey())
                    .toList();
        }

        private void verifyStaticDefinitions() {
            List<Map.Entry<ResourceLocation, ContentDefinitions.PlacementDefinition>> rows = chapter2Placements();
            long salvage = rows.stream().filter(row -> "salvage_object".equals(row.getValue().type())).count();
            long environment = rows.stream().filter(row -> "environment_text".equals(row.getValue().type())).count();
            long chests = rows.stream().filter(row -> "loot_chest".equals(row.getValue().type())).count();
            long structures = rows.stream().filter(row -> "structure".equals(row.getValue().type())).count();
            long sealedLetters = rows.stream().filter(row -> "sealed_letter".equals(row.getValue().type())).count();
            check.expect(rows.size() == 81 && salvage == 41 && environment == 17 && chests == 7 && structures == 12 && sealedLetters == 4,
                    "配置表: 構造12・拾得物41・環境文字17・宝箱7・開封手紙4の計81件になる");
            long personalLore = rows.stream()
                    .filter(row -> "salvage_object".equals(row.getValue().type()))
                    .filter(row -> row.getValue().lorePageId().isPresent())
                    .filter(row -> SalvageObjectData.PERSONAL_INSTANCE.equals(row.getValue().layer()))
                    .count();
            check.expect(personalLore == 15, "END01〜04/F01〜F09/F10a/bはpersonal_instanceのlore拾得物15件になる");
            long materials = rows.stream()
                    .filter(row -> "salvage_object".equals(row.getValue().type()))
                    .filter(row -> row.getValue().lorePageId().isEmpty())
                    .filter(row -> SalvageObjectData.PERSONAL_INSTANCE.equals(row.getValue().layer()))
                    .count();
            long treasure = rows.stream()
                    .filter(row -> "salvage_object".equals(row.getValue().type()))
                    .filter(row -> SalvageObjectData.WORLD_UNIQUE.equals(row.getValue().layer()))
                    .count();
            check.expect(materials == 24 && treasure == 2, "素材24点はpersonal_instance、灯台守の私物2点はworld_uniqueになる");
            boolean noF11 = rows.stream().noneMatch(row -> row.getKey().getPath().contains("tx02_f11"));
            boolean noDeliveredLetter = rows.stream()
                    .noneMatch(row -> row.getValue().itemId().endsWith("delivered_letter"));
            check.expect(noF11 && noDeliveredLetter, "F11とdelivered_letterはC2-03の自由探索配置へ混ざらない");
            boolean owners = rows.stream().allMatch(row -> CH02.equals(row.getValue().contentOwner()));
            check.expect(owners, "第2章配置はすべてchapter02_unread_harborをcontent_ownerへ持つ");
            boolean customItems = List.of(
                    "unread_letter", "delivered_letter", "unread_voyage_log", "undelivered_mail_bundle", "unanswered_letter", "lighthouse_keeper_keepsake")
                    .stream().allMatch(name -> BuiltInRegistries.ITEM.containsKey(id(name)));
            check.expect(customItems, "第2章item 6件がregistryへ登録される");
            boolean materialProvenance = rows.stream()
                    .filter(row -> "salvage_object".equals(row.getValue().type()))
                    .filter(row -> row.getValue().itemId().startsWith("understory:"))
                    .allMatch(row -> !expectedFlavor(row.getValue().itemId()).isEmpty()
                            && expectedFlavor(row.getValue().itemId()).equals(row.getValue().flavor())
                            && "origin_object".equals(row.getValue().originType())
                            && "現実".equals(row.getValue().discardedLocation()));
            check.expect(materialProvenance, "素材・束・宝物の定点配置は由来と正典フレーバーを持つ");

            ContentDefinitions.LootTableDefinition standard = UnderstoryContentManager.lootTable(id("chapter02/standard"));
            ContentDefinitions.LootTableDefinition detour = UnderstoryContentManager.lootTable(id("chapter02/detour"));
            check.expect(standard != null && detour != null
                            && standard.fixedSlots().size() == 3
                            && standard.junkSlotMin() == 1 && standard.junkSlotMax() == 2
                            && standard.rareSlot().chance() == 0.15D
                            && detour.rareSlot().chance() == 0.30D,
                    "宝箱loot tableは標準15%/寄り道30%と固定・ガラクタ枠構造を持つ");
            check.expect(standard != null && standard.rareSlot().pool().stream()
                            .mapToInt(ContentDefinitions.LootTableDefinition.RareEntry::weight).sum() == 100
                            && standard.rareSlot().pool().stream().noneMatch(entry -> entry.item().contains("ending")),
                    "宝箱レア枠は正典比率で結末の欠片を含まない");

            var affinity = UnderstoryContentManager.affinityRules();
            var rule = ChapterAffinityService.ruleFor(new ItemStack(Items.WRITTEN_BOOK));
            var destination = affinity.destinations().get(CH02);
            check.expect(rule.isPresent()
                            && CH02.equals(rule.orElseThrow().chapter())
                            && destination != null
                            && OriginDeliveryService.DESTINATION_STAGNATION.equals(destination.fallback())
                            && destination.slots().size() == 8
                            && destination.slots().stream().anyMatch(slot -> "warehouse_rear".equals(slot.id()) && slot.guaranteeFirst())
                            && destination.slots().stream().anyMatch(slot -> "cargo_mountain".equals(slot.id()) && slot.maxPerOwner() == 1),
                    "章アフィニティは本/紙/手紙を第2章の8slotへデータ駆動で送る");
        }

        private void verifyLockedSuppressionAndResponses() {
            resetChapterRecords();
            ContentDefinitions.PlacementDefinition endPlacement = placement(END1);
            Position endPos = ContentPlacementService.resolvePosition(endPlacement).orElseThrow();
            loadChunksAround(endPos);
            check.expect(ChapterGateService.gateState(server, CH02) == ChapterGateService.GateState.LOCKED,
                    "Chapter 1未綴じではChapter 2がlocked");
            for (Map.Entry<ResourceLocation, ContentDefinitions.PlacementDefinition> row : chapter2Placements()) {
                if (!"structure".equals(row.getValue().type())) {
                    continue;
                }
                ContentPlacementService.resolvePosition(row.getValue())
                        .ifPresent(pos -> ContentPlacementService.materialize(level, row.getKey().toString(), row.getValue(), pos));
            }
            List<String> environmentLeaks = chapter2Placements().stream()
                    .filter(row -> "environment_text".equals(row.getValue().type()))
                    .filter(row -> ContentPlacementService.resolvePosition(row.getValue())
                            .map(pos -> ChapterGateService.isContentSuppressed(server, row.getValue().contentOwner(), pos))
                            .orElse(false))
                    .filter(row -> ContentPlacementService.placementData(server).isMaterialized(row.getKey().toString()))
                    .map(row -> row.getKey().toString())
                    .toList();
            check.expect(environmentLeaks.isEmpty(),
                    "locked中に構造物だけ生成してもrepair経路から環境文字がactivateしない leaked=" + environmentLeaks);
            check.expect(!ContentPlacementService.materialize(level, END1, endPlacement, endPos),
                    "locked中はEND拾得物をmaterializeしない");
            check.expect(VerificationWorld.findSalvageObject(level, END1, new AABB(blockPos(endPos)).inflate(3.0D, 3.0D, 3.0D)) == null,
                    "locked中はEND拾得物が残らない");

            ContentDefinitions.PlacementDefinition chestPlacement = placement(CHEST);
            Position chestPos = ContentPlacementService.resolvePosition(chestPlacement).orElseThrow();
            loadChunksAround(chestPos);
            check.expect(!ContentPlacementService.materialize(level, CHEST, chestPlacement, chestPos),
                    "locked中は宝箱をmaterializeしない");

            String autoId = "understory:chapter02/unread_harbor/tx02_f02";
            ContentDefinitions.PlacementDefinition autoPlacement = placement(autoId);
            Position autoPos = ContentPlacementService.resolvePosition(autoPlacement).orElseThrow();
            loadChunksAround(autoPos);
            ContentPlacementService.processPending(server);
            boolean absentWhileLocked = VerificationWorld.findSalvageObject(
                    level, autoId, new AABB(blockPos(autoPos)).inflate(4.0D, 4.0D, 4.0D)) == null;
            bindChapter(CH01);
            ContentPlacementService.processGateWaitingForVerification(server);
            ContentPlacementService.processPending(server);
            SalvageObjectEntity autoActivated = VerificationWorld.findSalvageObject(
                    level, autoId, new AABB(blockPos(autoPos)).inflate(4.0D, 4.0D, 4.0D));
            check.expect(absentWhileLocked && autoActivated != null,
                    "unlock時に読込済chunkのgate待ちcontentが再入場なしでactivateする");

            // 旧saveや検証操作で残った実体/宝箱への応答だけを再現する。materialize自体は上で拒否済み。
            resetChapterRecords();
            bindChapter(CH01);
            ContentPlacementService.materialize(level, END1, endPlacement, endPos);
            ContentPlacementService.materialize(level, CHEST, chestPlacement, chestPos);
            resetChapterRecords();
            ServerPlayer lockedPlayer = VerificationPlayers.realPlayer(level, FIRST, "vs54_locked");
            SalvageObjectEntity residual = VerificationWorld.findSalvageObject(level, END1, new AABB(blockPos(endPos)).inflate(4.0D, 4.0D, 4.0D));
            boolean pickupRejected = residual != null && !SalvagePickupService.tryPickup(lockedPlayer, residual);
            boolean lockedChat = LOCKED_MESSAGE.equals(packets(lockedPlayer).lastSystemChatContent());
            check.expect(pickupRejected && lockedChat,
                    "locked中の残存拾得物は取得拒否と正典応答を返す residual=" + (residual != null)
                            + " rejected=" + pickupRejected + " chat=" + packets(lockedPlayer).lastSystemChatContent());
            boolean affinityRejected = affinityResidual != null && !SalvagePickupService.tryPickup(lockedPlayer, affinityResidual);
            check.expect(affinityRejected && LOCKED_MESSAGE.equals(packets(lockedPlayer).lastSystemChatContent()),
                    "locked中の残存アフィニティ配達物も取得拒否と正典応答を返す residual=" + (affinityResidual != null)
                            + " rejected=" + affinityRejected + " chat=" + packets(lockedPlayer).lastSystemChatContent());
            PlayerChapterStates beforeStates = PlayerChapterStates.get(lockedPlayer);
            LootChestService.openLootChest(lockedPlayer, CHEST);
            check.expect(!PlayerChapterStates.get(lockedPlayer).interactionOpened(CHEST)
                            && LOCKED_MESSAGE.equals(packets(lockedPlayer).lastSystemChatContent())
                            && beforeStates.equals(PlayerChapterStates.get(lockedPlayer)),
                    "locked中の残存宝箱は開封拒否と正典応答を返す");
        }

        private void verifyAffinityDelivery() {
            resetChapterRecords();
            OriginDeliveryData data = OriginDeliveryService.deliveryData(server);
            data.clearOwnerRecords(OWNER);
            ContentPlacementService.placementData(server).clearPlacementPrefixForVerification(
                    com.understory.salvage.ContentPlacementIds.originDeliveryOwnerPrefix(OWNER));
            ServerPlayer owner = VerificationPlayers.realPlayer(level, OWNER, "vs54_owner");
            ServerPlayer visitor = VerificationPlayers.realPlayer(level, VISITOR, "vs54_visitor");
            ItemStack firstBook = new ItemStack(Items.WRITTEN_BOOK, 1);
            OriginDeliveryService.EnqueueResult first = OriginDeliveryService.enqueue(
                    owner, "vs54_device", "l1", false, firstBook, false, level.getGameTime());
            check.expect(first.queued() && first.deliveryId() != null && !first.deliveryId().isEmpty(),
                    "本の投棄が章アフィニティ配達recordへ入る");
            OriginDeliveryData.DeliveryRecord firstRecord = data.recordMetadata(first.deliveryId()).orElseThrow();
            check.expect((CH02 + "/warehouse_rear").equals(firstRecord.destination),
                    "最初の第2章アフィニティ配達は倉庫後部slotを保証する");

            BlockPos warehouseAnchor = anchorPosition("warehouse_rear_personal_display");
            boolean chunkInitiallyUnloaded = !level.hasChunk(warehouseAnchor.getX() >> 4, warehouseAnchor.getZ() >> 4);
            OriginDeliveryService.syncNow(server);
            boolean stillDeferredWhileLocked = data.recordMetadata(first.deliveryId())
                    .map(record -> OriginDeliveryData.STATUS_UNDELIVERED.equals(record.status) && !record.hasPosition)
                    .orElse(false);
            check.expect(chunkInitiallyUnloaded && stillDeferredWhileLocked
                            && !level.hasChunk(warehouseAnchor.getX() >> 4, warehouseAnchor.getZ() >> 4),
                    "lockedかつ倉庫chunk未読込ではrecordを失わずchunkを強制生成しない");

            bindChapter(CH01);
            OriginDeliveryService.syncNow(server);
            boolean deferredAfterUnlock = data.recordMetadata(first.deliveryId())
                    .map(record -> OriginDeliveryData.STATUS_UNDELIVERED.equals(record.status) && !record.hasPosition)
                    .orElse(false);
            check.expect(deferredAfterUnlock && !level.hasChunk(warehouseAnchor.getX() >> 4, warehouseAnchor.getZ() >> 4),
                    "unlock後も倉庫chunkが来るまでは強制生成せず着弾を保留する");
            simulateChunkLoad(warehouseAnchor);
            OriginDeliveryService.syncNow(server);
            OriginDeliveryData.DeliveryRecord landed = data.recordMetadata(first.deliveryId()).orElseThrow();
            SalvageObjectEntity delivered = OriginDeliveryService.materializedForTest(OWNER).stream()
                    .filter(entity -> landed.placementId().equals(entity.placementId()))
                    .findFirst()
                    .orElseGet(() -> VerificationWorld.findSalvageObject(
                            level, landed.placementId(), new AABB(warehouseAnchor).inflate(7.0D, 4.0D, 7.0D)));
            affinityResidual = delivered;
            check.expect(OriginDeliveryData.STATUS_MATERIALIZED.equals(landed.status) && delivered != null,
                    "倉庫chunk読込後にcanonical materializeで配達実体が現れる status=" + landed.status
                            + " hasPosition=" + landed.hasPosition
                            + " hasChunk=" + level.hasChunk(warehouseAnchor.getX() >> 4, warehouseAnchor.getZ() >> 4)
                            + " entity=" + (delivered != null));
            boolean ownerLabels = delivered != null
                    && delivered.carriedItem().get(UnderstoryDataComponents.ORIGIN.get()) != null
                    && "あんたの物".equals(OriginLabel.mainText(delivered.carriedItem().get(UnderstoryDataComponents.ORIGIN.get()), owner.getUUID(), false))
                    && ("vs54_ownerの物").equals(OriginLabel.mainText(delivered.carriedItem().get(UnderstoryDataComponents.ORIGIN.get()), visitor.getUUID(), false))
                    && delivered.broadcastToPlayer(owner) && delivered.broadcastToPlayer(visitor);
            check.expect(ownerLabels, "配達物はshared_originのまま本人/他人の由来表示と全員可視を持つ");

            OriginDeliveryService.EnqueueResult second = OriginDeliveryService.enqueue(
                    owner, "vs54_device", "l1", false, new ItemStack(Items.WRITTEN_BOOK, 1), false, level.getGameTime() + 1);
            OriginDeliveryData.DeliveryRecord secondRecord = data.recordMetadata(second.deliveryId()).orElseThrow();
            check.expect((CH02 + "/warehouse_rear").equals(secondRecord.destination),
                    "2件目はowner決定論のweight巡回どおり倉庫へ入る");
            OriginDeliveryService.EnqueueResult third = OriginDeliveryService.enqueue(
                    owner, "vs54_device", "l1", false, new ItemStack(Items.WRITTEN_BOOK, 1), false, level.getGameTime() + 2);
            OriginDeliveryData.DeliveryRecord thirdRecord = data.recordMetadata(third.deliveryId()).orElseThrow();
            check.expect((CH02 + "/cargo_mountain").equals(thirdRecord.destination),
                    "貨物山の独立展示はweight巡回で選ばれownerごとに最大1点になる");
            OriginDeliveryService.EnqueueResult fourth = OriginDeliveryService.enqueue(
                    owner, "vs54_device", "l1", false, new ItemStack(Items.WRITTEN_BOOK, 1), false, level.getGameTime() + 3);
            OriginDeliveryData.DeliveryRecord fourthRecord = data.recordMetadata(fourth.deliveryId()).orElseThrow();
            check.expect(fourthRecord.destination.startsWith(CH02 + "/")
                            && !(CH02 + "/cargo_mountain").equals(fourthRecord.destination),
                    "貨物山はmax1以後の巡回対象から外れ、同じowner決定論系列は別slotへ進む");
            BlockPos cargoAnchor = anchorPosition("cargo_personal_display");
            simulateChunkLoad(cargoAnchor);
            OriginDeliveryService.syncNow(server);
            boolean cargoLanded = data.recordMetadata(third.deliveryId())
                    .map(record -> OriginDeliveryData.STATUS_MATERIALIZED.equals(record.status))
                    .orElse(false);
            check.expect(cargoLanded, "貨物山へ選ばれた配達もchunk読込後にdisplayへ実体化する");

            var warehouseSlot = ChapterAffinityService.decode(CH02 + "/warehouse_rear").orElseThrow().slot();
            int warehouseRemaining = ChapterAffinityService.remainingCapacity(CH02, warehouseSlot, OWNER, data);
            check.expect(warehouseRemaining > 0 && warehouseRemaining < 48,
                    "overflow検証前に倉庫のactive memory残量をowner状態から計算できる");
            seedAffinityMemory(data, CH02 + "/warehouse_rear", warehouseRemaining);
            int rowsBeforeOverflow = (int) data.recordsForOwner(OWNER).size();
            OriginDeliveryService.EnqueueResult overflow = OriginDeliveryService.enqueue(
                    owner, "vs54_device", "l1", false, new ItemStack(Items.WRITTEN_BOOK, 1), false, level.getGameTime() + 4);
            check.expect(!overflow.queued()
                            && OriginDeliveryService.OUTCOME_AGGREGATE_FALLBACK.equals(overflow.outcome())
                            && overflow.overflowCount() == 1
                            && data.recordsForOwner(OWNER).size() == rowsBeforeOverflow,
                    "倉庫後部がowner容量48へ達したら貨物山や郵便受けをoverflow受けにせず集約漂着へ縮退する");

            ServerPlayer mailOwner = VerificationPlayers.realPlayer(level, MAIL_OWNER, "vs54_mail_owner");
            OriginDeliveryService.EnqueueResult mailFirst = OriginDeliveryService.enqueue(
                    mailOwner, "vs54_mail_device", "l1", false, new ItemStack(Items.WRITTEN_BOOK, 1), false, level.getGameTime() + 10);
            OriginDeliveryService.EnqueueResult mailSecond = OriginDeliveryService.enqueue(
                    mailOwner, "vs54_mail_device", "l1", false, new ItemStack(Items.WRITTEN_BOOK, 1), false, level.getGameTime() + 11);
            OriginDeliveryData.DeliveryRecord mailFirstRecord = data.recordMetadata(mailFirst.deliveryId()).orElseThrow();
            OriginDeliveryData.DeliveryRecord mailSecondRecord = data.recordMetadata(mailSecond.deliveryId()).orElseThrow();
            check.expect((CH02 + "/warehouse_rear").equals(mailFirstRecord.destination)
                            && (CH02 + "/town_mailbox_1").equals(mailSecondRecord.destination),
                    "別ownerでも最初は倉庫保証で以後は同じ決定論weight巡回が郵便受けを選ぶ");
            BlockPos mailboxAnchor = anchorPosition("town_mailbox_1");
            simulateChunkLoad(mailboxAnchor);
            OriginDeliveryService.syncNow(server);
            boolean mailboxLanded = data.recordMetadata(mailSecond.deliveryId())
                    .map(record -> OriginDeliveryData.STATUS_MATERIALIZED.equals(record.status))
                    .orElse(false);
            check.expect(mailboxLanded, "郵便受けslotへ選ばれた配達もchunk読込後に実体化する");

            ServerPlayer fallbackOwner = VerificationPlayers.realPlayer(level, FALLBACK_OWNER, "vs54_fallback_owner");
            Map<BlockPos, VerificationWorld.BlockSnapshot> warehouseBlocks =
                    VerificationWorld.snapshotArea(level, warehouseAnchor, 7, -2, 2);
            try {
                for (BlockPos pos : warehouseBlocks.keySet()) {
                    level.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
                }
                OriginDeliveryService.EnqueueResult blocked = OriginDeliveryService.enqueue(
                        fallbackOwner, "vs54_fallback_device", "l1", false, new ItemStack(Items.WRITTEN_BOOK, 1), false, level.getGameTime() + 20);
                check.expect(blocked.queued() && (CH02 + "/warehouse_rear").equals(
                                data.recordMetadata(blocked.deliveryId()).orElseThrow().destination),
                        "配置欠損検証用の初回配達は倉庫slotへ入る");
                OriginDeliveryService.syncNow(server);
                OriginDeliveryData.DeliveryRecord rerouted = data.recordMetadata(blocked.deliveryId()).orElseThrow();
                check.expect(OriginDeliveryService.DESTINATION_STAGNATION.equals(rerouted.destination)
                                && OriginDeliveryData.STATUS_UNDELIVERED.equals(rerouted.status),
                        "倉庫slotを物理的に置けない配置欠損ではrecordを失わず宣言fallbackへ付け替える");
                OriginDeliveryService.syncNow(server);
                boolean fallbackLanded = data.recordMetadata(blocked.deliveryId())
                        .map(record -> OriginDeliveryData.STATUS_MATERIALIZED.equals(record.status))
                        .orElse(false);
                check.expect(fallbackLanded, "fallbackへ付け替えた配達は従来の淀み着弾へ続行できる");
            } finally {
                VerificationWorld.restoreBlocks(level, warehouseBlocks);
            }
        }

        private void seedAffinityMemory(OriginDeliveryData data, String destination, int units) {
            OriginDeliveryData.DeliveryRecord seed = data.createRecord("vs54_capacity_seed");
            seed.ownerUuid = OWNER;
            seed.ownerName = "vs54_owner";
            seed.destination = destination;
            seed.status = OriginDeliveryData.STATUS_MATERIALIZED;
            seed.deviceKey = "vs54_capacity_seed_device";
            seed.deviceType = "l1";
            seed.memoryCount = units;
            seed.activeMemoryCount = units;
            data.put(seed);
        }

        private void verifyMaterializationAndContent() {
            bindChapter(CH01);
            VerificationWorld.MaterializeResult result = VerificationWorld.materializePlacements(level, PREFIX);
            int expectedPlacements = chapter2Placements().size();
            check.expect(result.failed().isEmpty(),
                    "unlock後は第2章配置" + expectedPlacements + "件が失敗なしでmaterializeする failed=" + result.failed());
            check.expect(result.total() == expectedPlacements && result.materialized() == expectedPlacements,
                    "unlock後は構造・拾得物・宝箱・環境文字・開封手紙の全件がactivateする materialized=" + result.materialized());
            VerificationWorld.MaterializeResult secondRun = VerificationWorld.materializePlacements(level, PREFIX);
            check.expect(secondRun.failed().isEmpty() && secondRun.materialized() == expectedPlacements,
                    "canonical materializeを二度呼んでも重複や欠損なく冪等に完了する");
            verifyNoDuplicateStaticEntities();
            verifyVisibility();
            verifyMaterialProvenance();
            verifyPersonalInstance();
            verifyLootChest();
        }

        private void verifyNoDuplicateStaticEntities() {
            Map<String, Integer> counts = new HashMap<>();
            for (SalvageObjectEntity entity : level.getEntitiesOfClass(SalvageObjectEntity.class, HARBOR_BOX,
                    entity -> !entity.isRemoved() && entity.placementId().startsWith("understory:chapter02/unread_harbor/"))) {
                counts.merge(entity.placementId(), 1, Integer::sum);
            }
            List<String> duplicated = counts.entrySet().stream()
                    .filter(entry -> entry.getValue() > 1)
                    .map(Map.Entry::getKey)
                    .toList();
            long expected = chapter2Placements().stream().filter(row -> "salvage_object".equals(row.getValue().type())).count();
            check.expect(duplicated.isEmpty() && counts.size() == expected,
                    "静的拾得物は各配置1物理実体で重複しない duplicated=" + duplicated
                            + " count=" + counts.size() + "/" + expected);
        }

        private void verifyVisibility() {
            List<String> hidden = new ArrayList<>();
            for (Map.Entry<ResourceLocation, ContentDefinitions.PlacementDefinition> row : chapter2Placements()) {
                if (!"salvage_object".equals(row.getValue().type())) {
                    continue;
                }
                Optional<Position> resolved = ContentPlacementService.resolvePosition(row.getValue());
                if (resolved.isEmpty()) {
                    hidden.add(row.getKey() + ":unresolved");
                    continue;
                }
                SalvageObjectEntity entity = VerificationWorld.findSalvageObject(
                        level, row.getKey().toString(), new AABB(blockPos(resolved.get())).inflate(4.0D, 4.0D, 4.0D));
                if (entity == null || !VerificationWorld.isVisiblyExposed(level, entity.blockPosition())) {
                    String detail = entity == null ? "missing" : debugExposure(entity.blockPosition());
                    hidden.add(row.getKey().getPath() + "(" + detail + ")");
                }
            }
            check.expect(hidden.isEmpty(), "拾得物は埋もれず視認できる hidden=" + hidden);
        }

        private String debugExposure(BlockPos pos) {
            return "pos=" + pos.toShortString()
                    + " center=" + level.getBlockState(pos).getBlock()
                    + " above=" + level.getBlockState(pos.above()).getBlock()
                    + " north=" + level.getBlockState(pos.north()).getBlock()
                    + " south=" + level.getBlockState(pos.south()).getBlock()
                    + " east=" + level.getBlockState(pos.east()).getBlock()
                    + " west=" + level.getBlockState(pos.west()).getBlock();
        }

        private void verifyMaterialProvenance() {
            ContentDefinitions.PlacementDefinition materialPlacement = placement(MATERIAL1);
            Position materialPos = ContentPlacementService.resolvePosition(materialPlacement).orElseThrow();
            SalvageObjectEntity entity = VerificationWorld.findSalvageObject(
                    level, MATERIAL1, new AABB(blockPos(materialPos)).inflate(4.0D, 4.0D, 4.0D));
            OriginData origin = entity == null ? null : entity.carriedItem().get(UnderstoryDataComponents.ORIGIN.get());
            boolean chapterAffinity = entity != null
                    && com.understory.trashbin.L1TrashBinService.classify(entity.carriedItem())
                            == com.understory.discard.DiscardSiteService.DiscardObjectKind.ORIGIN_OBJECT
                    && CH02.equals(com.understory.trashbin.L1TrashBinService.chapterAffinity(
                            entity.carriedItem(),
                            com.understory.trashbin.L1TrashBinService.classify(entity.carriedItem())));
            check.expect(entity != null && origin != null
                            && UNREAD_LETTER_FLAVOR.equals(origin.flavor())
                            && origin.ownerUuid().isEmpty()
                            && chapterAffinity,
                    "定点素材は拾った後も由来を保ち、再投棄で第2章アフィニティへ戻る");
        }

        private void verifyPersonalInstance() {
            ContentDefinitions.PlacementDefinition endPlacement = placement(END1);
            Position endPos = ContentPlacementService.resolvePosition(endPlacement).orElseThrow();
            ServerPlayer first = VerificationPlayers.realPlayer(level, FIRST, "vs54_first");
            ServerPlayer second = VerificationPlayers.realPlayer(level, SECOND, "vs54_second");
            SalvageObjectEntity entity = VerificationWorld.findSalvageObject(level, END1, new AABB(blockPos(endPos)).inflate(4.0D, 4.0D, 4.0D));
            check.expect(entity != null && entity.broadcastToPlayer(first) && entity.broadcastToPlayer(second),
                    "personal_instanceのENDは未取得の全員へ同じ1実体として見える");
            boolean firstPicked = entity != null && SalvagePickupService.tryPickup(first, entity);
            boolean firstHidden = entity != null && !entity.isRemoved() && !entity.broadcastToPlayer(first) && entity.broadcastToPlayer(second);
            boolean firstLore = first.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).acquiredLoreIds().contains("understory:chapter02_end01");
            check.expect(firstPicked && firstHidden && firstLore,
                    "1人目のEND取得で本人へだけ消え、実体とlore取得が残る");
            boolean secondPicked = entity != null && SalvagePickupService.tryPickup(second, entity);
            PlayerDiscards secondDiscards = second.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
            check.expect(secondPicked && secondDiscards.acquiredLoreIds().contains("understory:chapter02_end01")
                            && entity != null && !entity.isRemoved(),
                    "2人目も同じ物理実体からENDを取得でき、実体は消えない");
        }

        private void verifyLootChest() {
            ContentDefinitions.PlacementDefinition chestPlacement = placement(CHEST);
            Position chestPos = ContentPlacementService.resolvePosition(chestPlacement).orElseThrow();
            boolean chestBlock = ContentPlacementService.placementData(server).materializedPosition(CHEST)
                    .map(BlockPos::of)
                    .map(pos -> level.getBlockState(pos).is(Blocks.CHEST))
                    .orElse(false);
            check.expect(chestBlock, "宝箱はshared physical chestとして設置される");
            ServerPlayer first = VerificationPlayers.realPlayer(level, FIRST, "vs54_chest_first");
            ServerPlayer second = VerificationPlayers.realPlayer(level, SECOND, "vs54_chest_second");
            LootChestService.openLootChest(first, CHEST);
            LootChestService.openLootChest(second, CHEST);
            check.expect(PlayerChapterStates.get(first).interactionOpened(CHEST)
                            && PlayerChapterStates.get(second).interactionOpened(CHEST),
                    "同じ宝箱をプレイヤーごとに一度ずつ開けられる");
            ContentDefinitions.LootTableDefinition table = UnderstoryContentManager.lootTable(id("chapter02/standard"));
            List<ItemStack> lootA = LootChestService.generateLoot(table, CHEST, FIRST);
            List<ItemStack> lootA2 = LootChestService.generateLoot(table, CHEST, FIRST);
            List<ItemStack> lootB = LootChestService.generateLoot(table, CHEST, SECOND);
            boolean deterministic = lootA.size() == lootA2.size()
                    && java.util.stream.IntStream.range(0, lootA.size())
                            .allMatch(index -> ItemStack.isSameItemSameComponents(lootA.get(index), lootA2.get(index))
                                    && lootA.get(index).getCount() == lootA2.get(index).getCount());
            boolean shape = lootA.size() >= 4 && lootA.size() <= 6
                    && lootA.stream().anyMatch(stack -> stack.is(com.understory.item.UnderstoryItems.UNREAD_LETTER.get()))
                    && lootA.stream().noneMatch(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().contains("ending"));
            boolean perPlayerSeed = LootChestService.mixSeed(CHEST, FIRST) != LootChestService.mixSeed(CHEST, SECOND) && !lootB.isEmpty();
            ItemStack chestLetter = lootA.stream()
                    .filter(stack -> stack.is(com.understory.item.UnderstoryItems.UNREAD_LETTER.get()))
                    .findFirst()
                    .orElse(ItemStack.EMPTY);
            OriginData chestOrigin = chestLetter.isEmpty() ? null : chestLetter.get(UnderstoryDataComponents.ORIGIN.get());
            boolean chestProvenance = chestOrigin != null
                    && UNREAD_LETTER_FLAVOR.equals(chestOrigin.flavor())
                    && com.understory.trashbin.L1TrashBinService.classify(chestLetter)
                            == com.understory.discard.DiscardSiteService.DiscardObjectKind.ORIGIN_OBJECT
                    && CH02.equals(com.understory.trashbin.L1TrashBinService.chapterAffinity(
                            chestLetter,
                            com.understory.trashbin.L1TrashBinService.classify(chestLetter)));
            check.expect(deterministic && shape && perPlayerSeed,
                    "宝箱個別層はplayer UUID決定論で固定枠とガラクタ枠を持ち結末の欠片を出さない");
            check.expect(chestProvenance, "宝箱の手紙素材も由来と正典フレーバーを持ち再投棄で第2章へ戻る");
        }

        private static String expectedFlavor(String itemId) {
            return switch (itemId) {
                case "understory:unread_letter" -> UNREAD_LETTER_FLAVOR;
                case "understory:unread_voyage_log" -> "最終頁は日付の途中で止まっている。船名の欄だけは、丁寧に書かれていた。";
                case "understory:undelivered_mail_bundle" -> "紐で束ねられたまま届かなかった百通。宛名は全部、別の誰かだ。";
                case "understory:paper_piece" -> "読まれなかった文字の破片。何が書かれていたかは、もう分からない。";
                case "understory:blank_name_tag" -> "名札の面は白紙のまま。まだ誰の名も、書かれていない。";
                case "understory:unanswered_letter" -> "宛先を探して書かれた手紙。届かなかった——だが、書かれた。";
                case "understory:lighthouse_keeper_keepsake" -> "灯台で暮らした者の品々。手紙の代わりに、物が毎日を語っている。";
                default -> "";
            };
        }

        private ContentDefinitions.PlacementDefinition placement(String id) {
            return UnderstoryContentManager.placements().get(ResourceLocation.parse(id));
        }

        private BlockPos blockPos(Position pos) {
            return new BlockPos(pos.x(), pos.y(), pos.z());
        }

        private void loadChunksAround(Position pos) {
            int chunkX = pos.x() >> 4;
            int chunkZ = pos.z() >> 4;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    level.getChunk(chunkX + dx, chunkZ + dz);
                }
            }
        }

        /** 実player接近と同じ「読込済み」状態を作る。単にgenerateするだけでは hasChunk=false のまま残る。 */
        private void simulateChunkLoad(BlockPos pos) {
            ChunkPos chunkPos = new ChunkPos(pos.getX() >> 4, pos.getZ() >> 4);
            level.getChunkSource().addRegionTicket(LOAD_TEST_TICKET, chunkPos, 0, chunkPos);
            loadTestTickets.add(chunkPos);
            level.getChunk(chunkPos.x, chunkPos.z);
        }

        private BlockPos anchorPosition(String name) {
            var anchor = UnderstoryContentManager.reefLayout(id("unread_harbor")).anchor(name);
            return new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z());
        }

        private VerificationPlayers.CapturingPackets packets(ServerPlayer player) {
            return (VerificationPlayers.CapturingPackets) player.connection;
        }

        private void discardOriginDeliveryEntities() {
            for (SalvageObjectEntity entity : level.getEntitiesOfClass(SalvageObjectEntity.class, HARBOR_BOX,
                    entity -> entity.placementId().startsWith("origin_delivery:") && !entity.isRemoved())) {
                entity.discard();
            }
            for (UUID owner : List.of(OWNER, MAIL_OWNER, FALLBACK_OWNER)) {
                for (SalvageObjectEntity entity : OriginDeliveryService.materializedForTest(owner)) {
                    entity.discard();
                }
            }
        }

        private void bindChapter(String chapterId) {
            ChapterProgressData.ChapterRecord record = ChapterProgressData.get(server).chapter(chapterId);
            record.ending = "vs54_test";
            record.binderUuid = "00000000-0000-0000-0000-000000000554";
            record.binderName = "Vs54Probe";
            ChapterProgressData.get(server).markDirty();
        }

        private void resetChapterRecords() {
            ChapterProgressData progress = ChapterProgressData.get(server);
            for (String chapter : List.of(CH01, CH02, "chapter03_unheld_square", "chapter04_unchosen_mine", "chapter05_unsung_tower")) {
                ChapterProgressData.ChapterRecord record = progress.chapter(chapter);
                record.ending = "";
                record.binderUuid = "";
                record.binderName = "";
            }
            progress.markDirty();
        }

        private void restoreState() {
            for (ChunkPos chunkPos : loadTestTickets) {
                level.getChunkSource().removeRegionTicket(LOAD_TEST_TICKET, chunkPos, 0, chunkPos);
            }
            loadTestTickets.clear();
            discardOriginDeliveryEntities();
            OriginDeliveryService.deliveryData(server).clearOwnerRecords(OWNER);
            ChapterProgressData.get(server).restoreFrom(chapterBefore, server.registryAccess());
            ContentPlacementService.placementData(server).restoreFrom(placementsBefore, server.registryAccess());
            OriginDeliveryService.deliveryData(server).restoreFrom(deliveriesBefore, server.registryAccess());
            VerificationWorld.restoreBlocks(level, blockSnapshots);
        }
    }
}
