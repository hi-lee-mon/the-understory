package com.understory.encounter;

import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.item.UnderstoryDataComponents;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** S2-04：月下の小島の固定核小遭遇。序章の動的呼び水とは別台帳にし、装置の指し先へは載せない。 */
public final class MoonlitTrialService {
    public static final String ENCOUNTER_KEY = "moonlit_trial";
    public static final String DATA_NAME = "understory_moonlit_trial";
    public static final String CORE_PLACEMENT_ID = "understory:vs32_moonlit_trial_core";
    private static final int TICK_INTERVAL = 20;
    private static final int EXPOSE_TIMEOUT_TICKS = 30 * 20;
    private static final int EMPTY_REARM_TICKS = 5 * 20;
    private static final double PARTICIPANT_RANGE = 12.0D;
    private static final double EMPTY_RANGE = 24.0D;
    private static final ResourceLocation MOONLIT_ISLET = ResourceLocation.fromNamespaceAndPath(com.understory.TheUnderstory.MODID, "moonlit_islet");

    private MoonlitTrialService() {
    }

    public static SmallEncounterData data(MinecraftServer server) {
        return server.overworld().getDataStorage()
                .computeIfAbsent(SmallEncounterData.factory(), DATA_NAME);
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % TICK_INTERVAL == 0) {
            tickEncounterService(event.getServer());
        }
    }

    public static void tickEncounterService(MinecraftServer server) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        SmallEncounterData data = data(server);
        ensureFixedCore(data);
        MolderMassEntity mass = ensureMass(level, data);
        if (mass != null) {
            updateEncounter(level, data, mass);
        }
    }

    /** 検証用に即時同期する。 */
    public static MolderMassEntity syncNow(ServerLevel level) {
        SmallEncounterData data = data(level.getServer());
        ensureFixedCore(data);
        return ensureMass(level, data);
    }

    private static void ensureFixedCore(SmallEncounterData data) {
        if (data.phase() == EncounterStateMachine.Phase.COMPLETED || CORE_PLACEMENT_ID.equals(data.coreDeliveryId())) {
            return;
        }
        data.selectDeliveryCore(CORE_PLACEMENT_ID);
        data.transition(EncounterStateMachine.Phase.WAITING);
    }

    private static MolderMassEntity ensureMass(ServerLevel level, SmallEncounterData data) {
        BlockPos anchor = hollowAnchor();
        if (anchor == null) {
            return null;
        }
        MolderMassEntity mass = null;
        if (!level.isLoaded(anchor)) {
            return null;
        }
        Optional<UUID> savedUuid = data.entityUuidParsed();
        if (savedUuid.isPresent()) {
            Entity entity = level.getEntity(savedUuid.get());
            if (entity instanceof MolderMassEntity found && !found.isRemoved()
                    && ENCOUNTER_KEY.equals(found.encounterKey())) {
                mass = found;
            }
        }
        List<MolderMassEntity> nearby = level.getEntitiesOfClass(MolderMassEntity.class, new AABB(anchor).inflate(16.0D),
                candidate -> !candidate.isRemoved() && ENCOUNTER_KEY.equals(candidate.encounterKey()));
        if (!nearby.isEmpty()) {
            MolderMassEntity keep = mass;
            if (keep == null) {
                keep = nearby.get(0);
            }
            for (MolderMassEntity duplicate : nearby) {
                if (duplicate != keep) {
                    duplicate.discard();
                }
            }
            mass = keep;
        }
        if (mass == null) {
            mass = new MolderMassEntity(com.understory.foreign.UnderstoryEntities.MOLDER_MASS.get(), level);
            mass.encounterKey(ENCOUNTER_KEY);
            BlockPos spawn = surfacePosition(level, anchor);
            mass.moveTo(spawn.getX() + 0.5D, spawn.getY(), spawn.getZ() + 0.5D, 0.0F, 0.0F);
            mass.restorePhase(data.phase(), data.phaseTicks());
            applyScaledMaxHealth(mass, data.scaledMaxHealth(), data.savedHealth());
            if (!level.addFreshEntity(mass)) {
                return null;
            }
        } else if (!ENCOUNTER_KEY.equals(mass.encounterKey())) {
            mass.encounterKey(ENCOUNTER_KEY);
        }
        data.entityUuid(mass.getUUID());
        findCoreObject(level, true);
        if (!mass.isAlive() && data.phase() != EncounterStateMachine.Phase.COMPLETED) {
            mass.setHealth(Math.max(1.0F, data.scaledMaxHealth()));
        }
        return mass;
    }

    private static void updateEncounter(ServerLevel level, SmallEncounterData data, MolderMassEntity mass) {
        long gameTime = level.getGameTime();
        data.tickPhase();
        if (data.phase() != mass.stateMachine().phase()) {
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
        float newMax = MolderMassService.scaledMaxHealth(data.participantCount());
        data.scaledMaxHealth(newMax);
        applyScaledMaxHealth(mass, newMax, Math.max(1.0F, newMax - damageDone));
    }

    private static void applyScaledMaxHealth(MolderMassEntity mass, float maxHealth, float health) {
        if (mass.getAttribute(Attributes.MAX_HEALTH) != null) {
            mass.getAttribute(Attributes.MAX_HEALTH).setBaseValue(maxHealth);
        }
        mass.setHealth(health > 0.0F ? Math.min(maxHealth, health) : maxHealth);
    }

    public static void onMassDamaged(MolderMassEntity mass, net.minecraft.world.damagesource.DamageSource source) {
        if (!(mass.level() instanceof ServerLevel level) || !mass.stateMachine().inCombat()) {
            return;
        }
        SmallEncounterData data = data(level.getServer());
        if (source.getEntity() instanceof ServerPlayer player && data.addParticipant(player.getUUID())) {
            rescaleHealth(mass, data);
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
        exposeCore(level, mass);
        markPersonalUnfinished(level, data, "exposed");
        level.playSound(null, mass.blockPosition(), SoundEvents.SLIME_SQUISH_SMALL, SoundSource.HOSTILE, 0.8F, 0.55F);
    }

    private static void rearmEncounter(ServerLevel level, SmallEncounterData data, MolderMassEntity mass, long gameTime) {
        lockCore(level);
        data.unfinished(true);
        data.transition(EncounterStateMachine.Phase.WAITING);
        data.exposedAtGameTime(0L);
        data.emptySinceGameTime(-1L);
        float max = MolderMassService.scaledMaxHealth(data.participantCount());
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
            float max = MolderMassService.scaledMaxHealth(data.participantCount());
            data.scaledMaxHealth(max);
            data.savedHealth(max);
            mass.rewindToWaiting(max);
            data.transition(EncounterStateMachine.Phase.WAITING);
        }
    }

    public static void onOriginPicked(ServerPlayer player, String placementId) {
        if (!CORE_PLACEMENT_ID.equals(placementId)) {
            return;
        }
        MinecraftServer server = player.getServer();
        SmallEncounterData data = data(server);
        if (data.phase() != EncounterStateMachine.Phase.STILLED) {
            return;
        }
        data.transition(EncounterStateMachine.Phase.COMPLETED);
        data.completedBy(player.getUUID());
        data.completedAtGameTime(player.serverLevel().getGameTime());
        data.unfinished(false);
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level != null) {
            MolderMassEntity mass = ensureMass(level, data);
            if (mass != null) {
                mass.complete();
            }
        }
        CompoundTag state = SmallEncounterPersonalRecords.beginWrite(player);
        state.putInt("schema_version", 1);
        state.putString("site", ENCOUNTER_KEY);
        state.putString("result", "reclaimed");
        state.putString("choice", "end");
        state.putBoolean("unfinished_page", false);
        state.putBoolean("fixed_core", true);
        state.putLong("completed_game_time", player.serverLevel().getGameTime());
        SmallEncounterPersonalRecords.putSiteRecord(player, ENCOUNTER_KEY, state);
        markPersonalCompletedForParticipants(server, data, player.getUUID(), player.serverLevel().getGameTime());
    }

    private static void markPersonalCompletedForParticipants(MinecraftServer server, SmallEncounterData data, UUID picker, long gameTime) {
        for (UUID participant : data.participants()) {
            if (participant.equals(picker)) {
                continue;
            }
            ServerPlayer participantPlayer = server.getPlayerList().getPlayer(participant);
            if (participantPlayer == null) {
                continue;
            }
            CompoundTag state = SmallEncounterPersonalRecords.beginWrite(participantPlayer);
            state.putInt("schema_version", 1);
            state.putString("site", ENCOUNTER_KEY);
            state.putString("result", "witnessed_end");
            state.putString("choice", "end");
            state.putBoolean("unfinished_page", false);
            state.putBoolean("fixed_core", true);
            state.putLong("completed_game_time", gameTime);
            SmallEncounterPersonalRecords.putSiteRecord(participantPlayer, ENCOUNTER_KEY, state);
        }
    }

    private static void markPersonalUnfinished(ServerLevel level, SmallEncounterData data, String cause) {
        long gameTime = level.getGameTime();
        for (UUID participant : data.participants()) {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(participant);
            if (player != null) {
                markPersonalUnfinishedForPlayer(player, cause, gameTime);
            }
        }
    }

    public static void markPersonalUnfinishedForPlayer(ServerPlayer player, String cause, long gameTime) {
        CompoundTag state = SmallEncounterPersonalRecords.beginWrite(player);
        state.putInt("schema_version", 1);
        state.putString("site", ENCOUNTER_KEY);
        state.putString("result", "unfinished");
        state.putString("choice", "left".equals(cause) ? "leave" : "undecided");
        state.putBoolean("unfinished_page", true);
        state.putBoolean("fixed_core", true);
        state.putLong("unfinished_since_game_time", gameTime);
        SmallEncounterPersonalRecords.putSiteRecord(player, ENCOUNTER_KEY, state);
    }

    public static boolean isPickupLocked(MinecraftServer server, String placementId) {
        if (!CORE_PLACEMENT_ID.equals(placementId)) {
            return false;
        }
        SmallEncounterData data = data(server);
        return data.phase() != EncounterStateMachine.Phase.STILLED;
    }

    private static void exposeCore(ServerLevel level, MolderMassEntity mass) {
        SalvageObjectEntity core = findCoreObject(level, true);
        if (core == null) {
            return;
        }
        var stack = core.carriedItem();
        stack.set(UnderstoryDataComponents.SMALL_ENCOUNTER_EXPOSED.get(), true);
        core.configure(core.placementId(), core.layer(), core.lorePageId(), core.targetUuid(), stack);
        core.setPos(mass.getX() + 0.9D, mass.getY() + 0.25D, mass.getZ() + 0.2D);
    }

    private static void lockCore(ServerLevel level) {
        SalvageObjectEntity core = findCoreObject(level, false);
        if (core == null) {
            return;
        }
        var stack = core.carriedItem();
        stack.remove(UnderstoryDataComponents.SMALL_ENCOUNTER_EXPOSED.get());
        core.configure(core.placementId(), core.layer(), core.lorePageId(), core.targetUuid(), stack);
    }

    private static SalvageObjectEntity findCoreObject(ServerLevel level, boolean materialize) {
        BlockPos anchor = hollowAnchor();
        if (anchor == null) {
            return null;
        }
        if (materialize) {
            PlacementDefinition placement = UnderstoryContentManager.placements()
                    .get(ResourceLocation.parse(CORE_PLACEMENT_ID));
            if (placement != null) {
                Optional<Position> resolved = ContentPlacementService.resolvePosition(placement);
                resolved.ifPresent(pos -> ContentPlacementService.materialize(level, CORE_PLACEMENT_ID, placement, pos));
            }
        }
        List<SalvageObjectEntity> objects = level.getEntitiesOfClass(SalvageObjectEntity.class,
                new AABB(anchor).inflate(12.0D, 8.0D, 12.0D),
                entity -> CORE_PLACEMENT_ID.equals(entity.placementId()) && !entity.isRemoved());
        return objects.isEmpty() ? null : objects.get(0);
    }

    public static BlockPos hollowAnchor() {
        ReefLayoutDefinition reef = UnderstoryContentManager.reefLayout(MOONLIT_ISLET);
        if (reef == null) {
            return null;
        }
        LayoutAnchor anchor = reef.anchor("moonlit_trial_hollow");
        if (anchor == null) {
            return null;
        }
        return new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z());
    }

    public static BlockPos vistaAnchor() {
        ReefLayoutDefinition reef = UnderstoryContentManager.reefLayout(MOONLIT_ISLET);
        if (reef == null) {
            return null;
        }
        LayoutAnchor anchor = reef.anchor("moonlit_vista_rim");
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
