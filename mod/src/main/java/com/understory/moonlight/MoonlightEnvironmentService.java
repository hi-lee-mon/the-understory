package com.understory.moonlight;

import com.understory.block.UnderstoryBlocks;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * VS-24：月光の筋・没腐の根・待ちぼうけの獣の骨格配置と挙動。
 * 月光の筋は通過できる光源ブロックの列で、シェーダーOFFでも径を示す一次導線にする。
 * 没腐の根は遮光時に径を塞ぎ、筋が当たる配置でプレイヤーが近づくと開く（新規操作を要求しない環境ギミック）。
 */
public final class MoonlightEnvironmentService {
    private static final ResourceLocation MOON_FOREST = ResourceLocation.fromNamespaceAndPath("understory", "moon_forest");
    private static final ResourceLocation MOONLIGHT_SPEED_MODIFIER = ResourceLocation.fromNamespaceAndPath("understory", "moonlight_speed");
    private static final ResourceLocation MOONLIGHT_ATTACK_MODIFIER = ResourceLocation.fromNamespaceAndPath("understory", "moonlight_attack");

    public static final String BEAST_TAG = "understory_moon_beast";
    public static final String BEAST_STATE_KEY = "understory_beast_state";
    public static final String BEAST_STATE_SINCE_KEY = "understory_beast_state_since";
    public static final String BEAST_HALVED_KEY = "understory_beast_moonlight_halved";

    private static final int TELEGRAPH_TICKS = 24;
    private static final int ANGRY_TIMEOUT_TICKS = 300;
    private static final double PROVOKE_RANGE = 2.5;
    private static final double BEAM_WEAKEN_RANGE = 4.0;

    private MoonlightEnvironmentService() {
    }

    public record BeamSite(int x, int y, int z) {
    }

    public record RootGate(String id, int x, int y, int z, boolean alongX, String role) {
        public List<BlockPos> wallCells() {
            List<BlockPos> cells = new ArrayList<>();
            for (int dy = 1; dy <= 3; dy++) {
                for (int d = -1; d <= 1; d++) {
                    cells.add(new BlockPos(alongX ? x + d : x, y + dy, alongX ? z : z + d));
                }
            }
            return cells;
        }

        /** 開いた時に抜く中央の柱。左右の柱は残り、形で開閉が読める。 */
        public List<BlockPos> centerCells() {
            return List.of(new BlockPos(x, y + 1, z), new BlockPos(x, y + 2, z), new BlockPos(x, y + 3, z));
        }
    }

    /** 参道の3節。最初の1節は強制通過teach、残り2節は近道・寄り道解放。 */
    public static List<RootGate> rootGates() {
        return List.of(
                new RootGate("gate_teach", 255, 66, 65, true, "mandatory_teach"),
                new RootGate("gate_shortcut", 297, 66, 33, false, "shortcut"),
                new RootGate("gate_detour", 322, 68, -4, true, "detour"));
    }

    /** CP場所のアンカー列を結ぶ歩行線上へ、月光の筋を一定間隔で置く。 */
    public static List<BeamSite> beamSites() {
        List<Position> spine = cpAnchors();
        List<BeamSite> sites = new ArrayList<>();
        for (int i = 0; i + 1 < spine.size(); i++) {
            Position a = spine.get(i);
            Position b = spine.get(i + 1);
            double length = Math.hypot(b.x() - a.x(), b.z() - a.z());
            int steps = Math.max(1, (int) (length / 10.0));
            for (int step = 0; step < steps; step++) {
                double t = (step + 0.5) / steps;
                int x = (int) Math.round(a.x() + (b.x() - a.x()) * t);
                int z = (int) Math.round(a.z() + (b.z() - a.z()) * t);
                int y = (int) Math.round(a.y() + (b.y() - a.y()) * t);
                sites.add(new BeamSite(x, y, z));
            }
        }
        for (RootGate gate : rootGates()) {
            sites.add(new BeamSite(gate.x() + (gate.alongX() ? 0 : -2), gate.y(), gate.z() + (gate.alongX() ? -2 : 0)));
        }
        return sites;
    }

    private static List<Position> cpAnchors() {
        ReefLayoutDefinition layout = UnderstoryContentManager.reefLayout(MOON_FOREST);
        if (layout == null) {
            return List.of();
        }
        return layout.anchors().stream()
                .filter(anchor -> anchor.sequence() > 0)
                .sorted(java.util.Comparator.comparingInt(LayoutAnchor::sequence))
                .map(LayoutAnchor::position)
                .toList();
    }

    public static List<BlockPos> beastSpawns() {
        return List.of(
                new BlockPos(283, 66, 30),
                new BlockPos(289, 66, 36),
                new BlockPos(258, 67, 55),
                new BlockPos(330, 68, 8));
    }

    public static MoonlightEnvironmentData data(MinecraftServer server) {
        return server.overworld().getDataStorage()
                .computeIfAbsent(MoonlightEnvironmentData.factory(), MoonlightEnvironmentData.DATA_NAME);
    }

    /**
     * チャンク読込イベントの中でブロックを書くと、隣接チャンクの再帰読込でサーバーが止まる。
     * コンテンツ配置と同じく1tick後へ遅らせる。
     */
    public static void onChunkLoad(net.neoforged.neoforge.event.level.ChunkDataEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != UnderstoryLevelStems.THE_UNDERSTORY_LEVEL) {
            return;
        }
        ChunkPos chunkPos = event.getChunk().getPos();
        synchronized (PENDING_CHUNKS) {
            PENDING_CHUNKS.computeIfAbsent(level.getServer(), unused -> new java.util.HashSet<>()).add(chunkPos.toLong());
        }
    }

    private static final java.util.Map<MinecraftServer, java.util.Set<Long>> PENDING_CHUNKS = new java.util.HashMap<>();

    private static void processPendingChunks(ServerLevel level) {
        java.util.Set<Long> batch;
        synchronized (PENDING_CHUNKS) {
            java.util.Set<Long> all = PENDING_CHUNKS.get(level.getServer());
            if (all == null || all.isEmpty()) {
                return;
            }
            batch = new java.util.HashSet<>(all);
            all.clear();
        }
        MoonlightEnvironmentData data = data(level.getServer());
        for (long packed : batch) {
            ChunkPos chunkPos = new ChunkPos(packed);
            for (BeamSite site : beamSites()) {
                if ((site.x() >> 4) == chunkPos.x && (site.z() >> 4) == chunkPos.z && data.markBeamPlaced(site.x() + ":" + site.z())) {
                    placeBeam(level, site);
                }
            }
            for (RootGate gate : rootGates()) {
                if ((gate.x() >> 4) == chunkPos.x && (gate.z() >> 4) == chunkPos.z && data.markGatePlaced(gate.id())) {
                    placeGate(level, gate);
                }
            }
            int index = 0;
            for (BlockPos spawn : beastSpawns()) {
                index++;
                if ((spawn.getX() >> 4) == chunkPos.x && (spawn.getZ() >> 4) == chunkPos.z && data.markBeastPlaced("beast" + index)) {
                    spawnBeast(level, spawn, index);
                }
            }
        }
    }

    /** 検証では同一世界の再実行に備え、強制再配置できるようにする。配置台帳もここで復帰する。 */
    public static void placeAll(ServerLevel level) {
        MoonlightEnvironmentData data = data(level.getServer());
        for (BeamSite site : beamSites()) {
            placeBeam(level, site);
            data.markBeamPlaced(site.x() + ":" + site.z());
        }
        for (RootGate gate : rootGates()) {
            if (!data.isGateOpen(gate.id())) {
                placeGate(level, gate);
            }
            data.markGatePlaced(gate.id());
        }
        int index = 0;
        for (BlockPos spawn : beastSpawns()) {
            index++;
            spawnBeastIfMissing(level, spawn, index);
            data.markBeastPlaced("beast" + index);
        }
    }

    private static void placeBeam(ServerLevel level, BeamSite site) {
        for (int dy = 1; dy <= 4; dy++) {
            BlockPos pos = new BlockPos(site.x(), site.y() + dy, site.z());
            if (level.isEmptyBlock(pos) || level.getBlockState(pos).canBeReplaced()) {
                level.setBlock(pos, UnderstoryBlocks.MOONLIGHT_THREAD.get().defaultBlockState(), 3);
            }
        }
    }

    private static void placeGate(ServerLevel level, RootGate gate) {
        for (BlockPos cell : gate.wallCells()) {
            // 壁は地形を食い替えてでも塞ぐ。コンテンツ（箱・看板）だけは残す。
            if (level.getBlockState(cell).is(Blocks.CHEST) || level.getBlockState(cell).is(Blocks.OAK_SIGN)) {
                continue;
            }
            level.setBlock(cell, UnderstoryBlocks.MOLDER_ROOT.get().defaultBlockState(), 3);
        }
    }

    private static void spawnBeastIfMissing(ServerLevel level, BlockPos spawn, int index) {
        final int beastIndex = index;
        boolean exists = !level.getEntitiesOfClass(Wolf.class,
                new net.minecraft.world.phys.AABB(spawn).inflate(24.0),
                wolf -> wolf.getTags().contains(BEAST_TAG)
                        && wolf.getPersistentData().getInt("understory_beast_index") == beastIndex).isEmpty();
        if (!exists) {
            spawnBeast(level, spawn, index);
        }
    }

    private static void spawnBeast(ServerLevel level, BlockPos spawn, int index) {
        Wolf wolf = new Wolf(net.minecraft.world.entity.EntityType.WOLF, level);
        // 出現高はアンカーでなく地表に合わせる。地形へ埋めたままだと窒息して巡回が成立しない。
        int surfaceY = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                spawn.getX(), spawn.getZ());
        wolf.setPos(spawn.getX() + 0.5, Math.max(surfaceY, spawn.getY() + 1), spawn.getZ() + 0.5);
        wolf.setPersistenceRequired();
        wolf.setCustomName(net.minecraft.network.chat.Component.literal("待ちぼうけの獣"));
        wolf.setCustomNameVisible(false);
        wolf.addTag(BEAST_TAG);
        wolf.getPersistentData().putInt("understory_beast_index", index);
        wolf.getPersistentData().putLong("understory_beast_home", spawn.asLong());
        wolf.getPersistentData().putString(BEAST_STATE_KEY, "calm");
        var health = wolf.getAttribute(Attributes.MAX_HEALTH);
        if (health != null) {
            health.setBaseValue(18.0);
            wolf.setHealth(18.0F);
        }
        var attack = wolf.getAttribute(Attributes.ATTACK_DAMAGE);
        if (attack != null) {
            attack.setBaseValue(3.0);
        }
        level.addFreshEntity(wolf);
    }

    public static void onServerTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % 4 != 0) {
            return;
        }
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        processPendingChunks(level);
        if (server.getTickCount() % 10 == 0) {
            tickRootGates(level);
        }
        tickBeasts(level);
    }

    /** 没腐の根は筋の当たる配置で近づくと開く。開いた根は中央が抜け、左右の柱が残って開閉が形で読める。 */
    private static void tickRootGates(ServerLevel level) {
        tickRootGates(level, level.players());
    }

    /** 検証用の継ぎ目——偽プレイヤーは level.players() に載らないので、一覧を外から渡せるようにする。 */
    public static void tickRootGates(ServerLevel level, List<ServerPlayer> players) {
        MoonlightEnvironmentData data = data(level.getServer());
        for (RootGate gate : rootGates()) {
            if (!data.isGatePlaced(gate.id()) || data.isGateOpen(gate.id())) {
                continue;
            }
            BlockPos center = new BlockPos(gate.x(), gate.y() + 1, gate.z());
            for (ServerPlayer player : players) {
                if (player.distanceToSqr(center.getX() + 0.5, center.getY(), center.getZ() + 0.5) <= 36.0) {
                    openGate(level, gate, data);
                    break;
                }
            }
        }
    }

    public static void openGate(ServerLevel level, RootGate gate, MoonlightEnvironmentData data) {
        for (BlockPos cell : gate.centerCells()) {
            if (level.getBlockState(cell).is(UnderstoryBlocks.MOLDER_ROOT.get())) {
                level.setBlock(cell, Blocks.AIR.defaultBlockState(), 3);
            }
        }
        data.markGateOpen(gate.id());
        level.playSound(null, new BlockPos(gate.x(), gate.y() + 1, gate.z()),
                SoundEvents.MANGROVE_ROOTS_BREAK, SoundSource.BLOCKS, 1.0F, 0.8F);
    }

    private static void tickBeasts(ServerLevel level) {
        tickBeasts(level, level.players());
    }

    /** 検証用の継ぎ目——偽プレイヤーでの発火を再現できるようにする。 */
    public static void tickBeasts(ServerLevel level, List<ServerPlayer> players) {
        List<Wolf> beasts = level.getEntitiesOfClass(Wolf.class,
                new net.minecraft.world.phys.AABB(240, 50, -30, 400, 100, 100),
                wolf -> wolf.getTags().contains(BEAST_TAG));
        for (Wolf beast : beasts) {
            tickBeast(level, beast, players);
        }
    }

    private static void tickBeast(ServerLevel level, Wolf beast, List<ServerPlayer> players) {
        long now = level.getGameTime();
        String state = beast.getPersistentData().getString(BEAST_STATE_KEY);
        long since = beast.getPersistentData().getLong(BEAST_STATE_SINCE_KEY);

        // 月光の筋の下では動作半減・実効2HP。属性修飾の着脱で検証可能な形にする。
        boolean halved = isInMoonlight(level, beast.blockPosition());
        applyMoonlightAttributes(beast, halved);

        switch (state) {
            case "calm" -> {
                ServerPlayer near = nearestPlayer(players, beast, PROVOKE_RANGE);
                if (near != null) {
                    beast.getPersistentData().putString(BEAST_STATE_KEY, "telegraph");
                    beast.getPersistentData().putLong(BEAST_STATE_SINCE_KEY, now);
                    beast.getPersistentData().putUUID("understory_beast_target", near.getUUID());
                    beast.setNoAi(true);
                    level.playSound(null, beast.blockPosition(), SoundEvents.WOLF_GROWL,
                            SoundSource.HOSTILE, 1.0F, 0.9F);
                } else {
                    patrolReturn(level, beast, now);
                }
            }
            case "telegraph" -> {
                // 唸りの予備1.2秒。止まって唸る姿が突進の読み合いになる。
                if (now - since >= TELEGRAPH_TICKS) {
                    beast.setNoAi(false);
                    java.util.UUID targetId = beast.getPersistentData().hasUUID("understory_beast_target")
                            ? beast.getPersistentData().getUUID("understory_beast_target") : null;
                    ServerPlayer target = targetId == null ? null : level.getServer().getPlayerList().getPlayer(targetId);
                    if (target != null && target.isAlive()) {
                        beast.setTarget(target);
                        beast.setRemainingPersistentAngerTime(ANGRY_TIMEOUT_TICKS);
                        beast.getPersistentData().putBoolean("understory_beast_had_target", true);
                    }
                    beast.getPersistentData().putString(BEAST_STATE_KEY, "angry");
                    beast.getPersistentData().putLong(BEAST_STATE_SINCE_KEY, now);
                }
            }
            case "angry" -> {
                // 標的を一度掴んだ場合だけロスト判定する。未解決のままなら怒り時間いっぱい追い回す。
                boolean hadTarget = beast.getPersistentData().getBoolean("understory_beast_had_target");
                boolean lostTargetRaw = beast.getTarget() == null || !beast.getTarget().isAlive()
                        || beast.distanceToSqr(beast.getTarget()) > 144.0;
                boolean lostTarget = hadTarget && lostTargetRaw;
                if (lostTarget || now - since >= ANGRY_TIMEOUT_TICKS) {
                    beast.setTarget(null);
                    beast.getPersistentData().putString(BEAST_STATE_KEY, "calm");
                    beast.getPersistentData().putLong(BEAST_STATE_SINCE_KEY, now);
                }
            }
            default -> {
                beast.getPersistentData().putString(BEAST_STATE_KEY, "calm");
                beast.getPersistentData().putLong(BEAST_STATE_SINCE_KEY, now);
            }
        }
    }

    /** 巡回ルートは固定の縄張りとし、離れすぎた個体は帰巣させる。 */
    private static void patrolReturn(ServerLevel level, Wolf beast, long now) {
        if (now % 200 != 0 || !beast.getPersistentData().contains("understory_beast_home")) {
            return;
        }
        BlockPos home = BlockPos.of(beast.getPersistentData().getLong("understory_beast_home"));
        if (beast.blockPosition().distSqr(home) > 64.0) {
            beast.getNavigation().moveTo(home.getX() + 0.5, home.getY(), home.getZ() + 0.5, 1.0);
        }
    }

    private static ServerPlayer nearestPlayer(List<ServerPlayer> players, Wolf beast, double range) {
        ServerPlayer nearest = null;
        double best = range * range;
        for (ServerPlayer player : players) {
            if (player.isCreative() || player.isSpectator()) {
                continue;
            }
            double distance = beast.distanceToSqr(player);
            if (distance <= best) {
                best = distance;
                nearest = player;
            }
        }
        return nearest;
    }

    /** 月光の筋の列の水平4ブロック以内を月光下とみなす。 */
    public static boolean isInMoonlight(ServerLevel level, BlockPos pos) {
        for (BeamSite site : beamSites()) {
            int dx = site.x() - pos.getX();
            int dz = site.z() - pos.getZ();
            if (dx * dx + dz * dz <= BEAM_WEAKEN_RANGE * BEAM_WEAKEN_RANGE
                    && Math.abs(site.y() - pos.getY()) <= 6) {
                return true;
            }
        }
        return false;
    }

    private static void applyMoonlightAttributes(Wolf beast, boolean halved) {
        var movement = beast.getAttribute(Attributes.MOVEMENT_SPEED);
        var attack = beast.getAttribute(Attributes.ATTACK_DAMAGE);
        if (movement == null || attack == null) {
            return;
        }
        boolean marked = beast.getPersistentData().getBoolean(BEAST_HALVED_KEY);
        if (halved && !marked) {
            movement.addOrUpdateTransientModifier(new AttributeModifier(
                    MOONLIGHT_SPEED_MODIFIER, -0.5, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            attack.addOrUpdateTransientModifier(new AttributeModifier(
                    MOONLIGHT_ATTACK_MODIFIER, -1.0, AttributeModifier.Operation.ADD_VALUE));
            beast.getPersistentData().putBoolean(BEAST_HALVED_KEY, true);
        } else if (!halved && marked) {
            movement.removeModifier(MOONLIGHT_SPEED_MODIFIER);
            attack.removeModifier(MOONLIGHT_ATTACK_MODIFIER);
            beast.getPersistentData().putBoolean(BEAST_HALVED_KEY, false);
        }
    }

    /** 検証用——現在の実効攻撃力。 */
    public static double effectiveAttackDamage(Wolf beast) {
        var attack = beast.getAttribute(Attributes.ATTACK_DAMAGE);
        return attack == null ? 0.0 : attack.getValue();
    }

    public static Optional<RootGate> gateById(String id) {
        return rootGates().stream().filter(gate -> gate.id().equals(id)).findFirst();
    }
}
