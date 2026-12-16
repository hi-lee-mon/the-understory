package com.understory.client;

import com.understory.item.OriginData;
import com.understory.item.OriginLabel;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import java.util.UUID;

/**
 * H-04 スパイク：由来札「◯◯の物」のツールチップ個別化——docs/18 §5.4 の4分岐。
 * 実体は共有・表示のみ個別化（ADR-0003/0004）：サーバー上のアイテム実体は1つで、
 * このハンドラがクライアント側で見る人によって表示を分岐させる。
 *
 * 分岐（docs/18 §5.4・57 H-04 カード）：
 *   自分の物→「あんたの物」（第二人称の語り口——18-U4-Q4 確定）
 *   他人の物→「◯◯の物」（持ち主名——マルチ視点差分の配信要件）
 *   由来不明→「誰かの物」かすれ（スパイクでは灰色斜体で仮表現——かすれ字フォントは H-22/57-U2-Q9）
 *   接尾　　→「——◯◯で捨てられた」（捨てた場所がある場合）
 * 主のない非由来物（コンポーネントなし）には由来札を出さない。
 */
public final class OriginTooltipHandler {

    private OriginTooltipHandler() {
    }

    public static void onItemTooltip(ItemTooltipEvent event) {
        int insertAt = Math.min(1, event.getToolTip().size());
        if (com.understory.transfer.CarrySchema.isMoldContaminated(event.getItemStack())) {
            event.getToolTip().add(insertAt, Component.literal("没腐が滲んでいる").withStyle(UnderstoryUiTokens.TOOLTIP_MOLDER));
        }

        OriginData origin = event.getItemStack().get(UnderstoryDataComponents.ORIGIN.get());
        if (origin == null) {
            return; // 非由来物——由来札は出ない
        }

        UUID viewer = event.getEntity() != null ? event.getEntity().getUUID() : null;
        boolean own = origin.ownerUuid().isPresent() && origin.ownerUuid().orElseThrow().equals(viewer);
        if (viewer != null) {
            MeasurementClientState.noteInspectLore(event.getItemStack(), own);
        }
        String main = OriginLabel.mainText(origin, viewer, event.getItemStack().is(UnderstoryItems.INVITATION_CARD.get()));
        ChatFormatting[] style = origin.ownerUuid().isPresent()
                ? own ? UnderstoryUiTokens.TOOLTIP_ORIGIN_OWN : UnderstoryUiTokens.TOOLTIP_ORIGIN_OTHER
                : UnderstoryUiTokens.TOOLTIP_FADED; // かすれ仮表現
        String text = OriginLabel.withDiscardLocation(main, origin);

        // アイテム名直下（index 1）に由来行を挿入——docs/18 §5.4「ツールチップ内に由来行1行（アイテム名直下）」
        event.getToolTip().add(insertAt, Component.literal(text).withStyle(style));

        String deliveryState = event.getItemStack().get(UnderstoryDataComponents.ORIGIN_DELIVERY_STATE.get());
        if ("held_for_return".equals(deliveryState) && origin.ownerUuid().isPresent()) {
            event.getToolTip().add(insertAt + 1, Component.literal(OriginLabel.returnText(origin, viewer)).withStyle(UnderstoryUiTokens.TOOLTIP_RETURN));
        }

        // フレーバーは末尾——docs/18 §5行順仕様「フレーバー末尾（FromSoft式：説明→物語の順序）」。
        // 物の残り香は語り手不在の客観視点（docs/26）なので、かすれ表現で静かに滲ませる。
        if (!origin.flavor().isEmpty()) {
            event.getToolTip().add(Component.literal(origin.flavor()).withStyle(UnderstoryUiTokens.TOOLTIP_FADED));
        }
    }
}
