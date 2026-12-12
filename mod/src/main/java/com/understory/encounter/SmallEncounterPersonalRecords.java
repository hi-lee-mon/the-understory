package com.understory.encounter;

import com.understory.attachment.UnderstoryAttachments;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/** 小遭遇の個人層記録を窪地ごとへ残す薄い索引。rootは後方互換の最新表示、sitesが正本索引。 */
public final class SmallEncounterPersonalRecords {
    private SmallEncounterPersonalRecords() {
    }

    /** 個人記録を書き換える前のrootを、未索引なら従来site側へ避難する。旧セーブの序章未完を小島記録で消さない。 */
    public static CompoundTag beginWrite(ServerPlayer player) {
        CompoundTag root = player.getData(UnderstoryAttachments.PLAYER_SMALL_ENCOUNTER.get());
        if (!root.contains("result")) {
            return root;
        }
        String existingSite = root.getString("site");
        if (existingSite.isEmpty()) {
            existingSite = "stagnant_hollow";
        }
        CompoundTag sites = root.getCompound("sites");
        if (!sites.contains(existingSite)) {
            putSiteRecord(player, existingSite, root);
        }
        return root;
    }

    /** 既存rootへ最新状態を書いた後、その写しを窪地別索引へ保存する。再帰肥大を避けて索引自身は抜く。 */
    public static void putSiteRecord(ServerPlayer player, String site, CompoundTag state) {
        if (site == null || site.isEmpty()) {
            return;
        }
        CompoundTag record = state.copy();
        record.remove("sites");
        record.remove("last_small_compass_game_time");
        CompoundTag sites = state.getCompound("sites");
        sites.put(site, record);
        state.put("sites", sites);
    }

    /** 旧セーブはrootだけを持つ。rootのsiteが空なら序章遭遇として読む。 */
    public static CompoundTag recordFor(ServerPlayer player, String site) {
        CompoundTag root = player.getData(UnderstoryAttachments.PLAYER_SMALL_ENCOUNTER.get());
        CompoundTag sites = root.getCompound("sites");
        if (sites.contains(site)) {
            return sites.getCompound(site);
        }
        String rootSite = root.getString("site");
        if (site.equals(rootSite) || (rootSite.isEmpty() && "stagnant_hollow".equals(site))) {
            return root;
        }
        return new CompoundTag();
    }
}
