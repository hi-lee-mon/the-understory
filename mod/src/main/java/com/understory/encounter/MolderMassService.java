package com.understory.encounter;

import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.discard.OriginDeliveryData;
import com.understory.discard.OriginDeliveryService;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.salvage.ContentPlacementIds;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** VS-21：窪地の没腐の塊の生成・露出・中断/巻き戻しを束ねる共有側サービス。 */
public final class MolderMassService {
    public static final String FALLBACK_PLACEMENT_ID = "small_encounter:fallback_origin";
    private static final int TICK_INTERVAL = 20;
    private static final int EXPOSE_TIMEOUT_TICKS = 30 * 20;
    private static final int EMPTY_REARM_TICKS = 5 * 20;
    private static final double PARTICIPANT_RANGE = 12.0D;
    private static final double EMPTY_RANGE = 24.0D;
    private static final ResourceLocation DRIFT_BEACH = ResourceLocation.fromNamespaceAndPath(com.understory.TheUnderstory.MODID, "drift_beach");

    private MolderMassService() {
    }

    public static SmallEncounterData data(MinecraftServer server) {
        return server.overworld().getDataStorage()
                .computeIfAbsent(SmallEncounterData.factory(), SmallEncounterData.DATA_NAME);
    }

    /** `n` は追加参加者数。基準1人HP30、4人では追加3人で75。 */
    public static float scaledMaxHealth(int participantCount) {
        int additional = Math.max(0, participantCount - 1);
        // docs/63 S-2：ボスHP係数（SERVER config）。
        return (float) (MolderMassEntity.BASE_MAX_HEALTH * (1.0F + 0.5F * additional) * com.understory.config.UnderstoryConfig.bossHpScale());
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % TICK_INTERVAL == 0) {
            tickEncounterService(event.getServer());
        }
    }

    /** 共有遭遇の周期処理。検証ハーネスはtick境界へ依存せずこれを直接呼ぶ。 */
    public static void tickEncounterService(MinecraftServer server) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        SmallEncounterData data = data(server);
        ensureCoreSelected(server, data);
        MolderMassEntity mass = ensureMass(level, data);
        if (mass != null) {
            updateEncounter(level, data, mass);
        }
        emitUnfinishedCompass(level, data);
    }

    /** 検証用に即時同期する。 */
    public static MolderMassEntity syncNow(ServerLevel level) {
        SmallEncounterData data = data(level.getServer());
        ensureCoreSelected(level.getServer(), data);
        return ensureMass(level, data);
    }

    private static void ensureCoreSelected(MinecraftServer server, SmallEncounterData data) {
        if (data.phase() == EncounterStateMachine.Phase.COMPLETED) {
            Optional<OriginDeliveryData.DeliveryRecord> next = nextStagnationRecord(server);
            if (next.isPresent() && !next.get().id.equals(data.coreDeliveryId())) {
                data.selectDeliveryCore(next.get().id);
                data.transition(EncounterStateMachine.Phase.WAITING);
            }
            return;
        }
        if (data.hasCoreDelivery()) {
            Optional<OriginDeliveryData.DeliveryRecord> current = OriginDeliveryService.deliveryData(server).recordMetadata(data.coreDeliveryId());
            if (current.isPresent() && isAvailable(server, current.get())) {
                return;
            }
        } else if (data.fallbackCore() && !data.fallbackCompleted()) {
            Optional<OriginDeliveryData.DeliveryRecord> preempting = nextStagnationRecord(server);
            if (preempting.isEmpty() || !data.participants().isEmpty()) {
                return;
            }
            // 代理の誰かの物は、本物の呼び水由来物が届く前だけの核にする。
            // まだ誰も触れていないなら、通常経路でも自分の物が最初の核になるよう差し替える。
            data.selectDeliveryCore(preempting.get().id);
            data.transition(EncounterStateMachine.Phase.WAITING);
            return;
        }

        Optional<OriginDeliveryData.DeliveryRecord> next = nextStagnationRecord(server);
        if (next.isPresent()) {
            data.selectDeliveryCore(next.get().id);
            data.transition(EncounterStateMachine.Phase.WAITING);
        } else if (!data.fallbackCompleted()) {
            data.selectFallbackCore();
            data.transition(EncounterStateMachine.Phase.WAITING);
        }
    }

    private static Optional<OriginDeliveryData.DeliveryRecord> nextStagnationRecord(MinecraftServer server) {
        return OriginDeliveryService.deliveryData(server).activeRecords().stream()
                .filter(record -> OriginDeliveryService.DESTINATION_STAGNATION.equals(record.destination))
                .filter(record -> isAvailable(server, record))
                .min(Comparator.comparingInt(record -> record.sequence));
    }

    private static boolean isAvailable(MinecraftServer server, OriginDeliveryData.DeliveryRecord record) {
        if (!OriginDeliveryData.STATUS_UNDELIVERED.equals(record.status)
                && !OriginDeliveryData.STATUS_MATERIALIZED.equals(record.status)) {
            return false;
        }
        return !ContentPlacementService.placementData(server).isTaken(record.placementId());
    }

    private static MolderMassEntity ensureMass(ServerLevel level, SmallEncounterData data) {
        BlockPos anchor = hollowAnchor();
        if (anchor == null) {
            return null;
        }
        MolderMassEntity mass = null;
        Optional<UUID> savedUuid = data.entityUuidParsed();
        if (savedUuid.isPresent()) {
            Entity entity = level.getEntity(savedUuid.get());
            if (entity instanceof MolderMassEntity found && !found.isRemoved()) {
                mass = found;
            }
        }
        List<MolderMassEntity> nearby = level.getEntitiesOfClass(MolderMassEntity.class, new AABB(anchor).inflate(16.0D),
                candidate -> !candidate.isRemoved());
        if (!nearby.isEmpty()) {
            MolderMassEntity keep = mass;
            if (keep == null) {
                keep = nearby.get(0);
            }
            for (MolderMassEntity duplicate : nearby) {
                // チャンクが full になる前の起動直後に実体検索が空を返すことがある。
                // その窄みで生じた重複は、見え始めた時点で必ず1体へ収束させる。
                if (duplicate != keep) {
                    duplicate.discard();
                }
            }
            mass = keep;
        }
        if (mass == null && !level.isLoaded(anchor)) {
            // 未読込チャンクでは実体検索が必ず空になる。ここで代替生成すると、
            // 後から読み込まれた永続実体と二重化する。遭遇はプレイヤー接近時の遅延生成で足りる。
            return null;
        }
        if (mass == null) {
            mass = new MolderMassEntity(com.understory.foreign.UnderstoryEntities.MOLDER_MASS.get(), level);
            BlockPos spawn = surfacePosition(level, anchor);
            mass.moveTo(spawn.getX() + 0.5D, spawn.getY(), spawn.getZ() + 0.5D, 0.0F, 0.0F);
            mass.restorePhase(data.phase(), data.phaseTicks());
            applyScaledMaxHealth(mass, data.scaledMaxHealth(), data.savedHealth());
            if (!level.addFreshEntity(mass)) {
                return null;
            }
        }
        data.entityUuid(mass.getUUID());
        if (data.fallbackCore() && !data.fallbackCompleted()) {
            // 誰かの由来物も遭遇前から窪地中心に見える。拾えるのは静まった後だけ。
            findCoreObject(level, data, true);
        } else {
            // fallbackCoreは完了後もフラグが残る。完了済みなら再生成も残存もさせない——
            // 拾われたcoreを毎tick作り直すと、拾得済みアイテムと見た目が二重になる（Issue #600実機検証）。
            discardFallbackCoreObjects(level);
        }
        if (!mass.isAlive() && data.phase() != EncounterStateMachine.Phase.COMPLETED) {
            mass.setHealth(Math.max(1.0F, data.scaledMaxHealth()));
        }
        return mass;
    }

    private static void updateEncounter(ServerLevel level, SmallEncounterData data, MolderMassEntity mass) {
        long gameTime = level.getGameTime();
        data.tickPhase();
        if (data.phase() == EncounterStateMachine.Phase.WAITING
                && (mass.stateMachine().phase() == EncounterStateMachine.Phase.COMPLETED
                || mass.stateMachine().phase() == EncounterStateMachine.Phase.STILLED)) {
            // 1件を終わらせた殻を、次に窪地へ届いた由来物の遭遇へ再利用する。
            mass.rewindToWaiting(data.scaledMaxHealth());
        }
        if (data.phase() != mass.stateMachine().phase()) {
            // 戦闘中の遷移は実体側が先行し、共有台帳が追従する。静寂/完了はサービスが両方へ入れる。
            data.transition(mass.stateMachine().phase());
        }

        List<ServerPlayer> near = nearbyPlayers(level, PARTICIPANT_RANGE);
        boolean changedParticipants = false;
        if (data.phase() != EncounterStateMachine.Phase.COMPLETED && data.phase() != EncounterStateMachine.Phase.STILLED) {
            for (ServerPlayer player : near) {
                changedParticipants |= data.addParticipant(player.getUUID());
            }
        }
        if (changedParticipants) {
            rescaleHealth(mass, data);
        }
        if (mass.isAlive() && mass.getHealth() > 0.0F && mass.stateMachine().inCombat()) {
            data.savedHealth(mass.getHealth());
        }

        if (data.phase() == EncounterStateMachine.Phase.STILLED) {
            boolean anyNearby = !nearbyPlayers(level, EMPTY_RANGE).isEmpty();
            if (anyNearby) {
                data.emptySinceGameTime(-1L);
            } else if (data.emptySinceGameTime() < 0L) {
                data.emptySinceGameTime(gameTime);
            }
            boolean timedOut = data.exposedAtGameTime() > 0L && gameTime - data.exposedAtGameTime() >= EXPOSE_TIMEOUT_TICKS;
            boolean leftAlone = data.emptySinceGameTime() >= 0L && gameTime - data.emptySinceGameTime() >= EMPTY_REARM_TICKS;
            if (timedOut || leftAlone) {
                rearmEncounter(level, data, mass, gameTime);
            }
        }
    }

    private static List<ServerPlayer> nearbyPlayers(ServerLevel level, double range) {
        BlockPos anchor = hollowAnchor();
        if (anchor == null) {
            return List.of();
        }
        return level.getEntitiesOfClass(ServerPlayer.class, new AABB(anchor).inflate(range, 8.0D, range),
                player -> player.isAlive() && !player.isSpectator());
    }

    private static void rescaleHealth(MolderMassEntity mass, SmallEncounterData data) {
        float oldMax = Math.max(1.0F, data.scaledMaxHealth());
        float damageDone = Math.max(0.0F, oldMax - mass.getHealth());
        float newMax = scaledMaxHealth(data.participantCount());
        data.scaledMaxHealth(newMax);
        // 途中参加で与えた分の削りが癒えないよう、割合でなく削り済み量を保持する。
        applyScaledMaxHealth(mass, newMax, Math.max(1.0F, newMax - damageDone));
    }

    private static void applyScaledMaxHealth(MolderMassEntity mass, float maxHealth, float health) {
        if (mass.getAttribute(Attributes.MAX_HEALTH) != null) {
            mass.getAttribute(Attributes.MAX_HEALTH).setBaseValue(maxHealth);
        }
        if (health > 0.0F) {
            mass.setHealth(Math.min(maxHealth, health));
        } else {
            mass.setHealth(maxHealth);
        }
    }

    public static void onMassDamaged(MolderMassEntity mass, net.minecraft.world.damagesource.DamageSource source) {
        if (!(mass.level() instanceof ServerLevel level)) {
            return;
        }
        SmallEncounterData data = data(level.getServer());
        if (!mass.stateMachine().inCombat()) {
            return;
        }
        if (source.getEntity() instanceof ServerPlayer player) {
            if (data.addParticipant(player.getUUID())) {
                rescaleHealth(mass, data);
            }
        }
        if (mass.getHealth() > 0.0F) {
            data.savedHealth(mass.getHealth());
        }
    }

    public static void onMassStilled(MolderMassEntity mass) {
        if (!(mass.level() instanceof ServerLevel level)) {
            return;
        }
        SmallEncounterData data = data(level.getServer());
        long gameTime = level.getGameTime();
        mass.calmDown();
        data.transition(EncounterStateMachine.Phase.STILLED);
        data.exposedAtGameTime(gameTime);
        data.emptySinceGameTime(gameTime);
        exposeCore(level, data, mass);
        markPersonalUnfinished(level, data, "exposed");
        level.playSound(null, mass.blockPosition(), com.understory.sound.UnderstorySoundEvents.WORLD_REMNANT_WARP.get(), SoundSource.HOSTILE, 0.8F, 0.55F);
    }

    private static void rearmEncounter(ServerLevel level, SmallEncounterData data, MolderMassEntity mass, long gameTime) {
        lockCore(level, data);
        data.unfinished(true);
        data.transition(EncounterStateMachine.Phase.WAITING);
        data.exposedAtGameTime(0L);
        data.emptySinceGameTime(-1L);
        float max = scaledMaxHealth(data.participantCount());
        data.scaledMaxHealth(max);
        data.savedHealth(max);
        mass.rewindToWaiting(max);
        markPersonalUnfinished(level, data, "left");
    }

    public static void onLivingDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            rewindForPlayerDeath(player);
        }
    }

    /** 死亡=幕の巻き戻し。戦闘中の参加者が国次元で死んだ時だけHPと予備動作を戻す。 */
    public static void rewindForPlayerDeath(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null || !player.serverLevel().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return;
        }
        SmallEncounterData data = data(server);
        boolean combatPhase = data.phase() == EncounterStateMachine.Phase.WAITING
                || data.phase() == EncounterStateMachine.Phase.ENGAGED
                || data.phase() == EncounterStateMachine.Phase.WINDUP;
        if (!data.isParticipant(player.getUUID()) || !combatPhase) {
            return;
        }
        BlockPos anchor = hollowAnchor();
        if (anchor != null && player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(anchor)) > 24.0D * 24.0D) {
            return;
        }
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        MolderMassEntity mass = ensureMass(level, data);
        if (mass != null) {
            float max = scaledMaxHealth(data.participantCount());
            data.scaledMaxHealth(max);
            data.savedHealth(max);
            mass.rewindToWaiting(max);
            data.transition(EncounterStateMachine.Phase.WAITING);
        }
    }

    /** 露出した由来物の拾得確定。拾った側の種別に関係なく、その物を世界で終わらせた扱いにする。 */
    public static void onOriginPicked(ServerPlayer player, String placementId) {
        MinecraftServer server = player.getServer();
        SmallEncounterData data = data(server);
        boolean matches = data.phase() == EncounterStateMachine.Phase.STILLED
                && ((data.hasCoreDelivery() && placementId.equals(ContentPlacementIds.originDelivery(data.coreDeliveryId())))
                || (data.fallbackCore() && FALLBACK_PLACEMENT_ID.equals(placementId)));
        if (!matches) {
            return;
        }
        data.transition(EncounterStateMachine.Phase.COMPLETED);
        data.completedBy(player.getUUID());
        data.completedAtGameTime(player.serverLevel().getGameTime());
        data.unfinished(false);
        if (data.fallbackCore()) {
            data.markFallbackCompleted();
        }
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level != null) {
            MolderMassEntity mass = ensureMass(level, data);
            if (mass != null) {
                mass.complete();
            }
        }
        SmallEncounterPersonalRecords.writeCompleted(player, "stagnant_hollow", "reclaimed",
                data.fallbackCore(), false, data.coreDeliveryId(), player.serverLevel().getGameTime());
        markPersonalCompletedForParticipants(server, data, player.getUUID(), player.serverLevel().getGameTime());
        com.understory.measurement.MeasurementGameplayService.recordSmallEncounterCompleted(server, data.participants(), player);
    }

    /** 共有遭遇では、拾った本人以外の参加者の未完状態も閉じる。選択主と見届けた者は分けて残す。 */
    private static void markPersonalCompletedForParticipants(MinecraftServer server, SmallEncounterData data, UUID picker, long gameTime) {
        for (UUID participant : data.participants()) {
            if (participant.equals(picker)) {
                continue;
            }
            ServerPlayer participantPlayer = server.getPlayerList().getPlayer(participant);
            if (participantPlayer == null) {
                continue;
            }
            SmallEncounterPersonalRecords.writeCompleted(participantPlayer, "stagnant_hollow", "witnessed_end",
                    data.fallbackCore(), false, data.coreDeliveryId(), gameTime);
        }
    }

    private static void markPersonalUnfinished(ServerLevel level, SmallEncounterData data, String cause) {
        long gameTime = level.getGameTime();
        for (UUID participant : data.participants()) {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(participant);
            if (player != null) {
                markPersonalUnfinishedForPlayer(player, data, cause, gameTime);
            }
        }
    }

    /** 未完の頁1件分の個人層記録。検証用FakePlayerはPlayerListへ出ないため、この最小単位も直接検証する。 */
    public static void markPersonalUnfinishedForPlayer(ServerPlayer player, SmallEncounterData data, String cause, long gameTime) {
        SmallEncounterPersonalRecords.writeUnfinished(player, "stagnant_hollow", cause,
                data.fallbackCore(), false, data.coreDeliveryId(), gameTime);
        if ("left".equals(cause)) {
            com.understory.measurement.MeasurementGameplayService.recordSmallChoice(player, "left", null);
        }
    }

    private static void emitUnfinishedCompass(ServerLevel level, SmallEncounterData data) {
        if (!data.unfinished()) {
            return;
        }
        long gameTime = level.getGameTime();
        for (ServerPlayer player : level.players()) {
            emitUnfinishedCompassForPlayer(player, data, gameTime);
        }
    }

    /** 未完の頁を持つ1人へ没腐コンパスを再提示する。間引きは個人層の前回発火時刻で行う。 */
    public static boolean emitUnfinishedCompassForPlayer(ServerPlayer player, SmallEncounterData data, long gameTime) {
        com.understory.attachment.PlayerSmallEncounterState.EncounterRecord state =
                SmallEncounterPersonalRecords.recordFor(player, "stagnant_hollow");
        if (!state.unfinishedPage()
                || gameTime - Math.max(
                        state.lastSmallCompassGameTime(),
                        player.getData(UnderstoryAttachments.PLAYER_SMALL_ENCOUNTER.get()).lastSmallCompassGameTime()) < 200L) {
            return false;
        }
        SmallEncounterPersonalRecords.markCompassEmitted(player, "stagnant_hollow", gameTime);
        com.understory.nomi.NomiService.showStagnationCue(player, 7.0D);
        data.lastCompassGameTime(gameTime);
        return true;
    }

    /** HG-0106d：小遭遇の進行に必要な淀み行きmemoryをdegrade候補から外す。 */
    private static final com.understory.discard.DeliveryProtectionProbe DELIVERY_PROTECTION_PROBE = MolderMassService::isDeliveryMemoryProtected;

    public static void registerDeliveryProtection() {
        OriginDeliveryService.registerProtectionProbe(DELIVERY_PROTECTION_PROBE);
    }

    private static boolean isDeliveryMemoryProtected(MinecraftServer server, OriginDeliveryData.DeliveryRecord record) {
        if (!OriginDeliveryService.DESTINATION_STAGNATION.equals(record.destination)) {
            return false;
        }
        SmallEncounterData data = data(server);
        boolean activeCore = data.hasCoreDelivery()
                && data.coreDeliveryId().equals(record.id)
                && data.phase() != EncounterStateMachine.Phase.COMPLETED;
        return activeCore || isPickupLocked(server, record.placementId());
    }

    public static boolean isPickupLocked(MinecraftServer server, String placementId) {
        SmallEncounterData data = data(server);
        if (FALLBACK_PLACEMENT_ID.equals(placementId)) {
            return !(data.fallbackCore() && data.phase() == EncounterStateMachine.Phase.STILLED);
        }
        Optional<String> parsedDeliveryId = ContentPlacementIds.originDeliveryId(placementId);
        if (parsedDeliveryId.isEmpty()) {
            return false;
        }
        String deliveryId = parsedDeliveryId.orElseThrow();
        Optional<OriginDeliveryData.DeliveryRecord> record = OriginDeliveryService.deliveryData(server).recordMetadata(deliveryId);
        if (record.isEmpty() || !OriginDeliveryService.DESTINATION_STAGNATION.equals(record.get().destination)) {
            return false;
        }
        return !(data.hasCoreDelivery()
                && data.coreDeliveryId().equals(deliveryId)
                && data.phase() == EncounterStateMachine.Phase.STILLED);
    }

    private static void exposeCore(ServerLevel level, SmallEncounterData data, MolderMassEntity mass) {
        SalvageObjectEntity core = findCoreObject(level, data, true);
        if (core == null) {
            return;
        }
        ItemStack stack = core.carriedItem();
        stack.set(UnderstoryDataComponents.SMALL_ENCOUNTER_EXPOSED.get(), true);
        core.configure(core.placementId(), core.layer(), core.lorePageId(), core.targetUuid(), stack);
        // 配達時は窪地の周辺へ散らばるが、露出時は塊の縁へ一度だけ寄せて「中から出た」見え方にする。
        // mass半幅0.675とcore半幅0.325を超える距離へ置く——近すぎると身体へ食い込み、
        // 押し返す塊の外へ出られず接触拾得しにくい。
        core.setPos(mass.getX() + 1.3D, mass.getY() + 0.25D, mass.getZ() + 0.3D);
    }

    private static void lockCore(ServerLevel level, SmallEncounterData data) {
        SalvageObjectEntity core = findCoreObject(level, data, false);
        if (core == null) {
            return;
        }
        ItemStack stack = core.carriedItem();
        stack.remove(UnderstoryDataComponents.SMALL_ENCOUNTER_EXPOSED.get());
        core.configure(core.placementId(), core.layer(), core.lorePageId(), core.targetUuid(), stack);
    }

    private static void discardFallbackCoreObjects(ServerLevel level) {
        BlockPos anchor = hollowAnchor();
        if (anchor == null) {
            return;
        }
        for (SalvageObjectEntity object : level.getEntitiesOfClass(SalvageObjectEntity.class,
                new AABB(anchor).inflate(10.0D, 8.0D, 10.0D),
                entity -> FALLBACK_PLACEMENT_ID.equals(entity.placementId()) && !entity.isRemoved())) {
            object.discard();
        }
    }

    private static SalvageObjectEntity findCoreObject(ServerLevel level, SmallEncounterData data, boolean createFallback) {
        BlockPos anchor = hollowAnchor();
        if (anchor == null) {
            return null;
        }
        String placementId = data.hasCoreDelivery()
                ? ContentPlacementIds.originDelivery(data.coreDeliveryId())
                : data.fallbackCore() ? FALLBACK_PLACEMENT_ID : "";
        if (placementId.isEmpty()) {
            return null;
        }
        if (data.hasCoreDelivery()) {
            OriginDeliveryService.syncNow(level.getServer());
        }
        List<SalvageObjectEntity> objects = level.getEntitiesOfClass(SalvageObjectEntity.class, new AABB(anchor).inflate(10.0D, 8.0D, 10.0D),
                entity -> placementId.equals(entity.placementId()) && !entity.isRemoved());
        if (!objects.isEmpty()) {
            // チャンク読み込みの窄みで検索が空を返したtickに生成が走ると、
            // 同じ配置の実体が同一座標へ積み上がる（E2E実機で282個を確認）。
            // 重複個体は露出componentを持たないので、拾っても遭遇完了が発火せず、
            // 配置台帳だけがtakenになってworldが永続softlockへ落ちる。
            // 見え始めた時点で必ず1個へ収束させる（molder mass本体と同型）。
            // 露出componentを持つ個体を優先して残す——露出中に誤って露出個体を畳むと、
            // 拾っても完了が発火しない個体だけが残りその場の静寂が無駄になる。
            SalvageObjectEntity keep = objects.get(0);
            for (SalvageObjectEntity candidate : objects) {
                if (candidate.carriedItem().has(UnderstoryDataComponents.SMALL_ENCOUNTER_EXPOSED.get())) {
                    keep = candidate;
                    break;
                }
            }
            for (SalvageObjectEntity duplicate : objects) {
                if (duplicate != keep) {
                    duplicate.discard();
                }
            }
            return keep;
        }
        if (!createFallback || !data.fallbackCore()) {
            return null;
        }
        if (data.phase() != EncounterStateMachine.Phase.WAITING) {
            // 戦闘/静寂の途中では生成しない。再読込の窄みで検索が空を返した静寂中に
            // 露出印のない個体が生まれると、それを拾っても遭遇完了が発火せず台帳だけが
            // takenになるsoftlockへ戻る（Issue #600 Devin Review指摘）。
            // 途中で失われた場合は既存の再武装cycleがWAITINGへ戻し、そこで作り直される。
            return null;
        }
        BlockPos pos = surfacePosition(level, anchor);
        if (!level.isLoaded(pos)) {
            // 未読込チャンクでは実体検索が必ず空になる。ここで代替生成すると、
            // 後から読み込まれた永続実体と二重化する。massと同じく読込済みを要求する。
            return null;
        }
        ItemStack fallback = fallbackOriginStack();
        fallback.set(UnderstoryDataComponents.SALVAGE_OBJECT.get(), new SalvageObjectData(
                FALLBACK_PLACEMENT_ID, SalvageObjectData.SHARED_ORIGIN, Optional.empty(), Optional.empty()));
        SalvageObjectEntity entity = new SalvageObjectEntity(com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), level);
        entity.setPos(pos.getX() + 0.5D, pos.getY() + 0.18D, pos.getZ() + 0.5D);
        entity.configure(FALLBACK_PLACEMENT_ID, SalvageObjectData.SHARED_ORIGIN, Optional.empty(), Optional.empty(), fallback);
        if (!level.addFreshEntity(entity)) {
            return null;
        }
        ContentPlacementService.placementData(level.getServer()).markMaterializedAt(
                FALLBACK_PLACEMENT_ID, ContentPlacementService.PLACEMENT_SCHEMA_VERSION, pos.asLong());
        return entity;
    }

    public static ItemStack fallbackOriginStack() {
        ItemStack stack = new ItemStack(Items.IRON_HOE);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("たねまき"));
        stack.set(UnderstoryDataComponents.ORIGIN.get(), new OriginData(
                Optional.empty(), "", "現実", "origin_object", "柄に『たねまき』と刻まれた鍬。畑には届かなかった。"));
        return stack;
    }

    public static BlockPos hollowAnchor() {
        ReefLayoutDefinition reef = UnderstoryContentManager.reefLayout(DRIFT_BEACH);
        if (reef == null) {
            return null;
        }
        LayoutAnchor anchor = reef.anchor("stagnant_hollow");
        if (anchor == null) {
            return null;
        }
        return new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z());
    }

    private static BlockPos surfacePosition(ServerLevel level, BlockPos base) {
        level.getChunkSource().getChunk(base.getX() >> 4, base.getZ() >> 4, true);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, base.getX(), base.getZ()) + 1;
        return new BlockPos(base.getX(), y, base.getZ());
    }
}
