package com.understory.trashbin;

import com.understory.block.UnderstoryBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.Optional;
import java.util.UUID;

/** VS-02：デカいゴミ箱の所有者。所有者の捨て場へ転移するために保持する。 */
public class L2TrashBinBlockEntity extends BlockEntity {
    @Nullable
    private UUID ownerUuid;
    private String ownerName = "";
    private boolean namedDevice;

    public L2TrashBinBlockEntity(BlockPos pos, BlockState blockState) {
        super(UnderstoryBlockEntities.L2_TRASH_BIN.get(), pos, blockState);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (ownerUuid != null) {
            tag.putString("owner_uuid", ownerUuid.toString());
        }
        if (!ownerName.isEmpty()) {
            tag.putString("owner_name", ownerName);
        }
        tag.putBoolean("named_device", namedDevice);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        try {
            ownerUuid = tag.contains("owner_uuid") ? UUID.fromString(tag.getString("owner_uuid")) : null;
        } catch (IllegalArgumentException ignored) {
            ownerUuid = null;
        }
        ownerName = tag.getString("owner_name");
        namedDevice = tag.getBoolean("named_device");
    }

    public void setOwner(UUID uuid, String name) {
        ownerUuid = uuid;
        ownerName = name;
        setChanged();
    }

    public Optional<UUID> ownerUuid() {
        return Optional.ofNullable(ownerUuid);
    }

    public String ownerName() {
        return ownerName;
    }

    public void setNamedDevice(boolean namedDevice) {
        this.namedDevice = namedDevice;
        setChanged();
    }

    public boolean namedDevice() {
        return namedDevice;
    }
}
