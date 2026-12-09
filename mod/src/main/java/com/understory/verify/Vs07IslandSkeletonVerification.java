package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.transfer.BinBindingsData;
import com.understory.transfer.TransferService;
import com.understory.worldgen.IslandSkeleton;
import com.understory.worldgen.UnderstoryBiomes;
import com.understory.worldgen.UnderstoryLevelStems;
import com.understory.worldgen.ReefSurfaceRuleSource;
import com.understory.worldgen.UnderstoryNoiseSettings;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.minecraft.util.profiling.jfr.Environment;
import net.minecraft.util.profiling.jfr.JvmProfiler;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordingFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Queue;
import java.util.Map;
import java.util.Set;

/**
 * VS-07 自動検証——島体骨格・海域・村の地形接続・輪郭差・性能を確認する。
 * 実行：-Dunderstory.vs07verify=true
 * チャンク生成は非同期で1件ずつ進め、生成中MSPTはtickごとに蓄積した実時間から読む。
 */
public final class Vs07IslandSkeletonVerification {
    private static final ResourceLocation DRIFT_BEACH = id("drift_beach");
    private static final ResourceLocation MOON_FOREST = id("moon_forest");
    private static final BlockPos TRANSFER_BIN = new BlockPos(1000, 64, 1000);

    private Vs07IslandSkeletonVerification() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, path);
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs07verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        server.tell(new TickTask(server.getTickCount() + 1, () -> start(server)));
    }

    private static void start(MinecraftServer server) {
        VerificationState state = new VerificationState(server);
        state.verifyStaticDefinition();
        state.prepareChunkQueue();
        schedule(server, 1, state::startChunkGeneration);
    }

    private static void schedule(MinecraftServer server, int delay, Runnable runnable) {
        server.tell(new TickTask(server.getTickCount() + delay, runnable));
    }

    private static final class VerificationState {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final Checker check = new Checker();
        private final Queue<ChunkPos> chunks = new ArrayDeque<>();
        private final List<Double> chunkMillis = new ArrayList<>();
        private final Set<BlockPos> createdBlocks = new LinkedHashSet<>();
        private final List<Path> temporaryPlayerFiles = new ArrayList<>();
        private final Set<Long> measuredChunkKeys = new HashSet<>();
        private ServerPlayer transferPlayer;
        private CompoundTag bindingsBefore;
        private double initialTransferMillis = -1.0;
        private final boolean profilerStarted;
        private final int generationStartTick;
        private boolean recordingGenerationTicks = true;
        private long generationTickNanosTotal;
        private int generationTickCount;

        private VerificationState(MinecraftServer server) {
            this.server = server;
            this.level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
            // 最初の生成はJIT準備中で定常性能より数倍遅い。さらに孤立チャンクを掘ると
            // 依存半径の一括生成が対象チャンクの時間へ重複計上される。そのため、JFRだけは
            // 予備生成前から回し、測定帯の西側を先に作って「探索 Frontier に隣接した
            // 定常生成」を測る。予備生成中に進んだ測定チャンクの下位工程もJFR集計へ残す。
            this.profilerStarted = JvmProfiler.INSTANCE.isAvailable() && JvmProfiler.INSTANCE.start(Environment.from(server));
            for (int cx = -10; cx <= -3; cx++) {
                for (int cz = -10; cz <= 11; cz++) {
                    level.getChunk(cx, cz);
                }
            }
            this.generationStartTick = server.getTickCount() + 1;
            schedule(server, 1, this::recordGenerationTick);
        }

        private void verifyStaticDefinition() {
            check.expect(level != null, "国次元が島体骨格検証用に登録される");
            ReefLayoutDefinition beach = beach();
            ReefLayoutDefinition forest = forest();
            check.expect(beach != null && forest != null, "slice_layout の漂着浜・月の林を骨格入力として読める");
            if (beach != null && forest != null) {
                check.expect(beach.terrain().radiusX() > 0 && beach.terrain().radiusZ() > 0
                                && forest.terrain().radiusX() > 0 && forest.terrain().radiusZ() > 0,
                        "環礁別パラメータを配置表から読む");
                check.expect(!beach.terrain().shape().equals(forest.terrain().shape())
                                && beach.terrain().relief() != forest.terrain().relief()
                                && beach.terrain().edgeNoise() != forest.terrain().edgeNoise(),
                        "浜と林で輪郭・起伏パラメータが異なる");
            }
            verifySeedSkinSeparation();
        }

        private void verifySeedSkinSeparation() {
            try {
                NoiseGeneratorSettings settings = server.registryAccess()
                        .lookupOrThrow(Registries.NOISE_SETTINGS)
                        .getOrThrow(UnderstoryNoiseSettings.THE_UNDERSTORY_NOISE)
                        .value();
                HolderGetter<NormalNoise.NoiseParameters> noises = server.registryAccess().lookupOrThrow(Registries.NOISE);
                RandomState seed1 = RandomState.create(settings, noises, 1L);
                RandomState seed1Again = RandomState.create(settings, noises, 1L);
                RandomState seed2 = RandomState.create(settings, noises, 2L);
                int changed = 0;
                int textureChanged = 0;
                boolean sameSeedStable = true;
                boolean skeletonSeedInvariant = true;
                double maxDifference = 0.0;
                for (int[] xyz : new int[][]{{0, 66, -20}, {-78, 66, 8}, {300, 68, 20}, {150, 50, 70}, {330, 64, 115}}) {
                    DensityFunction.FunctionContext context = context(xyz[0], xyz[1], xyz[2]);
                    double difference = Math.abs(
                            seed1.router().finalDensity().compute(context)
                                    - seed2.router().finalDensity().compute(context));
                    maxDifference = Math.max(maxDifference, difference);
                    if (difference > 1.0E-5) {
                        changed++;
                    }
                    sameSeedStable &= seed1.router().finalDensity().compute(context)
                            == seed1Again.router().finalDensity().compute(context);
                    skeletonSeedInvariant &= seed1.router().initialDensityWithoutJaggedness().compute(context)
                            == seed2.router().initialDensityWithoutJaggedness().compute(context);
                    if (Math.abs(ReefSurfaceRuleSource.textureValue(seed1, xyz[0], xyz[2])
                            - ReefSurfaceRuleSource.textureValue(seed2, xyz[0], xyz[2])) > 1.0E-5) {
                        textureChanged++;
                    }
                }
                check.expect(sameSeedStable, "同じシードの密度場は同じ座標で同じ値を返す");
                check.expect(skeletonSeedInvariant, "骨格密度はシードで変わらない");
                check.expect(changed >= 3, "肌ノイズはシードで変わる");
                check.expect(textureChanged >= 3, "地表材ノイズはシードで変わる");
                check.expect(maxDifference < 0.35, "肌ノイズ差は骨格を壊さない振幅に抑えられる");
            } catch (Exception e) {
                check.expect(false, "シード別肌ノイズ検証が例外なく実行できる");
                TheUnderstory.LOGGER.warn("[VS-07] seed skin verification failed", e);
            }
        }

        private void prepareChunkQueue() {
            // 浜・海域・林をまたぐ連続帯を測る。離れた点を個別に掘ると、
            // 依存チャンクの一括生成が複数回入って定常探索のp95を正しく読めない。
            for (int cx = -2; cx <= 22; cx++) {
                for (int cz = -2; cz <= 3; cz++) {
                    chunks.add(new ChunkPos(cx, cz));
                    measuredChunkKeys.add(((long) cx << 32) | (cz & 0xffffffffL));
                }
            }
        }

        private void startChunkGeneration() {
            requestNextChunk();
        }

        private void requestNextChunk() {
            ChunkPos pos = chunks.poll();
            if (pos == null) {
                recordingGenerationTicks = false;
                schedule(server, 1, this::verifyGeneratedTerrain);
                return;
            }
            long start = System.nanoTime();
            try {
                level.getChunkSource().getChunkFuture(pos.x, pos.z, ChunkStatus.FULL, true)
                        .whenComplete((result, error) -> server.execute(() -> {
                            chunkMillis.add((System.nanoTime() - start) / 1_000_000.0);
                            if (error != null || result == null || !result.isSuccess()) {
                                TheUnderstory.LOGGER.warn("[VS-07] chunk future failed at {},{}: {}", pos.x, pos.z,
                                        error != null ? error : result == null ? "null" : result.getError());
                            }
                            schedule(server, 1, this::requestNextChunk);
                        }));
            } catch (Exception e) {
                chunkMillis.add((System.nanoTime() - start) / 1_000_000.0);
                TheUnderstory.LOGGER.warn("[VS-07] chunk scheduling failed at {},{}", pos.x, pos.z, e);
                schedule(server, 1, this::requestNextChunk);
            }
        }

        private void verifyGeneratedTerrain() {
            ReefLayoutDefinition beach = beach();
            ReefLayoutDefinition forest = forest();
            if (beach == null || forest == null) {
                finish();
                return;
            }
            verifyAnchorSeating(beach);
            verifyVillageConnectivity(beach);
            verifySeaAndStagnation();
            verifyReefTypeContours(beach, forest);
            verifyBiomesAndSurface();
            schedule(server, 1, this::measureInitialTransferBurst);
        }

        private void verifyAnchorSeating(ReefLayoutDefinition beach) {
            int seaLevel = level.getSeaLevel();
            boolean anchorsOnIsland = true;
            boolean heightsMatchSkeleton = true;
            for (String name : List.of("landing_point", "nomi_seat_rock", "communal_heap", "predecessor_shore", "scenic_cape", "village_center")) {
                LayoutAnchor anchor = beach.anchor(name);
                if (anchor == null) {
                    anchorsOnIsland = false;
                    continue;
                }
                Position p = anchor.position();
                int surface = surfaceY(p.x(), p.z());
                double skeleton = IslandSkeleton.heightAt(p.x(), p.z());
                TheUnderstory.LOGGER.info("[VS-07] anchor {} surface={} skeleton={} anchorY={}", name, surface, format(skeleton), p.y());
                anchorsOnIsland &= surface > seaLevel;
                heightsMatchSkeleton &= Math.abs(surface - skeleton) <= 5.5;
            }
            check.expect(anchorsOnIsland, "漂着浜の主要アンカーと村が海上の島体へ乗る");
            check.expect(heightsMatchSkeleton, "生成地形の高さが骨格高さ場から大きく外れない");

            Position heap = beach.anchor("communal_heap").position();
            Position cape = beach.anchor("scenic_cape").position();
            int heapY = surfaceY(heap.x(), heap.z());
            int capeY = surfaceY(cape.x(), cape.z());
            TheUnderstory.LOGGER.info("[VS-07] anchor heights: communal_heap={} scenic_cape={}", heapY, capeY);
            check.expect(capeY - heapY >= 4,
                    "見晴らしの岬が共同堆積より高い地形になる");
        }

        private void verifyVillageConnectivity(ReefLayoutDefinition beach) {
            Position heap = beach.anchor("communal_heap").position();
            Position village = beach.anchor("village_center").position();
            boolean connected = true;
            for (int step = 0; step <= 24; step++) {
                int x = heap.x() + (village.x() - heap.x()) * step / 24;
                int z = heap.z() + (village.z() - heap.z()) * step / 24;
                if (surfaceY(x, z) <= level.getSeaLevel()) {
                    connected = false;
                    break;
                }
            }
            check.expect(connected, "村は独立島にならず浜区画の内陸へ地形で繋がる");
        }

        private void verifySeaAndStagnation() {
            int seaFloor = surfaceY(150, 70);
            int stagnationFloor = surfaceY(80, 70);
            int normalSeaFloor = surfaceY(175, -20);
            int shallowsFloor = surfaceY(300, 88);
            check.expect(seaFloor < 52 && level.getBlockState(new BlockPos(150, 61, 70)).is(Blocks.WATER),
                    "環礁間の海域に水深がある");
            check.expect(stagnationFloor < seaFloor && stagnationFloor <= 45,
                    "淀み空間が周辺海域より深い窪みになる");
            check.expect(normalSeaFloor > stagnationFloor,
                    "淀み空間と通常海域の深さが区別できる");
            check.expect(shallowsFloor >= 55 && shallowsFloor < level.getSeaLevel(),
                    "月下の小島側の浅瀬が深海域より浅い");
        }

        private void verifyReefTypeContours(ReefLayoutDefinition beach, ReefLayoutDefinition forest) {
            List<Double> beachHeights = sampleHeights(0, -20);
            List<Double> forestHeights = sampleHeights(340, 0);
            double beachStd = stddev(beachHeights);
            double forestStd = stddev(forestHeights);
            check.expect(forestStd > beachStd + 0.25,
                    "林環礁は浜より起伏が大きい");

            List<Double> beachContour = contourDistances(beach);
            List<Double> forestContour = contourDistances(forest);
            double contourDifference = meanAbsoluteDifference(beachContour, forestContour);
            TheUnderstory.LOGGER.info("[VS-07] relief: beachStd={} forestStd={} contourMeanDiff={}",
                    format(beachStd), format(forestStd), format(contourDifference));
            check.expect(contourDifference > 8.0,
                    "環礁種別ごとに輪郭半径の形が異なる");
        }

        private void verifyBiomesAndSurface() {
            check.expect(biomeAt(-78, 8).is(UnderstoryBiomes.DRIFT_BEACH), "村を含む浜区画が漂着浜バイオームになる");
            check.expect(biomeAt(286, 33).is(UnderstoryBiomes.MOON_FOREST), "月の林のクリティカルパスが林バイオームになる");
            check.expect(biomeAt(150, 70).is(UnderstoryBiomes.UNDERSTORY_SEA), "環礁間海域が海バイオームになる");
            // VS-10 で共同堆積の足下は村道の固めた土へ変わるため、浜材の基準は村道の外にある着水点で見る。
            var beachSurface = surfaceBlock(25, -120);
            check.expect(beachSurface.is(Blocks.SAND) || beachSurface.is(Blocks.GRAVEL), "浜の地表が砂浜系になる");
            var forestSurface = surfaceBlock(286, 33);
            check.expect(forestSurface.is(Blocks.GRASS_BLOCK) || forestSurface.is(Blocks.PODZOL), "林の地表が林地系になる");
            var seaSurface = surfaceBlock(150, 70);
            check.expect(seaSurface.is(Blocks.SAND) || seaSurface.is(Blocks.GRAVEL), "海底が砂または砂利になる");
        }

        private void measureInitialTransferBurst() {
            try {
                BinBindingsData bindings = server.overworld().getDataStorage()
                        .computeIfAbsent(BinBindingsData.factory(), "understory_bin_bindings");
                bindingsBefore = new CompoundTag();
                bindings.save(bindingsBefore, server.registryAccess());
                transferPlayer = VerificationPlayers.realPlayer(server.overworld(), "vs07_transfer");
                temporaryPlayerFiles.add(server.getWorldPath(net.minecraft.world.level.storage.LevelResource.PLAYER_DATA_DIR)
                        .resolve(transferPlayer.getUUID() + ".dat"));
                temporaryPlayerFiles.add(server.getWorldPath(net.minecraft.world.level.storage.LevelResource.PLAYER_STATS_DIR)
                        .resolve(transferPlayer.getUUID() + ".json"));
                temporaryPlayerFiles.add(server.getWorldPath(net.minecraft.world.level.storage.LevelResource.PLAYER_ADVANCEMENTS_DIR)
                        .resolve(transferPlayer.getUUID() + ".json"));
                long start = System.nanoTime();
                var mouth = TransferService.enterBin(transferPlayer, transferPlayer.getUUID(), TRANSFER_BIN, server);
                initialTransferMillis = (System.nanoTime() - start) / 1_000_000.0;
                mouth.ifPresent(id -> bindings.find(id).ifPresent(binding -> createdBlocks.add(BlockPos.of(binding.mouthPos()))));
                check.expect(mouth.isPresent()
                                && transferPlayer.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL),
                        "初回転移でプレイヤーが国へ着弾し帰還口が開く");
                check.expect(initialTransferMillis <= 10_000.0,
                        "初回転移バーストが10秒以内");
            } catch (Exception e) {
                check.expect(false, "初回転移バースト検証が例外なく実行できる");
                TheUnderstory.LOGGER.warn("[VS-07] initial transfer burst verification failed", e);
            }
            schedule(server, 2, this::finish);
        }

        private void finish() {
            List<Double> generationMillis = stopProfilerAndReadGenerationTimes();
            double p95 = percentile(generationMillis, 0.95);
            double worst = generationMillis.stream().mapToDouble(Double::doubleValue).max().orElse(-1.0);
            double syncWaitP95 = percentile(chunkMillis, 0.95);
            recordingGenerationTicks = false;
            double mspt = generationTickCount == 0 ? -1.0 : generationTickNanosTotal / (double) generationTickCount / 1_000_000.0;
            check.expect(!generationMillis.isEmpty(), "生成負荷をチャンク単位で計測できる");
            check.expect(p95 <= 50.0, "チャンク生成 p95 が50ms以内");
            check.expect(mspt <= 50.0, "生成中MSPTが50ms以内");
            cleanup();
            TheUnderstory.LOGGER.info("[VS-07] generation performance: chunks={} p95={}ms worst={}ms syncWaitP95={}ms generationMSPT={}ms initialTransferBurst={}ms",
                    generationMillis.size(), format(p95), format(worst), format(syncWaitP95), format(mspt), format(initialTransferMillis));
            TheUnderstory.LOGGER.info("[VS-07] verification end: pass={} fail={}", check.pass, check.fail);
            if (Boolean.parseBoolean(System.getProperty("understory.vs07halt", "true"))) {
                server.halt(false);
            }
        }


        private List<Double> stopProfilerAndReadGenerationTimes() {
            if (!profilerStarted) {
                TheUnderstory.LOGGER.warn("[VS-07] Flight Recorder を開始できなかったため生成時間を取得できません");
                return List.of();
            }
            try {
                Path recording = JvmProfiler.INSTANCE.stop();
                Map<Long, Double> byChunk = new HashMap<>();
                Set<Long> fullChunks = new HashSet<>();
                for (RecordedEvent event : RecordingFile.readAllEvents(recording)) {
                    if (!"minecraft.ChunkGeneration".equals(event.getEventType().getName())) {
                        continue;
                    }
                    long key = ((long) event.getInt("chunkPosX") << 32) | (event.getInt("chunkPosZ") & 0xffffffffL);
                    if ("minecraft:full".equals(event.getString("status"))) {
                        fullChunks.add(key);
                    }
                    byChunk.merge(key, event.getDuration().toNanos() / 1_000_000.0, Double::sum);
                }
                List<Double> fullGenerationTimes = byChunk.entrySet().stream()
                        .filter(entry -> fullChunks.contains(entry.getKey()))
                        .filter(entry -> measuredChunkKeys.contains(entry.getKey()))
                        .map(Map.Entry::getValue)
                        .toList();
                TheUnderstory.LOGGER.info("[VS-07] JFR chunk generation events: fullChunks={} statusChunks={} file={}",
                        fullGenerationTimes.size(), byChunk.size(), recording);
                return fullGenerationTimes;
            } catch (Exception e) {
                TheUnderstory.LOGGER.warn("[VS-07] Flight Recorder の生成時間を読めませんでした", e);
                return List.of();
            }
        }

        private void recordGenerationTick() {
            if (!recordingGenerationTicks) {
                return;
            }
            int completedTick = server.getTickCount() - 1;
            if (completedTick >= generationStartTick) {
                long[] times = server.getTickTimesNanos();
                generationTickNanosTotal += times[completedTick % times.length];
                generationTickCount++;
            }
            if (recordingGenerationTicks) {
                schedule(server, 1, this::recordGenerationTick);
            }
        }

        private void cleanup() {
            if (transferPlayer != null) {
                transferPlayer.discard();
            }
            createdBlocks.forEach(pos -> level.removeBlock(pos, false));
            if (bindingsBefore != null) {
                server.overworld().getDataStorage()
                        .computeIfAbsent(BinBindingsData.factory(), "understory_bin_bindings")
                        .restoreFrom(bindingsBefore, server.registryAccess());
            }
            for (Path path : temporaryPlayerFiles) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException e) {
                    TheUnderstory.LOGGER.warn("[VS-07] 検証用プレイヤーファイルを削除できませんでした: {}", path, e);
                }
            }
        }

        private int surfaceY(int x, int z) {
            level.getChunkSource().getChunk(x >> 4, z >> 4, true);
            return level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z) - 1;
        }

        private net.minecraft.world.level.block.state.BlockState surfaceBlock(int x, int z) {
            return level.getBlockState(new BlockPos(x, surfaceY(x, z), z));
        }

        private net.minecraft.core.Holder<Biome> biomeAt(int x, int z) {
            return level.getNoiseBiome(x >> 2, 64 >> 2, z >> 2);
        }

        private List<Double> sampleHeights(int centerX, int centerZ) {
            List<Double> values = new ArrayList<>();
            for (int dx = -24; dx <= 24; dx += 8) {
                for (int dz = -24; dz <= 24; dz += 8) {
                    values.add((double) surfaceY(centerX + dx, centerZ + dz));
                }
            }
            return values;
        }

        private List<Double> contourDistances(ReefLayoutDefinition layout) {
            List<Double> distances = new ArrayList<>();
            for (int degree = 0; degree < 360; degree += 30) {
                double radians = Math.toRadians(degree);
                double lastLand = 0.0;
                for (int radius = 10; radius <= 210; radius += 5) {
                    int x = layout.center().x() + (int) Math.round(Math.cos(radians) * radius);
                    int z = layout.center().z() + (int) Math.round(Math.sin(radians) * radius);
                    if (IslandSkeleton.heightAt(x, z) > level.getSeaLevel()) {
                        lastLand = radius;
                    }
                }
                distances.add(lastLand);
            }
            return distances;
        }
    }

    private static DensityFunction.FunctionContext context(int x, int y, int z) {
        record Context(int blockX, int blockY, int blockZ) implements DensityFunction.FunctionContext {
        }
        return new Context(x, y, z);
    }

    private static ReefLayoutDefinition beach() {
        return UnderstoryContentManager.reefLayout(DRIFT_BEACH);
    }

    private static ReefLayoutDefinition forest() {
        return UnderstoryContentManager.reefLayout(MOON_FOREST);
    }

    private static double percentile(List<Double> values, double percentile) {
        if (values.isEmpty()) {
            return -1.0;
        }
        List<Double> sorted = new ArrayList<>(values);
        sorted.sort(Double::compareTo);
        int index = Math.min(sorted.size() - 1, (int) Math.ceil(sorted.size() * percentile) - 1);
        return sorted.get(index);
    }

    private static double stddev(List<Double> values) {
        double mean = values.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        return Math.sqrt(values.stream().mapToDouble(v -> (v - mean) * (v - mean)).average().orElse(0.0));
    }

    private static double meanAbsoluteDifference(List<Double> a, List<Double> b) {
        double sum = 0.0;
        int count = Math.min(a.size(), b.size());
        for (int i = 0; i < count; i++) {
            sum += Math.abs(a.get(i) - b.get(i));
        }
        return count == 0 ? 0.0 : sum / count;
    }

    private static String format(double value) {
        return String.format(java.util.Locale.ROOT, "%.2f", value);
    }

    private static final class Checker {
        private int pass;
        private int fail;

        private void expect(boolean condition, String label) {
            if (condition) {
                pass++;
                TheUnderstory.LOGGER.info("[VS-07] {}: PASS", label);
            } else {
                fail++;
                TheUnderstory.LOGGER.error("[VS-07] {}: FAIL", label);
            }
        }
    }
}
