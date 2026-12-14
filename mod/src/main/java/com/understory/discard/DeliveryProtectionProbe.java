package com.understory.discard;

import net.minecraft.server.MinecraftServer;

/**
 * HG-0106d：進行上まだ必要な配達memoryをcanonical degradationの候補から外す小さい接口。
 * 配達サービスが個別遭遇実装へ直接依存しないよう、遭遇・序章側が登録する。
 * recordは状態判定用のmetadata projectionで、itemTagは空。実物品の内容へ依存する判定を作らないこと。
 */
@FunctionalInterface
public interface DeliveryProtectionProbe {
    boolean isProtected(MinecraftServer server, OriginDeliveryData.DeliveryRecord record);
}
