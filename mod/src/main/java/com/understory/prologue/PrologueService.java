package com.understory.prologue;

import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.PlayerPrologueState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.salvage.ContentPlacementIds;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** VS-20：序章の小選択・命名機会・初回帰還を個人層へ記録する。 */
public final class PrologueService {
    private static final Set<String> SMALL_CHOICE_TYPES = Set.of("molder_material", "unclassifiable", "l1_bin", "l2_bin");

    private PrologueService() {
    }

    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) {
            return;
        }
        if (!player.serverLevel().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL) || player.tickCount % 20 != 0) {
            return;
        }
        evaluatePlayer(player);
    }

    /** 検証から直接呼べる状態更新本体。 */
    public static void evaluatePlayer(ServerPlayer player) {
        PlayerPrologueState state = state(player);
        PlayerPrologueState updated = state;
        if (player.getInventory().contains(new net.minecraft.world.item.ItemStack(Items.NAME_TAG))) {
            updated = updated.withNameTagOpportunity();
        }
        if (!player.getData(UnderstoryAttachments.PLAYER_NOMI.get()).getString("custom_name").isEmpty()) {
            updated = updated.withNomiNamed();
        }
        if (!updated.equals(state)) {
            player.setData(UnderstoryAttachments.PLAYER_PROLOGUE.get(), updated);
        }
    }

    /** 自分の区画から自分の物を拾い直した時点で、種別ごとの選択を残す。 */
    public static void onSalvagePicked(ServerPlayer player, String placementId) {
        String prefix = ContentPlacementIds.discardObjectOwnerPrefix(player.getUUID());
        if (!placementId.startsWith(prefix)) {
            return;
        }
        String rest = placementId.substring(prefix.length());
        int separator = rest.indexOf(':');
        if (separator <= 0) {
            return;
        }
        String type = rest.substring(0, separator);
        if (!SMALL_CHOICE_TYPES.contains(type)) {
            return;
        }
        PlayerPrologueState state = state(player);
        PlayerPrologueState updated = state.withReclaimedType(type);
        if (!updated.equals(state)) {
            player.setData(UnderstoryAttachments.PLAYER_PROLOGUE.get(), updated);
        }
    }

    /** 浜の口・村共同箱のどちらでも、最初に現実へ帰れた時点を序章完了とする。 */
    public static void onReturned(ServerPlayer player, String route) {
        evaluatePlayer(player);
        PlayerPrologueState state = state(player);
        if (state.completed()) {
            return;
        }

        Set<String> discardedTypes = new LinkedHashSet<>();
        PlayerDiscards discards = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        for (PlayerDiscards.DiscardRecord record : discards.discardHistory()) {
            if (SMALL_CHOICE_TYPES.contains(record.originType())) {
                discardedTypes.add(record.originType());
            }
        }
        List<String> newlyLeftTypes = new ArrayList<>();
        for (String type : discardedTypes) {
            if (!state.reclaimedTypes().contains(type)) {
                newlyLeftTypes.add(type);
            }
        }
        player.setData(UnderstoryAttachments.PLAYER_PROLOGUE.get(), state.complete(
                route,
                player.serverLevel().getGameTime(),
                state.nameTagOpportunity() || state.nomiNamed(),
                newlyLeftTypes));
    }

    private static PlayerPrologueState state(ServerPlayer player) {
        return player.getData(UnderstoryAttachments.PLAYER_PROLOGUE.get());
    }
}
