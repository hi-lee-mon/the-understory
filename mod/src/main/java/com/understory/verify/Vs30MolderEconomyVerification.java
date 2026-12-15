package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.attachment.PlayerMolderState;
import com.understory.block.UnderstoryBlocks;
import com.understory.encounter.EncounterStateMachine;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.molder.MolderEconomyData;
import com.understory.molder.MolderEconomyService;
import com.understory.molder.ResidentMolderService;
import com.understory.molder.ScrapSpiritService;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.trashbin.L1TrashBinBlockEntity;
import com.understory.trashbin.L1TrashBinService;
import com.understory.village.TwiceDiscardedData;
import com.understory.village.VillageNpcService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.monster.Silverfish;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** S2-02 自動検証——没腐度経済・住人敵対化・素材の精・特大物座行き。実行：-Dunderstory.vs30verify=true */
public final class Vs30MolderEconomyVerification {
    private static boolean tickStarted = false;
    private static boolean moonForestPrepared = false;
    private static final java.util.Map<Long, Boolean> MOON_FOREST_FORCED_BEFORE = new java.util.HashMap<>();
    private static final BlockPos TEST_BIN_POS = new BlockPos(6100, 200, 6100);

    private Vs30MolderEconomyVerification() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs30verify", "false")) || tickStarted) {
            return;
        }
        if (!moonForestPrepared && event.getServer().getTickCount() >= 20) {
            ServerLevel country = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
            if (country != null) {
                forceMoonForestChunks(country, true);
            }
            moonForestPrepared = true;
            return;
        }
        if (event.getServer().getTickCount() < 60) {
            return;
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    private static void runVerification(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("S2-02", VerificationChecker.Style.STATUS_THEN_LABEL_ERROR);
        ServerLevel overworld = server.overworld();
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        CompoundTag economyBefore = MolderEconomyData.get(server).save(new CompoundTag(), server.registryAccess());
        CompoundTag twiceBefore = TwiceDiscardedData.get(server).save(new CompoundTag(), server.registryAccess());
        CompoundTag placementsBefore = com.understory.salvage.ContentPlacementService.placementData(server)
                .save(new CompoundTag(), server.registryAccess());
        net.minecraft.world.level.block.state.BlockState binBefore = overworld.getBlockState(TEST_BIN_POS);
        UUID playerId = UUID.randomUUID();
        UUID observerId = UUID.randomUUID();
        ServerPlayer player = null;
        ServerPlayer observer = null;
        try {
            player = VerificationPlayers.realPlayer(country, playerId, "VS30A");
            observer = VerificationPlayers.realPlayer(country, observerId, "VS30B");
            country.addNewPlayer(player);
            country.addNewPlayer(observer);
            resetPersonal(player);
            resetPersonal(observer);

            verifyPersonalEconomy(check, player, observer);
            verifyPortableMoldering(check, player);
            verifyOversizedSeatRecord(check, overworld, player);
            verifyResidents(check, country, player, observer);
            verifyScrapSpirits(check, country, player, observer);

            CompoundTag saved = MolderEconomyData.get(server).save(new CompoundTag(), server.registryAccess());
            MolderEconomyData loaded = MolderEconomyData.load(saved, server.registryAccess());
            check.expect(loaded.creaturesOfKind("resident").stream().anyMatch(record -> record.phase == EncounterStateMachine.Phase.STILLED)
                            && loaded.creaturesOfKind("scrap_spirit").stream().anyMatch(record -> record.phase == EncounterStateMachine.Phase.STILLED),
                    "住人と素材の精の静まりは共有層SavedDataへ保存できる");
            check.expect(player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).molderDegree()
                            != observer.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).molderDegree()
                            && observer.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).molderDegree() == 0,
                    "個人没腐度は本人の個別層に留まり観測者へ混ざらない");
        } catch (Exception e) {
            check.fail++;
            TheUnderstory.LOGGER.error("[S2-02] 検証で例外: FAIL", e);
        } finally {
            try {
                if (player != null) {
                    player.discard();
                    VerificationWorld.deleteTemporaryPlayerFiles(server, player);
                }
                if (observer != null) {
                    observer.discard();
                    VerificationWorld.deleteTemporaryPlayerFiles(server, observer);
                }
                overworld.setBlock(TEST_BIN_POS, binBefore, 3);
                cleanupS202Remnants(country);
                restoreMoonForestChunks(country);
                MolderEconomyData.get(server).restoreFrom(economyBefore, server.registryAccess());
                TwiceDiscardedData.get(server).restoreFrom(twiceBefore, server.registryAccess());
                com.understory.salvage.ContentPlacementService.placementData(server)
                        .restoreFrom(placementsBefore, server.registryAccess());
            } catch (Exception e) {
                TheUnderstory.LOGGER.warn("[S2-02] 検証後の復元に失敗", e);
            }
            check.finish("vs30");
        }
    }

    private static void resetPersonal(ServerPlayer player) {
        player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), PlayerDiscards.EMPTY);
        player.setData(UnderstoryAttachments.PLAYER_MOLDER.get(), PlayerMolderState.EMPTY);
        player.getInventory().clearContent();
        player.containerMenu.setCarried(ItemStack.EMPTY);
        for (int slot = 0; slot < player.inventoryMenu.getCraftSlots().getContainerSize(); slot++) {
            player.inventoryMenu.getCraftSlots().setItem(slot, ItemStack.EMPTY);
        }
        player.setHealth(20.0F);
    }

    private static void verifyPersonalEconomy(VerificationChecker check, ServerPlayer player, ServerPlayer observer) {
        check.expect(MolderEconomyService.degree(player) == 0
                        && "澄明".equals(MolderEconomyService.stageName(0))
                        && MolderEconomyService.hpCoefficient(0) == 1.0D,
                "個人没腐度は0・澄明・係数1から始まる");
        MolderEconomyService.setDegree(player, 2);
        MolderEconomyService.setDegree(player, 3);
        List<ClientboundSystemChatPacket> overlays = packets(player).overlaySystemChats();
        check.expect(MolderEconomyService.degree(player) == 3
                        && overlays.stream().anyMatch(packet -> packet.content().getString().contains("淀み"))
                        && packets(player).lastParticlePacket() != null,
                "閾値3で数値でない段階名のアクションバーと粒子が本人へ出る");
        check.expect(MolderEconomyService.hpCoefficient(3) == 1.10D
                        && MolderEconomyService.damageCoefficient(3) == 1.05D
                        && MolderEconomyService.hpCoefficient(8) == 1.25D
                        && MolderEconomyService.damageCoefficient(8) == 1.15D,
                "段階別の実効HP/ダメージ係数が正典値へ一致する");

        int beforeDeath = MolderEconomyService.degree(player);
        NeoForge.EVENT_BUS.post(new LivingDeathEvent(player, player.damageSources().generic()));
        check.expect(MolderEconomyService.degree(player) == beforeDeath + 1,
                "国での死亡イベントは個人没腐度を+1する");

        long now = System.currentTimeMillis();
        player.setData(UnderstoryAttachments.PLAYER_MOLDER.get(),
                MolderEconomyService.meta(player).withAbsenceClock(true, now - 7L * 86_400_000L - 1000L, 0));
        int degreeBeforeAbsence = MolderEconomyService.degree(player);
        check.expect(MolderEconomyService.evaluateAbsence(player, now) == 1
                        && MolderEconomyService.degree(player) == degreeBeforeAbsence + 1,
                "7日放置で放置由来の没腐度が+1される");
        PlayerMolderState absenceMeta = MolderEconomyService.meta(player);
        player.setData(UnderstoryAttachments.PLAYER_MOLDER.get(), absenceMeta.withAbsenceClock(
                true, now - 12L * 86_400_000L - 1000L, absenceMeta.absenceAdded()));
        MolderEconomyService.evaluateAbsence(player, now);
        check.expect(MolderEconomyService.meta(player).absenceAdded() == 2,
                "同じ放置の継続では次の閾値12日で2回目へ進む");

        MolderEconomyService.setDegree(player, 6);
        player.moveTo(-78.5D, 66.0D, 8.5D, 0.0F, 0.0F);
        MolderEconomyService.simulateVillageStay(player, 12_000);
        check.expect(MolderEconomyService.degree(player) == 5
                        && MolderEconomyService.meta(player).villageStayRecovered() == 1,
                "村滞在10分で没腐度が-1される");
        MolderEconomyService.setDegree(player, 8);
        MolderEconomyService.applyChapterClearRecovery(player, com.understory.chapter.ChapterProgressData.CHAPTER01_CANONICAL);
        int afterFirst = MolderEconomyService.degree(player);
        MolderEconomyService.applyChapterClearRecovery(player, com.understory.chapter.ChapterProgressData.CHAPTER01_CANONICAL);
        check.expect(afterFirst == 3 && MolderEconomyService.degree(player) == 3,
                "章クリアの救出-3と綴じ-2は-5として一度だけ適用される");
        check.expect(MolderEconomyService.degree(observer) == 0
                        && packets(observer).overlaySystemChats().isEmpty(),
                "本人の増減と閾値演出は観測者へ送られない");
    }

    private static void verifyPortableMoldering(VerificationChecker check, ServerPlayer player) {
        resetPersonal(player);
        ItemStack salvage = new ItemStack(Items.FLINT, 10);
        salvage.set(UnderstoryDataComponents.ORIGIN.get(), OriginData.of(player.getUUID(), player.getGameProfile().getName(), "検証", "がらくた", "未加工"));
        ItemStack pouch = new ItemStack(UnderstoryItems.SALVAGE_POUCH.get());
        pouch.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(salvage)));
        player.getInventory().setItem(0, pouch);
        ItemStack carriedSalvage = new ItemStack(Items.PAPER, 10);
        carriedSalvage.set(UnderstoryDataComponents.ORIGIN.get(), OriginData.of(player.getUUID(), player.getGameProfile().getName(), "検証", "がらくた", "未加工"));
        ItemStack carriedPouch = new ItemStack(UnderstoryItems.SALVAGE_POUCH.get());
        carriedPouch.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(carriedSalvage)));
        player.containerMenu.setCarried(carriedPouch);
        MolderEconomyService.setDegree(player, 5);
        MolderEconomyService.simulateCountryStayForItems(player, 24_000);
        ItemStack after = player.getInventory().getItem(0);
        int contaminated = countDynamicMold(com.understory.transfer.CarrySchema.containedItems(after));
        int carriedContaminated = countDynamicMold(com.understory.transfer.CarrySchema.containedItems(player.containerMenu.getCarried()));
        check.expect(contaminated == 1 && carriedContaminated == 1,
                "没腐度5で国滞在24時間ごとに器の中の未登録拾得物10%が没腐化しカーソル上の器も抜け道にしない inventory=" + contaminated + " carried=" + carriedContaminated);
        check.expect(com.understory.transfer.CarrySchema.containedItems(after).stream()
                        .filter(stack -> Boolean.TRUE.equals(stack.get(UnderstoryDataComponents.MOLD_CONTAMINATED_DYNAMIC.get())))
                        .allMatch(com.understory.transfer.CarrySchema::isReturnProhibited),
                "没腐化は物品身份を保ったまま復路残置の不可区分へ接続される");
    }

    private static void verifyOversizedSeatRecord(VerificationChecker check, ServerLevel overworld, ServerPlayer player) {
        prepareBinSite(overworld, TEST_BIN_POS);
        overworld.setBlock(TEST_BIN_POS, UnderstoryBlocks.L1_TRASH_BIN.get().defaultBlockState(), 3);
        if (!(overworld.getBlockEntity(TEST_BIN_POS) instanceof L1TrashBinBlockEntity bin)) {
            check.expect(false, "特大物検証用のL1ゴミ箱を配置できる");
            return;
        }
        int before = TwiceDiscardedData.get(player.server).records().size();
        ItemStack chest = new ItemStack(Items.CHEST, 1);
        chest.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("検証用の大きな箱"));
        L1TrashBinService.DiscardResult result = L1TrashBinService.discard(player, bin, chest);
        List<TwiceDiscardedData.Record> records = TwiceDiscardedData.get(player.server).records();
        TwiceDiscardedData.Record last = records.isEmpty() ? null : records.getLast();
        boolean snapshot = last != null && last.itemStack(overworld.registryAccess())
                .map(stack -> stack.is(Items.CHEST) && stack.has(DataComponents.CUSTOM_NAME))
                .orElse(false);
        check.expect(result.kind() == com.understory.discard.DiscardSiteService.DiscardObjectKind.OVERSIZED
                        && "draft_seat".equals(result.chapterAffinity())
                        && records.size() == before + 1
                        && last != null
                        && TwiceDiscardedData.KIND_OVERSIZED.equals(last.sourceKind())
                        && player.getUUID().equals(last.playerId())
                        && snapshot,
                "特大物は名付き品でも座行き記録となりスタック身分と投入者を保持する");
        check.expect(com.understory.discard.DiscardSiteService.routeFor(result.kind())
                        == com.understory.discard.DiscardSiteService.DiscardRoute.SEAT_RECORD
                        && !com.understory.discard.DiscardSiteService.isSiteGenerationTrigger(result.kind()),
                "特大物は座記録ルートであって捨て場生成トリガーや浜行きへ混ざらない");
        com.understory.attachment.PlayerDiscards oversizedOnly = com.understory.attachment.PlayerDiscards.EMPTY
                .withDiscardSiteGenerated(true)
                .withDiscard(new com.understory.attachment.PlayerDiscards.DiscardRecord(
                        "minecraft:chest", 64, 0L, "oversized", "draft_seat"));
        check.expect(com.understory.discard.DiscardHeapService.expansionStage(oversizedOnly) == 1,
                "特大物だけでは捨て場の集約漂着や増築カウントへ載らない");
        TwiceDiscardedData twiceData = TwiceDiscardedData.get(player.server);
        int canonicalBefore = twiceData.records().size();
        ItemStack canonicalPaper = new ItemStack(Items.PAPER, 1);
        canonicalPaper.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("vs30の再会紙"));
        for (int i = 0; i < 130; i++) {
            twiceData.record(canonicalPaper, player, gameTimePlus(i), TwiceDiscardedData.KIND_TWICE_DISCARDED);
        }
        check.expect(twiceData.records().size() == canonicalBefore + 130
                        && twiceData.records().stream().anyMatch(record -> TwiceDiscardedData.KIND_OVERSIZED.equals(record.sourceKind())),
                "canonicalな二度棄て記録はglobal FIFOを持たず、大量投入でも特大物の終章正本を落とさない");
    }

    private static long gameTimePlus(int offset) {
        return 20_000L + offset;
    }

    private static void verifyResidents(VerificationChecker check, ServerLevel country, ServerPlayer player, ServerPlayer observer) {
        resetPersonal(player);
        var placements = VerificationWorld.materializePlacements(country, "chapter01/moon_forest/resident");
        Villager resident = findResident(country, "reef_resident_pick");
        check.expect(resident != null, "拾う仕草の環礁住人を検証へ配置できる materialized=" + placements.materialized() + "/" + placements.total() + " failed=" + placements.failed());
        if (resident == null) {
            return;
        }
        ResidentMolderService.evaluateResident(country, resident);
        check.expect(ResidentMolderService.phaseOf(player.server, resident) == EncounterStateMachine.Phase.WAITING,
                "住人は低没腐度では中立状態から始まる");

        player.moveTo(resident.getX() + 1.5D, resident.getY(), resident.getZ(), 0.0F, 0.0F);
        NeoForge.EVENT_BUS.post(new AttackEntityEvent(player, resident));
        ResidentMolderService.evaluateResident(country, resident);
        check.expect(ResidentMolderService.phaseOf(player.server, resident) == EncounterStateMachine.Phase.ALERT,
                "住人への攻撃1回は警戒へ進める");
        NeoForge.EVENT_BUS.post(new AttackEntityEvent(player, resident));
        ResidentMolderService.evaluateResident(country, resident);
        check.expect(ResidentMolderService.phaseOf(player.server, resident) == EncounterStateMachine.Phase.HOSTILE,
                "累計攻撃2回は住人を敵対化する");

        ResidentMolderService.onChapterRescued(player.server);
        ResidentMolderService.evaluateResident(country, resident);
        check.expect(ResidentMolderService.phaseOf(player.server, resident) == EncounterStateMachine.Phase.WAITING,
                "章救出は攻撃由来の警戒/敵対を中立へ戻す");

        MolderEconomyService.setDegree(player, 8);
        player.moveTo(resident.getX() + 2.0D, resident.getY(), resident.getZ(), 0.0F, 0.0F);
        ResidentMolderService.evaluateResident(country, resident);
        check.expect(ResidentMolderService.phaseOf(player.server, resident) == EncounterStateMachine.Phase.HOSTILE
                        && resident.getMaxHealth() == 28.0F && resident.getHealth() == 28.0F,
                "個人没腐度8以上では一部の住人がHP28で敵対化する");
        String residentPlacementId = resident.getPersistentData().getString(VillageNpcService.PLACEMENT_TAG);
        for (int i = 0; i < 160; i++) {
            player.moveTo(resident.getX() + 8.0D, resident.getY(), resident.getZ(), 0.0F, 0.0F);
            ResidentMolderService.evaluateResident(country, resident);
        }
        double hostileDrift = VillageNpcService.placementPosition(residentPlacementId)
                .map(home -> Math.hypot(resident.getX() - (home.x() + 0.5D), resident.getZ() - (home.z() + 0.5D)))
                .orElse(Double.MAX_VALUE);
        check.expect(hostileDrift <= 12.0D,
                "敵対住人はlifecycle監査域の外へ追い出されない drift=" + hostileDrift);
        double awayX = resident.getX() - (VillageNpcService.placementPosition(residentPlacementId).orElseThrow().x() + 0.5D);
        double awayZ = resident.getZ() - (VillageNpcService.placementPosition(residentPlacementId).orElseThrow().z() + 0.5D);
        double awayLength = Math.hypot(awayX, awayZ);
        if (awayLength > 0.01D) {
            double ratioX = awayX / awayLength;
            double ratioZ = awayZ / awayLength;
            // knockbackの実速度はratio逆符号。外側へ飛ぶ実速度に対応するratioを外向き検証へ使う。
            net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent outwardKnockback =
                    new net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent(resident, 1.0F, -ratioX, -ratioZ);
            NeoForge.EVENT_BUS.post(outwardKnockback);
            net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent inwardKnockback =
                    new net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent(resident, 1.0F, ratioX, ratioZ);
            NeoForge.EVENT_BUS.post(inwardKnockback);
            double tangentX = -ratioZ;
            double tangentZ = ratioX;
            double diagonalLength = Math.sqrt(2.0D);
            double diagonalVelocityX = (ratioX + tangentX) / diagonalLength;
            double diagonalVelocityZ = (ratioZ + tangentZ) / diagonalLength;
            net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent diagonalKnockback =
                    new net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent(
                            resident, 1.0F, -diagonalVelocityX, -diagonalVelocityZ);
            NeoForge.EVENT_BUS.post(diagonalKnockback);
            double expectedTangentX = tangentX / diagonalLength;
            double expectedTangentZ = tangentZ / diagonalLength;
            boolean tangentKept = Math.abs(diagonalKnockback.getRatioX() + expectedTangentX) < 1.0E-6
                    && Math.abs(diagonalKnockback.getRatioZ() + expectedTangentZ) < 1.0E-6;
            boolean strengthScaled = Math.abs(diagonalKnockback.getStrength() - (float) (1.0D / diagonalLength)) < 1.0E-6F;
            check.expect(outwardKnockback.isCanceled() && !inwardKnockback.isCanceled()
                            && !diagonalKnockback.isCanceled() && tangentKept && strengthScaled,
                    "住人のノックバックは活動域の外側成分だけを止め接線強さも投影分へ縮める diagonalRatio="
                            + diagonalKnockback.getRatioX() + "," + diagonalKnockback.getRatioZ()
                            + " strength=" + diagonalKnockback.getStrength());
        } else {
            check.expect(false, "ノックバック検証用に住人を配置中心から動かせている");
        }
        Villager watcher = findResident(country, "reef_resident_watch");
        if (watcher != null) {
            player.moveTo(watcher.getX() + 2.0D, watcher.getY(), watcher.getZ(), 0.0F, 0.0F);
            ResidentMolderService.evaluateResident(country, watcher);
            check.expect(ResidentMolderService.phaseOf(player.server, watcher) == EncounterStateMachine.Phase.ALERT
                            && ResidentMolderService.phaseOf(player.server, watcher) != EncounterStateMachine.Phase.HOSTILE,
                    "没腐度8でも全住人を敵対化せず一部は警戒に留める");
            player.moveTo(resident.getX() + 2.0D, resident.getY(), resident.getZ(), 0.0F, 0.0F);
            ResidentMolderService.evaluateResident(country, resident);
        }

        player.moveTo(resident.getX() + 30.0D, resident.getY(), resident.getZ(), 0.0F, 0.0F);
        ResidentMolderService.evaluateResident(country, resident);
        check.expect(ResidentMolderService.phaseOf(player.server, resident) == EncounterStateMachine.Phase.HOSTILE,
                "敵対住人は対象が24ブロック外へ出てもすぐには警戒へ戻らない");
        for (int i = 0; i < 240; i++) {
            ResidentMolderService.evaluateResident(country, resident);
        }
        check.expect(ResidentMolderService.phaseOf(player.server, resident) == EncounterStateMachine.Phase.ALERT
                        && resident.getMaxHealth() == 20.0F,
                "敵対住人は対象が24ブロック外で60秒経つと警戒へ落ちる");
        player.moveTo(resident.getX() + 1.0D, resident.getY(), resident.getZ(), 0.0F, 0.0F);
        ResidentMolderService.evaluateResident(country, resident);
        observer.moveTo(resident.getX() - 20.0D, resident.getY(), resident.getZ(), 0.0F, 0.0F);
        VerificationWorld.clearInvulnerability(player);
        float healthBefore = player.getHealth();
        for (int i = 0; i < 5; i++) {
            ResidentMolderService.evaluateResident(country, resident);
        }
        check.expect(player.getHealth() < healthBefore,
                "敵対住人は約1.2秒の予備後に接触攻撃を出す");

        int degreeBeforeRescue = MolderEconomyService.degree(player);
        VerificationWorld.clearInvulnerability(resident);
        resident.hurt(resident.damageSources().playerAttack(player), 100.0F);
        check.expect(!resident.isRemoved()
                        && resident.isAlive()
                        && ResidentMolderService.phaseOf(player.server, resident) == EncounterStateMachine.Phase.STILLED
                        && resident.isInvulnerable(),
                "住人は撃破で消えず静まり状態として残る");
        check.expect(MolderEconomyService.degree(player) == degreeBeforeRescue - 1,
                "住人を静まらせた本人へ村への貢献-1が入る");
        check.expect(findRemnant(country, "resident_stilled:") != null,
                "静まった住人は拾い直せる残滓を残す");
    }

    private static void verifyScrapSpirits(VerificationChecker check, ServerLevel country, ServerPlayer player, ServerPlayer observer) {
        resetPersonal(player);
        ScrapSpiritService.ensureSpirits(country);
        MolderEconomyData data = MolderEconomyData.get(player.server);
        check.expect(data.creaturesOfKind("scrap_spirit").size() >= 3,
                "素材の精は共有層台帳で散発生成を管理する");
        Silverfish spirit = findSpirit(country);
        check.expect(spirit != null && spirit.getMaxHealth() == 14.0F && spirit.getHealth() == 14.0F,
                "素材の精はHP14の小散発個体として実体化する");
        if (spirit == null) {
            return;
        }
        BlockPos spiritFeet = spirit.blockPosition();
        check.expect(country.isEmptyBlock(spiritFeet) && !country.isEmptyBlock(spiritFeet.below()),
                "素材の精は地形へ埋まらず地表へ立つ");
        check.expect(observer.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).molderDegree() == 0
                        && spirit.level() == country,
                "素材の精の実体は共有層にあり、観測者の個人没腐度へは書き込まない");

        player.moveTo(spirit.getX() + 0.8D, spirit.getY(), spirit.getZ(), 0.0F, 0.0F);
        VerificationWorld.clearInvulnerability(player);
        float spiritAttackHealthBefore = player.getHealth();
        for (int i = 0; i < 3; i++) {
            ScrapSpiritService.evaluateSpirit(country, spirit);
            VerificationWorld.clearInvulnerability(player);
        }
        boolean noEarlyHit = player.getHealth() == spiritAttackHealthBefore;
        ScrapSpiritService.evaluateSpirit(country, spirit);
        check.expect(noEarlyHit && player.getHealth() < spiritAttackHealthBefore,
                "素材の精の接触は0.8秒の予備を見せてから実効ダメージへ入る");

        MolderEconomyService.setDegree(player, 5);
        player.moveTo(spirit.getX() + 18.0D, spirit.getY(), spirit.getZ(), 0.0F, 0.0F);
        double distantBefore = spirit.distanceToSqr(player);
        for (int i = 0; i < 8; i++) {
            ScrapSpiritService.evaluateSpirit(country, spirit);
        }
        check.expect(spirit.distanceToSqr(player) < distantBefore,
                "個人没腐度5以上では素材の精の接近開始距離が広がる");
        VerificationWorld.clearInvulnerability(spirit);
        spirit.hurt(spirit.damageSources().playerAttack(player), 10.0F);
        check.expect(spirit.getHealth() > 14.0F - 10.0F,
                "個人没腐度が高い攻撃者には実効HP強化として被ダメージが下がる health=" + spirit.getHealth());

        int before = MolderEconomyService.degree(player);
        VerificationWorld.clearInvulnerability(spirit);
        spirit.hurt(spirit.damageSources().playerAttack(player), 100.0F);
        MolderEconomyData.CreatureRecord record = data.creature(spirit.getPersistentData().getString("understory_spirit_id"), "scrap_spirit", spirit.blockPosition().asLong());
        check.expect(!spirit.isRemoved()
                        && spirit.isAlive()
                        && record.phase == EncounterStateMachine.Phase.STILLED
                        && spirit.isInvulnerable(),
                "素材の精は撃破で消えず静まる");
        check.expect(MolderEconomyService.degree(player) == before - 1,
                "素材の精を静まらせた本人へ貢献-1が入る");
        check.expect(findRemnant(country, "spirit_material:") != null,
                "静まった素材の精は本体=没素材の拾得物を残す");
    }


    private static void cleanupS202Remnants(ServerLevel level) {
        if (level == null) {
            return;
        }
        AABB search = new AABB(-48.0D, level.getMinBuildHeight(), -48.0D, 368.0D, level.getMaxBuildHeight(), 144.0D);
        for (SalvageObjectEntity remnant : level.getEntitiesOfClass(SalvageObjectEntity.class, search,
                entity -> entity.placementId().startsWith("resident_stilled:")
                        || entity.placementId().startsWith("spirit_material:"))) {
            remnant.discard();
        }
    }

    private static Villager findResident(ServerLevel level, String role) {
        var recent = VillageNpcService.recentlySeated(level.getServer(), "understory:chapter01/moon_forest/" + role.replace("reef_", ""));
        if (recent.isPresent()) {
            return recent.get();
        }
        for (net.minecraft.world.entity.Entity entity : level.getAllEntities()) {
            if (entity instanceof Villager villager
                    && !villager.isRemoved()
                    && role.equals(VillageNpcService.roleOf(villager))
                    && villager.distanceToSqr(310.0D, 66.0D, 20.0D) <= 90.0D * 90.0D) {
                return villager;
            }
        }
        return null;
    }

    private static void forceMoonForestChunks(ServerLevel level, boolean forced) {
        int centerX = 310 >> 4;
        int centerZ = 20 >> 4;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                long key = net.minecraft.world.level.ChunkPos.asLong(centerX + dx, centerZ + dz);
                MOON_FOREST_FORCED_BEFORE.putIfAbsent(key, level.getForcedChunks().contains(key));
                level.setChunkForced(centerX + dx, centerZ + dz, forced);
                if (forced) {
                    level.getChunkSource().getChunk(centerX + dx, centerZ + dz, true);
                }
            }
        }
    }

    private static void restoreMoonForestChunks(ServerLevel level) {
        for (java.util.Map.Entry<Long, Boolean> entry : MOON_FOREST_FORCED_BEFORE.entrySet()) {
            level.setChunkForced(net.minecraft.world.level.ChunkPos.getX(entry.getKey()),
                    net.minecraft.world.level.ChunkPos.getZ(entry.getKey()), entry.getValue());
        }
    }

    private static Silverfish findSpirit(ServerLevel level) {
        List<Silverfish> spirits = level.getEntitiesOfClass(Silverfish.class,
                AABB.ofSize(net.minecraft.world.phys.Vec3.atCenterOf(new BlockPos(120, 65, 40)), 520.0D, 100.0D, 180.0D),
                ScrapSpiritService::isScrapSpirit);
        return spirits.isEmpty() ? null : spirits.getFirst();
    }

    private static SalvageObjectEntity findRemnant(ServerLevel level, String prefix) {
        List<SalvageObjectEntity> remnants = level.getEntitiesOfClass(SalvageObjectEntity.class,
                AABB.ofSize(net.minecraft.world.phys.Vec3.atCenterOf(new BlockPos(120, 65, 40)), 620.0D, 120.0D, 240.0D),
                entity -> entity.placementId().startsWith(prefix) && !entity.isRemoved());
        return remnants.isEmpty() ? null : remnants.getFirst();
    }

    private static int countDynamicMold(List<ItemStack> stacks) {
        int count = 0;
        for (ItemStack stack : stacks) {
            if (Boolean.TRUE.equals(stack.get(UnderstoryDataComponents.MOLD_CONTAMINATED_DYNAMIC.get()))) {
                count += stack.getCount();
            }
            count += countDynamicMold(com.understory.transfer.CarrySchema.containedItems(stack));
        }
        return count;
    }

    private static void prepareBinSite(ServerLevel level, BlockPos pos) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                level.setBlock(pos.offset(dx, -1, dz), Blocks.STONE.defaultBlockState(), 3);
                for (int dy = 0; dy <= 2; dy++) {
                    level.setBlock(pos.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
    }

    private static VerificationPlayers.CapturingPackets packets(ServerPlayer player) {
        return (VerificationPlayers.CapturingPackets) player.connection;
    }
}
