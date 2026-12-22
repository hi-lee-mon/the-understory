package com.understory.nomi;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerNomiState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ReefLayoutDefinitions;
import com.understory.content.UnderstoryContentManager;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryItems;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;



/** 救出後の会話交渉（月見翁・灯台守）。NomiServiceからの責務分割（Issue #614）。 */
final class NomiRescueService {
    private NomiRescueService() {
    }


    // 救出後会話の逐次発火だけに使う秒間隔の時計。永続化しない——段階はsaidキーが正本。
    static final Map<UUID, Long> RESCUE_LINE_TIMES = new ConcurrentHashMap<>();
    static final Map<UUID, Long> HARBOR_RESCUE_LINE_TIMES = new ConcurrentHashMap<>();


    static boolean evaluateHarborKeeperRescueExchange(ServerPlayer player, PlayerNomiState.Editor state, long gameTime) {
        if (state.said("c2_nomi01_rescue")) {
            return false;
        }
        if (com.understory.encounter.UnreadShipEncounterService.data(player.getServer()).state()
                != com.understory.encounter.UnreadShipEncounterData.EncounterState.COMPLETED) {
            return false;
        }
        if (com.understory.village.LighthouseKeeperService.findKeeperNear(player, 10.0).isEmpty()) {
            return false;
        }
        Long lastAt = HARBOR_RESCUE_LINE_TIMES.get(player.getUUID());
        if (!state.said("c2_ser01_keeper")) {
            NomiService.say(player, state, "c2_ser01_keeper", "灯台守「届けるのが役目です。……届けていた、はずです」");
            HARBOR_RESCUE_LINE_TIMES.put(player.getUUID(), gameTime);
            return true;
        }
        if (!state.said("c2_ser01_nomi")) {
            if (lastAt == null) {
                HARBOR_RESCUE_LINE_TIMES.put(player.getUUID(), gameTime);
                return true;
            }
            if (gameTime - lastAt >= 60) {
                NomiService.say(player, state, "c2_ser01_nomi", "ノミ「届いたよ。ちゃんと」");
                HARBOR_RESCUE_LINE_TIMES.put(player.getUUID(), gameTime);
            }
            return true;
        }
        if (lastAt == null) {
            HARBOR_RESCUE_LINE_TIMES.put(player.getUUID(), gameTime);
            return true;
        }
        if (gameTime - lastAt >= 80) {
            NomiService.say(player, state, "c2_nomi01_rescue", "ノミ「……届けるだけの人、だったんだね。あんたが読んだから、届いた」");
            // 開放セレモニーは別serviceで評価される。開放後に3段目を読んだ時だけ、
            // chapter側が1回だけ評価を送れるsettle印を残す。結末前に船尾で読み終えた人へ
            // 残すと、村へ着いた初回評価が意味なく1回遅れる。
            if (com.understory.village.LighthouseKeeperService.officeOpened(player.server)
                    && !com.understory.village.LighthouseKeeperService.openingCeremonyDone(player.server)) {
                state.setSaid("c2_rescue_exchange_settle", true);
            }
            HARBOR_RESCUE_LINE_TIMES.remove(player.getUUID());
        }
        return true;
    }

    static boolean evaluateElderRescueExchange(ServerPlayer player, PlayerNomiState.Editor state, long gameTime) {
        if (state.said("nomi01_rescue")) {
            return false;
        }
        if (com.understory.encounter.MoonWolfService.data(player.getServer()).state()
                != com.understory.encounter.MoonWolfData.CombatState.COMPLETED) {
            return false;
        }
        if (findElderNear(player) == null) {
            return false;
        }
        Long lastAt = RESCUE_LINE_TIMES.get(player.getUUID());
        if (!state.said("ser01_elder")) {
            NomiService.say(player, state, "ser01_elder", "月見翁「……ああ。摘みに来る人じゃなかった。だが、来てくれた。」");
            RESCUE_LINE_TIMES.put(player.getUUID(), gameTime);
            return true;
        }
        if (!state.said("ser01_nomi")) {
            if (lastAt == null) {
                RESCUE_LINE_TIMES.put(player.getUUID(), gameTime);
                return true;
            }
            if (gameTime - lastAt >= 60) {
                NomiService.say(player, state, "ser01_nomi", "ノミ「待っていたのは、あんた一人じゃないよ。みんなだよ」");
                RESCUE_LINE_TIMES.put(player.getUUID(), gameTime);
            }
            return true;
        }
        if (lastAt == null) {
            RESCUE_LINE_TIMES.put(player.getUUID(), gameTime);
            return true;
        }
        if (gameTime - lastAt >= 80) {
            NomiService.say(player, state, "nomi01_rescue", "ノミ「摘みに来る人、じゃなかったね。……でも、会えてよかったと思うよ」");
            RESCUE_LINE_TIMES.remove(player.getUUID());
        }
        return true;
    }

    static net.minecraft.world.entity.npc.Villager findElderNear(ServerPlayer player) {
        for (net.minecraft.world.entity.npc.Villager villager : player.serverLevel().getEntitiesOfClass(
                net.minecraft.world.entity.npc.Villager.class, player.getBoundingBox().inflate(8.0))) {
            if ("moon_viewing_elder".equals(com.understory.village.VillageNpcService.roleOf(villager))) {
                return villager;
            }
        }
        return null;
    }

}
