package com.understory.letter;

import com.understory.content.ContentDefinitions.ChapterFogRulesDefinition;
import com.understory.foreign.UnderstoryEntities;
import com.understory.molder.MolderEconomyService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** C2-04/N-MOB-003：霧density連動の群体湧き・着陸個体の手紙化・clear後の散開。 */
public final class UnreadCharacterSwarmService {
    private static final Map<MinecraftServer, Map<String, Long>> LAST_SPAWN_BY_ZONE = new HashMap<>();

    private UnreadCharacterSwarmService() {
    }

    /** 群体湧きの gate 条件。VS-55がtickを待たず locked/unlocked 境界を確認する。 */
    public static boolean spawningAllowed(MinecraftServer server) {
        return UnreadHarborFogService.rule() != null
                && UnreadHarborFogService.MODE_ACTIVE.equals(UnreadHarborFogService.mode(server));
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 60 != 0) {
            return;
        }
        MinecraftServer server = event.getServer();
        ChapterFogRulesDefinition.FogChapter rule = UnreadHarborFogService.rule();
        if (rule == null || !UnreadHarborFogService.MODE_ACTIVE.equals(UnreadHarborFogService.mode(server))) {
            return;
        }
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        for (ChapterFogRulesDefinition.FogSpawnZone zone : rule.spawnZones()) {
            tickZone(level, rule, zone);
        }
    }

    public static void onServerStopping(ServerStoppingEvent event) {
        LAST_SPAWN_BY_ZONE.remove(event.getServer());
    }

    private static void tickZone(ServerLevel level, ChapterFogRulesDefinition.FogChapter rule, ChapterFogRulesDefinition.FogSpawnZone zone) {
        MinecraftServer server = level.getServer();
        if (!UnreadHarborFogService.zoneHasUnclearedCells(server, zone)) {
            return;
        }
        if (countGroups(level, zone) >= zone.maxGroups()) {
            return;
        }
        long now = level.getGameTime();
        long lastSpawn = LAST_SPAWN_BY_ZONE.computeIfAbsent(server, unused -> new HashMap<>()).getOrDefault(zone.id(), Long.MIN_VALUE);
        if (lastSpawn != Long.MIN_VALUE && now - lastSpawn < rule.mob().respawnTicks()) {
            return;
        }
        ServerPlayer trigger = nearestPlayer(level, zone, rule.mob().scanRadius());
        if (trigger == null) {
            return;
        }
        BlockPos center = findSpawnPos(level, zone, trigger);
        int density = UnreadHarborFogMath.densityAtBlock(rule, center.getX(), center.getZ());
        if (!spawnPositionOpen(server, center) || level.random.nextDouble() >= spawnWeightForDensity(density)) {
            return;
        }
        int degree = maxNearbyDegree(level, center, rule.mob().scanRadius());
        int size = groupSize(rule.mob(), density, degree, level.random.nextInt(Integer.MAX_VALUE));
        spawnGroup(level, zone, center, size, degree >= 5, rule.mob());
        LAST_SPAWN_BY_ZONE.get(server).put(zone.id(), now);
    }

    /** 局所cellが晴れた場所には新しい群体を出さない。zone全体ではなく発生位置そのものを見る。 */
    public static boolean spawnPositionOpen(MinecraftServer server, BlockPos pos) {
        ChapterFogRulesDefinition.FogChapter rule = UnreadHarborFogService.rule();
        return rule != null
                && !com.understory.encounter.UnreadShipEncounterService.insideBossArena(pos)
                && UnreadHarborFogMath.densityAtBlock(rule, pos.getX(), pos.getZ()) > 0
                && !UnreadHarborFogService.isPositionFogCleared(server, pos);
    }

    /** 霧密度を群体発生率へ写すpure関数。density3ほど湧きやすい。 */
    public static double spawnWeightForDensity(int density) {
        return switch (density) {
            case 3 -> 0.62D;
            case 2 -> 0.42D;
            case 1 -> 0.20D;
            default -> 0.0D;
        };
    }

    /** molder degree5以上で基準の5〜8へ+2する。densityは発生率へ寄せ、個体数へは混ぜない。 */
    public static int groupSize(ChapterFogRulesDefinition.FogMob mob, int density, int maxDegree, int randomSeed) {
        int baseRange = Math.max(1, mob.groupMax() - mob.groupMin() + 1);
        int size = mob.groupMin() + Math.floorMod(randomSeed, baseRange);
        if (maxDegree >= 5) {
            size += mob.molderGroupBonus();
        }
        return Math.max(mob.groupMin(), size);
    }

    private static void spawnGroup(ServerLevel level, ChapterFogRulesDefinition.FogSpawnZone zone, BlockPos center, int size, boolean moldered, ChapterFogRulesDefinition.FogMob mobRule) {
        String groupId = zone.id() + ":" + level.getGameTime();
        for (int i = 0; i < size; i++) {
            UnreadCharacterEntity entity = new UnreadCharacterEntity(UnderstoryEntities.UNREAD_CHARACTER.get(), level);
            double ox = (level.random.nextDouble() - 0.5D) * 4.0D;
            double oy = level.random.nextDouble() * 1.4D;
            double oz = (level.random.nextDouble() - 0.5D) * 4.0D;
            entity.setPos(center.getX() + 0.5D + ox, center.getY() + oy, center.getZ() + 0.5D + oz);
            if (entity.getAttribute(Attributes.MAX_HEALTH) != null) {
                entity.getAttribute(Attributes.MAX_HEALTH).setBaseValue(mobRule.hp());
                entity.setHealth((float) mobRule.hp());
            }
            entity.configureGroup(zone.id(), groupId, moldered);
            level.addFreshEntity(entity);
        }
    }

    private static ServerPlayer nearestPlayer(ServerLevel level, ChapterFogRulesDefinition.FogSpawnZone zone, int scanRadius) {
        BlockPos center = zoneCenter(zone, 66);
        AABB box = new AABB(center).inflate(scanRadius);
        ServerPlayer nearest = null;
        double nearestDistance = Double.MAX_VALUE;
        for (ServerPlayer player : level.getEntitiesOfClass(ServerPlayer.class, box,
                candidate -> candidate.isAlive() && !candidate.isSpectator() && !candidate.isCreative())) {
            double distance = playerDistanceSqrToZone(player, zone);
            if (distance < nearestDistance) {
                nearestDistance = distance;
                nearest = player;
            }
        }
        return nearest;
    }

    private static int maxNearbyDegree(ServerLevel level, BlockPos center, int radius) {
        int maxDegree = 0;
        for (ServerPlayer player : level.getEntitiesOfClass(ServerPlayer.class, new AABB(center).inflate(radius),
                candidate -> candidate.isAlive() && !candidate.isSpectator())) {
            maxDegree = Math.max(maxDegree, MolderEconomyService.degree(player));
        }
        return maxDegree;
    }

    private static double playerDistanceSqrToZone(ServerPlayer player, ChapterFogRulesDefinition.FogSpawnZone zone) {
        int x = Math.max(zone.x(), Math.min(player.blockPosition().getX(), zone.x() + zone.width() - 1));
        int z = Math.max(zone.z(), Math.min(player.blockPosition().getZ(), zone.z() + zone.length() - 1));
        return player.blockPosition().distSqr(new BlockPos(x, player.blockPosition().getY(), z));
    }

    private static BlockPos findSpawnPos(ServerLevel level, ChapterFogRulesDefinition.FogSpawnZone zone, ServerPlayer trigger) {
        double angle = level.random.nextDouble() * Math.PI * 2.0D;
        int radius = 9 + level.random.nextInt(8);
        int x = trigger.blockPosition().getX() + (int) Math.round(Math.cos(angle) * radius);
        int z = trigger.blockPosition().getZ() + (int) Math.round(Math.sin(angle) * radius);
        x = Math.max(zone.x() + 1, Math.min(x, zone.x() + zone.width() - 2));
        z = Math.max(zone.z() + 1, Math.min(z, zone.z() + zone.length() - 2));
        int baseY = trigger.blockPosition().getY() + 2;
        for (int dy = 0; dy <= 5; dy++) {
            BlockPos candidate = new BlockPos(x, baseY + dy, z);
            if (level.isEmptyBlock(candidate) && level.isEmptyBlock(candidate.above())) {
                return candidate;
            }
        }
        for (int dy = 1; dy <= 4; dy++) {
            BlockPos candidate = new BlockPos(x, baseY - dy, z);
            if (level.isEmptyBlock(candidate) && level.isEmptyBlock(candidate.above())) {
                return candidate;
            }
        }
        return new BlockPos(x, baseY, z);
    }

    private static int countGroups(ServerLevel level, ChapterFogRulesDefinition.FogSpawnZone zone) {
        Set<String> groups = new HashSet<>();
        for (UnreadCharacterEntity entity : level.getEntitiesOfClass(UnreadCharacterEntity.class, zoneBox(zone, 12),
                entity -> !entity.isRemoved() && zone.id().equals(entity.zoneId()) && entity.hostileFlying())) {
            groups.add(entity.groupId());
        }
        return groups.size();
    }

    private static AABB zoneBox(ChapterFogRulesDefinition.FogSpawnZone zone, int inflate) {
        return new AABB(zone.x() - inflate, 0, zone.z() - inflate,
                zone.x() + zone.width() + inflate, 255, zone.z() + zone.length() + inflate);
    }

    private static BlockPos zoneCenter(ChapterFogRulesDefinition.FogSpawnZone zone, int y) {
        return new BlockPos(zone.x() + zone.width() / 2, y, zone.z() + zone.length() / 2);
    }

    public static boolean shouldStopHostility(ServerLevel level, UnreadCharacterEntity entity) {
        MinecraftServer server = level.getServer();
        if (!UnreadHarborFogService.MODE_ACTIVE.equals(UnreadHarborFogService.mode(server))) {
            return true;
        }
        return UnreadHarborFogService.isPositionFogCleared(server, entity.blockPosition());
    }

    /** 着陸個体を共有一点物の開封可能手紙へ変換する。zone cap超過時は蓄積させず散開へ戻す。 */
    public static boolean convertToLetter(ServerLevel level, UnreadCharacterEntity source) {
        ChapterFogRulesDefinition.FogChapter rule = UnreadHarborFogService.rule();
        if (rule == null || !UnreadHarborFogService.MODE_ACTIVE.equals(UnreadHarborFogService.mode(level.getServer()))
                || source.bossOwnedForC205() || com.understory.encounter.UnreadShipEncounterService.insideBossArena(source.blockPosition())) {
            return false;
        }
        ChapterFogRulesDefinition.FogSpawnZone zone = null;
        for (ChapterFogRulesDefinition.FogSpawnZone candidate : rule.spawnZones()) {
            if (candidate.id().equals(source.zoneId())) {
                zone = candidate;
                break;
            }
        }
        if (zone == null || UnreadHarborFogService.isPositionFogCleared(level.getServer(), source.blockPosition())) {
            return false;
        }
        ChapterFogRulesDefinition.FogSpawnZone resolvedZone = zone;
        int letters = UnreadHarborFogService.data(level.getServer()).mobLetterCount(resolvedZone.id());
        if (letters >= rule.mob().maxLandedLettersPerZone()) {
            return false;
        }
        SealedLetterEntity letter = new SealedLetterEntity(UnderstoryEntities.SEALED_LETTER.get(), level);
        letter.configureMobShared(zone.id());
        letter.setPos(source.getX(), source.getY(), source.getZ());
        letter.setYRot(source.getYRot());
        letter.setXRot(source.getXRot());
        boolean added = level.addFreshEntity(letter);
        if (added) {
            UnreadHarborFogService.data(level.getServer()).incrementMobLetterCount(zone.id());
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.ASH,
                    source.getX(), source.getY() + 0.1D, source.getZ(), 8, 0.15D, 0.08D, 0.15D, 0.01D);
        }
        return added;
    }

    /** VS-55用に、hidden sectionへ入ったばかりの新規群体も数える。本番cap判定には使わない。 */
    public static java.util.List<UnreadCharacterEntity> zoneMobsIncludingHiddenForVerification(ServerLevel level, String zoneId) {
        ChapterFogRulesDefinition.FogChapter rule = UnreadHarborFogService.rule();
        if (rule == null) {
            return java.util.List.of();
        }
        for (ChapterFogRulesDefinition.FogSpawnZone zone : rule.spawnZones()) {
            if (!zone.id().equals(zoneId)) {
                continue;
            }
            return com.understory.persistence.PersistentEntityLifecycleService.scan(
                    level,
                    UnreadCharacterEntity.class,
                    com.understory.persistence.PersistentEntityLifecycleService.SearchArea.aroundBox(zoneBox(zone, 12)),
                    entity -> !entity.isRemoved() && zone.id().equals(entity.zoneId()) && entity.hostileFlying())
                    .matches().stream()
                    .map(com.understory.persistence.PersistentEntityLifecycleService.EntityMatch::entity)
                    .toList();
        }
        return java.util.List.of();
    }

    /** VS-55が自然湧きtick本体を少数回だけ通す入口。戻り値はこの呼び出しで新しい群体が出たか。 */
    public static boolean tickZoneForVerification(ServerLevel level, String zoneId) {
        ChapterFogRulesDefinition.FogChapter rule = UnreadHarborFogService.rule();
        if (rule == null) {
            return false;
        }
        for (ChapterFogRulesDefinition.FogSpawnZone zone : rule.spawnZones()) {
            if (!zone.id().equals(zoneId)) {
                continue;
            }
            int before = zoneMobsIncludingHiddenForVerification(level, zone.id()).stream().map(UnreadCharacterEntity::groupId).collect(java.util.stream.Collectors.toSet()).size();
            tickZone(level, rule, zone);
            int after = zoneMobsIncludingHiddenForVerification(level, zone.id()).stream().map(UnreadCharacterEntity::groupId).collect(java.util.stream.Collectors.toSet()).size();
            return after > before;
        }
        return false;
    }

    /** VS-55/将来のboss検証用の決定的spawn入口。 */
    public static int forceSpawnZone(ServerLevel level, String zoneId, int size, boolean moldered) {
        ChapterFogRulesDefinition.FogChapter rule = UnreadHarborFogService.rule();
        if (rule == null) {
            return 0;
        }
        for (ChapterFogRulesDefinition.FogSpawnZone zone : rule.spawnZones()) {
            if (!zone.id().equals(zoneId)) {
                continue;
            }
            BlockPos center = zoneCenter(zone, 67);
            int count = Math.max(1, size);
            spawnGroup(level, zone, center, count, moldered, rule.mob());
            return count;
        }
        return 0;
    }
}
