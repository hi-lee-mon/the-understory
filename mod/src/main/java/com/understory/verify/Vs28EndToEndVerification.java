package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.PlayerNomiState;
import com.understory.attachment.PlayerChapterStates;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.attachment.PlayerPrologueState;
import com.understory.chapter.ChapterEndingService;
import com.understory.chapter.ChapterProgressData;
import com.understory.content.UnderstoryContentManager;
import com.understory.discard.DiscardHeapService;
import com.understory.discard.DiscardSiteService;
import com.understory.discard.OriginDeliveryData;
import com.understory.discard.OriginDeliveryService;
import com.understory.encounter.EncounterStateMachine;
import com.understory.encounter.MolderMassEntity;
import com.understory.encounter.MolderMassService;
import com.understory.encounter.MoonWolfData;
import com.understory.encounter.MoonWolfEntity;
import com.understory.encounter.MoonWolfService;
import com.understory.encounter.SmallEncounterData;
import com.understory.item.OriginData;
import com.understory.item.OriginLabel;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.moonlight.MoonlightCycleData;
import com.understory.nomi.NomiEntity;
import com.understory.nomi.NomiService;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementIds;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.salvage.SalvagePickupService;
import com.understory.transfer.BinBindingsData;
import com.understory.transfer.TransferService;
import com.understory.transfer.VillageCommonBinService;
import com.understory.trashbin.L1TrashBinBlockEntity;
import com.understory.trashbin.L1TrashBinService;
import com.understory.trashbin.L2TrashBinBlockEntity;
import com.understory.village.MoonForestContentService;
import com.understory.village.VillageBookService;
import com.understory.village.VillageContentService;
import com.understory.village.VillageNpcService;
import com.understory.village.VillageProgressData;
import com.understory.village.VillageReportData;
import com.understory.block.UnderstoryBlocks;
import com.understory.world.SharedChronicleData;
import com.understory.world.SharedWorldStateData;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * VS-28 自動検証——S1の現実投棄→漂着→探索→ボス→結末→村→帰還を、
 * 2人の通常 ServerPlayer と本物のサービス呼び出しで1本通す。実行：-Dunderstory.vs28verify=true
 */
public final class Vs28EndToEndVerification {
    private static final UUID PLAYER_A = UUID.fromString("28280000-0000-4000-8000-00000000000a");
    private static final UUID PLAYER_B = UUID.fromString("28280000-0000-4000-8000-00000000000b");
    private static final UUID PLAYER_C = UUID.fromString("28280000-0000-4000-8000-00000000000c");
    private static final String NAME_A = "vs28_a";
    private static final String NAME_B = "vs28_b";
    private static final String NAME_C = "vs28_late";
    private static final BlockPos L1_BIN = new BlockPos(6200, 130, 6200);
    private static final BlockPos L2_BIN_A = new BlockPos(6210, 130, 6200);
    private static final BlockPos L2_BIN_B = new BlockPos(6214, 130, 6200);
    private static final AABB COUNTRY_WIDE_BOX = new AABB(-150, 30, -230, 530, 150, 150);
    private static final List<String> RESET_STATIC_PICKUPS = List.of(
            "understory:chapter01/drift_beach/tx00_f01_moon_picture",
            "understory:chapter01/moon_forest/page1", "understory:chapter01/moon_forest/page2", "understory:chapter01/moon_forest/page3",
            "understory:chapter01/moon_forest/page4", "understory:chapter01/moon_forest/page5",
            "understory:chapter01/moon_forest/end1", "understory:chapter01/moon_forest/end2", "understory:chapter01/moon_forest/end3", "understory:chapter01/moon_forest/end4",
            "understory:chapter01/moon_forest/picking_basket");
    private static boolean tickStarted = false;
    private static int restartPreloadTicks = -1;

    private Vs28EndToEndVerification() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs28verify", "false")) || tickStarted) {
            return;
        }
        boolean restartPhase = "restart".equals(System.getProperty("understory.restartRegressionPhase", ""));
        if (restartPhase && restartPreloadTicks < 0) {
            // block chunkを読むだけでは保存entityがPersistentEntitySectionManagerへ載らない。
            // 救出effectが最初のreconcileで運任せにdeferredへ落ちないよう、実tickをまたいで先に読む。
            preloadRestartEntityChunks(event.getServer());
            restartPreloadTicks = 40;
            return;
        }
        if (restartPhase) {
            if (--restartPreloadTicks > 0) {
                return;
            }
        } else if (event.getServer().getTickCount() < 20) {
            return;
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    private static void preloadRestartEntityChunks(MinecraftServer server) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        BlockPos hut = moonAnchor("moon_view_hut").orElse(new BlockPos(314, 65, 16));
        var area = VillageNpcService.moonElderRescueArea(level, hut);
        for (long chunkKey : area.chunkKeys()) {
            net.minecraft.world.level.ChunkPos chunkPos = new net.minecraft.world.level.ChunkPos(chunkKey);
            // 使い捨ての再起動検証世界では、検証終了までforcedにして自然なvisibility低下で
            // 読んだばかりのentity sectionが外れないようにする。
            level.setChunkForced(chunkPos.x, chunkPos.z, true);
            level.getChunk(chunkPos.x, chunkPos.z);
            level.entityManager.updateChunkStatus(chunkPos, net.minecraft.world.level.entity.Visibility.TRACKED);
        }
    }

    private static void runVerification(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS-28", VerificationChecker.Style.STATUS_THEN_LABEL_ERROR);
        ServerLevel overworld = server.overworld();
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (country == null) {
            check.expect(false, "国次元が存在する");
            finish(check);
            return;
        }

        SharedWorldStateData shared = DiscardSiteService.sharedData(server);
        BinBindingsData bindings = server.overworld().getDataStorage()
                .computeIfAbsent(BinBindingsData.factory(), "understory_bin_bindings");
        ContentPlacementData placements = ContentPlacementService.placementData(server);
        OriginDeliveryData deliveries = OriginDeliveryService.deliveryData(server);
        SmallEncounterData small = MolderMassService.data(server);
        MoonWolfData wolfData = MoonWolfService.data(server);
        MoonlightCycleData cycle = MoonWolfService.cycleData(server);
        ChapterProgressData chapters = ChapterProgressData.get(server);
        VillageProgressData village = VillageProgressData.get(server);
        VillageReportData villageReports = VillageReportData.get(server);
        SharedChronicleData chronicle = SharedChronicleData.get(server);

        CompoundTag sharedBefore = save(shared, server);
        CompoundTag bindingsBefore = save(bindings, server);
        CompoundTag placementsBefore = save(placements, server);
        CompoundTag deliveriesBefore = save(deliveries, server);
        CompoundTag smallBefore = save(small, server);
        CompoundTag wolfBefore = save(wolfData, server);
        CompoundTag cycleBefore = save(cycle, server);
        CompoundTag chaptersBefore = save(chapters, server);
        CompoundTag villageBefore = save(village, server);
        CompoundTag villageReportsBefore = save(villageReports, server);
        CompoundTag chronicleBefore = save(chronicle, server);

        Map<BlockPos, VerificationWorld.BlockSnapshot> realityBlocks = new LinkedHashMap<>();
        realityBlocks.putAll(VerificationWorld.snapshotArea(overworld, L1_BIN, 2, -1, 3));
        realityBlocks.putAll(VerificationWorld.snapshotArea(overworld, L2_BIN_A, 2, -1, 3));
        realityBlocks.putAll(VerificationWorld.snapshotArea(overworld, L2_BIN_B, 2, -1, 3));
        Map<BlockPos, VerificationWorld.BlockSnapshot> communalBlocks = VerificationWorld.snapshotBox(
                country, new BlockPos(-4, 58, -24), new BlockPos(60, 84, 44));
        Map<BlockPos, VerificationWorld.BlockSnapshot> chapterBlocks = snapshotChapterAreas(country);
        Map<UUID, ElderSnapshot> elderSnapshots = captureElders(country);
        Set<UUID> endingDisplaysBefore = captureEndingDisplays(country);
        Set<UUID> salvageObjectsBefore = captureSalvageObjects(country);

        ServerPlayer first = null;
        ServerPlayer second = null;
        ServerPlayer lateJoiner = null;
        List<NomiEntity> nomis = List.of();
        try {
            TestPlacementIsolation.expectVs35ProbesInactive(check, country);
            prepareDeterministicState(server, placements, deliveries, small, wolfData, cycle, chapters);
            int totalPlacements = 0;
            int materializedPlacements = 0;
            int conditionalPlacements = 0;
            List<String> failedPlacements = new java.util.ArrayList<>();
            for (String prefix : List.of("chapter01/drift_beach/", "chapter01/village/", "chapter01/moon_forest/")) {
                VerificationWorld.MaterializeResult result = VerificationWorld.materializeStaticPlacements(country, prefix);
                totalPlacements += result.total();
                materializedPlacements += result.materialized();
                conditionalPlacements += result.skippedConditional();
                failedPlacements.addAll(result.failed());
            }
            check.expect(totalPlacements > 40 && materializedPlacements == totalPlacements && conditionalPlacements == 1,
                    "序章・村・林・月光の静的配置を同じ配置サービスで実体化し、条件付き配置だけを除外できる total=" + totalPlacements
                            + " materialized=" + materializedPlacements
                            + " conditional=" + conditionalPlacements
                            + " failed=" + String.join(",", failedPlacements));
            VillageCommonBinService.ensurePlaced(country);
            BlockPos commonBinPos = VillageCommonBinService.anchorPos();
            check.expect(commonBinPos != null && country.getBlockState(commonBinPos).is(UnderstoryBlocks.VILLAGE_COMMON_BIN.get()),
                    "村共同箱が帰還点として配置される");

            first = VerificationPlayers.realPlayer(overworld, PLAYER_A, NAME_A);
            second = VerificationPlayers.realPlayer(overworld, PLAYER_B, NAME_B);
            first.moveTo(L1_BIN.getX() + 0.5D, L1_BIN.getY() + 1.0D, L1_BIN.getZ() + 0.5D, 0.0F, 0.0F);
            second.moveTo(L1_BIN.getX() + 1.5D, L1_BIN.getY() + 1.0D, L1_BIN.getZ() + 0.5D, 0.0F, 0.0F);

            String deliveryId = verifyRealityDiscard(check, server, first, second);
            verifyOutboundTransfer(check, server, overworld, country, first, second);
            verifyCommunalPlots(check, server, first, second);
            nomis = verifyNomiAndBeach(check, country, first, second);
            verifySmallEncounter(check, server, country, first, second, deliveryId);
            verifyForestExploration(check, server, country, first, second);
            verifyBossBattle(check, server, country, first, second);
            lateJoiner = VerificationPlayers.realPlayer(country, PLAYER_C, NAME_C);
            verifyEndingVillageAndReturn(check, server, country, overworld, first, second, lateJoiner);
        } catch (Exception e) {
            check.expect(false, "端到端検証が例外なく完走する");
            TheUnderstory.LOGGER.error("[VS-28] 検証で例外", e);
        } finally {
            try {
                cleanupDynamicEntities(country, nomis);
                discardNewSalvageObjects(country, salvageObjectsBefore);
                restoreEndingDisplays(country, endingDisplaysBefore);
                restoreElders(country, elderSnapshots);
                VerificationWorld.restoreBlocks(country, chapterBlocks);
                VerificationWorld.restoreBlocks(country, communalBlocks);
                VerificationWorld.restoreBlocks(overworld, realityBlocks);
                shared.restoreFrom(sharedBefore, server.registryAccess());
                bindings.restoreFrom(bindingsBefore, server.registryAccess());
                placements.restoreFrom(placementsBefore, server.registryAccess());
                deliveries.restoreFrom(deliveriesBefore, server.registryAccess());
                small.restoreFrom(smallBefore, server.registryAccess());
                wolfData.restoreFrom(wolfBefore, server.registryAccess());
                cycle.restoreFrom(cycleBefore, server.registryAccess());
                chapters.restoreFrom(chaptersBefore, server.registryAccess());
                village.restoreFrom(villageBefore, server.registryAccess());
                villageReports.restoreFrom(villageReportsBefore, server.registryAccess());
                chronicle.restoreFrom(chronicleBefore, server.registryAccess());
                // 検証で拾った固定拾得物は、復元後の台帳に合わせて冪等に出し直す。
                VerificationWorld.materializePlacements(country, "chapter01/drift_beach/");
                VerificationWorld.materializePlacements(country, "chapter01/moon_forest/");
                if (first != null) {
                    first.discard();
                    VerificationWorld.deleteTemporaryPlayerFiles(server, first);
                }
                if (second != null) {
                    second.discard();
                    VerificationWorld.deleteTemporaryPlayerFiles(server, second);
                }
                if (lateJoiner != null) {
                    lateJoiner.discard();
                    VerificationWorld.deleteTemporaryPlayerFiles(server, lateJoiner);
                }
            } catch (Exception e) {
                check.expect(false, "検証状態を復元できる");
                TheUnderstory.LOGGER.error("[VS-28] restore exception", e);
            }
        }
        finish(check);
    }

    private static void prepareDeterministicState(MinecraftServer server, ContentPlacementData placements,
                                                  OriginDeliveryData deliveries, SmallEncounterData small,
                                                  MoonWolfData wolfData, MoonlightCycleData cycle,
                                                  ChapterProgressData chapters) {
        deliveries.clearOwnerRecords(PLAYER_A);
        deliveries.clearOwnerRecords(PLAYER_B);
        deliveries.clearOwnerRecords(PLAYER_C);
        small.resetForTest();
        wolfData.resetForTest();
        cycle.resetForTest();
        resetRecord(chapters.chapter(ChapterProgressData.CHAPTER01_CANONICAL));
        for (UUID owner : List.of(PLAYER_A, PLAYER_B, PLAYER_C)) {
            placements.clearPlacementPrefixForVerification(ContentPlacementIds.discardObjectOwnerPrefix(owner));
            placements.clearPlacementPrefixForVerification(ContentPlacementIds.originDeliveryOwnerPrefix(owner));
            placements.clearPlacementPrefixForVerification(ContentPlacementIds.journalCopy(ChapterProgressData.CHAPTER01_CANONICAL, owner));
        }
        for (String placementId : RESET_STATIC_PICKUPS) {
            placements.clearPlacement(placementId);
        }
        UnderstoryContentManager.placements().forEach((id, placement) -> {
            String path = id.getPath();
            if ("salvage_object".equals(placement.type())
                    && (path.startsWith("chapter01/drift_beach/") || path.startsWith("chapter01/moon_forest/"))) {
                placements.clearPlacement(id.toString());
            }
        });
    }

    private static String verifyRealityDiscard(VerificationChecker check, MinecraftServer server, ServerPlayer first, ServerPlayer second) {
        ServerLevel overworld = server.overworld();
        overworld.setBlock(L1_BIN, UnderstoryBlocks.L1_TRASH_BIN.get().defaultBlockState(), 3);
        if (!(overworld.getBlockEntity(L1_BIN) instanceof L1TrashBinBlockEntity bin)) {
            check.expect(false, "現実のL1ゴミ箱を検証用に配置できる");
            return "";
        }
        bin.setOwner(PLAYER_A, NAME_A);

        ItemStack bait = new ItemStack(Items.IRON_HOE);
        bait.set(DataComponents.CUSTOM_NAME, Component.literal("呼び水の鍬"));
        L1TrashBinService.DiscardResult origin = L1TrashBinService.discard(first, bin, bait);
        check.expect(origin.kind() == DiscardSiteService.DiscardObjectKind.ORIGIN_OBJECT,
                "現実で自分の由来物をL1へ捨てられる");
        check.expect(origin.primaryInvitationTriggered()
                        && "chapter01_moon_forest".equals(origin.chapterAffinity())
                        && OriginDeliveryService.OUTCOME_QUEUED.equals(origin.deliveryOutcome())
                        && !origin.deliveryId().isEmpty(),
                "最初の由来物が第1章アフィニティの呼び水として個別記憶へ届く");

        L1TrashBinService.DiscardResult garbageA = L1TrashBinService.discard(first, bin, new ItemStack(Items.DIRT, 6));
        L1TrashBinService.DiscardResult physicalA = L1TrashBinService.discard(first, bin, new ItemStack(UnderstoryItems.MOLDER_PLANK.get(), 2));
        L1TrashBinService.DiscardResult garbageB = L1TrashBinService.discard(second, bin, new ItemStack(Items.DIRT, 5));
        L1TrashBinService.DiscardResult physicalB = L1TrashBinService.discard(second, bin, new ItemStack(UnderstoryItems.MOLDER_PLANK.get(), 1));
        check.expect(garbageA.kind() == DiscardSiteService.DiscardObjectKind.GARBAGE
                        && physicalA.kind() == DiscardSiteService.DiscardObjectKind.MOLDER_MATERIAL
                        && garbageB.kind() == DiscardSiteService.DiscardObjectKind.GARBAGE
                        && physicalB.kind() == DiscardSiteService.DiscardObjectKind.MOLDER_MATERIAL,
                "ガラクタと没素材が種類ごとの届き方へ分かれる");
        PlayerDiscards discardsA = first.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        PlayerDiscards discardsB = second.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        check.expect(discardsA.discardStatistics().getOrDefault("total_count", 0) == 9
                        && discardsB.discardStatistics().getOrDefault("total_count", 0) == 6,
                "種類×量が個人ごとの投棄統計へ残る");
        return origin.deliveryId();
    }

    private static void verifyCommunalPlots(VerificationChecker check, MinecraftServer server, ServerPlayer first, ServerPlayer second) {
        PlayerDiscards discardsA = first.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        PlayerDiscards discardsB = second.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        DiscardHeapService.SyncResult heapA1 = DiscardHeapService.syncOwner(server, PLAYER_A, NAME_A, discardsA);
        DiscardHeapService.SyncResult heapA = DiscardHeapService.syncOwner(server, PLAYER_A, NAME_A, discardsA);
        DiscardHeapService.SyncResult heapB1 = DiscardHeapService.syncOwner(server, PLAYER_B, NAME_B, discardsB);
        DiscardHeapService.SyncResult heapB = DiscardHeapService.syncOwner(server, PLAYER_B, NAME_B, discardsB);
        check.expect(heapA1.center().equals(heapA.center()) && heapB1.center().equals(heapB.center()),
                "自分の区画の同期が冪等で位置を変えない");
        check.expect(heapA.communalPlot() && heapB.communalPlot() && !heapA.center().equals(heapB.center()),
                "村成立前は共同堆積へ一人ひと区画が割り当たる");
        check.expect(heapA.aggregateBlocks() > 0 && heapB.aggregateBlocks() > 0,
                "ガラクタが種類×量の集積として各人の区画へ出る A=" + heapA.aggregateBlocks() + " B=" + heapB.aggregateBlocks());
        check.expect(heapA.absenceMarked() && !heapB.absenceMarked(),
                "由来物を捨てた側だけに『ここにない』気づきが残る");
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        long physicalA = countPlacementEntities(country, ContentPlacementIds.discardObjectOwnerPrefix(PLAYER_A));
        long physicalB = countPlacementEntities(country, ContentPlacementIds.discardObjectOwnerPrefix(PLAYER_B));
        check.expect(physicalA == 1 && physicalB == 1,
                "没素材の実物が個別層の両方へ重複なく届く A=" + physicalA + " B=" + physicalB);
        SharedWorldStateData shared = DiscardSiteService.sharedData(server);
        Long plotA = shared.communalPlotAssignments().get(PLAYER_A);
        Long plotB = shared.communalPlotAssignments().get(PLAYER_B);
        check.expect(plotA != null && plotB != null && !plotA.equals(plotB),
                "区画位置だけが共有層へ入り、中身は個別層から組み直される");
    }

    private static void verifyOutboundTransfer(VerificationChecker check, MinecraftServer server, ServerLevel overworld, ServerLevel country,
                                               ServerPlayer first, ServerPlayer second) {
        placeOwnedL2(overworld, L2_BIN_A, PLAYER_A, NAME_A);
        placeOwnedL2(overworld, L2_BIN_B, PLAYER_B, NAME_B);
        long startA = System.nanoTime();
        Optional<Integer> mouthA = TransferService.enterBin(first, PLAYER_A, L2_BIN_A, server);
        double millisA = (System.nanoTime() - startA) / 1_000_000.0D;
        long startB = System.nanoTime();
        Optional<Integer> mouthB = TransferService.enterBin(second, PLAYER_B, L2_BIN_B, server);
        double millisB = (System.nanoTime() - startB) / 1_000_000.0D;
        check.expect(mouthA.isPresent() && mouthB.isPresent() && !mouthA.equals(mouthB),
                "2人がそれぞれのデカいゴミ箱から同一ワールドへ入り、別の帰還口が開く");
        check.expect(first.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)
                        && second.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL),
                "大きなゴミ箱をくぐると2人とも国へ届く");
        Optional<BlockPos> landing = driftAnchor("landing_point");
        check.expect(landing.isPresent()
                        && horizontalDistance(first.blockPosition(), landing.orElseThrow()) <= 40.0D
                        && horizontalDistance(second.blockPosition(), landing.orElseThrow()) <= 40.0D,
                "着弾点が漂着浜の上陸点から離れすぎない"
                        + " A=" + first.blockPosition() + " B=" + second.blockPosition());
        check.expect(millisA <= 10_000.0D && millisB <= 10_000.0D,
                "転移バーストが10秒以内 A=" + format(millisA) + "ms B=" + format(millisB) + "ms");
        if (!country.players().contains(first)) {
            country.addNewPlayer(first);
        }
        if (!country.players().contains(second)) {
            country.addNewPlayer(second);
        }
        TheUnderstory.LOGGER.info("[VS-28] transfer performance: A={}ms B={}ms", format(millisA), format(millisB));
    }

    private static List<NomiEntity> verifyNomiAndBeach(VerificationChecker check, ServerLevel country, ServerPlayer first, ServerPlayer second) {
        BlockPos seat = NomiService.anchor("nomi_seat_rock");
        NomiEntity nomiEntityA = null;
        NomiEntity nomiEntityB = null;
        check.expect(seat != null, "ノミの座り岩アンカーがある");
        if (seat != null) {
            first.moveTo(seat.getX() + 2.5D, seat.getY() + 1.0D, seat.getZ() + 0.5D, 0.0F, 0.0F);
            second.moveTo(seat.getX() - 2.5D, seat.getY() + 1.0D, seat.getZ() + 0.5D, 0.0F, 0.0F);
            country.getChunkSource().getChunk(seat.getX() >> 4, seat.getZ() >> 4, true);
            nomiEntityA = NomiService.evaluatePlayer(first, 100L);
            nomiEntityB = NomiService.evaluatePlayer(second, 100L);
        }
        PlayerNomiState nomiA = first.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        PlayerNomiState nomiB = second.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(nomiA.met() && nomiB.met(), "2人ともノミに出会う");
        check.expect(nomiEntityA != null && nomiEntityB != null
                        && !nomiEntityA.getUUID().equals(nomiEntityB.getUUID())
                        && PLAYER_A.equals(nomiEntityA.getOwnerUUID())
                        && PLAYER_B.equals(nomiEntityB.getOwnerUUID()),
                "一人一ノミが別実体として保たれる");

        SalvageObjectEntity firstBook = VerificationWorld.findSalvageObject(
                country, "understory:chapter01/drift_beach/tx00_f01_moon_picture", COUNTRY_WIDE_BOX);
        check.expect(firstBook != null, "潮溜まりで最初の物が見つかる");
        boolean picked = firstBook != null && SalvagePickupService.tryPickup(first, firstBook);
        PlayerDiscards afterPickup = first.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        check.expect(picked && afterPickup.acquiredLoreIds().contains("understory:prologue_f01_moon_picture"),
                "浜で最初の物を拾うと拾得記録と読み返しが始まる");
        List<NomiEntity> ensured = new ArrayList<>();
        if (nomiEntityA != null) {
            ensured.add(nomiEntityA);
        }
        if (nomiEntityB != null) {
            ensured.add(nomiEntityB);
        }
        return ensured;
    }


    private static void verifySmallEncounter(VerificationChecker check, MinecraftServer server, ServerLevel country,
                                             ServerPlayer first, ServerPlayer second, String deliveryId) {
        BlockPos hollow = MolderMassService.hollowAnchor();
        check.expect(hollow != null, "淀みの窪地アンカーがある");
        if (hollow == null) {
            return;
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                country.getChunkSource().getChunk((hollow.getX() >> 4) + dx, (hollow.getZ() >> 4) + dz, true);
            }
        }
        OriginDeliveryService.syncNow(server);
        MolderMassEntity mass = MolderMassService.syncNow(country);
        SmallEncounterData data = MolderMassService.data(server);
        check.expect(mass != null && deliveryId.equals(data.coreDeliveryId()) && !data.fallbackCore(),
                "自分の呼び水由来物が小遭遇の核になる");
        SalvageObjectEntity core = VerificationWorld.findSalvageObject(
                country, ContentPlacementIds.originDelivery(deliveryId), new AABB(hollow).inflate(14.0D, 8.0D, 14.0D));
        check.expect(core != null && SalvageObjectData.SHARED_ORIGIN.equals(core.layer()),
                "由来物は共有実体として窪地へ届く");
        OriginData origin = core == null ? null : core.carriedItem().get(UnderstoryDataComponents.ORIGIN.get());
        check.expect(origin != null && origin.ownerUuid().isPresent() && PLAYER_A.equals(origin.ownerUuid().orElseThrow())
                        && NAME_A.equals(origin.ownerName()),
                "由来物の物品身分が残る");
        if (origin != null) {
            check.expect("あんたの物".equals(OriginLabel.mainText(origin, PLAYER_A, false))
                            && (NAME_A + "の物").equals(OriginLabel.mainText(origin, PLAYER_B, false))
                            && "誰かの物".equals(OriginLabel.mainText(OriginData.unknown("現実", "origin_object", "由来不明"), null, false)),
                    "同じ共有実体の由来表示が見る人で分かれる");
        }
        check.expect(core != null && !SalvagePickupService.tryPickup(first, core),
                "小遭遇を終わらせる前は由来物を拾えない");

        first.moveTo(hollow.getX() + 1.5D, hollow.getY() + 1.0D, hollow.getZ() + 0.5D, 0.0F, 0.0F);
        second.moveTo(hollow.getX() - 1.5D, hollow.getY() + 1.0D, hollow.getZ() + 0.5D, 0.0F, 0.0F);
        MolderMassService.tickEncounterService(server);
        check.expect(data.isParticipant(PLAYER_A) && data.isParticipant(PLAYER_B) && data.participantCount() == 2
                        && data.scaledMaxHealth() == 45.0F,
                "小遭遇の人数係数が2人参加へ乗る");
        if (mass != null) {
            mass.hurt(country.damageSources().playerAttack(first), 100.0F);
        }
        core = VerificationWorld.findSalvageObject(country, ContentPlacementIds.originDelivery(deliveryId), new AABB(hollow).inflate(14.0D, 8.0D, 14.0D));
        check.expect(mass != null && mass.stateMachine().phase() == EncounterStateMachine.Phase.STILLED
                        && core != null && core.carriedItem().has(UnderstoryDataComponents.SMALL_ENCOUNTER_EXPOSED.get()),
                "撃破すると塊は消えずに静まり、由来物が縁へ露出する");
        boolean picked = core != null && SalvagePickupService.tryPickup(first, core);
        ItemStack reclaimed = findInventoryItem(first, Items.IRON_HOE);
        check.expect(picked && !reclaimed.isEmpty()
                        && "returned_to_owner".equals(reclaimed.get(UnderstoryDataComponents.ORIGIN_DELIVERY_STATE.get()))
                        && data.phase() == EncounterStateMachine.Phase.COMPLETED
                        && PLAYER_A.toString().equals(data.completedBy()),
                "撃破=救出として由来物を拾い直し、所有者へ返る");
    }

    private static void verifyForestExploration(VerificationChecker check, MinecraftServer server, ServerLevel country,
                                                ServerPlayer first, ServerPlayer second) {
        int pagesPicked = 0;
        for (String shortId : List.of("chapter01/moon_forest/page1", "chapter01/moon_forest/page2", "chapter01/moon_forest/page3", "chapter01/moon_forest/page4", "chapter01/moon_forest/page5",
                "chapter01/moon_forest/end1", "chapter01/moon_forest/end2", "chapter01/moon_forest/end3", "chapter01/moon_forest/end4")) {
            SalvageObjectEntity object = VerificationWorld.findSalvageObject(country, "understory:" + shortId, COUNTRY_WIDE_BOX);
            if (object != null && SalvagePickupService.tryPickup(first, object)) {
                pagesPicked++;
            }
        }
        check.expect(pagesPicked == 9,
                "頁1〜5と結末の欠片4個がクリティカルパス沿いで拾える picked=" + pagesPicked);
        check.expect(ChapterEndingService.endingFragmentCount(first, ChapterProgressData.CHAPTER01_CANONICAL) == fragmentTotal(),
                "結末の欠片が4/4集まる");

        SalvageObjectEntity basketObject = VerificationWorld.findSalvageObject(country, "understory:chapter01/moon_forest/picking_basket", COUNTRY_WIDE_BOX);
        boolean basketPicked = basketObject != null && SalvagePickupService.tryPickup(first, basketObject);
        ItemStack basket = findInventoryItem(first, UnderstoryItems.PICKING_BASKET.get());
        check.expect(basketPicked && !basket.isEmpty()
                        && com.understory.transfer.CarrySchema.portableContainerCapacity(basket) == 4,
                "摘み籠を持って摘み取りの丘へ入れる");

        int beforeA = countNonEmptyInventory(first);
        int beforeB = countNonEmptyInventory(second);
        MoonForestContentService.openLootChest(first, "understory:chapter01/moon_forest/loot_chest_orchard");
        MoonForestContentService.openLootChest(second, "understory:chapter01/moon_forest/loot_chest_orchard");
        int afterFirstOpenA = countNonEmptyInventory(first);
        check.expect(afterFirstOpenA > beforeA && countNonEmptyInventory(second) > beforeB,
                "同じ宝箱の抽選が個別層で全員分ある");
        MoonForestContentService.openLootChest(first, "understory:chapter01/moon_forest/loot_chest_orchard");
        check.expect(countNonEmptyInventory(first) == afterFirstOpenA,
                "宝箱の再開封は個人ごとに一度だけ");
    }

    private static void verifyBossBattle(VerificationChecker check, MinecraftServer server, ServerLevel country,
                                         ServerPlayer first, ServerPlayer second) {
        BlockPos center = MoonWolfService.arenaCenter();
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                country.getChunkSource().getChunk((center.getX() >> 4) + dx, (center.getZ() >> 4) + dz, true);
            }
        }
        first.moveTo(center.getX() + 1.5D, center.getY() + 1.0D, center.getZ() + 0.5D, 0.0F, 0.0F);
        second.moveTo(center.getX() - 1.5D, center.getY() + 1.0D, center.getZ() + 0.5D, 0.0F, 0.0F);
        MoonWolfService.tickEncounter(server);
        MoonWolfData data = MoonWolfService.data(server);
        check.expect(data.state() == MoonWolfData.CombatState.ENGAGED,
                "摘み籠を持って丘へ入ると月欠狼との対峙が始まる");
        check.expect(data.isParticipant(PLAYER_A) && data.isParticipant(PLAYER_B)
                        && data.scaledMaxHealth() == 300.0F,
                "ボスHPが2人参加へスケールする");
        MoonWolfEntity wolf = findWolf(country);
        check.expect(wolf != null, "月欠狼が実体として立つ");
        if (wolf == null) {
            return;
        }

        List<Double> tickMillis = new ArrayList<>();
        int[] elapsed = {0};
        MoonlightCycleData cycle = MoonWolfService.cycleData(server);
        for (int stage = 1; stage <= 3; stage++) {
            advanceToNextFullWindow(server, cycle, elapsed, tickMillis);
            check.expect(cycle.phase() == MoonlightCycleData.Phase.FULL_MOON_WINDOW,
                    stage + "窓目の満月窓へ到達する");
            VerificationWorld.clearInvulnerability(wolf);
            ServerPlayer hitter = stage == 2 ? second : first;
            boolean hit = wolf.hurt(country.damageSources().playerAttack(hitter), 4.0F);
            if (stage < 3) {
                check.expect(hit && data.chargeStage() == stage,
                        stage + "窓目の着弾が1段だけ充填する");
            } else {
                check.expect(hit && data.state() == MoonWolfData.CombatState.RETURNING_LIGHT,
                        "3段目を満たす窓着弾だけが撃破確定になる");
            }
        }
        advance(server, 40, elapsed, tickMillis);
        check.expect(data.state() == MoonWolfData.CombatState.COMPLETED,
                "光の帰還の後に撃破が共有台帳へ確定する");
        check.expect(findWolf(country) == null,
                "狼は殻を残して光へ還り、実体としては残らない");
        double p95 = VerificationWorld.percentile(tickMillis, 0.95D);
        double worst = tickMillis.stream().mapToDouble(Double::doubleValue).max().orElse(-1.0D);
        check.expect(!tickMillis.isEmpty() && p95 <= 50.0D,
                "ボス戦tick負荷 p95 が50ms以内 p95=" + format(p95) + "ms worst=" + format(worst) + "ms");
        TheUnderstory.LOGGER.info("[VS-28] boss performance: samples={} p95={}ms worst={}ms",
                tickMillis.size(), format(p95), format(worst));

        boolean firstReward = hasItem(first, UnderstoryItems.SALVAGE_POUCH.get()) && hasItem(first, UnderstoryItems.MOON_FRAGMENT.get());
        boolean secondReward = hasItem(second, UnderstoryItems.SALVAGE_POUCH.get()) && hasItem(second, UnderstoryItems.MOON_FRAGMENT.get());
        check.expect(firstReward && secondReward && !hasItem(first, UnderstoryItems.PICKING_BASKET.get()),
                "参加者全員へ携行品と月の欠片が個別層で出て、籠は携行品へ受け継がれる");
    }

    private static void verifyEndingVillageAndReturn(VerificationChecker check, MinecraftServer server, ServerLevel country,
                                                     ServerLevel overworld, ServerPlayer first, ServerPlayer second, ServerPlayer lateJoiner) {
        ChapterEndingService.ensureFinalPage(first, ChapterProgressData.CHAPTER01_CANONICAL);
        ChapterEndingService.ensureFinalPage(second, ChapterProgressData.CHAPTER01_CANONICAL);
        check.expect(countItem(first, UnderstoryItems.BLANK_FINAL_PAGE.get()) == 1
                        && countItem(second, UnderstoryItems.BLANK_FINAL_PAGE.get()) == 1,
                "撃破参加者へ白紙の最終頁が1枚ずつ届く");
        ChapterEndingService.openEndingScreen(first, ChapterProgressData.CHAPTER01_CANONICAL);
        VerificationPlayers.CapturingPackets firstPackets = (VerificationPlayers.CapturingPackets) first.connection;
        check.expect(firstPackets.lastOpenEndingScreen() != null && firstPackets.lastOpenEndingScreen().canChoose(),
                "2択の結末綴じ画面が開く");

        selectEnding(first, "full_moon");
        ChapterProgressData.ChapterRecord record = ChapterProgressData.get(server).chapter(ChapterProgressData.CHAPTER01_CANONICAL);
        check.expect(ChapterProgressData.ENDING_FULL_MOON.equals(record.ending)
                        && PLAYER_A.toString().equals(record.binderUuid)
                        && NAME_A.equals(record.binderName),
                "先着の結末Aが共有記録へ一度だけ綴じられる");
        selectEnding(second, "new_moon");
        check.expect(ChapterProgressData.ENDING_FULL_MOON.equals(record.ending),
                "後発の別選択は先着不可逆を崩せない");
        check.expect("binder".equals(PlayerChapterStates.get(first).chapter(ChapterProgressData.CHAPTER01_CANONICAL).endingRole())
                        && "witness".equals(PlayerChapterStates.get(second).chapter(ChapterProgressData.CHAPTER01_CANONICAL).endingRole()),
                "綴じた者と見届けた者が個別層で分かれる");
        for (int i = 0; i < blackoutTicks(); i++) {
            ChapterEndingService.tick(server);
        }
        int effectWaitTicks = 0;
        while (!(record.worldEffectsApplied
                && record.effectFlag("rescuer_move", "completed")
                && record.effectFlag("farm_full", "built")
                && record.effectFlag("village_report_first", "issued"))
                && effectWaitTicks < 200) {
            ChapterEndingService.tick(server);
            effectWaitTicks++;
        }
        boolean endingEffectsApplied = record.worldEffectsApplied
                && record.effectFlag("rescuer_move", "completed")
                && record.effectFlag("farm_full", "built")
                && record.effectFlag("village_report_first", "issued");
        check.expect(endingEffectsApplied,
                "暗転の後に救出・農園・村報が共有世界へ適用される effectWait=" + effectWaitTicks
                        + (endingEffectsApplied ? "" : " " + endingEffectDiagnostics(country, record)));
        MoonlightCycleData endingCycle = MoonWolfService.cycleData(server);
        check.expect(endingCycle.active() && !endingCycle.paused()
                        && endingCycle.phase() == MoonlightCycleData.Phase.WAXING,
                "結末Aで止まっていた月が満ち相から再開する");
        MoonWolfService.tickEncounter(server);
        check.expect(MoonWolfService.cycleData(server).phase() == MoonlightCycleData.Phase.FULL_MOON_WINDOW,
                "結末Aでは一度だけ満月窓を迎える");

        BlockPos villageCenter = driftAnchor("village_center").orElse(new BlockPos(-78, 65, 8));
        first.moveTo(villageCenter.getX() + 0.5D, villageCenter.getY() + 1.0D, villageCenter.getZ() + 0.5D, 0.0F, 0.0F);
        second.moveTo(villageCenter.getX() + 1.5D, villageCenter.getY() + 1.0D, villageCenter.getZ() + 0.5D, 0.0F, 0.0F);
        VillageContentService.handleVillageArrival(first);
        VillageContentService.handleVillageArrival(second);
        // epilogue visualの再生が終わるまで予告交付は遅延される（Issue #591）。
        // 図鑑へ予告頁が載ることを確認するため、visualTicks＋余韻分だけ時間を進めてから評価する。
        {
            net.minecraft.world.level.storage.ServerLevelData levelData = server.getWorldData().overworldData();
            long required = record.blackoutEndsAt + 200L + 40L + 20L;
            if (record.blackoutEndsAt >= 0L && levelData.getGameTime() < required) {
                levelData.setGameTime(required);
            }
        }
        ChapterEndingService.evaluatePlayer(first);
        ChapterEndingService.evaluatePlayer(second);
        check.expect(countItem(first, UnderstoryItems.VILLAGE_JOURNAL.get()) >= 1
                        && countItem(second, UnderstoryItems.VILLAGE_JOURNAL.get()) >= 1,
                "村到達で2人とも読み返しの器を受け取る");
        List<String> guide = VillageBookService.fallbackGuidebookPages(first);
        check.expect(guide.stream().anyMatch(page -> page.contains("むらだより 第1号"))
                        && guide.stream().anyMatch(page -> page.contains("あっちの方角、紙と潮の匂いがするよ"))
                        && guide.stream().anyMatch(page -> page.contains("あんたは月を満ちさせた")),
                "村報・予告頁・史記調の結末が図鑑へ載る");

        BlockPos archive = driftAnchor("village_archive_plot").orElse(new BlockPos(-91, 66, -1));
        lateJoiner.moveTo(archive.getX() + 0.5D, archive.getY() + 1.0D, archive.getZ() + 0.5D, 0.0F, 0.0F);
        VillageContentService.syncJournalCopies(lateJoiner);
        String copyId = ContentPlacementIds.journalCopy(ChapterProgressData.CHAPTER01_CANONICAL, PLAYER_C);
        SalvageObjectEntity copy = VerificationWorld.findSalvageObject(country, copyId, new AABB(archive).inflate(10.0D, 6.0D, 10.0D));
        check.expect(copy != null && copy.targetUuid().isPresent() && PLAYER_C.equals(copy.targetUuid().orElseThrow())
                        && copy.broadcastToPlayer(lateJoiner) && !copy.broadcastToPlayer(first) && !copy.broadcastToPlayer(second),
                "後発加入者へ手記の写しが個別層でだけ見える");
        boolean copyPicked = copy != null && SalvagePickupService.tryPickup(lateJoiner, copy);
        check.expect(copyPicked && ContentPlacementService.placementData(server).hasAcquired(copyId, PLAYER_C),
                "手記の写しは対象本人だけが拾って個別取得になる");

        BlockPos commonBin = VillageCommonBinService.anchorPos();
        check.expect(commonBin != null, "村共同箱の位置を解決できる");
        if (commonBin != null) {
            boolean returnedA = TransferService.enterVillageCommonBin(first, server, commonBin);
            boolean returnedB = TransferService.enterVillageCommonBin(second, server, commonBin);
            check.expect(returnedA && returnedB
                            && first.level().dimension().equals(overworld.dimension())
                            && second.level().dimension().equals(overworld.dimension()),
                    "村共同箱から2人とも現実へ帰れる");
            PlayerPrologueState prologueA = first.getData(UnderstoryAttachments.PLAYER_PROLOGUE.get());
            check.expect(prologueA.completed()
                            && "village_common_bin".equals(prologueA.firstReturnRoute()),
                    "村が初回帰還点として序章完了へ記録される");
        }
    }

    private static void cleanupDynamicEntities(ServerLevel country, List<NomiEntity> ensuredNomis) {
        for (NomiEntity nomi : ensuredNomis) {
            nomi.discard();
        }
        for (SalvageObjectEntity entity : country.getEntitiesOfClass(SalvageObjectEntity.class, COUNTRY_WIDE_BOX)) {
            String id = entity.placementId();
            if (id.startsWith(ContentPlacementIds.discardObjectOwnerPrefix(PLAYER_A))
                    || id.startsWith(ContentPlacementIds.discardObjectOwnerPrefix(PLAYER_B))
                    || id.startsWith(ContentPlacementIds.discardObjectOwnerPrefix(PLAYER_C))
                    || id.startsWith(ContentPlacementIds.originDeliveryOwnerPrefix(PLAYER_A))
                    || id.startsWith(ContentPlacementIds.originDeliveryOwnerPrefix(PLAYER_B))
                    || id.startsWith(ContentPlacementIds.originDeliveryOwnerPrefix(PLAYER_C))
                    || id.startsWith(ContentPlacementIds.journalCopy(ChapterProgressData.CHAPTER01_CANONICAL, PLAYER_A))
                    || id.startsWith(ContentPlacementIds.journalCopy(ChapterProgressData.CHAPTER01_CANONICAL, PLAYER_B))
                    || id.startsWith(ContentPlacementIds.journalCopy(ChapterProgressData.CHAPTER01_CANONICAL, PLAYER_C))) {
                entity.discard();
            }
        }
        for (NomiEntity nomi : country.getEntitiesOfClass(NomiEntity.class, COUNTRY_WIDE_BOX,
                entity -> PLAYER_A.equals(entity.getOwnerUUID()) || PLAYER_B.equals(entity.getOwnerUUID()))) {
            nomi.discard();
        }
        for (MolderMassEntity mass : country.getEntitiesOfClass(MolderMassEntity.class, COUNTRY_WIDE_BOX)) {
            mass.discard();
        }
        for (MoonWolfEntity wolf : country.getEntitiesOfClass(MoonWolfEntity.class, COUNTRY_WIDE_BOX)) {
            wolf.discard();
        }
    }


    private static double horizontalDistance(BlockPos a, BlockPos b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    private static void placeOwnedL2(ServerLevel overworld, BlockPos pos, UUID owner, String name) {
        overworld.setBlock(pos, UnderstoryBlocks.L2_TRASH_BIN.get().defaultBlockState(), 3);
        if (overworld.getBlockEntity(pos) instanceof L2TrashBinBlockEntity bin) {
            bin.setOwner(owner, name);
        }
    }

    private static String endingEffectDiagnostics(ServerLevel level, ChapterProgressData.ChapterRecord record) {
        StringBuilder states = new StringBuilder();
        for (String effectId : List.of("moon_cycle_full", "farm_full", "rescuer_move", "letters_move", "village_report_first")) {
            if (states.length() > 0) {
                states.append(' ');
            }
            states.append(effectId).append('=').append(record.effectState(effectId));
        }
        BlockPos hut = moonAnchor("moon_view_hut").orElse(new BlockPos(314, 65, 16));
        var area = VillageNpcService.moonElderRescueArea(level, hut);
        int loaded = 0;
        int total = 0;
        for (long chunkKey : area.chunkKeys()) {
            total++;
            if (level.entityManager.areEntitiesLoaded(chunkKey)) {
                loaded++;
            }
        }
        return states.append(" elderSections=").append(loaded).append('/').append(total).toString();
    }

    private static void resetRecord(ChapterProgressData.ChapterRecord record) {
        record.ending = "";
        record.binderUuid = "";
        record.binderName = "";
        record.boundAt = -1L;
        record.blackoutEndsAt = -1L;
        record.blackoutTicksRemaining = 0;
        record.worldEffectsApplied = false;
        record.clearEffectStatesForTest();
        record.witnessNames.clear();
    }

    private static CompoundTag save(SavedData data, MinecraftServer server) {
        return data.save(new CompoundTag(), server.registryAccess());
    }

    private static void advanceToNextFullWindow(MinecraftServer server, MoonlightCycleData cycle, int[] elapsed, List<Double> tickMillis) {
        boolean leftWindow = cycle.phase() != MoonlightCycleData.Phase.FULL_MOON_WINDOW;
        for (int i = 0; i < 1000; i++) {
            advance(server, 1, elapsed, tickMillis);
            if (cycle.phase() != MoonlightCycleData.Phase.FULL_MOON_WINDOW) {
                leftWindow = true;
            }
            if (leftWindow && cycle.phase() == MoonlightCycleData.Phase.FULL_MOON_WINDOW) {
                return;
            }
        }
    }

    private static void advance(MinecraftServer server, int ticks, int[] elapsed, List<Double> tickMillis) {
        for (int i = 0; i < ticks; i++) {
            long start = System.nanoTime();
            MoonWolfService.tickEncounter(server);
            tickMillis.add((System.nanoTime() - start) / 1_000_000.0D);
            elapsed[0]++;
        }
    }

    private static MoonWolfEntity findWolf(ServerLevel level) {
        return level.getEntitiesOfClass(MoonWolfEntity.class,
                        new AABB(MoonWolfService.arenaCenter()).inflate(52.0D, 14.0D, 52.0D),
                        entity -> !entity.isRemoved())
                .stream().findFirst().orElse(null);
    }

    private static long countPlacementEntities(ServerLevel level, String prefix) {
        return level.getEntitiesOfClass(SalvageObjectEntity.class, COUNTRY_WIDE_BOX,
                entity -> entity.placementId().startsWith(prefix) && !entity.isRemoved()).size();
    }

    private static ItemStack findInventoryItem(ServerPlayer player, Item item) {
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(item)) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    private static boolean hasItem(ServerPlayer player, Item item) {
        return player.getInventory().contains(stack -> stack.is(item));
    }

    private static int countItem(ServerPlayer player, Item item) {
        return player.getInventory().countItem(item);
    }

    private static int countNonEmptyInventory(ServerPlayer player) {
        int count = 0;
        for (ItemStack stack : player.getInventory().items) {
            if (!stack.isEmpty()) {
                count++;
            }
        }
        return count;
    }

    private static Optional<BlockPos> driftAnchor(String name) {
        var layout = com.understory.content.UnderstoryContentManager.reefLayout(
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("understory", "drift_beach"));
        if (layout == null || layout.anchor(name) == null) {
            return Optional.empty();
        }
        var pos = layout.anchor(name).position();
        return Optional.of(new BlockPos(pos.x(), pos.y(), pos.z()));
    }

    private static Optional<BlockPos> moonAnchor(String name) {
        var layout = com.understory.content.UnderstoryContentManager.reefLayout(
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("understory", "moon_forest"));
        if (layout == null || layout.anchor(name) == null) {
            return Optional.empty();
        }
        var pos = layout.anchor(name).position();
        return Optional.of(new BlockPos(pos.x(), pos.y(), pos.z()));
    }

    private static Map<BlockPos, VerificationWorld.BlockSnapshot> snapshotChapterAreas(ServerLevel level) {
        Map<BlockPos, VerificationWorld.BlockSnapshot> snapshots = new LinkedHashMap<>();
        BlockPos farm = driftAnchor("village_farm_expansion_plot").orElse(new BlockPos(-89, 64, 33));
        BlockPos orchard = moonAnchor("unwritten_orchard").orElse(new BlockPos(286, 66, 33));
        BlockPos hut = moonAnchor("moon_view_hut").orElse(new BlockPos(314, 65, 16));
        snapshots.putAll(VerificationWorld.snapshotBox(level, farm.offset(-6, -1, -5), farm.offset(6, 4, 5)));
        snapshots.putAll(VerificationWorld.snapshotBox(level, orchard.offset(-8, -1, -8), orchard.offset(8, 14, 8)));
        snapshots.putAll(VerificationWorld.snapshotBox(level, hut.offset(-3, -1, -3), hut.offset(3, 4, 3)));
        return snapshots;
    }

    private record ElderSnapshot(double x, double y, double z, Set<String> tags) {
    }

    private static Map<UUID, ElderSnapshot> captureElders(ServerLevel level) {
        Map<UUID, ElderSnapshot> snapshots = new LinkedHashMap<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof Villager villager && "moon_viewing_elder".equals(VillageNpcService.roleOf(villager))) {
                snapshots.put(villager.getUUID(), new ElderSnapshot(villager.getX(), villager.getY(), villager.getZ(), new HashSet<>(villager.getTags())));
            }
        }
        return snapshots;
    }

    private static void restoreElders(ServerLevel level, Map<UUID, ElderSnapshot> snapshots) {
        for (Entity entity : level.getAllEntities()) {
            if (!(entity instanceof Villager villager) || !"moon_viewing_elder".equals(VillageNpcService.roleOf(villager))) {
                continue;
            }
            ElderSnapshot snapshot = snapshots.get(villager.getUUID());
            if (snapshot == null) {
                villager.discard();
                continue;
            }
            villager.setPos(snapshot.x(), snapshot.y(), snapshot.z());
            for (String tag : Set.copyOf(villager.getTags())) {
                if (!snapshot.tags().contains(tag)) {
                    villager.removeTag(tag);
                }
            }
            for (String tag : snapshot.tags()) {
                villager.addTag(tag);
            }
        }
    }


    private static Set<UUID> captureSalvageObjects(ServerLevel level) {
        Set<UUID> ids = new HashSet<>();
        for (SalvageObjectEntity entity : level.getEntitiesOfClass(SalvageObjectEntity.class, COUNTRY_WIDE_BOX)) {
            ids.add(entity.getUUID());
        }
        return ids;
    }

    /** 既に拾われた配置を検証用に一時出し直しても、復元後の世界へ新しい実体を残さない。 */
    private static void discardNewSalvageObjects(ServerLevel level, Set<UUID> before) {
        for (SalvageObjectEntity entity : level.getEntitiesOfClass(SalvageObjectEntity.class, COUNTRY_WIDE_BOX)) {
            if (!before.contains(entity.getUUID())) {
                entity.discard();
            }
        }
    }

    private static Set<UUID> captureEndingDisplays(ServerLevel level) {
        Set<UUID> ids = new HashSet<>();
        for (SalvageObjectEntity entity : level.getEntitiesOfClass(SalvageObjectEntity.class, COUNTRY_WIDE_BOX)) {
            if (entity.placementId() != null && (entity.placementId().startsWith("chapter01_") || entity.placementId().startsWith("decor:chapter01_"))) {
                ids.add(entity.getUUID());
            }
        }
        return ids;
    }

    private static void restoreEndingDisplays(ServerLevel level, Set<UUID> before) {
        for (SalvageObjectEntity entity : level.getEntitiesOfClass(SalvageObjectEntity.class, COUNTRY_WIDE_BOX)) {
            if (entity.placementId() != null && (entity.placementId().startsWith("chapter01_") || entity.placementId().startsWith("decor:chapter01_")) && !before.contains(entity.getUUID())) {
                entity.discard();
            }
        }
    }

    private static String format(double value) {
        return String.format(java.util.Locale.ROOT, "%.2f", value);
    }

    private static void finish(VerificationChecker check) {
        check.finish("vs28");
    }


    private static int blackoutTicks() {
        var chapter = UnderstoryContentManager.chapter(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, ChapterProgressData.CHAPTER01_CANONICAL));
        return chapter == null ? 200 : chapter.ending().map(e -> e.blackout().durationTicks()).orElse(200);
    }

    private static int fragmentTotal() {
        var chapter = UnderstoryContentManager.chapter(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, ChapterProgressData.CHAPTER01_CANONICAL));
        return chapter == null ? 0 : chapter.ending().map(e -> e.fragmentCount()).orElse(0);
    }

    /** clientの正規flowどおり、開かれた画面のgenerationを読んで選択を送るtest helper。 */
    private static void selectEnding(ServerPlayer player, String choice) {
        long generation = ChapterProgressData.get(player.server).chapter(ChapterProgressData.CHAPTER01_CANONICAL).screenGeneration;
        ChapterEndingService.handleSelect(player, ChapterProgressData.CHAPTER01_CANONICAL, choice, generation);
    }
}
