package com.understory.village;

import com.understory.discard.DiscardSiteService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;

/**
 * TX-VIL-SER10：投棄・着弾へ近傍住人が返す短い反応定型。
 * 対話ローテーションへ混ぜず、村で起きた出来事への環境反応として発火する。
 * 正典本文は改変せず引用する——語りlint（check_canon_traceability.py）が行単位で突合する。
 */
public final class VillagerReactionService {
    private static final int REACTION_HORIZONTAL_RADIUS = 12;
    private static final int REACTION_VERTICAL_RADIUS = 6;
    private static final int RECIPIENT_RADIUS = 16;
    private static final int BATCH_MIN_COUNT = 8;
    private static final long SUPPRESS_TICKS = 60;

    private static final Map<MinecraftServer, Map<CooldownKey, Long>> LAST_FIRED = new WeakHashMap<>();

    private VillagerReactionService() {
    }

    /** 正典の住人反応5定型。 */
    public enum ReactionKind {
        GARBAGE_PILE("物持ちだねぇ"),
        TREASURE("こんな物まで…"),
        SCARY("こ、これは…"),
        OVERSIZED("デカいのが届いたぞ"),
        BATCH("山が届いたぞ");

        private final String line;

        ReactionKind(String line) {
            this.line = line;
        }

        public String line() {
            return line;
        }
    }

    public record Reaction(
            ReactionKind kind,
            String speakerRole,
            String speakerName,
            String line,
            BlockPos sourcePos,
            BlockPos villagerPos,
            int recipientCount) {
    }

    private record CooldownKey(String speakerRole, ReactionKind kind) {
    }

    /** 投入分類から反応種別を決める。大きさ・怖さ・由来を量より優先する。 */
    public static ReactionKind classifyReaction(
            DiscardSiteService.DiscardObjectKind kind,
            String chapterAffinity,
            int count) {
        if (kind == DiscardSiteService.DiscardObjectKind.OVERSIZED
                || kind == DiscardSiteService.DiscardObjectKind.L2_BIN) {
            return ReactionKind.OVERSIZED;
        }
        if (kind == DiscardSiteService.DiscardObjectKind.ORIGIN_OBJECT
                && "chapter04_unchosen_mine".equals(chapterAffinity)) {
            return ReactionKind.SCARY;
        }
        if (kind == DiscardSiteService.DiscardObjectKind.ORIGIN_OBJECT) {
            return ReactionKind.TREASURE;
        }
        if (count >= BATCH_MIN_COUNT) {
            return ReactionKind.BATCH;
        }
        return ReactionKind.GARBAGE_PILE;
    }

    /**
     * 村内に置かれた箱への投入なら、近くの住人へ反応させる。
     * 共同箱への村宛配達も、将来の実装から同じ fire を使ってこの機構へ接続する。
     */
    public static Optional<Reaction> onPlayerDiscard(
            ServerLevel deviceLevel,
            BlockPos devicePos,
            DiscardSiteService.DiscardObjectKind kind,
            String chapterAffinity,
            int count) {
        if (!deviceLevel.dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)
                || !VillageDailyLifeService.villageBox().contains(Vec3.atCenterOf(devicePos))) {
            return Optional.empty();
        }
        return fire(deviceLevel, devicePos, classifyReaction(kind, chapterAffinity, count));
    }

    /** 発火位置の近傍にいる、定型反応を話せる村役割NPCから1人を選んで反応する。 */
    public static Optional<Reaction> fire(ServerLevel level, BlockPos sourcePos, ReactionKind kind) {
        Vec3 center = Vec3.atCenterOf(sourcePos);
        AABB searchBox = new AABB(sourcePos).inflate(REACTION_HORIZONTAL_RADIUS, REACTION_VERTICAL_RADIUS, REACTION_HORIZONTAL_RADIUS);
        List<Villager> villagers = level.getEntitiesOfClass(Villager.class, searchBox, villager -> {
            String role = VillageNpcService.roleOf(villager);
            return !role.isEmpty() && VillagerDialogueService.speaksEventReactions(role);
        });
        villagers.sort(Comparator
                .comparingDouble((Villager villager) -> villager.distanceToSqr(center))
                .thenComparing(villager -> villager.getUUID().toString()));
        if (villagers.isEmpty()) {
            return Optional.empty();
        }

        Villager speaker = villagers.get(0);
        String role = VillageNpcService.roleOf(speaker);
        long now = level.getGameTime();
        CooldownKey key = new CooldownKey(role, kind);
        Map<CooldownKey, Long> serverCooldowns = LAST_FIRED.computeIfAbsent(level.getServer(), unused -> new HashMap<>());
        Long last = serverCooldowns.get(key);
        if (last != null && now - last < SUPPRESS_TICKS) {
            return Optional.empty();
        }
        serverCooldowns.put(key, now);

        String speakerName = VillagerDialogueService.speakerName(role).orElseThrow();
        String line = kind.line();
        int recipients = 0;
        for (ServerPlayer online : level.players()) {
            if (online.distanceToSqr(center) <= RECIPIENT_RADIUS * RECIPIENT_RADIUS) {
                online.sendSystemMessage(Component.literal(speakerName + "「" + line + "」"));
                recipients++;
            }
        }
        Reaction reaction = new Reaction(kind, role, speakerName, line, sourcePos.immutable(), speaker.blockPosition().immutable(), recipients);
        NeoForge.EVENT_BUS.post(new VillagerReactionEvent(reaction));
        return Optional.of(reaction);
    }

    /** サーバー停止・再検証でランタイム抑制だけを畳む。 */
    public static void clearRuntimeState() {
        LAST_FIRED.clear();
    }
}
