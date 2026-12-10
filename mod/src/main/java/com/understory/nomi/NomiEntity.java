package com.understory.nomi;

import com.understory.attachment.UnderstoryAttachments;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.goal.FollowOwnerGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ItemSupplier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/**
 * VS-19：ノミの骨格実体。
 * 内部は追従・命名の既存機構を使う飼い慣らし済みMobだが、生死と戦闘のルールは持たせない。
 * 見た目は光る頁めいた仮表示として item renderer 側で紙を描く。
 */
public class NomiEntity extends TamableAnimal implements ItemSupplier {

    public NomiEntity(EntityType<? extends NomiEntity> type, Level level) {
        super(type, level);
        this.setPersistenceRequired();
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(1, new FollowOwnerGoal(this, 1.25, 6.0F, 2.0F));
        this.goalSelector.addGoal(2, new LookAtPlayerGoal(this, Player.class, 6.0F));
        this.goalSelector.addGoal(3, new RandomLookAroundGoal(this));
    }

    @Override
    public AgeableMob getBreedOffspring(ServerLevel level, AgeableMob otherParent) {
        return null;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.3)
                .add(Attributes.FOLLOW_RANGE, 48.0);
    }

    @Override
    public boolean isFood(ItemStack stack) {
        return false;
    }

    @Override
    public boolean canMate(Animal otherAnimal) {
        return false;
    }

    @Override
    public boolean canAttack(LivingEntity target) {
        return false;
    }

    @Override
    public boolean doHurtTarget(net.minecraft.world.entity.Entity target) {
        return false;
    }

    @Override
    public boolean wantsToAttack(LivingEntity target, LivingEntity owner) {
        return false;
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        return true;
    }

    @Override
    public boolean canBeSeenAsEnemy() {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    public boolean canBeLeashed() {
        return false;
    }

    @Override
    protected net.minecraft.sounds.SoundEvent getAmbientSound() {
        return net.minecraft.sounds.SoundEvents.ALLAY_AMBIENT_WITHOUT_ITEM;
    }

    @Override
    protected net.minecraft.sounds.SoundEvent getHurtSound(DamageSource source) {
        return net.minecraft.sounds.SoundEvents.ALLAY_HURT;
    }

    @Override
    protected net.minecraft.sounds.SoundEvent getDeathSound() {
        return net.minecraft.sounds.SoundEvents.ALLAY_DEATH;
    }

    @Override
    public ItemStack getItem() {
        return new ItemStack(Items.PAPER);
    }

    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        if (!held.is(Items.NAME_TAG)) {
            return InteractionResult.PASS;
        }
        Component customName = held.get(DataComponents.CUSTOM_NAME);
        if (!player.getUUID().equals(this.getOwnerUUID())) {
            // PASS だとバニラ名札処理が後続で誰でも命名してしまうため、操作だけは消費して何もしない。
            return InteractionResult.sidedSuccess(this.level().isClientSide());
        }
        if (customName == null) {
            return InteractionResult.PASS;
        }
        if (!this.level().isClientSide()) {
            this.setCustomName(customName);
            this.setPersistenceRequired();
            if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
                serverPlayer.getData(UnderstoryAttachments.PLAYER_NOMI.get()).putString("custom_name", customName.getString());
            }
            if (!player.getAbilities().instabuild) {
                held.shrink(1);
            }
        }
        return InteractionResult.sidedSuccess(this.level().isClientSide());
    }

    @Override
    public void tick() {
        super.tick();
        this.setOrderedToSit(false);
        this.setInSittingPose(false);
        if (!this.level().isClientSide()
                && this.tickCount % 40 == 0
                && this.getOwnerUUID() != null
                && this.level() instanceof net.minecraft.server.level.ServerLevel serverLevel) {
            net.minecraft.server.level.ServerPlayer owner = serverLevel.getServer().getPlayerList().getPlayer(this.getOwnerUUID());
            if (owner != null) {
                String expected = owner.getData(UnderstoryAttachments.PLAYER_NOMI.get()).getString("entity_uuid");
                if (!expected.isEmpty() && !expected.equals(this.getUUID().toString())) {
                    // 個人層のUUIDが正本。未ロードだった旧実体が後から出ても残さない。
                    this.discard();
                }
            }
        }
    }
}
