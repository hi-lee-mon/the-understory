package com.understory.encounter;

import com.understory.item.UnderstoryItems;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/** C2-05：TX-02-F11「差出人のない手紙」。表書きを読んだplayerだけが拾えるworld表示。 */
public class SenderlessLetterEntity extends Display.ItemDisplay {
    private final LinkedHashSet<UUID> readers = new LinkedHashSet<>();

    public SenderlessLetterEntity(EntityType<? extends SenderlessLetterEntity> type, Level level) {
        super(type, level);
        setNoGravity(true);
        setInvulnerable(true);
        setGlowingTag(true);
        getSlot(0).set(new ItemStack(UnderstoryItems.SENDERLESS_LETTER.get()));
    }

    public boolean hasRead(UUID uuid) {
        return readers.contains(uuid);
    }

    public void markRead(UUID uuid) {
        readers.add(uuid);
    }

    public Set<UUID> readers() {
        return java.util.Collections.unmodifiableSet(readers);
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public int getTeamColor() {
        return 0xE7D9A8;
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.SUCCESS;
        }
        return UnreadShipEncounterService.interactSenderlessLetter(serverPlayer, this) ? InteractionResult.SUCCESS : InteractionResult.FAIL;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        readers.clear();
        ListTag rows = tag.getList("understory_readers", Tag.TAG_STRING);
        for (int i = 0; i < rows.size(); i++) {
            try {
                readers.add(UUID.fromString(rows.getString(i)));
            } catch (IllegalArgumentException ignored) {
                // 壊れたreader 1件でF11を失わない。
            }
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        ListTag rows = new ListTag();
        for (UUID reader : readers) {
            rows.add(StringTag.valueOf(reader.toString()));
        }
        tag.put("understory_readers", rows);
    }
}
