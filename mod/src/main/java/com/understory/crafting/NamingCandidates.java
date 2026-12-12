package com.understory.crafting;

import com.understory.item.UnderstoryItems;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** S2-03：名付けの台の系統別候補。正本は docs/52 §10.3。 */
public final class NamingCandidates {
    public static final String SELF_WRITE = "自分で書く";

    private static final List<String> MECHANISM = List.of("まわらぬ", "かみあわず", "はぐるまのみ", "のこりば");
    private static final List<String> LETTER = List.of("あてなし", "よまれぬ", "とどきがけ", "ぬれたあて");
    private static final List<String> MOON_CRYSTAL = List.of("みちかけ", "かけつき", "まんまえ", "つきのこ");
    private static final List<String> GATHERING = List.of("よどみのこ", "つゆぬし", "もえのこり", "まちぼけ");
    private static final List<String> OTHER = List.of("ななし", "ひろいもの", "あらため", "すてられ");

    private NamingCandidates() {
    }

    public static List<String> forMaterial(ItemStack stack) {
        if (stack.is(UnderstoryItems.PAPER_PIECE.get())) {
            return LETTER;
        }
        if (stack.is(UnderstoryItems.MOON_CRYSTAL_SHARD.get()) || stack.is(UnderstoryItems.MOON_FRAGMENT.get())) {
            return MOON_CRYSTAL;
        }
        if (stack.is(UnderstoryItems.MOON_DEW.get())) {
            return GATHERING;
        }
        if (stack.is(UnderstoryItems.MOLDER_PLANK.get())
                || stack.is(UnderstoryItems.MOLDER_IRON.get())
                || stack.is(UnderstoryItems.MOLDER_GEAR.get())) {
            return MECHANISM;
        }
        return OTHER;
    }
}
