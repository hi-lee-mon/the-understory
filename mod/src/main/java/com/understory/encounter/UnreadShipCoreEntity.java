package com.understory.encounter;

import com.understory.item.UnderstoryItems;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.joml.Vector3f;

/** C2-05：座礁船の核心。HPを持たず、F11を届ける相互作用対象だけを担う。 */
public class UnreadShipCoreEntity extends Display.ItemDisplay {
    private static final DustParticleOptions CORE_DUST = new DustParticleOptions(new Vector3f(0.95F, 0.72F, 0.32F), 0.85F);

    public UnreadShipCoreEntity(EntityType<? extends UnreadShipCoreEntity> type, Level level) {
        super(type, level);
        setNoGravity(true);
        setInvulnerable(true);
        setGlowingTag(true);
        getSlot(0).set(new ItemStack(UnderstoryItems.UNDELIVERED_MAIL_BUNDLE.get()));
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public int getTeamColor() {
        return 0xD8A23A;
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.SUCCESS;
        }
        return UnreadShipEncounterService.interactCore(serverPlayer, this) ? InteractionResult.SUCCESS : InteractionResult.FAIL;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide && tickCount % 7 == 0) {
            double angle = (tickCount % 42) / 42.0D * Math.PI * 2.0D;
            level().addParticle(CORE_DUST,
                    getX() + Math.cos(angle) * 0.42D,
                    getY() + 0.20D,
                    getZ() + Math.sin(angle) * 0.42D,
                    0.0D, 0.012D, 0.0D);
        }
    }
}
