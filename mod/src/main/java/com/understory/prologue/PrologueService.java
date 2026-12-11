package com.understory.prologue;

import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.salvage.ContentPlacementIds;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.LinkedHashSet;
import java.util.Set;

/** VS-20：序章の小選択・命名機会・初回帰還を個人層へ記録する。 */
public final class PrologueService {
    public static final int SCHEMA_VERSION = 1;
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
        CompoundTag state = state(player);
        state.putInt("schema_version", SCHEMA_VERSION);
        if (player.getInventory().contains(new net.minecraft.world.item.ItemStack(Items.NAME_TAG))) {
            state.putBoolean("name_tag_opportunity", true);
        }
        if (!player.getData(UnderstoryAttachments.PLAYER_NOMI.get()).getString("custom_name").isEmpty()) {
            state.putBoolean("nomi_named", true);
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
        CompoundTag state = state(player);
        state.putInt("schema_version", SCHEMA_VERSION);
        addCsv(state, "reclaimed_types", type);
    }

    /** 浜の口・村共同箱のどちらでも、最初に現実へ帰れた時点を序章完了とする。 */
    public static void onReturned(ServerPlayer player, String route) {
        evaluatePlayer(player);
        CompoundTag state = state(player);
        state.putInt("schema_version", SCHEMA_VERSION);
        if (state.getBoolean("completed")) {
            return;
        }
        state.putBoolean("completed", true);
        state.putString("first_return_route", route);
        state.putLong("completed_game_time", player.serverLevel().getGameTime());
        state.putBoolean("name_tag_available_at_completion",
                state.getBoolean("name_tag_opportunity") || state.getBoolean("nomi_named"));

        Set<String> discardedTypes = new LinkedHashSet<>();
        PlayerDiscards discards = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        for (PlayerDiscards.DiscardRecord record : discards.discardHistory()) {
            if (SMALL_CHOICE_TYPES.contains(record.originType())) {
                discardedTypes.add(record.originType());
            }
        }
        Set<String> reclaimed = csv(state.getString("reclaimed_types"));
        for (String type : discardedTypes) {
            if (!reclaimed.contains(type)) {
                addCsv(state, "left_types", type);
            }
        }
    }

    private static CompoundTag state(ServerPlayer player) {
        return player.getData(UnderstoryAttachments.PLAYER_PROLOGUE.get());
    }

    private static void addCsv(CompoundTag state, String key, String value) {
        Set<String> values = csv(state.getString(key));
        if (values.add(value)) {
            state.putString(key, String.join(",", values));
        }
    }

    private static Set<String> csv(String raw) {
        Set<String> result = new LinkedHashSet<>();
        if (raw == null || raw.isEmpty()) {
            return result;
        }
        for (String value : raw.split(",")) {
            if (!value.isEmpty()) {
                result.add(value);
            }
        }
        return result;
    }
}
