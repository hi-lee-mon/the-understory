package com.understory.item;

import java.util.UUID;

/** 由来札の文言を組み立てる共通部品。表示はクライアント側、判定はサーバー検証でも使う。 */
public final class OriginLabel {
    private OriginLabel() {
    }

    public static String mainText(OriginData origin, UUID viewer, boolean invitationCard) {
        if (origin.ownerUuid().isPresent()) {
            if (origin.ownerUuid().orElseThrow().equals(viewer)) {
                return invitationCard ? "あんた宛だ" : "あんたの物";
            }
            return origin.ownerName() + "の物";
        }
        return "誰かの物";
    }

    public static String withDiscardLocation(String mainText, OriginData origin) {
        return origin.discardedLocation().isEmpty()
                ? mainText
                : mainText + " ——" + origin.discardedLocation() + "で捨てられた";
    }

    public static String returnText(OriginData origin, UUID viewer) {
        if (origin.ownerUuid().isEmpty()) {
            return "";
        }
        return origin.ownerUuid().orElseThrow().equals(viewer)
                ? "あんたへ返る物"
                : origin.ownerName() + "へ返す物";
    }
}
