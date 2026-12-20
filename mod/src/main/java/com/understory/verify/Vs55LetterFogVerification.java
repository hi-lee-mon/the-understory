package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.chapter.ChapterForecastService;
import com.understory.chapter.ChapterProgressData;
import com.understory.content.ContentDefinitions;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.UnderstoryContentManager;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.letter.Chapter2LetterItems;
import com.understory.letter.LetterOpeningService;
import com.understory.letter.SealedLetterEntity;
import com.understory.letter.UnreadCharacterEntity;
import com.understory.letter.UnreadCharacterSwarmService;
import com.understory.letter.UnreadHarborFogData;
import com.understory.letter.UnreadHarborFogMath;
import com.understory.letter.UnreadHarborFogService;
import com.understory.network.FogCellSyncPayload;
import com.understory.privacy.PayloadPrivacyRegistry;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * VS-55：開封中断/完了、共有霧cell、shader OFF相当の距離係数、群体湧き、素材drop、未クリアゲート。
 * restart regressionではfirstが開封・clearを書き、restartが保存済みbit/acquiredByを読む。
 * 実行：-Dunderstory.vs55verify=true
 */
public final class Vs55LetterFogVerification {
    private static final String CH01 = ChapterProgressData.CHAPTER01_CANONICAL;
    private static final String CH02 = UnreadHarborFogService.CHAPTER_ID;
    private static final String LOCKED_MESSAGE = "この港の手紙は、まだ読めない";
    private static final String GATE1 = "understory:chapter02/unread_harbor/sealed_letter_gate_1";
    private static final String GATE2 = "understory:chapter02/unread_harbor/sealed_letter_gate_2";
    private static final String CARGO1 = "understory:chapter02/unread_harbor/sealed_letter_cargo_1";
    private static final String CARGO2 = "understory:chapter02/unread_harbor/sealed_letter_cargo_2";
    private static final UUID OPENER = UUID.fromString("55555555-5555-4555-8555-555555555501");
    private static final UUID OTHER = UUID.fromString("55555555-5555-4555-8555-555555555502");
    private static final UUID MOB_PLAYER = UUID.fromString("55555555-5555-4555-8555-555555555503");
    private static final AABB SORTING_ZONE_BOX = new AABB(440, 45, -168, 486, 100, -124);

    private Vs55LetterFogVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs55verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        VerificationServerContinuation.run(server, () -> {
            Run run = new Run(server);
            if ("restart".equals(System.getProperty("understory.restartRegressionPhase", ""))) {
                // 再起動後のentity section反映を待つ固定40tickは、即時実行されない検証schedulerで数える。
                run.preloadRestartChunks();
                VerificationTickScheduler.schedule(server, 40, run::run);
                return;
            }
            run.run();
        });
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, path);
    }

    private static final class Run {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final VerificationChecker check = new VerificationChecker("VS-55", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
        private final CompoundTag chapterBefore;
        private final CompoundTag placementsBefore;
        private final CompoundTag fogBefore;
        private final long gameTimeBefore;
        private final boolean restartPhase;
        private final boolean restartFirstPhase;
        private final List<Long> restartForcedChunks = new ArrayList<>();

        private Run(MinecraftServer server) {
            this.server = server;
            this.level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
            this.chapterBefore = ChapterProgressData.get(server).save(new CompoundTag(), server.registryAccess());
            this.placementsBefore = new CompoundTag();
            ContentPlacementService.placementData(server).save(placementsBefore, server.registryAccess());
            this.fogBefore = new CompoundTag();
            UnreadHarborFogService.data(server).save(fogBefore, server.registryAccess());
            this.gameTimeBefore = server.getWorldData().overworldData().getGameTime();
            this.restartPhase = "restart".equals(System.getProperty("understory.restartRegressionPhase", ""));
            this.restartFirstPhase = "first".equals(System.getProperty("understory.restartRegressionPhase", ""));
        }

        private void run() {
            try {
                if (level == null) {
                    check.expect(false, "国次元がVS-55へ登録される");
                    check.finish("vs55");
                    return;
                }
                if (restartPhase) {
                    verifyRestartPersistence();
                } else {
                    verifyStaticDefinitions();
                    verifyLockedGate();
                    verifyUnlockOpeningAndFog();
                    verifyUnreadCharacterMob();
                    if (!restartFirstPhase) {
                        restoreState();
                    }
                }
            } catch (Exception exception) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-55] 検証で例外: FAIL", exception);
                if (!restartFirstPhase && !restartPhase) {
                    try {
                        restoreState();
                    } catch (Exception restoreFailure) {
                        TheUnderstory.LOGGER.warn("[VS-55] state復元に失敗", restoreFailure);
                    }
                }
            }
            check.finish("vs55");
        }

        private void verifyStaticDefinitions() {
            List<String> ids = List.of(GATE1, GATE2, CARGO1, CARGO2);
            long authored = ids.stream()
                    .map(ResourceLocation::parse)
                    .map(UnderstoryContentManager.placements()::get)
                    .filter(placement -> placement != null
                            && "sealed_letter".equals(placement.type())
                            && "personal_instance".equals(placement.layer())
                            && "understory:unread_letter".equals(placement.itemId())
                            && CH02.equals(placement.contentOwner()))
                    .count();
            check.expect(authored == 4, "authored探索手紙4件がpersonal_instanceのsealed_letter配置になる");

            ContentDefinitions.ChapterFogRulesDefinition.FogChapter rule = UnreadHarborFogService.rule();
            check.expect(rule != null && rule.cellSize() == 16 && rule.syncRadiusCells() == 5
                            && rule.spawnZones().size() == 4 && rule.densityRegions().size() == 6,
                    "chapter_fog_rules.jsonがruntime codecで16block cell・同期半径5・4 spawn zone・6 density regionへ読める");
            check.expect(rule != null
                            && UnreadHarborFogMath.densityAtBlock(rule, 398, -92) == 1
                            && UnreadHarborFogMath.densityAtBlock(rule, 460, -145) == 3
                            && UnreadHarborFogMath.densityAtBlock(rule, 100, 0) == 0,
                    "霧densityがx/z矩形へデータ駆動で解決されactive region外は0になる d="
                            + (rule == null ? "null" : UnreadHarborFogMath.densityAtBlock(rule, 398, -92) + "/"
                                    + UnreadHarborFogMath.densityAtBlock(rule, 460, -145) + "/"
                                    + UnreadHarborFogMath.densityAtBlock(rule, 100, 0)));
            check.expect(Math.abs(UnreadHarborFogMath.fogFarScale(1) - 0.65F) < 0.001F
                            && Math.abs(UnreadHarborFogMath.fogFarScale(2) - 0.42F) < 0.001F
                            && Math.abs(UnreadHarborFogMath.fogFarScale(3) - 0.25F) < 0.001F,
                    "shader不要のvanilla fog far係数がdensity 1/2/3へ0.65/0.42/0.25で定義される");
            check.expect(BuiltInRegistries.ENTITY_TYPE.containsKey(id("sealed_letter"))
                            && BuiltInRegistries.ENTITY_TYPE.containsKey(id("unread_character")),
                    "sealed_letterとunread_characterがentity registryへ登録される");
            check.expect(BuiltInRegistries.SOUND_EVENT.containsKey(id("event.letter.peel"))
                            && BuiltInRegistries.SOUND_EVENT.containsKey(id("mob.letters.swarm")),
                    "event.letter.peelとmob.letters.swarmがsound registryへ登録される");
            boolean peelSoundEntry = com.understory.measurement.MeasurementContent.soundEntry("understory:event.letter.peel").isPresent();
            boolean swarmSoundEntry = com.understory.measurement.MeasurementContent.soundEntry("understory:mob.letters.swarm").isPresent();
            VerificationChecker.expectMeasurementCatalogState(check,
                    peelSoundEntry && swarmSoundEntry,
                    peelSoundEntry || swarmSoundEntry,
                    "2件の新規soundがmeasurement sound catalogへ登録される",
                    "measurement登録境界外では2件の新規sound catalogを読み込まない");
            boolean m02Trigger1 = com.understory.measurement.MeasurementContent.trigger("M-02-1").isPresent();
            boolean m02Trigger2 = com.understory.measurement.MeasurementContent.trigger("M-02-2").isPresent();
            boolean m02Trigger3 = com.understory.measurement.MeasurementContent.trigger("M-02-3").isPresent();
            boolean letterOpenedHook = !com.understory.measurement.MeasurementContent.domainHook("chapter02_letter_opened").isEmpty();
            boolean fogClearedHook = !com.understory.measurement.MeasurementContent.domainHook("chapter02_fog_cell_cleared").isEmpty();
            VerificationChecker.expectMeasurementCatalogState(check,
                    m02Trigger1 && m02Trigger2 && m02Trigger3 && letterOpenedHook && fogClearedHook,
                    m02Trigger1 || m02Trigger2 || m02Trigger3 || letterOpenedHook || fogClearedHook,
                    "M-02-1〜3がc204実装triggerとして読み込まれる",
                    "measurement登録境界外ではM-02-1〜3 trigger catalogを読み込まない");
            check.expect(PayloadPrivacyRegistry.row("FogCellSyncPayload").privacyClass() == PayloadPrivacyRegistry.PrivacyClass.SHARED,
                    "FogCellSyncPayloadが共有層payloadとしてprivacy台帳へ登録される");

            ContentDefinitions.PlacementDefinition sealed = UnderstoryContentManager.placements().get(ResourceLocation.parse(CARGO1));
            check.expect(sealed != null
                            && ChapterForecastService.placementYieldsMaterialSource(sealed, "understory:delivered_letter")
                            && !ChapterForecastService.placementYieldsMaterialSource(sealed, "understory:unread_letter"),
                    "forecastはsealed_letterをunread_letter sourceへ誤計上せずdelivered_letterのfinite sourceへ数える");
            check.expect(UnreadCharacterEntity.rollSucceeds(0.79D, 0.8D)
                            && !UnreadCharacterEntity.rollSucceeds(0.80D, 0.8D)
                            && UnreadCharacterEntity.rollSucceeds(0.019D, 0.02D)
                            && !UnreadCharacterEntity.rollSucceeds(0.02D, 0.02D),
                    "paper piece80%とunanswered letter2%の独立roll境界が正しい");
        }

        private void verifyLockedGate() {
            resetChapterRecords();
            clearFogData();
            ServerPlayer lockedPlayer = VerificationPlayers.realPlayer(level, OPENER, "vs55_locked");
            lockedPlayer.setPos(410.0D, 66.0D, -100.0D);
            UnreadHarborFogService.sendSync(lockedPlayer);
            FogCellSyncPayload payload = packets(lockedPlayer).lastFogCellSync();
            FogCellSyncPayload.Entry initial = payload == null ? null : entry(payload, 25, -7);
            FogCellSyncPayload.Entry interior = payload == null ? null : entry(payload, 27, -8);
            check.expect(payload != null && UnreadHarborFogService.MODE_LOCKED.equals(payload.mode())
                            && initial != null && initial.cleared() && initial.density() > 0
                            && interior != null && !interior.cleared() && interior.density() > 0,
                    "locked中もactiveな初期gate clear cellと内部densityをclientへ同期しclear進行は開始しない");

            SealedLetterEntity lockedLetter = new SealedLetterEntity(com.understory.foreign.UnderstoryEntities.SEALED_LETTER.get(), level);
            lockedLetter.configureAuthored(GATE1);
            lockedLetter.setPos(400.0D, 65.0D, -104.0D);
            level.addFreshEntity(lockedLetter);
            boolean rejected = !LetterOpeningService.tryStart(lockedPlayer, lockedLetter);
            check.expect(rejected && LOCKED_MESSAGE.equals(packets(lockedPlayer).lastSystemChatContent())
                            && !LetterOpeningService.hasSessionForVerification(lockedPlayer, lockedLetter.getUUID()),
                    "Chapter 1未綴じでは開封を開始せず正典応答を返す chat=" + packets(lockedPlayer).lastSystemChatContent());
            lockedLetter.discard();
            ServerPlayer finalLockedPlayer = VerificationPlayers.realPlayer(level, UUID.randomUUID(), "vs55_locked_fog");
            check.expect(UnreadHarborFogService.clearAround(finalLockedPlayer, new BlockPos(460, 66, -145)) == 0
                            && !UnreadCharacterSwarmService.spawningAllowed(server),
                    "locked中は霧cell進行と章mob湧きが止まる");
        }

        private void verifyUnlockOpeningAndFog() {
            bindChapter(CH01);
            UnreadHarborFogService.initializeAndSyncForVerification(server);
            check.expect(UnreadHarborFogService.data(server).initialized()
                            && UnreadHarborFogService.data(server).isCleared(25, -7)
                            && UnreadHarborFogService.MODE_ACTIVE.equals(UnreadHarborFogService.mode(server)),
                    "Chapter 1綴じ後に初期霧へ移りactiveなgate clear cellがshared fog dataへ保存される");

            for (String placementId : List.of(GATE1, GATE2, CARGO1, CARGO2)) {
                ContentDefinitions.PlacementDefinition placement = placement(placementId);
                Position pos = ContentPlacementService.resolvePosition(placement).orElseThrow();
                loadChunksAround(pos);
                ContentPlacementService.materialize(level, placementId, placement, pos);
                ContentPlacementService.processPending(server);
            }
            SealedLetterEntity cargo1 = findSealed(CARGO1);
            SealedLetterEntity cargo2 = findSealed(CARGO2);
            check.expect(cargo1 != null && cargo2 != null && findSealed(GATE1) != null && findSealed(GATE2) != null,
                    "unlock後にauthored sealed letter4件が実体化する");

            ServerPlayer opener = VerificationPlayers.realPlayer(level, OPENER, "vs55_opener");
            ServerPlayer other = VerificationPlayers.realPlayer(level, OTHER, "vs55_other");
            opener.getInventory().clearContent();
            other.getInventory().clearContent();
            opener.setHealth(opener.getMaxHealth());
            opener.setPos(cargo1.getX(), cargo1.getY(), cargo1.getZ());
            boolean started = LetterOpeningService.tryStart(opener, cargo1);
            opener.setPos(cargo1.getX() + 2.0D, cargo1.getY(), cargo1.getZ());
            LetterOpeningService.onPlayerTick(new PlayerTickEvent.Post(opener));
            check.expect(started && !LetterOpeningService.hasSessionForVerification(opener, cargo1.getUUID()),
                    "開封中に1blockを超えて動くとserver側sessionが中断される");

            opener.setPos(cargo1.getX(), cargo1.getY(), cargo1.getZ());
            boolean restarted = LetterOpeningService.tryStart(opener, cargo1);
            opener.setHealth(Math.max(1.0F, opener.getHealth() - 1.0F));
            LetterOpeningService.onPlayerTick(new PlayerTickEvent.Post(opener));
            boolean damageInterrupted = !LetterOpeningService.hasSessionForVerification(opener, cargo1.getUUID());
            opener.setHealth(opener.getMaxHealth());
            check.expect(restarted && damageInterrupted, "開封中にダメージを受けるとserver側sessionが中断される");

            LetterOpeningService.tryStart(opener, cargo1);
            var damageContainer = new net.neoforged.neoforge.common.damagesource.DamageContainer(opener.damageSources().generic(), 1.0F);
            LetterOpeningService.onLivingDamagePre(new net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Pre(opener, damageContainer));
            check.expect(!LetterOpeningService.hasSessionForVerification(opener, cargo1.getUUID()),
                    "体力減少へ留まらないdamage eventでも開封が中断される");

            boolean deathStarted = LetterOpeningService.tryStart(opener, cargo1);
            opener.setHealth(0.0F);
            LetterOpeningService.onPlayerTick(new PlayerTickEvent.Post(opener));
            boolean deathInterrupted = !LetterOpeningService.hasSessionForVerification(opener, cargo1.getUUID());
            opener.setHealth(opener.getMaxHealth());
            check.expect(deathStarted && deathInterrupted, "開封中に死亡するとserver側sessionが中断される");

            boolean firstTarget = LetterOpeningService.tryStart(opener, cargo1);
            boolean secondTarget = LetterOpeningService.tryStart(opener, cargo2);
            check.expect(firstTarget && secondTarget
                            && !LetterOpeningService.hasSessionForVerification(opener, cargo1.getUUID())
                            && LetterOpeningService.hasSessionForVerification(opener, cargo2.getUUID()),
                    "別targetを開き始めると前の開封が中断される");
            opener.setPos(cargo2.getX() + 2.0D, cargo2.getY(), cargo2.getZ());
            LetterOpeningService.onPlayerTick(new PlayerTickEvent.Post(opener));

            ServerPlayer farCompleter = VerificationPlayers.realPlayer(level, UUID.randomUUID(), "vs55_far_completer");
            farCompleter.setPos(cargo1.getX() + 8.0D, cargo1.getY(), cargo1.getZ());
            LetterOpeningService.completeForVerification(farCompleter, cargo1);
            check.expect(countItem(farCompleter, UnderstoryItems.DELIVERED_LETTER.get().asItem()) == 0
                            && !ContentPlacementService.placementData(server).hasAcquired(CARGO1, farCompleter.getUUID()),
                    "完了時の距離再検証を通らない開封は報酬と取得記録を作らない");

            opener.setPos(cargo1.getX(), cargo1.getY(), cargo1.getZ());
            boolean completionStarted = LetterOpeningService.tryStart(opener, cargo1);
            for (int i = 0; i < 30; i++) {
                advanceGameTime(1L);
                LetterOpeningService.onPlayerTick(new PlayerTickEvent.Post(opener));
            }
            int centerX = UnreadHarborFogMath.cellCoord(cargo1.blockPosition().getX(), 16);
            int centerZ = UnreadHarborFogMath.cellCoord(cargo1.blockPosition().getZ(), 16);
            boolean neighborsCleared = true;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    neighborsCleared &= UnreadHarborFogService.data(server).isCleared(centerX + dx, centerZ + dz);
                }
            }
            boolean openerHasDelivered = countItem(opener, UnderstoryItems.DELIVERED_LETTER.get().asItem()) >= 1;
            boolean personal = ContentPlacementService.placementData(server).hasAcquired(CARGO1, OPENER)
                    && !cargo1.broadcastToPlayer(opener)
                    && cargo1.broadcastToPlayer(other)
                    && !cargo1.isRemoved();
            check.expect(completionStarted && openerHasDelivered && personal,
                    "30tick完了で届いた手紙を得て、authored personal_instanceは開いた本人へだけ消える");
            check.expect(neighborsCleared,
                    "開封で中心cellと周囲8cellが共有clearになる center=" + centerX + "," + centerZ);

            CompoundTag savedFog = UnreadHarborFogService.data(server).save(new CompoundTag(), server.registryAccess());
            UnreadHarborFogData loadedFog = UnreadHarborFogData.load(savedFog, server.registryAccess());
            check.expect(loadedFog.initialized() && loadedFog.isCleared(centerX, centerZ)
                            && loadedFog.schemaVersionForVerification() == UnreadHarborFogData.CURRENT_SCHEMA_VERSION,
                    "共有霧SavedData schema v1がclear bitとinitializedを保存・読み戻す");
            savedFog.putInt("vs55_future_extension", 7);
            CompoundTag unknownRoundTrip = UnreadHarborFogData.load(savedFog, server.registryAccess())
                    .save(new CompoundTag(), server.registryAccess());
            check.expect(unknownRoundTrip.getInt("vs55_future_extension") == 7,
                    "共有霧SavedDataは将来版の未知root fieldを再保存まで落とさない");

            ServerPlayer otherCompleter = VerificationPlayers.realPlayer(level, UUID.randomUUID(), "vs55_second_opener");
            otherCompleter.setPos(cargo1.getX(), cargo1.getY(), cargo1.getZ());
            LetterOpeningService.completeForVerification(otherCompleter, cargo1);
            check.expect(countItem(otherCompleter, UnderstoryItems.DELIVERED_LETTER.get().asItem()) >= 1
                            && ContentPlacementService.placementData(server).hasAcquired(CARGO1, otherCompleter.getUUID())
                            && !cargo1.isRemoved(),
                    "未開封の他人も同じauthored手紙を開け、実体は共有のまま残る");

            CompoundTag beforeClearAll = UnreadHarborFogService.data(server).save(new CompoundTag(), server.registryAccess());
            UnreadHarborFogService.clearAll(server);
            boolean clearAllWorks = UnreadHarborFogService.MODE_CLEARED.equals(UnreadHarborFogService.mode(server))
                    && !UnreadHarborFogService.renewableMaterialAvailable(server, "understory:paper_piece")
                    && !UnreadHarborFogService.renewableMaterialAvailable(server, "understory:delivered_letter");
            UnreadHarborFogService.data(server).restoreFrom(beforeClearAll, server.registryAccess());
            check.expect(clearAllWorks, "clearAll APIは全cell clearと再生可能mob source停止へ移る");
        }

        private void verifyUnreadCharacterMob() {
            check.expect(!UnreadCharacterSwarmService.spawnPositionOpen(server, new BlockPos(422, 66, -117))
                            && UnreadCharacterSwarmService.spawnPositionOpen(server, new BlockPos(463, 67, -145)),
                    "晴れたcellでは新規群体が出ず、未クリアcellでは発生位置が開いている");
            java.util.Set<UUID> preexistingMobIds = new java.util.HashSet<>();
            for (UnreadCharacterEntity entity : UnreadCharacterSwarmService.zoneMobsIncludingHiddenForVerification(level, "sorting_office")) {
                preexistingMobIds.add(entity.getUUID());
            }
            ServerPlayer naturalTrigger = VerificationPlayers.realPlayer(level, UUID.randomUUID(), "vs55_natural_spawn");
            naturalTrigger.setPos(463.5D, 67.0D, -145.5D);
            loadEntityTickingChunksAround(naturalTrigger.blockPosition());
            level.addNewPlayer(naturalTrigger);
            boolean naturalSpawned = false;
            try {
                for (int attempt = 0; attempt < 80 && !naturalSpawned; attempt++) {
                    naturalSpawned = UnreadCharacterSwarmService.tickZoneForVerification(level, "sorting_office");
                }
            } finally {
                level.removePlayerImmediately(naturalTrigger, net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
            }
            List<UnreadCharacterEntity> naturalMobs = UnreadCharacterSwarmService.zoneMobsIncludingHiddenForVerification(level, "sorting_office").stream()
                    .filter(entity -> !preexistingMobIds.contains(entity.getUUID()))
                    .toList();
            check.expect(naturalSpawned && naturalMobs.size() >= 5 && naturalMobs.size() <= 8
                            && naturalMobs.stream().map(UnreadCharacterEntity::groupId).distinct().count() == 1,
                    "自然湧きtickは濃霧zoneで5〜8体の1群体を発生させる count=" + naturalMobs.size());
            for (UnreadCharacterEntity entity : naturalMobs) {
                entity.discard();
            }

            int before = level.getEntitiesOfClass(UnreadCharacterEntity.class, SORTING_ZONE_BOX, entity -> !entity.isRemoved()).size();
            int spawned = UnreadCharacterSwarmService.forceSpawnZone(level, "sorting_office", 7, false);
            List<UnreadCharacterEntity> mobs = level.getEntitiesOfClass(UnreadCharacterEntity.class, SORTING_ZONE_BOX,
                    entity -> !entity.isRemoved() && "sorting_office".equals(entity.zoneId()));
            check.expect(spawned == 7 && mobs.size() >= before + 7
                            && mobs.stream().allMatch(UnreadCharacterEntity::hostileFlying)
                            && mobs.stream().allMatch(entity -> entity.getMaxHealth() == 8.0F)
                            && mobs.stream().map(UnreadCharacterEntity::groupId).distinct().count() == 1,
                    "群体湧きは1 group 5〜8体・HP8・飛行個体のみ敵性の初期状態を持つ count=" + mobs.size());
            ContentDefinitions.ChapterFogRulesDefinition.FogMob mobRule = UnreadHarborFogService.mobRule(server);
            check.expect(mobRule != null
                            && UnreadCharacterSwarmService.groupSize(mobRule, 2, 0, 0) == 5
                            && UnreadCharacterSwarmService.groupSize(mobRule, 2, 5, 0) == 7
                            && UnreadCharacterSwarmService.spawnWeightForDensity(3) > UnreadCharacterSwarmService.spawnWeightForDensity(2)
                            && UnreadCharacterSwarmService.spawnWeightForDensity(2) > UnreadCharacterSwarmService.spawnWeightForDensity(1),
                    "群体sizeはmolder degree5で+2、発生率は霧densityへ比例する");
            UnreadCharacterEntity mob = mobs.isEmpty() ? null : mobs.get(0);
            check.expect(mob instanceof net.minecraft.world.entity.monster.Enemy
                            && mobRule != null && mobRule.contactDamage() == 2.0D,
                    "飛行個体はEnemyとして既存の没腐戦闘補正へ乗り接触2HPをデータへ持つ");
            double contactDamage = -1.0D;
            if (mob != null) {
                ServerPlayer contactVictim = VerificationPlayers.realPlayer(level, UUID.randomUUID(), "vs55_contact_victim");
                contactVictim.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                contactVictim.getAbilities().invulnerable = false;
                contactVictim.setHealth(contactVictim.getMaxHealth());
                VerificationWorld.clearInvulnerability(contactVictim);
                contactVictim.setPos(mob.getX(), mob.getY(), mob.getZ());
                level.addNewPlayer(contactVictim);
                float contactHealthBefore = contactVictim.getHealth();
                try {
                    mob.tick();
                    contactDamage = contactHealthBefore - contactVictim.getHealth();
                } finally {
                    level.removePlayerImmediately(contactVictim, net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
                }
            }
            check.expect(contactDamage >= 1.99D && contactDamage <= 2.01D,
                    "飛行個体の接触は没腐度0の生存playerへ実効2HPを与える damage=" + contactDamage);
            boolean paperDrop = false;
            boolean paperOrigin = false;
            for (int attempt = 0; attempt < 12 && !paperDrop; attempt++) {
                UnreadCharacterEntity victim = new UnreadCharacterEntity(com.understory.foreign.UnderstoryEntities.UNREAD_CHARACTER.get(), level);
                victim.configureGroup("sorting_office", "vs55_drop", false);
                victim.setPos(462.0D + attempt * 0.2D, 67.0D, -145.0D);
                level.addFreshEntity(victim);
                ServerPlayer attacker = VerificationPlayers.realPlayer(level, UUID.randomUUID(), "vs55_drop_attacker");
                victim.hurt(attacker.damageSources().playerAttack(attacker), 100.0F);
                List<ItemEntity> drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(456, 60, -151, 469, 75, -139),
                        item -> item.getItem().is(UnderstoryItems.PAPER_PIECE.get()));
                if (!drops.isEmpty()) {
                    paperDrop = true;
                    OriginData origin = drops.get(0).getItem().get(UnderstoryDataComponents.ORIGIN.get());
                    paperOrigin = origin != null && "読まれなかった港".equals(origin.discardedLocation());
                }
            }
            check.expect(paperDrop && paperOrigin,
                    "hostile killのpaper piece dropは80%確率を持ち、再投棄でガラクタ化しないORIGINを持つ");
            UnreadCharacterEntity scatteringVictim = new UnreadCharacterEntity(com.understory.foreign.UnderstoryEntities.UNREAD_CHARACTER.get(), level);
            scatteringVictim.configureGroup("sorting_office", "vs55_scatter_drop", false);
            scatteringVictim.setPos(474.0D, 67.0D, -138.0D);
            level.addFreshEntity(scatteringVictim);
            scatteringVictim.beginScatter();
            ServerPlayer scatterAttacker = VerificationPlayers.realPlayer(level, UUID.randomUUID(), "vs55_scatter_attacker");
            scatteringVictim.hurt(scatterAttacker.damageSources().playerAttack(scatterAttacker), 100.0F);
            check.expect(level.getEntitiesOfClass(ItemEntity.class, new AABB(472, 63, -140, 476, 72, -136),
                            item -> item.getItem().is(UnderstoryItems.PAPER_PIECE.get())).isEmpty(),
                    "clear後に散開する非敵性個体はpaper pieceをdropせず資源化しない");
            ItemStack unanswered = Chapter2LetterItems.unansweredLetter();
            check.expect(unanswered.get(UnderstoryDataComponents.ORIGIN.get()) != null
                            && com.understory.trashbin.L1TrashBinService.chapterAffinity(
                                    unanswered,
                                    com.understory.trashbin.L1TrashBinService.classify(unanswered)) != null,
                    "unanswered letter drop素材もORIGINを持ち章アフィニティへ戻れる");

            UnreadCharacterEntity landing = new UnreadCharacterEntity(com.understory.foreign.UnderstoryEntities.UNREAD_CHARACTER.get(), level);
            landing.configureGroup("sorting_office", "vs55_landing", false);
            landing.setPos(463.5D, 67.0D, -145.5D);
            level.addFreshEntity(landing);
            int mobLettersBeforeConversion = UnreadHarborFogService.data(server).mobLetterCount("sorting_office");
            boolean converted = UnreadCharacterSwarmService.convertToLetter(level, landing);
            SealedLetterEntity mobLetter = converted ? nearestMobLetter(landing.blockPosition()) : null;
            check.expect(converted && mobLetter != null && mobLetter.isMobShared()
                            && mobLetter.blockPosition().distSqr(landing.blockPosition()) <= 1,
                    "静止した文字は位置連続性を保って共有一点物のsealed_letterへ変換される");
            if (converted) {
                landing.discard();
            }

            ServerPlayer mobOpener = VerificationPlayers.realPlayer(level, MOB_PLAYER, "vs55_mob_opener");
            mobOpener.getInventory().clearContent();
            mobOpener.setPos(mobLetter.getX(), mobLetter.getY(), mobLetter.getZ());
            LetterOpeningService.completeForVerification(mobOpener, mobLetter);
            check.expect(countItem(mobOpener, UnderstoryItems.DELIVERED_LETTER.get().asItem()) >= 1 && mobLetter.isRemoved(),
                    "静止個体の開封はdelivered letterを100%返し共有一点物を消費する");
            check.expect(UnreadHarborFogService.data(server).mobLetterCount("sorting_office") == mobLettersBeforeConversion,
                    "静止手紙cap台帳は変換で増え開封消費で減る");

            int existingLetters = UnreadHarborFogService.data(server).mobLetterCount("sorting_office");
            for (int i = existingLetters; i < 8; i++) {
                SealedLetterEntity filler = new SealedLetterEntity(com.understory.foreign.UnderstoryEntities.SEALED_LETTER.get(), level);
                filler.configureMobShared("sorting_office");
                filler.setPos(448.0D + i, 67.0D, -158.0D);
                level.addFreshEntity(filler);
                UnreadHarborFogService.data(server).incrementMobLetterCount("sorting_office");
            }
            UnreadCharacterEntity overflow = new UnreadCharacterEntity(com.understory.foreign.UnderstoryEntities.UNREAD_CHARACTER.get(), level);
            overflow.configureGroup("sorting_office", "vs55_overflow", false);
            overflow.setPos(450.0D, 67.0D, -158.0D);
            level.addFreshEntity(overflow);
            check.expect(!UnreadCharacterSwarmService.convertToLetter(level, overflow),
                    "zoneあたり8件の静止手紙capを超える個体は蓄積せず散開へ回る");
            overflow.discard();

            UnreadCharacterEntity scatter = new UnreadCharacterEntity(com.understory.foreign.UnderstoryEntities.UNREAD_CHARACTER.get(), level);
            scatter.configureGroup("sorting_office", "vs55_scatter", false);
            scatter.setPos(464.0D, 67.0D, -146.0D);
            level.addFreshEntity(scatter);
            ServerPlayer scatterPlayer = VerificationPlayers.realPlayer(level, UUID.randomUUID(), "vs55_scatter_player");
            UnreadHarborFogService.clearAround(scatterPlayer, scatter.blockPosition());
            boolean stopHostility = UnreadCharacterSwarmService.shouldStopHostility(level, scatter);
            scatter.tick();
            check.expect(stopHostility && scatter.swarmState() == UnreadCharacterEntity.STATE_SCATTERING,
                    "clear cell内の既存飛行個体は敵性を失い散開へ移る");
        }

        private void loadEntityTickingChunksAround(BlockPos center) {
            int chunkX = center.getX() >> 4;
            int chunkZ = center.getZ() >> 4;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    level.getChunk(chunkX + dx, chunkZ + dz);
                    level.entityManager.updateChunkStatus(new net.minecraft.world.level.ChunkPos(chunkX + dx, chunkZ + dz),
                            net.minecraft.server.level.FullChunkStatus.ENTITY_TICKING);
                }
            }
        }

        private void preloadRestartChunks() {
            preloadRestartChunk(GATE1);
            preloadRestartChunk(CARGO1);
        }

        private void preloadRestartChunk(String placementId) {
            Optional<Position> resolved = ContentPlacementService.resolvePosition(placement(placementId));
            if (resolved.isEmpty()) {
                return;
            }
            Position pos = resolved.orElseThrow();
            var area = com.understory.persistence.PersistentEntityLifecycleService.SearchArea.aroundBlock(blockPos(pos), 5);
            for (long chunkKey : area.chunkKeys()) {
                net.minecraft.world.level.ChunkPos chunkPos = new net.minecraft.world.level.ChunkPos(chunkKey);
                if (!level.getForcedChunks().contains(chunkKey)) {
                    level.setChunkForced(chunkPos.x, chunkPos.z, true);
                    restartForcedChunks.add(chunkKey);
                }
                level.getChunk(chunkPos.x, chunkPos.z);
                // 実player接近時にchunk systemが行うentity visibility通知だけを再現する。
                // block chunkを読むだけではPersistentEntitySectionManagerへ載らない。
                level.entityManager.updateChunkStatus(chunkPos, net.minecraft.server.level.FullChunkStatus.ENTITY_TICKING);
            }
        }

        private void releaseRestartForcedChunks() {
            for (long chunkKey : restartForcedChunks) {
                level.setChunkForced(net.minecraft.world.level.ChunkPos.getX(chunkKey), net.minecraft.world.level.ChunkPos.getZ(chunkKey), false);
            }
            restartForcedChunks.clear();
        }

        private void verifyRestartPersistence() {
            UnreadHarborFogData fog = UnreadHarborFogService.data(server);
            ContentPlacementData placements = ContentPlacementService.placementData(server);
            int centerX = UnreadHarborFogMath.cellCoord(422, 16);
            int centerZ = UnreadHarborFogMath.cellCoord(-117, 16);
            check.expect(fog.initialized() && fog.isCleared(centerX, centerZ),
                    "再起動後も開封でclearした中心cellがshared fog dataへ残る");
            check.expect(placements.hasAcquired(CARGO1, OPENER),
                    "再起動後もauthored sealed letterのacquiredByが残る");
            check.expect(UnreadHarborFogService.data(server).mobLetterCount("sorting_office") == 8,
                    "再起動後もmob由来静止手紙cap台帳がchunk読込へ依存せず残る");
            check.expect(ChapterProgressData.get(server).chapter(CH01).isBound()
                            && UnreadHarborFogService.MODE_ACTIVE.equals(UnreadHarborFogService.mode(server)),
                    "再起動後もChapter 1綴じ済みとして霧がactive modeへ復帰する");
            ContentDefinitions.PlacementDefinition gatePlacement = placement(GATE1);
            ContentPlacementService.resolvePosition(gatePlacement).ifPresent(this::loadChunksAround);
            SealedLetterEntity unopened = findSealed(GATE1);
            check.expect(unopened != null && !unopened.opened() && unopened.isAuthoredPersonal(),
                    "再起動後も未開封のauthored sealed letter entityが位置・modeを保って残る loaded=" + entitiesLoadedDiagnostic(GATE1));
            ContentDefinitions.PlacementDefinition cargoPlacement = placement(CARGO1);
            ContentPlacementService.resolvePosition(cargoPlacement).ifPresent(this::loadChunksAround);
            SealedLetterEntity cargoLetter = findSealed(CARGO1);
            ServerPlayer openerProbe = VerificationPlayers.realPlayer(level, OPENER, "vs55_restart_opener");
            ServerPlayer otherProbe = VerificationPlayers.realPlayer(level, OTHER, "vs55_restart_other");
            check.expect(cargoLetter != null && !cargoLetter.broadcastToPlayer(openerProbe) && cargoLetter.broadcastToPlayer(otherProbe),
                    "再起動後も開封者だけへauthored letterの個別非表示が効き、未開封者には残る loaded=" + entitiesLoadedDiagnostic(CARGO1));
            ServerPlayer player = VerificationPlayers.realPlayer(level, UUID.randomUUID(), "vs55_restart_probe");
            player.setPos(422.0D, 66.0D, -117.0D);
            UnreadHarborFogService.sendSync(player);
            FogCellSyncPayload payload = packets(player).lastFogCellSync();
            FogCellSyncPayload.Entry center = payload == null ? null : entry(payload, centerX, centerZ);
            check.expect(payload != null && UnreadHarborFogService.MODE_ACTIVE.equals(payload.mode())
                            && center != null && center.cleared(),
                    "再起動後のclient同期も保存済みclear cellをactive modeで返す");
            releaseRestartForcedChunks();
        }

        private SealedLetterEntity nearestMobLetter(BlockPos pos) {
            List<SealedLetterEntity> letters = level.getEntitiesOfClass(SealedLetterEntity.class, new AABB(pos).inflate(2.0D),
                    entity -> !entity.isRemoved() && entity.isMobShared());
            return letters.isEmpty() ? null : letters.get(0);
        }

        private String entitiesLoadedDiagnostic(String placementId) {
            ContentDefinitions.PlacementDefinition placement = placement(placementId);
            Optional<Position> resolved = ContentPlacementService.resolvePosition(placement);
            if (resolved.isEmpty()) {
                return "unresolved";
            }
            BlockPos center = blockPos(resolved.orElseThrow());
            var area = com.understory.persistence.PersistentEntityLifecycleService.SearchArea.aroundBlock(center, 5);
            StringBuilder states = new StringBuilder();
            for (long key : area.chunkKeys()) {
                if (!states.isEmpty()) {
                    states.append('/');
                }
                states.append(net.minecraft.world.level.ChunkPos.getX(key)).append(',').append(net.minecraft.world.level.ChunkPos.getZ(key))
                        .append('=').append(level.entityManager.areEntitiesLoaded(key));
            }
            return states.toString();
        }

        private SealedLetterEntity findSealed(String placementId) {
            ContentDefinitions.PlacementDefinition placement = placement(placementId);
            Optional<Position> resolved = ContentPlacementService.resolvePosition(placement);
            if (resolved.isEmpty()) {
                return null;
            }
            BlockPos center = blockPos(resolved.get());
            return com.understory.persistence.PersistentEntityLifecycleService.scan(
                    level,
                    SealedLetterEntity.class,
                    com.understory.persistence.PersistentEntityLifecycleService.SearchArea.aroundBlock(center, 5),
                    entity -> !entity.isRemoved() && placementId.equals(entity.placementId()))
                    .preferredEntity().orElse(null);
        }

        private FogCellSyncPayload.Entry entry(FogCellSyncPayload payload, int cellX, int cellZ) {
            for (FogCellSyncPayload.Entry entry : payload.cells()) {
                if (entry.cellX() == cellX && entry.cellZ() == cellZ) {
                    return entry;
                }
            }
            return null;
        }

        private int countItem(ServerPlayer player, net.minecraft.world.item.Item item) {
            return player.getInventory().countItem(item);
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

        private VerificationPlayers.CapturingPackets packets(ServerPlayer player) {
            return (VerificationPlayers.CapturingPackets) player.connection;
        }

        private void bindChapter(String chapterId) {
            ChapterProgressData.ChapterRecord record = ChapterProgressData.get(server).chapter(chapterId);
            record.ending = "vs55_test";
            record.binderUuid = "00000000-0000-0000-0000-000000000555";
            record.binderName = "Vs55Probe";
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

        private void clearFogData() {
            UnreadHarborFogData empty = UnreadHarborFogData.create();
            CompoundTag emptyTag = empty.save(new CompoundTag(), server.registryAccess());
            UnreadHarborFogService.data(server).restoreFrom(emptyTag, server.registryAccess());
        }

        private void advanceGameTime(long ticks) {
            var data = server.getWorldData().overworldData();
            data.setGameTime(data.getGameTime() + ticks);
        }

        private void restoreState() {
            server.getWorldData().overworldData().setGameTime(gameTimeBefore);
            ChapterProgressData.get(server).restoreFrom(chapterBefore, server.registryAccess());
            ContentPlacementService.placementData(server).restoreFrom(placementsBefore, server.registryAccess());
            UnreadHarborFogService.data(server).restoreFrom(fogBefore, server.registryAccess());
        }
    }
}
