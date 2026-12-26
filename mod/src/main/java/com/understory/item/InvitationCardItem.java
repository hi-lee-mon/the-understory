package com.understory.item;

import com.understory.network.OpenInvitationPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

/**
 * 案内人の招待状——匿名の手紙とデカいゴミ箱の作り方を併せ持つ固定所持品。
 * 本文はコンポーネントに置かず、開いた人に応じてサーバーから送る。
 */
public class InvitationCardItem extends Item {
    // TX-00-LET01 の正本。差出人は匿名で、口癖だけが滲む4頁構成に固定する。
    private static final List<String> OWNER_PAGES = List.of(
            "あんたが入れる箱の作り方",
            "箱を八つ、大きく組むんだ。　一つの箱には物しか入らない。八つあれば、あんたも入れる。",
            "組めたら、中に入って蓋を閉める。　あとは落ちるだけ——落ちるか、届くかは、着いてみれば分かる。",
            "——返礼だよ、と言っておく。");
    private static final List<String> OTHER_PAGES = List.of(
            "これは、あんた宛じゃない。\n文面は薄れ、拾い読みすることもできない。");

    public InvitationCardItem(Properties properties) {
        super(properties);
    }

    public static boolean isAddressedTo(ItemStack stack, Player player) {
        OriginData origin = stack.get(UnderstoryDataComponents.ORIGIN.get());
        return origin != null && origin.ownerUuid().isPresent() && origin.ownerUuid().get().equals(player.getUUID());
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand usedHand) {
        ItemStack stack = player.getItemInHand(usedHand);
        if (!level.isClientSide() && player instanceof ServerPlayer serverPlayer) {
            boolean addressed = isAddressedTo(stack, serverPlayer);
            List<String> pages = addressed ? OWNER_PAGES : OTHER_PAGES;
            com.understory.nomi.NomiService.noteReadingObserved(serverPlayer);
            PacketDistributor.sendToPlayer(serverPlayer, new OpenInvitationPayload(pages));
            // MUS-05：所有者向け本文だけletter contextを送る——他人向けの読めない1頁では鳴らさない（docs/80 §12.2）
            if (addressed) {
                com.understory.music.ReadingMusicService.sendForForm(serverPlayer, "letter");
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

    /** 通常の item entity 寿命で消えない。虚空落下は onEntityItemUpdate で引き戻す。 */
    @Override
    public int getEntityLifespan(ItemStack itemStack, Level level) {
        return Integer.MAX_VALUE;
    }

    /** 火・爆発・その他の通常の item entity 被ダメージで失われない。 */
    @Override
    public boolean canBeHurtBy(ItemStack stack, DamageSource source) {
        return false;
    }

    @Override
    public boolean onEntityItemUpdate(ItemStack stack, ItemEntity entity) {
        if (entity.getAge() != -32768) {
            entity.setUnlimitedLifetime();
        }
        // 虚空喪失も固定所持性の例外にしない。世界下面へ落ち切る前に浅い高度へ引き戻す。
        double lowestSafeY = entity.level().getMinBuildHeight() + 1.0;
        if (entity.getY() < lowestSafeY) {
            entity.setPos(entity.getX(), lowestSafeY, entity.getZ());
            entity.setDeltaMovement(entity.getDeltaMovement().x, Math.max(entity.getDeltaMovement().y, 0.2), entity.getDeltaMovement().z);
        }
        return false;
    }

    /** シュルカーボックス等へ束ねて持ち運び・紛失させない固定所持品にする。 */
    @Override
    public boolean canFitInsideContainerItems(ItemStack stack) {
        return false;
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return true;
    }
}
