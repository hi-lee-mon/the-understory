package com.understory.salvage;

import com.mojang.math.Transformation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.FloatTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 床へ寝かせて読む環境文字。TextDisplayの永続化形式を使い、
 * 配置IDだけを照合用に追加する。
 */
public class FloorInscriptionEntity extends Display.TextDisplay {
    private static final String PLACEMENT_ID_TAG = "understory_placement_id";
    private static final int LINE_WIDTH = 110;
    private static final float TEXT_SCALE = 0.52F;
    private String placementId = "";

    public FloorInscriptionEntity(EntityType<?> entityType, Level level) {
        super(entityType, level);
    }

    public String placementId() {
        return placementId;
    }

    /** TextDisplayの公開setterがないため、初回構成だけはvanilla保存形式と同じNBT経路で読み込む。 */
    public void configure(ServerLevel level, String placementId, String text, boolean faded, BlockPos floorPos) {
        CompoundTag tag = new CompoundTag();
        tag.put("Pos", doubleList(
                floorPos.getX() + 0.5D,
                floorTextY(level, floorPos),
                floorPos.getZ() + 0.5D));
        tag.put("Motion", doubleList(0.0D, 0.0D, 0.0D));
        tag.put("Rotation", floatList(180.0F, -90.0F));
        tag.putBoolean("NoGravity", true);
        tag.putBoolean("Silent", true);
        tag.putBoolean("Invulnerable", true);
        tag.putString(PLACEMENT_ID_TAG, placementId);
        Component component = ContentPlacementService.environmentTextComponent(text, faded);
        tag.putString(TAG_TEXT, Component.Serializer.toJson(component, registryAccess()));
        tag.putInt("line_width", LINE_WIDTH);
        tag.putInt("background", 0);
        tag.putByte("text_opacity", (byte) -1);
        tag.putFloat("width", 1.8F);
        tag.putFloat("height", 0.45F);
        Transformation transformation = new Transformation(
                new Vector3f(),
                new Quaternionf(),
                new Vector3f(TEXT_SCALE, TEXT_SCALE, TEXT_SCALE),
                new Quaternionf());
        Transformation.EXTENDED_CODEC.encodeStart(NbtOps.INSTANCE, transformation)
                .result()
                .ifPresent(encoded -> tag.put(TAG_TRANSFORMATION, encoded));
        load(tag);
    }

    /** 構造物より先へ実体化された場合でも、床が後からできた時点で同じ床面高さへ吸着し直す。 */
    public void snapToFloor(ServerLevel level, BlockPos floorPos) {
        setPos(floorPos.getX() + 0.5D, floorTextY(level, floorPos), floorPos.getZ() + 0.5D);
    }

    private static double floorTextY(ServerLevel level, BlockPos floorPos) {
        return floorPos.getY() + surfaceHeight(level, floorPos) + 0.035D;
    }

    private static double surfaceHeight(ServerLevel level, BlockPos floorPos) {
        var shape = level.getBlockState(floorPos).getCollisionShape(level, floorPos);
        if (shape.isEmpty()) {
            return 1.0D;
        }
        double height = shape.max(Direction.Axis.Y);
        return Double.isFinite(height) && height > 0.0D ? height : 1.0D;
    }

    private static ListTag doubleList(double x, double y, double z) {
        ListTag list = new ListTag();
        list.add(DoubleTag.valueOf(x));
        list.add(DoubleTag.valueOf(y));
        list.add(DoubleTag.valueOf(z));
        return list;
    }

    private static ListTag floatList(float yRot, float xRot) {
        ListTag list = new ListTag();
        list.add(FloatTag.valueOf(yRot));
        list.add(FloatTag.valueOf(xRot));
        return list;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        placementId = tag.getString(PLACEMENT_ID_TAG);
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (!placementId.isEmpty()) {
            tag.putString(PLACEMENT_ID_TAG, placementId);
        }
    }
}
