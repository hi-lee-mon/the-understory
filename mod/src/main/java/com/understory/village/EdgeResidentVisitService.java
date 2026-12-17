package com.understory.village;

import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.UnderstoryContentManager;
import com.understory.salvage.ContentPlacementService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.List;
import java.util.Optional;

/**
 * TX-VIL-SER08：縁の民訪問客の稀滞在。
 * 51-U3-Q3の「実体は0〜1の稀滞在・常駐住人は置かない」を保存schemaへ足さず、
 * 国側の日時から決定的に再現できる訪問windowとして実装する。
 */
public final class EdgeResidentVisitService {
    public static final String ROLE = "edge_resident_visitor";
    public static final String PLACEMENT_ID = "understory:chapter01/village/village_edge_resident_visitor";
    private static final long DAY_TICKS = 24000L;
    private static final long VISIT_INTERVAL_DAYS = 5L;
    private static final long VISIT_DAY_REMAINDER = 1L;
    private static final long VISIT_START_TICK = 1000L;
    private static final long VISIT_END_TICK = 11000L;
    private static final double APPEAR_DISTANCE = 10.0D;
    private static final double DEPARTURE_WATCH_DISTANCE = 16.0D;
    private static final String FIRST_GREETING_KEY = "understory_edge_visitor_greeted";

    private EdgeResidentVisitService() {
    }

    /** 5日周期の2日目（day % 5 == 1）の昼間だけ滞在する。実時間では100分に1回・最大10分。 */
    public static boolean isVisitingAt(long dayTime) {
        long day = Math.floorDiv(dayTime, DAY_TICKS);
        long timeOfDay = Math.floorMod(dayTime, DAY_TICKS);
        return Math.floorMod(day, VISIT_INTERVAL_DAYS) == VISIT_DAY_REMAINDER
                && timeOfDay >= VISIT_START_TICK
                && timeOfDay < VISIT_END_TICK;
    }

    public static boolean isVisiting(ServerLevel level) {
        return isVisitingAt(level.getDayTime());
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 20 != 0) {
            return;
        }
        ServerLevel country = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (country != null) {
            tickVisit(country);
        }
    }

    public static void tickVisit(ServerLevel level) {
        if (level.dimension() != UnderstoryLevelStems.THE_UNDERSTORY_LEVEL) {
            return;
        }
        if (isVisiting(level)) {
            ensureVisitor(level);
        } else {
            departUnwatchedVisitors(level);
        }
    }

    /** window内に訪問客を1体まで実体化する。近くで見ている最中の突然出現は避け、次tickへ待つ。 */
    public static boolean ensureVisitor(ServerLevel level) {
        ResourceLocation placementKey = ResourceLocation.tryParse(PLACEMENT_ID);
        PlacementDefinition placement = placementKey == null ? null : UnderstoryContentManager.placements().get(placementKey);
        if (placement == null) {
            return false;
        }
        Optional<Position> resolved = ContentPlacementService.resolvePosition(placement);
        if (resolved.isEmpty()) {
            return false;
        }
        Position pos = resolved.orElseThrow();
        BlockPos anchor = new BlockPos(pos.x(), pos.y(), pos.z());
        if (playerNear(level, Vec3.atCenterOf(anchor), APPEAR_DISTANCE)) {
            return false;
        }
        return ContentPlacementService.materialize(level, PLACEMENT_ID, placement, pos);
    }

    /** window外では新規生成せず、見られていない滞在个体だけを静かに退去させる。 */
    public static void departUnwatchedVisitors(ServerLevel level) {
        for (Villager visitor : visitorsInVillage(level)) {
            if (playerNear(level, visitor.position(), DEPARTURE_WATCH_DISTANCE)) {
                continue;
            }
            VillageDailyLifeService.clearPath(visitor.getUUID());
            visitor.discard();
        }
    }

    public static List<Villager> visitorsInVillage(ServerLevel level) {
        return level.getEntitiesOfClass(Villager.class, VillageDailyLifeService.villageBox(),
                villager -> ROLE.equals(VillageNpcService.roleOf(villager)) && !villager.isRemoved());
    }

    /** 個人save schemaへ足さず、その滞在个体ごとの最初の挨拶だけを識別する。 */
    public static boolean consumeFirstGreeting(Villager visitor) {
        boolean first = !visitor.getPersistentData().getBoolean(FIRST_GREETING_KEY);
        if (first) {
            visitor.getPersistentData().putBoolean(FIRST_GREETING_KEY, true);
        }
        return first;
    }

    private static boolean playerNear(ServerLevel level, Vec3 center, double distance) {
        double distanceSqr = distance * distance;
        for (ServerPlayer player : level.players()) {
            if (!player.isSpectator() && player.distanceToSqr(center) <= distanceSqr) {
                return true;
            }
        }
        return false;
    }
}
