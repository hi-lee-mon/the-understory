package com.understory.encounter;

import com.understory.attachment.PlayerSmallEncounterState;
import com.understory.attachment.UnderstoryAttachments;
import net.minecraft.server.level.ServerPlayer;

/** 小遭遇の個人層記録を窪地ごとへ残す薄い索引。rootは後方互換の最新表示、sitesが正本索引。 */
public final class SmallEncounterPersonalRecords {
    private SmallEncounterPersonalRecords() {
    }

    public static void writeCompleted(ServerPlayer player, String site, String result,
                                      boolean fallbackCore, boolean fixedCore, String coreDeliveryId, long gameTime) {
        writeRecord(player, new PlayerSmallEncounterState.EncounterRecord(
                site, result, "end", false, fallbackCore, fixedCore, coreDeliveryId,
                gameTime, 0L, 0L, com.understory.save.UnknownTagFields.empty()));
    }

    public static void writeUnfinished(ServerPlayer player, String site, String cause,
                                       boolean fallbackCore, boolean fixedCore, String coreDeliveryId, long gameTime) {
        writeRecord(player, new PlayerSmallEncounterState.EncounterRecord(
                site, "unfinished", "left".equals(cause) ? "leave" : "undecided", true,
                fallbackCore, fixedCore, coreDeliveryId, 0L, gameTime, 0L,
                com.understory.save.UnknownTagFields.empty()));
    }

    public static void markCompassEmitted(ServerPlayer player, String site, long gameTime) {
        PlayerSmallEncounterState state = player.getData(UnderstoryAttachments.PLAYER_SMALL_ENCOUNTER.get());
        player.setData(UnderstoryAttachments.PLAYER_SMALL_ENCOUNTER.get(), state.withCompassEmitted(site, gameTime));
    }

    public static PlayerSmallEncounterState.EncounterRecord recordFor(ServerPlayer player, String site) {
        return player.getData(UnderstoryAttachments.PLAYER_SMALL_ENCOUNTER.get()).recordFor(site);
    }

    private static void writeRecord(ServerPlayer player, PlayerSmallEncounterState.EncounterRecord record) {
        PlayerSmallEncounterState state = player.getData(UnderstoryAttachments.PLAYER_SMALL_ENCOUNTER.get());
        player.setData(UnderstoryAttachments.PLAYER_SMALL_ENCOUNTER.get(), state.withSiteRecord(record));
    }
}
