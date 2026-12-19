package com.understory.sound;

import com.understory.chapter.ChapterProgressData;
import com.understory.content.ContentDefinitions.ChapterFogRulesDefinition;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.LayoutRegion;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.encounter.UnreadShipEncounterService;
import com.understory.letter.UnreadHarborFogData;
import com.understory.letter.UnreadHarborFogMath;
import com.understory.letter.UnreadHarborFogService;
import com.understory.measurement.MeasurementService;
import com.understory.world.ZoneResolver;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** C2-09：港の遠い汽笛・紙擦れ・performance scene。runtimeだけを持ち、永続gameplay stateは作らない。 */
public final class UnreadHarborAmbienceService {
    private static final ResourceLocation REEF_ID = ResourceLocation.fromNamespaceAndPath("understory", "unread_harbor");
    private static final List<String> PAPER_SOURCE_ANCHORS = List.of(
            "fog_gate",
            "pier_cargo_mountain",
            "sorting_return_mail_section",
            "harbor_town_center",
            "harbor_warehouse_front");
    private static final double PAPER_TRIGGER_RANGE = 12.0D;
    private static final int WHISTLE_FIRST_MIN_TICKS = 25 * 20;
    private static final int WHISTLE_FIRST_SPREAD_TICKS = 20 * 20;
    private static final int WHISTLE_INTERVAL_MIN_TICKS = 90 * 20;
    private static final int WHISTLE_INTERVAL_SPREAD_TICKS = 90 * 20;
    private static final int PAPER_COOLDOWN_MIN_TICKS = 50 * 20;
    private static final int PAPER_COOLDOWN_SPREAD_TICKS = 30 * 20;
    // 20tick周期のrefreshが起動負荷で遅れても計測窓の直前に切れない期限。条件喪失時は明示clearする。
    private static final long SCENE_REFRESH_MS = 10_000L;

    private static final Map<UUID, Long> whistleEligibleAt = new HashMap<>();
    private static final Map<String, Long> paperCooldowns = new HashMap<>();
    private static final Map<UUID, String> harborScenes = new HashMap<>();
    private static long nextWhistleAt = Long.MIN_VALUE;
    private static boolean whistleInitialized;

    private UnreadHarborAmbienceService() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % 20 != 0) {
            return;
        }
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        tick(level, level.getGameTime());
    }

    private static void tick(ServerLevel level, long now) {
        boolean anyHarborPlayer = false;
        java.util.Set<UUID> playersInLevel = new java.util.HashSet<>();
        for (ServerPlayer player : level.players()) {
            playersInLevel.add(player.getUUID());
        }
        for (ServerPlayer player : playersForHarborTick(level)) {
            if (player.isSpectator()) {
                continue;
            }
            if (!playersInLevel.contains(player.getUUID()) || !inHarbor(player, level)) {
                whistleEligibleAt.remove(player.getUUID());
                clearHarborScene(player, level.getServer());
                continue;
            }
            anyHarborPlayer = true;
            whistleEligibleAt.putIfAbsent(player.getUUID(), now + 10L * 20L);
            updatePerformanceScene(player, level);
        }
        if (!anyHarborPlayer) {
            return;
        }
        if (!whistleInitialized) {
            whistleInitialized = true;
            nextWhistleAt = now + WHISTLE_FIRST_MIN_TICKS + level.getRandom().nextInt(WHISTLE_FIRST_SPREAD_TICKS + 1);
        }
        playWhistleIfDue(level, now);
        playPaperDriftIfDue(level, now);
    }

    private static List<ServerPlayer> playersForHarborTick(ServerLevel level) {
        List<ServerPlayer> players = new java.util.ArrayList<>(level.getServer().getPlayerList().getPlayers());
        for (ServerPlayer player : level.players()) {
            if (!players.contains(player)) {
                players.add(player);
            }
        }
        return players;
    }

    private static boolean inHarbor(ServerPlayer player, ServerLevel level) {
        return "unread_harbor".equals(ZoneResolver.resolveReefId(level.getServer(), level.dimension(), player.blockPosition()));
    }

    private static void playWhistleIfDue(ServerLevel level, long now) {
        if (now < nextWhistleAt) {
            return;
        }
        boolean rescued = ChapterProgressData.get(level.getServer()).chapter(UnreadHarborFogService.CHAPTER_ID).worldEffectsApplied;
        float volume = rescued ? 0.27F : 0.18F;
        float pitch = rescued ? 0.96F : 0.88F;
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator() || !inHarbor(player, level) || now < whistleEligibleAt.getOrDefault(player.getUUID(), Long.MAX_VALUE)) {
                continue;
            }
            AmbientAudioService.playAttached(player, UnderstorySoundEvents.WORLD_WHISTLE_FAR.get(), SoundSource.AMBIENT, volume, pitch);
        }
        nextWhistleAt = now + WHISTLE_INTERVAL_MIN_TICKS + level.getRandom().nextInt(WHISTLE_INTERVAL_SPREAD_TICKS + 1);
    }

    private static void playPaperDriftIfDue(ServerLevel level, long now) {
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator() || !inHarbor(player, level)) {
                continue;
            }
            String nearestName = null;
            BlockPos nearestPos = null;
            double nearestDistance = Double.MAX_VALUE;
            for (String anchorName : PAPER_SOURCE_ANCHORS) {
                Optional<BlockPos> pos = anchorPos(anchorName);
                if (pos.isEmpty()) {
                    continue;
                }
                double distance = player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(pos.get()));
                if (distance <= PAPER_TRIGGER_RANGE * PAPER_TRIGGER_RANGE && distance < nearestDistance) {
                    nearestName = anchorName;
                    nearestPos = pos.get();
                    nearestDistance = distance;
                }
            }
            if (nearestName == null || now < paperCooldowns.getOrDefault(nearestName, Long.MIN_VALUE)) {
                continue;
            }
            level.playSound(null, nearestPos, UnderstorySoundEvents.WORLD_PAPER_DRIFT.get(), SoundSource.BLOCKS,
                    0.78F, 0.92F + level.getRandom().nextFloat() * 0.16F);
            paperCooldowns.put(nearestName, now + PAPER_COOLDOWN_MIN_TICKS + level.getRandom().nextInt(PAPER_COOLDOWN_SPREAD_TICKS + 1));
        }
    }

    private static void updatePerformanceScene(ServerPlayer player, ServerLevel level) {
        MeasurementService service = MeasurementService.of(level.getServer());
        UUID id = player.getUUID();
        if (service == null || !service.isActive()) {
            harborScenes.remove(id);
            return;
        }
        String explicit = service.activeSceneTag(player);
        String managed = harborScenes.get(id);
        if (explicit != null && (managed == null || !managed.equals(explicit))) {
            harborScenes.remove(id);
            return;
        }
        String scene = harborScene(player);
        if (scene == null) {
            clearHarborScene(player, level.getServer());
            return;
        }
        if (!scene.equals(explicit)) {
            service.noteScene(player, scene, SCENE_REFRESH_MS);
        }
        harborScenes.put(id, scene);
    }

    private static void clearHarborScene(ServerPlayer player, MinecraftServer server) {
        MeasurementService service = MeasurementService.of(server);
        String managed = harborScenes.remove(player.getUUID());
        if (service != null && managed != null) {
            service.clearScene(player, managed);
        }
    }

    private static String harborScene(ServerPlayer player) {
        BlockPos pos = player.blockPosition();
        if (UnreadShipEncounterService.insideBossArena(pos)) {
            return "chapter02_ship";
        }
        if (insideFogMax(player)) {
            return "chapter02_fog_max";
        }
        if (insideCargoDistrict(pos)) {
            return "chapter02_cargo_mountain";
        }
        return null;
    }

    private static boolean insideFogMax(ServerPlayer player) {
        ChapterFogRulesDefinition.FogChapter rule = UnreadHarborFogService.rule();
        if (rule == null) {
            return false;
        }
        int cellX = UnreadHarborFogMath.cellCoord(player.blockPosition().getX(), rule.cellSize());
        int cellZ = UnreadHarborFogMath.cellCoord(player.blockPosition().getZ(), rule.cellSize());
        return UnreadHarborFogMath.densityAtCell(rule, cellX, cellZ) >= 3
                && !UnreadHarborFogService.visualCleared(UnreadHarborFogService.data(player.server), rule, cellX, cellZ);
    }

    private static boolean insideCargoDistrict(BlockPos pos) {
        ReefLayoutDefinition layout = layout();
        if (layout == null) {
            return false;
        }
        for (LayoutRegion region : layout.regions()) {
            if (!"pier_and_cargo_district".equals(region.name())) {
                continue;
            }
            Position origin = region.origin();
            Position size = region.size();
            if (pos.getX() >= origin.x() && pos.getX() < origin.x() + size.x()
                    && pos.getY() >= origin.y() - 8 && pos.getY() < origin.y() + Math.max(12, size.y() + 8)
                    && pos.getZ() >= origin.z() && pos.getZ() < origin.z() + size.z()) {
                return true;
            }
        }
        return false;
    }

    private static ReefLayoutDefinition layout() {
        return UnderstoryContentManager.reefLayout(REEF_ID);
    }

    private static Optional<BlockPos> anchorPos(String name) {
        ReefLayoutDefinition layout = layout();
        if (layout == null) {
            return Optional.empty();
        }
        LayoutAnchor anchor = layout.anchor(name);
        if (anchor == null) {
            return Optional.empty();
        }
        Position p = anchor.position();
        return Optional.of(new BlockPos(p.x(), p.y(), p.z()));
    }

    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            whistleEligibleAt.remove(player.getUUID());
            harborScenes.remove(player.getUUID());
        }
    }

    public static void onServerStopping(ServerStoppingEvent event) {
        clearRuntime();
    }

    private static void clearRuntime() {
        whistleEligibleAt.clear();
        paperCooldowns.clear();
        harborScenes.clear();
        nextWhistleAt = Long.MIN_VALUE;
        whistleInitialized = false;
    }

    /** VS-60用。実時間の20tick境界や乱数間隔を待たず、同じ判定を指定gameTimeで進める。 */
    public static void tickPlayerForVerification(ServerPlayer player, ServerLevel level, long now) {
        tick(level, now);
    }

    public static void setWhistleNextAtForVerification(long gameTime) {
        whistleInitialized = true;
        nextWhistleAt = gameTime;
    }

    public static void setPaperCooldownForVerification(String anchorName, long gameTime) {
        paperCooldowns.put(anchorName, gameTime);
    }

    public static boolean hasWhistleEligibilityForVerification(UUID playerId) {
        return whistleEligibleAt.containsKey(playerId);
    }

    public static boolean hasHarborSceneForVerification(UUID playerId) {
        return harborScenes.containsKey(playerId);
    }

    public static void clearVerificationState() {
        clearRuntime();
    }
}
