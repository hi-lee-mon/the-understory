package com.understory.moonlight;

import com.understory.content.PlacementIdMigration;
import com.understory.attachment.UnderstoryAttachments;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.animal.Animal;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;

import java.util.ArrayList;
import java.util.List;

/** VS-24：果樹園と径を日課どおり巡回する、襲わない中立準敵対の獣。 */
public class WaitingBeastEntity extends Wolf implements GeoEntity {
    public static final int WINDUP_TICKS = 24;
    private static final int ATTACK_COOLDOWN_TICKS = 20;
    private static final double ATTACK_RANGE_SQR = 2.35D * 2.35D;
    private static final double PATROL_REACHED_SQR = 1.7D * 1.7D;
    private static final double PATROL_LEASH_SQR = 24.0D * 24.0D;

    private static final int STATE_PATROL = 0;
    private static final int STATE_WINDUP = 1;
    private static final int STATE_ATTACKING = 2;
    private static final EntityDataAccessor<Integer> CLIENT_STATE = SynchedEntityData.defineId(WaitingBeastEntity.class, EntityDataSerializers.INT);
    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("animation.waiting_beast.idle");
    private static final RawAnimation WALK = RawAnimation.begin().thenLoop("animation.waiting_beast.walk");
    private static final RawAnimation WINDUP = RawAnimation.begin().thenLoop("animation.waiting_beast.windup");
    private static final RawAnimation ATTACK = RawAnimation.begin().thenLoop("animation.waiting_beast.attack");
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    private final List<BlockPos> patrolPoints = new ArrayList<>();
    private String placementId = "";
    private String provocationReason = "";
    private int patrolIndex;
    private int state = STATE_PATROL;
    private int windupTicks;
    private int attackCooldownTicks;
    private boolean moonlit;
    private boolean molderDegreeNearby;

    public WaitingBeastEntity(EntityType<? extends WaitingBeastEntity> type, Level level) {
        super(type, level);
        setPersistenceRequired();
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(CLIENT_STATE, STATE_PATROL);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "waiting_beast", 0, state -> {
            int clientState = clientState();
            if (clientState == STATE_WINDUP) {
                return state.setAndContinue(WINDUP);
            }
            if (clientState == STATE_ATTACKING) {
                return state.setAndContinue(ATTACK);
            }
            return state.setAndContinue(state.isMoving() ? WALK : IDLE);
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    public int clientState() {
        return entityData.get(CLIENT_STATE);
    }


    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 18.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.24D)
                .add(Attributes.FOLLOW_RANGE, 24.0D)
                .add(Attributes.ATTACK_DAMAGE, 3.0D);
    }

    @Override
    protected void registerGoals() {
        // 巡回と応戦は serverTick の最小状態機械で行う。狼の群れ攻撃・座り・餌誘導は正典の獣ではない。
    }

    /** 待機中の狼音声・餌付け・繁殖・リード・狼防具まで借りると別の生き物に読めるため止める。 */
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

    public void configure(String placementId, List<BlockPos> points) {
        this.placementId = placementId;
        patrolPoints.clear();
        patrolPoints.addAll(points);
        patrolIndex = 0;
    }

    /** 再着座や冪等化では巡回進行を巻き戻さず、識別子か巡回網が変わったときだけ再設定する。 */
    public void configureIfChanged(String placementId, List<BlockPos> points) {
        if (!placementId.equals(this.placementId) || !patrolPoints.equals(points)) {
            configure(placementId, points);
        }
    }

    public String placementId() {
        return placementId;
    }

    public boolean moonlit() {
        return moonlit;
    }

    public float moonlightMovementFactor() {
        return moonlit ? 0.5F : 1.0F;
    }

    public float growlingChargeDamage() {
        return moonlit ? 2.0F : 3.0F;
    }

    /** 個人没腐度5以上では正典どおり実効+1。月光下の2HPへも個人差分を重ねる。 */
    public float growlingChargeDamage(ServerPlayer player) {
        int degree = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).molderDegree();
        return growlingChargeDamage() + com.understory.molder.MolderEconomyService.waitingBeastChargeDamageBonus(degree);
    }

    public float molderDegreeSpeedFactor(ServerPlayer player) {
        int degree = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).molderDegree();
        return (float) com.understory.molder.MolderEconomyService.waitingBeastSpeedFactor(degree);
    }

    private static boolean heightenedByMolderDegree(ServerPlayer player) {
        int degree = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).molderDegree();
        return com.understory.molder.MolderEconomyService.waitingBeastSpeedFactor(degree) > 1.0D;
    }

    public boolean isProvoked() {
        return state != STATE_PATROL;
    }

    public String provocationReason() {
        return provocationReason;
    }

    public BlockPos currentPatrolPoint() {
        return patrolPoints.isEmpty() ? blockPosition() : patrolPoints.get(Math.floorMod(patrolIndex, patrolPoints.size()));
    }

    /** 中立の見回りが応戦する「通行」は近づいただけでなく、巡回線や身体を塞いだ時に限る。 */
    public boolean isBlockingPatrol(ServerPlayer player) {
        if (patrolPoints.isEmpty() || distanceToSqr(player) > 2.6D * 2.6D) {
            return false;
        }
        if (distanceToSqr(player) <= 1.45D * 1.45D) {
            return true;
        }
        BlockPos point = currentPatrolPoint();
        double startX = getX();
        double startZ = getZ();
        double endX = point.getX() + 0.5D;
        double endZ = point.getZ() + 0.5D;
        double lineX = endX - startX;
        double lineZ = endZ - startZ;
        double lengthSqr = lineX * lineX + lineZ * lineZ;
        if (lengthSqr < 1.0E-6D) {
            return false;
        }
        double projection = ((player.getX() - startX) * lineX + (player.getZ() - startZ) * lineZ) / lengthSqr;
        if (projection < 0.0D || projection > 1.0D) {
            return false;
        }
        double closestX = startX + lineX * projection;
        double closestZ = startZ + lineZ * projection;
        double sidewaysX = player.getX() - closestX;
        double sidewaysZ = player.getZ() - closestZ;
        return sidewaysX * sidewaysX + sidewaysZ * sidewaysZ <= 1.1D * 1.1D;
    }

    public void provoke(ServerPlayer player, String reason) {
        if (!player.isAlive() || player.isSpectator()) {
            return;
        }
        setTarget(player);
        provocationReason = reason;
        if (state != STATE_WINDUP) {
            state = STATE_WINDUP;
            windupTicks = WINDUP_TICKS;
        }
        getNavigation().stop();
        if (!level().isClientSide) {
            level().playSound(null, blockPosition(), com.understory.sound.UnderstorySoundEvents.MOB_BEAST_GROWL.get(), SoundSource.HOSTILE, 0.75F, 1.0F);
        }
    }

    public void resetToPatrol() {
        state = STATE_PATROL;
        windupTicks = 0;
        attackCooldownTicks = 0;
        provocationReason = "";
        setTarget(null);
        getNavigation().stop();
    }

    @Override
    public void tick() {
        super.tick();
        if (attackCooldownTicks > 0) {
            attackCooldownTicks--;
        }
        if (!level().isClientSide && level() instanceof ServerLevel serverLevel) {
            serverBehaviorTick(serverLevel);
        }
    }

    private void serverBehaviorTick(ServerLevel level) {
        if (entityData.get(CLIENT_STATE) != state) {
            entityData.set(CLIENT_STATE, state);
        }
        moonlit = MoonlightEnvironmentService.isMoonlit(level, blockPosition());
        molderDegreeNearby = level.players().stream()
                .anyMatch(player -> heightenedByMolderDegree(player) && distanceToSqr(player) <= 16.0D * 16.0D);
        if (state == STATE_WINDUP) {
            windupTick();
            return;
        }
        if (state == STATE_ATTACKING) {
            attackTick();
            return;
        }
        patrolTick();
    }

    private void windupTick() {
        LivingEntity target = getTarget();
        if (!(target instanceof ServerPlayer player) || !target.isAlive() || target.isSpectator()) {
            resetToPatrol();
            return;
        }
        getNavigation().stop();
        getLookControl().setLookAt(player, 30.0F, 30.0F);
        windupTicks--;
        if (windupTicks <= 0) {
            state = STATE_ATTACKING;
            attackTick();
        }
    }

    private void attackTick() {
        LivingEntity target = getTarget();
        if (!(target instanceof ServerPlayer player) || !target.isAlive() || target.isSpectator()
                || distanceToSqr(target) > 20.0D * 20.0D || horizontalDistanceSqrToPatrolCenter() > PATROL_LEASH_SQR) {
            // 応戦は巡回網の周りで起きる。プレイヤーへ無制限に引きずられて固定巡回から
            // 外れると、ライフサイクル監査が想定する活動域からも身体が抜ける。
            resetToPatrol();
            return;
        }
        getLookControl().setLookAt(player, 30.0F, 30.0F);
        if (distanceToSqr(player) > ATTACK_RANGE_SQR) {
            if (getNavigation().isDone() || tickCount % 10 == 0) {
                getNavigation().moveTo(player, 1.1D * moonlightMovementFactor() * molderDegreeSpeedFactor(player));
            }
            return;
        }
        getNavigation().stop();
        if (attackCooldownTicks <= 0) {
            player.hurt(damageSources().mobAttack(this), growlingChargeDamage(player));
            attackCooldownTicks = moonlit ? ATTACK_COOLDOWN_TICKS * 2 : ATTACK_COOLDOWN_TICKS;
        }
    }


    private double horizontalDistanceSqrToPatrolCenter() {
        if (patrolPoints.isEmpty()) {
            return 0.0D;
        }
        double centerX = 0.0D;
        double centerZ = 0.0D;
        for (BlockPos point : patrolPoints) {
            centerX += point.getX() + 0.5D;
            centerZ += point.getZ() + 0.5D;
        }
        centerX /= patrolPoints.size();
        centerZ /= patrolPoints.size();
        double dx = getX() - centerX;
        double dz = getZ() - centerZ;
        return dx * dx + dz * dz;
    }

    private void patrolTick() {
        setTarget(null);
        if (patrolPoints.isEmpty()) {
            return;
        }
        BlockPos point = patrolPoints.get(Math.floorMod(patrolIndex, patrolPoints.size()));
        if (distanceToSqr(point.getX() + 0.5D, getY(), point.getZ() + 0.5D) <= PATROL_REACHED_SQR) {
            patrolIndex = (patrolIndex + 1) % patrolPoints.size();
            point = patrolPoints.get(patrolIndex);
        }
        if (getNavigation().isDone()) {
            getNavigation().moveTo(point.getX() + 0.5D, point.getY(), point.getZ() + 0.5D,
                    0.9D * moonlightMovementFactor() * (molderDegreeNearby ? 1.2D : 1.0D));
        }
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean hurt = super.hurt(source, amount);
        if (hurt && !level().isClientSide && source.getEntity() instanceof ServerPlayer player) {
            provoke(player, "attack");
        }
        return hurt;
    }

    @Override
    public boolean doHurtTarget(net.minecraft.world.entity.Entity target) {
        // 1.2秒の予備なしで即座に噛みつく狼AIへ倒れないよう、通常攻撃は手動状態機械だけにする。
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
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public boolean shouldDespawnInPeaceful() {
        return false;
    }

    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        // 狼基盤の飼い慣らし・座り・餌やりは正典の「襲わない見回り」へ漏れないよう遮断する。
        return InteractionResult.FAIL;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("understory_placement_id", placementId);
        tag.putString("understory_provocation_reason", provocationReason);
        tag.putInt("understory_beast_state", state);
        tag.putInt("understory_windup_ticks", windupTicks);
        tag.putInt("understory_patrol_index", patrolIndex);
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
        placementId = PlacementIdMigration.canonicalize(tag.getString("understory_placement_id"));
        provocationReason = tag.getString("understory_provocation_reason");
        state = tag.getInt("understory_beast_state");
        windupTicks = tag.getInt("understory_windup_ticks");
        patrolIndex = tag.getInt("understory_patrol_index");
        patrolPoints.clear();
        ListTag points = tag.getList("understory_patrol_points", Tag.TAG_COMPOUND);
        for (int i = 0; i < points.size(); i++) {
            CompoundTag row = points.getCompound(i);
            patrolPoints.add(new BlockPos(row.getInt("x"), row.getInt("y"), row.getInt("z")));
        }
    }
}
