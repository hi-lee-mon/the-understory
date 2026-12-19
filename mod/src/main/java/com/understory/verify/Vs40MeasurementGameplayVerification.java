package com.understory.verify;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.understory.TheUnderstory;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.block.UnderstoryBlocks;
import com.understory.discard.DiscardSiteService;
import com.understory.foreign.ForeignChunkService;
import com.understory.foreign.ForeignWorldData;
import com.understory.network.MeasurementClientHelloPayload;
import com.understory.network.MeasurementControlPayload;
import com.understory.measurement.MeasurementEvents;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.measurement.MeasurementService;
import com.understory.molder.MolderEconomyService;
import com.understory.trashbin.InvitationRewardService;
import com.understory.trashbin.InvitationTriggerEvent;
import com.understory.trashbin.L2TrashBinBlockEntity;
import com.understory.transfer.TransferService;
import com.understory.world.SharedWorldStateData;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerRespawnPositionEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** HG-0107b/VS-40：転移・死亡・招待状・異物発見・環礁入域の実発火fixture。 */
public final class Vs40MeasurementGameplayVerification {
    private static final UUID PLAYER_A = UUID.fromString("9f037e09-c0cb-3564-9bb9-efaa6e53acce");
    private static final UUID PLAYER_B = UUID.fromString("1447f002-ec41-3987-8f56-c3c664c90fab");
    private static final BlockPos L2_BIN = new BlockPos(18, 64, 18);
    private static final BlockPos L2_BIN_OTHER = new BlockPos(24, 64, 18);
    private static boolean tickStarted;

    private Vs40MeasurementGameplayVerification() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs40verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 20) {
            return;
        }
        tickStarted = true;
        if ("verify".equals(System.getProperty("understory.vs40phase", "write"))) {
            runRestartVerification(event.getServer());
        } else {
            runVerification(event.getServer());
        }
    }

    private static void runVerification(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS40", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
        MeasurementService service = MeasurementService.of(server);
        if (!service.isActive()) {
            check.expect(server.getCommands().getDispatcher().getRoot().getChild("understory_measure") == null,
                    "measurement inactive時はgameplay fixtureを起動しない");
            check.finish("vs40");
            return;
        }

        ForeignWorldData foreign = ForeignChunkService.data(server);
        CompoundTag foreignSnapshot = foreign.save(new CompoundTag(), server.registryAccess());
        SharedWorldStateData shared = DiscardSiteService.sharedData(server);
        boolean priorVillage = shared.villageEstablished();
        int priorVillageLevel = shared.villageLevel();
        try {
            ServerLevel overworld = server.overworld();
            ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
            ServerPlayer player = VerificationPlayers.realPlayer(overworld, PLAYER_A, "MeasureA");
            ChannelAttributes.getOrCreateAdHocChannels(player.connection.getConnection()).add(MeasurementControlPayload.TYPE.id());
            service.handlePlayerLogin(player);
            service.handleClientHello(player, new MeasurementClientHelloPayload("unknown", "", 8, false, "not_implemented", false));

            registerInPlayerList(server, player);
            placeOwnedL2(overworld, L2_BIN, PLAYER_A, "MeasureA");
            placeOwnedL2(overworld, L2_BIN_OTHER, PLAYER_B, "MeasureB");
            Optional<Integer> mouth = TransferService.enterBin(player, PLAYER_A, L2_BIN, server);
            check.expect(mouth.isPresent() && player.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL),
                    "往路fixture: 自分のL2から国へ転移できる");
            boolean returned = mouth.isPresent() && TransferService.enterMouth(player, mouth.orElseThrow(), server);
            check.expect(returned && player.level().dimension().equals(Level.OVERWORLD),
                    "復路fixture: 自分の帰還口から現実へ戻れる");

            Optional<Integer> otherMouth = TransferService.enterBin(player, PLAYER_B, L2_BIN_OTHER, server);
            boolean otherReturned = otherMouth.isPresent() && TransferService.enterMouth(player, otherMouth.orElseThrow(), server);
            check.expect(otherReturned && player.level().dimension().equals(Level.OVERWORLD),
                    "復路fixture: 他人箱由来の帰還口から現実へ戻れる");

            Optional<Integer> secondMouth = TransferService.enterBin(player, PLAYER_A, L2_BIN, server);
            BlockPos commonBin = com.understory.transfer.VillageCommonBinService.anchorPos();
            boolean jointReturned = secondMouth.isPresent() && commonBin != null
                    && TransferService.enterVillageCommonBin(player, server, commonBin);
            check.expect(jointReturned && player.level().dimension().equals(Level.OVERWORLD),
                    "復路fixture: 村の共同箱から現実へ戻れる");

            ForeignWorldData.ForeignSite foreignSite = ForeignChunkService.ensurePersonalForeign(server, player);
            MeasurementGameplayService.evaluateForeignDiscovery(player);
            check.expect(!player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get()).foreignDiscoveries().contains(foreignSite.id),
                    "ensurePersonalForeignの生成/所有者紐付だけではforeign.discoveredへ計上しない");
            boolean foreignEntered = ForeignChunkService.enterForeign(player, foreignSite);
            check.expect(foreignEntered && player.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL),
                    "往路fixture: 異物片道で国へ転移できる");

            verifyDeathAndRespawn(check, server, country, player);
            verifyInvites(player);
            verifyForeignDiscovery(check, server, overworld, player);
            verifyIsleVisits(country, player);
            verifyRows(check, service, player);

            foreign.restoreFrom(foreignSnapshot, server.registryAccess());
            shared.setVillageState(priorVillage, priorVillageLevel);
            shared.clearPlayerDiscardAssignments(PLAYER_A);
        } catch (Exception e) {
            check.expect(false, "VS40 fixtureで例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-40] fixture exception", e);
        } finally {
            foreign.restoreFrom(foreignSnapshot, server.registryAccess());
            shared.setVillageState(priorVillage, priorVillageLevel);
            shared.clearPlayerDiscardAssignments(PLAYER_A);
        }
        check.finish("vs40");
    }

    private static void runRestartVerification(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS40R", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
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
            var state = player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get());
            check.expect("drift_beach".equals(state.currentIsle())
                            && state.isleVisits().getOrDefault("drift_beach", 0) == 2,
                    "環礁の現在島と累計訪問回数が再起動後のplayerdataから読める");
            ChannelAttributes.getOrCreateAdHocChannels(player.connection.getConnection()).add(MeasurementControlPayload.TYPE.id());
            service.handlePlayerLogin(player);
            service.handleClientHello(player, new MeasurementClientHelloPayload("unknown", "", 8, false, "not_implemented", false));
            check.expect(service.awaitQuiescence(5000), "restart verify writer quiescent before baseline");
            Path path = service.outputDirectory().resolve(service.sessionFileName(player));
            long before = count(readRows(path), MeasurementEvents.ISLE_VISIT);
            check.expect(service.hasRecordedEvent(player, MeasurementEvents.SESSION_START),
                    "再起動後のsession scanが既存session.startをdedup根拠として読める");

            player.moveTo(-79.5D, 66.0D, 0.5D, 0.0F, 0.0F);
            MeasurementGameplayService.evaluateIsleVisit(player);
            check.expect(service.awaitQuiescence(5000), "restart verify writer quiescent after same-isle scan");
            long afterSame = count(readRows(path), MeasurementEvents.ISLE_VISIT);
            check.expect(afterSame == before,
                    "再起動直後に同じ環礁へいても初回/再訪が二重発火しない before=" + before + " after=" + afterSame);

            player.moveTo(1000.5D, 65.0D, 1000.5D, 0.0F, 0.0F);
            MeasurementGameplayService.evaluateIsleVisit(player);
            player.moveTo(-79.5D, 66.0D, 0.5D, 0.0F, 0.0F);
            MeasurementGameplayService.evaluateIsleVisit(player);
            check.expect(service.awaitQuiescence(5000), "restart verify writer quiescent after reentry");
            List<JsonObject> rows = readRows(path);
            long afterReentry = count(rows, MeasurementEvents.ISLE_VISIT);
            check.expect(afterReentry == before + 1
                            && hasData(rows, MeasurementEvents.ISLE_VISIT, "visit_count", 3),
                    "再起動後に一度出て戻った場合だけ累計3回目の再訪として記録する before=" + before + " after=" + afterReentry);
        } catch (Exception e) {
            check.expect(false, "VS40 restart fixtureで例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-40] restart fixture exception", e);
        }
        check.finish("vs40_restart");
    }

    private static void verifyDeathAndRespawn(VerificationChecker check, MinecraftServer server, ServerLevel country, ServerPlayer player) {
        ServerPlayer killer = VerificationPlayers.realPlayer(country, PLAYER_B, "MeasureB");
        DiscardSiteService.sharedData(server).setVillageState(false, 0);
        MolderEconomyService.setDegree(player, 3);
        LivingDeathEvent death = new LivingDeathEvent(player, player.damageSources().playerAttack(killer));
        com.understory.death.DeathRespawnService.onLivingDeath(death);
        check.expect(MolderEconomyService.degree(player) == 4,
                "death fixture: 計測後に没腐度が1増える");
        Zombie zombie = new Zombie(EntityType.ZOMBIE, country);
        com.understory.death.DeathRespawnService.onLivingDeath(
                new LivingDeathEvent(player, player.damageSources().mobAttack(zombie)));

        DimensionTransition vanillaTransition = new DimensionTransition(
                server.overworld(), Vec3.ZERO, Vec3.ZERO, 0.0F, 0.0F, DimensionTransition.DO_NOTHING);
        PlayerRespawnPositionEvent respawnPosition = new PlayerRespawnPositionEvent(player, vanillaTransition, false);
        com.understory.death.DeathRespawnService.onRespawnPosition(respawnPosition);
        MeasurementGameplayService.onPlayerRespawn(new PlayerEvent.PlayerRespawnEvent(player, false));

        SharedWorldStateData shared = DiscardSiteService.sharedData(server);
        shared.setVillageState(true, 1);
        PlayerRespawnPositionEvent villageRespawn = new PlayerRespawnPositionEvent(player, vanillaTransition, false);
        com.understory.death.DeathRespawnService.onRespawnPosition(villageRespawn);
        MeasurementGameplayService.onPlayerRespawn(new PlayerEvent.PlayerRespawnEvent(player, false));

        DiscardSiteService.generateSite(server, player.getUUID());
        DiscardSiteService.markGenerated(player);
        PlayerRespawnPositionEvent ownRespawn = new PlayerRespawnPositionEvent(player, vanillaTransition, false);
        com.understory.death.DeathRespawnService.onRespawnPosition(ownRespawn);
        MeasurementGameplayService.onPlayerRespawn(new PlayerEvent.PlayerRespawnEvent(player, false));
    }

    private static void verifyInvites(ServerPlayer player) {
        NeoForge.EVENT_BUS.post(new InvitationTriggerEvent(
                player, InvitationTriggerEvent.Type.PRIMARY_ORIGIN_OBJECT, null));
        NeoForge.EVENT_BUS.post(new InvitationTriggerEvent(
                player, InvitationTriggerEvent.Type.FALLBACK_ACCUMULATED_COUNT, null));
        InvitationRewardService.grantDirectRecipe(player);
    }

    private static void verifyForeignDiscovery(VerificationChecker check, MinecraftServer server, ServerLevel overworld, ServerPlayer player) {
        player.changeDimension(new DimensionTransition(
                overworld,
                Vec3.atBottomCenterOf(new BlockPos(500, 70, 500)),
                Vec3.ZERO,
                0.0F,
                0.0F,
                DimensionTransition.DO_NOTHING));
        player.moveTo(500.5D, 70.0D, 500.5D, 0.0F, 0.0F);
        ForeignWorldData.ForeignSite generatedNear = ForeignChunkService.createForeignSite(
                server, "foreign_culminated_" + PLAYER_A, new BlockPos(530, 70, 500), PLAYER_A);
        ForeignChunkService.markDiscovered(player, generatedNear);
        MeasurementGameplayService.evaluateForeignDiscovery(player);
        check.expect(!player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get()).foreignDiscoveries().contains(generatedNear.id),
                "culminated生成/所有者紐付だけではforeign.discoveredへ計上しない");

        player.moveTo(600.5D, 70.0D, 500.5D, 0.0F, 0.0F);
        MeasurementGameplayService.evaluateForeignDiscovery(player);
        player.moveTo(540.5D, 70.0D, 500.5D, 0.0F, 0.0F);
        MeasurementGameplayService.evaluateForeignDiscovery(player);
        check.expect(player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get()).foreignDiscoveries().contains(generatedNear.id),
                "外から初めて近接した個別異物はproximity proxyで発見できる");

        ForeignWorldData.ForeignSite farPrimed = ForeignChunkService.createForeignSite(
                server, "foreign_far_primed_fixture", new BlockPos(1000, 70, 500), PLAYER_A);
        ForeignChunkService.markDiscovered(player, farPrimed);
        MeasurementGameplayService.evaluateForeignDiscovery(player);
        player.moveTo(960.5D, 70.0D, 500.5D, 0.0F, 0.0F);
        MeasurementGameplayService.evaluateForeignDiscovery(player);
        check.expect(player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get()).foreignDiscoveries().contains(farPrimed.id),
                "遠方で観測済みの個別異物は48B圏へ入った初回評価で発見できる");

        ForeignWorldData.ForeignSite personalContact = ForeignChunkService.ensurePersonalForeign(server, player);
        BlockPos personalCenter = personalContact.centerPos();
        player.moveTo(personalCenter.getX() + 0.5D, personalCenter.getY(), personalCenter.getZ() + 0.5D, 0.0F, 0.0F);
        MeasurementGameplayService.evaluateForeignDiscovery(player);
        check.expect(player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get()).foreignDiscoveries().contains(personalContact.id),
                "接触判定内へ入った個別異物はcontactで発見できる");

        ForeignWorldData.ForeignSite contactSite = ForeignChunkService.createForeignSite(
                server, "foreign_contact_fixture", new BlockPos(700, 70, 500), null);
        player.moveTo(700.5D, 70.0D, 500.5D, 0.0F, 0.0F);
        ForeignChunkService.markDiscovered(player, contactSite);
        check.expect(player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get()).foreignDiscoveries().contains(contactSite.id),
                "接触判定内へ入った共有異物はcontactで発見できる");

        ForeignWorldData.ForeignSite sharedProximity = ForeignChunkService.createForeignSite(
                server, "foreign_shared_proximity_fixture", new BlockPos(800, 70, 500), null);
        player.moveTo(810.5D, 70.0D, 500.5D, 0.0F, 0.0F);
        ForeignChunkService.markDiscovered(player, sharedProximity);
        check.expect(player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get()).foreignDiscoveries().contains(sharedProximity.id),
                "共有異物のgameplay発見成功点はproximity proxyで発見できる");
    }

    private static void verifyIsleVisits(ServerLevel country, ServerPlayer player) {
        player.changeDimension(new DimensionTransition(
                country,
                Vec3.atBottomCenterOf(new BlockPos(-80, 66, 0)),
                Vec3.ZERO,
                0.0F,
                0.0F,
                DimensionTransition.DO_NOTHING));
        if (!country.players().contains(player)) {
            country.addNewPlayer(player);
        }
        player.moveTo(-79.5D, 66.0D, 0.5D, 0.0F, 0.0F);
        MeasurementGameplayService.evaluateIsleVisit(player);
        MeasurementGameplayService.evaluateIsleVisit(player);
        player.moveTo(1000.5D, 65.0D, 1000.5D, 0.0F, 0.0F);
        MeasurementGameplayService.evaluateIsleVisit(player);
        player.moveTo(-79.5D, 66.0D, 0.5D, 0.0F, 0.0F);
        MeasurementGameplayService.evaluateIsleVisit(player);
    }

    private static void verifyRows(VerificationChecker check, MeasurementService service, ServerPlayer player) {
        check.expect(service.awaitQuiescence(5000), "writer quiescent before row assertions");
        Path path = service.outputDirectory().resolve(service.sessionFileName(player));
        List<JsonObject> rows = readRows(path);
        check.expect(count(rows, MeasurementEvents.SESSION_START) == 1,
                "session.startは転移を繰り返しても1行だけ");
        check.expect(hasData(rows, MeasurementEvents.SESSION_START, "route", "dustbin_self"),
                "session.startに国側初着弾routeが入る");
        check.expect(hasData(rows, MeasurementEvents.TRANSIT_ENTER, "route", "dustbin_self")
                        && hasData(rows, MeasurementEvents.TRANSIT_ENTER, "route", "dustbin_large")
                        && hasData(rows, MeasurementEvents.TRANSIT_ENTER, "route", "foreign")
                        && hasData(rows, MeasurementEvents.TRANSIT_ENTER, "route", "respawn"),
                "transit.enterにdustbin_self/dustbin_large/foreign/respawnが出る");
        check.expect(hasDataPair(rows, MeasurementEvents.TRANSIT_ENTER, "route", "dustbin_self", "owner_relation", "self")
                        && hasDataPair(rows, MeasurementEvents.TRANSIT_ENTER, "route", "dustbin_large", "owner_relation", "other")
                        && hasDataPair(rows, MeasurementEvents.TRANSIT_ENTER, "route", "foreign", "owner_relation", "self")
                        && hasDataPair(rows, MeasurementEvents.TRANSIT_ENTER, "route", "respawn", "owner_relation", "none"),
                "transit.enterにowner_relationがroute別に入る");
        check.expect(hasDataPair(rows, MeasurementEvents.TRANSIT_ENTER, "route", "dustbin_self", "from", "minecraft:overworld")
                        && hasDataPair(rows, MeasurementEvents.TRANSIT_ENTER, "route", "dustbin_self", "to", "understory:the_understory"),
                "transit.enterにfrom/toが入る");
        check.expect(hasData(rows, MeasurementEvents.TRANSIT_EXIT, "route", "dustbin_self")
                        && hasData(rows, MeasurementEvents.TRANSIT_EXIT, "route", "dustbin_large")
                        && hasData(rows, MeasurementEvents.TRANSIT_EXIT, "route", "joint_bin")
                        && !hasData(rows, MeasurementEvents.TRANSIT_EXIT, "route", "foreign"),
                "transit.exitに口と共同箱が出てforeign復路は出ない");
        check.expect(hasData(rows, MeasurementEvents.PLAYER_DEATH, "molder_degree", 3)
                        && hasData(rows, MeasurementEvents.PLAYER_DEATH, "killer", "T40B")
                        && hasData(rows, MeasurementEvents.PLAYER_DEATH, "killer_kind", "player")
                        && hasData(rows, MeasurementEvents.PLAYER_DEATH, "killer", "minecraft:zombie")
                        && hasData(rows, MeasurementEvents.PLAYER_DEATH, "killer_kind", "entity"),
                "player.deathに没腐加算前の度数と匿名killer/entity種別が入る");
        check.expect(hasData(rows, MeasurementEvents.RESPAWN_POINT, "point", "beach_common")
                        && hasData(rows, MeasurementEvents.RESPAWN_POINT, "point", "village")
                        && hasData(rows, MeasurementEvents.RESPAWN_POINT, "point", "own_discard"),
                "respawn.pointの3系統が確定点から出る");
        check.expect(hasData(rows, MeasurementEvents.INVITE_FIRED, "route", "named_first_insert")
                        && hasData(rows, MeasurementEvents.INVITE_FIRED, "route", "cumulative_64")
                        && hasData(rows, MeasurementEvents.INVITE_FIRED, "route", "foreign_direct"),
                "invite.firedの3routeが出る");
        check.expect(hasData(rows, MeasurementEvents.FOREIGN_DISCOVERED, "discovery_basis", "proximity_proxy")
                        && hasData(rows, MeasurementEvents.FOREIGN_DISCOVERED, "discovery_basis", "contact")
                        && count(rows, MeasurementEvents.FOREIGN_DISCOVERED) == 5,
                "foreign.discoveredのbasisをproximity/contactで区別でき、共有/個別の重複がない");
        check.expect(hasData(rows, MeasurementEvents.ISLE_VISIT, "visit_kind", "first")
                        && hasData(rows, MeasurementEvents.ISLE_VISIT, "visit_kind", "revisit")
                        && count(rows, MeasurementEvents.ISLE_VISIT) == 2,
                "isle.visitは初回/再訪だけが出て滞在中の重複がない");
        check.expect(rows.stream().noneMatch(row -> row.toString().contains(PLAYER_A.toString())),
                "gameplay rowsへraw UUIDを書かない");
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
            java.util.Map<UUID, ServerPlayer> playersByUuid = (java.util.Map<UUID, ServerPlayer>) playersByUuidField.get(server.getPlayerList());
            if (!players.contains(player)) {
                players.add(player);
            }
            playersByUuid.putIfAbsent(player.getUUID(), player);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("VS40 playerlist fixture", e);
        }
    }

    private static void placeOwnedL2(ServerLevel overworld, BlockPos pos, UUID owner, String name) {
        overworld.setBlock(pos, UnderstoryBlocks.L2_TRASH_BIN.get().defaultBlockState(), 3);
        if (overworld.getBlockEntity(pos) instanceof L2TrashBinBlockEntity bin) {
            bin.setOwner(owner, name);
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

    private static boolean hasData(List<JsonObject> rows, String event, String key, String value) {
        return rows.stream().anyMatch(row -> event.equals(row.get("event").getAsString())
                && row.getAsJsonObject("data").has(key)
                && value.equals(row.getAsJsonObject("data").get(key).getAsString()));
    }

    private static boolean hasDataPair(List<JsonObject> rows, String event,
                                       String firstKey, String firstValue, String secondKey, String secondValue) {
        return rows.stream().anyMatch(row -> event.equals(row.get("event").getAsString())
                && row.getAsJsonObject("data").has(firstKey)
                && firstValue.equals(row.getAsJsonObject("data").get(firstKey).getAsString())
                && row.getAsJsonObject("data").has(secondKey)
                && secondValue.equals(row.getAsJsonObject("data").get(secondKey).getAsString()));
    }

    private static boolean hasData(List<JsonObject> rows, String event, String key, int value) {
        return rows.stream().anyMatch(row -> event.equals(row.get("event").getAsString())
                && row.getAsJsonObject("data").has(key)
                && row.getAsJsonObject("data").get(key).getAsInt() == value);
    }
}
