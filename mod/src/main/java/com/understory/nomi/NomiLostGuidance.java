package com.understory.nomi;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerNomiState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ReefLayoutDefinitions;
import com.understory.content.UnderstoryContentManager;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryItems;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;



/** 迷子状態の検出・段階進行・リカバリと導線cue。NomiServiceからの責務分割（Issue #614）。 */
final class NomiLostGuidance {
    private NomiLostGuidance() {
    }


    static int explicitLostTicks() {
        return com.understory.config.UnderstoryConfig.lostFinalStageThresholdSeconds() * 20;
    }

    static void evaluateLostState(ServerPlayer player, PlayerNomiState.Editor state, long gameTime) {
        long previousTimerGameTime = state.motion().timerGameTime();
        if (previousTimerGameTime <= 0L || previousTimerGameTime > gameTime) {
            previousTimerGameTime = gameTime;
        }
        long elapsedTicks = Math.max(0L, gameTime - previousTimerGameTime);
        boolean timerPaused = isLostTimerPaused(player, gameTime);
        boolean insidePrimaryCorridor = com.understory.navigation.NavigationRouteContent.insidePrimaryCorridor(
                player.getServer(), player.level().dimension(), player.blockPosition());
        if (elapsedTicks > 0L) {
            if (timerPaused || insidePrimaryCorridor) {
                state.setStillSince(state.motion().stillSince() + elapsedTicks);
            }
        }
        state.setTimerGameTime(gameTime);

        boolean movedAway = NomiService.horizontalDistanceSqr(player, state.motion().anchorX(), state.motion().anchorZ()) > 16.0;
        if (movedAway) {
            NomiService.READING_OBSERVED.remove(player.getUUID());
            state.setAnchor(player.getX(), player.getZ());
            state.setStillSince(gameTime);
        }

        boolean undigestedStagnation = hasUndigestedStagnation(player);
        updateLoopTrail(player, state, gameTime, undigestedStagnation);
        boolean stationaryLost = !timerPaused && !insidePrimaryCorridor
                && gameTime - state.motion().stillSince() >= NomiService.STATIONARY_LOST_TICKS;
        boolean circlingLost = undigestedStagnation && state.motion().loopReentries() >= 1;
        if ((stationaryLost || circlingLost) && state.motion().lostSince() == 0L) {
            String zone = zoneKey(player);
            state.setLostSince(gameTime);
            state.setRecoveryStage(0);
            state.setLostPosition(player.getX(), player.getZ());
            state.setLostZone(zone);
            state.setLostTrigger(circlingLost ? NomiService.TRIGGER_LOOP_SILT : NomiService.TRIGGER_DWELL_90S);
            if (trackableLoopZone(zone)) {
                // country:unzonedは場所系列の区画IDではないため、二度目判定の同一zoneへ数えない。
                state.incrementLostZoneCount(zone);
            }
            MeasurementGameplayService.recordNavigationLostStart(
                    player, zone, state.motion().lostTrigger(), state.lostZoneCount(zone));
        }
        if (state.motion().lostSince() == 0L) {
            return;
        }
        if (recoveredToMainline(player, state, insidePrimaryCorridor)) {
            resetLostState(player, state, gameTime);
            return;
        }

        long lostTicks = gameTime - state.motion().lostSince();
        boolean moonlit = isMoonlitTravelArea(player);
        // navigation.lost_assist_level=enhanced 自体は未実装のため、180秒早発化を偽装せずstandardの270秒だけを使う。
        boolean elapsedThreshold = lostTicks >= explicitLostTicks();
        int zoneFireCount = state.lostZoneCount(state.motion().lostZone());
        boolean sameZoneSecond = zoneFireCount >= 2;
        boolean finalStage = elapsedThreshold || sameZoneSecond;
        if (finalStage && state.motion().recoveryStage() < 4) {
            state.setRecoveryStage(4);
            NomiService.say(player, state, "recover_explicit", explicitDirectionLine(player));
            showDirectionCue(player, recoveryTarget(player), 12.0);
            MeasurementGameplayService.recordNavigationLostFinalStage(
                    player, state.motion().lostZone(), state.motion().lostTrigger(), lostTicks, zoneFireCount,
                    elapsedThreshold, sameZoneSecond, explicitLostTicks());
            return;
        }
        if (state.motion().recoveryStage() >= 4) {
            return;
        }
        if (state.motion().recoveryStage() < 1) {
            state.setRecoveryStage(1);
            NomiService.say(player, state, "recover_environment", moonlit
                    ? "浅瀬の漂着物と月が、林へ戻る方角をもう一度示す"
                    : "月の筋と岬の灯りが、来た方角をもう一度示す");
            if (moonlit) {
                showMoonlitEnvironmentCue(player, recoveryTarget(player), false);
            } else {
                showDirectionCue(player, recoveryTarget(player), 3.0);
            }
        }
        if (lostTicks >= NomiService.STAGE_INTERVAL_TICKS && state.motion().recoveryStage() < 2) {
            state.setRecoveryStage(2);
            NomiService.say(player, state, "recover_compass", moonlit
                    ? "浅瀬の標が、林側の灯りへ続く"
                    : "没腐コンパスが淀みの方角だけを指した");
            if (moonlit) {
                showMoonlitEnvironmentCue(player, recoveryTarget(player), true);
            } else {
                showDirectionCue(player, recoveryTarget(player), 7.0);
            }
        }
        if (lostTicks >= NomiService.STAGE_INTERVAL_TICKS * 2L && state.motion().recoveryStage() < 3) {
            state.setRecoveryStage(3);
            NomiService.say(player, state, "recover_nomi", moonlit
                    ? "ノミ「迷ったな。浅瀬はこっちだ。灯りまで泳げ」"
                    : "ノミ「迷ったな。淀みはこっちだ」");
            showDirectionCue(player, recoveryTarget(player), 9.0);
        }
    }

    static boolean recoveredToMainline(ServerPlayer player, PlayerNomiState.Editor state, boolean insidePrimaryCorridor) {
        String trigger = state.motion().lostTrigger();
        if (NomiService.TRIGGER_DWELL_90S.equals(trigger)) {
            return insidePrimaryCorridor;
        }
        if (NomiService.TRIGGER_LOOP_SILT.equals(trigger)) {
            // 周回迷子は一次導線上で起きうるため、入線だけでは回復と言えない。
            // ただし圏外へ遠ざかるだけでは主線復帰ではない。圏外発火なら入線、圏内発火なら
            // 入線かつ局所円環を抜けたことを主線復帰の実装proxyとして使う。
            if (!insidePrimaryCorridor) {
                return false;
            }
            boolean startInside = com.understory.navigation.NavigationRouteContent.insidePrimaryCorridor(
                    player.getServer(), player.level().dimension(),
                    BlockPos.containing(state.motion().lostX(), player.getY(), state.motion().lostZ()));
            if (!startInside) {
                return true;
            }
            return NomiService.horizontalDistanceSqr(player, state.motion().lostX(), state.motion().lostZ()) > 24.0 * 24.0;
        }
        // schema v1には発火種別がない。推測でdwellへ決めず、主線入線か旧来の局所離脱のどちらでも回復しうる互換挙動へ残す。
        return insidePrimaryCorridor
                || NomiService.horizontalDistanceSqr(player, state.motion().lostX(), state.motion().lostZ()) > 24.0 * 24.0;
    }

    static void resetLostState(ServerPlayer player, PlayerNomiState.Editor state, long gameTime) {
        String lostZone = state.motion().lostZone();
        String lostTrigger = state.motion().lostTrigger();
        long durationTicks = state.motion().lostSince() == 0L ? 0L : Math.max(0L, gameTime - state.motion().lostSince());
        int zoneFireCount = state.lostZoneCount(lostZone);
        String via = switch (state.motion().recoveryStage()) {
            case 1 -> "env_represent";
            case 2 -> "device_compass";
            case 3 -> "nomi_voice";
            case 4 -> "final_stage";
            default -> "";
        };
        if (!via.isEmpty()) {
            state.setLastRecoveryVia(via);
            MeasurementGameplayService.recordNavigationLostRecover(
                    player, lostZone, lostTrigger, via, durationTicks, zoneFireCount);
        }
        state.setLostSince(0L);
        state.setRecoveryStage(0);
        state.setLostZone("");
        state.setLostTrigger("");
        state.setLoopReentries(0);
        NomiService.resetMotionWindow(player, state, gameTime);
    }

    static void updateLoopTrail(ServerPlayer player, PlayerNomiState.Editor state, long gameTime,
            boolean undigestedStagnation) {
        String zone = zoneKey(player);
        if (isLegacyGridKey(state.motion().lastCell())
                || state.motion().visitedCells().stream().anyMatch(NomiLostGuidance::isLegacyGridKey)) {
            // schema v1の16block履歴はzone周回へ換算しない。raw値は保存互換として読むが、
            // 初回評価で時計だけを張り替え、旧周回数で即時迷子へしない。
            state.setLastCell("");
            state.setVisitedCells(List.of());
            state.setLoopReentries(0);
            state.setTrailStarted(gameTime);
        }
        if (!undigestedStagnation) {
            // 周回履歴は「未消化の淀みが残る間」の行動としてだけ意味を持つ。
            // 消化後の移動を残すと、後の章で新しい淀みが出た瞬間に古い移動が発火へ化ける。
            state.setLastCell(zone);
            state.setVisitedCells(trackableLoopZone(zone) ? List.of(zone) : List.of());
            state.setLoopReentries(0);
            state.setTrailStarted(gameTime);
            return;
        }
        if (!trackableLoopZone(zone)) {
            // 未 zone 化の海上は履歴へ数えないが、境を挟んだ再入まで消さない。
            // ここで履歴を空にすると、区画境界をまたぐだけで周回検知を免れてしまう。
            state.setLastCell(zone);
            return;
        }
        // 周回は速さではなく場所系列の出戻りで見る。大きな環礁を90秒で回れなくても、
        // 直近24区画の中で同じzoneへ戻れば円環として数える。
        if (zone.equals(state.motion().lastCell())) {
            return;
        }
        List<String> visited = new ArrayList<>(state.motion().visitedCells());
        if (visited.contains(zone)) {
            state.incrementLoopReentries();
        } else {
            visited.add(zone);
            while (visited.size() > 24) {
                visited.remove(0);
            }
            state.setVisitedCells(visited);
        }
        state.setLastCell(zone);
    }

    static String zoneKey(ServerPlayer player) {
        return com.understory.world.ZoneResolver.resolve(player);
    }

    static boolean trackableLoopZone(String zone) {
        return zone != null && !zone.isEmpty() && !"country:unzoned".equals(zone);
    }

    static boolean isLegacyGridKey(String value) {
        if (value == null) {
            return false;
        }
        int separator = value.indexOf(':');
        if (separator <= 0 || separator == value.length() - 1 || value.indexOf(':', separator + 1) >= 0) {
            return false;
        }
        try {
            Integer.parseInt(value.substring(0, separator));
            Integer.parseInt(value.substring(separator + 1));
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    static boolean hasUndigestedStagnation(ServerPlayer player) {
        for (com.understory.navigation.NavigationRouteContent.NavigationRoute route
                : com.understory.navigation.NavigationRouteContent.routes().values()) {
            for (com.understory.navigation.NavigationRouteContent.SiltEncounter encounter : route.siltEncounters()) {
                // 「淀み地点が残る」は共有世界の状態で見る。個人の未完頁は記録には残っても、
                // 誰かが世界の小遭遇を終わらせた後まで周回迷子の条件にはしない。
                com.understory.encounter.SmallEncounterData data = player.getServer().overworld().getDataStorage()
                        .get(com.understory.encounter.SmallEncounterData.factory(), encounter.dataName());
                // SavedData未生成は「未消化」ではなく未到達/未活性として扱う。将来の章の淀みを
                // route表へ足しただけで、序盤から全世界的に周回判定が有効化されないようにする。
                if (data == null) {
                    continue;
                }
                boolean digested = data.phase() == com.understory.encounter.EncounterStateMachine.Phase.COMPLETED
                        && !data.unfinished();
                if (!digested) {
                    return true;
                }
            }
        }
        return false;
    }

    static boolean isLostTimerPaused(ServerPlayer player, long gameTime) {
        if (player.swinging || NomiService.READING_OBSERVED.contains(player.getUUID()) || NomiService.isAimingWeapon(player)) {
            return true;
        }
        return NomiService.activeUntil(NomiService.COMBAT_TIMER_UNTIL, player.getUUID(), gameTime)
                || NomiService.activeUntil(NomiService.MINING_TIMER_UNTIL, player.getUUID(), gameTime);
    }

    public static void showStagnationCue(ServerPlayer player, double length) {
        showDirectionCue(player, NomiService.anchor("stagnant_hollow"), length);
    }

    public static BlockPos recoveryTarget(ServerPlayer player) {
        if (!isMoonlitTravelArea(player)) {
            return NomiService.anchor("stagnant_hollow");
        }
        var forest = UnderstoryContentManager.reefLayout(NomiService.MOON_FOREST);
        if (forest == null || forest.anchor("west_shallows_edge") == null) {
            return NomiService.anchor("stagnant_hollow");
        }
        var pos = forest.anchor("west_shallows_edge").position();
        return new BlockPos(pos.x(), pos.y(), pos.z());
    }

    public static boolean isMoonlitTravelArea(ServerPlayer player) {
        var islet = UnderstoryContentManager.reefLayout(NomiService.MOONLIT_ISLET);
        if (islet == null) {
            return false;
        }
        var center = islet.center();
        double rx = Math.max(1, islet.terrain().radiusX() + 8);
        double rz = Math.max(1, islet.terrain().radiusZ() + 8);
        double dx = (player.getX() - center.x()) / rx;
        double dz = (player.getZ() - center.z()) / rz;
        boolean onOrNearIslet = dx * dx + dz * dz <= 1.2D;
        boolean inSwimShallows = player.getX() >= 282.0D && player.getX() <= 324.0D
                && player.getZ() >= 66.0D && player.getZ() <= 122.0D;
        return onOrNearIslet || inSwimShallows;
    }

    static void showMoonlitEnvironmentCue(ServerPlayer player, BlockPos target, boolean stronger) {
        ResourceLocation markerId = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "chapter01/moonlit_islet/shallows_marker");
        var markerPlacement = UnderstoryContentManager.placements().get(markerId);
        if (markerPlacement != null) {
            com.understory.salvage.ContentPlacementService.resolvePosition(markerPlacement)
                    .ifPresent(pos -> sendLandmarkParticles(player,
                            new BlockPos(pos.x(), pos.y(), pos.z()), stronger ? 5 : 3));
        }
        if (target != null) {
            sendLandmarkParticles(player, target, stronger ? 5 : 3);
        }
    }

    static void sendLandmarkParticles(ServerPlayer player, BlockPos pos, int count) {
        for (int i = 0; i < count; i++) {
            player.serverLevel().sendParticles(player, ParticleTypes.END_ROD, true,
                    pos.getX() + 0.5D, pos.getY() + 0.7D + i * 0.65D, pos.getZ() + 0.5D,
                    1, 0.06D, 0.06D, 0.06D, 0.0D);
        }
    }

    static void showDirectionCue(ServerPlayer player, BlockPos target, double length) {
        if (target == null) {
            return;
        }
        Vec3 start = player.position().add(0.0, 1.0, 0.0);
        Vec3 direction = Vec3.atCenterOf(target).subtract(player.position());
        direction = new Vec3(direction.x, 0.0, direction.z);
        if (direction.lengthSqr() < 1.0E-4) {
            return;
        }
        direction = direction.normalize();
        for (int i = 1; i <= 6; i++) {
            Vec3 point = start.add(direction.scale(length * i / 6.0));
            player.serverLevel().sendParticles(player, ParticleTypes.END_ROD, false, point.x, point.y, point.z, 2, 0.05, 0.05, 0.05, 0.0);
        }
    }

    static String explicitDirectionLine(ServerPlayer player) {
        BlockPos stagnation = recoveryTarget(player);
        if (stagnation == null) {
            return "ノミ「淀みへ向かえ。まっすぐだ」";
        }
        double dx = stagnation.getX() - player.getX();
        double dz = stagnation.getZ() - player.getZ();
        String eastWest = dx >= 0 ? "東" : "西";
        String northSouth = dz >= 0 ? "南" : "北";
        String dominant = Math.abs(dx) >= Math.abs(dz) ? eastWest : northSouth;
        return isMoonlitTravelArea(player)
                ? "ノミ「林は" + dominant + "だ。浅瀬を辿って戻れ」"
                : "ノミ「淀みは" + dominant + "だ。灯りを背にして進め」";
    }

}
