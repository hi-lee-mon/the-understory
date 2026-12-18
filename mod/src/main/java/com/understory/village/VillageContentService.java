package com.understory.village;

import com.understory.attachment.PlayerVillageState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.PlacementIndex;
import com.understory.content.UnderstoryContentManager;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.salvage.ContentPlacementIds;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** VS-22：村到達・固定NPC対話・器の接触点・手記写しの最小結線。 */
public final class VillageContentService {
    private static final String COPY_INTRO = "これは、あんたより先に進んだ拾い人の手記の写しだ。　はじめてここに来たときの気配は分からない——でも、物語は読める。";

    private VillageContentService() {
    }

    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) {
            return;
        }
        if (player.level().dimension() != UnderstoryLevelStems.THE_UNDERSTORY_LEVEL) {
            return;
        }
        if (player.tickCount % 20 == 0) {
            handleVillageArrival(player);
        }
        if (player.tickCount % 40 == 0) {
            syncJournalCopies(player);
        }
    }

    public static void handleVillageArrival(ServerPlayer player) {
        Position center = anchorPosition("village_center").orElse(null);
        if (center == null || horizontalDistance(player, center) > 16.0D) {
            return;
        }
        PlayerVillageState state = player.getData(UnderstoryAttachments.PLAYER_VILLAGE.get());
        if (state.journalReceived()) {
            return;
        }
        if (player.getInventory().countItem(UnderstoryItems.VILLAGE_JOURNAL.get()) == 0) {
            ItemStack journal = new ItemStack(UnderstoryItems.VILLAGE_JOURNAL.get());
            if (!player.getInventory().add(journal)) {
                player.drop(journal, false);
            }
        }
        player.setData(UnderstoryAttachments.PLAYER_VILLAGE.get(), state.withJournalReceived());
        VillagerDialogueService.firstLine("village_elder")
                .ifPresent(line -> player.sendSystemMessage(Component.literal(line)));
    }

    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getTarget() instanceof Villager villager) || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        String role = VillageNpcService.roleOf(villager);
        if (EdgeResidentVisitService.ROLE.equals(role)) {
            event.setCanceled(true);
            boolean first = EdgeResidentVisitService.consumeFirstGreeting(villager);
            Optional<String> line = first
                    ? VillagerDialogueService.firstLine(role)
                    : VillagerDialogueService.rotationLine(role, player, villager.getRandom());
            line.ifPresent(value -> player.sendSystemMessage(Component.literal(value)));
            return;
        }
        if (LighthouseKeeperService.ROLE.equals(role)) {
            event.setCanceled(true);
            if (LighthouseKeeperService.officeOpened(player.getServer())) {
                VillagerDialogueService.rotationLine(role, player, villager.getRandom())
                        .ifPresent(value -> player.sendSystemMessage(Component.literal(value)));
            }
            return;
        }
        if (!"village_elder".equals(role) && !"scrap_child".equals(role) && !"nameless_resident".equals(role)) {
            return;
        }
        event.setCanceled(true);
        PlayerVillageState state = player.getData(UnderstoryAttachments.PLAYER_VILLAGE.get());
        boolean first;
        if ("village_elder".equals(role)) {
            first = !state.elderMet();
            player.setData(UnderstoryAttachments.PLAYER_VILLAGE.get(), state.withElderMet());
        } else if ("scrap_child".equals(role)) {
            first = !state.scrapChildMet();
            player.setData(UnderstoryAttachments.PLAYER_VILLAGE.get(), state.withScrapChildMet());
        } else {
            first = !state.namelessResidentMet();
            player.setData(UnderstoryAttachments.PLAYER_VILLAGE.get(), state.withNamelessResidentMet());
        }
        Optional<String> line = first
                ? VillagerDialogueService.firstLine(role)
                : VillagerDialogueService.rotationLine(role, player, villager.getRandom());
        line.ifPresent(value -> player.sendSystemMessage(Component.literal(value)));
    }

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        String interaction = interactionKindAt(level, event.getPos());
        if (interaction.isEmpty()) {
            return;
        }
        event.setCanceled(true);
        switch (interaction) {
            case "guidebook" -> {
                if (com.understory.registry.SalvageRegistryService.isRegistrable(event.getItemStack())) {
                    int registered = com.understory.registry.SalvageRegistryService.registerCarried(player);
                    if (registered > 0) {
                        player.sendSystemMessage(Component.literal("拾得図鑑に拾い物を綴じた。新しい項：" + registered + "件"));
                        player.playNotifySound(com.understory.sound.UnderstorySoundEvents.UI_PAGE_TURN.get(), net.minecraft.sounds.SoundSource.PLAYERS, 0.7F, 1.0F);
                        level.sendParticles(net.minecraft.core.particles.ParticleTypes.ENCHANT,
                                event.getPos().getX() + 0.5D, event.getPos().getY() + 1.0D, event.getPos().getZ() + 0.5D,
                                12, 0.25D, 0.25D, 0.25D, 0.2D);
                    } else {
                        VillageBookService.openGuidebook(player);
                    }
                } else {
                    VillageBookService.openGuidebook(player);
                }
            }
            case "bulletin" -> VillageBookService.openBulletinBoard(player);
            case "naming" -> VillageBookService.openNamingStand(player);
            default -> {
            }
        }
    }

    private static String interactionKindAt(ServerLevel level, BlockPos pos) {
        if (level.dimension() != UnderstoryLevelStems.THE_UNDERSTORY_LEVEL) {
            return "";
        }
        String dimension = level.dimension().location().toString();
        for (PlacementIndex.IndexedPlacement indexed : UnderstoryContentManager.placementIndex()
                .nearHorizontally(dimension, pos.getX(), pos.getZ(), 5)) {
            PlacementDefinition placement = indexed.definition();
            if (!"structure".equals(placement.type()) || placement.subject().isEmpty()
                    || !ContentPlacementService.isPlacementActive(level, placement)) {
                continue;
            }
            Position base = indexed.position();
            int dx = Math.abs(pos.getX() - base.x());
            int dz = Math.abs(pos.getZ() - base.z());
            int dy = Math.abs(pos.getY() - base.y());
            if (dx > 5 || dz > 5 || dy > 7) {
                continue;
            }
            String kind = placement.subject().orElseThrow();
            if ("archive".equals(kind) && level.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.LECTERN)) {
                return "guidebook";
            }
            if (("newspaper_office".equals(kind) || "bulletin_board".equals(kind))
                    && level.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.LECTERN)) {
                return "bulletin";
            }
            if ("naming_stand".equals(kind) && level.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.ENCHANTING_TABLE)) {
                return "naming";
            }
        }
        return "";
    }

    /** 済んだ章を他者へ追体験させる写しを、図鑑部屋へ個別層の拾得物として置く。 */
    public static void syncJournalCopies(ServerPlayer player) {
        VillageProgressData progress = VillageProgressData.get(player.server);
        if (progress.completedChapters().isEmpty()) {
            return;
        }
        Position archive = anchorPosition("village_archive_plot").orElse(null);
        if (archive == null || horizontalDistance(player, archive) > 18.0D) {
            return;
        }
        ServerLevel level = player.serverLevel();
        for (VillageProgressData.ChapterCompletion completion : progress.completedChapters().values()) {
            if (completion.completedBy().equals(player.getUUID())) {
                continue;
            }
            String placementId = ContentPlacementIds.journalCopy(completion.chapterId(), player.getUUID());
            ContentPlacementData placements = ContentPlacementService.placementData(player.server);
            if (placements.hasAcquired(placementId, player.getUUID())) {
                continue;
            }
            BlockPos pos = new BlockPos(archive.x() + 1, archive.y() + 1, archive.z() + 1);
            if (!level.isLoaded(pos)) {
                continue;
            }
            List<SalvageObjectEntity> existing = level.getEntitiesOfClass(SalvageObjectEntity.class,
                    new AABB(pos).inflate(8.0D, 5.0D, 8.0D),
                    entity -> placementId.equals(entity.placementId()) && !entity.isRemoved());
            for (int i = 1; i < existing.size(); i++) {
                existing.get(i).discard();
            }
            if (!existing.isEmpty()) {
                continue;
            }
            SalvageObjectEntity copy = new SalvageObjectEntity(com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), level);
            copy.configure(placementId, SalvageObjectData.INDIVIDUAL, Optional.empty(), Optional.of(player.getUUID()),
                    createCopyStack(placementId, completion, player.getUUID()));
            copy.setPos(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);
            if (level.addFreshEntity(copy)) {
                placements.markMaterializedAt(placementId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION, pos.asLong());
            }
        }
    }

    private static ItemStack createCopyStack(String placementId, VillageProgressData.ChapterCompletion completion, UUID targetUuid) {
        String title = completion.completedByName() + "の手記より";
        ItemStack stack = new ItemStack(Items.WRITTEN_BOOK);
        List<Filterable<Component>> pages = new ArrayList<>();
        pages.add(Filterable.passThrough(Component.literal(COPY_INTRO)));
        List<Map.Entry<ResourceLocation, com.understory.content.ContentDefinitions.LorePageDefinition>> entries =
                UnderstoryContentManager.lorePages().entrySet().stream()
                        .filter(entry -> completion.chapterId().equals(entry.getValue().contentOwner())
                                || entry.getKey().getPath().startsWith(completion.chapterId() + "_")
                                || entry.getValue().bindTarget().startsWith("understory:" + completion.chapterId() + "/"))
                        .sorted(Comparator.comparing(entry -> entry.getKey().toString()))
                        .toList();
        for (Map.Entry<ResourceLocation, com.understory.content.ContentDefinitions.LorePageDefinition> entry : entries) {
            var data = entry.getValue().pageData();
            if (!data.pages().isEmpty()) {
                data.pages().forEach(page -> pages.add(Filterable.passThrough(Component.literal(page))));
            } else if (!data.body().isEmpty()) {
                pages.add(Filterable.passThrough(Component.literal(data.body())));
            }
        }
        stack.set(UnderstoryDataComponents.JOURNAL_COPY.get(), true);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(title));
        stack.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(
                Filterable.passThrough(title),
                completion.completedByName(),
                0,
                List.copyOf(pages),
                true));
        stack.set(UnderstoryDataComponents.SALVAGE_OBJECT.get(), new SalvageObjectData(
                placementId,
                SalvageObjectData.INDIVIDUAL,
                Optional.empty(),
                Optional.of(targetUuid)));
        return stack;
    }

    private static Optional<Position> anchorPosition(String name) {
        ReefLayoutDefinition reef = UnderstoryContentManager.reefLayout(ResourceLocation.fromNamespaceAndPath("understory", "drift_beach"));
        if (reef == null) {
            return Optional.empty();
        }
        LayoutAnchor anchor = reef.anchor(name);
        return anchor == null ? Optional.empty() : Optional.of(anchor.position());
    }

    private static double horizontalDistance(ServerPlayer player, Position pos) {
        return Math.hypot(player.getX() - (pos.x() + 0.5D), player.getZ() - (pos.z() + 0.5D));
    }
}
