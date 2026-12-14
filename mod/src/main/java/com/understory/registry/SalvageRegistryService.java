package com.understory.registry;

import com.understory.attachment.PlayerDiscards;
import com.understory.content.PlacementIdMigration;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.salvage.SalvageObjectData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;

/** S2-03：拾得図鑑へ綴じられた拾得物の個別層台帳。 */
public final class SalvageRegistryService {
    private static final net.minecraft.tags.TagKey<net.minecraft.world.item.Item> MOLDER_MATERIALS_TAG = net.minecraft.tags.TagKey.create(
            net.minecraft.core.registries.Registries.ITEM,
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(com.understory.TheUnderstory.MODID, "molder_materials"));
    private SalvageRegistryService() {
    }

    /** 拾得実体の配置IDを最優先に、配置IDを持たない由来物だけは由来の指紋を使う。 */
    public static Optional<String> registrationKey(ItemStack stack) {
        if (stack.isEmpty() || stack.has(UnderstoryDataComponents.JOURNAL_COPY.get())) {
            return Optional.empty();
        }
        SalvageObjectData object = stack.get(UnderstoryDataComponents.SALVAGE_OBJECT.get());
        if (object != null && !object.placementId().isEmpty()) {
            return Optional.of("object:" + PlacementIdMigration.canonicalize(object.placementId()));
        }
        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        String customName = stack.has(DataComponents.CUSTOM_NAME)
                ? stack.getHoverName().getString()
                : "";
        OriginData origin = stack.get(UnderstoryDataComponents.ORIGIN.get());
        if (origin == null) {
            if (Boolean.TRUE.equals(stack.get(UnderstoryDataComponents.NAMED_SALVAGE.get())) && !customName.isEmpty()) {
                return Optional.of("named:" + itemId + ":" + customName);
            }
            if (stack.is(MOLDER_MATERIALS_TAG)) {
                return Optional.of("material:" + itemId);
            }
            return Optional.empty();
        }
        String owner = origin.ownerUuid().map(java.util.UUID::toString).orElse("unknown");
        return Optional.of(String.join("|",
                "origin",
                itemId,
                owner,
                origin.ownerName(),
                origin.discardedLocation(),
                origin.originType(),
                origin.flavor(),
                customName));
    }

    public static boolean isRegistrable(ItemStack stack) {
        return registrationKey(stack).isPresent();
    }

    public static boolean isRegistered(Player player, ItemStack stack) {
        return registrationKey(stack)
                .map(key -> player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).registeredSalvageKeys().contains(key))
                .orElse(false);
    }

    public static boolean register(ServerPlayer player, ItemStack stack) {
        Optional<String> key = registrationKey(stack);
        if (key.isEmpty() || isRegistered(player, stack)) {
            return false;
        }
        PlayerDiscards current = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), current.withRegisteredSalvage(key.orElseThrow()));
        return true;
    }

    /** 持っている拾得物をまとめて登録する。携行品の中身も対象にし、器へしまっただけで登録不能にしない。 */
    public static int registerCarried(ServerPlayer player) {
        Set<String> keys = new LinkedHashSet<>();
        collectKeys(player.getInventory(), keys);
        PlayerDiscards current = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        Set<String> before = current.registeredSalvageKeys();
        Set<String> added = new LinkedHashSet<>(keys);
        added.removeAll(before);
        if (!added.isEmpty()) {
            player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), current.withRegisteredSalvageKeysAdded(added));
        }
        return added.size();
    }

    private static void collectKeys(Container container, Set<String> keys) {
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            collectKeys(container.getItem(slot), keys, 0);
        }
    }

    private static void collectKeys(ItemStack stack, Set<String> keys, int depth) {
        if (stack.isEmpty() || depth > 8) {
            return;
        }
        registrationKey(stack).ifPresent(keys::add);
        for (ItemStack inner : com.understory.transfer.CarrySchema.containedItems(stack)) {
            collectKeys(inner, keys, depth + 1);
        }
    }
}
