package com.understory.client;

import com.understory.TheUnderstory;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;

/** クライアント側初期化——由来札ツールチップ等の表示個別化はクライアントでのみ動かす */
@Mod(value = TheUnderstory.MODID, dist = Dist.CLIENT)
public class UnderstoryClient {
    public UnderstoryClient() {
        NeoForge.EVENT_BUS.addListener(OriginTooltipHandler::onItemTooltip);
    }
}
