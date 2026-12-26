package com.understory.encounter;

import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.chapter.ChapterGateService;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.LayoutRegion;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.encounter.UnreadShipEncounterData.EncounterState;
import com.understory.encounter.UnreadShipEncounterData.P3LetterState;
import com.understory.item.UnderstoryItems;
import com.understory.letter.Chapter2LetterItems;
import com.understory.letter.SealedLetterEntity;
import com.understory.letter.UnreadCharacterEntity;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.network.OpenBookPayload;
import com.understory.sound.UnderstorySoundEvents;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** C2-05 boss encounterの視覚呈示——船体装甲の手紙visualとbossbar。 */
final class UnreadShipEncounterPresentation {

    static final Map<MinecraftServer, ServerBossEvent> ARMOR_BARS = new java.util.HashMap<>();

    static void reconcileArmorVisuals(ServerLevel level, UnreadShipEncounterData data) {
        // 通常は40tick間隔だが、開始/phase遷移/再起動再構成直後は見た目の空白を作らず即時へ合わせる。
        if (level.getGameTime() % 40L != 0L && data.stateTicks() >= 40) {
            return;
        }
        int desired = 0;
        if (data.state() == EncounterState.ENGAGED || data.state() == EncounterState.P1 || data.state() == EncounterState.P2) {
            int total = data.p1RequirementCache() + data.p2RequirementCache();
            int progress = UnreadShipEncounterService.effectiveArmorProgress(data);
            double remaining = Math.max(0.0D, 1.0D - progress / (double) Math.max(1, total));
            desired = (int) Math.ceil(UnreadShipEncounterService.ARMOR_VISUAL_COUNT * remaining);
        }
        List<ShipArmorLetterEntity> existing = level.getEntitiesOfClass(ShipArmorLetterEntity.class, UnreadShipEncounterService.arenaBox());
        while (existing.size() > desired) {
            ShipArmorLetterEntity removed = existing.removeLast();
            UnreadShipCargoService.spawnLight(level, removed.position());
            removed.discard();
        }
        if (existing.size() >= desired) {
            return;
        }
        Optional<BlockPos> corePos = UnreadShipEncounterService.anchorPos("ship_deck_core");
        List<BlockPos> hullAnchors = UnreadShipAssaultService.waveLandingAnchors();
        if (corePos.isEmpty() || hullAnchors.size() < 2 || !level.isLoaded(corePos.get())) {
            return;
        }
        BlockPos core = corePos.get();
        BlockPos bow = hullAnchors.get(0);
        BlockPos stern = hullAnchors.get(hullAnchors.size() - 1);
        double hullDx = stern.getX() - bow.getX();
        double hullDz = stern.getZ() - bow.getZ();
        double hullLength = Math.max(1.0D, Math.hypot(hullDx, hullDz));
        double sideX = -hullDz / hullLength;
        double sideZ = hullDx / hullLength;
        Random random = new Random(991L + data.armorVisualGeneration());
        while (existing.size() < desired) {
            int index = existing.size();
            double along = 0.16D + 0.68D * (index / (double) Math.max(1, UnreadShipEncounterService.ARMOR_VISUAL_COUNT - 1));
            double sideSign = index % 2 == 0 ? 1.0D : -1.0D;
            Vec3 position = hullArmorSurfacePosition(level, bow, core, hullDx, hullDz, sideX, sideZ,
                    along, sideSign, index, random);
            float hullYaw = (float) Math.toDegrees(Math.atan2(-hullDx, hullDz));
            ShipArmorLetterEntity visual = new ShipArmorLetterEntity(
                    com.understory.foreign.UnderstoryEntities.SHIP_ARMOR_LETTER.get(), level);
            visual.moveTo(position.x, position.y, position.z,
                    hullYaw + (random.nextFloat() - 0.5F) * 36.0F, 0.0F);
            if (!level.addFreshEntity(visual)) {
                break;
            }
            existing.add(visual);
        }
    }

    /**
     * 船腹の内側へ紙を埋めないよう、甲板中心線から横へ実blockをたどり、
     * 最初に外気へ出る位置へ装甲片を置く。構造が変わっても座標表を増やさない。
     */
    static Vec3 hullArmorSurfacePosition(ServerLevel level, BlockPos bow, BlockPos core,
                                                 double hullDx, double hullDz, double sideX, double sideZ,
                                                 double along, double sideSign, int index, Random random) {
        double centerX = bow.getX() + hullDx * along + 0.5D;
        double centerZ = bow.getZ() + hullDz * along + 0.5D;
        int scanY = core.getY() - 1;
        boolean foundHull = false;
        for (double distance = 0.0D; distance <= 6.5D; distance += 0.5D) {
            double x = centerX + sideX * sideSign * distance;
            double z = centerZ + sideZ * sideSign * distance;
            BlockPos pos = BlockPos.containing(x, scanY, z);
            if (!level.isLoaded(pos) || !level.isLoaded(pos.above())) {
                continue;
            }
            boolean solid = level.getBlockState(pos).isSolid() || level.getBlockState(pos.above()).isSolid();
            if (solid) {
                foundHull = true;
                continue;
            }
            if (foundHull) {
                double y = scanY + 0.22D + (index % 3) * 0.48D + random.nextDouble() * 0.08D;
                return new Vec3(x + sideX * sideSign * 0.08D, y, z + sideZ * sideSign * 0.08D);
            }
        }
        // 構造未読sectionでは隠すのでなく甲板上面へ寄せ、次のreconcileで実側面へは付け替えない。
        // ここへ来るのはverificationの未構築worldか構造欠損だけなので、見える位置を優先する。
        return new Vec3(centerX + sideX * sideSign * (1.4D + random.nextDouble() * 0.6D),
                core.getY() + 1.04D,
                centerZ + sideZ * sideSign * (1.4D + random.nextDouble() * 0.6D));
    }

    static ServerBossEvent armorBar(MinecraftServer server) {
        return ARMOR_BARS.computeIfAbsent(server, key -> new ServerBossEvent(
                Component.literal("未読の座礁船——手紙装甲"), BossEvent.BossBarColor.YELLOW, BossEvent.BossBarOverlay.NOTCHED_10));
    }

    static void updateBossBar(MinecraftServer server, UnreadShipEncounterData data) {
        boolean visible = data.state() == EncounterState.P1 || data.state() == EncounterState.P2;
        ServerBossEvent armorBar = armorBar(server);
        armorBar.setVisible(visible);
        if (!visible) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                armorBar.removePlayer(player);
            }
            return;
        }
        int total = data.p1RequirementCache() + data.p2RequirementCache();
        int progress = UnreadShipEncounterService.effectiveArmorProgress(data);
        armorBar.setProgress(Math.max(0.0F, 1.0F - progress / (float) Math.max(1, total)));
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        List<ServerPlayer> recipients = level == null ? List.of() : UnreadShipEncounterService.audience(server, level, data);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (recipients.contains(player)) {
                armorBar.addPlayer(player);
            } else {
                armorBar.removePlayer(player);
            }
        }
    }

    /** server停止時にarmor barを片付ける。 */
    static void clearArmorBar(MinecraftServer server) {
        ServerBossEvent armorBar = ARMOR_BARS.remove(server);
        if (armorBar != null) {
            armorBar.setVisible(false);
            armorBar.removeAllPlayers();
        }
    }
}
