package com.understory.chapter;

import com.understory.encounter.UnreadShipEncounterData;
import com.understory.encounter.UnreadShipEncounterService;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** C2-05：第2章 boss gameplay adapter。chapter02がplannedの間は結末lifecycleへ載らない。 */
public class UnreadShipChapterAdapter implements GameplayAdapter {
    public static final String ID = "unread_ship_chapter02";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean bossCompleted(MinecraftServer server) {
        return UnreadShipEncounterService.data(server).state() == UnreadShipEncounterData.EncounterState.COMPLETED;
    }

    @Override
    public Set<UUID> participants(MinecraftServer server) {
        return UnreadShipEncounterService.data(server).participants();
    }

    @Override
    public boolean isParticipant(MinecraftServer server, UUID playerId) {
        return UnreadShipEncounterService.data(server).isParticipant(playerId);
    }

    @Override
    public Optional<BlockPos> arenaCenter(MinecraftServer server) {
        ReefLayoutDefinition layout = UnderstoryContentManager.reefLayout(ResourceLocation.tryParse("understory:unread_harbor"));
        LayoutAnchor anchor = layout == null ? null : layout.anchor("ship_deck_core");
        if (anchor == null) {
            return Optional.empty();
        }
        return Optional.of(new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z()));
    }
}
