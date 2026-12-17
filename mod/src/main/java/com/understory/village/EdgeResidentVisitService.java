package com.understory.village;

import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.UnderstoryContentManager;
import com.understory.persistence.PersistentEntityLifecycleService;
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
 * overworld正本のgameTimeから決定的に再現できる訪問windowとして実装する。
 */
public final class EdgeResidentVisitService {
    public static final String ROLE = "edge_resident_visitor";
    public static final String PLACEMENT_ID = "understory:chapter01/village/village_edge_resident_visitor";
    private static final long DAY_TICKS = 24000L;
    private static final long VISIT_INTERVAL_DAYS = 5L;
    private static final long VISIT_START_TICK = 1000L;
    private static final long VISIT_END_TICK = 11000L;
    private static final long VISIT_CYCLE_TICKS = DAY_TICKS * VISIT_INTERVAL_DAYS;
    private static final long VISIT_START_IN_CYCLE = DAY_TICKS + VISIT_START_TICK;
    private static final long VISIT_END_IN_CYCLE = DAY_TICKS + VISIT_END_TICK;
    private static final long WATCHED_DEPARTURE_GRACE_TICKS = 600L;
    private static final double APPEAR_DISTANCE = 10.0D;
    private static final double DEPARTURE_WATCH_DISTANCE = 16.0D;
    private static final String FIRST_GREETING_KEY = "understory_edge_visitor_greeted";
    private static final String VISIT_CYCLE_KEY = "understory_edge_visit_cycle";

    private EdgeResidentVisitService() {
    }

    /**
     * 5日相当周期の2日目相当の昼間相当だけ滞在する。
     * 国次元はfixedTimeなので描画用dayTimeではなく、常に進むgameTimeを使う。
     * 実時間では100分に1回・最大10分。
     */
    public static boolean isVisitingAt(long gameTime) {
        long cycleTime = Math.floorMod(gameTime, VISIT_CYCLE_TICKS);
        return cycleTime >= VISIT_START_IN_CYCLE && cycleTime < VISIT_END_IN_CYCLE;
    }

    /** window終了直後だけは眼前消失を避ける猶予を残し、それを過ぎた滞留は強制退去で常駐化を防ぐ。 */
    public static boolean isDepartureOverdueAt(long gameTime) {
        if (isVisitingAt(gameTime)) {
            return false;
        }
        long cycleTime = Math.floorMod(gameTime, VISIT_CYCLE_TICKS);
        long elapsedSinceEnd = cycleTime >= VISIT_END_IN_CYCLE
                ? cycleTime - VISIT_END_IN_CYCLE
                : (VISIT_CYCLE_TICKS - VISIT_END_IN_CYCLE) + cycleTime;
        return elapsedSinceEnd >= WATCHED_DEPARTURE_GRACE_TICKS;
    }

    public static boolean isVisiting(ServerLevel level) {
        return isVisitingAt(level.getGameTime());
    }

    /** 縁の民訪問客として時間帯制御する配置か。 */
    public static boolean isVisitorPlacement(PlacementDefinition placement) {
        return placement != null
                && "npc".equals(placement.type())
                && placement.subject().isPresent()
                && ROLE.equals(placement.subject().orElseThrow());
    }

    /** 新しく出る个体へ滞在周期を持たせ、前周期の保存体を後の訪問へ混ぜない。 */
    static void markVisitCycle(Villager visitor, long gameTime) {
        visitor.getPersistentData().putLong(VISIT_CYCLE_KEY, visitCycleAt(gameTime));
    }

    private static long visitCycleAt(long gameTime) {
        return Math.floorDiv(gameTime, VISIT_CYCLE_TICKS);
    }

    private static boolean isCurrentVisit(Villager visitor, long gameTime) {
        return visitor.getPersistentData().contains(VISIT_CYCLE_KEY)
                && visitor.getPersistentData().getLong(VISIT_CYCLE_KEY) == visitCycleAt(gameTime);
    }

    /** 現在周期の身体が直近着座cacheまたはvisible検索で分かるか。deferred監査が新規生成と再利用を分けるために使う。 */
    public static boolean hasKnownCurrentVisitor(ServerLevel level) {
        long gameTime = level.getGameTime();
        Optional<Villager> recentlySeated = VillageNpcService.recentlySeated(level.getServer(), PLACEMENT_ID);
        return recentlySeated.isPresent() && isCurrentVisit(recentlySeated.orElseThrow(), gameTime)
                || !activeVisitorsInVillage(level, gameTime).isEmpty();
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
        if (!isVisiting(level)) {
            return false;
        }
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
        long gameTime = level.getGameTime();
        if (hasKnownCurrentVisitor(level)) {
            return true;
        }
        retireStaleVisitors(level, anchor, gameTime);
        if (activeVisitorsInVillage(level, gameTime).isEmpty() && playerNear(level, Vec3.atCenterOf(anchor), APPEAR_DISTANCE)) {
            return false;
        }
        return ContentPlacementService.materialize(level, PLACEMENT_ID, placement, pos);
    }

    /**
     * 前周期の身体がchunk未読のまま残っていても、後の訪問windowで常駐化させない。
     * visibleな身体だけでなく、メモリへあるhidden sectionまで同じ村の監査域で畳む。
     */
    private static int retireStaleVisitors(ServerLevel level, BlockPos anchor, long gameTime) {
        PersistentEntityLifecycleService.ScanResult<Villager> stale = PersistentEntityLifecycleService.scan(
                level,
                Villager.class,
                VillageNpcService.searchAreaFor(ROLE, anchor),
                villager -> ROLE.equals(VillageNpcService.roleOf(villager)) && !isCurrentVisit(villager, gameTime));
        for (PersistentEntityLifecycleService.EntityMatch<Villager> match : stale.matches()) {
            VillageDailyLifeService.clearPath(match.entity().getUUID());
        }
        return PersistentEntityLifecycleService.discardAll(stale);
    }

    private static List<Villager> activeVisitorsInVillage(ServerLevel level, long gameTime) {
        return visitorsInVillage(level).stream()
                .filter(visitor -> isCurrentVisit(visitor, gameTime))
                .toList();
    }

    /** window外では新規生成せず、未観測の个体は静かに退去させ、猶予を超えた滞留は観測中でも畳む。 */
    public static void departUnwatchedVisitors(ServerLevel level) {
        boolean overdue = isDepartureOverdueAt(level.getGameTime());
        for (Villager visitor : visitorsInVillage(level)) {
            if (!overdue && playerNear(level, visitor.position(), DEPARTURE_WATCH_DISTANCE)) {
                continue;
            }
            VillageDailyLifeService.clearPath(visitor.getUUID());
            visitor.discard();
        }
    }

    public static List<Villager> visitorsInVillage(ServerLevel level) {
        // 押し出しで村区域の縁を少し跨いだ身体も退去対象へ含め、lifecycle監査域と同じ8mの余白を見る。
        return level.getEntitiesOfClass(Villager.class, VillageDailyLifeService.villageBox().inflate(8.0D, 0.0D, 8.0D),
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
