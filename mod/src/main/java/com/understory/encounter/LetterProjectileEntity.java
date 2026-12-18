package com.understory.encounter;

import com.understory.item.UnderstoryItems;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** C2-05：飛来中だけ敵性で、着地するとboss供給手紙へ変わる手紙投射物。 */
public class LetterProjectileEntity extends Display.ItemDisplay {
    private double startX;
    private double startY;
    private double startZ;
    private double targetX;
    private double targetY;
    private double targetZ;
    private int flightTicks = 40;
    private int ageTicks;
    private float damage = 3.0F;
    private int waveIndex;
    private boolean bossOwned = true;

    public LetterProjectileEntity(EntityType<? extends LetterProjectileEntity> type, Level level) {
        super(type, level);
        setNoGravity(true);
        setInvulnerable(true);
        getSlot(0).set(new ItemStack(UnderstoryItems.UNREAD_LETTER.get()));
    }

    public void configure(Vec3 start, Vec3 target, int flightTicks, float damage, int waveIndex) {
        this.startX = start.x;
        this.startY = start.y;
        this.startZ = start.z;
        this.targetX = target.x;
        this.targetY = target.y;
        this.targetZ = target.z;
        this.flightTicks = Math.max(5, flightTicks);
        this.damage = damage;
        this.waveIndex = waveIndex;
        this.ageTicks = 0;
        this.bossOwned = true;
    }

    public int waveIndex() { return waveIndex; }
    public boolean bossOwned() { return bossOwned; }
    public Vec3 target() { return new Vec3(targetX, targetY, targetZ); }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            if (tickCount % 2 == 0) {
                level().addParticle(ParticleTypes.ASH, getX(), getY(), getZ(), 0.0D, -0.01D, 0.0D);
            }
            return;
        }
        if (!(level() instanceof ServerLevel serverLevel)) {
            return;
        }
        ageTicks++;
        double u = Math.min(1.0D, ageTicks / (double) flightTicks);
        double x = startX + (targetX - startX) * u;
        double y = startY + (targetY - startY) * u + Math.sin(u * Math.PI) * 2.0D;
        double z = startZ + (targetZ - startZ) * u;
        setPos(x, y, z);
        ServerPlayer hit = findHitPlayer(serverLevel);
        if (hit != null) {
            hit.hurt(damageSources().generic(), damage);
            UnreadShipEncounterService.convertProjectileToSupply(serverLevel, this);
            return;
        }
        if (u >= 1.0D) {
            UnreadShipEncounterService.convertProjectileToSupply(serverLevel, this);
        }
    }

    private ServerPlayer findHitPlayer(ServerLevel level) {
        for (ServerPlayer player : level.getEntitiesOfClass(ServerPlayer.class, getBoundingBox().inflate(0.65D),
                candidate -> candidate.isAlive() && !candidate.isSpectator() && !candidate.isCreative())) {
            return player;
        }
        return null;
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        startX = tag.getDouble("understory_start_x");
        startY = tag.getDouble("understory_start_y");
        startZ = tag.getDouble("understory_start_z");
        targetX = tag.getDouble("understory_target_x");
        targetY = tag.getDouble("understory_target_y");
        targetZ = tag.getDouble("understory_target_z");
        flightTicks = Math.max(5, tag.getInt("understory_flight_ticks"));
        ageTicks = Math.max(0, tag.getInt("understory_age_ticks"));
        damage = tag.contains("understory_damage") ? tag.getFloat("understory_damage") : 3.0F;
        waveIndex = tag.getInt("understory_wave_index");
        bossOwned = !tag.contains("understory_boss_owned") || tag.getBoolean("understory_boss_owned");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putDouble("understory_start_x", startX);
        tag.putDouble("understory_start_y", startY);
        tag.putDouble("understory_start_z", startZ);
        tag.putDouble("understory_target_x", targetX);
        tag.putDouble("understory_target_y", targetY);
        tag.putDouble("understory_target_z", targetZ);
        tag.putInt("understory_flight_ticks", flightTicks);
        tag.putInt("understory_age_ticks", ageTicks);
        tag.putFloat("understory_damage", damage);
        tag.putInt("understory_wave_index", waveIndex);
        tag.putBoolean("understory_boss_owned", bossOwned);
    }
}
