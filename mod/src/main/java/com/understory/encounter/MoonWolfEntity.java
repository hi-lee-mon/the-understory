package com.understory.encounter;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** VS-25：翁の見回りをなぞる月欠狼。攻撃・HP・撃破ゲートはサーバー側の手動状態機械で持つ。 */
public class MoonWolfEntity extends Wolf implements GeoEntity {
    public static final int CHARGE_WINDUP_TICKS = 30;
    public static final int CLAW_WINDUP_TICKS = 30;
    public static final int ROAR_WINDUP_TICKS = 44;
    public static final float BASE_MAX_HEALTH = 200.0F;

    private static final int ATTACK_NONE = 0;
    public static final int ATTACK_CHARGE = 1;
    public static final int ATTACK_CLAW = 2;
    public static final int ATTACK_ROAR = 3;
    private static final int PRESENTATION_PATROL = 0;
    private static final int PRESENTATION_COMBAT = 1;
    private static final int PRESENTATION_CHARGE = 2;
    private static final int PRESENTATION_CLAW = 3;
    private static final int PRESENTATION_ROAR = 4;
    private static final int PRESENTATION_FULL_MOON = 5;
    private static final int PRESENTATION_RETURNING = 6;
    private static final EntityDataAccessor<Integer> PRESENTATION_STATE = SynchedEntityData.defineId(MoonWolfEntity.class, EntityDataSerializers.INT);
    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("animation.moon_wolf.idle");
    private static final RawAnimation WALK = RawAnimation.begin().thenLoop("animation.moon_wolf.walk");
    private static final RawAnimation CHARGE = RawAnimation.begin().thenLoop("animation.moon_wolf.charge");
    private static final RawAnimation CLAW = RawAnimation.begin().thenLoop("animation.moon_wolf.claw");
    private static final RawAnimation ROAR = RawAnimation.begin().thenLoop("animation.moon_wolf.roar");
    private static final RawAnimation FULL_MOON = RawAnimation.begin().thenLoop("animation.moon_wolf.fullmoon");
    private static final RawAnimation RETURNING = RawAnimation.begin().thenLoop("animation.moon_wolf.returning");
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private static final int ATTACK_COOLDOWN_TICKS = 28;
    private static final double ENGAGE_RANGE = 34.0D;
    private static final double MELEE_RANGE_SQR = 3.0D * 3.0D;
    private static final double CHARGE_HIT_RANGE_SQR = 3.2D * 3.2D;
    private static final double ROAR_RANGE_SQR = 6.5D * 6.5D;
    private static final double PATROL_REACHED_SQR = 2.0D * 2.0D;

    private final List<BlockPos> patrolPoints = new ArrayList<>();
    private int patrolIndex;
    private int attackKind = ATTACK_NONE;
    private int attackTicks;
    private int attackCooldownTicks;
    private int attackCounter;
    private int pendingClawHits;
    private int clawHitDelayTicks;
    private int chargeDashTicks;
    private boolean chargeHit;
    private double chargeDirX;
    private double chargeDirZ;
    private boolean combatEngaged;

    public MoonWolfEntity(EntityType<? extends MoonWolfEntity> type, Level level) {
        super(type, level);
        setPersistenceRequired();
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(PRESENTATION_STATE, PRESENTATION_PATROL);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "moon_wolf", 0, state -> switch (clientPresentationState()) {
            case PRESENTATION_CHARGE -> state.setAndContinue(CHARGE);
            case PRESENTATION_CLAW -> state.setAndContinue(CLAW);
            case PRESENTATION_ROAR -> state.setAndContinue(ROAR);
            case PRESENTATION_FULL_MOON -> state.setAndContinue(FULL_MOON);
            case PRESENTATION_RETURNING -> state.setAndContinue(RETURNING);
            case PRESENTATION_COMBAT -> state.setAndContinue(state.isMoving() ? WALK : IDLE);
            default -> state.setAndContinue(state.isMoving() ? WALK : IDLE);
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    public int clientPresentationState() {
        return entityData.get(PRESENTATION_STATE);
    }


    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, BASE_MAX_HEALTH)
                .add(Attributes.MOVEMENT_SPEED, 0.25D)
                .add(Attributes.FOLLOW_RANGE, ENGAGE_RANGE)
                .add(Attributes.ATTACK_DAMAGE, 3.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.85D);
    }

    @Override
    protected void registerGoals() {
        // 狼AIの群れ・座り・餌誘導へ倒さず、巡回と戦闘だけを手動状態機械で行う。
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return null;
    }

    @Override
    public boolean isFood(net.minecraft.world.item.ItemStack stack) {
        return false;
    }

    @Override
    public boolean canMate(Animal other) {
        return false;
    }

    @Override
    public boolean canBeLeashed() {
        return false;
    }

    @Override
    public boolean canUseSlot(net.minecraft.world.entity.EquipmentSlot slot) {
        return false;
    }

    public void configurePatrol(List<BlockPos> points) {
        patrolPoints.clear();
        patrolPoints.addAll(points);
        patrolIndex = Math.floorMod(patrolIndex, Math.max(1, patrolPoints.size()));
    }

    public int attackKind() {
        return attackKind;
    }

    public int attackTicks() {
        return attackTicks;
    }

    public static String attackName(int kind) {
        return switch (kind) {
            case ATTACK_CHARGE -> "charge";
            case ATTACK_CLAW -> "claw";
            case ATTACK_ROAR -> "roar";
            default -> "none";
        };
    }

    public static int windupTicksFor(int kind) {
        int base = switch (kind) {
            case ATTACK_CHARGE -> CHARGE_WINDUP_TICKS;
            case ATTACK_CLAW -> CLAW_WINDUP_TICKS;
            case ATTACK_ROAR -> ROAR_WINDUP_TICKS;
            default -> 0;
        };
        // docs/63 S-1：テレグラフ予告時間はSERVER configの係数で延長できる（全員に同じ世界時間）。
        return base <= 0 ? base : Math.max(1, (int) Math.round(base * com.understory.config.UnderstoryConfig.telegraphScale()));
    }

    public float chargeDamage() {
        // docs/63 S-3：ボス与ダメージ係数（SERVER config）。
        return (float) ((3.0F + random.nextInt(2)) * com.understory.config.UnderstoryConfig.bossDamageScale());
    }

    public float clawDamage() {
        return (float) ((2.0F + random.nextInt(2)) * com.understory.config.UnderstoryConfig.bossDamageScale());
    }

    public float roarDamage() {
        return (float) ((5.0F + random.nextInt(2)) * com.understory.config.UnderstoryConfig.bossDamageScale());
    }

    public void engageCombat() {
        combatEngaged = true;
        attackCooldownTicks = Math.min(attackCooldownTicks, 10);
    }

    public void pauseCombat() {
        combatEngaged = false;
        cancelAttack();
        setTarget(null);
        getNavigation().stop();
    }

    public void rewindCombat() {
        pauseCombat();
        pendingClawHits = 0;
        clawHitDelayTicks = 0;
        attackCooldownTicks = 0;
        attackCounter = 0;
        chargeDashTicks = 0;
        chargeHit = false;
        setInvisible(false);
        setGlowingTag(false);
    }

    public void beginLightReturn() {
        pauseCombat();
        setInvisible(true);
        setGlowingTag(false);
        setInvulnerable(true);
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide && level() instanceof ServerLevel serverLevel) {
            serverBehaviorTick(serverLevel);
        }
    }

    private void serverBehaviorTick(ServerLevel level) {
        MoonWolfData.CombatState combatState = MoonWolfService.combatState(level);
        syncPresentationState(level, combatState);
        if (combatState == MoonWolfData.CombatState.RETURNING_LIGHT || combatState == MoonWolfData.CombatState.COMPLETED) {
            getNavigation().stop();
            return;
        }
        boolean engaged = combatState == MoonWolfData.CombatState.ENGAGED && combatEngaged;
        if (!engaged) {
            setGlowingTag(false);
            patrolTick();
            return;
        }
        combatTick(level);
    }


    private void syncPresentationState(ServerLevel level, MoonWolfData.CombatState combatState) {
        int presentation = PRESENTATION_PATROL;
        if (combatState == MoonWolfData.CombatState.RETURNING_LIGHT || combatState == MoonWolfData.CombatState.COMPLETED) {
            presentation = PRESENTATION_RETURNING;
        } else if (combatState == MoonWolfData.CombatState.ENGAGED && combatEngaged) {
            com.understory.moonlight.MoonlightCycleData cycle = MoonWolfService.cycleData(level.getServer());
            if (cycle.phase() == com.understory.moonlight.MoonlightCycleData.Phase.FULL_MOON_WINDOW) {
                presentation = PRESENTATION_FULL_MOON;
            } else if (attackKind == ATTACK_CHARGE) {
                presentation = PRESENTATION_CHARGE;
            } else if (attackKind == ATTACK_CLAW) {
                presentation = PRESENTATION_CLAW;
            } else if (attackKind == ATTACK_ROAR) {
                presentation = PRESENTATION_ROAR;
            } else {
                presentation = PRESENTATION_COMBAT;
            }
        }
        if (entityData.get(PRESENTATION_STATE) != presentation) {
            entityData.set(PRESENTATION_STATE, presentation);
        }
    }

    private void combatTick(ServerLevel level) {
        com.understory.moonlight.MoonlightCycleData cycle = MoonWolfService.cycleData(level.getServer());
        boolean fullWindow = cycle.phase() == com.understory.moonlight.MoonlightCycleData.Phase.FULL_MOON_WINDOW;
        setGlowingTag(fullWindow);
        if (fullWindow) {
            cancelAttack();
            getNavigation().stop();
            setXRot(-35.0F);
            return;
        }
        setXRot(0.0F);
        processPendingClawHit(level);
        processChargeDash();
        if (attackCooldownTicks > 0) {
            attackCooldownTicks--;
        }

        List<ServerPlayer> candidates = MoonWolfService.participantsInArena(level);
        ServerPlayer target = candidates.stream()
                .min(Comparator.comparingDouble(player -> player.distanceToSqr(this)))
                .orElse(null);
        setTarget(target);
        if (target == null) {
            cancelAttack();
            getNavigation().stop();
            return;
        }
        getLookControl().setLookAt(target, 30.0F, 30.0F);

        if (attackKind != ATTACK_NONE) {
            windupAttackTick(level, target);
            return;
        }
        if (attackCooldownTicks > 0) {
            followTarget(target, movementFactor(cycle));
            return;
        }
        startAttack(target, candidates.size());
    }

    private void followTarget(ServerPlayer target, double speedFactor) {
        if (distanceToSqr(target) > MELEE_RANGE_SQR && (getNavigation().isDone() || tickCount % 8 == 0)) {
            getNavigation().moveTo(target, 1.0D * speedFactor);
        } else if (distanceToSqr(target) <= MELEE_RANGE_SQR) {
            getNavigation().stop();
        }
    }

    private static double movementFactor(com.understory.moonlight.MoonlightCycleData cycle) {
        return switch (cycle.phase()) {
            case WANING -> 0.9D;
            case HALF -> 1.0D;
            case WAXING -> 1.15D;
            case FULL_MOON_WINDOW -> 0.0D;
        };
    }

    private void startAttack(ServerPlayer target, int participantCount) {
        attackCounter++;
        int next;
        if (participantCount >= 2 || attackCounter % 3 == 0) {
            next = ATTACK_ROAR;
        } else if (distanceToSqr(target) > 5.0D * 5.0D) {
            next = ATTACK_CHARGE;
        } else {
            next = ATTACK_CLAW;
        }
        attackKind = next;
        attackTicks = windupTicksFor(next);
        if (!level().isClientSide && level() instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            com.understory.measurement.MeasurementGameplayService.recordBossTelegraph(
                    serverLevel.getServer(), MoonWolfService.data(serverLevel.getServer()), attackName(next), attackTicks);
        }
        getNavigation().stop();
        if (!level().isClientSide) {
            SoundEvent cue = next == ATTACK_ROAR
                    ? com.understory.sound.UnderstorySoundEvents.MOB_WOLF_HOWL.get()
                    : com.understory.sound.UnderstorySoundEvents.MOB_BEAST_GROWL.get();
            float pitch = next == ATTACK_CLAW ? 0.62F : next == ATTACK_CHARGE ? 0.82F : 0.42F;
            level().playSound(null, blockPosition(), cue, SoundSource.HOSTILE, 0.95F, pitch);
        }
    }

    private void windupAttackTick(ServerLevel level, ServerPlayer target) {
        getNavigation().stop();
        attackTicks--;
        if (attackTicks > 0) {
            if (attackTicks % 5 == 0) {
                sendWindupParticles(level);
            }
            return;
        }
        int completed = attackKind;
        attackKind = ATTACK_NONE;
        attackTicks = 0;
        attackCooldownTicks = ATTACK_COOLDOWN_TICKS;
        switch (completed) {
            case ATTACK_CHARGE -> executeCharge(target);
            case ATTACK_CLAW -> executeClaw(target);
            case ATTACK_ROAR -> executeRoar(level);
            default -> {
            }
        }
    }

    /** 予備動作は音だけにしない。シェーダー無しでも見える粒子で、3攻撃の間合いを読み分けられる骨格にする。 */
    private void sendWindupParticles(ServerLevel level) {
        switch (attackKind) {
            case ATTACK_CHARGE -> level.sendParticles(ParticleTypes.END_ROD,
                    getX(), getY() + 0.35D, getZ(), 2, 0.2D, 0.08D, 0.2D, 0.0D);
            case ATTACK_CLAW -> level.sendParticles(ParticleTypes.CRIT,
                    getX(), getY() + 0.8D, getZ(), 3, 0.32D, 0.2D, 0.32D, 0.02D);
            case ATTACK_ROAR -> level.sendParticles(ParticleTypes.SCULK_SOUL,
                    getX(), getY() + 1.1D, getZ(), 4, 0.55D, 0.25D, 0.55D, 0.01D);
            default -> {
            }
        }
    }

    private void executeCharge(ServerPlayer target) {
        double dx = target.getX() - getX();
        double dz = target.getZ() - getZ();
        double length = Math.max(0.1D, Math.sqrt(dx * dx + dz * dz));
        chargeDirX = dx / length;
        chargeDirZ = dz / length;
        chargeDashTicks = 10;
        chargeHit = false;
        getNavigation().stop();
    }

    /** 突進は予備後の短い体当たり。当たるまで横方向の推進を掛け、当てたらすぐ止める。 */
    private void processChargeDash() {
        if (chargeDashTicks <= 0) {
            return;
        }
        chargeDashTicks--;
        setDeltaMovement(chargeDirX * 0.72D, getDeltaMovement().y, chargeDirZ * 0.72D);
        if (!chargeHit && getTarget() instanceof ServerPlayer target
                && target.isAlive() && !target.isSpectator() && distanceToSqr(target) <= CHARGE_HIT_RANGE_SQR) {
            target.hurt(damageSources().mobAttack(this), chargeDamage());
            chargeHit = true;
            chargeDashTicks = 0;
            setDeltaMovement(0.0D, getDeltaMovement().y, 0.0D);
        }
        if (chargeDashTicks <= 0) {
            setDeltaMovement(0.0D, getDeltaMovement().y, 0.0D);
        }
    }

    private void executeClaw(ServerPlayer target) {
        if (target.isAlive() && !target.isSpectator() && distanceToSqr(target) <= MELEE_RANGE_SQR) {
            target.hurt(damageSources().mobAttack(this), clawDamage());
            pendingClawHits = 1;
            // バニラの被撃無敵20tickを跨ぐ間隔にしないと、連撃の2打目が常に無効化される。
            clawHitDelayTicks = 22;
        }
    }

    private void processPendingClawHit(ServerLevel level) {
        if (pendingClawHits <= 0) {
            return;
        }
        clawHitDelayTicks--;
        if (clawHitDelayTicks > 0) {
            return;
        }
        pendingClawHits--;
        if (getTarget() instanceof ServerPlayer target && target.isAlive() && !target.isSpectator() && distanceToSqr(target) <= MELEE_RANGE_SQR) {
            target.hurt(damageSources().mobAttack(this), clawDamage());
        }
    }

    private void executeRoar(ServerLevel level) {
        for (ServerPlayer player : MoonWolfService.participantsInArena(level)) {
            if (player.distanceToSqr(this) <= ROAR_RANGE_SQR) {
                player.hurt(damageSources().mobAttack(this), roarDamage());
                double dx = player.getX() - getX();
                double dz = player.getZ() - getZ();
                double length = Math.max(0.1D, Math.sqrt(dx * dx + dz * dz));
                player.push(dx / length * 0.55D, 0.18D, dz / length * 0.55D);
            }
        }
        level.playSound(null, blockPosition(), com.understory.sound.UnderstorySoundEvents.MOB_WOLF_HOWL.get(), SoundSource.HOSTILE, 0.78F, 0.82F);
    }

    private void cancelAttack() {
        attackKind = ATTACK_NONE;
        attackTicks = 0;
        chargeDashTicks = 0;
    }

    private void patrolTick() {
        setTarget(null);
        setXRot(0.0F);
        if (patrolPoints.isEmpty()) {
            return;
        }
        BlockPos point = patrolPoints.get(Math.floorMod(patrolIndex, patrolPoints.size()));
        if (distanceToSqr(point.getX() + 0.5D, getY(), point.getZ() + 0.5D) <= PATROL_REACHED_SQR) {
            patrolIndex = (patrolIndex + 1) % patrolPoints.size();
            point = patrolPoints.get(patrolIndex);
        }
        if (getNavigation().isDone()) {
            getNavigation().moveTo(point.getX() + 0.5D, point.getY(), point.getZ() + 0.5D, 0.8D);
        }
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!level().isClientSide && !MoonWolfService.canDamageWolf(this)) {
            return false;
        }
        float scaled = level().isClientSide
                ? amount
                : amount * MoonWolfService.damageCoefficient(MoonWolfService.cycleData(((ServerLevel) level()).getServer()).phase());
        boolean hurt = super.hurt(source, scaled);
        if (hurt && !level().isClientSide) {
            MoonWolfService.onWolfDamaged(this, source);
        }
        return hurt;
    }

    @Override
    public void die(DamageSource source) {
        if (!level().isClientSide && MoonWolfService.combatState(level()) == MoonWolfData.CombatState.ENGAGED) {
            // HP削り切りは疲弊補助に留め、撃破は満月窓の充填ゲートだけが決める。
            setHealth(Math.max(1.0F, getHealth()));
            MoonWolfService.onWolfFatigued(this);
            return;
        }
        super.die(source);
    }

    @Override
    public boolean doHurtTarget(net.minecraft.world.entity.Entity target) {
        // 通常の狼攻撃へ倒さず、予備動作つきの手動攻撃だけを使う。
        return false;
    }

    @Override
    public boolean canAttack(LivingEntity target) {
        return target instanceof ServerPlayer;
    }

    @Override
    public boolean wantsToAttack(LivingEntity target, LivingEntity owner) {
        return false;
    }

    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        return InteractionResult.FAIL;
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public boolean shouldDespawnInPeaceful() {
        return false;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("understory_attack_kind", attackKind);
        tag.putInt("understory_attack_ticks", attackTicks);
        tag.putInt("understory_attack_cooldown", attackCooldownTicks);
        tag.putInt("understory_attack_counter", attackCounter);
        tag.putInt("understory_patrol_index", patrolIndex);
        tag.putBoolean("understory_combat_engaged", combatEngaged);
        ListTag points = new ListTag();
        for (BlockPos point : patrolPoints) {
            CompoundTag row = new CompoundTag();
            row.putInt("x", point.getX());
            row.putInt("y", point.getY());
            row.putInt("z", point.getZ());
            points.add(row);
        }
        tag.put("understory_patrol_points", points);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        attackKind = tag.getInt("understory_attack_kind");
        attackTicks = tag.getInt("understory_attack_ticks");
        attackCooldownTicks = tag.getInt("understory_attack_cooldown");
        attackCounter = tag.getInt("understory_attack_counter");
        patrolIndex = tag.getInt("understory_patrol_index");
        combatEngaged = tag.getBoolean("understory_combat_engaged");
        patrolPoints.clear();
        ListTag points = tag.getList("understory_patrol_points", Tag.TAG_COMPOUND);
        for (int i = 0; i < points.size(); i++) {
            CompoundTag row = points.getCompound(i);
            patrolPoints.add(new BlockPos(row.getInt("x"), row.getInt("y"), row.getInt("z")));
        }
    }
}
