package com.understory.encounter;

import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.Comparator;
import java.util.List;

/** VS-21：淀みの窪地に固定される没腐した漂着物の骨格実体。 */
public class MolderMassEntity extends Monster implements GeoEntity {
    public static final int WINDUP_TICKS = 30;
    public static final float BASE_MAX_HEALTH = 30.0F;
    private static final int ATTACK_COOLDOWN_TICKS = 20;
    private static final double CONTACT_RANGE_SQR = 2.35D * 2.35D;
    private static final double CONTACT_RELEASABLE_SQR = 2.75D * 2.75D;
    private static final double ENGAGE_RANGE = 12.0D;

    private static final EntityDataAccessor<Integer> PHASE = SynchedEntityData.defineId(MolderMassEntity.class, EntityDataSerializers.INT);
    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("animation.molder_mass.idle");
    private static final RawAnimation WINDUP = RawAnimation.begin().thenLoop("animation.molder_mass.windup");
    private static final RawAnimation STILLED = RawAnimation.begin().thenLoop("animation.molder_mass.stilled");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final EncounterStateMachine stateMachine = new EncounterStateMachine();
    private int windupTicks;
    private int attackCooldownTicks;
    private String encounterKey = "";

    public MolderMassEntity(EntityType<? extends MolderMassEntity> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        setNoGravity(false);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, BASE_MAX_HEALTH)
                .add(Attributes.MOVEMENT_SPEED, 0.12D)
                .add(Attributes.FOLLOW_RANGE, ENGAGE_RANGE)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(PHASE, EncounterStateMachine.Phase.WAITING.ordinal());
    }

    @Override
    protected void registerGoals() {
        // 接近と接触攻撃はtick内の最小状態機械で行う。汎用MeleeAttackGoalへ分けると1.5秒予備の数値が読みにくい。
    }


    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public void push(net.minecraft.world.entity.Entity entity) {
        // 窪みへ固定される塊なので、プレイヤーの体当たりでは動かない。
    }

    @Override
    public void knockback(double strength, double x, double z) {
        // 攻撃のノックバックでも窪みから押し出さない。
    }

    public String encounterKey() {
        return encounterKey;
    }

    public void encounterKey(String encounterKey) {
        this.encounterKey = encounterKey == null ? "" : encounterKey;
    }

    public EncounterStateMachine stateMachine() {
        return stateMachine;
    }

    public void restorePhase(EncounterStateMachine.Phase phase, int ticks) {
        stateMachine.restore(phase, ticks);
        syncPhaseData();
        if (!inCombatPhase()) {
            windupTicks = 0;
        }
    }

    private void syncPhaseData() {
        entityData.set(PHASE, stateMachine.phase().ordinal());
    }

    public EncounterStateMachine.Phase clientPhase() {
        int ordinal = entityData.get(PHASE);
        EncounterStateMachine.Phase[] values = EncounterStateMachine.Phase.values();
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : EncounterStateMachine.Phase.WAITING;
    }

    private boolean inCombatPhase() {
        return stateMachine.inCombat();
    }

    @Override
    public void tick() {
        super.tick();
        stateMachine.tick();
        if (attackCooldownTicks > 0) {
            attackCooldownTicks--;
        }
        if (!level().isClientSide) {
            serverCombatTick();
        }
    }

    private void serverCombatTick() {
        if (!(level() instanceof ServerLevel serverLevel) || !inCombatPhase()) {
            setTarget(null);
            return;
        }
        List<ServerPlayer> candidates = serverLevel.getEntitiesOfClass(
                ServerPlayer.class,
                AABB.ofSize(position(), ENGAGE_RANGE * 2.0D, 8.0D, ENGAGE_RANGE * 2.0D),
                player -> player.isAlive() && !player.isSpectator());
        ServerPlayer nearest = candidates.stream()
                .min(Comparator.comparingDouble(player -> player.distanceToSqr(this)))
                .orElse(null);
        setTarget(nearest);
        if (nearest == null) {
            cancelWindup();
            if (stateMachine.phase() == EncounterStateMachine.Phase.ENGAGED) {
                stateMachine.transitionTo(EncounterStateMachine.Phase.WAITING);
                syncPhaseData();
            }
            return;
        }

        if (stateMachine.phase() == EncounterStateMachine.Phase.WAITING) {
            stateMachine.transitionTo(EncounterStateMachine.Phase.ENGAGED);
            syncPhaseData();
        }
        double distance = nearest.distanceToSqr(this);
        getLookControl().setLookAt(nearest, 30.0F, 30.0F);
        if (distance > CONTACT_RANGE_SQR) {
            // 塊は窪地から追い回さない。プレイヤーが触れる距離へ入った時だけ膨張予備へ入る。
            cancelWindup();
            getNavigation().stop();
            return;
        }
        getNavigation().stop();
        if (windupTicks == 0 && attackCooldownTicks <= 0) {
            windupTicks = 1;
            stateMachine.transitionTo(EncounterStateMachine.Phase.WINDUP);
            syncPhaseData();
            return;
        }
        if (windupTicks > 0) {
            windupTicks++;
            if (windupTicks >= WINDUP_TICKS) {
                if (nearest.distanceToSqr(this) <= CONTACT_RELEASABLE_SQR && nearest.isAlive()) {
                    nearest.hurt(damageSources().mobAttack(this), contactDamage());
                }
                windupTicks = 0;
                attackCooldownTicks = ATTACK_COOLDOWN_TICKS;
                stateMachine.transitionTo(EncounterStateMachine.Phase.ENGAGED);
                syncPhaseData();
            }
        }
    }

    /** 接触1〜2HPの乱数幅。検証は攻撃ループを通さずこの境界を直接確認できる。 */
    public float contactDamage() {
        return 1.0F + random.nextInt(2);
    }

    private void cancelWindup() {
        if (windupTicks != 0 || stateMachine.phase() == EncounterStateMachine.Phase.WINDUP) {
            windupTicks = 0;
            stateMachine.transitionTo(EncounterStateMachine.Phase.ENGAGED);
            syncPhaseData();
        }
    }

    public void calmDown() {
        cancelWindup();
        setTarget(null);
        getNavigation().stop();
        stateMachine.transitionTo(EncounterStateMachine.Phase.STILLED);
        syncPhaseData();
    }

    public void complete() {
        cancelWindup();
        setTarget(null);
        getNavigation().stop();
        stateMachine.transitionTo(EncounterStateMachine.Phase.COMPLETED);
        syncPhaseData();
    }

    public void rewindToWaiting(float maxHealth) {
        cancelWindup();
        setTarget(null);
        getNavigation().stop();
        windupTicks = 0;
        attackCooldownTicks = 0;
        setHealth(maxHealth);
        stateMachine.transitionTo(EncounterStateMachine.Phase.WAITING);
        syncPhaseData();
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!inCombatPhase()) {
            return false;
        }
        boolean hurt = super.hurt(source, amount);
        if (hurt && !level().isClientSide) {
            if (MoonlitTrialService.ENCOUNTER_KEY.equals(encounterKey)) {
                MoonlitTrialService.onMassDamaged(this, source);
            } else {
                MolderMassService.onMassDamaged(this, source);
            }
        }
        return hurt;
    }

    @Override
    public void die(DamageSource source) {
        if (!level().isClientSide && inCombatPhase()) {
            // 撃破は消滅ではなく鎮静。死亡演出・ドロップ・除去へ進ませない。
            setHealth(Math.max(1.0F, getHealth()));
            if (MoonlitTrialService.ENCOUNTER_KEY.equals(encounterKey)) {
                MoonlitTrialService.onMassStilled(this);
            } else {
                MolderMassService.onMassStilled(this);
            }
            return;
        }
        super.die(source);
    }

    @Override
    public void readAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        restorePhase(EncounterStateMachine.Phase.byName(tag.getString("understory_phase")), tag.getInt("understory_phase_ticks"));
        encounterKey = tag.getString("understory_encounter_key");
    }

    @Override
    public void addAdditionalSaveData(net.minecraft.nbt.CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("understory_phase", stateMachine.phase().name().toLowerCase(java.util.Locale.ROOT));
        tag.putInt("understory_phase_ticks", stateMachine.phaseTicks());
        tag.putString("understory_encounter_key", encounterKey);
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public boolean shouldDespawnInPeaceful() {
        // 序章の進行に必要な一物なので、難易度Peacefulでは消さない。戦闘自体は起きてよい。
        return false;
    }

    @Override
    public boolean canBeLeashed() {
        return false;
    }

    @Override
    public boolean canAttack(LivingEntity target) {
        return inCombatPhase() && target instanceof Player;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "molder_mass", 0, state -> {
            EncounterStateMachine.Phase phase = clientPhase();
            if (phase == EncounterStateMachine.Phase.WINDUP) {
                return state.setAndContinue(WINDUP);
            }
            if (phase == EncounterStateMachine.Phase.STILLED || phase == EncounterStateMachine.Phase.COMPLETED) {
                return state.setAndContinue(STILLED);
            }
            return state.setAndContinue(IDLE);
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
