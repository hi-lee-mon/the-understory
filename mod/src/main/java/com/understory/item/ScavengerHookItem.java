package com.understory.item;

import com.understory.salvage.SalvageObjectEntity;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** S2-03：拾い人の鉤。掴む・引くの骨格——ブロックへ引っ掛け、近くの落ちた拾い物を手元へ引く。 */
public class ScavengerHookItem extends Item {
    private static final double BLOCK_REACH = 14.0D;
    private static final double ITEM_PULL_RADIUS = 7.0D;

    public ScavengerHookItem(Properties properties) {
        super(properties);
    }

    /** 武器としての耐久消費。道具分類は持たないが、打撃は1点・採掘は2点をバニラ武器と同じ規則で削る。 */
    @Override
    public boolean hurtEnemy(ItemStack stack, net.minecraft.world.entity.LivingEntity target, net.minecraft.world.entity.LivingEntity attacker) {
        return true;
    }

    @Override
    public void postHurtEnemy(ItemStack stack, net.minecraft.world.entity.LivingEntity target, net.minecraft.world.entity.LivingEntity attacker) {
        stack.hurtAndBreak(1, attacker, net.minecraft.world.entity.EquipmentSlot.MAINHAND);
    }

    @Override
    public boolean mineBlock(ItemStack stack, Level level, net.minecraft.world.level.block.state.BlockState state,
                             net.minecraft.core.BlockPos pos, net.minecraft.world.entity.LivingEntity miningEntity) {
        if (!level.isClientSide && state.getDestroySpeed(level, pos) != 0.0F) {
            stack.hurtAndBreak(2, miningEntity, net.minecraft.world.entity.EquipmentSlot.MAINHAND);
        }
        return true;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        HitResult hit = player.pick(BLOCK_REACH, 0.0F, false);
        if (hit.getType() == HitResult.Type.BLOCK) {
            BlockHitResult blockHit = (BlockHitResult) hit;
            if (!level.isClientSide) {
                Vec3 target = Vec3.atCenterOf(blockHit.getBlockPos());
                Vec3 pull = target.subtract(player.position()).normalize().scale(0.85D);
                player.setDeltaMovement(player.getDeltaMovement().add(pull.x, Math.max(0.22D, pull.y * 0.65D), pull.z));
                player.hurtMarked = true;
                stack.hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
            }
            player.getCooldowns().addCooldown(this, 20);
            player.swing(hand, true);
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }

        if (!level.isClientSide) {
            AABB area = player.getBoundingBox().inflate(ITEM_PULL_RADIUS);
            Entity best = null;
            double bestDistance = Double.MAX_VALUE;
            for (Entity entity : level.getEntities(player, area, entity ->
                    entity instanceof ItemEntity || entity instanceof SalvageObjectEntity)) {
                double distance = entity.distanceToSqr(player);
                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = entity;
                }
            }
            if (best != null) {
                Vec3 offset = player.position().add(0.0D, 0.7D, 0.0D).subtract(best.position());
                double distance = offset.length();
                if (best instanceof ItemEntity itemEntity) {
                    double strength = Math.min(0.25D, distance * 0.08D);
                    Vec3 pull = distance > 1.0E-4D ? offset.normalize().scale(strength) : Vec3.ZERO;
                    itemEntity.setDeltaMovement(pull);
                    itemEntity.hurtMarked = true;
                } else {
                    best.setPos(best.position().add(offset.scale(0.25D)));
                }
                stack.hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
                player.getCooldowns().addCooldown(this, 20);
                player.swing(hand, true);
                return InteractionResultHolder.sidedSuccess(stack, false);
            }
        }
        player.swing(hand, true);
        return InteractionResultHolder.pass(stack);
    }
}
