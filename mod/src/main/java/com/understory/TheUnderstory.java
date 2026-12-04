package com.understory;

import com.mojang.logging.LogUtils;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.data.UnderstoryDataGenerators;
import com.understory.item.UnderstoryDataComponents;
import com.understory.verify.DataLayerVerification;
import com.understory.verify.TransferVerification;
import com.understory.verify.DimensionVerification;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

@Mod(TheUnderstory.MODID)
public class TheUnderstory {
    public static final String MODID = "understory";
    public static final Logger LOGGER = LogUtils.getLogger();

    public TheUnderstory(IEventBus modEventBus, ModContainer modContainer) {
        UnderstoryDataComponents.COMPONENTS.register(modEventBus);
        UnderstoryAttachments.ATTACHMENTS.register(modEventBus);
        modEventBus.addListener(UnderstoryDataGenerators::gatherData);
        // H-01 検証フック（次元登録・チャンク生成の実機確認）は NeoForge バス側
        NeoForge.EVENT_BUS.addListener(DimensionVerification::onServerStarted);
        // H-15/H-04 検証フック（データ層の機構成立確認）
        NeoForge.EVENT_BUS.addListener(DataLayerVerification::onServerStarted);
        // H-03 検証フック（転移骨格の機構成立確認）
        NeoForge.EVENT_BUS.addListener(TransferVerification::onServerStarted);
    }
}
