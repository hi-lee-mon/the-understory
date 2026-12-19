package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.PlayerChapterStates;
import com.understory.attachment.PlayerNomiState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.chapter.ChapterEndingService;
import com.understory.chapter.ChapterProgressData;
import com.understory.chapter.GameplayAdapters;
import com.understory.chapter.UnreadShipChapterAdapter;
import com.understory.chapter.effect.EndingEffectService;
import com.understory.content.ContentDefinitions;
import com.understory.content.ReefLayoutDefinitions;
import com.understory.content.UnderstoryContentManager;
import com.understory.encounter.UnreadShipEncounterData;
import com.understory.encounter.UnreadShipEncounterService;
import com.understory.item.UnderstoryItems;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.measurement.MeasurementService;
import com.understory.network.OpenBookPayload;
import com.understory.network.OpenEndingScreenPayload;
import com.understory.letter.UnreadCharacterEntity;
import com.understory.letter.UnreadHarborFogService;
import com.understory.nomi.NomiService;
import com.understory.persistence.PersistentEntityLifecycleService;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.village.LighthouseKeeperService;
import com.understory.village.VillageNpcService;
import com.understory.village.VillageBookService;
import com.understory.village.VillageContentService;
import com.understory.village.VillageReportData;
import com.understory.village.VillagerDialogueService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * VS-57：第2章の結末・救出・村の手紙屋。実行：-Dunderstory.vs57verify=true
 * 通常回帰は海へ還す結末と読み・届ける結末の世界差分、restart回帰は結末effectと灯台守bodyの再起動再開を検証する。
 */
public final class Vs57Chapter2EndingVerification {
    private static final String CH01 = ChapterProgressData.CHAPTER01_CANONICAL;
    private static final String CH02 = UnreadShipEncounterService.CHAPTER_ID;
    private static final UUID PLAYER_UUID = UUID.fromString("57575757-5757-4575-8757-575757575701");
    private static final AABB SHIP_COUNT_BOX = new AABB(492, 58, -286, 592, 112, -192);
    private static final int RESTART_BLACKOUT_TICKS = 10_000;
    private static final AABB HARBOR_MOB_BOX = new AABB(330, 45, -310, 610, 135, -60);
    private static Run pendingRestartRun;
    private static int pendingRestartTicks;

    private Vs57Chapter2EndingVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs57verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        server.tell(new TickTask(server.getTickCount() + 1, () -> {
            Run run = new Run(server);
            String phase = System.getProperty("understory.restartRegressionPhase", "");
            if ("restart".equals(phase)) {
                run.preloadRestartChunks();
                pendingRestartRun = run;
                pendingRestartTicks = 40;
                return;
            }
            run.run();
        }));
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        Run run = pendingRestartRun;
        if (run == null || event.getServer() != run.server) {
            return;
        }
        if (--pendingRestartTicks > 0) {
            return;
        }
        pendingRestartRun = null;
        run.run();
    }

    private static final class Run {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final VerificationChecker check = new VerificationChecker("VS-57", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
        private final String restartPhase;
        private final List<ServerPlayer> players = new ArrayList<>();
        private final List<Long> restartForcedChunks = new ArrayList<>();

        private Run(MinecraftServer server) {
            this.server = server;
            this.level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
            this.restartPhase = System.getProperty("understory.restartRegressionPhase", "");
        }

        private void preloadRestartChunks() {
            if (level == null) {
                return;
            }
            for (long chunkKey : LighthouseKeeperService.lifecycleSearchArea().chunkKeys()) {
                net.minecraft.world.level.ChunkPos chunkPos = new net.minecraft.world.level.ChunkPos(chunkKey);
                if (!level.getForcedChunks().contains(chunkKey)) {
                    level.setChunkForced(chunkPos.x, chunkPos.z, true);
                    restartForcedChunks.add(chunkKey);
                }
                level.getChunk(chunkPos.x, chunkPos.z);
                level.entityManager.updateChunkStatus(chunkPos,
                        net.minecraft.server.level.FullChunkStatus.ENTITY_TICKING);
            }
        }

        private void run() {
            try {
                if (level == null) {
                    check.expect(false, "国次元がVS-57へ登録される");
                    check.finish("vs57");
                    return;
                }
                if ("first".equals(restartPhase)) {
                    writeRestartFixture();
                } else if ("restart".equals(restartPhase)) {
                    verifyRestartPersistence();
                } else {
                    verifyNormal();
                }
            } catch (Exception exception) {
                check.expect(false, "検証で例外が発生しない");
                TheUnderstory.LOGGER.error("[VS-57] verification exception", exception);
            } finally {
                for (long chunkKey : restartForcedChunks) {
                    level.setChunkForced(net.minecraft.world.level.ChunkPos.getX(chunkKey),
                            net.minecraft.world.level.ChunkPos.getZ(chunkKey), false);
                }
                restartForcedChunks.clear();
                for (ServerPlayer player : players) {
                    player.discard();
                    VerificationWorld.deleteTemporaryPlayerFiles(server, player);
                }
            }
            check.finish("vs57");
        }

        private void verifyNormal() {
            ContentDefinitions.ChapterDefinition chapter = chapter();
            verifyStaticDefinitions(chapter);
            prepareUnlockedCompletedBoss();
            ServerPlayer player = VerificationPlayers.realPlayer(level, PLAYER_UUID, "vs57_binder");
            players.add(player);
            level.addNewPlayer(player);
            VerificationPlayers.CapturingPackets packets = VerificationPlayers.CapturingPackets.install(server, player);
            startMeasurementSession(player);

            check.expect(com.understory.chapter.ChapterGateService.isUnlocked(server, CH02),
                    "第1章綴じ済みfixtureでchapter02 gateが開く");
            check.expect(UnreadShipEncounterService.data(server).state() == UnreadShipEncounterData.EncounterState.COMPLETED,
                    "boss encounter fixtureがCOMPLETEDになる");
            // boss完了はship arenaが実在することが前提。fixtureでCOMPLETEDへ直接置く場合も、
            // 救出位置の物理妥当性を検えるよう先に船体をmaterializeする。
            VerificationWorld.MaterializeResult initialShipPieces = VerificationWorld.materializePlacements(level, "chapter02/unread_harbor/harbor_ship");
            check.expect(initialShipPieces.total() == 4 && initialShipPieces.materialized() == 4 && initialShipPieces.failed().isEmpty(),
                    "boss完了fixtureの前提としてship structure4pieceが実在する");
            UnreadShipChapterAdapter adapter = new UnreadShipChapterAdapter();
            ChapterProgressData progress = ChapterProgressData.get(server);
            adapter.tickChapter(server, progress, chapter, progress.chapter(CH02));
            PersistentEntityLifecycleService.Resolution<Villager> rescueResolution = LighthouseKeeperService.reconcileAt(
                    level, LighthouseKeeperService.shipSternAnchor());
            check.expect(rescueResolution.action() != PersistentEntityLifecycleService.LifecycleAction.DEFERRED_UNLOADED
                            && rescueResolution.action() != PersistentEntityLifecycleService.LifecycleAction.FAILED,
                    "救出body reconcileがdeferred/failedで止まらない（action=" + rescueResolution.action() + "）");
            Villager keeperAtShip = keeperNear(LighthouseKeeperService.shipSternAnchor(), 8.0).orElse(null);
            check.expect(keeperAtShip != null, "boss完了後に灯台守が船尾へ救出される");
            if (keeperAtShip != null) {
                BlockPos feet = keeperAtShip.blockPosition();
                check.expect(level.isEmptyBlock(feet) && level.isEmptyBlock(feet.above())
                                && !level.isEmptyBlock(feet.below()),
                        "船尾の灯台守がblockへ埋まらず甲板へ立つ（feet=" + level.getBlockState(feet).getBlock()
                                + " head=" + level.getBlockState(feet.above()).getBlock()
                                + " ground=" + level.getBlockState(feet.below()).getBlock() + "）");
            }
            check.expect(progress.chapter(CH02).effectFlag(LighthouseKeeperService.MOVE_EFFECT_ID, "ship_spawned"),
                    "救出bodyの出現済みflagが共有recordへ残る");
            Optional<Long> officeMaterializedPosition = com.understory.salvage.ContentPlacementService.placementData(server)
                    .materializedPosition(LighthouseKeeperService.PLACEMENT_ID);
            check.expect(officeMaterializedPosition.isEmpty()
                            || officeMaterializedPosition.orElseThrow() == LighthouseKeeperService.officeAnchor().asLong(),
                    "救出NPCのbody位置が手紙屋structure配置のmaterialize台帳を汚さない");

            markNomiMet(player);
            if (keeperAtShip != null) {
                player.moveTo(keeperAtShip.getX() + 1.0D, keeperAtShip.getY(), keeperAtShip.getZ() + 1.0D, 0.0F, 0.0F);
            }
            NomiService.evaluatePlayer(player, 1_000L);
            check.expect("灯台守「届けるのが役目です。……届けていた、はずです」".equals(packets.lastSystemChatContent()),
                    "TX-02-SER01の灯台守行が救出直後に出る");
            NomiService.evaluatePlayer(player, 1_060L);
            check.expect("ノミ「届いたよ。ちゃんと」".equals(packets.lastSystemChatContent()),
                    "TX-02-SER01のノミ行が間を置いて続く");
            NomiService.evaluatePlayer(player, 1_140L);
            check.expect("ノミ「……届けるだけの人、だったんだね。あんたが読んだから、届いた」".equals(packets.lastSystemChatContent()),
                    "TX-02-NOMI01が救出会話の3段目に出る");

            verifyNomi03(player, packets);
            verifyEndingBranches(chapter, player, packets, keeperAtShip);
        }

        private void verifyStaticDefinitions(ContentDefinitions.ChapterDefinition chapter) {
            check.expect(chapter != null && "playable".equals(chapter.implementationStatus()),
                    "chapter02 schemaがplayableになる");
            check.expect(chapter != null && chapter.verification().suites().contains("vs57"),
                    "chapter02がvs57を検証suiteへ宣言する");
            check.expect(chapter != null && chapter.ending().isPresent()
                            && chapter.ending().get().fragmentCount() == 4
                            && chapter.ending().get().fragmentLoreIds().equals(List.of(
                                    "understory:chapter02_end01", "understory:chapter02_end02",
                                    "understory:chapter02_end03", "understory:chapter02_end04")),
                    "結末の欠片IDがTX-02-END01〜04へ対応する");
            check.expect(chapter != null && chapter.endingChoices().equals(List.of("read_and_deliver", "return_to_sea")),
                    "結末選択肢は読み・届ける/海に還すの2択だけ");
            check.expect(chapter != null && chapter.ending().get().blackout().durationTicks() == 200
                            && chapter.ending().get().blackout().soundIntervalTicks() == 40,
                    "blackout時間と音間隔は章schemaの200/40tickを使う");
            check.expect(chapter != null && chapter.rescuer().isPresent()
                            && LighthouseKeeperService.ROLE.equals(chapter.rescuer().get().role())
                            && "letter_office".equals(chapter.rescuer().get().homeStructure()),
                    "rescuerがlighthouse_keeperとletter_officeを宣言する");
            check.expect(UnderstoryContentManager.structureTemplateForKind("letter_office") != null,
                    "村のletter_office構造templateが登録される");
            ReefLayoutDefinitions.ReefLayoutDefinition drift = UnderstoryContentManager.reefLayout(
                    ResourceLocation.fromNamespaceAndPath("understory", "drift_beach"));
            check.expect(drift != null && drift.anchor("village_letter_office_plot") != null,
                    "村へletter_officeの固定anchorがある");
            check.expect(com.understory.measurement.MeasurementContent.trigger("M-02-11").isPresent()
                            && com.understory.measurement.MeasurementContent.trigger("M-02-12").isPresent()
                            && com.understory.measurement.MeasurementContent.trigger("M-02-13").isPresent()
                            && com.understory.measurement.MeasurementContent.trigger("M-02-14").isPresent(),
                    "選択・救出・開放・epilogueのmeasurement triggerが登録される");
        }

        private void verifyNomi03(ServerPlayer player, VerificationPlayers.CapturingPackets packets) {
            ReefLayoutDefinitions.ReefLayoutDefinition harbor = UnderstoryContentManager.reefLayout(
                    ResourceLocation.fromNamespaceAndPath("understory", "unread_harbor"));
            ReefLayoutDefinitions.LayoutAnchor anchor = harbor == null ? null : harbor.anchor("sorting_return_mail_section");
            check.expect(anchor != null, "戻り郵便区画anchorがlayoutへある");
            if (anchor == null) {
                return;
            }
            player.moveTo(anchor.position().x() + 0.5D, anchor.position().y() + 1.0D, anchor.position().z() + 0.5D, 0.0F, 0.0F);
            NomiService.evaluatePlayer(player, 2_000L);
            check.expect("ノミ「届けるだけ、か。……そういう役目もあったね。あった」".equals(packets.lastSystemChatContent()),
                    "TX-02-NOMI03が戻り郵便区画で出る");
        }

        private void verifyEndingBranches(ContentDefinitions.ChapterDefinition chapter, ServerPlayer player,
                                          VerificationPlayers.CapturingPackets packets, Villager keeperAtShip) {
            issueChapter1ReportFixture();
            VerificationWorld.MaterializeResult officePieces = VerificationWorld.materializePlacements(level, "chapter01/village/village_letter_office");
            BlockPos officeAnchor = LighthouseKeeperService.officeAnchor();
            check.expect(officePieces.total() == 1 && officePieces.materialized() == 1 && officePieces.failed().isEmpty()
                            && level.getBlockState(new BlockPos(officeAnchor.getX(), officeAnchor.getY() + 1, officeAnchor.getZ() + 3)).is(Blocks.SPRUCE_FENCE),
                    "開放前の手紙屋は入口を仮留めした閉店準備状態で建つ");
            ServerPlayer witness = VerificationPlayers.realPlayer(level,
                    UUID.fromString("57575757-5757-4575-8757-575757575702"), "vs57_witness");
            players.add(witness);
            level.addNewPlayer(witness);
            VerificationPlayers.CapturingPackets witnessPackets = VerificationPlayers.CapturingPackets.install(server, witness);
            startMeasurementSession(witness);
            BlockPos coreAnchor = anchor("ship_deck_core");
            witness.moveTo(coreAnchor.getX() + 1.5D, coreAnchor.getY() + 1.0D, coreAnchor.getZ() + 1.5D, 0.0F, 0.0F);
            UnreadShipEncounterService.data(server).addParticipant(witness.getUUID());

            ResourceLocation endFragmentId = ResourceLocation.fromNamespaceAndPath("understory", "chapter02/unread_harbor/tx02_end01");
            ContentDefinitions.PlacementDefinition endFragmentPlacement = UnderstoryContentManager.placements().get(endFragmentId);
            com.understory.content.ReefLayoutDefinitions.Position endFragmentPos = endFragmentPlacement == null
                    ? null
                    : com.understory.salvage.ContentPlacementService.resolvePosition(endFragmentPlacement).orElse(null);
            if (endFragmentPos != null) {
                int chunkX = endFragmentPos.x() >> 4;
                int chunkZ = endFragmentPos.z() >> 4;
                level.getChunk(chunkX, chunkZ);
                level.entityManager.updateChunkStatus(new net.minecraft.world.level.ChunkPos(chunkX, chunkZ),
                        net.minecraft.server.level.FullChunkStatus.ENTITY_TICKING);
            }
            VerificationWorld.MaterializeResult endFragment = VerificationWorld.materializePlacements(level, "chapter02/unread_harbor/tx02_end01");
            check.expect(endFragment.total() == 1 && endFragment.materialized() == 1 && endFragment.failed().isEmpty(),
                    "結末の欠片END01の配置を検証ワールドへ実体化できる");
            SalvageObjectEntity preservedFragment = findDisplay("understory:chapter02/unread_harbor/tx02_end01");
            check.expect(preservedFragment != null, "結末前にpersonal layerの結末の欠片が存在する");
            BlockPos nonTemplateWool = new BlockPos(492, 100, -192);
            level.setBlock(nonTemplateWool, Blocks.WHITE_WOOL.defaultBlockState(), 3);

            int whiteWoolBeforeSea = countWhiteWool(level);
            List<BlockPos> whiteWoolPositionsBeforeSea = whiteWoolPositions(level);
            if (keeperAtShip != null) {
                String chatBeforeInteraction = packets.lastSystemChatContent();
                PlayerInteractEvent.EntityInteract preOpenInteraction = new PlayerInteractEvent.EntityInteract(
                        player, InteractionHand.MAIN_HAND, keeperAtShip);
                VillageContentService.onEntityInteract(preOpenInteraction);
                check.expect(preOpenInteraction.isCanceled()
                                && java.util.Objects.equals(chatBeforeInteraction, packets.lastSystemChatContent()),
                        "手紙屋開放前の船尾ではTX-VIL-SER04の店の日常行を出さない");
            }
            UnreadCharacterEntity ambient = new UnreadCharacterEntity(com.understory.foreign.UnderstoryEntities.UNREAD_CHARACTER.get(), level);
            ambient.setPos(480.5D, 72.0D, -170.5D);
            level.addFreshEntity(ambient);

            bindEnding(player, packets, "return_to_sea");
            ChapterProgressData.ChapterRecord seaRecord = ChapterProgressData.get(server).chapter(CH02);
            check.expect(seaRecord.blackoutTicksRemaining == 200, "海に還す確定でblackout countdownが始まる");
            net.minecraft.resources.ResourceLocation pageBindSound = net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT
                    .getKey(com.understory.sound.UnderstorySoundEvents.UI_PAGE_BIND.get());
            int bindingSoundsBeforeIntervalCheck = packets.soundPacketCount(pageBindSound);
            seaRecord.blackoutTicksRemaining = 41;
            ChapterEndingService.tick(server);
            check.expect(packets.soundPacketCount(pageBindSound) == bindingSoundsBeforeIntervalCheck,
                    "blackout残り41tickではschema間隔外の間欠音を出さない");
            seaRecord.blackoutTicksRemaining = 40;
            ChapterEndingService.tick(server);
            check.expect(packets.soundPacketCount(pageBindSound) > bindingSoundsBeforeIntervalCheck,
                    "blackout残り40tickでschema間隔の綴じ音が出る");
            seaRecord.blackoutTicksRemaining = 0;
            check.expect(reconcileChapterUntilComplete(chapter, seaRecord),
                    "海に還すのtyped effectが依存順で完走する");
            seaRecord.worldEffectsApplied = true;
            check.expect("return_to_sea".equals(seaRecord.ending)
                            && player.getUUID().toString().equals(seaRecord.binderUuid),
                    "先着綴じが共有recordへ一意に残る");
            ChapterEndingService.handleSelect(player, CH02, "read_and_deliver", seaRecord.screenGeneration);
            check.expect("return_to_sea".equals(ChapterProgressData.get(server).chapter(CH02).ending),
                    "綴じ後の別選択で共有結末を上書きしない");
            PlayerChapterStates.ChapterState binderState = PlayerChapterStates.get(player).chapter(CH02);
            PlayerChapterStates.ChapterState witnessState = PlayerChapterStates.get(witness).chapter(CH02);
            check.expect("binder".equals(binderState.endingRole()) && "return_to_sea".equals(binderState.ending())
                            && binderState.recordWritten()
                            && "witness".equals(witnessState.endingRole()) && "return_to_sea".equals(witnessState.ending())
                            && witnessState.recordWritten(),
                    "binderとwitnessが個別層へ分かれて記録される");
            check.expect(seaRecord.witnessNames.contains("vs57_witness"),
                    "共有recordの見届けた者へwitness名が残る");
            check.expect(packets.lastEndingBlackout() != null
                            && CH02.equals(packets.lastEndingBlackout().chapterId())
                            && packets.lastEndingBlackout().durationTicks() == 200,
                    "blackout payloadが章schemaの200tickで届く");
            int whiteWoolAfterSea = countWhiteWool(level);
            check.expect(seaRecord.effectInt("world_difference_sea", "template_white_wool") > 0
                            && seaRecord.effectInt("world_difference_sea", "returned_white_wool") > 0
                            && whiteWoolAfterSea < whiteWoolBeforeSea,
                    "海に還すはship template由来の白い帆/手紙層だけを畳む（before=" + whiteWoolBeforeSea
                            + " after=" + whiteWoolAfterSea
                            + " template=" + seaRecord.effectInt("world_difference_sea", "template_white_wool")
                            + " removed=" + seaRecord.effectInt("world_difference_sea", "returned_white_wool") + "）");
            check.expect(level.getBlockState(nonTemplateWool).is(Blocks.WHITE_WOOL),
                    "海に還すは非template位置へ置かれた同種ブロックを残す");
            int tideLettersAtSurface = 0;
            for (int i = 1; i <= 3; i++) {
                SalvageObjectEntity tideLetter = findDisplay("decor:chapter02_returned_tide_letter_" + i);
                if (tideLetter != null && tideLetter.getY() >= 63.0D && tideLetter.getY() < 64.0D) {
                    tideLettersAtSurface++;
                }
            }
            check.expect(tideLettersAtSurface == 3
                            && seaRecord.effectInt("world_difference_sea", "tide_gleams") == 3,
                    "海に還すは手紙の痕を甲板や空中へ浮かべず船尾の実水面へ置く");
            check.expect(findDisplay("understory:chapter02/unread_harbor/tx02_end01") != null,
                    "結末effectはpersonal layerの探索配置を消さない");
            check.expect(packets.lastEndingVisual() != null
                            && "return_to_sea".equals(packets.lastEndingVisual().endingChoice())
                            && "quiet_tide_blue".equals(packets.lastEndingVisual().palette())
                            && packets.lastEndingVisual().durationTicks() == 200,
                    "海に還すのepilogue visualがschema paletteと時間で届く");
            long chronicleEntriesAfterSea = chronicleEntriesFor("vs57_binder", "return_to_sea");
            EndingEffectService.reconcileChapter(server, chapter, seaRecord);
            check.expect(chronicleEntriesAfterSea == 1
                            && chronicleEntriesFor("vs57_binder", "return_to_sea") == 1,
                    "epilogue reconcile再実行で共有編纂が二重化しない");
            check.expect(UnreadHarborFogService.data(server).allCleared(),
                    "両結末共通で港の共有霧が晴れる");
            check.expect(level.getEntitiesOfClass(UnreadCharacterEntity.class, HARBOR_MOB_BOX, entity -> !entity.isRemoved()).isEmpty(),
                    "結末後はambientな読まれなかった文字mobを残さない");
            UnreadCharacterEntity hiddenResidual = new UnreadCharacterEntity(com.understory.foreign.UnderstoryEntities.UNREAD_CHARACTER.get(), level);
            hiddenResidual.setPos(480.5D, 72.0D, -170.5D);
            level.addFreshEntity(hiddenResidual);
            hiddenResidual.tick();
            check.expect(hiddenResidual.isRemoved(),
                    "結末後にhidden chunkから戻った読まれなかった文字は再出現せず消える");

            Villager keeper = keeperNear(LighthouseKeeperService.officeAnchor(), 10.0).orElse(null);
            check.expect(keeper != null, "海に還す後も灯台守が村の手紙屋へ移る");
            if (keeper != null) {
                BlockPos counterPost = LighthouseKeeperService.officeAnchor().offset(0, 1, -1);
                check.expect(keeper.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(counterPost)) < 1.0D
                                && level.isEmptyBlock(counterPost) && level.isEmptyBlock(counterPost.above())
                                && com.understory.village.VillageDailyLifeService.interactionPos(
                                        "village_letter_office_plot", LighthouseKeeperService.officeAnchor()).equals(counterPost),
                        "灯台守が書見台へ重ならずカウンター内側の立ち位置へ移る");
                net.minecraft.world.phys.Vec3 customerPosition = net.minecraft.world.phys.Vec3.atCenterOf(
                        LighthouseKeeperService.officeAnchor().offset(0, 1, 1));
                check.expect(customerPosition.distanceTo(keeper.position()) <= 3.0D,
                        "手紙屋へ入った客側の位置から灯台守へ対話到達できる");
            }
            check.expect(keeperCount() == 1, "灯台守が船尾と村を跨いでも1体だけに収束する");
            verifyOfficeAndVillageReport(player, packets, witness, witnessPackets, keeper);
            verifyKeeperDialogueContract(player);

            // 第2結末の差分を同じ使い捨てワールドで比較するため、帆だけを元へ戻してrecordを巻き戻す。
            for (BlockPos pos : whiteWoolPositionsBeforeSea) {
                level.setBlock(pos, Blocks.WHITE_WOOL.defaultBlockState(), 3);
            }
            resetChapter2Record(seaRecord);
            // 検証だけが同一playerへ2結末を適用するため、2回目のguidebook検証前に個人recordのfixtureも巻き戻す。
            PlayerChapterStates.update(player, states -> states.updateChapter(CH02,
                    state -> PlayerChapterStates.ChapterState.EMPTY));
            bindEnding(player, packets, "read_and_deliver");
            ChapterProgressData.ChapterRecord readRecord = ChapterProgressData.get(server).chapter(CH02);
            readRecord.blackoutTicksRemaining = 0;
            check.expect(reconcileChapterUntilComplete(chapter, readRecord),
                    "読み・届けるのtyped effectが依存順で完走する");
            readRecord.worldEffectsApplied = true;
            check.expect(readRecord.effectFlag("world_difference_read", "lights_placed"),
                    "読み・届けるは届け終わった船の灯り/光の痕を残す");
            BlockPos core = anchor("ship_deck_core");
            BlockPos cargo = anchor("ship_cargo_room");
            BlockPos lighthouse = anchor("lighthouse_base");
            check.expect(level.getBlockState(core.offset(0, 3, 0)).is(Blocks.END_ROD)
                            && level.getBlockState(cargo.offset(0, 3, 0)).is(Blocks.END_ROD)
                            && level.getBlockState(lighthouse.offset(0, 4, 0)).is(Blocks.END_ROD),
                    "読み・届けるは船・倉庫・灯台の3箇所へ灯りを戻す");
            check.expect(findDisplay("decor:chapter02_delivered_light_trace") != null,
                    "読み・届けるは光になって消えた手紙の痕を残す");
            check.expect(countWhiteWool(level) == whiteWoolBeforeSea,
                    "読み・届けるはshipの帆/手紙層を残す");
            check.expect(packets.lastEndingVisual() != null
                            && "read_and_deliver".equals(packets.lastEndingVisual().endingChoice())
                            && "warm_lantern_paper".equals(packets.lastEndingVisual().palette()),
                    "読み・届けるのepilogue visualがschema paletteで届く");
            long readChronicleEntries = chronicleEntriesFor("vs57_binder", "read_and_deliver");
            EndingEffectService.reconcileChapter(server, chapter, readRecord);
            check.expect(readChronicleEntries == 1
                            && chronicleEntriesFor("vs57_binder", "read_and_deliver") == 1
                            && countDisplays("decor:chapter02_letter_office_first_letters") == 1
                            && countDisplays("decor:chapter02_delivered_light_trace") == 1
                            && countDisplays("decor:chapter02_returned_tide_letter_1") == 1
                            && countDisplays("decor:chapter02_returned_tide_letter_2") == 1
                            && countDisplays("decor:chapter02_returned_tide_letter_3") == 1
                            && countBlocksAround(LighthouseKeeperService.officeAnchor(), Blocks.LECTERN, 8) == 1,
                    "結末effectの再reconcileで編纂・手紙display・手紙屋が二重化しない");
            ChapterEndingService.evaluatePlayer(player);
            VillageBookService.openGuidebook(player);
            OpenBookPayload readGuidebook = packets.lastOpenBook();
            check.expect(readGuidebook != null
                            && readGuidebook.pages().contains("あんたは手紙を読み、届けた。")
                            && readGuidebook.pages().contains("残っていた言葉は、全て読まれた。宛て先は、もういない。")
                            && readGuidebook.pages().contains("選ばれなかった結末「海に還す」も、この頁の端に残る。"),
                    "TX-END-REC03を図鑑から読める");
            verifyMeasurementRows(player);
            check.expect(countReportsForChapter2() == 1,
                    "結末を選び直す検証操作でも村報は二重発行されない");
        }

        private void verifyOfficeAndVillageReport(ServerPlayer player, VerificationPlayers.CapturingPackets packets,
                                                  ServerPlayer witness, VerificationPlayers.CapturingPackets witnessPackets,
                                                  Villager keeper) {
            BlockPos office = LighthouseKeeperService.officeAnchor();
            check.expect(!level.getBlockState(new BlockPos(office.getX(), office.getY() + 1, office.getZ() + 3)).is(Blocks.SPRUCE_FENCE)
                            && !level.getBlockState(new BlockPos(office.getX(), office.getY() + 2, office.getZ() + 3)).is(Blocks.SPRUCE_FENCE),
                    "手紙屋開放で入口の仮留めが外れる");
            BlockPos doorLow = new BlockPos(office.getX(), office.getY() + 1, office.getZ() + 3);
            BlockPos doorHigh = new BlockPos(office.getX(), office.getY() + 2, office.getZ() + 3);
            BlockPos insideLow = new BlockPos(office.getX(), office.getY() + 1, office.getZ() + 2);
            BlockPos insideHigh = new BlockPos(office.getX(), office.getY() + 2, office.getZ() + 2);
            BlockPos innerHigh = new BlockPos(office.getX(), office.getY() + 2, office.getZ() + 1);
            check.expect(level.isEmptyBlock(doorLow) && level.isEmptyBlock(doorHigh)
                            && level.isEmptyBlock(insideLow) && level.isEmptyBlock(insideHigh) && level.isEmptyBlock(innerHigh),
                    "開いた手紙屋は入口から内部へ歩ける（doorLow=" + level.getBlockState(doorLow).getBlock()
                            + " doorHigh=" + level.getBlockState(doorHigh).getBlock()
                            + " insideLow=" + level.getBlockState(insideLow).getBlock()
                            + " insideHigh=" + level.getBlockState(insideHigh).getBlock()
                            + " innerHigh=" + level.getBlockState(innerHigh).getBlock() + "）");
            boolean entranceStepsWalkable = true;
            StringBuilder entranceStepStates = new StringBuilder();
            int approachFootY = office.getY() + 1;
            for (int distance = 1; distance <= 3; distance++) {
                BlockPos column = new BlockPos(office.getX(), office.getY(), office.getZ() + 3 + distance);
                BlockPos surface = null;
                for (int y = office.getY() + 1; y >= office.getY() - 3; y--) {
                    BlockPos candidate = new BlockPos(column.getX(), y, column.getZ());
                    if (level.getBlockState(candidate).isSolid()) {
                        surface = candidate;
                        break;
                    }
                }
                boolean walkableStep = surface != null
                        && level.isEmptyBlock(surface.above()) && level.isEmptyBlock(surface.above(2))
                        && Math.abs((surface.getY() + 1) - approachFootY) <= 1;
                entranceStepsWalkable &= walkableStep;
                if (surface != null) {
                    approachFootY = surface.getY() + 1;
                    entranceStepStates.append('d').append(distance).append("=y")
                            .append(surface.getY()).append(':')
                            .append(level.getBlockState(surface).getBlock()).append('/');
                } else {
                    entranceStepStates.append('d').append(distance).append("=none/");
                }
            }
            check.expect(entranceStepsWalkable,
                    "手紙屋の南入口へ村側から1段以内の段差でたどり着ける（" + entranceStepStates + "）");
            check.expect(level.getBlockState(new BlockPos(office.getX(), office.getY() + 3, office.getZ() + 2)).is(Blocks.LANTERN)
                            && level.getBlockState(new BlockPos(office.getX(), office.getY() + 3, office.getZ() + 2))
                                    .getValue(net.minecraft.world.level.block.LanternBlock.HANGING),
                    "手紙屋の入口内側へ吊り下げた開放の灯りが増える");
            SalvageObjectEntity officeLetters = findDisplay("decor:chapter02_letter_office_first_letters");
            check.expect(officeLetters != null
                            && officeLetters.blockPosition().equals(new BlockPos(office.getX(), office.getY() + 2, office.getZ()))
                            && level.isEmptyBlock(officeLetters.blockPosition()),
                    "手紙屋へ返信を受け取る手紙の気配が書見台の上へ置かれる");
            VillageReportData.ReportEntry report = latestChapter2Report().orElse(null);
            check.expect(report != null
                            && "むらだより 第2号".equals(report.title())
                            && "手紙屋さんが開きました——拾い人の手紙は読まれます".equals(report.headline()),
                    "村報が動的採番の第2号と正典見出しで発行される");

            if (keeper != null) {
                long dailyNow = level.getGameTime();
                com.understory.village.VillageDailyLifeService.tickVillage(server, level, dailyNow);
                com.understory.village.VillageDailyLifeService.tickVillage(server, level, dailyNow + 111L);
                check.expect(keeper.getPersistentData().getInt("understory_daily_index") == 0
                                && keeper.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(office)) <= 16.0D,
                        "初回開放セレモニーまで灯台守が手紙屋を離れない");
                player.moveTo(keeper.getX() + 1.0D, keeper.getY(), keeper.getZ() + 1.0D, 0.0F, 0.0F);
            } else {
                player.moveTo(office.getX() + 0.5D, office.getY() + 1.0D, office.getZ() + 0.5D, 0.0F, 0.0F);
            }
            MeasurementGameplayService.evaluateChapter2PersistentMoments(witness);
            verifyMomentsAbsent(witness, List.of("M-02-12", "M-02-13"),
                    "開放現場へ来ていない遠方のwitnessへ救出/開放momentを配らない");

            // 船尾で救出会話を見ずに村へ来た人は、開放セレモニーより先にSER01/NOMI01を読む。
            // 3段目を出した評価と同じ回へSER02を重ねないことも、実際の段階遷移で確かめる。
            markNomiMet(witness);
            witness.moveTo(office.getX() + 1.5D, office.getY() + 1.0D, office.getZ() + 1.5D, 0.0F, 0.0F);
            NomiService.evaluatePlayer(witness, 3_000L);
            ChapterEndingService.evaluatePlayer(witness);
            check.expect("灯台守「届けるのが役目です。……届けていた、はずです」".equals(witnessPackets.lastSystemChatContent())
                            && !LighthouseKeeperService.openingCeremonyDone(server),
                    "未救出会話のwitnessにはSER01初行がSER02より先に出る（actual=" + witnessPackets.lastSystemChatContent() + "）");
            NomiService.evaluatePlayer(witness, 3_060L);
            ChapterEndingService.evaluatePlayer(witness);
            check.expect("ノミ「届いたよ。ちゃんと」".equals(witnessPackets.lastSystemChatContent())
                            && !LighthouseKeeperService.openingCeremonyDone(server),
                    "救出会話の途中ではSER02を挟まない");
            NomiService.evaluatePlayer(witness, 3_140L);
            ChapterEndingService.evaluatePlayer(witness);
            check.expect("ノミ「……届けるだけの人、だったんだね。あんたが読んだから、届いた」".equals(witnessPackets.lastSystemChatContent())
                            && !LighthouseKeeperService.openingCeremonyDone(server),
                    "救出会話3段目と同じ評価へSER02を重ねない");

            ChapterEndingService.evaluatePlayer(player);
            check.expect(LighthouseKeeperService.openingCeremonyDone(server),
                    "船尾で救出会話を済ませたbinderは手紙屋初回評価でSER02へ進める");
            MeasurementGameplayService.evaluateChapter2PersistentMoments(player);
            check.expect("灯台守「届けるのが役目でした。……読む方も、やってみます」".equals(packets.lastSystemChatContent()),
                    "TX-02-SER02が手紙屋の初回開放時に出る（actual=" + packets.lastSystemChatContent() + "）");
            check.expect("灯台守「届けるのが役目でした。……読む方も、やってみます」".equals(witnessPackets.lastSystemChatContent()),
                    "TX-02-SER02が開放へ居合わせたwitnessへも出る");
            check.expect(LighthouseKeeperService.openingCeremonyDone(server),
                    "手紙屋開放セレモニー済みflagが共有recordへ残る");
            verifyKeeperPostOpenRoute();
            VillageBookService.openBulletinBoard(player);
            OpenBookPayload board = packets.lastOpenBook();
            check.expect(board != null
                            && board.pages().contains("むらだより 第2号")
                            && board.pages().contains("手紙屋さんが開きました——拾い人の手紙は読まれます"),
                    "村報を掲示板から読める");
            VillageBookService.openGuidebook(player);
            OpenBookPayload guidebook = packets.lastOpenBook();
            check.expect(guidebook != null
                            && guidebook.pages().contains("あんたは手紙を海に還した。")
                            && guidebook.pages().contains("読まれなかった言葉は、潮に返った。港は静かなまま、美しく残っている。")
                            && guidebook.pages().contains("選ばれなかった結末「手紙を読み・届ける」も、この頁の端に残る。")
                            && guidebook.pages().contains("手紙屋さんが開きました——拾い人の手紙は読まれます"),
                    "TX-END-REC04と村報を図鑑から読める");
            if (keeper != null) {
                PlayerInteractEvent.EntityInteract postOpenInteraction = new PlayerInteractEvent.EntityInteract(
                        player, InteractionHand.MAIN_HAND, keeper);
                VillageContentService.onEntityInteract(postOpenInteraction);
                String keeperLine = packets.lastSystemChatContent();
                check.expect(postOpenInteraction.isCanceled()
                                && java.util.Set.of(
                                        "灯台守「届けるのが役目です。——あんたの手紙は、読みますよ。」",
                                        "灯台守「宛名のあるものは届けます。宛名のないものも……届けたかった。」",
                                        "灯台守「自分の手紙は、一度しか書いていません。……届きませんでした。」").contains(keeperLine),
                        "手紙屋開放後の右クリックでTX-VIL-SER04が出る");
            }
            ChapterEndingService.evaluatePlayer(player);
            check.expect(LighthouseKeeperService.openingCeremonyDone(server),
                    "手紙屋開放セレモニーは冪等で重複完了しない");
        }

        private void verifyKeeperPostOpenRoute() {
            List<String> route = com.understory.village.VillageDailyLifeService.roleRoutes().get(LighthouseKeeperService.ROLE);
            boolean connected = route != null && !route.isEmpty();
            StringBuilder detail = new StringBuilder();
            if (route != null) {
                for (int i = 0; i < route.size(); i++) {
                    String fromName = route.get(i);
                    String toName = route.get((i + 1) % route.size());
                    BlockPos fromAnchor = villageAnchor(fromName);
                    BlockPos toAnchor = villageAnchor(toName);
                    List<BlockPos> path = com.understory.village.VillageDailyLifeService.findPath(level,
                            com.understory.village.VillageDailyLifeService.interactionPos(fromName, fromAnchor),
                            com.understory.village.VillageDailyLifeService.interactionPos(toName, toAnchor));
                    if (path.isEmpty()) {
                        connected = false;
                        detail.append(fromName).append("->").append(toName).append(';');
                    }
                }
            }
            check.expect(connected,
                    "開放後の灯台守巡回が手紙屋・掲示板・図鑑部屋・共同箱の間で切れない broken=" + detail);
        }

        private void verifyKeeperDialogueContract(ServerPlayer player) {
            java.util.Set<String> observed = new java.util.HashSet<>();
            for (int seed = 0; seed < 200; seed++) {
                VillagerDialogueService.rotationLine(LighthouseKeeperService.ROLE, player, RandomSource.create(seed))
                        .ifPresent(observed::add);
            }
            check.expect(observed.equals(java.util.Set.of(
                            "灯台守「届けるのが役目です。——あんたの手紙は、読みますよ。」",
                            "灯台守「宛名のあるものは届けます。宛名のないものも……届けたかった。」",
                            "灯台守「自分の手紙は、一度しか書いていません。……届きませんでした。」")),
                    "TX-VIL-SER04の日常行3行が正典どおり灯台守のrotationへ登録される");
        }

        private void writeRestartFixture() {
            ContentDefinitions.ChapterDefinition chapter = chapter();
            prepareUnlockedCompletedBoss();
            ChapterProgressData.ChapterRecord record = ChapterProgressData.get(server).chapter(CH02);
            record.ending = "read_and_deliver";
            record.binderUuid = "57575757-5757-4575-8757-575757575799";
            record.binderName = "restart_binder";
            record.boundAt = level.getGameTime();
            record.blackoutTicksRemaining = RESTART_BLACKOUT_TICKS;
            record.worldEffectsApplied = false;
            VerificationWorld.materializePlacements(level, "chapter02/unread_harbor/harbor_ship");
            // effectがdisplay生成直後・完了flag前に落ちた形を固定する。restart後はこの実体がhidden sectionへ残り、
            // resume側は見えている実体だけを数えて複製してはいけない。
            com.understory.chapter.effect.EndingEffectWorld.anchor(
                    ResourceLocation.fromNamespaceAndPath("understory", "unread_harbor"), "ship_deck_core").ifPresent(core ->
                    com.understory.chapter.effect.EndingEffectWorld.spawnDisplayItem(level,
                            "decor:chapter02_delivered_light_trace", core.above(1),
                            new net.minecraft.world.item.ItemStack(UnderstoryItems.DELIVERED_LETTER.get())));
            new UnreadShipChapterAdapter().tickChapter(server, ChapterProgressData.get(server), chapter, record);
            ChapterProgressData.get(server).markDirty();
            check.expect(record.effectFlag(LighthouseKeeperService.MOVE_EFFECT_ID, "ship_spawned")
                            && keeperNear(LighthouseKeeperService.shipSternAnchor(), 8.0).isPresent(),
                    "restart fixtureがboss完了・結末途中・船尾の灯台守を書く");
        }

        private void verifyRestartPersistence() {
            ContentDefinitions.ChapterDefinition chapter = chapter();
            ChapterProgressData.ChapterRecord record = ChapterProgressData.get(server).chapter(CH02);
            check.expect("read_and_deliver".equals(record.ending) && record.blackoutTicksRemaining > 0
                            && record.blackoutTicksRemaining <= RESTART_BLACKOUT_TICKS
                            && UnreadShipEncounterService.data(server).state() == UnreadShipEncounterData.EncounterState.COMPLETED,
                    "restart後に結末途中recordとboss完了stateが残る");
            record.blackoutTicksRemaining = 0;
            boolean complete = reconcileChapterUntilComplete(chapter, record);
            check.expect(complete, "restart後に結末effectが再開して完走する");
            check.expect(UnreadHarborFogService.data(server).allCleared()
                            && keeperNear(LighthouseKeeperService.officeAnchor(), 10.0).isPresent()
                            && latestChapter2Report().isPresent(),
                    "restart後に霧晴れ・灯台守移転・村報発行が再開される");
            check.expect(countDisplays("decor:chapter02_delivered_light_trace") == 1,
                    "restart前に保存済みだった結末displayをresumeで複製しない");
        }

        /**
         * display生成はhidden residualの複製を避けるためentity sectionの読込完了を待つ。
         * 本番は20tickごとのreconcileへ自然に分かれる。検証は1tick内で決着を見るため、
         * 非同期entity loadだけを小さく進めて同じ終状態へ寄せる。
         */
        private boolean reconcileChapterUntilComplete(ContentDefinitions.ChapterDefinition chapter,
                                                       ChapterProgressData.ChapterRecord record) {
            for (int i = 0; i < 100; i++) {
                if (EndingEffectService.reconcileChapter(server, chapter, record)) {
                    return true;
                }
                level.entityManager.tick();
                try {
                    Thread.sleep(5L);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            return false;
        }

        private void prepareUnlockedCompletedBoss() {
            ChapterProgressData progress = ChapterProgressData.get(server);
            ChapterProgressData.ChapterRecord chapter1 = progress.chapter(CH01);
            if (!chapter1.isBound()) {
                chapter1.ending = "full_moon";
                chapter1.worldEffectsApplied = true;
            }
            UnreadShipEncounterService.data(server).state(UnreadShipEncounterData.EncounterState.COMPLETED);
            progress.markDirty();
        }

        private void bindEnding(ServerPlayer player, VerificationPlayers.CapturingPackets packets, String choice) {
            PlayerDiscards discards = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
            for (int i = 1; i <= 4; i++) {
                discards = discards.withAcquiredLore("understory:chapter02_end0" + i);
            }
            player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), discards);
            UnreadShipEncounterService.data(server).addParticipant(player.getUUID());
            boolean firstAutomaticOpen = !PlayerChapterStates.get(player).chapter(CH02).endingScreenAutoOpened();
            ChapterEndingService.ensureFinalPagesAfterDefeatForVerification(server);
            if (!firstAutomaticOpen) {
                // 2回目の分岐検証は実プレイの再選択ではなく世界差分fixtureなので、画面だけ明示的に開き直す。
                ChapterEndingService.openEndingScreen(player, CH02);
            }
            ChapterProgressData.ChapterRecord record = ChapterProgressData.get(server).chapter(CH02);
            OpenEndingScreenPayload open = packets.lastOpenEndingScreen();
            check.expect(open != null && CH02.equals(open.chapterId())
                            && open.fragmentCount() == 4 && open.fragmentTotal() == 4 && open.canChoose()
                            && open.choices().stream().map(OpenEndingScreenPayload.EndingChoice::label).toList()
                                    .equals(List.of("手紙を読み・届ける", "海に還す")),
                    "結末画面がEND01〜04の4/4と正典選択名で開く");
            check.expect(PlayerChapterStates.get(player).chapter(CH02).finalPageReceived()
                            && ChapterEndingService.countFinalPages(player, CH02) == 1,
                    "boss参加者が章ID付き最終頁を個別層で受領する");
            if (firstAutomaticOpen) {
                check.expect(PlayerChapterStates.get(player).chapter(CH02).endingScreenAutoOpened(),
                        "結末画面がboss完了後の20tick境界で自動開封される");
                OpenEndingScreenPayload firstOpen = open;
                ChapterEndingService.ensureFinalPagesAfterDefeatForVerification(server);
                check.expect(packets.lastOpenEndingScreen() == firstOpen,
                        "結末画面の自動開封は一度だけで再tickで重複しない");
            }
            ChapterEndingService.handleSelect(player, CH02, choice, record.screenGeneration);
        }

        private void resetChapter2Record(ChapterProgressData.ChapterRecord record) {
            record.ending = "";
            record.binderUuid = "";
            record.binderName = "";
            record.boundAt = -1L;
            record.blackoutEndsAt = -1L;
            record.blackoutTicksRemaining = 0;
            record.worldEffectsApplied = false;
            record.witnessNames.clear();
            record.clearEffectStatesForTest();
        }

        private void issueChapter1ReportFixture() {
            VillageReportData reports = VillageReportData.get(server);
            if (reports.entries().stream().noneMatch(entry -> CH01.equals(entry.chapterId()))) {
                reports.issue("rescuer_arrival", CH01, "rescuer_arrived", "むらだより 第1号",
                        "月の林のおじいさんが村に来てくれました——畑を開きます", List.of(), level.getGameTime());
            }
        }

        private void markNomiMet(ServerPlayer player) {
            PlayerNomiState.Editor state = player.getData(UnderstoryAttachments.PLAYER_NOMI.get()).edit();
            state.setMet(true);
            player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), state.build());
        }

        private Optional<Villager> keeperNear(BlockPos pos, double radius) {
            AABB box = new AABB(pos).inflate(radius);
            return level.getEntitiesOfClass(Villager.class, box,
                    entity -> LighthouseKeeperService.ROLE.equals(VillageNpcService.roleOf(entity)) && !entity.isRemoved())
                    .stream().findFirst();
        }

        private SalvageObjectEntity findDisplay(String placementId) {
            List<SalvageObjectEntity> matches = level.getEntitiesOfClass(SalvageObjectEntity.class,
                    new AABB(-150, 40, -320, 630, 140, 100),
                    entity -> placementId.equals(entity.placementId()) && !entity.isRemoved());
            return matches.isEmpty() ? null : matches.getFirst();
        }

        private int countDisplays(String placementId) {
            return level.getEntitiesOfClass(SalvageObjectEntity.class,
                    new AABB(-150, 40, -320, 630, 140, 100),
                    entity -> placementId.equals(entity.placementId()) && !entity.isRemoved())
                    .size();
        }

        private int countBlocksAround(BlockPos center, Block block, int radius) {
            int count = 0;
            for (int x = center.getX() - radius; x <= center.getX() + radius; x++) {
                for (int y = center.getY() - 2; y <= center.getY() + 6; y++) {
                    for (int z = center.getZ() - radius; z <= center.getZ() + radius; z++) {
                        if (level.getBlockState(new BlockPos(x, y, z)).is(block)) {
                            count++;
                        }
                    }
                }
            }
            return count;
        }

        private Optional<VillageReportData.ReportEntry> latestChapter2Report() {
            return VillageReportData.get(server).entries().stream()
                    .filter(entry -> CH02.equals(entry.chapterId()))
                    .max(java.util.Comparator.comparingInt(VillageReportData.ReportEntry::issueNumber));
        }

        private int countReportsForChapter2() {
            return (int) VillageReportData.get(server).entries().stream().filter(entry -> CH02.equals(entry.chapterId())).count();
        }

        private List<BlockPos> whiteWoolPositions(ServerLevel target) {
            List<BlockPos> positions = new ArrayList<>();
            BlockPos min = BlockPos.containing(SHIP_COUNT_BOX.minX, SHIP_COUNT_BOX.minY, SHIP_COUNT_BOX.minZ);
            BlockPos max = BlockPos.containing(SHIP_COUNT_BOX.maxX, SHIP_COUNT_BOX.maxY, SHIP_COUNT_BOX.maxZ);
            for (int chunkX = min.getX() >> 4; chunkX <= max.getX() >> 4; chunkX++) {
                for (int chunkZ = min.getZ() >> 4; chunkZ <= max.getZ() >> 4; chunkZ++) {
                    target.getChunk(chunkX, chunkZ);
                }
            }
            for (int x = min.getX(); x <= max.getX(); x++) {
                for (int y = min.getY(); y <= max.getY(); y++) {
                    for (int z = min.getZ(); z <= max.getZ(); z++) {
                        BlockPos pos = new BlockPos(x, y, z);
                        if (target.getBlockState(pos).is(Blocks.WHITE_WOOL)) {
                            positions.add(pos);
                        }
                    }
                }
            }
            return positions;
        }

        private int countWhiteWool(ServerLevel target) {
            int count = 0;
            BlockPos min = BlockPos.containing(SHIP_COUNT_BOX.minX, SHIP_COUNT_BOX.minY, SHIP_COUNT_BOX.minZ);
            BlockPos max = BlockPos.containing(SHIP_COUNT_BOX.maxX, SHIP_COUNT_BOX.maxY, SHIP_COUNT_BOX.maxZ);
            for (int chunkX = min.getX() >> 4; chunkX <= max.getX() >> 4; chunkX++) {
                for (int chunkZ = min.getZ() >> 4; chunkZ <= max.getZ() >> 4; chunkZ++) {
                    target.getChunk(chunkX, chunkZ);
                }
            }
            for (int x = min.getX(); x <= max.getX(); x++) {
                for (int y = min.getY(); y <= max.getY(); y++) {
                    for (int z = min.getZ(); z <= max.getZ(); z++) {
                        if (target.getBlockState(new BlockPos(x, y, z)).is(Blocks.WHITE_WOOL)) {
                            count++;
                        }
                    }
                }
            }
            return count;
        }

        private void startMeasurementSession(ServerPlayer player) {
            MeasurementService service = MeasurementService.of(server);
            if (!service.isActive()) {
                return;
            }
            net.neoforged.neoforge.network.registration.ChannelAttributes.getOrCreateAdHocChannels(player.connection.getConnection())
                    .add(com.understory.network.MeasurementControlPayload.TYPE.id());
            service.handlePlayerLogin(player);
            service.handleClientHello(player,
                    new com.understory.network.MeasurementClientHelloPayload("unknown", "", 8, false, "not_implemented", false));
        }

        private void verifyMomentsAbsent(ServerPlayer player, List<String> momentIds, String label) {
            MeasurementService service = MeasurementService.of(server);
            if (!service.isActive()) {
                return;
            }
            check.expect(service.awaitQuiescence(5000), "measurement writerがquiescentになる");
            Path path = service.outputDirectory().resolve(service.sessionFileName(player));
            List<JsonObject> rows = readMeasurementRows(path);
            for (String momentId : momentIds) {
                check.expect(rows.stream().noneMatch(row -> "moment.fired".equals(row.get("event").getAsString())
                                && row.getAsJsonObject("data").has("moment_id")
                                && momentId.equals(row.getAsJsonObject("data").get("moment_id").getAsString())),
                        label + "（" + momentId + "）");
            }
        }

        private void verifyMeasurementRows(ServerPlayer player) {
            MeasurementService service = MeasurementService.of(server);
            if (!service.isActive()) {
                check.expect(true, "measurement無効buildではC2-06 measurement行検査をskipする");
                return;
            }
            check.expect(service.awaitQuiescence(5000), "measurement writerがquiescentになる");
            Path path = service.outputDirectory().resolve(service.sessionFileName(player));
            List<JsonObject> rows = readMeasurementRows(path);
            for (String momentId : List.of("M-02-11", "M-02-12", "M-02-13", "M-02-14")) {
                check.expect(rows.stream().anyMatch(row -> "moment.fired".equals(row.get("event").getAsString())
                                && row.getAsJsonObject("data").has("moment_id")
                                && momentId.equals(row.getAsJsonObject("data").get("moment_id").getAsString())),
                        momentId + "のmeasurement行が出る");
            }
        }

        private List<JsonObject> readMeasurementRows(Path path) {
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
            } catch (IOException exception) {
                throw new IllegalStateException("measurement rows read", exception);
            }
        }

        private int keeperCount() {
            return level.getEntitiesOfClass(Villager.class,
                    new AABB(-150, 40, -320, 630, 140, 100),
                    entity -> LighthouseKeeperService.ROLE.equals(VillageNpcService.roleOf(entity)) && !entity.isRemoved())
                    .size();
        }

        private long chronicleEntriesFor(String binderName, String ending) {
            return com.understory.world.SharedChronicleData.get(server).entries().stream()
                    .filter(entry -> entry.contains(binderName) && entry.contains(ending))
                    .count();
        }

        private BlockPos anchor(String name) {
            ReefLayoutDefinitions.ReefLayoutDefinition harbor = UnderstoryContentManager.reefLayout(
                    ResourceLocation.fromNamespaceAndPath("understory", "unread_harbor"));
            ReefLayoutDefinitions.LayoutAnchor anchor = harbor == null ? null : harbor.anchor(name);
            if (anchor == null) {
                return BlockPos.ZERO;
            }
            return new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z());
        }

        private BlockPos villageAnchor(String name) {
            ReefLayoutDefinitions.ReefLayoutDefinition village = UnderstoryContentManager.reefLayout(
                    ResourceLocation.fromNamespaceAndPath("understory", "drift_beach"));
            ReefLayoutDefinitions.LayoutAnchor anchor = village == null ? null : village.anchor(name);
            if (anchor == null) {
                return BlockPos.ZERO;
            }
            return new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z());
        }

        private ContentDefinitions.ChapterDefinition chapter() {
            return UnderstoryContentManager.chapter(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, CH02));
        }
    }
}
