package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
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
import com.understory.letter.UnreadCharacterEntity;
import com.understory.letter.UnreadHarborFogService;
import com.understory.nomi.NomiService;
import com.understory.persistence.PersistentEntityLifecycleService;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.village.LighthouseKeeperService;
import com.understory.village.VillageNpcService;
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
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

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
                level.getChunk(net.minecraft.world.level.ChunkPos.getX(chunkKey), net.minecraft.world.level.ChunkPos.getZ(chunkKey));
                level.entityManager.updateChunkStatus(new net.minecraft.world.level.ChunkPos(chunkKey),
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

            check.expect(com.understory.chapter.ChapterGateService.isUnlocked(server, CH02),
                    "第1章綴じ済みfixtureでchapter02 gateが開く");
            check.expect(UnreadShipEncounterService.data(server).state() == UnreadShipEncounterData.EncounterState.COMPLETED,
                    "boss encounter fixtureがCOMPLETEDになる");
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
            check.expect(progress.chapter(CH02).effectFlag(LighthouseKeeperService.MOVE_EFFECT_ID, "ship_spawned"),
                    "救出bodyの出現済みflagが共有recordへ残る");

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
            verifyEndingBranches(chapter, player, packets);
        }

        private void verifyStaticDefinitions(ContentDefinitions.ChapterDefinition chapter) {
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
            check.expect(chapter != null && chapter.ending().get().blackout().durationTicks() == 200,
                    "blackoutは章schemaの200tickを使う");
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
                                          VerificationPlayers.CapturingPackets packets) {
            issueChapter1ReportFixture();
            VerificationWorld.MaterializeResult shipPieces = VerificationWorld.materializePlacements(level, "chapter02/unread_harbor/harbor_ship");
            check.expect(shipPieces.total() == 4 && shipPieces.materialized() == 4 && shipPieces.failed().isEmpty(),
                    "検証ワールドへship structure4pieceを配置できる");
            int whiteWoolBeforeSea = countWhiteWool(level);
            List<BlockPos> whiteWoolPositionsBeforeSea = whiteWoolPositions(level);
            UnreadCharacterEntity ambient = new UnreadCharacterEntity(com.understory.foreign.UnderstoryEntities.UNREAD_CHARACTER.get(), level);
            ambient.setPos(480.5D, 72.0D, -170.5D);
            level.addFreshEntity(ambient);

            bindEnding(player, "return_to_sea");
            ChapterProgressData.ChapterRecord seaRecord = ChapterProgressData.get(server).chapter(CH02);
            check.expect(seaRecord.blackoutTicksRemaining == 200, "海に還す確定でblackout countdownが始まる");
            seaRecord.blackoutTicksRemaining = 0;
            check.expect(EndingEffectService.reconcileChapter(server, chapter, seaRecord),
                    "海に還すのtyped effectが依存順で完走する");
            seaRecord.worldEffectsApplied = true;

            int whiteWoolAfterSea = countWhiteWool(level);
            check.expect(seaRecord.effectInt("world_difference_sea", "template_white_wool") > 0
                            && seaRecord.effectInt("world_difference_sea", "returned_white_wool") > 0
                            && whiteWoolAfterSea < whiteWoolBeforeSea,
                    "海に還すはship template由来の白い帆/手紙層だけを畳む（before=" + whiteWoolBeforeSea
                            + " after=" + whiteWoolAfterSea
                            + " template=" + seaRecord.effectInt("world_difference_sea", "template_white_wool")
                            + " removed=" + seaRecord.effectInt("world_difference_sea", "returned_white_wool") + "）");
            check.expect(UnreadHarborFogService.data(server).allCleared(),
                    "両結末共通で港の共有霧が晴れる");
            check.expect(level.getEntitiesOfClass(UnreadCharacterEntity.class, HARBOR_MOB_BOX, entity -> !entity.isRemoved()).isEmpty(),
                    "結末後はambientな読まれなかった文字mobを残さない");

            Villager keeper = keeperNear(LighthouseKeeperService.officeAnchor(), 10.0).orElse(null);
            check.expect(keeper != null, "海に還す後も灯台守が村の手紙屋へ移る");
            verifyOfficeAndVillageReport(player, packets, keeper);
            verifyKeeperDialogueContract(player);

            // 第2結末の差分を同じ使い捨てワールドで比較するため、帆だけを元へ戻してrecordを巻き戻す。
            for (BlockPos pos : whiteWoolPositionsBeforeSea) {
                level.setBlock(pos, Blocks.WHITE_WOOL.defaultBlockState(), 3);
            }
            resetChapter2Record(seaRecord);
            bindEnding(player, "read_and_deliver");
            ChapterProgressData.ChapterRecord readRecord = ChapterProgressData.get(server).chapter(CH02);
            readRecord.blackoutTicksRemaining = 0;
            check.expect(EndingEffectService.reconcileChapter(server, chapter, readRecord),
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
            check.expect(countReportsForChapter2() == 1,
                    "結末を選び直す検証操作でも村報は二重発行されない");
        }

        private void verifyOfficeAndVillageReport(ServerPlayer player, VerificationPlayers.CapturingPackets packets, Villager keeper) {
            BlockPos office = LighthouseKeeperService.officeAnchor();
            check.expect(level.getBlockState(new BlockPos(office.getX(), office.getY() + 1, office.getZ() + 4)).is(Blocks.LANTERN),
                    "手紙屋の入口へ開放の灯りが増える");
            check.expect(findDisplay("decor:chapter02_letter_office_first_letters") != null,
                    "手紙屋へ返信を受け取る手紙の気配が置かれる");
            VillageReportData.ReportEntry report = latestChapter2Report().orElse(null);
            check.expect(report != null
                            && "むらだより 第2号".equals(report.title())
                            && "手紙屋さんが開きました——拾い人の手紙は読まれます".equals(report.headline()),
                    "村報が動的採番の第2号と正典見出しで発行される");

            if (keeper != null) {
                player.moveTo(keeper.getX() + 1.0D, keeper.getY(), keeper.getZ() + 1.0D, 0.0F, 0.0F);
            } else {
                player.moveTo(office.getX() + 0.5D, office.getY() + 1.0D, office.getZ() + 0.5D, 0.0F, 0.0F);
            }
            ChapterEndingService.evaluatePlayer(player);
            check.expect("灯台守「届けるのが役目でした。……読む方も、やってみます」".equals(packets.lastSystemChatContent()),
                    "TX-02-SER02が手紙屋の初回開放時に出る（actual=" + packets.lastSystemChatContent() + "）");
            check.expect(LighthouseKeeperService.openingCeremonyDone(server),
                    "手紙屋開放セレモニー済みflagが共有recordへ残る");
            ChapterEndingService.evaluatePlayer(player);
            check.expect(LighthouseKeeperService.openingCeremonyDone(server),
                    "手紙屋開放セレモニーは冪等で重複完了しない");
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
            boolean complete = false;
            for (int i = 0; i < 8 && !complete; i++) {
                complete = EndingEffectService.reconcileChapter(server, chapter, record);
            }
            check.expect(complete, "restart後に結末effectが再開して完走する");
            check.expect(UnreadHarborFogService.data(server).allCleared()
                            && keeperNear(LighthouseKeeperService.officeAnchor(), 10.0).isPresent()
                            && latestChapter2Report().isPresent(),
                    "restart後に霧晴れ・灯台守移転・村報発行が再開される");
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

        private void bindEnding(ServerPlayer player, String choice) {
            PlayerDiscards discards = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
            for (int i = 1; i <= 4; i++) {
                discards = discards.withAcquiredLore("understory:chapter02_end0" + i);
            }
            player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), discards);
            UnreadShipEncounterService.data(server).addParticipant(player.getUUID());
            ChapterEndingService.ensureFinalPage(player, CH02);
            ChapterProgressData.ChapterRecord record = ChapterProgressData.get(server).chapter(CH02);
            ChapterEndingService.openEndingScreen(player, CH02);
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

        private BlockPos anchor(String name) {
            ReefLayoutDefinitions.ReefLayoutDefinition harbor = UnderstoryContentManager.reefLayout(
                    ResourceLocation.fromNamespaceAndPath("understory", "unread_harbor"));
            ReefLayoutDefinitions.LayoutAnchor anchor = harbor == null ? null : harbor.anchor(name);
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
