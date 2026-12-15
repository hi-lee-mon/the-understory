package com.understory.molder;

import com.understory.encounter.EncounterStateMachine;
import com.understory.item.UnderstoryItems;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Silverfish;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.List;

/** S2-02：棄てられた素材の精の最小行動。骨格は Silverfish、撃破は消去でなく静まりと素材の返却。 */
public final class ScrapSpiritService {
    private static final String TAG = "understory_scrap_spirit";
    private static final String ID_KEY = "understory_spirit_id";
    private static final String KIND = "scrap_spirit";
    private static final double BASE_APPROACH_RANGE = 16.0D;
    private static final int WINDUP_TICKS = 16;
    private static final int ATTACK_COOLDOWN_TICKS = 20;
    private static final String WINDUP_KEY = "understory_spirit_windup";
    private static final String COOLDOWN_KEY = "understory_spirit_attack_cooldown";
    private static final List<SpawnSpec> SPAWNS = List.of(
            new SpawnSpec("spirit_hollow_1", new BlockPos(-3, 63, 57)),
            new SpawnSpec("spirit_hollow_2", new BlockPos(-8, 63, 54)),
            new SpawnSpec("spirit_forest_gate", new BlockPos(252, 67, 76))
    );

    private record SpawnSpec(String id, BlockPos pos) {
    }

    private ScrapSpiritService() {
    }

    public static boolean isScrapSpirit(Entity entity) {
        return entity instanceof Silverfish silverfish
                && (silverfish.getPersistentData().getBoolean(TAG) || silverfish.getTags().contains(TAG));
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        ServerLevel level = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        if (event.getServer().getTickCount() % 100 == 0) {
            ensureSpirits(level);
        }
        if (event.getServer().getTickCount() % 5 == 0) {
            tickActiveSpirits(level);
        }
    }

    private static void tickActiveSpirits(ServerLevel level) {
        MolderEconomyData data = MolderEconomyData.get(level.getServer());
        for (SpawnSpec spec : SPAWNS) {
            MolderEconomyData.CreatureRecord record = data.creature(spec.id(), KIND, spec.pos().asLong());
            if (record.entityUuid == null || !(level.getEntity(record.entityUuid) instanceof Silverfish spirit) || !isScrapSpirit(spirit)) {
                continue;
            }
            tickSpirit(level, spirit, record.phase == EncounterStateMachine.Phase.STILLED);
        }
    }

    /** 自動検証でも同じ最小行動を刻める公開入口。 */
    public static void evaluateSpirit(ServerLevel level, Silverfish spirit) {
        String id = spirit.getPersistentData().getString(ID_KEY);
        MolderEconomyData.CreatureRecord record = MolderEconomyData.get(level.getServer())
                .creature(id, KIND, spirit.blockPosition().asLong());
        tickSpirit(level, spirit, record.phase == EncounterStateMachine.Phase.STILLED);
    }

    private static void tickSpirit(ServerLevel level, Silverfish spirit, boolean stilled) {
        if (stilled || spirit.isRemoved() || !spirit.isAlive()) {
            return;
        }
        int cooldown = spirit.getPersistentData().getInt(COOLDOWN_KEY);
        if (cooldown > 0) {
            spirit.getPersistentData().putInt(COOLDOWN_KEY, Math.max(0, cooldown - 5));
        }
        ServerPlayer nearest = nearestPlayer(level, spirit);
        if (nearest == null) {
            spirit.getPersistentData().putInt(WINDUP_KEY, 0);
            return;
        }
        lookAt(spirit, nearest);
        double distance = spirit.distanceToSqr(nearest);
        if (distance > 1.35D * 1.35D) {
            net.minecraft.world.phys.Vec3 toward = nearest.position().subtract(spirit.position());
            if (toward.lengthSqr() > 1.0E-4) {
                spirit.move(MoverType.SELF, toward.normalize().scale(0.055D));
            }
            spirit.getPersistentData().putInt(WINDUP_KEY, 0);
            return;
        }
        if (cooldown > 0) {
            return;
        }
        int windup = spirit.getPersistentData().getInt(WINDUP_KEY) + 5;
        spirit.getPersistentData().putInt(WINDUP_KEY, windup);
        if (windup == 10) {
            level.sendParticles(ParticleTypes.SMOKE, spirit.getX(), spirit.getY() + 0.35D, spirit.getZ(),
                    4, 0.12D, 0.08D, 0.12D, 0.01D);
        }
        if (windup >= WINDUP_TICKS) {
            spirit.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
            nearest.hurt(spirit.damageSources().mobAttack(spirit), 2.0F);
            spirit.getPersistentData().putInt(WINDUP_KEY, 0);
            spirit.getPersistentData().putInt(COOLDOWN_KEY, ATTACK_COOLDOWN_TICKS);
        }
    }

    private static ServerPlayer nearestPlayer(ServerLevel level, Silverfish spirit) {
        ServerPlayer nearest = null;
        double nearestDistance = Double.MAX_VALUE;
        for (ServerPlayer player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) {
                continue;
            }
            double range = BASE_APPROACH_RANGE * MolderEconomyService.scrapSpiritApproachRangeMultiplier(
                    MolderEconomyService.degree(player));
            double distance = spirit.distanceToSqr(player);
            if (distance <= range * range && distance < nearestDistance) {
                nearest = player;
                nearestDistance = distance;
            }
        }
        return nearest;
    }

    private static void lookAt(Silverfish spirit, ServerPlayer target) {
        double dx = target.getX() - spirit.getX();
        double dz = target.getZ() - spirit.getZ();
        float yaw = (float) (Math.atan2(dz, dx) * 180.0D / Math.PI) - 90.0F;
        spirit.setYRot(yaw);
        spirit.setYHeadRot(yaw);
    }

    public static void ensureSpirits(ServerLevel level) {
        MolderEconomyData data = MolderEconomyData.get(level.getServer());
        for (SpawnSpec spec : SPAWNS) {
            // 高さ参照の前にチャンクをフル生成させる。未生成時のgetHeightは-64を返し、虚空湧きへ繋がる。
            level.getChunkSource().getChunk(spec.pos().getX() >> 4, spec.pos().getZ() >> 4, true);
            BlockPos spawnPos = surfaceSpawnPos(level, spec);
            if (spawnPos.getY() <= level.getMinBuildHeight()) {
                continue;
            }
            MolderEconomyData.CreatureRecord record = data.creature(spec.id(), KIND, spawnPos.asLong());
            Silverfish existing = findExisting(level, record, spec, spawnPos);
            if (existing != null) {
                record.entityUuid = existing.getUUID();
                configure(existing, spec.id(), record.phase == EncounterStateMachine.Phase.STILLED);
                continue;
            }
            if (record.phase == EncounterStateMachine.Phase.STILLED) {
                continue;
            }
            if (record.entityUuid != null) {
                // 未読込/非可視チャンクでは level.getEntity が null でも実体は残りうる。
                // 共有台帳を正本にして、再起動時や無人時の重複湧きを防ぐ。
                continue;
            }
            Silverfish spirit = new Silverfish(EntityType.SILVERFISH, level);
            spirit.setPos(spawnPos.getX() + 0.5D, spawnPos.getY() + 0.2D, spawnPos.getZ() + 0.5D);
            configure(spirit, spec.id(), false);
            if (level.addFreshEntity(spirit)) {
                record.entityUuid = spirit.getUUID();
            }
        }
        data.touch();
    }

    private static BlockPos surfaceSpawnPos(ServerLevel level, SpawnSpec spec) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, spec.pos().getX(), spec.pos().getZ());
        return new BlockPos(spec.pos().getX(), y, spec.pos().getZ());
    }

    private static Silverfish findExisting(ServerLevel level, MolderEconomyData.CreatureRecord record, SpawnSpec spec, BlockPos spawnPos) {
        if (record.entityUuid != null && level.getEntity(record.entityUuid) instanceof Silverfish byUuid && isScrapSpirit(byUuid)) {
            return byUuid;
        }
        List<Silverfish> nearby = level.getEntitiesOfClass(Silverfish.class,
                AABB.ofSize(net.minecraft.world.phys.Vec3.atCenterOf(spawnPos), 12.0D, 8.0D, 12.0D),
                silverfish -> isScrapSpirit(silverfish)
                        && (record.id.equals(silverfish.getPersistentData().getString(ID_KEY))
                        || silverfish.getPersistentData().getString(ID_KEY).isEmpty()));
        return nearby.isEmpty() ? null : nearby.getFirst();
    }

    private static void configure(Silverfish spirit, String id, boolean stilled) {
        spirit.getPersistentData().putBoolean(TAG, true);
        spirit.getPersistentData().putString(ID_KEY, id);
        spirit.addTag(TAG);
        spirit.setPersistenceRequired();
        if (spirit.getAttribute(Attributes.MAX_HEALTH) != null) {
            spirit.getAttribute(Attributes.MAX_HEALTH).setBaseValue(14.0D);
        }
        if (!stilled && !spirit.getPersistentData().getBoolean("understory_spirit_initialized")) {
            spirit.setHealth(14.0F);
            spirit.getPersistentData().putBoolean("understory_spirit_initialized", true);
        } else if (!stilled && spirit.getHealth() > 14.0F) {
            spirit.setHealth(14.0F);
        }
        spirit.setCustomName(Component.literal(stilled ? "静まった素材の精" : "蠢く没素材"));
        spirit.setCustomNameVisible(true);
        spirit.setNoAi(true);
        spirit.setInvulnerable(stilled);
    }

    /** 致死入力はダメージ処理へ入る前に遮断する。軽減後の端数や死亡ログ漏れを残さず、静まりを確定させる。 */
    public static void onLivingIncomingDamage(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof Silverfish spirit) || !isScrapSpirit(spirit) || spirit.level().isClientSide) {
            return;
        }
        MolderEconomyData data = MolderEconomyData.get(spirit.getServer());
        String id = spirit.getPersistentData().getString(ID_KEY);
        if (id.isEmpty()) {
            id = "spirit:" + spirit.getUUID();
        }
        MolderEconomyData.CreatureRecord record = data.creature(id, KIND, spirit.blockPosition().asLong());
        if (record.phase == EncounterStateMachine.Phase.STILLED) {
            event.setCanceled(true);
            return;
        }
        if (event.getAmount() >= spirit.getHealth()) {
            event.setCanceled(true);
            spirit.setHealth(1.0F);
            stillSpirit(spirit, record, id, event.getSource());
        }
    }

    /** 致死ダメージを1残しへ抑える二段目の保険。通常はincomingで遮断済み。 */
    public static void onLivingDamagePre(LivingDamageEvent.Pre event) {
        if (!(event.getEntity() instanceof Silverfish spirit) || !isScrapSpirit(spirit) || spirit.level().isClientSide) {
            return;
        }
        MolderEconomyData data = MolderEconomyData.get(spirit.getServer());
        String id = spirit.getPersistentData().getString(ID_KEY);
        if (id.isEmpty()) {
            id = "spirit:" + spirit.getUUID();
        }
        MolderEconomyData.CreatureRecord record = data.creature(id, KIND, spirit.blockPosition().asLong());
        if (record.phase == EncounterStateMachine.Phase.STILLED) {
            event.setNewDamage(0.0F);
            return;
        }
        float health = spirit.getHealth();
        if (event.getNewDamage() >= health) {
            event.setNewDamage(Math.max(0.0F, health - 1.0F));
            stillSpirit(spirit, record, id, event.getSource());
        }
    }

    public static void onLivingDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof Silverfish spirit) || !isScrapSpirit(spirit) || spirit.level().isClientSide) {
            return;
        }
        String id = spirit.getPersistentData().getString(ID_KEY);
        if (id.isEmpty()) {
            id = "spirit:" + spirit.getUUID();
        }
        MolderEconomyData.CreatureRecord record = MolderEconomyData.get(spirit.getServer())
                .creature(id, KIND, spirit.blockPosition().asLong());
        event.setCanceled(true);
        spirit.setHealth(1.0F);
        if (record.phase != EncounterStateMachine.Phase.STILLED) {
            stillSpirit(spirit, record, id, event.getSource());
        }
    }

    private static void stillSpirit(Silverfish spirit, MolderEconomyData.CreatureRecord record, String id, net.minecraft.world.damagesource.DamageSource source) {
        MolderEconomyData data = MolderEconomyData.get(spirit.getServer());
        record.phase = EncounterStateMachine.Phase.STILLED;
        record.entityUuid = spirit.getUUID();
        record.pos = spirit.blockPosition().asLong();
        record.stilledAtGameTime = spirit.level().getGameTime();
        if (source.getEntity() instanceof ServerPlayer player) {
            record.stilledBy = player.getUUID();
            MolderEconomyService.applyContributionRecovery(player);
        }
        data.touch();
        configure(spirit, id, true);
        spawnMaterial(levelOf(spirit), spirit.blockPosition(), id);
    }

    private static ServerLevel levelOf(Silverfish spirit) {
        return (ServerLevel) spirit.level();
    }

    private static void spawnMaterial(ServerLevel level, BlockPos pos, String spiritId) {
        ItemStack stack = new ItemStack(UnderstoryItems.MOLDER_PLANK.get(), 1);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("静まった素材"));
        MolderRemnantService.spawn(level, pos, com.understory.salvage.ContentPlacementIds.spiritMaterial(spiritId), stack);
        level.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5D, pos.getY() + 0.8D, pos.getZ() + 0.5D,
                18, 0.2D, 0.3D, 0.2D, 0.02D);
    }
}
