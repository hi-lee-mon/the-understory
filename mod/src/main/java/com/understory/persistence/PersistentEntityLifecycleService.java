package com.understory.persistence;

import com.understory.TheUnderstory;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * 永続実体の visible/hidden 走査・畳み込み・遅延再開を1箇所へ閉じ込めるserver側基盤。
 * Minecraft内部の entity section storage へ触れるのはこのクラスだけにする。
 */
public final class PersistentEntityLifecycleService {
    private static final int INITIAL_RETRY_DELAY_TICKS = 20;
    private static final int MAX_RETRY_DELAY_TICKS = 200;
    private static final Map<DeferredKey, DeferredWork> DEFERRED = new HashMap<>();

    private PersistentEntityLifecycleService() {
    }

    /** 走査に必要なchunk集合。無制限走査を避けるため、呼び出し側が最小のbounded areaを渡す。 */
    public record SearchArea(List<Long> chunkKeys) {
        public SearchArea {
            chunkKeys = List.copyOf(chunkKeys);
        }

        /** centerからhorizontalRadiusBlocks以内へ動きうる実体を、必要chunkだけへ限定して探す。 */
        public static SearchArea aroundBlock(BlockPos center, int horizontalRadiusBlocks) {
            int minChunkX = (center.getX() - horizontalRadiusBlocks) >> 4;
            int maxChunkX = (center.getX() + horizontalRadiusBlocks) >> 4;
            int minChunkZ = (center.getZ() - horizontalRadiusBlocks) >> 4;
            int maxChunkZ = (center.getZ() + horizontalRadiusBlocks) >> 4;
            List<Long> keys = new ArrayList<>();
            for (int x = minChunkX; x <= maxChunkX; x++) {
                for (int z = minChunkZ; z <= maxChunkZ; z++) {
                    keys.add(ChunkPos.asLong(x, z));
                }
            }
            return new SearchArea(keys);
        }

        /** block座標ではなく活動域AABBで与えられるmobile実体向けのbounded area。 */
        public static SearchArea aroundBox(AABB box) {
            int minChunkX = ((int) Math.floor(box.minX)) >> 4;
            int maxChunkX = ((int) Math.floor(box.maxX)) >> 4;
            int minChunkZ = ((int) Math.floor(box.minZ)) >> 4;
            int maxChunkZ = ((int) Math.floor(box.maxZ)) >> 4;
            List<Long> keys = new ArrayList<>();
            for (int x = minChunkX; x <= maxChunkX; x++) {
                for (int z = minChunkZ; z <= maxChunkZ; z++) {
                    keys.add(ChunkPos.asLong(x, z));
                }
            }
            return new SearchArea(keys);
        }

        public boolean containsChunk(long chunkKey) {
            return chunkKeys.contains(chunkKey);
        }

        /** 位置変更またぎの監査用に、2つのbounded areaを重複なく合成する。 */
        public static SearchArea union(SearchArea first, SearchArea second) {
            List<Long> keys = new ArrayList<>(first.chunkKeys());
            for (long key : second.chunkKeys()) {
                if (!keys.contains(key)) {
                    keys.add(key);
                }
            }
            return new SearchArea(keys);
        }
    }

    public record EntityMatch<T extends Entity>(T entity, boolean visible) {
    }

    public record ScanResult<T extends Entity>(List<EntityMatch<T>> matches, boolean sectionsLoaded) {
        public boolean hasMatches() {
            return !matches.isEmpty();
        }

        public Optional<T> preferredEntity() {
            return matches.isEmpty() ? Optional.empty() : Optional.of(matches.getFirst().entity());
        }
    }

    public enum LifecycleAction {
        SPAWNED,
        REUSED,
        DEDUPED,
        DEFERRED_UNLOADED,
        SKIPPED,
        FAILED
    }

    public record Resolution<T extends Entity>(
            LifecycleAction action,
            Optional<T> entity,
            int discardedCount,
            ScanResult<T> scan) {
        public boolean presentOrDeferred() {
            return action == LifecycleAction.SPAWNED
                    || action == LifecycleAction.REUSED
                    || action == LifecycleAction.DEDUPED
                    || action == LifecycleAction.DEFERRED_UNLOADED;
        }
    }

    /**
     * visible entityと、既にメモリへあるhidden entity sectionを同じ結果へ合成する。
     * まだ読まれていないsectionを無理に読みには行かない。読み切れているかは sectionsLoaded で返す。
     */
    public static <T extends Entity> ScanResult<T> scan(
            ServerLevel level,
            Class<T> type,
            SearchArea area,
            Predicate<T> filter) {
        boolean sectionsLoaded = area.chunkKeys().stream().allMatch(level.entityManager::areEntitiesLoaded);
        Map<UUID, EntityMatch<T>> byUuid = new HashMap<>();
        for (long chunkKey : area.chunkKeys()) {
            level.entityManager.sectionStorage.getExistingSectionsInChunk(chunkKey).forEach(section ->
                    section.getEntities()
                            .filter(type::isInstance)
                            .map(type::cast)
                            .filter(entity -> !entity.isRemoved() && filter.test(entity))
                            .forEach(entity -> {
                                EntityMatch<T> candidate = new EntityMatch<>(entity, section.getStatus().isAccessible());
                                byUuid.merge(entity.getUUID(), candidate, (existing, replacement) ->
                                        !existing.visible() && replacement.visible() ? replacement : existing);
                            }));
        }
        List<EntityMatch<T>> matches = new ArrayList<>(byUuid.values());
        matches.sort(Comparator.<EntityMatch<T>, Boolean>comparing(EntityMatch::visible).reversed()
                .thenComparing(match -> match.entity().getUUID().toString()));
        return new ScanResult<>(List.copyOf(matches), sectionsLoaded);
    }

    /** preferredを残し、それ以外をdiscardする。戻り値はdiscardした数。 */
    public static <T extends Entity> int discardDuplicates(ScanResult<T> scan) {
        int discarded = 0;
        for (int i = 1; i < scan.matches().size(); i++) {
            scan.matches().get(i).entity().discard();
            discarded++;
        }
        return discarded;
    }

    /** scanで見つかった全実体をdiscardする。戻り値はdiscardした数。 */
    public static <T extends Entity> int discardAll(ScanResult<T> scan) {
        int discarded = 0;
        for (EntityMatch<T> match : scan.matches()) {
            match.entity().discard();
            discarded++;
        }
        return discarded;
    }

    public record RetireResult<T extends Entity>(int discardedCount, ScanResult<T> scan) {
    }

    /**
     * 状態がtaken/superseded/acquiredへ進んだ後の残余実体を、読めているvisible/hidden sectionから除去する。
     * 未読sectionの有無はscan.sectionsLoadedで呼び出し側が判断し、必要ならdeferred再開へつなぐ。
     */
    public static <T extends Entity> RetireResult<T> retire(
            ServerLevel level,
            Class<T> type,
            SearchArea area,
            Predicate<T> filter) {
        ScanResult<T> scan = scan(level, type, area, filter);
        return new RetireResult<>(discardAll(scan), scan);
    }

    /**
     * 実体を探し、あれば採用/畳み込み、なければ生成する。
     * deferWhenUnloadedがtrueのときだけ、既存実体を見落とす可能性がある未ロード状態では生成を遅らせる。
     * 台帳なし初回生成など既存実体の可能性が低い呼び出しではfalseにし、従来の同期materialize契約を保つこと。
     * configureはaddFreshEntityの前に呼ぶこと。
     */
    public static <T extends Entity> Resolution<T> reconcile(
            ServerLevel level,
            Class<T> type,
            SearchArea area,
            Predicate<T> filter,
            boolean spawnIfMissing,
            boolean deferWhenUnloaded,
            Supplier<T> factory,
            Consumer<T> configure) {
        ScanResult<T> scan = scan(level, type, area, filter);
        if (scan.hasMatches()) {
            int discarded = discardDuplicates(scan);
            return new Resolution<>(
                    discarded > 0 ? LifecycleAction.DEDUPED : LifecycleAction.REUSED,
                    scan.preferredEntity(),
                    discarded,
                    scan);
        }
        if (!scan.sectionsLoaded() && deferWhenUnloaded) {
            return new Resolution<>(LifecycleAction.DEFERRED_UNLOADED, Optional.empty(), 0, scan);
        }
        if (!spawnIfMissing) {
            return new Resolution<>(LifecycleAction.SKIPPED, Optional.empty(), 0, scan);
        }
        T created = factory.get();
        if (created == null) {
            return new Resolution<>(LifecycleAction.FAILED, Optional.empty(), 0, scan);
        }
        configure.accept(created);
        if (!level.addFreshEntity(created)) {
            return new Resolution<>(LifecycleAction.FAILED, Optional.empty(), 0, scan);
        }
        return new Resolution<>(LifecycleAction.SPAWNED, Optional.of(created), 0, scan);
    }

    /**
     * join前後の両位置を含むbounded areaで、後からjoinした実体を入れた重複畳み込みを遅延実行する。
     * 未知sectionの完了を待つmaterializeとは違い、ここでは分かっている候補同士を1体へ収束させる。
     * joining側のchunk読込が非同期でも取りこぼさないよう、対象UUIDが見えるまで短く再確認する。
     * join時に見えていた候補がscanから消えていても、ただchunkが外れただけなら完了しない。
     * 外れた候補を「いない」と誤認してlast-seenを後着bodyへ進めると、残った重複の位置を台帳から失うためである。
     */
    public static <T extends Entity> void deferDuplicateResolution(
            ServerLevel level,
            String key,
            SearchArea area,
            BlockPos anchor,
            Class<T> type,
            Predicate<T> filter,
            UUID joiningEntityId,
            Map<UUID, Long> knownCandidateChunks,
            Consumer<T> preferredConsumer) {
        int maxWaitPasses = 5;
        int[] waitPasses = new int[1];
        Map<UUID, Long> unresolvedCandidateChunks = new HashMap<>(knownCandidateChunks);
        Runnable[] retry = new Runnable[1];
        retry[0] = () -> {
            ScanResult<T> scan = scan(level, type, area, filter);
            scan.matches().forEach(match -> unresolvedCandidateChunks.remove(match.entity().getUUID()));
            boolean unresolvedKnownCandidate = unresolvedCandidateChunks.entrySet().stream()
                    .anyMatch(candidate -> scan.matches().stream()
                            .noneMatch(match -> candidate.getKey().equals(match.entity().getUUID()))
                            && !level.entityManager.areEntitiesLoaded(candidate.getValue()));
            if (unresolvedKnownCandidate) {
                // 未読候補の台帳更新は待つが、現在読めている重複まで残さない。
                discardDuplicates(scan);
                defer(level, key, area, anchor, retry[0]);
                return;
            }
            boolean joiningObserved = scan.matches().stream()
                    .anyMatch(match -> joiningEntityId.equals(match.entity().getUUID()));
            if (!joiningObserved && waitPasses[0] < maxWaitPasses) {
                waitPasses[0]++;
                defer(level, key, area, anchor, retry[0]);
                return;
            }
            discardDuplicates(scan);
            scan.preferredEntity().ifPresent(preferredConsumer);
            clearDeferred(level, key);
        };
        defer(level, key, area, anchor, retry[0]);
    }

    /** deferred判断を終端にしない。初回は短く、繰り返し時は上限付きで間隔を伸ばす。 */
    public static void defer(
            ServerLevel level,
            String key,
            SearchArea area,
            BlockPos anchor,
            Runnable retry) {
        DeferredKey deferredKey = new DeferredKey(level.getServer(), level.dimension().location().toString(), key);
        synchronized (DEFERRED) {
            DeferredWork existing = DEFERRED.get(deferredKey);
            if (existing == null) {
                DEFERRED.put(deferredKey, new DeferredWork(area, anchor, retry,
                        level.getServer().getTickCount() + INITIAL_RETRY_DELAY_TICKS, INITIAL_RETRY_DELAY_TICKS,
                        loadedChunkCount(level, area)));
                return;
            }
            existing.area = area;
            existing.anchor = anchor;
            existing.retry = retry;
            existing.loadedChunks = loadedChunkCount(level, area);
            if (existing.nextTick == Long.MAX_VALUE) {
                // park中へ新しい判断要求が来たら、待ちっぱなしにせず短い間隔で起こす。
                existing.delayTicks = INITIAL_RETRY_DELAY_TICKS;
                existing.nextTick = level.getServer().getTickCount() + INITIAL_RETRY_DELAY_TICKS;
            } else if (existing.nextTick <= level.getServer().getTickCount()) {
                existing.delayTicks = Math.min(existing.delayTicks * 2, MAX_RETRY_DELAY_TICKS);
                existing.nextTick = level.getServer().getTickCount() + existing.delayTicks;
            }
        }
    }

    public static void clearDeferred(ServerLevel level, String key) {
        DeferredKey deferredKey = new DeferredKey(level.getServer(), level.dimension().location().toString(), key);
        synchronized (DEFERRED) {
            DEFERRED.remove(deferredKey);
        }
    }


    /** chunkがメモリへ残ったままticket levelだけ変わる経路でも、parkしたdeferred lifecycleを起こす。 */
    public static void onChunkTicketLevelUpdated(net.neoforged.neoforge.event.level.ChunkTicketLevelUpdatedEvent event) {
        if (net.minecraft.server.level.ChunkLevel.isEntityTicking(event.getNewTicketLevel())) {
            wakeForChunk(event.getLevel(), new ChunkPos(event.getChunkPos()));
        }
    }

    /** 関連chunkが後から読まれたら、長いbackoffを待たず次tickへ再開する。 */
    public static void wakeForChunk(ServerLevel level, ChunkPos chunkPos) {
        long key = chunkPos.toLong();
        String dimension = level.dimension().location().toString();
        synchronized (DEFERRED) {
            for (Map.Entry<DeferredKey, DeferredWork> entry : DEFERRED.entrySet()) {
                if (entry.getKey().server() != level.getServer()
                        || !entry.getKey().dimension().equals(dimension)
                        || !entry.getValue().area.containsChunk(key)) {
                    continue;
                }
                entry.getValue().nextTick = level.getServer().getTickCount() + 1;
                entry.getValue().delayTicks = INITIAL_RETRY_DELAY_TICKS;
            }
        }
    }

    public static void processDeferred(MinecraftServer server) {
        List<Map.Entry<DeferredKey, DeferredWork>> due = new ArrayList<>();
        synchronized (DEFERRED) {
            for (Map.Entry<DeferredKey, DeferredWork> entry : DEFERRED.entrySet()) {
                if (entry.getKey().server() != server) {
                    continue;
                }
                DeferredWork work = entry.getValue();
                ServerLevel level = server.getLevel(net.minecraft.resources.ResourceKey.create(
                        net.minecraft.core.registries.Registries.DIMENSION,
                        ResourceLocation.parse(entry.getKey().dimension())));
                if (level != null) {
                    // entity persistent storageの非同期読込完了には専用イベントがない。
                    // backoff中でも読めたchunk数が増えたかを見て、増えたら次tickへ起こす。
                    int loadedChunks = loadedChunkCount(level, work.area);
                    if (loadedChunks > work.loadedChunks) {
                        work.nextTick = Math.min(work.nextTick, server.getTickCount() + 1);
                        work.delayTicks = INITIAL_RETRY_DELAY_TICKS;
                    }
                    work.loadedChunks = loadedChunks;
                }
                if (work.nextTick <= server.getTickCount()) {
                    due.add(Map.entry(entry.getKey(), work));
                }
            }
        }
        for (Map.Entry<DeferredKey, DeferredWork> entry : due) {
            DeferredKey key = entry.getKey();
            DeferredWork work = entry.getValue();
            ServerLevel level = server.getLevel(net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION,
                    ResourceLocation.parse(key.dimension())));
            if (level == null) {
                synchronized (DEFERRED) {
                    DEFERRED.remove(key);
                }
                continue;
            }
            if (!level.hasChunk(work.anchor.getX() >> 4, work.anchor.getZ() >> 4)) {
                // いったんアンロードされた仕事は捨てず寝かせる。次回chunk loadまたはticket level上昇でwakeし、
                // hidden residualが「一度見え損ねたら永久に掃除されない」状態へ残らないようにする。
                // nextTickを過去のまま残すと毎tick空転するため、wakeまでdue対象から外す。
                synchronized (DEFERRED) {
                    DeferredWork current = DEFERRED.get(key);
                    if (current == work) {
                        current.nextTick = Long.MAX_VALUE;
                    }
                }
                continue;
            }
            try {
                work.retry.run();
                synchronized (DEFERRED) {
                    DeferredWork current = DEFERRED.get(key);
                    if (current == work && current.nextTick <= server.getTickCount()) {
                        // retryが成功もdeferred再登録もしなかった場合、nextTickが過去のままだと
                        // 毎tickの空転になる。失敗を永久保持せず、同じ上限付きbackoffへ戻す。
                        current.delayTicks = Math.min(current.delayTicks * 2, MAX_RETRY_DELAY_TICKS);
                        current.nextTick = server.getTickCount() + current.delayTicks;
                    }
                }
            } catch (Exception e) {
                TheUnderstory.LOGGER.error("[PersistentEntityLifecycle] deferred retry failed key={}", key.key(), e);
                synchronized (DEFERRED) {
                    DeferredWork current = DEFERRED.get(key);
                    if (current == work) {
                        current.nextTick = server.getTickCount() + current.delayTicks;
                    }
                }
            }
        }
    }

    public static void clearServer(MinecraftServer server) {
        synchronized (DEFERRED) {
            DEFERRED.entrySet().removeIf(entry -> entry.getKey().server() == server);
        }
    }


    private static int loadedChunkCount(ServerLevel level, SearchArea area) {
        int loaded = 0;
        for (long chunkKey : area.chunkKeys()) {
            if (level.entityManager.areEntitiesLoaded(chunkKey)) {
                loaded++;
            }
        }
        return loaded;
    }

    private record DeferredKey(MinecraftServer server, String dimension, String key) {
    }

    private static final class DeferredWork {
        private SearchArea area;
        private BlockPos anchor;
        private Runnable retry;
        private long nextTick;
        private int delayTicks;
        private int loadedChunks;

        private DeferredWork(SearchArea area, BlockPos anchor, Runnable retry, long nextTick, int delayTicks, int loadedChunks) {
            this.area = area;
            this.anchor = anchor;
            this.retry = retry;
            this.nextTick = nextTick;
            this.delayTicks = delayTicks;
            this.loadedChunks = loadedChunks;
        }
    }
}
