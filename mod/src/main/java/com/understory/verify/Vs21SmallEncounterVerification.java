package com.understory.verify;

import com.mojang.authlib.GameProfile;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerNomiState;
import com.understory.attachment.PlayerSmallEncounterState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.discard.OriginDeliveryData;
import com.understory.discard.OriginDeliveryService;
import com.understory.encounter.EncounterStateMachine;
import com.understory.encounter.MolderMassEntity;
import com.understory.encounter.MolderMassService;
import com.understory.encounter.SmallEncounterData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.salvage.SalvagePickupService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.HashMap;
import java.util.Optional;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** VS-21 自動検証——没腐の塊小遭遇骨格。実行：-Dunderstory.vs21verify=true */
public final class Vs21SmallEncounterVerification {
    private static final UUID PLAYER_A = UUID.fromString("21210000-0000-4000-8000-00000000000a");
    private static boolean tickStarted = false;
    private static Map<Long, Boolean> forcedBefore = new HashMap<>();

    private Vs21SmallEncounterVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs21verify", "false"))) {
            return;
        }
        ServerLevel level = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level != null) {
            forcedBefore = forceHollowChunks(level);
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs21verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 20) {
            return;
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    private static void runVerification(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS-21", VerificationChecker.Style.LABEL_THEN_STATUS_INFO);
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            check.expect(false, "国次元が存在する");
            finish(server, check);
            return;
        }
        ServerPlayer player = FakePlayerFactory.get(level, new GameProfile(PLAYER_A, "vs21_a"));
        // 新規の隔離ワールドでも、経過時間依存の再対峙/コンパス判定を検証できるだけのワールド齢へ進める。
        if (level.getGameTime() < 1000L) {
            server.getWorldData().overworldData().setGameTime(1000L);
        }
        SmallEncounterData encounter = MolderMassService.data(server);
        OriginDeliveryData deliveries = OriginDeliveryService.deliveryData(server);
        ContentPlacementData placements = ContentPlacementService.placementData(server);
        CompoundTag encounterBefore = encounter.save(new CompoundTag(), server.registryAccess());
        CompoundTag deliveriesBefore = deliveries.save(new CompoundTag(), server.registryAccess());
        CompoundTag placementsBefore = placements.save(new CompoundTag(), server.registryAccess());
        PlayerSmallEncounterState encounterAttachmentBefore = player.getData(UnderstoryAttachments.PLAYER_SMALL_ENCOUNTER.get());
        PlayerNomiState nomiBefore = player.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        player.setData(UnderstoryAttachments.PLAYER_SMALL_ENCOUNTER.get(), PlayerSmallEncounterState.EMPTY);
        player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), PlayerNomiState.EMPTY);
        player.getInventory().clearContent();
        try {
            verifyNumericContract(check);
            verifyFallbackEndToEnd(check, server, level, player);
            verifyBaitEndToEnd(check, server, level, player);
            verifyInterruptionDeathAndLeftChoice(check, server, level, player);
        } catch (Exception e) {
            check.fail++;
            TheUnderstory.LOGGER.error("[VS-21] 検証で例外: FAIL", e);
        } finally {
            try {
                removeManagedEntities(level);
                encounter.restoreFrom(encounterBefore, server.registryAccess());
                deliveries.restoreFrom(deliveriesBefore, server.registryAccess());
                placements.restoreFrom(placementsBefore, server.registryAccess());
                player.setData(UnderstoryAttachments.PLAYER_SMALL_ENCOUNTER.get(), encounterAttachmentBefore);
                player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), nomiBefore);
                player.getInventory().clearContent();
                restoreForcedChunks(level, forcedBefore);
            } catch (Exception e) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-21] 検証状態の復元で例外: FAIL", e);
            }
        }
        finish(server, check);
    }

    private static void setNomiMet(ServerPlayer player) {
        PlayerNomiState.Editor state = player.getData(UnderstoryAttachments.PLAYER_NOMI.get()).edit();
        state.setMet(true);
        player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), state.build());
    }

    private static void verifyNumericContract(VerificationChecker check) {
        check.expect(MolderMassEntity.BASE_MAX_HEALTH == 30.0F, "基準HPが30");
        check.expect(MolderMassEntity.WINDUP_TICKS == 30, "膨張予備が30tick=1.5秒");
        check.expect(MolderMassService.scaledMaxHealth(1) == 30.0F
                && MolderMassService.scaledMaxHealth(2) == 45.0F
                && MolderMassService.scaledMaxHealth(4) == 75.0F,
                "人数係数が追加人数nで×(1+0.5n)");
        EncounterStateMachine machine = new EncounterStateMachine();
        machine.transitionTo(EncounterStateMachine.Phase.WINDUP);
        for (int i = 0; i < 30; i++) {
            machine.tick();
        }
        check.expect(machine.phase() == EncounterStateMachine.Phase.WINDUP && machine.phaseTicks() == 30,
                "再利用可能な状態機械が予備状態の経過tickを保持する");
        SmallEncounterData persistent = new SmallEncounterData();
        persistent.transition(EncounterStateMachine.Phase.ENGAGED);
        persistent.addParticipant(PLAYER_A);
        persistent.savedHealth(15.0F);
        persistent.scaledMaxHealth(30.0F);
        SmallEncounterData restored = SmallEncounterData.load(
                persistent.save(new CompoundTag(), null), null);
        check.expect(restored.phase() == EncounterStateMachine.Phase.ENGAGED
                        && restored.isParticipant(PLAYER_A)
                        && restored.savedHealth() == 15.0F,
                "中断保持に使う共有台帳が保存/読込を往復する");
    }

    private static void verifyFallbackEndToEnd(VerificationChecker check, MinecraftServer server, ServerLevel level, ServerPlayer player) {
        resetScenario(server, level);
        setNomiMet(player);
        MolderMassEntity mass = MolderMassService.syncNow(level);
        check.expect(mass != null && mass.isAlive(), "呼び水がない世界では誰かの由来物を核に没腐の塊が出る");
        SalvageObjectEntity fallback = findObject(level, MolderMassService.FALLBACK_PLACEMENT_ID);
        check.expect(fallback != null, "誰かの由来物が遭遇前から窪地中心に見える");
        check.expect(fallback != null && !SalvagePickupService.tryPickup(player, fallback),
                "静まる前の誰かの由来物は直接接触しても拾えない");
        if (mass == null) {
            return;
        }
        // Issue #600：チャンク読込の窄みで検索が空を返したtickに生成が走ると同一配置の実体が
        // 重複し、重複個体は露出印を持たないため拾っても遭遇完了が発火しない進行softlockへ繋がる。
        // 重複が紛れ込んでも次のsyncで必ず1個へ収束することを固定する。
        if (fallback != null) {
            int duplicates = 0;
            for (int i = 0; i < 3; i++) {
                SalvageObjectEntity duplicate = new SalvageObjectEntity(
                        com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), level);
                duplicate.setPos(fallback.getX(), fallback.getY(), fallback.getZ());
                duplicate.configure(MolderMassService.FALLBACK_PLACEMENT_ID, fallback.layer(),
                        fallback.lorePageId(), fallback.targetUuid(), fallback.carriedItem());
                if (level.addFreshEntity(duplicate)) {
                    duplicates++;
                }
            }
            MolderMassService.syncNow(level);
            int remaining = countObjects(level, MolderMassService.FALLBACK_PLACEMENT_ID);
            check.expect(duplicates == 3 && remaining == 1,
                    "誰かの由来物の重複は次のsyncで1個へ収束する duplicates=" + duplicates + " remaining=" + remaining);
        }
        float min = 99.0F;
        float max = -1.0F;
        for (int i = 0; i < 64; i++) {
            float damage = mass.contactDamage();
            min = Math.min(min, damage);
            max = Math.max(max, damage);
        }
        check.expect(min >= 1.0F && max <= 2.0F, "接触ダメージ乱数が1〜2HPの範囲");

        mass.hurt(level.damageSources().playerAttack(player), 100.0F);
        check.expect(mass.isAlive() && !mass.isRemoved()
                        && mass.stateMachine().phase() == EncounterStateMachine.Phase.STILLED,
                "撃破すると塊は消えずに静まる");
        fallback = findObject(level, MolderMassService.FALLBACK_PLACEMENT_ID);
        boolean exposed = fallback != null && fallback.carriedItem().has(UnderstoryDataComponents.SMALL_ENCOUNTER_EXPOSED.get());
        check.expect(exposed, "静まった後に誰かの由来物へ露出印が付く");
        check.expect(fallback != null && fallback.distanceToSqr(mass) < 4.0D,
                "露出した由来物は塊の縁へ出た見え方になる");
        // Issue #600 Devin Review指摘：静寂中にcore実体が失われても、その場で露出印のない
        // 代替を生成してはいけない——生成はWAITINGへ戻った再武装cycleに限る。
        // 露出coreを検証から消してsyncしても、STILLED中は窪地へ何も出ないことを固定する。
        // 確認後は露出状態を検証用に再配置し、既存の拾得完了検証へ繋げる。
        if (fallback != null) {
            ItemStack exposedStack = fallback.carriedItem();
            double ex = fallback.getX();
            double ey = fallback.getY();
            double ez = fallback.getZ();
            fallback.discard();
            MolderMassService.syncNow(level);
            check.expect(countObjects(level, MolderMassService.FALLBACK_PLACEMENT_ID) == 0,
                    "静寂中にcoreを喪失しても露出印のない代替が生成されない");
            SalvageObjectEntity restored = new SalvageObjectEntity(
                    com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), level);
            restored.setPos(ex, ey, ez);
            restored.configure(MolderMassService.FALLBACK_PLACEMENT_ID, SalvageObjectData.SHARED_ORIGIN,
                    Optional.empty(), Optional.empty(), exposedStack);
            level.addFreshEntity(restored);
            fallback = findObject(level, MolderMassService.FALLBACK_PLACEMENT_ID);
        }
        boolean picked = fallback != null && SalvagePickupService.tryPickup(player, fallback);
        ItemStack carried = findInventoryStack(player, Items.IRON_HOE);
        check.expect(picked && !carried.isEmpty()
                        && !carried.has(UnderstoryDataComponents.SMALL_ENCOUNTER_EXPOSED.get())
                        && "たねまき".equals(carried.get(DataComponents.CUSTOM_NAME) == null ? "" : carried.get(DataComponents.CUSTOM_NAME).getString()),
                "露出した誰かの由来物を拾い直せる");
        PlayerSmallEncounterState small = player.getData(UnderstoryAttachments.PLAYER_SMALL_ENCOUNTER.get());
        check.expect("reclaimed".equals(small.latest().result()) && !small.latest().unfinishedPage()
                        && "reclaimed".equals(small.recordFor("stagnant_hollow").result()),
                "拾い直しが個人層で終わらせた選択として記録される");
        PlayerNomiState nomi = player.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect("ノミ「届くはずだった場所があったんだ。……届くのを、ずっと待ってた。」".equals(nomi.lastMessage()),
                "誰かの由来物でノミの説明が待ち続けた物へ分岐する");
        check.expect(MolderMassService.data(server).phase() == EncounterStateMachine.Phase.COMPLETED
                        && mass.stateMachine().phase() == EncounterStateMachine.Phase.COMPLETED,
                "拾い直した後は塊が静まった殻として残る");
        // Issue #600：完了後にfallback coreが再生成されて残ると、拾得済みアイテムと見た目が二重になる。
        // 完了後はsyncを回しても窪地へ誰かの由来物が残らない/再生されない。
        MolderMassService.syncNow(level);
        MolderMassService.syncNow(level);
        check.expect(countObjects(level, MolderMassService.FALLBACK_PLACEMENT_ID) == 0,
                "遭遇完了後は誰かの由来物が再生成されず窪地へ残らない");
    }

    private static void verifyBaitEndToEnd(VerificationChecker check, MinecraftServer server, ServerLevel level, ServerPlayer player) {
        resetScenario(server, level);
        setNomiMet(player);
        player.getInventory().clearContent();
        MolderMassEntity fallbackMass = MolderMassService.syncNow(level);
        check.expect(fallbackMass != null && MolderMassService.data(server).fallbackCore(),
                "呼び水が届く前は誰かの由来物を仮の核にできる");
        ItemStack bait = new ItemStack(Items.WHEAT_SEEDS);
        bait.set(DataComponents.CUSTOM_NAME, Component.literal("呼び水の種"));
        OriginDeliveryService.EnqueueResult result = OriginDeliveryService.enqueue(
                player, "vs21-device", "l1", false, bait, true, level.getGameTime());
        check.expect(result.queued(), "呼び水由来物を共有未配達キューへ入れられる");
        OriginDeliveryService.syncNow(server);
        MolderMassEntity mass = MolderMassService.syncNow(level);
        SmallEncounterData data = MolderMassService.data(server);
        String deliveryId = result.deliveryId();
        check.expect(mass != null && deliveryId.equals(data.coreDeliveryId()),
                "呼び水由来物が誰かの由来物より優先して遭遇の核になる");
        check.expect(findObject(level, MolderMassService.FALLBACK_PLACEMENT_ID) == null,
                "本物の核へ切り替わると仮の誰かの物は窪地へ残さない");
        SalvageObjectEntity object = findObject(level, "origin_delivery:" + deliveryId);
        check.expect(object != null && !SalvagePickupService.tryPickup(player, object),
                "呼び水由来物も静まる前は拾えない");
        if (mass != null) {
            mass.hurt(level.damageSources().playerAttack(player), 100.0F);
        }
        object = findObject(level, "origin_delivery:" + deliveryId);
        check.expect(object != null && mass != null && object.distanceToSqr(mass) < 4.0D,
                "呼び水由来物も散らばった配置でなく塊の縁へ露出する");
        boolean picked = object != null && SalvagePickupService.tryPickup(player, object);
        check.expect(picked, "撃破後に呼び水由来物を拾い直せる");
        OriginDeliveryData.DeliveryRecord pickedRecord = OriginDeliveryService.deliveryData(server).record(deliveryId).orElse(null);
        check.expect(pickedRecord != null && OriginDeliveryData.STATUS_RETURNED_TO_OWNER.equals(pickedRecord.status),
                "所有者が拾うとVS-18の返却状態へ正しく接続する");
        PlayerNomiState nomi = player.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect("ノミ「届くはずだった場所があったんだ。……あんたを、待ってた。」".equals(nomi.lastMessage()),
                "呼び水由来物でノミの説明が自分を待っていた物へ分岐する");
    }

    private static void verifyInterruptionDeathAndLeftChoice(VerificationChecker check, MinecraftServer server, ServerLevel level, ServerPlayer player) {
        resetScenario(server, level);
        player.setData(UnderstoryAttachments.PLAYER_SMALL_ENCOUNTER.get(), PlayerSmallEncounterState.EMPTY);
        MolderMassEntity mass = MolderMassService.syncNow(level);
        SmallEncounterData data = MolderMassService.data(server);
        if (mass == null) {
            check.expect(false, "中断/死亡/残す検証の塊が存在する");
            return;
        }
        data.addParticipant(player.getUUID());
        mass.setHealth(15.0F);
        data.savedHealth(15.0F);
        MolderMassService.tickEncounterService(server);
        check.expect(mass.getHealth() == 15.0F && data.savedHealth() == 15.0F,
                "離脱しても現在HPが中断保持される");

        BlockPos anchor = MolderMassService.hollowAnchor();
        if (anchor != null) {
            player.moveTo(anchor.getX() + 0.5, anchor.getY() + 1.0, anchor.getZ() + 0.5, 0.0F, 0.0F);
        }
        MolderMassService.rewindForPlayerDeath(player);
        check.expect(mass.getHealth() == 30.0F
                        && mass.stateMachine().phase() == EncounterStateMachine.Phase.WAITING,
                "戦闘中の死亡でHP全快の戦闘前へ巻き戻る");

        mass.hurt(level.damageSources().playerAttack(player), 100.0F);
        SalvageObjectEntity fallback = findObject(level, MolderMassService.FALLBACK_PLACEMENT_ID);
        check.expect(fallback != null && fallback.carriedItem().has(UnderstoryDataComponents.SMALL_ENCOUNTER_EXPOSED.get()),
                "残す検証でも静寂後に由来物が露出する");
        data.exposedAtGameTime(level.getGameTime() - 601L);
        MolderMassService.tickEncounterService(server);
        // FakePlayerはPlayerListへ載らないため、実機では参加者ループが行う個人層記録の最小単位を同じAPIで確認する。
        MolderMassService.markPersonalUnfinishedForPlayer(player, data, "left", level.getGameTime());
        fallback = findObject(level, MolderMassService.FALLBACK_PLACEMENT_ID);
        PlayerSmallEncounterState small = player.getData(UnderstoryAttachments.PLAYER_SMALL_ENCOUNTER.get());
        PlayerSmallEncounterState.EncounterRecord stagnantRecord = small.recordFor("stagnant_hollow");
        check.expect(data.phase() == EncounterStateMachine.Phase.WAITING
                        && data.unfinished()
                        && fallback != null
                        && !fallback.carriedItem().has(UnderstoryDataComponents.SMALL_ENCOUNTER_EXPOSED.get())
                        && mass.getHealth() == 30.0F,
                "残すと由来物は再び塊へ閉じ、窪地が未完のまま再対峙できる"
                        + " phase=" + data.phase() + " unfinished=" + data.unfinished()
                        + " exposedAt=" + data.exposedAtGameTime() + " gameTime=" + level.getGameTime()
                        + " object=" + (fallback != null) + " objectExposed=" + (fallback != null && fallback.carriedItem().has(UnderstoryDataComponents.SMALL_ENCOUNTER_EXPOSED.get()))
                        + " health=" + mass.getHealth() + " massPhase=" + mass.stateMachine().phase());
        check.expect(stagnantRecord.unfinishedPage() && "leave".equals(stagnantRecord.choice()),
                "残す選択で未完の頁が個人層へ記録される");
        boolean compass = MolderMassService.emitUnfinishedCompassForPlayer(player, data, level.getGameTime());
        PlayerSmallEncounterState smallAfterCompass = player.getData(UnderstoryAttachments.PLAYER_SMALL_ENCOUNTER.get());
        check.expect(compass && data.lastCompassGameTime() == level.getGameTime()
                        && smallAfterCompass.lastSmallCompassGameTime() == level.getGameTime(),
                "未完の間は没腐コンパスの指示が継続する"
                        + " emitted=" + compass + " sharedAt=" + data.lastCompassGameTime()
                        + " personalAt=" + smallAfterCompass.lastSmallCompassGameTime()
                        + " gameTime=" + level.getGameTime());
    }

    private static void resetScenario(MinecraftServer server, ServerLevel level) {
        removeManagedEntities(level);
        MolderMassService.data(server).resetForTest();
        OriginDeliveryService.deliveryData(server).clearAllForTest();
        ContentPlacementService.placementData(server).restoreFrom(new CompoundTag(), server.registryAccess());
    }

    private static SalvageObjectEntity findObject(ServerLevel level, String placementId) {
        BlockPos anchor = MolderMassService.hollowAnchor();
        if (anchor == null) {
            return null;
        }
        List<SalvageObjectEntity> objects = level.getEntitiesOfClass(SalvageObjectEntity.class,
                new AABB(anchor).inflate(12.0D, 8.0D, 12.0D),
                entity -> placementId.equals(entity.placementId()) && !entity.isRemoved());
        return objects.isEmpty() ? null : objects.get(0);
    }

    private static int countObjects(ServerLevel level, String placementId) {
        BlockPos anchor = MolderMassService.hollowAnchor();
        if (anchor == null) {
            return 0;
        }
        return level.getEntitiesOfClass(SalvageObjectEntity.class,
                new AABB(anchor).inflate(12.0D, 8.0D, 12.0D),
                entity -> placementId.equals(entity.placementId()) && !entity.isRemoved()).size();
    }

    private static ItemStack findInventoryStack(ServerPlayer player, net.minecraft.world.item.Item item) {
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(item)) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    private static void removeManagedEntities(ServerLevel level) {
        BlockPos anchor = MolderMassService.hollowAnchor();
        if (anchor == null) {
            return;
        }
        AABB box = new AABB(anchor).inflate(32.0D, 16.0D, 32.0D);
        for (MolderMassEntity mass : level.getEntitiesOfClass(MolderMassEntity.class, box)) {
            mass.discard();
        }
        for (SalvageObjectEntity object : level.getEntitiesOfClass(SalvageObjectEntity.class, box)) {
            if (MolderMassService.FALLBACK_PLACEMENT_ID.equals(object.placementId())
                    || object.placementId().startsWith("origin_delivery:")) {
                object.discard();
            }
        }
    }

    private static Map<Long, Boolean> forceHollowChunks(ServerLevel level) {
        Map<Long, Boolean> forced = new HashMap<>();
        BlockPos anchor = MolderMassService.hollowAnchor();
        if (anchor == null) {
            return forced;
        }
        int centerX = anchor.getX() >> 4;
        int centerZ = anchor.getZ() >> 4;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                long key = ChunkPos.asLong(centerX + dx, centerZ + dz);
                forced.putIfAbsent(key, level.getForcedChunks().contains(key));
                level.setChunkForced(centerX + dx, centerZ + dz, true);
            }
        }
        return forced;
    }

    private static void restoreForcedChunks(ServerLevel level, Map<Long, Boolean> before) {
        for (Map.Entry<Long, Boolean> entry : before.entrySet()) {
            level.setChunkForced(ChunkPos.getX(entry.getKey()), ChunkPos.getZ(entry.getKey()), entry.getValue());
        }
    }

    private static void finish(MinecraftServer server, VerificationChecker check) {
        TheUnderstory.LOGGER.info("[VS-21] verification end: pass={} fail={}", check.pass, check.fail);
        if (Boolean.parseBoolean(System.getProperty("understory.vs21halt", "true"))) {
            VerificationChecker.haltServerIfGloballyEnabled(server);
        }
    }

}
