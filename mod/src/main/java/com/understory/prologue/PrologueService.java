package com.understory.prologue;

import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.PlayerPrologueState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.attachment.DiscardClassification;
import com.understory.salvage.ContentPlacementIds;
import com.understory.TheUnderstory;
import com.understory.discard.OriginDeliveryData;
import com.understory.discard.OriginDeliveryService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** VS-20：序章の小選択・命名機会・初回帰還を個人層へ記録する。 */
public final class PrologueService {
    private static final Set<String> SMALL_CHOICE_TYPES = DiscardClassification.PHYSICAL_ORIGIN_TYPES;
    private static final String ATTACHMENTS_KEY = "neoforge:attachments";
    private static final String PLAYER_PROLOGUE_KEY = TheUnderstory.MODID + ":player_prologue";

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
        if (!player.getData(UnderstoryAttachments.PLAYER_NOMI.get()).customName().isEmpty()) {
            updated = updated.withNomiNamed();
        }
        if (!updated.equals(state)) {
            player.setData(UnderstoryAttachments.PLAYER_PROLOGUE.get(), updated);
        }
    }

    /** HG-0106d：序章完了前の呼び水をdegrade候補から外す。 */
    private static final com.understory.discard.DeliveryProtectionProbe DELIVERY_PROTECTION_PROBE = PrologueService::isDeliveryMemoryProtected;

    public static void registerDeliveryProtection() {
        OriginDeliveryService.registerProtectionProbe(DELIVERY_PROTECTION_PROBE);
    }

    private static boolean isDeliveryMemoryProtected(MinecraftServer server, OriginDeliveryData.DeliveryRecord record) {
        if (!record.invitationBait || record.ownerUuid == null) {
            return false;
        }
        return !readPlayerPrologue(server, record.ownerUuid).completed();
    }

    /** オンラインは現在値、オフラインはplayerdataの保存値から序章完了だけを読む。読めない場合は未完として保護する。 */
    private static PlayerPrologueState readPlayerPrologue(MinecraftServer server, UUID owner) {
        ServerPlayer online = server.getPlayerList().getPlayer(owner);
        if (online != null) {
            return online.getData(UnderstoryAttachments.PLAYER_PROLOGUE.get());
        }
        Path path = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(owner + ".dat");
        if (!Files.exists(path)) {
            return PlayerPrologueState.EMPTY;
        }
        try {
            CompoundTag root = NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap());
            if (!root.contains(ATTACHMENTS_KEY, Tag.TAG_COMPOUND)) {
                return PlayerPrologueState.EMPTY;
            }
            CompoundTag attachments = root.getCompound(ATTACHMENTS_KEY);
            if (!attachments.contains(PLAYER_PROLOGUE_KEY, Tag.TAG_COMPOUND)) {
                return PlayerPrologueState.EMPTY;
            }
            return PlayerPrologueState.fromTag(attachments.getCompound(PLAYER_PROLOGUE_KEY));
        } catch (IOException | RuntimeException e) {
            TheUnderstory.LOGGER.warn("オフラインプレイヤーの序章状態を読めませんでした: {}", owner, e);
            return PlayerPrologueState.EMPTY;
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
            com.understory.measurement.MeasurementGameplayService.recordSmallChoice(player, "repicked", null);
        }
    }

    /** 浜の口・村共同箱のどちらでも、最初に現実へ帰れた時点を序章完了とする。 */
    public static void onReturned(ServerPlayer player, String route) {
        evaluatePlayer(player);
        PlayerPrologueState state = state(player);
        if (state.completed()) {
            return;
        }

        PlayerDiscards discards = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        Set<String> discardedTypes = new LinkedHashSet<>(discards.smallChoiceTypes());
        discardedTypes.retainAll(SMALL_CHOICE_TYPES);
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
        if (!newlyLeftTypes.isEmpty()) {
            com.understory.measurement.MeasurementGameplayService.recordSmallChoice(player, "left", null);
        }
    }

    private static PlayerPrologueState state(ServerPlayer player) {
        return player.getData(UnderstoryAttachments.PLAYER_PROLOGUE.get());
    }
}
