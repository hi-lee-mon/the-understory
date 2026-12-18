package com.understory.letter;

import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import net.minecraft.world.item.ItemStack;

/** C2-04：開封・mob dropで作る第2章素材。ORIGINを付けないと再投棄時にガラクタ化するため、生成を1箇所へ寄せる。 */
public final class Chapter2LetterItems {
    private Chapter2LetterItems() {
    }

    public static ItemStack deliveredLetter() {
        return withOrigin(new ItemStack(UnderstoryItems.DELIVERED_LETTER.get()),
                "読まれた跡がある。折り目の深さが、何度も開かれたことを伝えている。");
    }

    public static ItemStack paperPiece() {
        return withOrigin(new ItemStack(UnderstoryItems.PAPER_PIECE.get()),
                "読まれなかった文字の破片。何が書かれていたかは、もう分からない。");
    }

    public static ItemStack unansweredLetter() {
        return withOrigin(new ItemStack(UnderstoryItems.UNANSWERED_LETTER.get()),
                "宛先を探して書かれた手紙。届かなかった——だが、書かれた。");
    }

    private static ItemStack withOrigin(ItemStack stack, String flavor) {
        stack.set(UnderstoryDataComponents.ORIGIN.get(), OriginData.unknown("読まれなかった港", "origin_object", flavor));
        return stack;
    }
}
