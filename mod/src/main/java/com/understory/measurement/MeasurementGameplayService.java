package com.understory.measurement;

import com.google.gson.JsonObject;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.PlayerMeasurementState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.chapter.ChapterProgressData;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.discard.DiscardSiteService;
import com.understory.encounter.MoonWolfData;
import com.understory.encounter.MoonWolfEntity;
import com.understory.encounter.MoonWolfService;
import com.understory.encounter.UnreadShipEncounterService;
import com.understory.foreign.ForeignChunkService;
import com.understory.foreign.ForeignWorldData;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryItems;
import com.understory.molder.MolderEconomyService;
import com.understory.salvage.ContentPlacementIds;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.trashbin.InvitationTriggerEvent;
import com.understory.trashbin.L1TrashBinBlockEntity;
import com.understory.trashbin.L2TrashBinBlockEntity;
import com.understory.village.LighthouseKeeperService;
import com.understory.world.SharedWorldStateData;
import com.understory.world.ZoneResolver;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.PlayLevelSoundEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** HG-0107b/d：domain hookを計測語彙へ写す薄いadapter。measurement無効時は添付stateも読み書きしない。 */
public final class MeasurementGameplayService {
    private static final Map<UUID, String> PENDING_RESPAWN_POINTS = new HashMap<>();
    private static final Map<UUID, Set<String>> PRIMED_FOREIGN_SITES = new HashMap<>();
    private static final Map<UUID, Long> PRIMED_FOREIGN_STRUCTURE_VERSIONS = new HashMap<>();
    private static final Map<UUID, Map<String, Integer>> ANCHOR_DWELL_TICKS = new HashMap<>();
    private static final Map<UUID, Integer> FIRST_VIEW_DWELL_TICKS = new HashMap<>();
    private static final Set<UUID> FIRST_VIEW_MOMENT_RETRY = new HashSet<>();
    private static final Map<UUID, Integer> RETURN_BIN_DWELL_TICKS = new HashMap<>();

    private static final double FIRST_VIEW_DISTANCE = 14.0D;
    private static final double FIRST_VIEW_MIN_DOT = 0.72D;
    private static final int FIRST_VIEW_REQUIRED_TICKS = 40;
    private static final double RETURN_BIN_DISTANCE = 8.0D;
    private static final double RETURN_BIN_MIN_DOT = 0.72D;
    private static final int RETURN_BIN_REQUIRED_TICKS = 40;
    private static final double WOLF_SIGHT_DISTANCE = 28.0D;
    private static final double WOLF_SIGHT_MIN_DOT = 0.45D;
    private static final double RESCUED_KEEPER_OBSERVE_DISTANCE = 10.0D;
    private static final double LETTER_OFFICE_OBSERVE_DISTANCE = 10.0D;

    private MeasurementGameplayService() {
    }

    /**
     * HG-0109d：server側sound発火の計測。client到達echo（se.fired）とwall時刻で照合し、
     * 音の到達遅延を測る。audible範囲は概算64block——照合は1〜2人の検証playtest前提であり、
     * 範囲外のechoは音種別と時刻近接で除外できる（scripts/align_sound_events.py）。
     */
    private static final double SOUND_AUDIBLE_RANGE = 64.0D;

    public static void onPlayLevelSoundAtEntity(PlayLevelSoundEvent.AtEntity event) {
        if (!(event.getLevel() instanceof ServerLevel level) || event.getEntity() == null) {
            return;
        }
        recordServerSound(level, BuiltInRegistries.SOUND_EVENT.getKey(event.getSound().value()), event.getEntity().position());
    }

    public static void onPlayLevelSoundAtPosition(PlayLevelSoundEvent.AtPosition event) {
        if (!(event.getLevel() instanceof ServerLevel level) || event.getPosition() == null) {
            return;
        }
        recordServerSound(level, BuiltInRegistries.SOUND_EVENT.getKey(event.getSound().value()), event.getPosition());
    }

    private static void recordServerSound(ServerLevel level, ResourceLocation soundId, Vec3 position) {
        if (soundId == null || !"understory".equals(soundId.getNamespace())) {
            return;
        }
        for (ServerPlayer player : level.players()) {
            if (player.position().distanceTo(position) <= SOUND_AUDIBLE_RANGE) {
                recordServerSoundForPlayer(player, soundId);
            }
        }
    }

    /** entity追随などで実再生対象が1人へ確定している音のserver発火。距離概算を重ねて掛けない。 */
    public static void recordServerSoundForPlayer(ServerPlayer player, ResourceLocation soundId) {
        if (soundId == null || !"understory".equals(soundId.getNamespace())) {
            return;
        }
        MeasurementContent.SoundEntry sound = MeasurementContent.soundEntry(soundId.toString()).orElse(null);
        MeasurementService service = measurement(player);
        if (sound == null || service == null || !service.isActive()) {
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("sound_id", soundId.toString());
        data.addProperty("layer", sound.layer());
        service.emit(player, MeasurementEvents.SE_SERVER_FIRED, data);
    }


    public static void recordTransferEnter(ServerPlayer player, String route, String ownerRelation, ResourceKey<Level> from) {
        MeasurementService service = measurement(player);
        if (service == null) {
            return;
        }
        if (!service.hasRecordedEvent(player, MeasurementEvents.SESSION_START)) {
            JsonObject start = new JsonObject();
            start.addProperty("route", route);
            service.emit(player, MeasurementEvents.SESSION_START, start);
        }
        JsonObject data = new JsonObject();
        data.addProperty("route", route);
        data.addProperty("from", dimensionName(from));
        data.addProperty("to", dimensionName(player.level().dimension()));
        if (ownerRelation != null) {
            data.addProperty("owner_relation", ownerRelation);
        }
        service.emit(player, MeasurementEvents.TRANSIT_ENTER, data);
        if ("dustbin_self".equals(route)) {
            fireMomentsForHook(player, "transit_enter_dustbin_self");
        }
    }

    public static void recordTransferExit(ServerPlayer player, String route, String deviceType, ResourceKey<Level> from) {
        recordTransferExit(player, route, deviceType, from, null);
    }

    public static void recordTransferExit(ServerPlayer player, String route, String deviceType, ResourceKey<Level> from, String ownerRelation) {
        MeasurementService service = measurement(player);
        if (service == null) {
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("route", route);
        data.addProperty("device_type", deviceType);
        data.addProperty("from", dimensionName(from));
        data.addProperty("to", dimensionName(player.level().dimension()));
        if (ownerRelation != null) {
            data.addProperty("owner_relation", ownerRelation);
        }
        service.emit(player, MeasurementEvents.TRANSIT_EXIT, data);
    }

    public static void recordRespawnPoint(ServerPlayer player, String point) {
        recordRespawnPoint(player, point, null);
    }

    public static void recordRespawnPoint(ServerPlayer player, String point, net.minecraft.core.BlockPos arrival) {
        MeasurementService service = measurement(player);
        if (service == null) {
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("point", point);
        if (arrival != null) {
            data.addProperty("target_x", arrival.getX());
            data.addProperty("target_y", arrival.getY());
            data.addProperty("target_z", arrival.getZ());
        }
        if (service.emit(player, MeasurementEvents.RESPAWN_POINT, data)) {
            PENDING_RESPAWN_POINTS.put(player.getUUID(), point);
        }
    }

    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        String point = PENDING_RESPAWN_POINTS.remove(player.getUUID());
        if (point == null || !player.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return;
        }
        ResourceKey<Level> from = player.getLastDeathLocation().map(location -> location.dimension()).orElse(null);
        recordTransferEnter(player, "respawn", "none", from);
    }

    public static void recordPlayerDeath(ServerPlayer player, DamageSource source) {
        MeasurementService service = measurement(player);
        if (service == null) {
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("cause", source == null ? "unknown" : source.getMsgId());
        data.addProperty("molder_degree", MolderEconomyService.degree(player));
        Entity killerEntity = source == null ? null : source.getEntity();
        if (killerEntity instanceof ServerPlayer killerPlayer) {
            data.addProperty("killer", service.pseudonymousId(killerPlayer.getUUID()));
            data.addProperty("killer_kind", "player");
        } else if (killerEntity != null) {
            data.addProperty("killer", BuiltInRegistries.ENTITY_TYPE.getKey(killerEntity.getType()).toString());
            data.addProperty("killer_kind", "entity");
        } else {
            data.addProperty("killer", "none");
            data.addProperty("killer_kind", "none");
        }
        service.emit(player, MeasurementEvents.PLAYER_DEATH, data);
    }


    private static final Set<String> MOLDER_CAUSES = Set.of(
            "death", "idle", "rescue", "bind", "contribution", "village");
    private static final Set<String> IDLE_INTERVALS = Set.of("7d", "5d", "3d");

    /** cause付き没腐度変化。deltaは名目値、actual_delta/clamped_total_deltaでclampを偽装しない。 */
    public static void recordMolderValue(ServerPlayer player, int beforeValue, int value, int nominalDelta,
                                         String cause, Integer clampedTotalDelta) {
        MeasurementService service = measurement(player);
        if (service == null || cause == null || !MOLDER_CAUSES.contains(cause)) {
            return;
        }
        int actualDelta = value - beforeValue;
        JsonObject data = new JsonObject();
        data.addProperty("value", value);
        data.addProperty("before_value", beforeValue);
        data.addProperty("delta", nominalDelta);
        data.addProperty("actual_delta", actualDelta);
        data.addProperty("cause", cause);
        data.addProperty("clamped", actualDelta != nominalDelta);
        if (clampedTotalDelta != null) {
            data.addProperty("clamped_total_delta", clampedTotalDelta.intValue());
        }
        service.emit(player, MeasurementEvents.MOLDER_VALUE, data);
    }

    /** 閾値3/5/8を跨いだ時だけ、実装が存在する効果の真の適用・解除・強さ変更を記録する。 */
    public static void recordMolderEffects(ServerPlayer player, int beforeValue, int value) {
        MeasurementService service = measurement(player);
        if (service == null || beforeValue == value) {
            return;
        }
        if (value > beforeValue) {
            for (int threshold : new int[]{3, 5, 8}) {
                if (beforeValue < threshold && value >= threshold) {
                    emitMolderThresholdEffects(service, player, threshold, value, "up");
                }
            }
            return;
        }
        for (int threshold : new int[]{8, 5, 3}) {
            if (beforeValue >= threshold && value < threshold) {
                emitMolderThresholdEffects(service, player, threshold, value, "down");
            }
        }
    }

    private static void emitMolderThresholdEffects(MeasurementService service, ServerPlayer player, int threshold,
                                                   int value, String direction) {
        boolean up = "up".equals(direction);
        int beforeAtBoundary = up ? threshold - 1 : threshold;
        int afterAtBoundary = up ? threshold : threshold - 1;
        emitEnemyStrengthEffect(service, player, threshold, value, direction, beforeAtBoundary, afterAtBoundary);
        emitBooleanMolderEffect(service, player, threshold, value, direction, beforeAtBoundary, afterAtBoundary,
                "resident_alert", "nearby_residents", degree -> degree >= 5);
        emitNumericMolderEffect(service, player, threshold, value, direction, beforeAtBoundary, afterAtBoundary,
                "decay", "portable_items", "decay_rate_percent", MolderEconomyService::portableDecayRatePercent);
        emitNumericMolderEffect(service, player, threshold, value, direction, beforeAtBoundary, afterAtBoundary,
                "discard_distortion", "own_discard_site", "particle_count", MolderEconomyService::discardDistortionParticleCount);
        emitBooleanMolderEffect(service, player, threshold, value, direction, beforeAtBoundary, afterAtBoundary,
                "resident_hostility", "reef_resident_pick", degree -> degree >= 8);
    }

    private static void emitEnemyStrengthEffect(MeasurementService service, ServerPlayer player, int threshold, int value,
                                                String direction, int beforeDegree, int afterDegree) {
        boolean beforeActive = beforeDegree >= 3;
        boolean afterActive = afterDegree >= 3;
        double beforeHp = MolderEconomyService.hpCoefficient(beforeDegree);
        double afterHp = MolderEconomyService.hpCoefficient(afterDegree);
        double beforeDamage = MolderEconomyService.damageCoefficient(beforeDegree);
        double afterDamage = MolderEconomyService.damageCoefficient(afterDegree);
        double beforeScrapRange = MolderEconomyService.scrapSpiritApproachRangeMultiplier(beforeDegree);
        double afterScrapRange = MolderEconomyService.scrapSpiritApproachRangeMultiplier(afterDegree);
        float beforeBeastDamage = MolderEconomyService.waitingBeastChargeDamageBonus(beforeDegree);
        float afterBeastDamage = MolderEconomyService.waitingBeastChargeDamageBonus(afterDegree);
        double beforeBeastSpeed = MolderEconomyService.waitingBeastSpeedFactor(beforeDegree);
        double afterBeastSpeed = MolderEconomyService.waitingBeastSpeedFactor(afterDegree);
        if (beforeActive == afterActive && beforeHp == afterHp && beforeDamage == afterDamage
                && beforeScrapRange == afterScrapRange && beforeBeastDamage == afterBeastDamage
                && beforeBeastSpeed == afterBeastSpeed) {
            return;
        }
        String action = effectAction(beforeActive, afterActive);
        JsonObject data = molderEffectData(threshold, value, direction, action, "enemy_strength", "combat");
        data.addProperty("hp_coefficient_before", beforeHp);
        data.addProperty("hp_coefficient_after", afterHp);
        data.addProperty("damage_coefficient_before", beforeDamage);
        data.addProperty("damage_coefficient_after", afterDamage);
        data.addProperty("scrap_spirit_approach_range_multiplier_before", beforeScrapRange);
        data.addProperty("scrap_spirit_approach_range_multiplier_after", afterScrapRange);
        data.addProperty("waiting_beast_charge_damage_bonus_before", beforeBeastDamage);
        data.addProperty("waiting_beast_charge_damage_bonus_after", afterBeastDamage);
        data.addProperty("waiting_beast_speed_factor_before", beforeBeastSpeed);
        data.addProperty("waiting_beast_speed_factor_after", afterBeastSpeed);
        service.emit(player, MeasurementEvents.MOLDER_EFFECT, data);
    }

    private static void emitBooleanMolderEffect(MeasurementService service, ServerPlayer player, int threshold, int value,
                                                String direction, int beforeDegree, int afterDegree,
                                                String effectType, String scope, java.util.function.IntPredicate active) {
        boolean beforeActive = active.test(beforeDegree);
        boolean afterActive = active.test(afterDegree);
        if (beforeActive == afterActive) {
            return;
        }
        service.emit(player, MeasurementEvents.MOLDER_EFFECT,
                molderEffectData(threshold, value, direction, effectAction(beforeActive, afterActive), effectType, scope));
    }

    private static void emitNumericMolderEffect(MeasurementService service, ServerPlayer player, int threshold, int value,
                                                String direction, int beforeDegree, int afterDegree,
                                                String effectType, String scope, String valueKey,
                                                java.util.function.IntUnaryOperator configValue) {
        int beforeValue = configValue.applyAsInt(beforeDegree);
        int afterValue = configValue.applyAsInt(afterDegree);
        if (beforeValue == afterValue) {
            return;
        }
        String action = effectAction(beforeValue != 0, afterValue != 0);
        JsonObject data = molderEffectData(threshold, value, direction, action, effectType, scope);
        data.addProperty(valueKey + "_before", beforeValue);
        data.addProperty(valueKey + "_after", afterValue);
        service.emit(player, MeasurementEvents.MOLDER_EFFECT, data);
    }

    private static String effectAction(boolean beforeActive, boolean afterActive) {
        if (!beforeActive && afterActive) {
            return "applied";
        }
        if (beforeActive && !afterActive) {
            return "removed";
        }
        return "changed";
    }

    private static JsonObject molderEffectData(int threshold, int value, String direction, String action,
                                               String effectType, String scope) {
        JsonObject data = new JsonObject();
        data.addProperty("band", MolderEconomyService.stageName(value));
        data.addProperty("effect_type", effectType);
        data.addProperty("scope", scope);
        data.addProperty("direction", direction);
        data.addProperty("action", action);
        data.addProperty("threshold", threshold);
        return data;
    }

    /** 放置逓増の絶対閾値を、正典の前回tickからの間隔labelへ写す。 */
    public static void recordIdleTick(ServerPlayer player, String interval, int absenceDays) {
        MeasurementService service = measurement(player);
        if (service == null || !IDLE_INTERVALS.contains(interval)) {
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("interval", interval);
        data.addProperty("absence_days", Math.max(0, absenceDays));
        service.emit(player, MeasurementEvents.IDLE_TICK, data);
    }

    /** 携行品没腐化が実際に適用されたitem種別だけを出す。確率ロール非発火や適用0件は出さない。 */
    public static void recordItemDecay(ServerPlayer player, Map<String, Integer> decayedByItem, int ratePercent, String cause) {
        MeasurementService service = measurement(player);
        if (service == null || decayedByItem == null || decayedByItem.isEmpty()) {
            return;
        }
        for (Map.Entry<String, Integer> entry : decayedByItem.entrySet()) {
            if (entry.getValue() == null || entry.getValue() <= 0) {
                continue;
            }
            JsonObject data = new JsonObject();
            data.addProperty("item_id", entry.getKey());
            data.addProperty("count", entry.getValue().intValue());
            data.addProperty("decay_rate_percent", Math.max(0, ratePercent));
            data.addProperty("cause", cause == null ? "unknown" : cause);
            service.emit(player, MeasurementEvents.ITEM_DECAY, data);
        }
    }

    public static void onInvitationTrigger(InvitationTriggerEvent event) {
        if (!(event.player() instanceof ServerPlayer player)) {
            return;
        }
        String route = switch (event.type()) {
            case PRIMARY_ORIGIN_OBJECT -> "named_first_insert";
            case FALLBACK_ACCUMULATED_COUNT -> "cumulative_64";
        };
        recordInviteFired(player, route);
    }

    public static void recordForeignDirectInvite(ServerPlayer player) {
        recordInviteFired(player, "foreign_direct");
    }

    /** NAV-01の迷子発火確定点。`zone` は共通fieldが現在地を示し、`zone_id` は発火した区画を保持する。 */
    public static void recordNavigationLostStart(ServerPlayer player, String zoneId, String triggerType, int zoneFireCount) {
        MeasurementService service = measurement(player);
        if (service == null || !validLostEventFields(zoneId, triggerType)) {
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("trigger_type", triggerType);
        data.addProperty("zone_id", zoneId);
        data.addProperty("zone_fire_count", Math.max(0, zoneFireCount));
        service.emit(player, MeasurementEvents.NAVIGATION_LOST_START, data);
    }

    /** 主線復帰の確定点。durationは発火から復帰までのgame timeで、active pauseの影響を受けない。 */
    public static void recordNavigationLostRecover(ServerPlayer player, String zoneId, String triggerType, String via,
                                                   long durationTicks, int zoneFireCount) {
        MeasurementService service = measurement(player);
        if (service == null || !validLostEventFields(zoneId, triggerType) || via == null || via.isEmpty()) {
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("trigger_type", triggerType);
        data.addProperty("zone_id", zoneId);
        data.addProperty("via", via);
        addDuration(data, durationTicks);
        data.addProperty("zone_fire_count", Math.max(0, zoneFireCount));
        service.emit(player, MeasurementEvents.NAVIGATION_LOST_RECOVER, data);
    }

    /** 最終段へ入った確定点。270秒経過と同一zone2回目を排他でなく独立した根拠として残す。 */
    public static void recordNavigationLostFinalStage(ServerPlayer player, String zoneId, String triggerType,
                                                      long durationTicks, int zoneFireCount,
                                                      boolean elapsedThreshold, boolean sameZoneSecond,
                                                      long thresholdTicks) {
        MeasurementService service = measurement(player);
        if (service == null || !validLostEventFields(zoneId, triggerType)) {
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("trigger_type", triggerType);
        data.addProperty("zone_id", zoneId);
        addDuration(data, durationTicks);
        data.addProperty("zone_fire_count", Math.max(0, zoneFireCount));
        data.addProperty("elapsed_threshold", elapsedThreshold);
        data.addProperty("same_zone_second", sameZoneSecond);
        data.addProperty("threshold_ticks", Math.max(0L, thresholdTicks));
        service.emit(player, MeasurementEvents.NAVIGATION_LOST_FINAL_STAGE, data);
    }

    private static boolean validLostEventFields(String zoneId, String triggerType) {
        return zoneId != null && !zoneId.isEmpty()
                && ("dwell_90s".equals(triggerType) || "loop_silt".equals(triggerType));
    }

    private static void addDuration(JsonObject data, long durationTicks) {
        long safeTicks = Math.max(0L, durationTicks);
        data.addProperty("duration_ticks", safeTicks);
        data.addProperty("duration_ms", safeTicks * 50L);
    }

    /** 共有異物では、gameplayの発見者追加成功点そのものが視認proxyの正本。 */
    public static void recordSharedForeignDiscovered(ServerPlayer player, ForeignWorldData.ForeignSite site) {
        MeasurementService service = measurement(player);
        if (service == null || site.owner != null) {
            return;
        }
        PlayerMeasurementState state = player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get());
        if (state.foreignDiscoveries().contains(site.id)) {
            return;
        }
        BlockPos center = site.centerPos();
        String basis = ForeignChunkService.isForeignContactRange(player, center) ? "contact" : "proximity_proxy";
        if (emitForeignDiscovery(service, player, site, center, basis)) {
            player.setData(UnderstoryAttachments.PLAYER_MEASUREMENT.get(), state.withForeignDiscovery(site.id));
        }
    }

    /** 正式な自分の捨て場の生成確定点。呼び出し側はshared割当と個別flagの更新を終えている。 */
    public static void recordDiscardGenerated(ServerPlayer player, DiscardSiteService.GenerationResult result) {
        MeasurementService service = measurement(player);
        if (service == null || result == null) {
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("zone", "own_discard_site");
        data.addProperty("owner_kind", "self");
        JsonObject sitePos = new JsonObject();
        sitePos.addProperty("x", result.position().getX());
        sitePos.addProperty("y", result.position().getY());
        sitePos.addProperty("z", result.position().getZ());
        data.add("site_pos", sitePos);
        service.emit(player, MeasurementEvents.DISCARD_GENERATED, data);
    }

    /**
     * SalvagePickupService.tryPickup の成功確定点。
     * #251 の inspect.lore server proxyも同じ成功点を参照し、client echoとのdedupは #251 側で行う。
     */
    public static void recordItemPickup(ServerPlayer player, SalvageObjectEntity entity, ItemStack stack, OriginData origin) {
        MeasurementService service = measurement(player);
        if (service == null || entity == null || stack == null || stack.isEmpty()) {
            return;
        }
        String placementId = entity.placementId();
        MeasurementContent.PickupEntry mapped = MeasurementContent.pickupEntry(placementId).orElse(null);
        String category = mapped != null ? mapped.category() : MeasurementContent.fallbackPickupCategory(placementId);
        String locationId = mapped != null ? mapped.locationId() : ZoneResolver.resolve(player);
        boolean ownDiscard = ContentPlacementIds.isDiscardObject(placementId)
                && origin != null
                && origin.ownerUuid().map(player.getUUID()::equals).orElse(false);

        JsonObject data = new JsonObject();
        data.addProperty("item_id", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        data.addProperty("category", category);
        data.addProperty("location_id", locationId);
        data.addProperty("own_discard", ownDiscard);
        service.emit(player, MeasurementEvents.ITEM_PICKUP, data);
        if (origin != null) {
            String owner = origin.ownerUuid().map(player.getUUID()::equals).orElse(false) ? "self" : "other";
            service.emitInspectLore(player, BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), owner, "server_pickup_proxy");
        }

        if (ownDiscard) {
            JsonObject repick = new JsonObject();
            repick.addProperty("item_id", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
            repick.addProperty("origin_match", "owner_uuid");
            repick.addProperty("origin_type", origin.originType());
            service.emit(player, MeasurementEvents.DISCARD_REPICK, repick);
        }

        for (MeasurementContent.MomentTrigger trigger : MeasurementContent.domainHook("pickup_placement")) {
            if (placementId.equals(trigger.placementId())) {
                fireMoment(player, trigger.momentId());
            }
        }
    }

    /** 序章小選択の確定点。leftは残す/置いていく確定、repickedは自分の物の拾得確定、namedはノミ命名確定。 */
    public static void recordSmallChoice(ServerPlayer player, String kind, ItemStack stack) {
        MeasurementService service = measurement(player);
        if (service == null || !Set.of("left", "repicked", "named").contains(kind)) {
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("kind", kind);
        if (stack != null && !stack.isEmpty()) {
            data.addProperty("item_id", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
        }
        service.emit(player, MeasurementEvents.CHOICE_SMALL, data);
        fireMomentsForHook(player, "prologue_small_choice_recorded");
    }

    public static void recordNomiFirstMet(ServerPlayer player) {
        fireMomentsForHook(player, "nomi_first_met");
    }

    public static void recordMoonRootOpened(ServerPlayer player) {
        fireMomentsForHook(player, "moon_root_opened");
    }

    public static void recordMoonViewingElderInteracted(ServerPlayer player) {
        fireMomentsForHook(player, "moon_viewing_elder_interacted");
    }

    public static void recordInvitationPostOpened(ServerPlayer player, L1TrashBinBlockEntity bin) {
        if (bin == null) {
            return;
        }
        for (int slot = 0; slot < bin.getContainerSize(); slot++) {
            if (bin.getItem(slot).is(UnderstoryItems.INVITATION_CARD.get())) {
                fireMomentsForHook(player, "invitation_post_opened");
                return;
            }
        }
    }

    /** 綴じ画面open。read_only表示はdeliberation開始時刻へ使わず、選択可能な初回openだけを保持する。 */
    public static void recordUiBindOpen(ServerPlayer player, boolean canChoose, int fragmentCount, int fragmentTotal) {
        MeasurementService service = measurement(player);
        if (service == null) {
            return;
        }
        JsonObject event = new JsonObject();
        long openInstance = service.noteUiBindOpen(player, !canChoose);
        if (openInstance <= 0L) {
            return;
        }
        event.addProperty("open_instance", openInstance);
        event.addProperty("read_only", !canChoose);
        event.addProperty("fragment_count", fragmentCount);
        event.addProperty("fragment_total", fragmentTotal);
        if (!service.emit(player, MeasurementEvents.UI_BIND_OPEN, event)) {
            return;
        }
        if (canChoose) {
            PlayerMeasurementState state = player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get());
            if (!state.uiBindOpen()) {
                player.setData(UnderstoryAttachments.PLAYER_MEASUREMENT.get(), state.openUiBind(System.currentTimeMillis()));
            }
        }
    }

    public static void recordChoiceEnding(ServerPlayer player, String choiceId, java.util.List<String> schemaChoiceOrder, String momentHook) {
        MeasurementService service = measurement(player);
        if (service == null || choiceId == null || choiceId.isEmpty()) {
            return;
        }
        PlayerMeasurementState state = player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get());
        long deliberationMs = state.uiBindOpenedWallMs() > 0L
                ? Math.max(0L, System.currentTimeMillis() - state.uiBindOpenedWallMs()) : 0L;
        JsonObject event = new JsonObject();
        // A/Bはschemaの選択肢順で読み替える。章IDやenumではなく宣言順が正本。
        int choiceIndex = schemaChoiceOrder == null ? -1 : schemaChoiceOrder.indexOf(choiceId);
        event.addProperty("choice", choiceIndex == 0 ? "A" : choiceIndex == 1 ? "B" : choiceId);
        event.addProperty("internal_choice", choiceId);
        event.addProperty("deliberation_ms", deliberationMs);
        service.emit(player, MeasurementEvents.CHOICE_ENDING, event);
        player.setData(UnderstoryAttachments.PLAYER_MEASUREMENT.get(), state.closeUiBind());
        if (momentHook != null && !momentHook.isEmpty()) {
            fireMomentsForHook(player, momentHook);
        }
    }

    /** binder/witnessの個別record確定。markPersonalRecordが再適用されても、初回確定だけを出す。 */
    public static void recordChapterClear(ServerPlayer player, String role, boolean firstPersonalRecord, String chapterId) {
        MeasurementService service = measurement(player);
        if (service == null || !firstPersonalRecord) {
            return;
        }
        JsonObject event = new JsonObject();
        event.addProperty("chapter", chapterId);
        event.addProperty("role", role);
        service.emit(player, MeasurementEvents.CHAPTER_CLEAR, event);
    }

    public static void recordEndingFirstBind(MinecraftServer server, ServerPlayer binder, Collection<ServerPlayer> recipients, String chapterId) {
        MeasurementService service = measurement(server);
        if (service == null || binder == null) {
            return;
        }
        JsonObject event = new JsonObject();
        event.addProperty("winner_id", service.pseudonymousId(binder.getUUID()));
        event.addProperty("chapter", chapterId);
        service.emitShared(List.copyOf(recipients), MeasurementEvents.ENDING_FIRST_BIND, event);
    }

    public static void recordSequenceStep(MinecraftServer server, Collection<ServerPlayer> recipients, String stepId) {
        MeasurementService service = measurement(server);
        if (service == null || recipients == null || recipients.isEmpty()) {
            return;
        }
        JsonObject event = new JsonObject();
        event.addProperty("step_id", stepId);
        service.emitShared(List.copyOf(recipients), MeasurementEvents.SEQUENCE_STEP, event);
    }

    /** 予告頁のようにplayerごとに別時刻で交付される段階はshared複写しない。 */
    public static void recordSequenceStep(ServerPlayer player, String stepId) {
        MeasurementService service = measurement(player);
        if (service == null) {
            return;
        }
        JsonObject event = new JsonObject();
        event.addProperty("step_id", stepId);
        service.emit(player, MeasurementEvents.SEQUENCE_STEP, event);
    }

    public static void fireMomentsForPlayers(Collection<ServerPlayer> recipients, String hook) {
        if (recipients == null) {
            return;
        }
        for (ServerPlayer recipient : recipients) {
            fireMomentsForHook(recipient, hook);
        }
    }

    /** 自分の捨て場が増築段へ育った後、所有者がその区画を見たproxy。発火済みはpersisted momentが止める。 */
    public static void evaluateDiscardSiteGrowthSeen(ServerPlayer player) {
        MeasurementService service = measurement(player);
        if (service == null || !player.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return;
        }
        PlayerDiscards discards = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        if (!discards.discardSiteGenerated() || discards.expansionStage() < 2) {
            return;
        }
        Long packed = DiscardSiteService.sharedData(player.getServer()).discardSiteAssignments().get(player.getUUID());
        if (packed == null) {
            return;
        }
        BlockPos center = BlockPos.of(packed);
        Vec3 target = Vec3.atCenterOf(center);
        if (player.distanceToSqr(target) <= 14.0D * 14.0D
                && lookingAt(player, target, 0.55D)
                && hasLineOfSightToBlock(player, target, center)) {
            fireMomentsForHook(player, "village_discard_site_growth_seen");
        }
    }

    /** 図鑑を開いた時点で、本人の拾得記録が実体として積まれている場合だけM-V-2とする。 */
    public static void recordGuidebookOpened(ServerPlayer player) {
        if (!player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).registeredSalvageKeys().isEmpty()) {
            fireMomentsForHook(player, "village_guidebook_unlocked");
        }
    }

    public static void recordBossFightStarted(MinecraftServer server, MoonWolfData data, boolean resumedFromInterlude, long gameTime) {
        MeasurementService service = measurement(server);
        if (service == null || data == null) {
            return;
        }
        List<ServerPlayer> recipients = bossAudience(server, data);
        JsonObject event = new JsonObject();
        event.addProperty("participants", data.participantCount());
        event.addProperty("arena_zone", "moon_forest:picking_hill");
        event.addProperty("resumed_from_interlude", resumedFromInterlude);
        event.addProperty("attempt_start_tick", gameTime);
        service.emitShared(recipients, MeasurementEvents.BOSS_FIGHT_START, event);
        for (ServerPlayer recipient : recipients) {
            service.noteScene(recipient, "boss", 3 * 60_000L);
        }
    }

    public static void recordBossFightEnded(MinecraftServer server, MoonWolfData data, String result, String endState,
                                            long startedGameTime, long endGameTime) {
        MeasurementService service = measurement(server);
        if (service == null || data == null || !Set.of("victory", "wipe", "flee").contains(result)) {
            return;
        }
        List<ServerPlayer> recipients = bossAudience(server, data);
        JsonObject event = new JsonObject();
        event.addProperty("result", result);
        event.addProperty("duration_ms", Math.max(0L, endGameTime - startedGameTime) * 50L);
        event.addProperty("participants", data.participantCount());
        event.addProperty("attempt_start_tick", startedGameTime);
        if (endState != null && !endState.isEmpty()) {
            event.addProperty("end_state", endState);
        }
        service.emitShared(recipients, MeasurementEvents.BOSS_FIGHT_END, event);
        for (ServerPlayer recipient : recipients) {
            service.clearScene(recipient, "boss");
        }
    }

    public static void recordBossTelegraph(MinecraftServer server, MoonWolfData data, String attackKind, int windupTicks) {
        MeasurementService service = measurement(server);
        if (service == null || data == null || attackKind == null || attackKind.isEmpty()) {
            return;
        }
        JsonObject event = new JsonObject();
        event.addProperty("type", "roar".equals(attackKind) ? "aoe" : "single");
        event.addProperty("attack_kind", attackKind);
        event.addProperty("duration_ms", Math.max(0, windupTicks) * 50L);
        service.emitShared(bossAudience(server, data), MeasurementEvents.BOSS_TELEGRAPH_SHOWN, event);
    }

    /** C2-05：MoonWolf固有dataへ縛らないboss戦measurement出口。schema keyはevent_contractの既存語彙だけを使う。 */
    public static void recordBossFightStartedForAudience(MinecraftServer server, List<ServerPlayer> recipients, int participants,
                                                         String arenaZone, boolean resumedFromInterlude, long gameTime) {
        MeasurementService service = measurement(server);
        if (service == null) {
            return;
        }
        JsonObject event = new JsonObject();
        event.addProperty("participants", Math.max(1, participants));
        event.addProperty("arena_zone", arenaZone);
        event.addProperty("resumed_from_interlude", resumedFromInterlude);
        event.addProperty("attempt_start_tick", gameTime);
        service.emitShared(recipients, MeasurementEvents.BOSS_FIGHT_START, event);
        for (ServerPlayer recipient : recipients) {
            service.noteScene(recipient, "boss", 3 * 60_000L);
        }
    }

    public static void recordBossFightEndedForAudience(MinecraftServer server, List<ServerPlayer> recipients, int participants,
                                                       String result, String endState, long startedGameTime, long endGameTime) {
        MeasurementService service = measurement(server);
        if (service == null || !Set.of("victory", "wipe", "flee").contains(result)) {
            return;
        }
        JsonObject event = new JsonObject();
        event.addProperty("result", result);
        event.addProperty("duration_ms", Math.max(0L, endGameTime - startedGameTime) * 50L);
        event.addProperty("participants", Math.max(1, participants));
        event.addProperty("attempt_start_tick", startedGameTime);
        if (endState != null && !endState.isEmpty()) {
            event.addProperty("end_state", endState);
        }
        service.emitShared(recipients, MeasurementEvents.BOSS_FIGHT_END, event);
        for (ServerPlayer recipient : recipients) {
            service.clearScene(recipient, "boss");
        }
    }

    public static void recordBossTelegraphForAudience(MinecraftServer server, List<ServerPlayer> recipients,
                                                      String attackKind, int windupTicks) {
        MeasurementService service = measurement(server);
        if (service == null || attackKind == null || attackKind.isEmpty()) {
            return;
        }
        JsonObject event = new JsonObject();
        event.addProperty("type", "aoe".equals(attackKind) || "mailbag_throw".equals(attackKind) || "letter_storm".equals(attackKind) ? "aoe" : "single");
        event.addProperty("attack_kind", attackKind);
        event.addProperty("duration_ms", Math.max(0, windupTicks) * 50L);
        service.emitShared(recipients, MeasurementEvents.BOSS_TELEGRAPH_SHOWN, event);
    }

    public static void recordBossWindowTransition(MinecraftServer server, MoonWolfData data, boolean opening, String phase) {
        MeasurementService service = measurement(server);
        if (service == null || data == null) {
            return;
        }
        List<ServerPlayer> recipients = bossAudience(server, data);
        JsonObject event = new JsonObject();
        event.addProperty("phase", phase);
        service.emitShared(recipients, opening ? MeasurementEvents.BOSS_WINDOW_OPEN : MeasurementEvents.BOSS_WINDOW_CLOSE, event);
        if (opening) {
            fireMomentsForAudience(bossMomentAudience(recipients), "boss_full_moon_window");
        }
    }

    public static void recordAttackInWindow(MinecraftServer server, MoonWolfData data, DamageSource source) {
        MeasurementService service = measurement(server);
        if (service == null || data == null) {
            return;
        }
        Entity direct = source == null ? null : source.getDirectEntity();
        Entity owner = source == null ? null : source.getEntity();
        String attackKind = direct != null && direct != owner ? "projectile"
                : owner instanceof ServerPlayer ? "melee" : "indirect";
        JsonObject event = new JsonObject();
        event.addProperty("attack_kind", attackKind);
        event.addProperty("target_player", false);
        service.emitShared(bossAudience(server, data), MeasurementEvents.ATTACK_IN_WINDOW, event);
    }

    /** 満月窓の充填・翁到着・光帰還はshared演出。行そのものは観測者個人のmomentとして分ける。 */
    public static void fireBossMomentForAudience(MinecraftServer server, MoonWolfData data, String hook) {
        if (measurement(server) != null && data != null) {
            fireMomentsForAudience(bossMomentAudience(bossAudience(server, data)), hook);
        }
    }

    /** 遅れて観測範囲へ入ったplayerにも、継続中のshared演出だけを個人到達として記録する。 */
    public static void evaluateBossMoments(ServerPlayer player) {
        MeasurementService service = measurement(player);
        if (service == null || !player.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return;
        }
        MoonWolfData data = MoonWolfService.data(player.getServer());
        if (!isBossAudience(player, data) || !player.isAlive() || player.isSpectator()) {
            return;
        }
        if (data.state() == MoonWolfData.CombatState.ENGAGED
                && MoonWolfService.cycleData(player.getServer()).phase()
                        == com.understory.moonlight.MoonlightCycleData.Phase.FULL_MOON_WINDOW) {
            fireMomentsForHook(player, "boss_full_moon_window");
        }
        if (data.chargeStage() > 0
                && (data.state() == MoonWolfData.CombatState.ENGAGED
                || data.state() == MoonWolfData.CombatState.INTERLUDE
                || data.state() == MoonWolfData.CombatState.RETURNING_LIGHT)) {
            fireMomentsForHook(player, "moon_progress_visibility");
        }
        if (data.elderStage() == MoonWolfData.ElderStage.MOVING
                || data.elderStage() == MoonWolfData.ElderStage.ENTRANCE) {
            fireMomentsForHook(player, "moon_wolf_elder_arrival");
        }
        if (data.state() == MoonWolfData.CombatState.RETURNING_LIGHT) {
            fireMomentsForHook(player, "moon_wolf_light_return");
        }
    }

    /** 小遭遇の完了はshared演出でも、観測者個人の到達として居合わせた参加者へ記録する。 */
    public static void recordSmallEncounterCompleted(MinecraftServer server, Collection<UUID> participants, ServerPlayer picker) {
        if (server == null || picker == null) {
            return;
        }
        Set<UUID> reached = new HashSet<>(participants);
        reached.add(picker.getUUID());
        BlockPos anchor = com.understory.encounter.MolderMassService.hollowAnchor();
        for (ServerPlayer online : server.getPlayerList().getPlayers()) {
            if (!reached.contains(online.getUUID())) {
                continue;
            }
            if (anchor != null && online.distanceToSqr(Vec3.atCenterOf(anchor)) > 48.0D * 48.0D) {
                continue;
            }
            fireMomentsForHook(online, "stagnant_hollow_completed");
        }
    }

    /** 縁の地worldgen stagingのserver wall時間。走査やblock捕捉を含むためper-chunk値へ偽装しない。 */
    public static void recordForeignWorldgenStaging(MinecraftServer server, long elapsedNanos) {
        MeasurementService service = measurement(server);
        if (service == null || elapsedNanos <= 0L) {
            return;
        }
        service.noteForeignWorldgenStaging(elapsedNanos);
    }

    /** 同期実行される異物・縁の地生成のwall時間。1回の生成単位で出し、chunk速度へ偽装しない。 */
    public static void recordForeignSiteGeneration(MinecraftServer server, String measurementKind, long elapsedNanos) {
        recordGenerationWall(server, measurementKind, "foreign_generation", elapsedNanos);
    }

    /** 構造物・捨て場など同期生成経路のserver wall時間。厳密なper-chunk CPUへ偽装しない共通出口。 */
    public static void recordGenerationWall(MinecraftServer server, String measurementKind, String scene, long elapsedNanos) {
        MeasurementService service = measurement(server);
        if (service == null || measurementKind == null || measurementKind.isEmpty()
                || scene == null || scene.isEmpty() || elapsedNanos < 0L) {
            return;
        }
        service.emitServer(MeasurementEvents.PERF_GEN,
                perfGenData(measurementKind, scene, elapsedNanos));
    }

    private static JsonObject perfGenData(String measurementKind, String scene, long elapsedNanos) {
        JsonObject data = new JsonObject();
        data.addProperty("measurement_kind", measurementKind);
        data.addProperty("scene", scene);
        data.addProperty("wall_ms", elapsedNanos / 1_000_000.0D);
        data.add("ms_per_chunk", com.google.gson.JsonNull.INSTANCE);
        data.add("new_chunk_count", com.google.gson.JsonNull.INSTANCE);
        return data;
    }

    private static void recordInviteFired(ServerPlayer player, String route) {
        MeasurementService service = measurement(player);
        if (service == null) {
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("route", route);
        service.emit(player, MeasurementEvents.INVITE_FIRED, data);
    }

    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PRIMED_FOREIGN_SITES.remove(player.getUUID());
            PRIMED_FOREIGN_STRUCTURE_VERSIONS.remove(player.getUUID());
            PENDING_RESPAWN_POINTS.remove(player.getUUID());
            ANCHOR_DWELL_TICKS.remove(player.getUUID());
            FIRST_VIEW_DWELL_TICKS.remove(player.getUUID());
            FIRST_VIEW_MOMENT_RETRY.remove(player.getUUID());
            RETURN_BIN_DWELL_TICKS.remove(player.getUUID());
        }
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        PRIMED_FOREIGN_SITES.clear();
        PRIMED_FOREIGN_STRUCTURE_VERSIONS.clear();
        PENDING_RESPAWN_POINTS.clear();
        ANCHOR_DWELL_TICKS.clear();
        FIRST_VIEW_DWELL_TICKS.clear();
        FIRST_VIEW_MOMENT_RETRY.clear();
        RETURN_BIN_DWELL_TICKS.clear();
    }

    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide) {
            return;
        }
        evaluateIsleVisit(player);
        evaluateForeignDiscovery(player);
        if (player.tickCount % 5 == 0) {
            evaluateMomentAnchors(player, 5);
            evaluateDiscardFirstView(player, 5);
            evaluateReturnBinView(player, 5);
            evaluateMoonWolfPatrolSeen(player);
            evaluateBossMoments(player);
            evaluateChapter2PersistentMoments(player);
            evaluateDiscardSiteGrowthSeen(player);
        }
    }

    public static void evaluateIsleVisit(ServerPlayer player) {
        MeasurementService service = measurement(player);
        if (service == null) {
            return;
        }
        String reefId = ZoneResolver.resolveReefId(player.getServer(), player.level().dimension(), player.blockPosition());
        String currentIsle = reefId == null ? "" : reefId;
        PlayerMeasurementState state = player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get());
        if (currentIsle.equals(state.currentIsle())) {
            return;
        }
        if (currentIsle.isEmpty()) {
            player.setData(UnderstoryAttachments.PLAYER_MEASUREMENT.get(), state.withCurrentIsle(""));
            return;
        }
        int count = state.isleVisits().getOrDefault(currentIsle, 0) + 1;
        JsonObject data = new JsonObject();
        data.addProperty("isle_id", currentIsle);
        data.addProperty("visit_kind", count == 1 ? "first" : "revisit");
        data.addProperty("visit_count", count);
        if (service.emit(player, MeasurementEvents.ISLE_VISIT, data)) {
            player.setData(UnderstoryAttachments.PLAYER_MEASUREMENT.get(),
                    state.withCurrentIsle(currentIsle).incrementIsleVisit(currentIsle));
        }
    }

    public static void evaluateForeignDiscovery(ServerPlayer player) {
        MeasurementService service = measurement(player);
        if (service == null || !player.level().dimension().equals(Level.OVERWORLD)) {
            return;
        }
        ForeignWorldData worldData = ForeignChunkService.data(player.getServer());
        PlayerMeasurementState state = player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get());
        PlayerMeasurementState next = state;
        Set<String> primed = PRIMED_FOREIGN_SITES.computeIfAbsent(player.getUUID(), key -> new HashSet<>());
        boolean dirty = false;
        for (ForeignWorldData.ForeignSite site : worldData.foreignSitesNear(player.blockPosition(), ForeignChunkService.SHARED_DISCOVERY_RADIUS)) {
            if (!site.isForeign() || state.foreignDiscoveries().contains(site.id) || !visibleTo(player, site)) {
                continue;
            }
            BlockPos center = site.centerPos();
            boolean contact = ForeignChunkService.isForeignContactRange(player, center);
            boolean proximity = ForeignChunkService.isSharedDiscoveryRange(player, center);
            if (!proximity) {
                primed.add(site.id);
                continue;
            }
            String basis = contact ? "contact"
                    : site.owner == null || primed.contains(site.id) ? "proximity_proxy" : null;
            if (basis == null) {
                primed.add(site.id);
                continue;
            }
            if (emitForeignDiscovery(service, player, site, center, basis)) {
                next = next.withForeignDiscovery(site.id);
                state = next;
                dirty = true;
            }
        }
        // 近傍候補の判定より後でprimeし、生成直後siteが従来どおり1回観測されてから発火する順序を保つ。
        primeVisibleForeignSites(player, worldData, primed);
        if (dirty) {
            player.setData(UnderstoryAttachments.PLAYER_MEASUREMENT.get(), next);
        }
    }

    /**
     * 既存実装と同じく、site台帳へ変更があった世代だけvisible siteをprimeする。
     * 毎tickの全件scanは避けつつ、遠方の生成済みsiteへ近づいた時の1tick遅れを作らない。
     */
    private static void primeVisibleForeignSites(ServerPlayer player, ForeignWorldData worldData, Set<String> primed) {
        long structureVersion = worldData.siteStructureVersion();
        Long primedVersion = PRIMED_FOREIGN_STRUCTURE_VERSIONS.get(player.getUUID());
        if (primedVersion != null && primedVersion == structureVersion) {
            return;
        }
        for (ForeignWorldData.ForeignSite site : worldData.sites().values()) {
            if (site.isForeign() && visibleTo(player, site)) {
                primed.add(site.id);
            }
        }
        PRIMED_FOREIGN_STRUCTURE_VERSIONS.put(player.getUUID(), structureVersion);
    }

    /** anchor proximity行だけを評価する。位置通過型以外の確定点はdomain hook側へ残す。 */
    public static void evaluateMomentAnchors(ServerPlayer player, int elapsedTicks) {
        MeasurementService service = measurement(player);
        if (service == null || !player.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            ANCHOR_DWELL_TICKS.remove(player.getUUID());
            return;
        }
        Map<String, Integer> dwell = ANCHOR_DWELL_TICKS.computeIfAbsent(player.getUUID(), key -> new HashMap<>());
        Set<String> active = new HashSet<>();
        for (MeasurementContent.MomentTrigger trigger : MeasurementContent.implementedTriggers()) {
            if (!"anchor_proximity".equals(trigger.type())) {
                continue;
            }
            BlockPos anchor = anchorPosition(trigger);
            if (anchor == null || player.distanceToSqr(Vec3.atCenterOf(anchor)) > trigger.radius() * trigger.radius()) {
                continue;
            }
            active.add(trigger.momentId());
            int waited = dwell.getOrDefault(trigger.momentId(), 0) + elapsedTicks;
            if (waited < trigger.dwellTicks()) {
                dwell.put(trigger.momentId(), waited);
                continue;
            }
            dwell.remove(trigger.momentId());
            fireMoment(player, trigger.momentId());
        }
        dwell.keySet().removeIf(momentId -> !active.contains(momentId));
        if (dwell.isEmpty()) {
            ANCHOR_DWELL_TICKS.remove(player.getUUID());
        }
    }

    /**
     * 共同堆積の自分区画初視認。近接だけでなく、視線方向・実LOS・短い滞留を満たすproxy。
     * 完全な主観視認証明ではないため、集計側へproxy=trueを明示する。
     */
    public static void evaluateDiscardFirstView(ServerPlayer player, int elapsedTicks) {
        MeasurementService service = measurement(player);
        if (service == null || !player.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            FIRST_VIEW_DWELL_TICKS.remove(player.getUUID());
            return;
        }
        PlayerMeasurementState state = player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get());
        if (state.discardFirstView()) {
            FIRST_VIEW_DWELL_TICKS.remove(player.getUUID());
            // first view本体は受け付け済みでも、その瞬間のmoment emitだけ失敗しうる。
            // ただし再試行資格は初視認時点でnamed由来物経路だった場合に限る。
            // 後からprimary条件を満たしただけでは、M-00-3の「初めて見て不在へ気づく」意味へ遡及させない。
            if (FIRST_VIEW_MOMENT_RETRY.contains(player.getUUID())
                    && fireMomentsForHook(player, "discard_first_view")) {
                FIRST_VIEW_MOMENT_RETRY.remove(player.getUUID());
            }
            return;
        }
        SharedWorldStateData shared = DiscardSiteService.sharedData(player.getServer());
        Long packed = shared.communalPlotAssignments().get(player.getUUID());
        if (packed == null) {
            FIRST_VIEW_DWELL_TICKS.remove(player.getUUID());
            return;
        }
        BlockPos center = BlockPos.of(packed);
        Vec3 target = Vec3.atCenterOf(center.above(2));
        boolean candidate = player.distanceToSqr(target) <= FIRST_VIEW_DISTANCE * FIRST_VIEW_DISTANCE
                && lookingAt(player, target, FIRST_VIEW_MIN_DOT)
                && hasLineOfSight(player, target);
        if (!candidate) {
            FIRST_VIEW_DWELL_TICKS.remove(player.getUUID());
            return;
        }
        int waited = FIRST_VIEW_DWELL_TICKS.getOrDefault(player.getUUID(), 0) + elapsedTicks;
        if (waited < FIRST_VIEW_REQUIRED_TICKS) {
            FIRST_VIEW_DWELL_TICKS.put(player.getUUID(), waited);
            return;
        }
        FIRST_VIEW_DWELL_TICKS.remove(player.getUUID());
        JsonObject data = new JsonObject();
        data.addProperty("proxy", true);
        data.addProperty("distance", Math.sqrt(player.distanceToSqr(target)));
        data.addProperty("zone", "communal_plot");
        if (service.emit(player, MeasurementEvents.DISCARD_FIRST_VIEW, data)) {
            PlayerMeasurementState updated = state.withDiscardFirstView();
            player.setData(UnderstoryAttachments.PLAYER_MEASUREMENT.get(), updated);
            boolean namedObjectRoute = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get())
                    .invitationTriggers().primaryTriggered();
            if (namedObjectRoute) {
                if (fireMomentsForHook(player, "discard_first_view")) {
                    FIRST_VIEW_MOMENT_RETRY.remove(player.getUUID());
                } else {
                    FIRST_VIEW_MOMENT_RETRY.add(player.getUUID());
                }
            }
        }
    }

    /** 帰還後に現実の自分のゴミ箱を見るproxy。初回入域前のゴミ箱注視で発火しないよう、帰還イベントを先行条件にする。 */
    public static void evaluateReturnBinView(ServerPlayer player, int elapsedTicks) {
        MeasurementService service = measurement(player);
        if (service == null || !player.level().dimension().equals(Level.OVERWORLD)
                || !service.hasRecordedEvent(player, MeasurementEvents.TRANSIT_EXIT)) {
            RETURN_BIN_DWELL_TICKS.remove(player.getUUID());
            return;
        }
        BlockPos binPos = findOwnedTrashBin(player);
        if (binPos == null) {
            RETURN_BIN_DWELL_TICKS.remove(player.getUUID());
            return;
        }
        Vec3 target = Vec3.atCenterOf(binPos);
        boolean candidate = player.distanceToSqr(target) <= RETURN_BIN_DISTANCE * RETURN_BIN_DISTANCE
                && lookingAt(player, target, RETURN_BIN_MIN_DOT)
                && hasLineOfSightToBlock(player, target, binPos);
        if (!candidate) {
            RETURN_BIN_DWELL_TICKS.remove(player.getUUID());
            return;
        }
        int waited = RETURN_BIN_DWELL_TICKS.getOrDefault(player.getUUID(), 0) + elapsedTicks;
        if (waited < RETURN_BIN_REQUIRED_TICKS) {
            RETURN_BIN_DWELL_TICKS.put(player.getUUID(), waited);
            return;
        }
        RETURN_BIN_DWELL_TICKS.remove(player.getUUID());
        fireMomentsForHook(player, "return_bin_view");
    }

    /**
     * 第2章の救出・手紙屋開放は永続状態なので、発生瞬間へオンライン全員へ配らず、
     * 実際に近付いて状態を観測した個人へ遅れても記録する。死亡・spectator・遠方の未観測者は対象にしない。
     */
    public static void evaluateChapter2PersistentMoments(ServerPlayer player) {
        MeasurementService service = measurement(player);
        if (service == null || !player.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)
                || !player.isAlive() || player.isSpectator()) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        ChapterProgressData.ChapterRecord record = ChapterProgressData.get(server)
                .existingChapter(UnreadShipEncounterService.CHAPTER_ID);
        if (record == null) {
            return;
        }
        if (record.effectFlag(LighthouseKeeperService.MOVE_EFFECT_ID, "ship_spawned")
                && LighthouseKeeperService.findKeeperNear(player, RESCUED_KEEPER_OBSERVE_DISTANCE).isPresent()) {
            fireMomentsForHook(player, "chapter02_keeper_rescued");
        }
        if (LighthouseKeeperService.officeOpened(server)
                && player.distanceToSqr(Vec3.atCenterOf(LighthouseKeeperService.officeAnchor()))
                        <= LETTER_OFFICE_OBSERVE_DISTANCE * LETTER_OFFICE_OBSERVE_DISTANCE) {
            fireMomentsForHook(player, "chapter02_letter_office_opened");
        }
    }

    /** パトロール中の狼を距離・視線・LOSで初めて視認したproxy。戦闘開始後の発見へ遡及しない。 */
    public static void evaluateMoonWolfPatrolSeen(ServerPlayer player) {
        MeasurementService service = measurement(player);
        if (service == null || !player.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)
                || MoonWolfService.combatState(player.level()) != MoonWolfData.CombatState.PATROL) {
            return;
        }
        for (MoonWolfEntity wolf : player.level().getEntitiesOfClass(MoonWolfEntity.class,
                player.getBoundingBox().inflate(WOLF_SIGHT_DISTANCE), entity -> !entity.isRemoved())) {
            Vec3 target = wolf.getEyePosition();
            if (player.distanceToSqr(target) <= WOLF_SIGHT_DISTANCE * WOLF_SIGHT_DISTANCE
                    && lookingAt(player, target, WOLF_SIGHT_MIN_DOT)
                    && hasLineOfSight(player, target)) {
                fireMomentsForHook(player, "moon_wolf_patrol_seen");
                return;
            }
        }
    }

    private static List<ServerPlayer> bossMomentAudience(Collection<ServerPlayer> recipients) {
        List<ServerPlayer> filtered = new ArrayList<>();
        for (ServerPlayer recipient : recipients) {
            if (recipient.isAlive() && !recipient.isSpectator()) {
                filtered.add(recipient);
            }
        }
        return filtered;
    }

    private static void fireMomentsForAudience(Collection<ServerPlayer> recipients, String hook) {
        for (ServerPlayer recipient : recipients) {
            fireMomentsForHook(recipient, hook);
        }
    }

    private static List<ServerPlayer> bossAudience(MinecraftServer server, MoonWolfData data) {
        ServerLevel level = server == null ? null : server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null || data == null) {
            return List.of();
        }
        Map<UUID, ServerPlayer> recipients = new LinkedHashMap<>();
        for (ServerPlayer player : level.players()) {
            if (isBossAudience(player, data)) {
                recipients.put(player.getUUID(), player);
            }
        }
        return new ArrayList<>(recipients.values());
    }

    private static boolean isBossAudience(ServerPlayer player, MoonWolfData data) {
        if (player == null || data == null
                || !player.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return false;
        }
        // participantは死亡直後のwipe行も本人sessionへ残す。観測者側だけ生存/視点条件を掛ける。
        if (data.isParticipant(player.getUUID())) {
            return true;
        }
        if (!player.isAlive() || player.isSpectator()) {
            return false;
        }
        BlockPos center = MoonWolfService.arenaCenter();
        double dx = player.getX() - (center.getX() + 0.5D);
        double dz = player.getZ() - (center.getZ() + 0.5D);
        return dx * dx + dz * dz <= 48.0D * 48.0D;
    }

    public static boolean fireMomentsForHook(ServerPlayer player, String hook) {
        boolean fired = false;
        for (MeasurementContent.MomentTrigger trigger : MeasurementContent.domainHook(hook)) {
            fired |= fireMoment(player, trigger.momentId());
        }
        return fired;
    }

    /** momentはplayerごと原則1回。emitが受け付けられたときだけ再起動跨ぎdedupへ進める。 */
    public static boolean fireMoment(ServerPlayer player, String momentId) {
        MeasurementService service = measurement(player);
        if (service == null) {
            return false;
        }
        PlayerMeasurementState state = player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get());
        if (state.firedMoments().contains(momentId)) {
            return false;
        }
        JsonObject data = new JsonObject();
        data.addProperty("moment_id", momentId);
        data.addProperty("zone", ZoneResolver.resolve(player));
        data.addProperty("first", true);
        if (!service.emit(player, MeasurementEvents.MOMENT_FIRED, data)) {
            return false;
        }
        player.setData(UnderstoryAttachments.PLAYER_MEASUREMENT.get(), state.withMoment(momentId));
        return true;
    }

    private static BlockPos anchorPosition(MeasurementContent.MomentTrigger trigger) {
        ResourceLocation reefId = ResourceLocation.tryParse(trigger.reef());
        if (reefId == null) {
            return null;
        }
        ReefLayoutDefinition reef = UnderstoryContentManager.reefLayout(reefId);
        if (reef == null) {
            return null;
        }
        LayoutAnchor anchor = reef.anchor(trigger.anchor());
        return anchor == null ? null : new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z());
    }

    private static BlockPos findOwnedTrashBin(ServerPlayer player) {
        BlockPos center = player.blockPosition();
        int radius = (int) Math.ceil(RETURN_BIN_DISTANCE);
        for (BlockPos pos : BlockPos.betweenClosed(
                center.offset(-radius, -4, -radius), center.offset(radius, 4, radius))) {
            BlockEntity blockEntity = player.level().getBlockEntity(pos);
            if (blockEntity instanceof L1TrashBinBlockEntity bin
                    && bin.ownerUuid().map(player.getUUID()::equals).orElse(false)) {
                return pos.immutable();
            }
            if (blockEntity instanceof L2TrashBinBlockEntity bin
                    && bin.ownerUuid().map(player.getUUID()::equals).orElse(false)) {
                return pos.immutable();
            }
        }
        return null;
    }

    private static boolean lookingAt(ServerPlayer player, Vec3 target, double minimumDot) {
        Vec3 direction = target.subtract(player.getEyePosition());
        if (direction.lengthSqr() < 1.0E-6D) {
            return true;
        }
        return player.getLookAngle().normalize().dot(direction.normalize()) >= minimumDot;
    }

    private static boolean hasLineOfSight(ServerPlayer player, Vec3 target) {
        BlockHitResult hit = player.level().clip(new ClipContext(
                player.getEyePosition(), target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.MISS;
    }

    /** ゴミ箱そのものを見る判定では、視線の終端が対象blockへ当たることを遮蔽ではなく視認成功として扱う。 */
    private static boolean hasLineOfSightToBlock(ServerPlayer player, Vec3 target, BlockPos targetBlock) {
        BlockHitResult hit = player.level().clip(new ClipContext(
                player.getEyePosition(), target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(targetBlock);
    }

    private static boolean emitForeignDiscovery(MeasurementService service, ServerPlayer player,
                                                ForeignWorldData.ForeignSite site, BlockPos center, String basis) {
        JsonObject data = new JsonObject();
        data.addProperty("site_id", measurementSiteId(site, player.getUUID()));
        data.addProperty("discovery_basis", basis);
        data.addProperty("seed", service.seedValue());
        JsonObject sitePos = new JsonObject();
        sitePos.addProperty("x", center.getX());
        sitePos.addProperty("y", center.getY());
        sitePos.addProperty("z", center.getZ());
        data.add("pos", sitePos);
        return service.emit(player, MeasurementEvents.FOREIGN_DISCOVERED, data);
    }

    private static boolean visibleTo(ServerPlayer player, ForeignWorldData.ForeignSite site) {
        if (site.owner == null) {
            return ForeignChunkService.isDiscoverer(player, site);
        }
        return site.owner.equals(player.getUUID()) || ForeignChunkService.isDiscoverer(player, site);
    }

    private static String measurementSiteId(ForeignWorldData.ForeignSite site, UUID playerUuid) {
        String relation = site.owner != null && site.owner.equals(playerUuid) ? "self" : "other";
        if (site.id.startsWith("foreign_personal_")) {
            return "foreign:personal_" + relation;
        }
        if (site.id.startsWith("foreign_culminated_")) {
            return "foreign:culminated_" + relation;
        }
        return site.id;
    }

    private static MeasurementService measurement(MinecraftServer server) {
        if (server == null) {
            return null;
        }
        MeasurementService service = MeasurementService.of(server);
        return service.isActive() ? service : null;
    }

    private static MeasurementService measurement(ServerPlayer player) {
        if (player.isFakePlayer()) {
            return null;
        }
        MeasurementService service = MeasurementService.of(player.getServer());
        return service.isActive() ? service : null;
    }

    private static String dimensionName(ResourceKey<Level> dimension) {
        return dimension == null ? "unknown" : dimension.location().toString();
    }
}
