package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.block.UnderstoryBlocks;
import com.understory.chapter.ChapterProgressData;
import com.understory.content.ContentDefinitions;
import com.understory.content.ReefLayoutDefinitions;
import com.understory.content.UnderstoryContentManager;
import com.understory.encounter.LetterProjectileEntity;
import com.understory.encounter.MailbagProjectileEntity;
import com.understory.encounter.SenderlessLetterEntity;
import com.understory.encounter.ShipArmorLetterEntity;
import com.understory.encounter.UnreadShipCoreEntity;
import com.understory.encounter.UnreadShipEncounterData;
import com.understory.encounter.UnreadShipEncounterService;
import com.understory.item.UnderstoryItems;
import com.understory.letter.LetterOpeningService;
import com.understory.letter.SealedLetterEntity;
import com.understory.letter.UnreadHarborFogService;
import com.understory.salvage.ContentPlacementService;
import com.understory.sound.UnderstorySoundEvents;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * VS-56：座礁船ボスのwave供給・倍率・3幕・死亡/intermission・arena外持出し禁止。
 * restart regressionではfirstがP2途中状態を書き、restartがphase/参加者/供給ledger/永続entityを読む。
 * 実行：-Dunderstory.vs56verify=true
 */
public final class Vs56UnreadShipBossVerification {
    private static final String CH01 = ChapterProgressData.CHAPTER01_CANONICAL;
    private static final String CH02 = UnreadShipEncounterService.CHAPTER_ID;
    private static final String REEF = "understory:unread_harbor";
    private static final UUID PLAYER = UUID.fromString("56565656-5656-4565-8656-565656565601");
    private static final UUID SECOND = UUID.fromString("56565656-5656-4565-8656-565656565602");
    private static final UUID THIRD = UUID.fromString("56565656-5656-4565-8656-565656565603");
    private static final AABB ARENA_SEARCH = new AABB(492, 50, -286, 592, 112, -192);

    private Vs56UnreadShipBossVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs56verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        VerificationServerContinuation.run(server, () -> {
            Run run = new Run(server);
            String restartPhase = System.getProperty("understory.restartRegressionPhase", "");
            if ("restart".equals(restartPhase) || "restart_f11".equals(restartPhase)) {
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
        private final VerificationChecker check = new VerificationChecker("VS-56", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
        private final CompoundTag chapterBefore;
        private final CompoundTag encounterBefore;
        private final long gameTimeBefore;
        private final boolean restartPhase;
        private final boolean restartFirstPhase;
        private final boolean restartF11Phase;
        private final List<Long> restartForcedChunks = new ArrayList<>();
        private final List<ServerPlayer> players = new ArrayList<>();
        private final Map<BlockPos, VerificationWorld.BlockSnapshot> blockSnapshot = new java.util.LinkedHashMap<>();

        private Run(MinecraftServer server) {
            this.server = server;
            this.level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
            this.chapterBefore = ChapterProgressData.get(server).save(new CompoundTag(), server.registryAccess());
            this.encounterBefore = new CompoundTag();
            UnreadShipEncounterService.data(server).save(encounterBefore, server.registryAccess());
            this.gameTimeBefore = server.getWorldData().overworldData().getGameTime();
            this.restartPhase = "restart".equals(System.getProperty("understory.restartRegressionPhase", ""));
            this.restartFirstPhase = "first".equals(System.getProperty("understory.restartRegressionPhase", ""));
            this.restartF11Phase = "restart_f11".equals(System.getProperty("understory.restartRegressionPhase", ""));
        }

        private void run() {
            try {
                if (level == null) {
                    check.expect(false, "国次元がVS-56へ登録される");
                    check.finish("vs56");
                    return;
                }
                if (restartF11Phase) {
                    verifyRestartF11Persistence();
                } else if (restartPhase) {
                    verifyRestartPersistence();
                } else if (restartFirstPhase) {
                    writeRestartFixture();
                } else {
                    verifyStaticDefinitions();
                    materializeBossShip();
                    verifyScalingAndBackpressure();
                    verifyLateJoinScalingAndCargoOccupancy();
                    verifyLockedGate();
                    verifyCombatFlow();
                    restoreState();
                }
            } catch (Exception exception) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-56] 検証で例外: FAIL", exception);
                if (!restartFirstPhase && !restartPhase && !restartF11Phase) {
                    try {
                        restoreState();
                    } catch (Exception restoreFailure) {
                        TheUnderstory.LOGGER.warn("[VS-56] state復元に失敗", restoreFailure);
                    }
                }
            }
            check.finish("vs56");
        }

        private boolean interactionHitboxMatchesDisplay(String entityId, float width, float height) {
            var type = BuiltInRegistries.ENTITY_TYPE.get(id(entityId));
            if (type == null) {
                return false;
            }
            var dims = type.getDimensions();
            return Math.abs(dims.width() - width) < 0.001F && Math.abs(dims.height() - height) < 0.001F;
        }

        private void verifyStaticDefinitions() {
            ContentDefinitions.ChapterDefinition chapter = UnderstoryContentManager.chapters().get(ResourceLocation.parse("understory:chapter02_unread_harbor"));
            check.expect(chapter != null
                            && chapter.boss().isPresent()
                            && "unread_ship_chapter02".equals(chapter.boss().get().adapter())
                            && "understory:unread_ship_core".equals(chapter.boss().get().entityId())
                            && chapter.verification().suites().contains("vs56"),
                    "chapter02がunread_ship core bossとvs56 regression suiteを宣言する");
            ReefLayoutDefinitions.ReefLayoutDefinition layout = layout();
            long waveAnchors = layout == null ? 0 : layout.anchors().stream().filter(anchor -> anchor.name().startsWith("ship_wave_landing_")).count();
            long arenaRegions = layout == null ? 0 : layout.regions().stream().filter(region -> "boss_arena".equals(region.regionType())).count();
            check.expect(layout != null && waveAnchors == 10 && arenaRegions == 3
                            && layout.anchor("ship_deck_core") != null
                            && layout.anchor("ship_f11_spawn") != null
                            && layout.anchor("harbor_ship_mast_base") != null,
                    "boss arena3box・wave landing10点・core/F11/mast anchorがreef layoutへデータ駆動で定義される wave="
                            + waveAnchors + " arena=" + arenaRegions);
            check.expect(UnreadShipEncounterService.insideBossArena(deckPos())
                            && UnreadShipEncounterService.insideBossArena(cargoPos())
                            && !UnreadShipEncounterService.insideBossArena(new BlockPos(480, 70, -200))
                            && !UnreadShipEncounterService.insideBossArena(new BlockPos(410, 66, -100))
                            && !UnreadShipEncounterService.insideBossArena(new BlockPos(535, 63, -240)),
                    "複数boss arena boxが甲板・貨物室を含み港入口・沖・船腹下の泳ぐ層を含まない");
            check.expect(BuiltInRegistries.ENTITY_TYPE.containsKey(id("unread_ship_core"))
                            && BuiltInRegistries.ENTITY_TYPE.containsKey(id("letter_projectile"))
                            && BuiltInRegistries.ENTITY_TYPE.containsKey(id("mailbag_projectile"))
                            && BuiltInRegistries.ENTITY_TYPE.containsKey(id("senderless_letter"))
                            && BuiltInRegistries.ENTITY_TYPE.containsKey(id("ship_armor_letter"))
                            && BuiltInRegistries.BLOCK.containsKey(id("sealed_mail_cargo"))
                            && BuiltInRegistries.ITEM.containsKey(id("senderless_letter")),
                    "boss構成entity・貨物block・F11視覚itemがregistryへ登録される");
            check.expect(interactionHitboxMatchesDisplay("sealed_letter", 1.0F, 0.5F)
                            && interactionHitboxMatchesDisplay("senderless_letter", 1.0F, 0.5F)
                            && interactionHitboxMatchesDisplay("unread_ship_core", 1.75F, 1.75F),
                    "開封手紙・F11・核心のinteraction hitboxが表示spansへ揃う（#553——表示だけ大きいと照準が乗っても反応しない）");
            check.expect(BuiltInRegistries.SOUND_EVENT.containsKey(id("mob.ship.sail"))
                            && BuiltInRegistries.SOUND_EVENT.containsKey(id("mob.letter.storm"))
                            && BuiltInRegistries.SOUND_EVENT.containsKey(id("mob.mailbag.throw"))
                            && BuiltInRegistries.SOUND_EVENT.containsKey(id("event.letter.final")),
                    "帆telegraph・手紙雨・郵袋・完了音がsound registryへ登録される");
            check.expect(UnderstorySoundEvents.EVENT_LETTER_FINAL.getId().equals(id("event.letter.final")),
                    "event.letter.finalがsound registryへ登録される");
            boolean finalSoundEntry = com.understory.measurement.MeasurementContent.soundEntry("understory:event.letter.final").isPresent();
            VerificationChecker.expectMeasurementCatalogState(check,
                    finalSoundEntry,
                    finalSoundEntry,
                    "event.letter.finalがmeasurement sound catalogへ登録される",
                    "measurement登録境界外ではevent.letter.final sound catalogを読み込まない");
            boolean bossTriggerFirst = com.understory.measurement.MeasurementContent.trigger("M-02-4").isPresent();
            boolean bossTriggerLast = com.understory.measurement.MeasurementContent.trigger("M-02-10").isPresent();
            VerificationChecker.expectMeasurementCatalogState(check,
                    bossTriggerFirst && bossTriggerLast,
                    bossTriggerFirst || bossTriggerLast,
                    "M-02-4〜10のboss triggerがmeasurement catalogへ登録される",
                    "measurement登録境界外ではM-02-4〜10 trigger catalogを読み込まない");
            ContentDefinitions.LorePageDefinition lore = UnderstoryContentManager.lorePages().get(ResourceLocation.parse("understory:chapter02_f11"));
            check.expect(lore != null
                            && lore.pageData().pages().size() == 1
                            && lore.pageData().pages().get(0).contains("差出人欄は空白")
                            && lore.pageData().pages().get(0).contains("次の読み手へ")
                            && !lore.pageData().pages().get(0).contains("【頁1】"),
                    "TX-02-F11が構造markerを見せず正典本文で読める");
            UnreadShipEncounterService.ArmorRequirements solo = UnreadShipEncounterService.armorRequirements(1);
            UnreadShipEncounterService.ArmorRequirements four = UnreadShipEncounterService.armorRequirements(4);
            check.expect(solo.total() == 25 && solo.p1() == 10 && solo.p2() == 15
                            && four.total() == 63 && four.p1() == 25 && four.p2() == 38,
                    "armor要求量がsolo 10+15=25・4player 25+38=63で4:6分割される solo="
                            + solo.total() + "/" + solo.p1() + "/" + solo.p2()
                            + " four=" + four.total() + "/" + four.p1() + "/" + four.p2());
            check.expect(chapter != null && "playable".equals(chapter.implementationStatus())
                            && !chapter.contentMetrics().chapterItemIds().contains("understory:senderless_letter"),
                    "C2-06後もchapter02 playableのままsenderless_letterを素材forecastへ混ぜない");
        }

        private void materializeBossShip() {
            for (String kind : List.of("harbor_ship_bow", "harbor_ship_mid", "harbor_ship_stern", "harbor_ship_mast")) {
                ResourceLocation placementId = ResourceLocation.fromNamespaceAndPath("understory", "chapter02/unread_harbor/" + kind);
                ContentDefinitions.PlacementDefinition placement = UnderstoryContentManager.placements().get(placementId);
                ReefLayoutDefinitions.LayoutAnchor anchor = placement == null || placement.anchor().isEmpty()
                        ? null
                        : layout().anchor(placement.anchor().orElseThrow().name());
                if (placement != null && anchor != null) {
                    ContentPlacementService.materialize(level, placementId.toString(), placement, anchor.position());
                }
            }
            loadArenaChunks();
        }

        private void verifyScalingAndBackpressure() {
            resetChapterRecords();
            resetEncounter();
            cleanupEncounterEntities();
            UnreadShipEncounterData data = UnreadShipEncounterService.data(server);
            for (int i = 0; i < 4; i++) {
                data.addParticipant(UUID.randomUUID());
            }
            advance(1);
            check.expect(data.maxParticipants() == 4
                            && data.p1RequirementCache() + data.p2RequirementCache() == 63
                            && data.p1RequirementCache() == 25 && data.p2RequirementCache() == 38,
                    "最大参加者4人相当で要求63・P1=25/P2=38へ再導出される req="
                            + data.p1RequirementCache() + "/" + data.p2RequirementCache());

            resetEncounter();
            data = UnreadShipEncounterService.data(server);
            data.addParticipant(PLAYER);
            data.state(UnreadShipEncounterData.EncounterState.P2);
            for (int i = 0; i < 7; i++) {
                data.addSupplyLetter(new UnreadShipEncounterData.SupplyLetter(UUID.randomUUID(),
                        deckPos().getX(), deckPos().getY(), deckPos().getZ(), 1));
            }
            data.waveTicksRemaining(2);
            advance(1);
            check.expect(data.waveTicksRemaining() == 1,
                    "backpressure閾値は乱数3枚waveでなく最大4枚wave基準で、7/8ではwave countdownを止めない ticks="
                            + data.waveTicksRemaining());
            data.addSupplyLetter(new UnreadShipEncounterData.SupplyLetter(UUID.randomUUID(),
                    deckPos().getX(), deckPos().getY(), deckPos().getZ(), 1));
            advance(1);
            check.expect(data.waveIndex() == 0 && data.waveTicksRemaining() == 60,
                    "着地済み未開封が2波閾値へ達するとwaveを出さず3秒の安全間隔へ保持する ticks=" + data.waveTicksRemaining());
            data.clearSupplyLetters();
            advance(59);
            boolean notYet = data.waveIndex() == 0;
            advance(1);
            check.expect(notYet && data.waveIndex() == 1 && countEntities(LetterProjectileEntity.class) >= 3
                            && data.waveTicksRemaining() >= 399 && data.waveTicksRemaining() <= 499,
                    "backpressure解除後は60tickの安全間隔を経て閾値未満のwaveを全数出し次回帆telegraph間隔も20〜25秒へ入る wave="
                            + data.waveIndex() + " ticks=" + data.waveTicksRemaining());

            BlockPos mast = pos(layout().anchor("harbor_ship_mast_base").position());
            BlockPos farTarget = null;
            for (ReefLayoutDefinitions.LayoutAnchor anchor : layout().anchors()) {
                if ("ship_wave_landing_10".equals(anchor.name())) {
                    farTarget = pos(anchor.position());
                }
            }
            check.expect(farTarget != null, "early hit検証用のlanding anchorがある");
            LetterProjectileEntity manual = new LetterProjectileEntity(
                    com.understory.foreign.UnderstoryEntities.LETTER_PROJECTILE.get(), level);
            Vec3 start = Vec3.atCenterOf(mast).add(0.0D, 6.0D, 0.0D);
            manual.configure(start, Vec3.atCenterOf(farTarget), 40, 3.0F, 99);
            manual.moveTo(start.x, start.y, start.z, 0.0F, 0.0F);
            level.addFreshEntity(manual);
            ServerPlayer hitter = addPlayer(SECOND, "vs56_early_hit");
            hitter.setPos(start.x, start.y - 0.4D, start.z);
            VerificationWorld.clearInvulnerability(hitter);
            for (int i = 0; i < 6 && !manual.isRemoved(); i++) {
                manual.tick();
            }
            UnreadShipEncounterData.SupplyLetter converted = data.supplyLetters().values().stream()
                    .filter(letter -> letter.waveIndex() == 99).findFirst().orElse(null);
            check.expect(manual.isRemoved() && converted != null
                            && new BlockPos(converted.x(), converted.y(), converted.z()).distSqr(farTarget) > 4.0D,
                    "player命中した手紙は遠い本来targetへ転送せず命中位置へ最も近い歩行着弾点へ落ちる converted="
                            + (converted == null ? "none" : converted.x() + "," + converted.y() + "," + converted.z()));
            // 供給手紙の重なり回避（Issue #594）——同じ位置へ連続で変換しても、
            // 空いているanchorへ分散し同一anchorへ重ならない。
            for (int i = 0; i < 3; i++) {
                LetterProjectileEntity extra = new LetterProjectileEntity(
                        com.understory.foreign.UnderstoryEntities.LETTER_PROJECTILE.get(), level);
                extra.configure(start, Vec3.atCenterOf(farTarget), 40, 3.0F, 98);
                extra.moveTo(start.x, start.y, start.z, 0.0F, 0.0F);
                level.addFreshEntity(extra);
                UnreadShipEncounterService.convertProjectileToSupply(level, extra);
            }
            List<BlockPos> spreadPositions = data.supplyLetters().values().stream()
                    .filter(letter -> letter.waveIndex() == 98 || letter.waveIndex() == 99)
                    .map(letter -> new BlockPos(letter.x(), letter.y(), letter.z()))
                    .toList();
            check.expect(spreadPositions.size() == 4
                            && spreadPositions.stream().distinct().count() == spreadPositions.size(),
                    "供給手紙は同一anchorへ重ならず空いているanchorへ分散する positions=" + spreadPositions);
            removePlayer(hitter);
            resetEncounter();
            cleanupEncounterEntities();
        }

        private void verifyLateJoinScalingAndCargoOccupancy() {
            resetChapterRecords();
            bindChapter(CH01);
            resetEncounter();
            cleanupEncounterEntities();
            ServerPlayer first = addPlayer(PLAYER, "vs56_scaling");
            first.setPos(deckPos().getX() + 0.5D, deckPos().getY() + 1.0D, deckPos().getZ() + 0.5D);
            advance(2);
            UnreadShipEncounterData data = UnreadShipEncounterService.data(server);
            for (int i = 0; i < 5; i++) {
                data.incrementProgress(UnreadShipEncounterData.EncounterState.P1);
            }
            ServerPlayer second = addPlayer(SECOND, "vs56_late_join");
            second.setPos(deckPos().getX() + 0.5D, deckPos().getY() + 1.0D, deckPos().getZ() + 0.5D);
            // 参加者登録はarena走査、requirement再導出は次tick先頭なので、2tickで確定する。
            advance(2);
            check.expect(data.maxParticipants() == 2
                            && data.p1RequirementCache() == 15 && data.p2RequirementCache() == 23
                            && data.p1Progress() == 5,
                    "途中参加で最大参加者2人へ引き上げ要求15+23へ再導出し完了前進行を巻き戻さない req="
                            + data.p1RequirementCache() + "/" + data.p2RequirementCache() + " progress=" + data.p1Progress());
            second.setPos(outsidePos().getX() + 0.5D, outsidePos().getY(), outsidePos().getZ() + 0.5D);
            advance(1);
            check.expect(data.maxParticipants() == 2 && data.p1RequirementCache() == 15,
                    "途中離脱では人数係数を下げない");
            removePlayer(second);

            clearCargoBlockadeBlocks();
            BlockPos inside = cargoRoomInsidePos();
            first.setPos(inside.getX() + 0.5D, inside.getY() + 0.2D, inside.getZ() + 0.5D);
            advance(2);
            int sealedWhileOccupied = cargoBlockadeCount();
            first.setPos(deckPos().getX() + 0.5D, deckPos().getY() + 1.0D, deckPos().getZ() + 0.5D);
            advance(2);
            check.expect(sealedWhileOccupied == 0 && cargoBlockadeCount() > 0,
                    "貨物室へ生存playerが居る初回封鎖は閉じ込めを避けて延期し退出後に物理封鎖する occupied="
                            + sealedWhileOccupied + " after=" + cargoBlockadeCount());

            clearCargoBlockadeBlocks();
            ReefLayoutDefinitions.LayoutRegion blockade = cargoRegion("boss_cargo_blockade");
            BlockPos obstructionPos = pos(blockade.origin());
            SenderlessLetterEntity obstruction = new SenderlessLetterEntity(
                    com.understory.foreign.UnderstoryEntities.SENDERLESS_LETTER.get(), level);
            obstruction.moveTo(obstructionPos.getX() + 0.5D, obstructionPos.getY() + 0.05D, obstructionPos.getZ() + 0.5D, 0.0F, 0.0F);
            level.addFreshEntity(obstruction);
            advance(2);
            int sealedWhileDisplayInside = cargoBlockadeCount();
            obstruction.discard();
            advance(2);
            check.expect(sealedWhileDisplayInside == 0 && cargoBlockadeCount() > 0,
                    "封鎖位置へdisplay実体が重なる間は配置を延期し、実体が居なくなってから物理封鎖する occupied="
                            + sealedWhileDisplayInside + " after=" + cargoBlockadeCount());

            first.setPos(outsidePos().getX() + 0.5D, outsidePos().getY(), outsidePos().getZ() + 0.5D);
            advance(102);
            boolean intermissionReached = data.state() == UnreadShipEncounterData.EncounterState.INTERMISSION;
            ServerPlayer third = addPlayer(THIRD, "vs56_intermission_join");
            third.setPos(deckPos().getX() + 0.5D, deckPos().getY() + 1.0D, deckPos().getZ() + 0.5D);
            advance(2);
            check.expect(intermissionReached
                            && data.state().combatActive()
                            && data.participants().contains(THIRD),
                    "intermission中の新規入場者もparticipantへ追加して元参加者を待たず再開する");
            removePlayer(third);
            removePlayer(first);
            resetEncounter();
            cleanupEncounterEntities();

            data.state(UnreadShipEncounterData.EncounterState.P2);
            advance(1);
            while (data.p1Progress() < data.p1RequirementCache()) {
                data.incrementProgress(UnreadShipEncounterData.EncounterState.P1);
            }
            first = addPlayer(PLAYER, "vs56_completed_phase_join");
            first.setPos(deckPos().getX() + 0.5D, deckPos().getY() + 1.0D, deckPos().getZ() + 0.5D);
            advance(2);
            second = addPlayer(SECOND, "vs56_completed_phase_late_join");
            second.setPos(deckPos().getX() + 0.5D, deckPos().getY() + 1.0D, deckPos().getZ() + 0.5D);
            advance(2);
            check.expect(data.p1RequirementCache() == 15 && data.p2RequirementCache() == 23
                            && countEntities(ShipArmorLetterEntity.class) == 8,
                    "完了済みP1後の途中参加ではphaseを巻き戻さず残り装甲比へだけ人数係数を効かせる armor="
                            + countEntities(ShipArmorLetterEntity.class));
            removePlayer(second);
            removePlayer(first);
            resetEncounter();
            cleanupEncounterEntities();
            resetChapterRecords();
        }

        private void verifyLockedGate() {
            resetChapterRecords();
            resetEncounter();
            cleanupEncounterEntities();
            ServerPlayer player = addPlayer(PLAYER, "vs56_locked");
            player.setPos(deckPos().getX() + 0.5D, deckPos().getY() + 1.0D, deckPos().getZ() + 0.5D);
            advance(8);
            UnreadShipEncounterData data = UnreadShipEncounterService.data(server);
            check.expect(data.state() == UnreadShipEncounterData.EncounterState.IDLE
                            && findCore() == null
                            && countEntities(LetterProjectileEntity.class) == 0,
                    "Chapter 1未綴じではbossが起動せずcoreも出ない");
            check.expect(UnreadShipEncounterService.isPickupSuppressed(player, deckPos()),
                    "locked中でもboss arena内の探索拾得は発火しない");
            SealedLetterEntity natural = new SealedLetterEntity(com.understory.foreign.UnderstoryEntities.SEALED_LETTER.get(), level);
            natural.configureMobShared("vs56_natural_intruder");
            natural.setPos(deckPos().getX() + 0.5D, deckPos().getY() + 1.0D, deckPos().getZ() + 0.5D);
            level.addFreshEntity(natural);
            check.expect(UnreadShipEncounterService.shouldSuppressNaturalLetter(natural)
                            && !com.understory.letter.LetterOpeningService.tryStart(player, natural),
                    "arena内へ迷い込んだ自然mob_shared手紙はboss/霧経済へ混ぜず開封を抑止する");
            natural.discard();
            player.setPos(outsidePos().getX() + 0.5D, outsidePos().getY(), outsidePos().getZ() + 0.5D);
            removePlayer(player);
        }

        private void verifyCombatFlow() {
            bindChapter(CH01);
            loadArenaChunks();
            resetEncounter();
            cleanupEncounterEntities();
            snapshotBossBlocks();
            ServerPlayer player = addPlayer(PLAYER, "vs56_player");
            player.getInventory().clearContent();
            player.setPos(deckPos().getX() + 0.5D, deckPos().getY() + 1.0D, deckPos().getZ() + 0.5D);
            VerificationWorld.clearInvulnerability(player);

            advance(2);
            UnreadShipEncounterData data = UnreadShipEncounterService.data(server);
            check.expect(data.state() == UnreadShipEncounterData.EncounterState.ENGAGED
                            && data.participants().contains(PLAYER)
                            && data.maxParticipants() == 1
                            && findCore() != null,
                    "unlock後のarena進入でbossがENGAGEDへ起動し参加者とcoreを作る");
            check.expect(cargoBlockadeCount() > 0,
                    "P3前は物理的なsealed_mail_cargoが貨物室入口を塞ぐ count=" + cargoBlockadeCount());
            // MUS-04：開幕一拍——IDLE→ENGAGED帆telegraph開始の1回だけ鳴る（docs/80 §11）
            check.expect(soundCount(player, "event.wave.cue_open") == 1,
                    "開戦遷移でwave cue_openが1回だけ鳴る count=" + soundCount(player, "event.wave.cue_open"));
            check.expect(soundCount(player, "event.wave.cue_pose") == 0
                            && soundCount(player, "event.wave.cue_bridge") == 0,
                    "開戦時点ではcue_pose/cue_bridgeは鳴らない");
            var sealedState = com.understory.block.UnderstoryBlocks.SEALED_MAIL_CARGO.get().defaultBlockState();
            check.expect(sealedState.getBlock().getExplosionResistance() >= 3600000.0F
                            && sealedState.getPistonPushReaction() == net.minecraft.world.level.material.PushReaction.BLOCK,
                    "貨物封鎖は爆発とpistonでも外れない物理blockである");
            int walkableLandings = 0;
            for (ReefLayoutDefinitions.LayoutAnchor anchor : layout().anchors()) {
                if (!anchor.name().startsWith("ship_wave_landing_")) {
                    continue;
                }
                BlockPos pos = pos(anchor.position());
                if (level.getBlockState(pos).isAir() && level.getBlockState(pos.above()).isAir()
                        && level.getBlockState(pos.below()).isSolid()) {
                    walkableLandings++;
                }
            }
            check.expect(walkableLandings == 10,
                    "10箇所のwave landing anchorがすべて歩行可能な甲板位置になる walkable=" + walkableLandings);
            ReefLayoutDefinitions.LayoutRegion blockadeRegion = cargoRegion("boss_cargo_blockade");
            if (blockadeRegion != null) {
                BlockPos pos = pos(blockadeRegion.origin());
                BlockEvent.BreakEvent breakEvent = new BlockEvent.BreakEvent(level, pos, level.getBlockState(pos), player);
                UnreadShipEncounterService.onBlockBreak(breakEvent);
                check.expect(breakEvent.isCanceled(),
                        "survival破壊ではP3前の貨物封鎖を壊せない");
                var before = level.getBlockState(pos);
                level.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
                advance(3);
                check.expect(level.getBlockState(pos).is(Blocks.STONE),
                        "reconcileはplayer後置きblockを貨物封鎖で上書きしない");
                BlockEvent.BreakEvent stoneBreakEvent = new BlockEvent.BreakEvent(level, pos, level.getBlockState(pos), player);
                UnreadShipEncounterService.onBlockBreak(stoneBreakEvent);
                check.expect(!stoneBreakEvent.isCanceled(),
                        "貨物封鎖の破壊抑止はsealed_mail_cargoだけへ効きplayer後置きblockを回収できる");
                level.setBlock(pos, before, 3);
                advance(1);
            }
            List<ShipArmorLetterEntity> armorVisuals = level.getEntitiesOfClass(ShipArmorLetterEntity.class, ARENA_SEARCH);
            long embeddedArmor = armorVisuals.stream()
                    .filter(entity -> level.getBlockState(entity.blockPosition()).isSolid())
                    .count();
            check.expect(armorVisuals.size() == 12 && embeddedArmor == 0,
                    "装甲未剥落中は12枚の手紙装甲が船体の外側へ見え、船体内部へ埋まらない count="
                            + armorVisuals.size() + " embedded=" + embeddedArmor);

            int waves = 0;
            for (int i = 0; i < 45 && data.state() != UnreadShipEncounterData.EncounterState.P1; i++) {
                advance(1);
                if (data.waveIndex() > waves) {
                    waves = data.waveIndex();
                }
            }
            int projectileCount = countEntities(LetterProjectileEntity.class);
            check.expect(data.state() == UnreadShipEncounterData.EncounterState.P1
                            && data.waveIndex() == 1
                            && projectileCount >= 3 && projectileCount <= 4,
                    "初waveがsolo 3〜4通のletter stormとして射出される projectiles=" + projectileCount);
            check.expect((data.p1RequirementCache() + data.p2RequirementCache()) == 25 && data.p1RequirementCache() == 10 && data.p2RequirementCache() == 15,
                    "起動時のrequirement cacheがsolo正典値へ再導出される req="
                            + (data.p1RequirementCache() + data.p2RequirementCache()) + "/" + data.p1RequirementCache() + "/" + data.p2RequirementCache());

            LetterProjectileEntity hitTest = level.getEntitiesOfClass(LetterProjectileEntity.class, ARENA_SEARCH).stream()
                    .findFirst().orElse(null);
            if (hitTest != null) {
                player.setPos(hitTest.target().x, hitTest.target().y, hitTest.target().z);
                VerificationWorld.clearInvulnerability(player);
                float beforeHealth = player.getHealth();
                for (int i = 0; i < 50 && !hitTest.isRemoved(); i++) {
                    hitTest.tick();
                }
                float lost = beforeHealth - player.getHealth();
                check.expect(hitTest.isRemoved() && lost >= 2.9F && lost <= 4.1F,
                        "飛来中のletter projectileは命中時3〜4HPで消え、空中へ敵性資源を残さない hp="
                                + beforeHealth + "->" + player.getHealth());
                player.setHealth(player.getMaxHealth());
            }
            player.setPos(deckPos().getX() + 0.5D, deckPos().getY() + 1.0D, deckPos().getZ() + 0.5D);
            tickProjectiles(90);
            int supplyCount = data.supplyLetters().size();
            check.expect(supplyCount == projectileCount && countEntities(SealedLetterEntity.class) == supplyCount,
                    "着弾したletter stormはboss_supply ledgerと静止手紙へ一致して変わる supply=" + supplyCount);
            boolean supplyInArena = data.supplyLetters().values().stream()
                    .allMatch(letter -> UnreadShipEncounterService.insideBossArena(new BlockPos(letter.x(), letter.y(), letter.z())));
            check.expect(supplyInArena, "boss供給手紙の着弾点はすべてboss arena内へ収まる");

            advance(30);
            List<com.understory.letter.UnreadCharacterEntity> swarm = level.getEntitiesOfClass(
                    com.understory.letter.UnreadCharacterEntity.class, ARENA_SEARCH,
                    entity -> !entity.isRemoved() && entity.bossOwnedForC205());
            check.expect(swarm.size() >= 4 && swarm.size() <= 6
                            && swarm.stream().allMatch(entity -> "ship_arena_boss".equals(entity.zoneId())),
                    "奇数waveの30tick予告後にboss文字群れが1群4〜6体だけ出る count=" + swarm.size());
            if (!swarm.isEmpty()) {
                com.understory.letter.UnreadCharacterEntity character = swarm.get(0);
                player.setPos(character.getX(), character.getY(), character.getZ());
                VerificationWorld.clearInvulnerability(player);
                float beforeHealth = player.getHealth();
                for (int i = 0; i < 35 && player.getHealth() == beforeHealth; i++) {
                    character.tick();
                }
                check.expect(player.getHealth() <= beforeHealth - 1.9F,
                        "boss文字群れの接触2HPが飛行中に実測できる hp=" + beforeHealth + "->" + player.getHealth());
                player.setHealth(player.getMaxHealth());
            }

            SealedLetterEntity first = bossSupplyLetters().stream().min(Comparator.comparing(Entity::getUUID)).orElse(null);
            check.expect(first != null && first.isBossSupply() && first.bossWaveIndex() == 1,
                    "静止したboss供給手紙がboss_supply modeとwave番号を持つ");
            if (first == null) {
                throw new IllegalStateException("boss supply missing");
            }
            boolean interruptionStarted = LetterOpeningService.tryStart(player, first);
            player.setPos(first.getX() + 2.0D, first.getY(), first.getZ());
            LetterOpeningService.onPlayerTick(new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(player));
            check.expect(interruptionStarted
                            && !LetterOpeningService.hasSessionForVerification(player, first.getUUID())
                            && !first.opened(),
                    "boss供給手紙の30tick開封は移動中断では完了しない");
            player.setPos(first.getX(), first.getY(), first.getZ());

            ServerPlayer second = addPlayer(SECOND, "vs56_second");
            second.setPos(first.getX(), first.getY(), first.getZ());
            player.setPos(first.getX(), first.getY(), first.getZ());
            boolean firstStarted = LetterOpeningService.tryStart(player, first);
            boolean sameTargetRejected = !LetterOpeningService.tryStart(second, first);
            SealedLetterEntity other = bossSupplyLetters().stream().filter(letter -> !letter.getUUID().equals(first.getUUID())).findFirst().orElse(null);
            boolean otherAccepted = other != null && LetterOpeningService.tryStart(second, other);
            check.expect(firstStarted && sameTargetRejected && otherAccepted,
                    "1通は同時に1人だけが開け、別の静止手紙は並列開封できる");
            second.setPos(outsidePos().getX() + 0.5D, outsidePos().getY(), outsidePos().getZ() + 0.5D);
            LetterOpeningService.onPlayerTick(new net.neoforged.neoforge.event.tick.PlayerTickEvent.Post(second));
            removePlayer(second);

            float fogBefore = fogClearedCount();
            player.setPos(first.getX(), first.getY(), first.getZ());
            LetterOpeningService.completeForVerification(player, first);
            check.expect(data.p1Progress() == 1
                            && countItem(player, UnderstoryItems.DELIVERED_LETTER.get().asItem()) == 0
                            && countItem(player, UnderstoryItems.UNANSWERED_LETTER.get().asItem()) == 0
                            && countItem(player, UnderstoryItems.PAPER_PIECE.get().asItem()) == 0
                            && fogClearedCount() == fogBefore,
                    "boss供給手紙は装甲進行だけを進め通常報酬・mob素材・霧clearへ混ざらない");
            check.expect(!bossSupplyLetters().contains(first) || first.isRemoved(),
                    "開封済みboss供給手紙はwave ledgerから除去される");

            player.setHealth(0.0F);
            UnreadShipEncounterService.onLivingDeath(new LivingDeathEvent(player, player.damageSources().generic()));
            player.setHealth(player.getMaxHealth());
            check.expect(data.p1Progress() == 0 && "p1".equals(data.lastRewindPhase()),
                    "参加者死亡で現在P1の未完了進行だけが巻き戻り、巻き戻しphaseを保存する");

            for (int i = 0; i < 9; i++) {
                data.incrementProgress(UnreadShipEncounterData.EncounterState.P1);
            }
            SealedLetterEntity p1Last = bossSupplyLetters().stream().findFirst().orElse(null);
            if (p1Last != null) {
                player.setPos(p1Last.getX(), p1Last.getY(), p1Last.getZ());
                LetterOpeningService.completeForVerification(player, p1Last);
            }
            advance(2);
            check.expect(data.state() == UnreadShipEncounterData.EncounterState.P2 && data.p1Progress() == 10,
                    "P1で10通を読むとP2へ遷移し完了済みP1進行は保持される");
            check.expect(countEntities(ShipArmorLetterEntity.class) == 8,
                    "装甲表示が残り進行比で12枚から8枚へ減る count=" + countEntities(ShipArmorLetterEntity.class));

            verifyIntermission(player, data);

            data.waveTicksRemaining(1);
            advance(2);
            int p2Projectiles = countEntities(LetterProjectileEntity.class);
            check.expect(p2Projectiles >= 3 && p2Projectiles <= 4 && data.waveIndex() == 3,
                    "P2 waveもbackpressure内で同じ供給量へ再構成される projectiles=" + p2Projectiles
                            + " wave=" + data.waveIndex());
            advance(100);
            int wave3Swarm = (int) level.getEntitiesOfClass(
                    com.understory.letter.UnreadCharacterEntity.class, ARENA_SEARCH,
                    entity -> !entity.isRemoved() && entity.bossOwnedForC205() && "boss_wave_3".equals(entity.groupId()))
                    .size();
            boolean wave1SwarmRemains = level.getEntitiesOfClass(
                    com.understory.letter.UnreadCharacterEntity.class, ARENA_SEARCH,
                    entity -> !entity.isRemoved() && entity.bossOwnedForC205() && "boss_wave_1".equals(entity.groupId()))
                    .size() > 0;
            check.expect(wave1SwarmRemains && wave3Swarm == 0,
                    "前の群れが残る間は奇数waveでも文字群れを重ねない wave1=" + wave1SwarmRemains + " wave3=" + wave3Swarm);
            MailbagProjectileEntity mailbag = findMailbag();
            check.expect(mailbag != null && data.pendingMailbagTicks() == -1,
                    "P2 letter waveの5秒後にmailbag telegraphが1件だけ出る");
            check.expect(soundCount(player, "event.wave.cue_pose") >= 1,
                    "郵袋投擲telegraphの開始でwave cue_poseが鳴る（見得——応答要求の増幅） count="
                            + soundCount(player, "event.wave.cue_pose"));
            if (mailbag != null) {
                player.setPos(mailbag.getX(), mailbag.getY(), mailbag.getZ());
                VerificationWorld.clearInvulnerability(player);
                float beforeHealth = player.getHealth();
                for (int i = 0; i < 55 && !mailbag.isRemoved(); i++) {
                    mailbag.tick();
                }
                check.expect(mailbag.isRemoved() && player.getHealth() < beforeHealth && player.getHealth() >= beforeHealth - 8.0F,
                        "mailbag着弾で中心へ最大8HPまでのダメージと knockback が入りmarkerは消える hp="
                                + beforeHealth + "->" + player.getHealth());
                player.setHealth(player.getMaxHealth());
            }

            MailbagProjectileEntity edgeMailbag = new MailbagProjectileEntity(
                    com.understory.foreign.UnderstoryEntities.MAILBAG_PROJECTILE.get(), level);
            edgeMailbag.configure(data.waveIndex());
            edgeMailbag.moveTo(deckPos().getX() + 0.5D, deckPos().getY() + 1.05D, deckPos().getZ() + 0.5D, 0.0F, 0.0F);
            level.addFreshEntity(edgeMailbag);
            player.setPos(edgeMailbag.getX() + MailbagProjectileEntity.RADIUS, edgeMailbag.getY(), edgeMailbag.getZ());
            VerificationWorld.clearInvulnerability(player);
            float edgeBefore = player.getHealth();
            for (int i = 0; i < 55 && !edgeMailbag.isRemoved(); i++) {
                edgeMailbag.tick();
            }
            float edgeLoss = edgeBefore - player.getHealth();
            check.expect(edgeMailbag.isRemoved() && edgeLoss >= 5.8F && edgeLoss <= 6.2F,
                    "mailbag半径端では6HP帯へ距離減衰する hp=" + edgeBefore + "->" + player.getHealth());
            player.setHealth(player.getMaxHealth());
            player.setPos(deckPos().getX() + 0.5D, deckPos().getY() + 1.0D, deckPos().getZ() + 0.5D);

            for (int i = 0; i < 14; i++) {
                data.incrementProgress(UnreadShipEncounterData.EncounterState.P2);
            }
            SealedLetterEntity p2Last = bossSupplyLetters().stream().findFirst().orElse(null);
            if (p2Last == null) {
                tickProjectiles(90);
                p2Last = bossSupplyLetters().stream().findFirst().orElse(null);
            }
            if (p2Last != null) {
                player.setPos(p2Last.getX(), p2Last.getY(), p2Last.getZ());
                LetterOpeningService.completeForVerification(player, p2Last);
            }
            advance(2);
            check.expect(data.state() == UnreadShipEncounterData.EncounterState.P3_OPEN
                            && data.p3LetterState() == UnreadShipEncounterData.P3LetterState.IN_CARGO
                            && findSenderless() != null
                            && cargoBlockadeCount() == 0
                            && countEntities(LetterProjectileEntity.class) == 0,
                    "P2完了で貨物室が物理的に開きF11が出現し、残りのwave投射物は光って消える");
            check.expect(soundCount(player, "event.wave.cue_bridge") == 1,
                    "P2→P3_OPENの貨物室開放でwave cue_bridgeが1回鳴る（幕間のツナギ） count="
                            + soundCount(player, "event.wave.cue_bridge"));
            advance(41);
            check.expect(data.state() == UnreadShipEncounterData.EncounterState.DELIVERABLE,
                    "P3_OPENは40tickの開場演出後にDELIVERABLEへ進む");

            SenderlessLetterEntity f11 = findSenderless();
            if (f11 == null) {
                throw new IllegalStateException("senderless missing");
            }
            player.setPos(f11.getX(), f11.getY(), f11.getZ());
            boolean firstRead = UnreadShipEncounterService.interactSenderlessLetter(player, f11);
            boolean lore = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).acquiredLoreIds().contains("understory:chapter02_f11");
            check.expect(firstRead && lore && data.p3LetterState() == UnreadShipEncounterData.P3LetterState.IN_CARGO,
                    "F11初回interactionは開封せず既存book画面でTX-02-F11を読ませる");
            // MUS-05：itemを介さない明示open経路——差出人のない手紙はletter形式のreading contextを送る（docs/80 §12.2）
            check.expect(readingContextCount(player, "reading_shokan") == 1,
                    "F11開封でletter形式のreading contextが1件送られる");
            check.expect(readingContextCount(player, "reading_gikyoku") == 0 && readingContextCount(player, "reading_ehon") == 0,
                    "F11では他形式のreading contextが送られない");
            boolean pickup = UnreadShipEncounterService.interactSenderlessLetter(player, f11);
            check.expect(pickup && data.p3LetterState() == UnreadShipEncounterData.P3LetterState.CARRIED
                            && f11.isRemoved()
                            && countItem(player, UnderstoryItems.SENDERLESS_LETTER.get().asItem()) == 0,
                    "読後のinteractionでF11が通常inventoryへ入らないvirtual carriageへ移る");
            player.setPos(outsidePos().getX() + 0.5D, outsidePos().getY(), outsidePos().getZ() + 0.5D);
            advance(3);
            SenderlessLetterEntity returned = findSenderless();
            check.expect(data.p3LetterState() == UnreadShipEncounterData.P3LetterState.IN_CARGO
                            && returned != null
                            && countItem(player, UnderstoryItems.SENDERLESS_LETTER.get().asItem()) == 0,
                    "carrierがarena外へ出るとF11は貨物室の所定位置へ戻りarena外持出しを構造的に防ぐ");
            player.setPos(deckPos().getX() + 0.5D, deckPos().getY() + 1.0D, deckPos().getZ() + 0.5D);
            if (returned != null) {
                UnreadShipEncounterService.interactSenderlessLetter(player, returned);
            }
            check.expect(data.p3LetterState() == UnreadShipEncounterData.P3LetterState.CARRIED,
                    "戻ったF11は読済み状態を保ち同じ参加者へ1操作でvirtual carriageへ担げる");

            player.setHealth(0.0F);
            UnreadShipEncounterService.onLivingDeath(new LivingDeathEvent(player, player.damageSources().generic()));
            player.setHealth(player.getMaxHealth());
            SenderlessLetterEntity afterDeath = findSenderless();
            check.expect(data.p3LetterState() == UnreadShipEncounterData.P3LetterState.IN_CARGO
                            && afterDeath != null
                            && countItem(player, UnderstoryItems.SENDERLESS_LETTER.get().asItem()) == 0,
                    "carrier死亡でF11はdeath dropせず貨物室の1個だけへ戻る");
            if (afterDeath != null) {
                player.setPos(afterDeath.getX(), afterDeath.getY(), afterDeath.getZ());
                UnreadShipEncounterService.interactSenderlessLetter(player, afterDeath);
            }
            check.expect(data.p3LetterState() == UnreadShipEncounterData.P3LetterState.CARRIED,
                    "死亡返却後もF11の読済み状態を失わず担げる");
            UnreadShipEncounterService.onPlayerLoggedOut(new net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent(player));
            SenderlessLetterEntity afterLogout = findSenderless();
            check.expect(data.p3LetterState() == UnreadShipEncounterData.P3LetterState.IN_CARGO
                            && afterLogout != null
                            && countItem(player, UnderstoryItems.SENDERLESS_LETTER.get().asItem()) == 0,
                    "carrier logoutでF11は複製せず貨物室へ戻る");
            if (afterLogout != null) {
                player.setPos(afterLogout.getX(), afterLogout.getY(), afterLogout.getZ());
                UnreadShipEncounterService.interactSenderlessLetter(player, afterLogout);
            }
            check.expect(data.p3LetterState() == UnreadShipEncounterData.P3LetterState.CARRIED,
                    "logout返却後も参加者が読み直しなしでF11を担ぎ直せる");

            data.addParticipant(SECOND);
            UnreadShipCoreEntity core = findCore();
            if (core == null) {
                throw new IllegalStateException("core missing");
            }
            int beforeReward = countItem(player, UnderstoryItems.DELIVERED_LETTER.get().asItem());
            boolean delivered = UnreadShipEncounterService.interactCore(player, core);
            advance(2);
            int gained = countItem(player, UnderstoryItems.DELIVERED_LETTER.get().asItem()) - beforeReward;
            check.expect(delivered && data.state() == UnreadShipEncounterData.EncounterState.COMPLETED
                            && data.p3LetterState() == UnreadShipEncounterData.P3LetterState.DELIVERED
                            && gained == 2
                            && data.isRewarded(PLAYER)
                            && countEntities(ShipArmorLetterEntity.class) == 0,
                    "F11をcoreへ届けるとCOMPLETEDになり参加者1人へdelivered_letter2通だけ報酬が入る gained=" + gained);
            check.expect(UnreadShipEncounterService.data(server).state() == UnreadShipEncounterData.EncounterState.COMPLETED,
                    "完了状態がshared encounter dataへ保存される");
            check.expect(data.pendingRewards().contains(SECOND) && !data.isRewarded(SECOND),
                    "offline participantはdropせずpending rewardへ入る");
            ServerPlayer rewardedSecond = addPlayer(SECOND, "vs56_rewarded_second");
            fillInventory(rewardedSecond);
            advance(2);
            check.expect(countItem(rewardedSecond, UnderstoryItems.DELIVERED_LETTER.get().asItem()) == 0
                            && data.pendingRewards().contains(SECOND),
                    "inventory fullでは報酬をdropせずpending rewardへ残す");
            rewardedSecond.getInventory().clearContent();
            advance(2);
            int secondReward = countItem(rewardedSecond, UnderstoryItems.DELIVERED_LETTER.get().asItem());
            advance(2);
            check.expect(secondReward == 2
                            && countItem(rewardedSecond, UnderstoryItems.DELIVERED_LETTER.get().asItem()) == 2
                            && !data.pendingRewards().contains(SECOND)
                            && countItem(player, UnderstoryItems.DELIVERED_LETTER.get().asItem()) == 2,
                    "offline participantの再参加で2通だけ補填し報酬を二重配布しない count=" + secondReward);
            removePlayer(rewardedSecond);
        }

        private void verifyIntermission(ServerPlayer player, UnreadShipEncounterData data) {
            player.setPos(outsidePos().getX() + 0.5D, outsidePos().getY(), outsidePos().getZ() + 0.5D);
            data.waveTicksRemaining(1);
            advance(2);
            int projectilesBeforeLeave = countEntities(LetterProjectileEntity.class);
            int supplyBeforeLeave = data.supplyLetters().size();
            for (int i = 0; i < 98; i++) {
                advance(1);
            }
            boolean stillActiveBefore100 = data.state().combatActive();
            advance(1);
            check.expect(projectilesBeforeLeave > 0 && stillActiveBefore100
                            && data.state() == UnreadShipEncounterData.EncounterState.INTERMISSION
                            && data.pausedState() == UnreadShipEncounterData.EncounterState.P2
                            && data.intermissionStartedGameTime() > 0L
                            && countEntities(LetterProjectileEntity.class) == 0
                            && data.supplyLetters().size() >= supplyBeforeLeave + projectilesBeforeLeave,
                    "全員離脱100tickでintermissionへ入り飛来手紙を安全な甲板供給へ収束してP2再開状態を保持する before100="
                            + stillActiveBefore100 + " supply=" + supplyBeforeLeave + "->" + data.supplyLetters().size());
            int cueOpenBeforeRejoin = soundCount(player, "event.wave.cue_open");
            player.setPos(deckPos().getX() + 0.5D, deckPos().getY() + 1.0D, deckPos().getZ() + 0.5D);
            advance(2);
            check.expect(data.state() == UnreadShipEncounterData.EncounterState.P2,
                    "再入場で同じP2状態からintermissionを再開する");
            check.expect(soundCount(player, "event.wave.cue_open") == cueOpenBeforeRejoin,
                    "死亡・離脱の機械的intermissionからの復帰ではcue_openが鳴り直らない（巻き戻しは幕ではない） before="
                            + cueOpenBeforeRejoin + " after=" + soundCount(player, "event.wave.cue_open"));
            int consumed = 0;
            while (data.supplyLetters().size() > 3 && consumed < 6) {
                SealedLetterEntity supply = bossSupplyLetters().stream().findFirst().orElse(null);
                if (supply == null) {
                    break;
                }
                player.setPos(supply.getX(), supply.getY(), supply.getZ());
                LetterOpeningService.completeForVerification(player, supply);
                consumed++;
            }
            check.expect(data.supplyLetters().size() <= 3,
                    "intermissionで増えた供給を読めばbackpressure閾値未満へ戻せる supply=" + data.supplyLetters().size());
        }

        private void clearCargoBlockadeBlocks() {
            ReefLayoutDefinitions.LayoutRegion region = cargoRegion("boss_cargo_blockade");
            if (region == null) {
                return;
            }
            BlockPos min = pos(region.origin());
            for (BlockPos pos : BlockPos.betweenClosed(min, min.offset(region.size().x() - 1, region.size().y() - 1, region.size().z() - 1))) {
                if (level.getBlockState(pos).is(com.understory.block.UnderstoryBlocks.SEALED_MAIL_CARGO.get())) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }

        private BlockPos cargoRoomInsidePos() {
            ReefLayoutDefinitions.LayoutRegion region = cargoRegion("boss_cargo_room");
            if (region == null) {
                return cargoPos();
            }
            return pos(region.origin()).offset(Math.max(1, region.size().x() / 2), 0, Math.max(1, region.size().z() / 2));
        }

        private void writeRestartFixture() {
            resetChapterRecords();
            bindChapter(CH01);
            resetEncounter();
            cleanupEncounterEntities();
            preloadRestartChunks();
            materializeBossShip();
            UnreadShipEncounterData data = UnreadShipEncounterService.data(server);
            data.addParticipant(PLAYER);
            data.state(UnreadShipEncounterData.EncounterState.P2);
            for (int i = 0; i < 10; i++) { data.incrementProgress(UnreadShipEncounterData.EncounterState.P1); }
            for (int i = 0; i < 7; i++) { data.incrementProgress(UnreadShipEncounterData.EncounterState.P2); }
            for (int i = 0; i < 3; i++) { data.incrementWaveIndex(); }
            data.waveTicksRemaining(260);
            data.requirementCache(10, 15);
            BlockPos pos = deckPos().offset(3, 1, 2);
            SealedLetterEntity letter = new SealedLetterEntity(com.understory.foreign.UnderstoryEntities.SEALED_LETTER.get(), level);
            letter.configureBossSupply(3);
            letter.setPos(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);
            level.addFreshEntity(letter);
            data.addSupplyLetter(new UnreadShipEncounterData.SupplyLetter(letter.getUUID(), pos.getX(), pos.getY(), pos.getZ(), 3));
            advance(2);
            check.expect(findCore() != null && data.pendingMailbagTicks() == -1 && data.pendingSwarmTicks() == -1,
                    "restart fixtureがcore再構成済みのP2途中状態を書く");
        }

        private void verifyRestartPersistence() {
            UnreadShipEncounterData data = UnreadShipEncounterService.data(server);
            check.expect(ChapterProgressData.get(server).chapter(CH01).isBound()
                            && data.state() == UnreadShipEncounterData.EncounterState.P2
                            && data.participants().contains(PLAYER)
                            && data.p1Progress() == 10
                            && data.p2Progress() == 7
                            && data.waveIndex() == 3
                            && data.waveTicksRemaining() > 0
                            && data.pendingMailbagTicks() == -1
                            && data.pendingSwarmTicks() == -1,
                    "再起動後もphase・参加者・phase別装甲・wave index/timingが残り未発射攻撃だけは持ち越さない state="
                            + data.state() + " progress=" + data.p1Progress() + "/" + data.p2Progress()
                            + " wave=" + data.waveIndex() + "/" + data.waveTicksRemaining());
            check.expect((data.p1RequirementCache() + data.p2RequirementCache()) == 25 && data.p1RequirementCache() == 10 && data.p2RequirementCache() == 15,
                    "再起動後のrequirement cacheは保存値へ依存せずmaxParticipantsから再導出される");
            SealedLetterEntity persisted = bossSupplyLetters().stream().findFirst().orElse(null);
            check.expect(persisted != null && persisted.isBossSupply() && persisted.bossWaveIndex() == 3
                            && data.supplyLetters().values().stream().anyMatch(letter -> letter.uuid().equals(persisted.getUUID())),
                    "再起動後もboss_supply静止手紙がmodeとwave ledgerを保って残る loaded=" + entitiesLoadedDiagnostic(deckPos()));
            check.expect(findCore() != null && data.coreEntityUuid().isPresent(),
                    "再起動後もcoreがUUID台帳か位置再走査で再構成される");
            check.expect(countEntities(LetterProjectileEntity.class) == 0
                            && countEntities(MailbagProjectileEntity.class) == 0
                            && countEntities(ShipArmorLetterEntity.class) == 4
                            && cargoBlockadeCount() > 0,
                    "再起動時は飛行projectileとtelegraphを持ち越さずarmor表示4枚と貨物封鎖だけを二重化せず再構成する armor="
                            + countEntities(ShipArmorLetterEntity.class) + " cargo=" + cargoBlockadeCount());
            prepareCarriedF11RestartFixture(data);
            releaseRestartForcedChunks();
        }

        /** 第2再起動phaseの検証後、第3phaseでは到達可能なDELIVERABLE carrier状態だけを書く。 */
        private void prepareCarriedF11RestartFixture(UnreadShipEncounterData data) {
            for (SealedLetterEntity letter : bossSupplyLetters()) {
                letter.discard();
            }
            data.clearSupplyLetters();
            for (ShipArmorLetterEntity armor : level.getEntitiesOfClass(ShipArmorLetterEntity.class, ARENA_SEARCH)) {
                armor.discard();
            }
            while (data.p2Progress() < data.p2RequirementCache()) {
                data.incrementProgress(UnreadShipEncounterData.EncounterState.P2);
            }
            data.state(UnreadShipEncounterData.EncounterState.DELIVERABLE);
            data.p3LetterState(UnreadShipEncounterData.P3LetterState.CARRIED);
            data.f11Carrier(PLAYER);
            data.clearF11EntityUuid();
            // crash永続化の検証対象はstate保存であってlive変換ではない——検証終了からserver killまでの
            // 遅延中に「arena無人100tickでintermission化」のwatchdogが発火すると保存stateが巻き戻り、
            // 並行負荷でkill検出が遅れたときだけflakeになる（改善メモ2026-12-22/26）。fake playerは
            // player listへ載らずarena人口に数えられないため、watchdogの起点を未来へpinして遅延窓の
            // 変換を決定的に抑える。intermission化そのものの検証はcombat経路のcheckが担う
            data.emptySinceGameTime(level.getGameTime() + 100_000L);
            advance(2);
            check.expect(data.state() == UnreadShipEncounterData.EncounterState.DELIVERABLE
                            && data.p3LetterState() == UnreadShipEncounterData.P3LetterState.CARRIED
                            && data.f11Carrier().filter(PLAYER::equals).isPresent()
                            && findSenderless() == null
                            && cargoBlockadeCount() == 0,
                    "restart verifyが次phase用にF11 carrier保持中・貨物開放済みのDELIVERABLE stateを書く");
        }

        private void verifyRestartF11Persistence() {
            UnreadShipEncounterData data = UnreadShipEncounterService.data(server);
            int senderlessCount = countEntities(SenderlessLetterEntity.class);
            // flake診断用に条件を分割——並行負荷下で稀にfailする再現不能flakeの原因条件を特定するため（改善メモ2026-12-22）
            check.expect(data.state() == UnreadShipEncounterData.EncounterState.DELIVERABLE,
                    "crash相当の再起動直後はencounter stateがDELIVERABLEを保持する state=" + data.state());
            check.expect(data.participants().contains(PLAYER),
                    "crash相当の再起動直後はparticipantsを保持する");
            check.expect(data.p1Progress() == data.p1RequirementCache()
                            && data.p2Progress() == data.p2RequirementCache(),
                    "crash相当の再起動直後は進行度を保持する p1=" + data.p1Progress() + "/" + data.p1RequirementCache()
                            + " p2=" + data.p2Progress() + "/" + data.p2RequirementCache());
            check.expect(data.p3LetterState() == UnreadShipEncounterData.P3LetterState.CARRIED,
                    "crash相当の再起動直後はF11 carrier状態を保持する p3=" + data.p3LetterState());
            check.expect(data.f11Carrier().filter(PLAYER::equals).isPresent()
                            && data.f11EntityUuid().isEmpty(),
                    "crash相当の再起動直後はcarrier記録がplayerでworld entity参照を持たない carrier=" + data.f11Carrier());
            check.expect(senderlessCount == 0 && cargoBlockadeCount() == 0,
                    "crash相当の再起動直後はworld entityや貨物封鎖を二重化しない senderless="
                            + senderlessCount + " cargo=" + cargoBlockadeCount());
            advance(2);
            check.expect(data.p3LetterState() == UnreadShipEncounterData.P3LetterState.CARRIED
                            && countEntities(SenderlessLetterEntity.class) == 0,
                    "restart猶予中はoffline carrierのF11を早漏らしせず複製もしない");
            releaseRestartForcedChunks();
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

        private void bindChapter(String chapterId) {
            ChapterProgressData.ChapterRecord record = ChapterProgressData.get(server).chapter(chapterId);
            record.ending = "vs56_test";
            record.binderUuid = "00000000-0000-0000-0000-000000000556";
            record.binderName = "Vs56Probe";
            ChapterProgressData.get(server).markDirty();
        }

        private void resetEncounter() {
            UnreadShipEncounterData empty = UnreadShipEncounterData.create();
            CompoundTag tag = empty.save(new CompoundTag(), server.registryAccess());
            UnreadShipEncounterService.data(server).restoreFrom(tag, server.registryAccess());
        }

        private void snapshotBossBlocks() {
            ReefLayoutDefinitions.LayoutRegion blockade = cargoRegion("boss_cargo_blockade");
            if (blockade == null) {
                return;
            }
            BlockPos min = pos(blockade.origin());
            BlockPos max = min.offset(blockade.size().x() - 1, blockade.size().y() - 1, blockade.size().z() - 1);
            blockSnapshot.putAll(VerificationWorld.snapshotBox(level, min, max));
        }

        private void restoreState() {
            server.getWorldData().overworldData().setGameTime(gameTimeBefore);
            ChapterProgressData.get(server).restoreFrom(chapterBefore, server.registryAccess());
            UnreadShipEncounterService.data(server).restoreFrom(encounterBefore, server.registryAccess());
            cleanupEncounterEntities();
            VerificationWorld.restoreBlocks(level, blockSnapshot);
            for (ServerPlayer player : new ArrayList<>(players)) {
                removePlayer(player);
            }
        }

        private void cleanupEncounterEntities() {
            for (Class<? extends Entity> type : List.of(
                    UnreadShipCoreEntity.class,
                    LetterProjectileEntity.class,
                    MailbagProjectileEntity.class,
                    SenderlessLetterEntity.class,
                    ShipArmorLetterEntity.class)) {
                for (Entity entity : level.getEntitiesOfClass(type, ARENA_SEARCH)) {
                    entity.discard();
                }
            }
            for (SealedLetterEntity letter : level.getEntitiesOfClass(SealedLetterEntity.class, ARENA_SEARCH,
                    entity -> entity.isBossSupply())) {
                letter.discard();
            }
            for (com.understory.letter.UnreadCharacterEntity character : level.getEntitiesOfClass(
                    com.understory.letter.UnreadCharacterEntity.class, ARENA_SEARCH,
                    entity -> entity.bossOwnedForC205())) {
                character.discard();
            }
            // chapter02がplayableになると、boss完了fixtureへ結末前の救出身体が乗る。
            // VS-56はboss専用fixtureなので、snapshot復元時に船尾の灯台守だけを残さない。
            for (net.minecraft.world.entity.npc.Villager keeper : level.getEntitiesOfClass(
                    net.minecraft.world.entity.npc.Villager.class, ARENA_SEARCH,
                    entity -> com.understory.village.LighthouseKeeperService.ROLE.equals(
                            com.understory.village.VillageNpcService.roleOf(entity)))) {
                keeper.discard();
            }
        }

        private int soundCount(ServerPlayer player, String soundId) {
            VerificationPlayers.CapturingPackets packets = (VerificationPlayers.CapturingPackets) player.connection;
            return packets.soundPacketCount(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("understory", soundId));
        }

        private int readingContextCount(ServerPlayer player, String trackName) {
            if (!(player.connection instanceof VerificationPlayers.CapturingPackets packets)) {
                return -1;
            }
            int count = 0;
            for (com.understory.network.ReadingMusicContextPayload context : packets.readingContexts()) {
                if (context.trackId().getPath().equals(trackName)) {
                    count++;
                }
            }
            return count;
        }

        private ServerPlayer addPlayer(UUID uuid, String name) {
            ServerPlayer player = VerificationPlayers.realPlayer(level, uuid, name);
            players.add(player);
            level.addNewPlayer(player);
            registerInPlayerList(server, player);
            player.getInventory().clearContent();
            return player;
        }

        private void fillInventory(ServerPlayer player) {
            player.getInventory().clearContent();
            for (int i = 0; i < player.getInventory().items.size(); i++) {
                player.getInventory().items.set(i, new ItemStack(Blocks.STONE, 64));
            }
        }

        private void removePlayer(ServerPlayer player) {
            unregisterInPlayerList(server, player);
            level.removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
            players.remove(player);
            VerificationWorld.deleteTemporaryPlayerFiles(server, player);
        }

        private void registerInPlayerList(MinecraftServer server, ServerPlayer player) {
            try {
                java.lang.reflect.Field playersField = net.minecraft.server.players.PlayerList.class.getDeclaredField("players");
                playersField.setAccessible(true);
                java.lang.reflect.Field playersByUuidField = net.minecraft.server.players.PlayerList.class.getDeclaredField("playersByUUID");
                playersByUuidField.setAccessible(true);
                @SuppressWarnings("unchecked")
                List<ServerPlayer> registered = (List<ServerPlayer>) playersField.get(server.getPlayerList());
                @SuppressWarnings("unchecked")
                Map<UUID, ServerPlayer> byUuid = (Map<UUID, ServerPlayer>) playersByUuidField.get(server.getPlayerList());
                if (!registered.contains(player)) {
                    registered.add(player);
                }
                byUuid.putIfAbsent(player.getUUID(), player);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("VS56 playerlist fixture", e);
            }
        }

        private void unregisterInPlayerList(MinecraftServer server, ServerPlayer player) {
            try {
                java.lang.reflect.Field playersField = net.minecraft.server.players.PlayerList.class.getDeclaredField("players");
                playersField.setAccessible(true);
                java.lang.reflect.Field playersByUuidField = net.minecraft.server.players.PlayerList.class.getDeclaredField("playersByUUID");
                playersByUuidField.setAccessible(true);
                @SuppressWarnings("unchecked")
                List<ServerPlayer> registered = (List<ServerPlayer>) playersField.get(server.getPlayerList());
                @SuppressWarnings("unchecked")
                Map<UUID, ServerPlayer> byUuid = (Map<UUID, ServerPlayer>) playersByUuidField.get(server.getPlayerList());
                registered.remove(player);
                byUuid.remove(player.getUUID(), player);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("VS56 playerlist restore", e);
            }
        }

        private void advance(int ticks) {
            for (int i = 0; i < ticks; i++) {
                var overworldData = server.getWorldData().overworldData();
                overworldData.setGameTime(overworldData.getGameTime() + 1L);
                UnreadShipEncounterService.tickEncounter(server);
            }
        }

        private void tickProjectiles(int ticks) {
            for (int i = 0; i < ticks; i++) {
                List<LetterProjectileEntity> projectiles = level.getEntitiesOfClass(LetterProjectileEntity.class, ARENA_SEARCH);
                if (projectiles.isEmpty()) {
                    return;
                }
                for (LetterProjectileEntity projectile : projectiles) {
                    if (!projectile.isRemoved()) {
                        projectile.tick();
                    }
                }
            }
        }

        private List<SealedLetterEntity> bossSupplyLetters() {
            return level.getEntitiesOfClass(SealedLetterEntity.class, ARENA_SEARCH,
                    entity -> !entity.isRemoved() && entity.isBossSupply());
        }

        private UnreadShipCoreEntity findCore() {
            return level.getEntitiesOfClass(UnreadShipCoreEntity.class, ARENA_SEARCH,
                    entity -> !entity.isRemoved()).stream().findFirst().orElse(null);
        }

        private MailbagProjectileEntity findMailbag() {
            return level.getEntitiesOfClass(MailbagProjectileEntity.class, ARENA_SEARCH,
                    entity -> !entity.isRemoved()).stream().findFirst().orElse(null);
        }

        private SenderlessLetterEntity findSenderless() {
            return level.getEntitiesOfClass(SenderlessLetterEntity.class, ARENA_SEARCH,
                    entity -> !entity.isRemoved()).stream().findFirst().orElse(null);
        }

        private <T extends Entity> int countEntities(Class<T> type) {
            return level.getEntitiesOfClass(type, ARENA_SEARCH, entity -> !entity.isRemoved()).size();
        }

        private int cargoBlockadeCount() {
            ReefLayoutDefinitions.LayoutRegion region = cargoRegion("boss_cargo_blockade");
            if (region == null) {
                return 0;
            }
            int count = 0;
            BlockPos min = pos(region.origin());
            for (int x = 0; x < region.size().x(); x++) {
                for (int y = 0; y < region.size().y(); y++) {
                    for (int z = 0; z < region.size().z(); z++) {
                        if (level.getBlockState(min.offset(x, y, z)).is(UnderstoryBlocks.SEALED_MAIL_CARGO.get())) {
                            count++;
                        }
                    }
                }
            }
            return count;
        }

        private float fogClearedCount() {
            int count = 0;
            UnreadShipEncounterService.data(server); // serviceアクセスでSavedData初期化を揃える
            var fog = com.understory.letter.UnreadHarborFogService.data(server);
            for (int x = 20; x < 40; x++) {
                for (int z = -18; z < 0; z++) {
                    if (fog.isCleared(x, z)) {
                        count++;
                    }
                }
            }
            return count;
        }

        private int countItem(ServerPlayer player, Item item) {
            return player.getInventory().countItem(item);
        }

        private ReefLayoutDefinitions.ReefLayoutDefinition layout() {
            return UnderstoryContentManager.reefLayouts().get(ResourceLocation.parse(REEF));
        }

        private ReefLayoutDefinitions.LayoutRegion cargoRegion(String type) {
            ReefLayoutDefinitions.ReefLayoutDefinition layout = layout();
            if (layout == null) {
                return null;
            }
            for (ReefLayoutDefinitions.LayoutRegion region : layout.regions()) {
                if (type.equals(region.regionType())) {
                    return region;
                }
            }
            return null;
        }

        private BlockPos deckPos() {
            ReefLayoutDefinitions.LayoutAnchor anchor = layout().anchor("ship_deck_core");
            return pos(anchor.position());
        }

        private BlockPos cargoPos() {
            ReefLayoutDefinitions.LayoutAnchor anchor = layout().anchor("ship_cargo_room");
            return pos(anchor.position());
        }

        private BlockPos outsidePos() {
            return new BlockPos(480, 70, -200);
        }

        private BlockPos pos(ReefLayoutDefinitions.Position position) {
            return new BlockPos(position.x(), position.y(), position.z());
        }

        private void loadArenaChunks() {
            ReefLayoutDefinitions.ReefLayoutDefinition layout = layout();
            if (layout == null) {
                return;
            }
            for (ReefLayoutDefinitions.LayoutRegion region : layout.regions()) {
                if (!"boss_arena".equals(region.regionType())) {
                    continue;
                }
                int minX = region.origin().x() >> 4;
                int minZ = region.origin().z() >> 4;
                int maxX = (region.origin().x() + region.size().x() - 1) >> 4;
                int maxZ = (region.origin().z() + region.size().z() - 1) >> 4;
                for (int chunkX = minX; chunkX <= maxX; chunkX++) {
                    for (int chunkZ = minZ; chunkZ <= maxZ; chunkZ++) {
                        level.getChunk(chunkX, chunkZ);
                        level.entityManager.updateChunkStatus(new ChunkPos(chunkX, chunkZ), net.minecraft.server.level.FullChunkStatus.ENTITY_TICKING);
                    }
                }
            }
        }

        private void preloadRestartChunks() {
            preloadRestartChunk(deckPos());
            preloadRestartChunk(cargoPos());
        }

        private void preloadRestartChunk(BlockPos center) {
            int chunkX = center.getX() >> 4;
            int chunkZ = center.getZ() >> 4;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    ChunkPos chunkPos = new ChunkPos(chunkX + dx, chunkZ + dz);
                    long key = chunkPos.toLong();
                    if (!level.getForcedChunks().contains(key)) {
                        level.setChunkForced(chunkPos.x, chunkPos.z, true);
                        restartForcedChunks.add(key);
                    }
                    level.getChunk(chunkPos.x, chunkPos.z);
                    level.entityManager.updateChunkStatus(chunkPos, net.minecraft.server.level.FullChunkStatus.ENTITY_TICKING);
                }
            }
        }

        private void releaseRestartForcedChunks() {
            for (long chunkKey : restartForcedChunks) {
                level.setChunkForced(ChunkPos.getX(chunkKey), ChunkPos.getZ(chunkKey), false);
            }
            restartForcedChunks.clear();
        }

        private String entitiesLoadedDiagnostic(BlockPos center) {
            StringBuilder states = new StringBuilder();
            int chunkX = center.getX() >> 4;
            int chunkZ = center.getZ() >> 4;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (!states.isEmpty()) {
                        states.append('/');
                    }
                    ChunkPos pos = new ChunkPos(chunkX + dx, chunkZ + dz);
                    states.append(pos.x).append(',').append(pos.z).append('=').append(level.entityManager.areEntitiesLoaded(pos.toLong()));
                }
            }
            return states.toString();
        }
    }
}
