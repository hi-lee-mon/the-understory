package com.understory.chapter.effect.handlers;

import com.understory.chapter.effect.EndingEffectHandler;
import com.understory.chapter.effect.EndingEffectWorld;
import com.understory.content.ContentDefinitions.StructureTemplateDefinition;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.item.UnderstoryItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.List;
import java.util.Optional;

/**
 * C2-06：第2章の選択別世界差分。
 * 「読み・届ける」は帆を残して灯りと光の痕を足し、「海に還す」はship template由来の白い帆/手紙層だけを畳む。
 * template座標と現ブロックが一致する場所だけを触り、完了後はreconcileしない既存契約でプレイヤー改変を保護する。
 */
public class UnreadHarborWorldDifferenceEffectHandler implements EndingEffectHandler {
    public static final String TYPE = "unread_harbor_world_difference";
    private static final ResourceLocation UNREAD_HARBOR = ResourceLocation.fromNamespaceAndPath("understory", "unread_harbor");
    private static final List<String> SHIP_STRUCTURE_KINDS = List.of(
            "harbor_ship_mast", "harbor_ship_mid", "harbor_ship_bow", "harbor_ship_stern");
    private static final List<String> SHIP_ANCHORS = List.of(
            "harbor_ship_mast_base", "harbor_ship_mid_center", "harbor_ship_bow_center", "harbor_ship_stern_center");

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public boolean reconcile(Context context) {
        String variant = context.configString("variant", "");
        if ("read_and_deliver".equals(variant)) {
            return reconcileReadAndDeliver(context);
        }
        if ("return_to_sea".equals(variant)) {
            return reconcileReturnToSea(context);
        }
        return false;
    }

    private static boolean reconcileReadAndDeliver(Context context) {
        ServerLevel level = context.level();
        String effectId = context.effect().id();
        if (!context.record().effectFlag(effectId, "lights_placed")) {
            boolean anchorsResolved = placeLight(context, "ship_deck_core", 0, 3, 0)
                    & placeLight(context, "ship_cargo_room", 0, 3, 0)
                    & placeLight(context, "lighthouse_base", 0, 4, 0);
            if (!anchorsResolved) {
                // layout破損を「灯りなしの完了」へ隠さない。プレイヤー改変で置けない場合は、
                // placeIfReplaceable側で既存物を壊さずに見送る。
                return false;
            }
            EndingEffectWorld.anchor(UNREAD_HARBOR, "ship_deck_core").ifPresent(core -> {
                ItemStack delivered = new ItemStack(UnderstoryItems.DELIVERED_LETTER.get());
                EndingEffectWorld.spawnDisplayItem(level, "decor:chapter02_delivered_light_trace", core.above(1), delivered);
            });
            context.record().setEffectFlag(effectId, "lights_placed", true);
        }
        return true;
    }

    private static boolean placeLight(Context context, String anchorName, int dx, int dy, int dz) {
        Optional<BlockPos> anchor = EndingEffectWorld.anchor(UNREAD_HARBOR, anchorName);
        if (anchor.isEmpty()) {
            return false;
        }
        BlockPos pos = anchor.orElseThrow().offset(dx, dy, dz);
        context.level().getChunk(pos.getX() >> 4, pos.getZ() >> 4);
        EndingEffectWorld.placeIfReplaceable(context.level(), pos, Blocks.END_ROD.defaultBlockState());
        return true;
    }

    private static boolean reconcileReturnToSea(Context context) {
        ServerLevel level = context.level();
        String effectId = context.effect().id();
        if (!context.record().effectFlag(effectId, "letters_returned")) {
            int templateWhiteWool = 0;
            int removed = 0;
            for (int i = 0; i < SHIP_STRUCTURE_KINDS.size(); i++) {
                for (StructureTemplate.StructureBlockInfo info : templateBlocks(level, SHIP_STRUCTURE_KINDS.get(i), SHIP_ANCHORS.get(i), Blocks.WHITE_WOOL)) {
                    templateWhiteWool++;
                    level.getChunk(info.pos().getX() >> 4, info.pos().getZ() >> 4);
                    if (level.getBlockState(info.pos()).is(Blocks.WHITE_WOOL)) {
                        level.setBlock(info.pos(), Blocks.AIR.defaultBlockState(), 3);
                        removed++;
                    }
                }
            }
            if (templateWhiteWool == 0) {
                // 正典上の帆/手紙層がtemplateから解決できない場合は、無変化のまま完了へ進めない。
                return false;
            }
            context.record().setEffectInt(effectId, "template_white_wool", templateWhiteWool);
            context.record().setEffectInt(effectId, "returned_white_wool", removed);
            placeTideGleam(context, "ship_boarding_point", 1, 1, 1);
            placeTideGleam(context, "ship_stern_tip", -1, 1, 1);
            context.record().setEffectFlag(effectId, "letters_returned", true);
        }
        return true;
    }

    private static void placeTideGleam(Context context, String anchorName, int dx, int dy, int dz) {
        Optional<BlockPos> anchor = EndingEffectWorld.anchor(UNREAD_HARBOR, anchorName);
        if (anchor.isEmpty()) {
            return;
        }
        BlockPos pos = anchor.orElseThrow().offset(dx, dy, dz);
        context.level().getChunk(pos.getX() >> 4, pos.getZ() >> 4);
        EndingEffectWorld.placeIfReplaceable(context.level(), pos, Blocks.SEA_LANTERN.defaultBlockState());
    }

    /** template内の対象ブロックを、builderと同じcenter anchor原点計算でworld座標へ写す。 */
    private static List<StructureTemplate.StructureBlockInfo> templateBlocks(
            ServerLevel level, String kind, String anchorName, net.minecraft.world.level.block.Block block) {
        StructureTemplateDefinition definition = UnderstoryContentManager.structureTemplateForKind(kind);
        ReefLayoutDefinition layout = UnderstoryContentManager.reefLayout(UNREAD_HARBOR);
        LayoutAnchor anchor = layout == null ? null : layout.anchor(anchorName);
        if (definition == null || anchor == null) {
            return List.of();
        }
        StructureTemplate template = level.getServer().getStructureManager()
                .getOrCreate(ResourceLocation.parse(definition.template()));
        Vec3i size = template.getSize();
        BlockPos origin = new BlockPos(
                anchor.position().x() - size.getX() / 2,
                anchor.position().y(),
                anchor.position().z() - size.getZ() / 2);
        return List.copyOf(template.filterBlocks(origin, new StructurePlaceSettings(), block));
    }
}
