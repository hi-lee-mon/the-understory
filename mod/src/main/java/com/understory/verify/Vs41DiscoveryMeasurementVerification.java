package com.understory.verify;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.PlayerMeasurementState;
import com.understory.attachment.PlayerNomiState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.block.UnderstoryBlocks;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.discard.DiscardHeapService;
import com.understory.discard.DiscardSiteService;
import com.understory.encounter.EncounterStateMachine;
import com.understory.encounter.MolderMassEntity;
import com.understory.encounter.MolderMassService;
import com.understory.encounter.MoonWolfEntity;
import com.understory.encounter.SmallEncounterData;
import com.understory.foreign.UnderstoryEntities;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.measurement.MeasurementEvents;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.measurement.MeasurementService;
import com.understory.network.MeasurementClientHelloPayload;
import com.understory.network.MeasurementControlPayload;
import com.understory.nomi.NomiEntity;
import com.understory.nomi.NomiService;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementIds;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.salvage.SalvagePickupService;
import com.understory.trashbin.L1TrashBinBlockEntity;
import com.understory.trashbin.L1TrashBinService;
import com.understory.trashbin.L2TrashBinBlockEntity;
import com.understory.transfer.TransferService;
import com.understory.village.MoonForestContentService;
import com.understory.village.VillageNpcService;
import com.understory.world.SharedWorldStateData;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** HG-0107d/VS-41：気づき・拾得・moment計測の実発火fixture。 */
public final class Vs41DiscoveryMeasurementVerification {
    private static final UUID PLAYER_A = UUID.fromString("9f037e09-c0cb-3564-9bb9-efaa6e53acce");
    private static final BlockPos L1_BIN = new BlockPos(100, 80, 100);
    private static final BlockPos L2_BIN = new BlockPos(110, 80, 100);
    private static final List<String> IMPLEMENTED_MOMENTS = List.of(
            "M-OP1", "M-OP2",
            "M-00-1", "M-00-2", "M-00-3", "M-00-4", "M-00-5", "M-00-6", "M-00-7", "M-00-8",
            "M-01-1", "M-01-2", "M-01-3", "M-01-4", "M-01-5", "M-01-6");
    private static boolean tickStarted;
    private static boolean wolfProbeSatisfied;
    private static MoonWolfEntity preparedWolf;
    private static final int VISIBLE_CHUNK_TICKET_RADIUS = 0;
    private static final TicketType<ChunkPos> VISIBILITY_TICKET = TicketType.create(
            "understory_vs41_visibility", java.util.Comparator.comparingLong(ChunkPos::toLong));
    private static ChunkPos preparedWolfChunk;

    private Vs41DiscoveryMeasurementVerification() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs41verify", "false"))) {
            return;
        }
        if (pendingRun != null) {
            runVerification(event.getServer());
            return;
        }
        if (tickStarted) {
            return;
        }
        if (!"verify".equals(System.getProperty("understory.vs41phase", "write"))
                && event.getServer().getTickCount() == 10 && preparedWolf == null) {
            prepareMoonWolfProbe(event.getServer());
            return;
        }
        if (event.getServer().getTickCount() < 20) {
            return;
        }
        tickStarted = true;
        if ("verify".equals(System.getProperty("understory.vs41phase", "write"))) {
            runRestartVerification(event.getServer());
        } else {
            runVerification(event.getServer());
        }
    }

    private static PendingRun pendingRun;

    private static void runVerification(MinecraftServer server) {
        if (pendingRun != null) {
            PendingRun run = pendingRun;
            pendingRun = null;
            run.finish(server);
            return;
        }
        pendingRun = PendingRun.start(server);
    }

    /** 初回tickで世界操作を行い、次tickでプレイヤーticketとentity sectionの反映後に評価する。 */
    private static final class PendingRun {
        private final VerificationChecker check;
        private final MeasurementService service;
        private final CompoundTag sharedSnapshot;
        private final CompoundTag placementSnapshot;
        private final CompoundTag encounterSnapshot;
        private boolean finished;
        private final List<Entity> cleanupEntities = new ArrayList<>();
        private final Map<BlockPos, BlockState> overworldBlocks = new HashMap<>();
        private final Map<BlockPos, BlockState> firstViewBlocks = new HashMap<>();
        private final Map<BlockPos, BlockState> discardSiteBlocks = new HashMap<>();
        private ServerPlayer player;
        private PlayerDiscards discardSnapshot;
        private PlayerNomiState nomiSnapshot;

        private PendingRun(MinecraftServer server) {
            check = new VerificationChecker("VS41", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
            service = MeasurementService.of(server);
            sharedSnapshot = DiscardSiteService.sharedData(server).save(new CompoundTag(), server.registryAccess());
            placementSnapshot = ContentPlacementService.placementData(server).save(new CompoundTag(), server.registryAccess());
            encounterSnapshot = MolderMassService.data(server).save(new CompoundTag(), server.registryAccess());
        }

        private static PendingRun start(MinecraftServer server) {
            PendingRun run = new PendingRun(server);
            if (!run.service.isActive()) {
                run.check.expect(server.getCommands().getDispatcher().getRoot().getChild("understory_measure") == null,
                        "measurement inactive時はdiscovery fixtureを起動しない");
                run.finish(server);
                return run;
            }
            try {
                ServerLevel overworld = server.overworld();
                ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
                run.player = VerificationPlayers.realPlayer(overworld, PLAYER_A, "MeasureA");
                run.discardSnapshot = run.player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
                run.nomiSnapshot = run.player.getData(UnderstoryAttachments.PLAYER_NOMI.get());
                ChannelAttributes.getOrCreateAdHocChannels(run.player.connection.getConnection()).add(MeasurementControlPayload.TYPE.id());
                run.service.handlePlayerLogin(run.player);
                run.service.handleClientHello(run.player, new MeasurementClientHelloPayload("unknown", "", 8, false, "not_implemented", false));
                registerInPlayerList(server, run.player);
                verifyLegacyMeasurementStateMigration(run.check);

                placeOwnedL1(overworld, L1_BIN, PLAYER_A, "MeasureA", run.overworldBlocks);
                placeOwnedL2(overworld, L2_BIN, PLAYER_A, "MeasureA", run.overworldBlocks);
                verifyInvitationMoment(overworld, run.player);
                seedSmallChoiceDiscard(run.player);
                verifyTransferAndReturnBin(server, overworld, run.player);
                verifyNomi(country, run.player, run.cleanupEntities);
                verifyFirstView(server, country, run.player, run.firstViewBlocks, run.check);
                verifyAnchorMoments(country, run.player);
                verifySmallEncounter(server, country, run.player, run.cleanupEntities);
                verifyPickups(country, run.player, run.cleanupEntities);
                verifyDiscardGenerated(server, country, run.player, run.discardSiteBlocks);
                MeasurementGameplayService.recordMoonRootOpened(run.player);
                verifyMoonViewingElderInteraction(country, run.player);
                verifyMoonWolfSeen(country, run.player, run.cleanupEntities, run.check);
            } catch (Exception e) {
                run.check.expect(false, "VS41 fixtureで例外が発生しない");
                TheUnderstory.LOGGER.error("[VS-41] fixture exception", e);
            }
            return run;
        }

        private void finish(MinecraftServer server) {
            if (finished) {
                return;
            }
            finished = true;
            try {
                if (player != null) {
                    java.util.List<MoonWolfEntity> scanned = player.level().getEntitiesOfClass(MoonWolfEntity.class,
                            player.getBoundingBox().inflate(28.0D), entity -> !entity.isRemoved());
                    check.expect(preparedWolf != null && scanned.contains(preparedWolf),
                            "wolf sighting fixtureのentityがvisible storageから走査できる scanned=" + scanned.size());
                    MeasurementGameplayService.evaluateMoonWolfPatrolSeen(player);
                    check.expect(player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get()).firedMoments().contains("M-01-6"),
                            "wolf patrol scannerが登録済みentityからM-01-6を発火する");
                    player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), discardSnapshot);
                    player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), nomiSnapshot);
                    verifyRows(check, service, player);
                }
            } catch (Exception e) {
                check.expect(false, "VS41 finishで例外が発生しない");
                TheUnderstory.LOGGER.error("[VS-41] finish exception", e);
            } finally {
                for (Entity entity : cleanupEntities) {
                    if (!entity.isRemoved()) {
                        entity.discard();
                    }
                }
                removeMassesNearHollow(server);
                restoreBlocks(server.overworld(), overworldBlocks);
                ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
                if (country != null) {
                    if (preparedWolfChunk != null) {
                        country.getChunkSource().removeRegionTicket(
                                VISIBILITY_TICKET, preparedWolfChunk, VISIBLE_CHUNK_TICKET_RADIUS, preparedWolfChunk);
                        preparedWolfChunk = null;
                    }
                    restoreBlocks(country, firstViewBlocks);
                    restoreBlocks(country, discardSiteBlocks);
                }
                DiscardSiteService.sharedData(server).restoreFrom(sharedSnapshot, server.registryAccess());
                ContentPlacementService.placementData(server).restoreFrom(placementSnapshot, server.registryAccess());
                MolderMassService.data(server).restoreFrom(encounterSnapshot, server.registryAccess());
                pendingRun = null;
            }
            check.finish("vs41");
        }
    }

    private static void runRestartVerification(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS41R", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
        MeasurementService service = MeasurementService.of(server);
        try {
            ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
            Path playerData = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(PLAYER_A + ".dat");
            check.expect(Files.exists(playerData), "再起動前のplayerdataが残っている");
            ServerPlayer player = VerificationPlayers.realPlayer(country, PLAYER_A, "MeasureA");
            CompoundTag saved = Files.exists(playerData)
                    ? NbtIo.readCompressed(playerData, NbtAccounter.unlimitedHeap())
                    : new CompoundTag();
            player.load(saved);
            PlayerMeasurementState state = player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get());
            check.expect(state.firedMoments().containsAll(IMPLEMENTED_MOMENTS)
                            && state.discardFirstView(),
                    "16件のmomentとfirst view dedupがplayerdataから読める");
            ChannelAttributes.getOrCreateAdHocChannels(player.connection.getConnection()).add(MeasurementControlPayload.TYPE.id());
            service.handlePlayerLogin(player);
            service.handleClientHello(player, new MeasurementClientHelloPayload("unknown", "", 8, false, "not_implemented", false));
            check.expect(service.awaitQuiescence(5000), "restart verify writer quiescent before baseline");
            Path path = service.outputDirectory().resolve(service.sessionFileName(player));
            long before = count(readRows(path), MeasurementEvents.MOMENT_FIRED);
            long beforeFirstView = count(readRows(path), MeasurementEvents.DISCARD_FIRST_VIEW);
            for (String moment : IMPLEMENTED_MOMENTS) {
                MeasurementGameplayService.fireMoment(player, moment);
            }
            Long packedPlot = DiscardSiteService.sharedData(server).communalPlotAssignments().get(PLAYER_A);
            BlockPos plotCenter = packedPlot == null
                    ? DiscardHeapService.assignCommunalPlot(server, PLAYER_A)
                    : BlockPos.of(packedPlot);
            clearFirstViewCorridor(country, plotCenter);
            Vec3 firstViewTarget = Vec3.atCenterOf(plotCenter.above(2));
            moveFacing(player, country, plotCenter.getX() + 5.5D, plotCenter.getY() + 1.0D, plotCenter.getZ() + 0.5D, firstViewTarget);
            face(player, firstViewTarget);
            for (int i = 0; i < 10; i++) {
                MeasurementGameplayService.evaluateDiscardFirstView(player, 5);
            }
            check.expect(service.awaitQuiescence(5000), "restart verify writer quiescent after duplicate probe");
            long after = count(readRows(path), MeasurementEvents.MOMENT_FIRED);
            long afterFirstView = count(readRows(path), MeasurementEvents.DISCARD_FIRST_VIEW);
            check.expect(after == before && afterFirstView == beforeFirstView,
                    "再起動後に同じmoment/first viewを評価しても重複発火しない moments=" + before + "->" + after
                            + " first_view=" + beforeFirstView + "->" + afterFirstView);
        } catch (Exception e) {
            check.expect(false, "VS41 restart fixtureで例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-41] restart fixture exception", e);
        }
        check.finish("vs41_restart");
    }

    private static void verifyLegacyMeasurementStateMigration(VerificationChecker check) {
        CompoundTag legacy = new CompoundTag();
        legacy.putInt("schema_version", 2);
        net.minecraft.nbt.ListTag moments = new net.minecraft.nbt.ListTag();
        moments.add(net.minecraft.nbt.StringTag.valueOf("M-00-1"));
        legacy.put("fired_moments", moments);
        legacy.putString("current_isle", "understory:drift_beach");
        PlayerMeasurementState migrated = PlayerMeasurementState.fromTag(legacy);
        CompoundTag roundtrip = migrated.toTag();
        PlayerMeasurementState reread = PlayerMeasurementState.fromTag(roundtrip);
        check.expect(migrated.schemaVersion() == PlayerMeasurementState.CURRENT_SCHEMA_VERSION
                        && migrated.firedMoments().contains("M-00-1")
                        && !migrated.discardFirstView()
                        && reread.discardFirstView() == migrated.discardFirstView()
                        && reread.firedMoments().equals(migrated.firedMoments()),
                "player_measurement v2はfirst view未発火のままv3へ移行しroundtripできる");
    }

    private static void verifyInvitationMoment(ServerLevel overworld, ServerPlayer player) {
        if (overworld.getBlockEntity(L1_BIN) instanceof L1TrashBinBlockEntity bin) {
            L1TrashBinService.depositPostItem(bin, new ItemStack(UnderstoryItems.INVITATION_CARD.get()));
            MeasurementGameplayService.recordInvitationPostOpened(player, bin);
        }
    }

    /** 初回帰還の小選択leftは、現実で小選択対象を捨てた履歴があるときだけ確定する。 */
    private static void seedSmallChoiceDiscard(ServerPlayer player) {
        PlayerDiscards discards = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), discards.withDiscard(new PlayerDiscards.DiscardRecord(
                "understory:molder_plank", 1, player.serverLevel().getGameTime(), "molder_material", "prologue")));
    }

    private static void verifyTransferAndReturnBin(MinecraftServer server, ServerLevel overworld, ServerPlayer player) {
        Optional<Integer> mouth = TransferService.enterBin(player, PLAYER_A, L2_BIN, server);
        if (mouth.isPresent()) {
            TransferService.enterMouth(player, mouth.orElseThrow(), server);
        }
        Vec3 target = Vec3.atCenterOf(L2_BIN);
        moveFacing(player, overworld, L2_BIN.getX() + 0.5D, L2_BIN.getY() + 1.0D, L2_BIN.getZ() + 4.5D, target);
        for (int i = 0; i < 6; i++) {
            MeasurementGameplayService.evaluateReturnBinView(player, 5);
        }
        boolean early = player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get()).firedMoments().contains("M-00-8");
        if (early) {
            TheUnderstory.LOGGER.warn("[VS-41] return bin fired before dwell completed");
        }
        for (int i = 0; i < 2; i++) {
            MeasurementGameplayService.evaluateReturnBinView(player, 5);
        }
    }

    private static void verifyNomi(ServerLevel country, ServerPlayer player, List<Entity> cleanupEntities) {
        BlockPos seat = anchor("drift_beach", "nomi_seat_rock");
        if (seat == null) {
            return;
        }
        moveFacing(player, country, seat.getX() + 1.5D, seat.getY() + 1.0D, seat.getZ() + 0.5D, Vec3.atCenterOf(seat));
        NomiEntity nomi = NomiService.evaluatePlayer(player, country.getGameTime());
        if (nomi != null) {
            cleanupEntities.add(nomi);
            ItemStack nameTag = new ItemStack(Items.NAME_TAG);
            nameTag.set(DataComponents.CUSTOM_NAME, Component.literal("ミズタマリ"));
            player.setItemInHand(InteractionHand.MAIN_HAND, nameTag);
            nomi.mobInteract(player, InteractionHand.MAIN_HAND);
        }
    }

    /** 月見翁の実interact handlerを通し、役割tagからmeasurement hookまでの結線を見る。 */
    private static void verifyMoonViewingElderInteraction(ServerLevel country, ServerPlayer player) {
        BlockPos hut = anchor("moon_forest", "moon_view_hut");
        if (hut != null) {
            moveFacing(player, country, hut.getX() + 1.5D, hut.getY() + 1.0D, hut.getZ() + 0.5D, Vec3.atCenterOf(hut));
        }
        Villager elder = new Villager(EntityType.VILLAGER, country);
        elder.getPersistentData().putString(VillageNpcService.ROLE_TAG, "moon_viewing_elder");
        MoonForestContentService.onEntityInteract(new PlayerInteractEvent.EntityInteract(player, InteractionHand.MAIN_HAND, elder));
    }

    private static void verifyFirstView(MinecraftServer server, ServerLevel country, ServerPlayer player,
                                        Map<BlockPos, BlockState> blockSnapshot, VerificationChecker check) {
        PlayerDiscards discards = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), discards.withPrimaryInvitationTriggered());
        BlockPos center = DiscardHeapService.assignCommunalPlot(server, PLAYER_A);
        blockSnapshot.putAll(snapshotBox(country, center, 7, 6));
        clearFirstViewCorridor(country, center);
        Vec3 target = Vec3.atCenterOf(center.above(2));
        moveFacing(player, country, center.getX() + 5.5D, center.getY() + 1.0D, center.getZ() + 0.5D, target);
        player.setYRot(player.getYRot() + 180.0F);
        player.setYHeadRot(player.getYRot());
        for (int i = 0; i < 8; i++) {
            MeasurementGameplayService.evaluateDiscardFirstView(player, 5);
        }
        boolean proximityOnlyFired = player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get()).discardFirstView();
        check.expect(!proximityOnlyFired, "first viewは近接だけ・視線なしでは発火しない");
        face(player, target);
        for (int i = 0; i < 6; i++) {
            MeasurementGameplayService.evaluateDiscardFirstView(player, 5);
        }
        boolean beforeDwell = player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get()).discardFirstView();
        check.expect(!beforeDwell, "first viewは滞留完了前では発火しない");
        for (int i = 0; i < 2; i++) {
            MeasurementGameplayService.evaluateDiscardFirstView(player, 5);
        }
    }

    private static void verifyAnchorMoments(ServerLevel country, ServerPlayer player) {
        verifyAnchor(country, player, "drift_beach", "landing_point", 4);
        verifyAnchor(country, player, "drift_beach", "predecessor_shore", 8);
        verifyAnchor(country, player, "drift_beach", "scenic_cape", 8);
        verifyAnchor(country, player, "moon_forest", "letter_path_entrance", 4);
    }

    private static void verifyAnchor(ServerLevel country, ServerPlayer player, String reef, String anchorName, int evaluations) {
        BlockPos anchor = anchor(reef, anchorName);
        if (anchor == null) {
            return;
        }
        moveFacing(player, country, anchor.getX() + 0.5D, anchor.getY() + 1.0D, anchor.getZ() + 0.5D, Vec3.atCenterOf(anchor));
        for (int i = 0; i < evaluations; i++) {
            MeasurementGameplayService.evaluateMomentAnchors(player, 5);
        }
    }

    private static void verifySmallEncounter(MinecraftServer server, ServerLevel country, ServerPlayer player, List<Entity> cleanupEntities) {
        SmallEncounterData data = MolderMassService.data(server);
        data.selectFallbackCore();
        data.addParticipant(player.getUUID());
        data.transition(EncounterStateMachine.Phase.STILLED);
        BlockPos hollow = MolderMassService.hollowAnchor();
        if (hollow != null) {
            moveFacing(player, country, hollow.getX() + 1.5D, hollow.getY() + 1.0D, hollow.getZ() + 0.5D, Vec3.atCenterOf(hollow));
        }
        // 一度は未完のまま離れ、その後に終わらせた系列で、小選択leftと遭遇完了の両方の確定点を通す。
        MolderMassService.markPersonalUnfinishedForPlayer(player, data, "left", country.getGameTime());
        MolderMassService.onOriginPicked(player, MolderMassService.FALLBACK_PLACEMENT_ID);
    }

    private static void verifyPickups(ServerLevel country, ServerPlayer player, List<Entity> cleanupEntities) {
        player.getInventory().clearContent();
        pickStatic(country, player, "understory:chapter01/drift_beach/tx00_f01_moon_picture",
                new ItemStack(Items.WRITTEN_BOOK), cleanupEntities);
        pickStatic(country, player, "understory:chapter01/moon_forest/calendar",
                new ItemStack(Items.WRITTEN_BOOK), cleanupEntities);
        pickStatic(country, player, "understory:chapter01/moon_forest/picking_basket",
                new ItemStack(UnderstoryItems.PICKING_BASKET.get()), cleanupEntities);

        String placementId = ContentPlacementIds.discardObjectBase(PLAYER_A, "molder_material", "understory:molder_plank") + ":1";
        ItemStack own = new ItemStack(UnderstoryItems.MOLDER_PLANK.get());
        own.set(UnderstoryDataComponents.ORIGIN.get(), OriginData.of(
                PLAYER_A, "MeasureA", "現実", "molder_material", "自分の区画に届いた物"));
        SalvageObjectEntity entity = spawnSalvage(country, player, placementId, own, cleanupEntities);
        if (entity != null) {
            SalvagePickupService.tryPickup(player, entity);
        }
    }

    private static void pickStatic(ServerLevel country, ServerPlayer player, String placementId, ItemStack stack,
                                   List<Entity> cleanupEntities) {
        SalvageObjectEntity entity = spawnSalvage(country, player, placementId, stack, cleanupEntities);
        if (entity != null) {
            SalvagePickupService.tryPickup(player, entity);
        }
    }

    private static SalvageObjectEntity spawnSalvage(ServerLevel country, ServerPlayer player, String placementId,
                                                    ItemStack stack, List<Entity> cleanupEntities) {
        SalvageObjectEntity entity = new SalvageObjectEntity(UnderstoryEntities.SALVAGE_OBJECT.get(), country);
        entity.configure(placementId, SalvageObjectData.WORLD_UNIQUE, Optional.empty(), Optional.empty(), stack);
        entity.setPos(player.getX(), player.getY(), player.getZ());
        if (!country.addFreshEntity(entity)) {
            return null;
        }
        cleanupEntities.add(entity);
        return entity;
    }

    private static void verifyDiscardGenerated(MinecraftServer server, ServerLevel country, ServerPlayer player,
                                               Map<BlockPos, BlockState> blockSnapshot) {
        BlockPos site = DiscardSiteService.assignSite(server, PLAYER_A);
        blockSnapshot.putAll(snapshotBox(country, site, 4, 5));
        DiscardSiteService.onObjectDiscarded(server, player, DiscardSiteService.DiscardObjectKind.L1_BIN);
    }

    private static void prepareMoonWolfProbe(MinecraftServer server) {
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        BlockPos hollow = MolderMassService.hollowAnchor();
        if (country == null || hollow == null) {
            return;
        }
        Vec3 base = new Vec3(hollow.getX() + 0.5D, hollow.getY() + 42.0D, hollow.getZ() + 0.5D);
        ChunkPos chunkPos = new ChunkPos(((int) Math.floor(base.x)) >> 4, ((int) Math.floor(base.z)) >> 4);
        country.getChunkSource().addRegionTicket(VISIBILITY_TICKET, chunkPos, VISIBLE_CHUNK_TICKET_RADIUS, chunkPos);
        country.getChunkSource().getChunk(chunkPos.x, chunkPos.z, true);
        preparedWolfChunk = chunkPos;
        MoonWolfEntity wolf = new MoonWolfEntity(UnderstoryEntities.MOON_WOLF.get(), country);
        wolf.setPos(base.x + 5.0D, base.y, base.z);
        wolf.setNoAi(true);
        wolf.setNoGravity(true);
        if (country.addFreshEntity(wolf)) {
            preparedWolf = wolf;
        }
    }

    private static void verifyMoonWolfSeen(ServerLevel country, ServerPlayer player, List<Entity> cleanupEntities,
                                           VerificationChecker check) {
        MoonWolfEntity wolf = preparedWolf;
        if (wolf == null || wolf.isRemoved()) {
            TheUnderstory.LOGGER.warn("[VS-41] wolf probe prepared spawn missing");
            return;
        }
        cleanupEntities.add(wolf);
        Vec3 target = wolf.getEyePosition();
        moveFacing(player, country, wolf.getX() - 5.0D, wolf.getY(), wolf.getZ(), target);
        Vec3 direction = target.subtract(player.getEyePosition());
        double dot = direction.lengthSqr() < 1.0E-6D ? 1.0D
                : player.getLookAngle().normalize().dot(direction.normalize());
        net.minecraft.world.phys.BlockHitResult hit = country.clip(new net.minecraft.world.level.ClipContext(
                player.getEyePosition(), target, net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE, player));
        wolfProbeSatisfied = player.distanceToSqr(target) <= 28.0D * 28.0D
                && dot >= 0.45D && hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS;
        check.expect(wolfProbeSatisfied, "wolf sighting fixtureは距離・視線・LOS条件を満たす");
    }

    private static void verifyRows(VerificationChecker check, MeasurementService service, ServerPlayer player) {
        check.expect(service.awaitQuiescence(5000), "writer quiescent before row assertions");
        Path path = service.outputDirectory().resolve(service.sessionFileName(player));
        List<JsonObject> rows = readRows(path);
        check.expect(count(rows, MeasurementEvents.DISCARD_GENERATED) == 1,
                "discard.generatedは正式な捨て場生成確定で1行だけ出る");
        check.expect(count(rows, MeasurementEvents.DISCARD_FIRST_VIEW) == 1
                        && hasData(rows, MeasurementEvents.DISCARD_FIRST_VIEW, "proxy", true),
                "discard.first_viewは距離・視線・滞留proxyで1行だけ出る");
        check.expect(count(rows, MeasurementEvents.DISCARD_REPICK) == 1
                        && hasData(rows, MeasurementEvents.DISCARD_REPICK, "origin_match", "owner_uuid"),
                "discard.repickは自分の捨て物拾得でowner一致根拠つきで出る");
        check.expect(hasData(rows, MeasurementEvents.ITEM_PICKUP, "category", "fragment")
                        && hasData(rows, MeasurementEvents.ITEM_PICKUP, "location_id", "drift_beach:tidepool_scatter")
                        && hasData(rows, MeasurementEvents.ITEM_PICKUP, "own_discard", true),
                "item.pickupにcategory/location_id/own_discardが入る");
        check.expect(countData(rows, MeasurementEvents.CHOICE_SMALL, "kind", "left") == 2
                        && hasData(rows, MeasurementEvents.CHOICE_SMALL, "kind", "repicked")
                        && hasData(rows, MeasurementEvents.CHOICE_SMALL, "kind", "named"),
                "choice.smallのleft2種・repicked・namedが出る left=" + countData(rows, MeasurementEvents.CHOICE_SMALL, "kind", "left"));
        boolean allMoments = true;
        boolean zonesPresent = true;
        for (String moment : IMPLEMENTED_MOMENTS) {
            allMoments &= countMoment(rows, moment) == 1;
            zonesPresent &= rows.stream().anyMatch(row -> MeasurementEvents.MOMENT_FIRED.equals(row.get("event").getAsString())
                    && row.getAsJsonObject("data").has("moment_id")
                    && moment.equals(row.getAsJsonObject("data").get("moment_id").getAsString())
                    && row.getAsJsonObject("data").has("zone")
                    && !row.getAsJsonObject("data").get("zone").getAsString().isEmpty());
        }
        check.expect(zonesPresent, "moment.firedにzoneが入る");
        check.expect(allMoments && count(rows, MeasurementEvents.MOMENT_FIRED) == IMPLEMENTED_MOMENTS.size(),
                "OP/序章/探索系16件のmoment.firedがplayerごと1回だけ出る count=" + count(rows, MeasurementEvents.MOMENT_FIRED));
        check.expect(rows.stream().noneMatch(row -> row.toString().contains(PLAYER_A.toString())),
                "discovery rowsへraw UUIDを書かない");
    }

    private static void placeOwnedL1(ServerLevel level, BlockPos pos, UUID owner, String name, Map<BlockPos, BlockState> snapshot) {
        snapshot.putIfAbsent(pos, level.getBlockState(pos));
        level.setBlock(pos, UnderstoryBlocks.L1_TRASH_BIN.get().defaultBlockState(), 3);
        if (level.getBlockEntity(pos) instanceof L1TrashBinBlockEntity bin) {
            bin.setOwner(owner, name);
        }
    }

    private static void placeOwnedL2(ServerLevel level, BlockPos pos, UUID owner, String name, Map<BlockPos, BlockState> snapshot) {
        snapshot.putIfAbsent(pos, level.getBlockState(pos));
        level.setBlock(pos, UnderstoryBlocks.L2_TRASH_BIN.get().defaultBlockState(), 3);
        if (level.getBlockEntity(pos) instanceof L2TrashBinBlockEntity bin) {
            bin.setOwner(owner, name);
        }
    }

    private static BlockPos anchor(String reefName, String anchorName) {
        ReefLayoutDefinition reef = UnderstoryContentManager.reefLayout(ResourceLocation.fromNamespaceAndPath("understory", reefName));
        if (reef == null) {
            return null;
        }
        LayoutAnchor anchor = reef.anchor(anchorName);
        return anchor == null ? null : new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z());
    }

    private static void moveFacing(ServerPlayer player, ServerLevel level, double x, double y, double z, Vec3 target) {
        if (!player.level().dimension().equals(level.dimension())) {
            player.changeDimension(new DimensionTransition(level, new Vec3(x, y, z), Vec3.ZERO, 0.0F, 0.0F, DimensionTransition.DO_NOTHING));
        }
        player.moveTo(x, y, z, 0.0F, 0.0F);
        face(player, target);
    }

    private static void face(ServerPlayer player, Vec3 target) {
        Vec3 eye = player.getEyePosition();
        double dx = target.x - eye.x;
        double dy = target.y - eye.y;
        double dz = target.z - eye.z;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0D);
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, horizontal));
        player.setYRot(yaw);
        player.setYHeadRot(yaw);
        player.setXRot(pitch);
    }

    private static Map<BlockPos, BlockState> snapshotBox(ServerLevel level, BlockPos center, int horizontalRadius, int height) {
        Map<BlockPos, BlockState> snapshot = new HashMap<>();
        for (int dx = -horizontalRadius; dx <= horizontalRadius; dx++) {
            for (int dz = -horizontalRadius; dz <= horizontalRadius; dz++) {
                for (int dy = -1; dy <= height; dy++) {
                    BlockPos pos = center.offset(dx, dy, dz).immutable();
                    snapshot.put(pos, level.getBlockState(pos));
                }
            }
        }
        return snapshot;
    }

    private static void clearFirstViewCorridor(ServerLevel level, BlockPos center) {
        for (int dx = -1; dx <= 6; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = 0; dy <= 4; dy++) {
                    BlockPos pos = center.offset(dx, dy, dz);
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
    }

    private static void restoreBlocks(ServerLevel level, Map<BlockPos, BlockState> snapshot) {
        for (Map.Entry<BlockPos, BlockState> entry : snapshot.entrySet()) {
            level.setBlock(entry.getKey(), entry.getValue(), 3);
        }
    }

    private static void removeMassesNearHollow(MinecraftServer server) {
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        BlockPos hollow = MolderMassService.hollowAnchor();
        if (country == null || hollow == null) {
            return;
        }
        for (MolderMassEntity mass : country.getEntitiesOfClass(MolderMassEntity.class, new AABB(hollow).inflate(16.0D))) {
            mass.discard();
        }
    }

    private static void registerInPlayerList(MinecraftServer server, ServerPlayer player) {
        try {
            java.lang.reflect.Field playersField = net.minecraft.server.players.PlayerList.class.getDeclaredField("players");
            playersField.setAccessible(true);
            java.lang.reflect.Field playersByUuidField = net.minecraft.server.players.PlayerList.class.getDeclaredField("playersByUUID");
            playersByUuidField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<ServerPlayer> players = (List<ServerPlayer>) playersField.get(server.getPlayerList());
            @SuppressWarnings("unchecked")
            Map<UUID, ServerPlayer> playersByUuid = (Map<UUID, ServerPlayer>) playersByUuidField.get(server.getPlayerList());
            if (!players.contains(player)) {
                players.add(player);
            }
            playersByUuid.putIfAbsent(player.getUUID(), player);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("VS41 playerlist fixture", e);
        }
    }

    private static List<JsonObject> readRows(Path path) {
        try {
            if (!Files.exists(path)) {
                return List.of();
            }
            List<JsonObject> rows = new ArrayList<>();
            for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                if (!line.isBlank()) {
                    rows.add(JsonParser.parseString(line).getAsJsonObject());
                }
            }
            return rows;
        } catch (IOException e) {
            throw new IllegalStateException("measurement rows read", e);
        }
    }

    private static long count(List<JsonObject> rows, String event) {
        return rows.stream().filter(row -> event.equals(row.get("event").getAsString())).count();
    }

    private static long countMoment(List<JsonObject> rows, String momentId) {
        return rows.stream().filter(row -> MeasurementEvents.MOMENT_FIRED.equals(row.get("event").getAsString())
                && row.getAsJsonObject("data").has("moment_id")
                && momentId.equals(row.getAsJsonObject("data").get("moment_id").getAsString())).count();
    }

    private static long countData(List<JsonObject> rows, String event, String key, String value) {
        return rows.stream().filter(row -> event.equals(row.get("event").getAsString())
                && row.getAsJsonObject("data").has(key)
                && value.equals(row.getAsJsonObject("data").get(key).getAsString())).count();
    }

    private static boolean hasData(List<JsonObject> rows, String event, String key, String value) {
        return rows.stream().anyMatch(row -> event.equals(row.get("event").getAsString())
                && row.getAsJsonObject("data").has(key)
                && value.equals(row.getAsJsonObject("data").get(key).getAsString()));
    }

    private static boolean hasData(List<JsonObject> rows, String event, String key, boolean value) {
        return rows.stream().anyMatch(row -> event.equals(row.get("event").getAsString())
                && row.getAsJsonObject("data").has(key)
                && row.getAsJsonObject("data").get(key).getAsBoolean() == value);
    }
}
