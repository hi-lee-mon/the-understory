package com.understory.molder;

import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.PlacementIdMigration;
import com.understory.encounter.EncounterStateMachine;
import com.understory.item.UnderstoryItems;
import com.understory.village.VillageNpcService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** S2-02：環礁住人の警戒・敵対・静まり。見た目の村人骨格は既存のまま、状態だけ共通状態機械へ載せる。 */
public final class ResidentMolderService {
    private static final String KIND = "resident";
    private static final BlockPos MOON_FOREST_CENTER = new BlockPos(310, 66, 20);
    private static final double SCAN_RADIUS = 90.0D;
    private static final int HOSTILE_WINDUP_TICKS = 24;
    private static final int HOSTILE_COOLDOWN_TICKS = 24;
    private static final int HOSTILE_DECAY_TICKS = 1_200;
    private static final float NEUTRAL_HEALTH = 20.0F;
    private static final float HOSTILE_HEALTH = 28.0F;
    private static final String WINDUP_KEY = "understory_resident_windup";
    private static final String COOLDOWN_KEY = "understory_resident_attack_cooldown";
    private static final String HOSTILE_AWAY_KEY = "understory_resident_hostile_away_ticks";

    private ResidentMolderService() {
    }

    public static boolean isManagedResident(Entity entity) {
        return entity instanceof Villager villager && isReefResident(villager);
    }

    private static boolean isReefResident(Villager villager) {
        return VillageNpcService.roleOf(villager).startsWith("reef_resident_");
    }

    private static String recordId(Villager villager) {
        String placement = villager.getPersistentData().getString(VillageNpcService.PLACEMENT_TAG);
        if (!placement.isEmpty()) {
            return PlacementIdMigration.canonicalize(placement);
        }
        return "resident:" + villager.getUUID();
    }

    public static MolderEconomyData.CreatureRecord record(MinecraftServer server, Villager villager) {
        return MolderEconomyData.get(server).creature(recordId(villager), KIND, villager.blockPosition().asLong());
    }

    public static EncounterStateMachine.Phase phaseOf(MinecraftServer server, Villager villager) {
        return record(server, villager).phase;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 5 != 0) {
            return;
        }
        ServerLevel level = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        AABB box = AABB.ofSize(Vec3.atCenterOf(MOON_FOREST_CENTER), SCAN_RADIUS * 2.0D, 40.0D, SCAN_RADIUS * 2.0D);
        List<Villager> residents = level.getEntitiesOfClass(Villager.class, box, ResidentMolderService::isReefResident);
        for (Villager resident : residents) {
            tickResident(level, resident);
        }
    }

    /** 自動検証でも同じ状態遷移を通す公開入口。 */
    public static void evaluateResident(ServerLevel level, Villager resident) {
        tickResident(level, resident);
    }

    private static void tickResident(ServerLevel level, Villager resident) {
        MolderEconomyData data = MolderEconomyData.get(level.getServer());
        MolderEconomyData.CreatureRecord record = record(level.getServer(), resident);
        if (record.phase != EncounterStateMachine.Phase.STILLED) {
            enforcePlacementBoundary(resident);
        }
        if (record.entityUuid == null || !record.entityUuid.equals(resident.getUUID())) {
            record.entityUuid = resident.getUUID();
            record.pos = resident.blockPosition().asLong();
        }

        ServerPlayer nearest = nearestPlayer(level, resident, 24.0D);
        EncounterStateMachine.Phase desired = desiredPhase(record, resident, nearest);
        if (record.phase == EncounterStateMachine.Phase.HOSTILE && desired != EncounterStateMachine.Phase.HOSTILE) {
            int awayTicks = resident.getPersistentData().getInt(HOSTILE_AWAY_KEY) + 5;
            if (awayTicks < HOSTILE_DECAY_TICKS) {
                resident.getPersistentData().putInt(HOSTILE_AWAY_KEY, awayTicks);
                desired = EncounterStateMachine.Phase.HOSTILE;
            } else {
                resident.getPersistentData().putInt(HOSTILE_AWAY_KEY, 0);
                record.decayedHostile = true;
                desired = EncounterStateMachine.Phase.ALERT;
            }
        } else {
            resident.getPersistentData().putInt(HOSTILE_AWAY_KEY, 0);
        }
        if (record.phase != EncounterStateMachine.Phase.STILLED && record.phase != desired) {
            record.phase = desired;
            resident.getPersistentData().putInt(WINDUP_KEY, 0);
        }

        applyPhaseBody(resident, record.phase);
        if (record.phase == EncounterStateMachine.Phase.ALERT) {
            alertMove(resident, nearest);
        } else if (record.phase == EncounterStateMachine.Phase.HOSTILE) {
            hostileTick(level, resident, nearest);
        }
        data.touch();
    }

    private static EncounterStateMachine.Phase desiredPhase(MolderEconomyData.CreatureRecord record, Villager resident, ServerPlayer nearest) {
        if (record.phase == EncounterStateMachine.Phase.STILLED) {
            return EncounterStateMachine.Phase.STILLED;
        }
        boolean attackHostile = nearbyAttackerCountAtLeast(record, resident, 2);
        boolean attackAlert = nearbyAttackerCountAtLeast(record, resident, 1);
        int highestDegree = highestNearbyDegree(resident);
        if (attackHostile || (highestDegree >= 8 && "reef_resident_pick".equals(VillageNpcService.roleOf(resident)))) {
            return EncounterStateMachine.Phase.HOSTILE;
        }
        if (attackAlert || highestDegree >= 5 || record.decayedHostile) {
            return EncounterStateMachine.Phase.ALERT;
        }
        return EncounterStateMachine.Phase.WAITING;
    }

    private static boolean nearbyAttackerCountAtLeast(MolderEconomyData.CreatureRecord record, Villager resident, int threshold) {
        if (!(resident.level() instanceof ServerLevel level)) {
            return false;
        }
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(resident) <= 24.0D * 24.0D
                    && record.attackCount(player.getUUID()) >= threshold) {
                return true;
            }
        }
        return false;
    }

    private static int highestNearbyDegree(Villager resident) {
        if (!(resident.level() instanceof ServerLevel level)) {
            return 0;
        }
        int highest = 0;
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(resident) <= 20.0D * 20.0D) {
                highest = Math.max(highest, player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).molderDegree());
            }
        }
        return highest;
    }

    private static ServerPlayer nearestPlayer(ServerLevel level, Villager resident, double range) {
        return level.players().stream()
                .filter(player -> player.isAlive() && !player.isSpectator() && player.distanceToSqr(resident) <= range * range)
                .min(Comparator.comparingDouble(player -> player.distanceToSqr(resident))).orElse(null);
    }

    private static void applyPhaseBody(Villager resident, EncounterStateMachine.Phase phase) {
        resident.setNoAi(true);
        resident.setInvulnerable(phase == EncounterStateMachine.Phase.STILLED);
        AttributeInstance maxHealth = resident.getAttribute(Attributes.MAX_HEALTH);
        if (maxHealth != null) {
            float targetMax = phase == EncounterStateMachine.Phase.HOSTILE ? HOSTILE_HEALTH : NEUTRAL_HEALTH;
            float previousMax = (float) maxHealth.getBaseValue();
            if (Math.abs(previousMax - targetMax) > 0.001F) {
                maxHealth.setBaseValue(targetMax);
                if (phase == EncounterStateMachine.Phase.HOSTILE) {
                    resident.setHealth(HOSTILE_HEALTH);
                } else if (resident.getHealth() > targetMax) {
                    resident.setHealth(targetMax);
                }
            }
        }
        if (phase == EncounterStateMachine.Phase.HOSTILE) {
            resident.setCustomName(Component.literal("揺らぐ住人"));
            resident.setCustomNameVisible(true);
        } else if (phase == EncounterStateMachine.Phase.STILLED) {
            resident.setCustomName(Component.literal("静まった住人"));
            resident.setCustomNameVisible(true);
        } else if (resident.getCustomName() != null
                && ("揺らぐ住人".equals(resident.getCustomName().getString()) || "静まった住人".equals(resident.getCustomName().getString()))) {
            resident.setCustomName(null);
        }
    }

    /** 外へ押し出された身体は、その場で固定せず配置周辺の活動域へゆっくり戻す。 */
    private static void enforcePlacementBoundary(Villager resident) {
        String placementId = resident.getPersistentData().getString(VillageNpcService.PLACEMENT_TAG);
        VillageNpcService.placementPosition(placementId).ifPresent(home -> {
            double homeX = home.x() + 0.5D;
            double homeZ = home.z() + 0.5D;
            double dx = homeX - resident.getX();
            double dz = homeZ - resident.getZ();
            double distanceSqr = dx * dx + dz * dz;
            if (distanceSqr > 10.0D * 10.0D && distanceSqr > 1.0E-4) {
                double distance = Math.sqrt(distanceSqr);
                resident.move(MoverType.SELF, new Vec3(dx / distance * 0.12D, 0.0D, dz / distance * 0.12D));
            }
        });
    }

    /** 攻撃ノックバックでも配置活動域の外へ出さない。内側へ戻す成分は残す。 */
    public static void onLivingKnockBack(net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent event) {
        if (!(event.getEntity() instanceof Villager resident) || !isReefResident(resident)) {
            return;
        }
        String placementId = resident.getPersistentData().getString(VillageNpcService.PLACEMENT_TAG);
        VillageNpcService.placementPosition(placementId).ifPresent(home -> {
            double awayX = resident.getX() - (home.x() + 0.5D);
            double awayZ = resident.getZ() - (home.z() + 0.5D);
            // LivingEntity#knockback は正規化したratioを減算して速度へ入れる。
            // 実際の水平方向はratioの逆符号。斜めの撃退では外側成分だけを除き、
            // 接線・内側成分は残す。純粋な外向きではratioを0へするとvanillaが乱択するためcancelする。
            double velocityX = -event.getRatioX();
            double velocityZ = -event.getRatioZ();
            double awayLengthSqr = awayX * awayX + awayZ * awayZ;
            double outward = awayX * velocityX + awayZ * velocityZ;
            if (outward > 0.0D && awayLengthSqr > 1.0E-6) {
                double adjustedX = velocityX - awayX * outward / awayLengthSqr;
                double adjustedZ = velocityZ - awayZ * outward / awayLengthSqr;
                if (adjustedX * adjustedX + adjustedZ * adjustedZ < 1.0E-6) {
                    event.setCanceled(true);
                } else {
                    // vanillaは残ったratioを正規化してからstrengthを掛ける。
                    // 投影で小さくなった分だけstrengthも縮め、接線方向へ必要以上に強く飛ばさない。
                    double originalLength = Math.sqrt(event.getRatioX() * event.getRatioX()
                            + event.getRatioZ() * event.getRatioZ());
                    double adjustedLength = Math.sqrt(adjustedX * adjustedX + adjustedZ * adjustedZ);
                    if (originalLength > 1.0E-6) {
                        event.setStrength((float) (event.getStrength() * adjustedLength / originalLength));
                    }
                    event.setRatioX(-adjustedX);
                    event.setRatioZ(-adjustedZ);
                }
            }
        });
    }

    private static void alertMove(Villager resident, ServerPlayer player) {
        if (player == null || resident.distanceToSqr(player) > 8.0D * 8.0D) {
            return;
        }
        Vec3 away = resident.position().subtract(player.position());
        if (away.lengthSqr() > 1.0E-4) {
            Vec3 move = away.normalize().scale(0.10D);
            if (VillageNpcService.canMoveWithinPlacementArea(resident, resident.position().add(move), 10.0D)) {
                resident.move(MoverType.SELF, move);
            }
        }
    }

    private static void hostileTick(ServerLevel level, Villager resident, ServerPlayer target) {
        if (target == null) {
            resident.getPersistentData().putInt(WINDUP_KEY, 0);
            return;
        }
        int cooldown = resident.getPersistentData().getInt(COOLDOWN_KEY);
        if (cooldown > 0) {
            resident.getPersistentData().putInt(COOLDOWN_KEY, cooldown - 5);
        }
        double distance = resident.distanceToSqr(target);
        lookAt(resident, target);
        if (distance > 2.0D * 2.0D) {
            Vec3 toward = target.position().subtract(resident.position());
            if (toward.lengthSqr() > 1.0E-4) {
                Vec3 move = toward.normalize().scale(0.11D);
                if (VillageNpcService.canMoveWithinPlacementArea(resident, resident.position().add(move), 10.0D)) {
                    resident.move(MoverType.SELF, move);
                }
            }
            resident.getPersistentData().putInt(WINDUP_KEY, 0);
            return;
        }
        if (cooldown > 0) {
            return;
        }
        int windup = resident.getPersistentData().getInt(WINDUP_KEY) + 5;
        resident.getPersistentData().putInt(WINDUP_KEY, windup);
        if (windup == 10 || windup == 20) {
            level.sendParticles(ParticleTypes.SMOKE, resident.getX(), resident.getY() + 1.2D, resident.getZ(),
                    5, 0.18D, 0.2D, 0.18D, 0.01D);
        }
        if (windup >= HOSTILE_WINDUP_TICKS) {
            resident.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
            float damage = (float) Math.min(4.0D, 3.0D);
            target.hurt(resident.damageSources().mobAttack(resident), damage);
            resident.getPersistentData().putInt(WINDUP_KEY, 0);
            resident.getPersistentData().putInt(COOLDOWN_KEY, HOSTILE_COOLDOWN_TICKS);
        }
    }

    private static void lookAt(Villager resident, ServerPlayer target) {
        double dx = target.getX() - resident.getX();
        double dz = target.getZ() - resident.getZ();
        float yaw = (float) (Math.atan2(dz, dx) * 180.0D / Math.PI) - 90.0F;
        resident.setYRot(yaw);
        resident.setYHeadRot(yaw);
    }

    public static void onAttackEntity(AttackEntityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !(event.getTarget() instanceof Villager villager)
                || !isReefResident(villager)) {
            return;
        }
        MolderEconomyData data = MolderEconomyData.get(player.server);
        MolderEconomyData.CreatureRecord record = record(player.server, villager);
        if (record.phase == EncounterStateMachine.Phase.STILLED) {
            return;
        }
        int count = record.incrementAttack(player.getUUID());
        record.phase = count >= 2 ? EncounterStateMachine.Phase.HOSTILE : EncounterStateMachine.Phase.ALERT;
        data.touch();
        player.displayClientMessage(Component.literal(count >= 2 ? "住人は耐えきれず、揺らいだ。" : "住人は身を引いた。"), true);
    }

    /** 致死入力はダメージ処理へ入る前に遮断する。死亡ログを出さず、撃破=救出を見た目にも成立させる。 */
    public static void onLivingIncomingDamage(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof Villager villager) || !isReefResident(villager) || villager.level().isClientSide) {
            return;
        }
        MolderEconomyData.CreatureRecord record = record(villager.getServer(), villager);
        if (record.phase == EncounterStateMachine.Phase.STILLED) {
            event.setCanceled(true);
            return;
        }
        if (event.getAmount() >= villager.getHealth()) {
            event.setCanceled(true);
            villager.setHealth(1.0F);
            stillResident(villager, record, event.getSource());
        }
    }

    /** 致死ダメージそのものを1残しへ抑える二段目の保険。通常はincomingで遮断済み。 */
    public static void onLivingDamagePre(LivingDamageEvent.Pre event) {
        if (!(event.getEntity() instanceof Villager villager) || !isReefResident(villager) || villager.level().isClientSide) {
            return;
        }
        MolderEconomyData.CreatureRecord record = record(villager.getServer(), villager);
        if (record.phase == EncounterStateMachine.Phase.STILLED) {
            event.setNewDamage(0.0F);
            return;
        }
        float health = villager.getHealth();
        if (event.getNewDamage() >= health) {
            event.setNewDamage(Math.max(0.0F, health - 1.0F));
            stillResident(villager, record, event.getSource());
        }
    }

    public static void onLivingDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof Villager villager) || !isReefResident(villager) || villager.level().isClientSide) {
            return;
        }
        MolderEconomyData.CreatureRecord record = record(villager.getServer(), villager);
        event.setCanceled(true);
        villager.setHealth(1.0F);
        if (record.phase != EncounterStateMachine.Phase.STILLED) {
            stillResident(villager, record, event.getSource());
        }
    }

    private static void stillResident(Villager villager, MolderEconomyData.CreatureRecord record, net.minecraft.world.damagesource.DamageSource source) {
        MolderEconomyData data = MolderEconomyData.get(villager.getServer());
        record.phase = EncounterStateMachine.Phase.STILLED;
        record.entityUuid = villager.getUUID();
        record.pos = villager.blockPosition().asLong();
        record.stilledAtGameTime = villager.level().getGameTime();
        if (source.getEntity() instanceof ServerPlayer player) {
            record.stilledBy = player.getUUID();
            MolderEconomyService.applyContributionRecovery(player);
        }
        data.touch();
        applyPhaseBody(villager, record.phase);
        villager.getPersistentData().putInt(WINDUP_KEY, 0);
        spawnResidentRemnant((ServerLevel) villager.level(), villager, record);
    }

    private static void spawnResidentRemnant(ServerLevel level, Villager resident, MolderEconomyData.CreatureRecord record) {
        ItemStack stack = new ItemStack(UnderstoryItems.MOLDER_PLANK.get(), 1);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("静まった住人の残滓"));
        String id = com.understory.salvage.ContentPlacementIds.residentStilled(record.id);
        MolderRemnantService.spawn(level, resident.blockPosition(), id, stack);
        level.sendParticles(ParticleTypes.END_ROD, resident.getX(), resident.getY() + 1.2D, resident.getZ(),
                24, 0.25D, 0.45D, 0.25D, 0.02D);
    }

    /** 章救出は共有世界事実なので、攻撃由来を含む警戒/敵対を中立へ戻す。静まり済みは消さない。 */
    public static void onChapterRescued(MinecraftServer server) {
        MolderEconomyData data = MolderEconomyData.get(server);
        for (MolderEconomyData.CreatureRecord record : data.creaturesOfKind(KIND)) {
            if (record.phase == EncounterStateMachine.Phase.ALERT || record.phase == EncounterStateMachine.Phase.HOSTILE) {
                record.phase = EncounterStateMachine.Phase.WAITING;
                record.attackCounts.clear();
                record.decayedHostile = false;
            }
        }
        data.touch();
    }
}
