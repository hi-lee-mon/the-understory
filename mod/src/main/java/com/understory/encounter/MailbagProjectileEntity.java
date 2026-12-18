package com.understory.encounter;

import com.understory.item.UnderstoryItems;
import com.understory.sound.UnderstorySoundEvents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** C2-05：郵袋投擲のtelegraph marker兼AoE本体。2.5秒の警告後、中心8HP/端6HPで着弾する。 */
public class MailbagProjectileEntity extends Display.ItemDisplay {
    public static final int TELEGRAPH_TICKS = 50;
    public static final double RADIUS = 4.0D;
    private static final DustParticleOptions WARNING_DUST = new DustParticleOptions(new Vector3f(0.36F, 0.31F, 0.25F), 0.9F);

    private int remainingTicks = TELEGRAPH_TICKS;
    private int waveIndex;
    private boolean bossOwned = true;

    public MailbagProjectileEntity(EntityType<? extends MailbagProjectileEntity> type, Level level) {
        super(type, level);
        setNoGravity(true);
        setInvulnerable(true);
        getSlot(0).set(new ItemStack(UnderstoryItems.UNDELIVERED_MAIL_BUNDLE.get()));
    }

    public void configure(int waveIndex) {
        this.waveIndex = waveIndex;
        this.remainingTicks = TELEGRAPH_TICKS;
        this.bossOwned = true;
    }

    public boolean bossOwned() { return bossOwned; }
    public int waveIndex() { return waveIndex; }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide) {
            if (tickCount % 4 == 0) {
                level().addParticle(ParticleTypes.ASH, getX(), getY() + 0.15D, getZ(), 0.0D, 0.02D, 0.0D);
            }
            return;
        }
        if (!(level() instanceof ServerLevel serverLevel)) {
            return;
        }
        remainingTicks--;
        if (remainingTicks % 5 == 0) {
            // 範囲そのものを円で読めるようにする。中心の郵袋表示だけでは半径4Bが伝わらない。
            for (int i = 0; i < 32; i++) {
                double angle = i / 32.0D * Math.PI * 2.0D;
                serverLevel.sendParticles(WARNING_DUST,
                        getX() + Math.cos(angle) * RADIUS,
                        getY() + 0.08D,
                        getZ() + Math.sin(angle) * RADIUS,
                        1, 0.0D, 0.0D, 0.0D, 0.0D);
            }
            serverLevel.sendParticles(WARNING_DUST, getX(), getY() + 0.08D, getZ(), 10, 0.18D, 0.02D, 0.18D, 0.0D);
        }
        if (remainingTicks == 10) {
            serverLevel.playSound(null, getX(), getY(), getZ(), UnderstorySoundEvents.MOB_MAILBAG_THROW.get(), SoundSource.HOSTILE, 0.8F, 0.86F);
        }
        if (remainingTicks <= 0) {
            impact(serverLevel);
        }
    }

    private void impact(ServerLevel level) {
        Vec3 center = position();
        for (ServerPlayer player : level.getEntitiesOfClass(ServerPlayer.class, getBoundingBox().inflate(RADIUS),
                candidate -> candidate.isAlive() && !candidate.isSpectator() && !candidate.isCreative())) {
            double dx = player.getX() - center.x;
            double dz = player.getZ() - center.z;
            double horizontal = Math.sqrt(dx * dx + dz * dz);
            if (horizontal > RADIUS || Math.abs(player.getY() - getY()) > 3.0D) {
                continue;
            }
            float damage = (float) (8.0D - 2.0D * Math.min(1.0D, horizontal / RADIUS));
            player.hurt(damageSources().generic(), damage);
            Vec3 push = player.position().subtract(center).normalize().scale(0.75D);
            player.push(push.x, 0.28D, push.z);
        }
        level.sendParticles(ParticleTypes.EXPLOSION, getX(), getY() + 0.2D, getZ(), 3, 0.35D, 0.15D, 0.35D, 0.01D);
        level.sendParticles(new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM,
                new ItemStack(UnderstoryItems.UNREAD_LETTER.get())), getX(), getY() + 0.3D, getZ(), 36, 1.2D, 0.2D, 1.2D, 0.03D);
        discard();
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        remainingTicks = Math.max(1, tag.contains("understory_remaining_ticks") ? tag.getInt("understory_remaining_ticks") : TELEGRAPH_TICKS);
        waveIndex = tag.getInt("understory_wave_index");
        bossOwned = !tag.contains("understory_boss_owned") || tag.getBoolean("understory_boss_owned");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("understory_remaining_ticks", remainingTicks);
        tag.putInt("understory_wave_index", waveIndex);
        tag.putBoolean("understory_boss_owned", bossOwned);
    }
}
