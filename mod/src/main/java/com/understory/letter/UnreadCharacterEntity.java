package com.understory.letter;

import com.understory.content.ContentDefinitions.ChapterFogRulesDefinition;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.projectile.ItemSupplier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** C2-04/N-MOB-003：飛んでいる間だけ敵性を持つ、読まれなかった文字。 */
public class UnreadCharacterEntity extends Monster implements ItemSupplier {
    public static final int STATE_FLYING = 0;
    public static final int STATE_LANDING = 1;
    public static final int STATE_SCATTERING = 2;
    private static final EntityDataAccessor<Integer> STATE = SynchedEntityData.defineId(UnreadCharacterEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> MOLDERED = SynchedEntityData.defineId(UnreadCharacterEntity.class, EntityDataSerializers.BOOLEAN);

    private String zoneId = "";
    private String groupId = "";
    private int flightTicks;
    private int stateTicks;
    private int attackCooldown;
    private boolean bossOwnedForC205;

    public UnreadCharacterEntity(EntityType<? extends UnreadCharacterEntity> type, Level level) {
        super(type, level);
        setNoGravity(true);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 8.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.22D)
                .add(Attributes.FOLLOW_RANGE, 32.0D)
                .add(Attributes.ATTACK_DAMAGE, 2.0D);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(STATE, STATE_FLYING);
        builder.define(MOLDERED, false);
    }

    public void configureGroup(String zoneId, String groupId, boolean moldered) {
        this.zoneId = zoneId;
        this.groupId = groupId;
        entityData.set(MOLDERED, moldered);
    }

    public String zoneId() {
        return zoneId;
    }

    public String groupId() {
        return groupId;
    }

    public boolean moldered() {
        return entityData.get(MOLDERED);
    }

    /** C2-05のboss由来個体。素材dropや霧cell資源への変換を許さないmarker。 */
    public void setBossOwnedForC205(boolean value) {
        bossOwnedForC205 = value;
    }

    public boolean bossOwnedForC205() {
        return bossOwnedForC205;
    }

    public int swarmState() {
        return entityData.get(STATE);
    }

    public boolean hostileFlying() {
        return swarmState() == STATE_FLYING;
    }

    public void beginLanding() {
        if (swarmState() == STATE_FLYING) {
            setSwarmState(STATE_LANDING);
        }
    }

    public void beginScatter() {
        if (swarmState() != STATE_SCATTERING) {
            setSwarmState(STATE_SCATTERING);
        }
    }

    private void setSwarmState(int state) {
        entityData.set(STATE, state);
        stateTicks = 0;
    }

    @Override
    public void tick() {
        super.tick();
        stateTicks++;
        if (attackCooldown > 0) {
            attackCooldown--;
        }
        if (level().isClientSide) {
            addClientParticles();
            return;
        }
        if (!(level() instanceof ServerLevel serverLevel)) {
            return;
        }
        if (!bossOwnedForC205 && !UnreadHarborFogService.MODE_ACTIVE.equals(UnreadHarborFogService.mode(serverLevel.getServer()))) {
            // 結末で港の霧そのものが晴れた後は、hidden chunkへ残った個体も再出現させない。
            // 局所cellが晴れただけの個体は従来どおり散開演出へ回す。
            discard();
            return;
        }
        if (!bossOwnedForC205 && tickCount % 20 == 0 && UnreadCharacterSwarmService.shouldStopHostility(serverLevel, this)) {
            beginScatter();
        }
        switch (swarmState()) {
            case STATE_FLYING -> tickFlying(serverLevel);
            case STATE_LANDING -> tickLanding(serverLevel);
            case STATE_SCATTERING -> tickScattering(serverLevel);
            default -> setSwarmState(STATE_FLYING);
        }
        if (hostileFlying() && tickCount % 80 == 7) {
            serverLevel.playSound(null, getX(), getY(), getZ(),
                    com.understory.sound.UnderstorySoundEvents.MOB_LETTERS_SWARM.get(), SoundSource.HOSTILE,
                    moldered() ? 0.52F : 0.38F, 0.86F + random.nextFloat() * 0.18F);
        }
    }

    private void tickFlying(ServerLevel level) {
        flightTicks++;
        ServerPlayer target = nearestTarget(level, 24.0D);
        Vec3 motion = getDeltaMovement();
        if (target != null) {
            Vec3 desired = target.position().add(0.0D, 0.85D + Math.sin((tickCount + getId()) * 0.11D) * 0.25D, 0.0D);
            Vec3 direction = desired.subtract(position());
            double distance = direction.length();
            if (distance > 0.05D) {
                double speed = moldered() ? 0.19D : 0.16D;
                motion = motion.scale(0.72D).add(direction.normalize().scale(speed));
            }
            lookAt(target, 20.0F, 20.0F);
            if (distanceTo(target) < 1.05D && attackCooldown <= 0) {
                ChapterFogRulesDefinition.FogMob mob = UnreadHarborFogService.mobRule(getServer());
                float damage = (float) (mob == null ? 2.0D : mob.contactDamage());
                target.hurt(damageSources().mobAttack(this), damage);
                attackCooldown = 20;
            }
        } else {
            double drift = (getId() % 7 - 3) * 0.006D;
            motion = motion.scale(0.78D).add(drift, Math.sin((tickCount + getId()) * 0.07D) * 0.012D, -drift);
        }
        motion = clampMotion(motion, 0.28D);
        setDeltaMovement(motion);
        move(MoverType.SELF, getDeltaMovement());
        if (flightTicks > 180 && tickCount % 20 == 0 && random.nextFloat() < 0.28F) {
            beginLanding();
        }
    }

    private void tickLanding(ServerLevel level) {
        Vec3 motion = getDeltaMovement().scale(0.68D).add(0.0D, -0.075D, 0.0D);
        setDeltaMovement(clampMotion(motion, 0.16D));
        move(MoverType.SELF, getDeltaMovement());
        ServerPlayer close = nearestTarget(level, 4.0D);
        if (close != null && stateTicks < 30) {
            setSwarmState(STATE_FLYING);
            return;
        }
        if (onGround() || stateTicks > 80) {
            if (UnreadCharacterSwarmService.convertToLetter(level, this)) {
                discard();
            } else {
                beginScatter();
            }
        }
    }

    private void tickScattering(ServerLevel level) {
        double seed = (getUUID().getLeastSignificantBits() & 7) - 3.5D;
        Vec3 motion = getDeltaMovement().scale(0.78D).add(seed * 0.01D, 0.035D, -seed * 0.008D);
        setDeltaMovement(clampMotion(motion, 0.20D));
        move(MoverType.SELF, getDeltaMovement());
        if (stateTicks > 80) {
            discard();
        }
    }

    private static Vec3 clampMotion(Vec3 motion, double max) {
        double length = motion.length();
        return length > max ? motion.normalize().scale(max) : motion;
    }

    private ServerPlayer nearestTarget(ServerLevel level, double radius) {
        AABB box = getBoundingBox().inflate(radius);
        ServerPlayer nearest = null;
        double nearestDistance = Double.MAX_VALUE;
        for (ServerPlayer player : level.getEntitiesOfClass(ServerPlayer.class, box,
                player -> player.isAlive() && !player.isSpectator() && !player.isCreative())) {
            double distance = distanceToSqr(player);
            if (distance < nearestDistance) {
                nearestDistance = distance;
                nearest = player;
            }
        }
        return nearest;
    }

    private void addClientParticles() {
        if (!hostileFlying() || tickCount % 3 != 0) {
            return;
        }
        int count = moldered() ? 3 : 2;
        for (int i = 0; i < count; i++) {
            level().addParticle(ParticleTypes.ASH,
                    getX() - getDeltaMovement().x * (2 + i),
                    getY() + 0.08D - getDeltaMovement().y * (2 + i),
                    getZ() - getDeltaMovement().z * (2 + i),
                    0.0D, 0.0D, 0.0D);
        }
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean recentlyHit) {
        super.dropCustomDeathLoot(level, source, recentlyHit);
        if (!hostileFlying() || bossOwnedForC205
                || com.understory.encounter.UnreadShipEncounterService.insideBossArena(blockPosition())) {
            return;
        }
        ChapterFogRulesDefinition.FogMob mob = UnreadHarborFogService.mobRule(getServer());
        double paperChance = mob == null ? 0.8D : mob.paperPieceDropChance();
        double unansweredChance = mob == null ? 0.02D : mob.unansweredLetterDropChance();
        if (random.nextDouble() < paperChance) {
            spawnAtLocation(Chapter2LetterItems.paperPiece());
        }
        if (random.nextDouble() < unansweredChance) {
            spawnAtLocation(Chapter2LetterItems.unansweredLetter());
        }
    }

    /** 確率の境界を乱数なしで検証するためのpure判定。rollは[0,1)。 */
    public static boolean rollSucceeds(double roll, double chance) {
        return roll >= 0.0D && roll < chance;
    }

    @Override
    public ItemStack getItem() {
        return new ItemStack(com.understory.item.UnderstoryItems.UNREAD_LETTER.get());
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public boolean requiresCustomPersistence() {
        return true;
    }

    @Override
    public boolean shouldBeSaved() {
        return !bossOwnedForC205 && super.shouldBeSaved();
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        zoneId = tag.getString("understory_zone_id");
        groupId = tag.getString("understory_group_id");
        flightTicks = tag.getInt("understory_flight_ticks");
        stateTicks = tag.getInt("understory_state_ticks");
        entityData.set(STATE, tag.getInt("understory_swarm_state"));
        entityData.set(MOLDERED, tag.getBoolean("understory_moldered"));
        bossOwnedForC205 = tag.getBoolean("understory_boss_owned_c205");
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("understory_zone_id", zoneId);
        tag.putString("understory_group_id", groupId);
        tag.putInt("understory_flight_ticks", flightTicks);
        tag.putInt("understory_state_ticks", stateTicks);
        tag.putInt("understory_swarm_state", swarmState());
        tag.putBoolean("understory_moldered", moldered());
        tag.putBoolean("understory_boss_owned_c205", bossOwnedForC205);
    }
}
