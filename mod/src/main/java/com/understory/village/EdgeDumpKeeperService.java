package com.understory.village;

import com.understory.foreign.ForeignChunkService;
import com.understory.foreign.ForeignWorldData;
import com.understory.persistence.PersistentEntityLifecycleService;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.Optional;

/**
 * TX-VIL-SER12：現実側の縁の地に住む捨て場の番人。
 * 個人save schemaを増やさず、overworldのdayTimeから決定的に再現できる稀滞在として制御する。
 */
public final class EdgeDumpKeeperService {
    public static final String ROLE = "edge_dump_keeper";
    public static final String PLACEMENT_ID = "understory:edge_land/edge_dump_keeper";
    private static final long DAY_TICKS = 24000L;
    private static final long PRESENCE_INTERVAL_DAYS = 3L;
    private static final long PRESENCE_START_TICK = 1000L;
    private static final long PRESENCE_END_TICK = 11000L;
    private static final long PRESENCE_CYCLE_TICKS = DAY_TICKS * PRESENCE_INTERVAL_DAYS;
    private static final long WATCHED_DEPARTURE_GRACE_TICKS = 600L;
    private static final double APPEAR_DISTANCE = 10.0D;
    private static final double DEPARTURE_WATCH_DISTANCE = 16.0D;
    private static final String FIRST_GREETING_KEY = "understory_edge_dump_keeper_greeted";
    private static final String PRESENCE_CYCLE_KEY = "understory_edge_dump_keeper_cycle";
    private static final String LIFECYCLE_KEY = "edge-dump-keeper";

    private EdgeDumpKeeperService() {
    }

    /** 3日相当周期の初日の朝だけ縁の地へ出る。現実側なのでfixedTimeの国と違いdayTimeを使う。 */
    public static boolean isPresentAt(long dayTime) {
        long cycleTime = Math.floorMod(dayTime, PRESENCE_CYCLE_TICKS);
        return cycleTime >= PRESENCE_START_TICK && cycleTime < PRESENCE_END_TICK;
    }

    /** window終了直後だけは眼前消失を避ける猶予を残し、それを過ぎた滞留は畳む。 */
    public static boolean isDepartureOverdueAt(long dayTime) {
        if (isPresentAt(dayTime)) {
            return false;
        }
        long cycleTime = Math.floorMod(dayTime, PRESENCE_CYCLE_TICKS);
        long elapsedSinceEnd = cycleTime >= PRESENCE_END_TICK
                ? cycleTime - PRESENCE_END_TICK
                : (PRESENCE_CYCLE_TICKS - PRESENCE_END_TICK) + cycleTime;
        return elapsedSinceEnd >= WATCHED_DEPARTURE_GRACE_TICKS;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 20 != 0) {
            return;
        }
        tickKeeper(event.getServer().overworld());
    }

    public static void tickKeeper(ServerLevel level) {
        if (!level.dimension().equals(Level.OVERWORLD)) {
            return;
        }
        Optional<ForeignWorldData.ForeignSite> edge = ForeignChunkService.sharedEdgeLand(level.getServer());
        if (edge.isEmpty() || !edge.orElseThrow().edgeBuilt) {
            return;
        }
        if (isPresentAt(level.getDayTime())) {
            ensureKeeper(level);
        } else {
            departUnwatchedKeepers(level, edge.orElseThrow().centerPos());
        }
        faceNearestPlayerOrCenter(level, edge.orElseThrow().centerPos());
    }

    /** window内に番人を1人まで実体化する。近くで見ている最中の突然出現は避ける。 */
    public static boolean ensureKeeper(ServerLevel level) {
        if (!level.dimension().equals(Level.OVERWORLD) || !isPresentAt(level.getDayTime())) {
            return false;
        }
        Optional<ForeignWorldData.ForeignSite> edge = ForeignChunkService.sharedEdgeLand(level.getServer());
        if (edge.isEmpty() || !edge.orElseThrow().edgeBuilt) {
            return false;
        }
        BlockPos center = edge.orElseThrow().centerPos();
        BlockPos post = keeperPost(level, center);
        long dayTime = level.getDayTime();
        PersistentEntityLifecycleService.SearchArea area = searchArea(center);
        if (hasKnownCurrentKeeper(level, center, dayTime)) {
            PersistentEntityLifecycleService.clearDeferred(level, LIFECYCLE_KEY);
            return true;
        }
        retireStaleKeepers(level, center, dayTime);
        if (!scanCurrentKeepers(level, center, dayTime).hasMatches()
                && playerNear(level, Vec3.atCenterOf(post), APPEAR_DISTANCE)) {
            return false;
        }
        PersistentEntityLifecycleService.Resolution<Villager> resolution = VillageNpcService.materialize(
                level,
                PLACEMENT_ID,
                ROLE,
                Optional.of("捨て場の番人"),
                post,
                true,
                area);
        if (resolution.action() == PersistentEntityLifecycleService.LifecycleAction.DEFERRED_UNLOADED) {
            PersistentEntityLifecycleService.defer(level, LIFECYCLE_KEY, area, post, () -> ensureKeeper(level));
            return true;
        }
        if (resolution.entity().isEmpty()) {
            PersistentEntityLifecycleService.defer(level, LIFECYCLE_KEY, area, post, () -> ensureKeeper(level));
            return true;
        }
        Villager keeper = resolution.entity().orElseThrow();
        markPresenceCycle(keeper, dayTime);
        faceToward(keeper, Vec3.atCenterOf(center.east()));
        if (!resolution.scan().sectionsLoaded()) {
            PersistentEntityLifecycleService.defer(level, LIFECYCLE_KEY, area, post, () -> ensureKeeper(level));
        } else {
            PersistentEntityLifecycleService.clearDeferred(level, LIFECYCLE_KEY);
        }
        return true;
    }

    /** window外では新規生成せず、未観測の个体は静かに去らせ、猶予を超えた滞留は畳む。 */
    public static void departUnwatchedKeepers(ServerLevel level, BlockPos center) {
        boolean overdue = isDepartureOverdueAt(level.getDayTime());
        PersistentEntityLifecycleService.ScanResult<Villager> scan = scanKeepers(level, center);
        for (PersistentEntityLifecycleService.EntityMatch<Villager> match : scan.matches()) {
            Villager keeper = match.entity();
            if (!overdue && playerNear(level, keeper.position(), DEPARTURE_WATCH_DISTANCE)) {
                continue;
            }
            keeper.discard();
        }
    }

    /** 個人save schemaへ足さず、その滞在个体ごとの最初の挨拶だけを識別する。 */
    public static boolean consumeFirstGreeting(Villager keeper) {
        boolean first = !keeper.getPersistentData().getBoolean(FIRST_GREETING_KEY);
        if (first) {
            keeper.getPersistentData().putBoolean(FIRST_GREETING_KEY, true);
        }
        return first;
    }

    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getTarget() instanceof Villager keeper) || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (!ROLE.equals(VillageNpcService.roleOf(keeper))) {
            return;
        }
        event.setCanceled(true);
        boolean first = consumeFirstGreeting(keeper);
        Optional<String> line = first
                ? VillagerDialogueService.firstLine(ROLE)
                : VillagerDialogueService.rotationLine(ROLE, player, keeper.getRandom());
        line.ifPresent(value -> player.sendSystemMessage(Component.literal(value)));
    }

    private static boolean hasKnownCurrentKeeper(ServerLevel level, BlockPos center, long dayTime) {
        PersistentEntityLifecycleService.ScanResult<Villager> scan = scanCurrentKeepers(level, center, dayTime);
        if (!scan.sectionsLoaded()) {
            // 既存bodyが見えても、未読sectionの前周期bodyを畳み切れないうちは既知扱いで終わらせない。
            // materialize側で採用し、読み切り後の重複監査だけdeferredへ残す。
            return false;
        }
        Optional<Villager> recentlySeated = VillageNpcService.recentlySeated(level.getServer(), PLACEMENT_ID);
        return recentlySeated.isPresent() && isCurrentPresence(recentlySeated.orElseThrow(), dayTime)
                || scan.hasMatches();
    }

    private static PersistentEntityLifecycleService.ScanResult<Villager> scanCurrentKeepers(
            ServerLevel level,
            BlockPos center,
            long dayTime) {
        return PersistentEntityLifecycleService.scan(
                level,
                Villager.class,
                searchArea(center),
                villager -> ROLE.equals(VillageNpcService.roleOf(villager)) && isCurrentPresence(villager, dayTime));
    }

    private static int retireStaleKeepers(ServerLevel level, BlockPos center, long dayTime) {
        PersistentEntityLifecycleService.ScanResult<Villager> stale = PersistentEntityLifecycleService.scan(
                level,
                Villager.class,
                searchArea(center),
                villager -> ROLE.equals(VillageNpcService.roleOf(villager)) && !isCurrentPresence(villager, dayTime));
        return PersistentEntityLifecycleService.discardAll(stale);
    }

    private static PersistentEntityLifecycleService.ScanResult<Villager> scanKeepers(ServerLevel level, BlockPos center) {
        return PersistentEntityLifecycleService.scan(
                level,
                Villager.class,
                searchArea(center),
                villager -> ROLE.equals(VillageNpcService.roleOf(villager)));
    }

    private static PersistentEntityLifecycleService.SearchArea searchArea(BlockPos center) {
        return PersistentEntityLifecycleService.SearchArea.aroundBlock(center, 12);
    }

    private static void markPresenceCycle(Villager keeper, long dayTime) {
        keeper.getPersistentData().putLong(PRESENCE_CYCLE_KEY, presenceCycleAt(dayTime));
    }

    private static long presenceCycleAt(long dayTime) {
        return Math.floorDiv(dayTime, PRESENCE_CYCLE_TICKS);
    }

    private static boolean isCurrentPresence(Villager keeper, long dayTime) {
        return keeper.getPersistentData().contains(PRESENCE_CYCLE_KEY)
                && keeper.getPersistentData().getLong(PRESENCE_CYCLE_KEY) == presenceCycleAt(dayTime);
    }

    /** 中心の小さな箱の隣に立つ。materialize側がy+1へ置くので床面の座標を返す。 */
    private static BlockPos keeperPost(ServerLevel level, BlockPos center) {
        level.getChunkSource().getChunk(center.getX() >> 4, center.getZ() >> 4, true);
        int airY = level.getHeight(Heightmap.Types.MOTION_BLOCKING, center.getX(), center.getZ());
        return new BlockPos(center.getX(), airY - 1, center.getZ());
    }

    /** 静止postでも見張りとして読めるよう、近くのプレイヤーか中央の箱へ顔を向ける。 */
    private static void faceNearestPlayerOrCenter(ServerLevel level, BlockPos center) {
        AABB area = new AABB(center).inflate(12.0D);
        for (Villager keeper : level.getEntitiesOfClass(Villager.class, area,
                villager -> ROLE.equals(VillageNpcService.roleOf(villager)) && !villager.isRemoved())) {
            ServerPlayer nearest = null;
            double nearestDistance = 8.0D * 8.0D;
            for (ServerPlayer player : level.players()) {
                double distance = player.distanceToSqr(keeper);
                if (!player.isSpectator() && distance <= nearestDistance) {
                    nearest = player;
                    nearestDistance = distance;
                }
            }
            faceToward(keeper, nearest != null ? nearest.position() : Vec3.atCenterOf(center.east()));
        }
    }

    private static void faceToward(Villager keeper, Vec3 target) {
        double dx = target.x - keeper.getX();
        double dz = target.z - keeper.getZ();
        if (dx * dx + dz * dz < 1.0E-4D) {
            return;
        }
        float yaw = (float) (Math.atan2(dz, dx) * 180.0D / Math.PI) - 90.0F;
        keeper.setYRot(yaw);
        keeper.setYHeadRot(yaw);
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
