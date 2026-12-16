package com.understory.nomi;

import com.understory.attachment.PlayerNomiState;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * VS-19：ノミの骨格実体。
 * 内部は追従・命名の既存機構を使う飼い慣らし済みMobだが、生死と戦闘のルールは持たせない。
 * S2-05以降の見た目は、光る頁めいた専用GeckoLibモデル。
 */
public class NomiEntity extends TamableAnimal implements GeoEntity {
    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("animation.nomi.idle");
    private static final RawAnimation MOVE = RawAnimation.begin().thenLoop("animation.nomi.move");
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public NomiEntity(EntityType<? extends NomiEntity> type, Level level) {
        super(type, level);
        this.setPersistenceRequired();
    }


    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "nomi", 0, state ->
                state.setAndContinue(state.isMoving() ? MOVE : IDLE)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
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
        return com.understory.sound.UnderstorySoundEvents.MOB_NOMI_TALK.get();
    }

    @Override
    protected net.minecraft.sounds.SoundEvent getHurtSound(DamageSource source) {
        return com.understory.sound.UnderstorySoundEvents.MOB_NOMI_TALK.get();
    }

    @Override
    protected net.minecraft.sounds.SoundEvent getDeathSound() {
        return com.understory.sound.UnderstorySoundEvents.MOB_NOMI_TALK.get();
    }

    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        if (!held.is(Items.NAME_TAG)) {
            // TX-00-NOMI01⑪：名札以外で手を伸ばすことはノミへの問いかけになる。
            // 応答の要否（所有者・1度だけ）はサービス側で決め、ここでは経路だけを繋ぐ。
            if (!this.level().isClientSide()
                    && player.getUUID().equals(this.getOwnerUUID())
                    && player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
                NomiService.noteSpokenTo(serverPlayer);
                return InteractionResult.sidedSuccess(false);
            }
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
                PlayerNomiState.Editor nomiState = serverPlayer.getData(UnderstoryAttachments.PLAYER_NOMI.get()).edit();
                nomiState.setCustomName(customName.getString());
                serverPlayer.setData(UnderstoryAttachments.PLAYER_NOMI.get(), nomiState.build());
                com.understory.measurement.MeasurementGameplayService.recordSmallChoice(serverPlayer, "named", held.copy());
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
                String expected = owner.getData(UnderstoryAttachments.PLAYER_NOMI.get()).entityUuid();
                if (!expected.isEmpty() && !expected.equals(this.getUUID().toString())) {
                    // 個人層のUUIDが正本。未ロードだった旧実体が後から出ても残さない。
                    this.discard();
                }
            }
        }
    }
}
