package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.block.UnderstoryBlocks;
import com.understory.death.DeathCustodyData;
import com.understory.death.DeathRespawnService;
import com.understory.death.MolderRemainsBlock;
import com.understory.death.MolderRemainsBlockEntity;
import com.understory.discard.DiscardSiteService;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.transfer.CarrySchema;
import com.understory.world.SharedWorldStateData;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** VS-04 自動検証——リスポーン4セル・死亡喪失・没腐遺留物・現実バニラ死亡。 */
public final class Vs04DeathRespawnVerification {
    private static final BlockPos COUNTRY_DEATH = new BlockPos(6200, 100, 6200);
    private static final BlockPos OVERWORLD_DEATH = new BlockPos(6200, 90, 6200);

    private Vs04DeathRespawnVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs04verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        ServerLevel overworld = server.overworld();
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        VerificationChecker check = new VerificationChecker("VS-04", VerificationChecker.Style.LABEL_THEN_STATUS_INFO);
        List<ServerPlayer> players = new ArrayList<>();
        List<Path> temporaryPlayerFiles = new ArrayList<>();
        Map<BlockPos, Snapshot> countrySnapshot = snapshotArea(country, COUNTRY_DEATH, 4);
        Map<BlockPos, Snapshot> overworldSnapshot = snapshotArea(overworld, OVERWORLD_DEATH, 4);
        Map<BlockPos, Snapshot> generatedSiteSnapshot = new LinkedHashMap<>();
        SharedWorldStateData shared = DiscardSiteService.sharedData(server);
        CompoundTag sharedBefore = new CompoundTag();
        shared.save(sharedBefore, server.registryAccess());

        try {
            verifyDeathLossAndRemains(check, server, country, players);
            verifyTransientDeathLoss(check, server, country, players);
            verifyTransientOverflowDrop(check, server, country, players);
            verifyMenuTransientDeathLoss(check, server, country, players);
            verifyVanillaCraftingMenuDeathLoss(check, server, country, players);
            verifyRespawnCells(check, server, country, shared, players, temporaryPlayerFiles, generatedSiteSnapshot);
            verifyOverworldDeathStaysVanilla(check, server, overworld, players);
        } catch (Exception e) {
            check.expect(false, "検証で例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-04] verification exception", e);
        } finally {
            for (ServerPlayer player : players) {
                server.getPlayerList().remove(player);
                player.discard();
            }
            players.stream().map(ServerPlayer::getUUID).distinct().forEach(uuid -> {
                temporaryPlayerFiles.add(server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(uuid + ".dat"));
                temporaryPlayerFiles.add(server.getWorldPath(LevelResource.PLAYER_STATS_DIR).resolve(uuid + ".json"));
                temporaryPlayerFiles.add(server.getWorldPath(LevelResource.PLAYER_ADVANCEMENTS_DIR).resolve(uuid + ".json"));
            });
            for (ServerPlayer player : new ArrayList<>(players)) {
                DeathRespawnService.custody(server).take(player.getUUID());
            }
            discardItemEntities(country, COUNTRY_DEATH, 8);
            discardItemEntities(overworld, OVERWORLD_DEATH, 8);
            restoreBlocks(country, countrySnapshot);
            restoreBlocks(overworld, overworldSnapshot);
            restoreBlocks(country, generatedSiteSnapshot);
            shared.restoreFrom(sharedBefore, server.registryAccess());
            for (Path path : temporaryPlayerFiles) {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException e) {
                    TheUnderstory.LOGGER.warn("[VS-04] 検証用プレイヤーファイルを削除できませんでした: {}", path, e);
                }
            }
        }

        TheUnderstory.LOGGER.info("[VS-04] verification end: pass={} fail={}", check.pass, check.fail);
        if (Boolean.parseBoolean(System.getProperty("understory.vs04halt", "true"))) {
            VerificationChecker.haltServerIfGloballyEnabled(server);
        }
    }

    private static void verifyDeathLossAndRemains(VerificationChecker check, MinecraftServer server, ServerLevel country, List<ServerPlayer> players) {
        prepareFloor(country, COUNTRY_DEATH);
        ServerPlayer victim = VerificationPlayers.realPlayer(country, "vs04_death");
        players.add(victim);
        victim.moveTo(COUNTRY_DEATH.getX() + 0.5, COUNTRY_DEATH.getY(), COUNTRY_DEATH.getZ() + 0.5, 0.0F, 0.0F);

        victim.getInventory().setItem(0, salvage(new ItemStack(Items.PAPER, 8), victim.getUUID(), false));
        victim.getInventory().setItem(8, salvage(new ItemStack(Items.PAPER), victim.getUUID(), true));
        com.understory.registry.SalvageRegistryService.register(victim, victim.getInventory().getItem(8));
        victim.getInventory().setItem(9, new ItemStack(Items.DIAMOND_SWORD));
        victim.getInventory().setItem(36, new ItemStack(Items.DIAMOND_CHESTPLATE));
        victim.getInventory().setItem(40, new ItemStack(Items.SHIELD));
        ItemStack bundle = new ItemStack(Items.BUNDLE);
        bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(salvage(new ItemStack(Items.FLINT, 3), victim.getUUID(), false))));
        victim.getInventory().setItem(10, bundle);

        DropProbe probe = new DropProbe(victim.getUUID());
        NeoForge.EVENT_BUS.register(probe);
        try {
            victim.die(victim.damageSources().generic());
        } finally {
            NeoForge.EVENT_BUS.unregister(probe);
        }
        Optional<BlockPos> remainsPos = findRemainsNear(country, COUNTRY_DEATH);
        boolean custody = DeathRespawnService.custody(server).contains(victim.getUUID());
        boolean noVanillaDrops = probe.sawAnyDrop() && !probe.sawUncanceledDrop();
        check.expect(custody && remainsPos.isPresent() && noVanillaDrops,
                "国での死亡でバニラ全ドロップを抑止し保持品預かりと没腐遺留物を作る");
        if (remainsPos.isEmpty() || !(country.getBlockEntity(remainsPos.get()) instanceof MolderRemainsBlockEntity remains)) {
            return;
        }

        verifyCustodyPersistence(check, country, victim.getUUID());
        verifyEquipmentProtection(check, victim);

        int lostPaper = countItems(remains, Items.PAPER);
        int lostFlint = countItems(remains, Items.FLINT);
        boolean lostShape = lostPaper == 2 && lostFlint == 3
                && countItems(remains, Items.DIAMOND_SWORD) == 0
                && countItems(remains, Items.DIAMOND_CHESTPLATE) == 0
                && countItems(remains, Items.SHIELD) == 0
                && countItems(remains, Items.BUNDLE) == 0;
        check.expect(lostShape, "未登録拾得物25%と携行品の中身だけが失われ装備・通常持ち物・既登録拾得物は残る");

        boolean persistentForm = country.getBlockState(remainsPos.get()).is(UnderstoryBlocks.MOLDER_REMAINS.get());
        CompoundTag saved = remains.saveWithFullMetadata(country.registryAccess());
        boolean persistentItems = saved.contains("items") || saved.contains("Items");
        check.expect(persistentForm && persistentItems,
                "没腐遺留物は自然消滅するアイテムドロップでなくワールド永続データとして残る");

        ServerPlayer respawned = respawn(server, victim);
        players.add(respawned);
        boolean kept = countInventory(respawned, Items.PAPER) == 7
                && countInventory(respawned, Items.DIAMOND_SWORD) == 1
                && countInventory(respawned, Items.DIAMOND_CHESTPLATE) == 1
                && countInventory(respawned, Items.SHIELD) == 1
                && countInventory(respawned, Items.BUNDLE) == 1
                && CarrySchema.containedItems(respawned.getInventory().getItem(10)).isEmpty();
        check.expect(kept, "リスポーン後に既登録拾得物・装備・通常持ち物・空になった携行品だけが戻る");

        MolderRemainsBlock.collect(country, remainsPos.get(), respawned);
        boolean recovered = countInventory(respawned, Items.PAPER) == 9
                && countInventory(respawned, Items.FLINT) == 3
                && !country.getBlockState(remainsPos.get()).is(UnderstoryBlocks.MOLDER_REMAINS.get());
        check.expect(recovered, "死亡地点へ戻ると没腐遺留物から失われた品を拾い直せる");
    }

    private static void verifyTransientDeathLoss(VerificationChecker check, MinecraftServer server, ServerLevel country, List<ServerPlayer> players) {
        prepareFloor(country, COUNTRY_DEATH);
        ServerPlayer victim = VerificationPlayers.realPlayer(country, "vs04_transient_death");
        players.add(victim);
        victim.moveTo(COUNTRY_DEATH.getX() + 0.5, COUNTRY_DEATH.getY(), COUNTRY_DEATH.getZ() + 0.5, 0.0F, 0.0F);

        victim.getInventory().setItem(0, salvage(new ItemStack(Items.PAPER, 4), victim.getUUID(), false));
        victim.inventoryMenu.getCraftSlots().setItem(0, salvage(new ItemStack(Items.PAPER, 4), victim.getUUID(), false));
        victim.inventoryMenu.getCraftSlots().setItem(1, new ItemStack(Items.DIAMOND));
        ItemStack bundle = new ItemStack(Items.BUNDLE);
        bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(salvage(new ItemStack(Items.FLINT, 3), victim.getUUID(), false))));
        victim.containerMenu.setCarried(bundle);

        victim.die(victim.damageSources().generic());
        boolean transientCleared = transientSlotsEmpty(victim);
        Optional<BlockPos> remainsPos = findRemainsNear(country, COUNTRY_DEATH);
        check.expect(transientCleared && remainsPos.isPresent(), "死亡計算前にカーソルと2x2クラフト入力を取り出して重複を防ぐ");
        if (remainsPos.isEmpty() || !(country.getBlockEntity(remainsPos.get()) instanceof MolderRemainsBlockEntity remains)) {
            return;
        }

        boolean lostShape = countItems(remains, Items.PAPER) == 2
                && countItems(remains, Items.FLINT) == 3
                && countItems(remains, Items.DIAMOND) == 0;
        check.expect(lostShape, "カーソルと2x2クラフト入力を合算した25%喪失と携行品の中身剥がしが働く");

        ServerPlayer respawned = respawn(server, victim);
        players.add(respawned);
        boolean kept = countInventory(respawned, Items.PAPER) == 6
                && countInventory(respawned, Items.DIAMOND) == 1
                && countInventory(respawned, Items.BUNDLE) == 1
                && transientSlotsEmpty(respawned);
        boolean bundleEmpty = false;
        for (int slot = 0; slot < respawned.getInventory().getContainerSize(); slot++) {
            ItemStack stack = respawned.getInventory().getItem(slot);
            if (stack.is(Items.BUNDLE) && CarrySchema.containedItems(stack).isEmpty()) {
                bundleEmpty = true;
            }
        }
        check.expect(kept && bundleEmpty, "保持された一時所持品はリスポーン後インベントリへ畳み込まれ消滅・重複しない");
    }

    private static void verifyMenuTransientDeathLoss(VerificationChecker check, MinecraftServer server, ServerLevel country, List<ServerPlayer> players) {
        prepareFloor(country, COUNTRY_DEATH);
        discardItemEntities(country, COUNTRY_DEATH, 6);
        ServerPlayer victim = VerificationPlayers.realPlayer(country, "vs04_menu_death");
        players.add(victim);
        victim.moveTo(COUNTRY_DEATH.getX() + 0.5, COUNTRY_DEATH.getY(), COUNTRY_DEATH.getZ() + 0.5, 0.0F, 0.0F);

        victim.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 2));
        com.understory.menu.SalvageForgeMenu menu = new com.understory.menu.SalvageForgeMenu(1, victim.getInventory(),
                net.minecraft.world.inventory.ContainerLevelAccess.create(country, COUNTRY_DEATH));
        victim.containerMenu = menu;
        // template(0)/addition(2)には鍛錬台が受け付けるmolder_plank、base(1)には登録済みの農具を置く
        menu.getSlot(0).set(salvage(new ItemStack(com.understory.item.UnderstoryItems.MOLDER_PLANK.get(), 4), victim.getUUID(), false));
        menu.getSlot(1).set(salvage(new ItemStack(com.understory.item.UnderstoryItems.WORN_FARM_TOOL.get(), 1), victim.getUUID(), true));
        menu.getSlot(2).set(salvage(new ItemStack(com.understory.item.UnderstoryItems.MOLDER_PLANK.get(), 4), victim.getUUID(), false));

        victim.die(victim.damageSources().generic());
        boolean inputsCleared = menu.getSlot(0).getItem().isEmpty()
                && menu.getSlot(1).getItem().isEmpty()
                && menu.getSlot(2).getItem().isEmpty();
        boolean noBypassDrop = country.getEntitiesOfClass(ItemEntity.class, new AABB(COUNTRY_DEATH).inflate(4),
                entity -> entity.getItem().is(com.understory.item.UnderstoryItems.MOLDER_PLANK.get())
                        || entity.getItem().is(com.understory.item.UnderstoryItems.WORN_FARM_TOOL.get())
                        || entity.getItem().is(Items.DIAMOND)).isEmpty();
        check.expect(inputsCleared && noBypassDrop, "作業台menuの入力品は死亡計算前に取り出され地面へすり抜けない");
        Optional<BlockPos> remainsPos = findRemainsNear(country, COUNTRY_DEATH);
        if (remainsPos.isEmpty() || !(country.getBlockEntity(remainsPos.get()) instanceof MolderRemainsBlockEntity remains)) {
            check.expect(false, "作業台menu死亡でも没腐遺留物が生成される");
            return;
        }

        boolean lostShape = countItems(remains, com.understory.item.UnderstoryItems.MOLDER_PLANK.get()) == 2
                && countItems(remains, com.understory.item.UnderstoryItems.WORN_FARM_TOOL.get()) == 0
                && countItems(remains, Items.DIAMOND) == 0;
        check.expect(lostShape, "作業台menuの入力品はインベントリと同じ25%喪失へ乗り登録済みは失われない");

        ServerPlayer respawned = respawn(server, victim);
        players.add(respawned);
        boolean kept = countInventory(respawned, com.understory.item.UnderstoryItems.MOLDER_PLANK.get()) == 6
                && countInventory(respawned, com.understory.item.UnderstoryItems.WORN_FARM_TOOL.get()) == 1
                && countInventory(respawned, Items.DIAMOND) == 2;
        check.expect(kept, "作業台menu入力の保持分はリスポーン後インベントリへ重複なく戻る");
        discardItemEntities(country, COUNTRY_DEATH, 6);
    }

    private static void verifyVanillaCraftingMenuDeathLoss(VerificationChecker check, MinecraftServer server, ServerLevel country, List<ServerPlayer> players) {
        prepareFloor(country, COUNTRY_DEATH);
        discardItemEntities(country, COUNTRY_DEATH, 6);
        ServerPlayer victim = VerificationPlayers.realPlayer(country, "vs04_vanilla_craft_death");
        players.add(victim);
        victim.moveTo(COUNTRY_DEATH.getX() + 0.5, COUNTRY_DEATH.getY(), COUNTRY_DEATH.getZ() + 0.5, 0.0F, 0.0F);

        // 実機で消失が観測されたシナリオの再現（Issue #587）——cursor3個＋vanilla作業台入力1個、すべて未登録salvage。
        net.minecraft.world.inventory.CraftingMenu menu = new net.minecraft.world.inventory.CraftingMenu(1, victim.getInventory(),
                net.minecraft.world.inventory.ContainerLevelAccess.create(country, COUNTRY_DEATH));
        victim.containerMenu = menu;
        // 実機ではmenuを開いた状態でcursorへ持ち上げるため、carriedはmenu側のものになる。
        menu.setCarried(salvage(new ItemStack(Items.PAPER, 3), victim.getUUID(), false));
        menu.getSlot(1).set(salvage(new ItemStack(Items.PAPER, 1), victim.getUUID(), false));

        victim.die(victim.damageSources().generic());
        boolean inputsCleared = menu.getSlot(1).getItem().isEmpty() && menu.getCarried().isEmpty();
        boolean noBypassDrop = country.getEntitiesOfClass(ItemEntity.class, new AABB(COUNTRY_DEATH).inflate(4),
                entity -> entity.getItem().is(Items.PAPER)).isEmpty();
        check.expect(inputsCleared && noBypassDrop, "vanilla作業台menuの入力品は死亡計算前に取り出され地面へすり抜けない");
        Optional<BlockPos> remainsPos = findRemainsNear(country, COUNTRY_DEATH);
        if (remainsPos.isEmpty() || !(country.getBlockEntity(remainsPos.get()) instanceof MolderRemainsBlockEntity remains)) {
            check.expect(false, "vanilla作業台menu死亡で4個の25%=1個が没腐遺留物へ入る");
            return;
        }
        check.expect(countItems(remains, Items.PAPER) == 1, "vanilla作業台入力を合算した4個の25%喪失で1個が遺留物へ入る");

        ServerPlayer respawned = respawn(server, victim);
        players.add(respawned);
        check.expect(countInventory(respawned, Items.PAPER) == 3, "vanilla作業台入力の保持分を含めてリスポーン後3個がインベントリへ戻る");
        discardItemEntities(country, COUNTRY_DEATH, 6);
    }

    private static void verifyTransientOverflowDrop(VerificationChecker check, MinecraftServer server, ServerLevel country, List<ServerPlayer> players) {
        prepareFloor(country, COUNTRY_DEATH);
        ServerPlayer victim = VerificationPlayers.realPlayer(country, "vs04_transient_full");
        players.add(victim);
        victim.moveTo(COUNTRY_DEATH.getX() + 0.5, COUNTRY_DEATH.getY(), COUNTRY_DEATH.getZ() + 0.5, 0.0F, 0.0F);
        for (int slot = 0; slot < 36; slot++) {
            victim.getInventory().setItem(slot, new ItemStack(Items.STONE, 64));
        }
        victim.containerMenu.setCarried(new ItemStack(Items.DIAMOND));

        victim.die(victim.damageSources().generic());
        boolean overflowed = !country.getEntitiesOfClass(ItemEntity.class, new AABB(COUNTRY_DEATH).inflate(4),
                entity -> entity.getItem().is(Items.DIAMOND)).isEmpty();
        ServerPlayer respawned = respawn(server, victim);
        players.add(respawned);
        boolean notDuplicated = countInventory(respawned, Items.DIAMOND) == 0
                && countInventory(respawned, Items.STONE) == 36 * 64;
        check.expect(overflowed && notDuplicated, "満杯で戻せない保持分だけ通常ドロップへ退き喪失計算や預かり品と二重化しない");
    }

    private static boolean transientSlotsEmpty(ServerPlayer player) {
        if (!player.containerMenu.getCarried().isEmpty()) {
            return false;
        }
        for (int slot = 0; slot < player.inventoryMenu.getCraftSlots().getContainerSize(); slot++) {
            if (!player.inventoryMenu.getCraftSlots().getItem(slot).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static void verifyRespawnCells(
            VerificationChecker check,
            MinecraftServer server,
            ServerLevel country,
            SharedWorldStateData shared,
            List<ServerPlayer> players,
            List<Path> temporaryPlayerFiles,
            Map<BlockPos, Snapshot> generatedSiteSnapshot) throws IOException {
        ServerPlayer generated = VerificationPlayers.realPlayer(country, "vs04_generated");
        players.add(generated);
        generated.moveTo(COUNTRY_DEATH.getX() + 0.5, COUNTRY_DEATH.getY(), COUNTRY_DEATH.getZ() + 0.5, 0.0F, 0.0F);
        temporaryPlayerFiles.add(writeOfflineGenerated(server, generated.getUUID()));
        PlayerDiscards generatedData = PlayerDiscards.EMPTY.withDiscardSiteGenerated(true).withExpansionStage(1);
        generated.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), generatedData);
        BlockPos site = DiscardSiteService.assignSite(server, generated.getUUID());
        generatedSiteSnapshot.putAll(snapshotArea(country, site, 3));
        DiscardSiteService.generateSite(server, generated.getUUID());

        shared.setVillageState(true, 1);
        ServerPlayer generatedVillage = respawnAfterDeath(server, generated);
        players.add(generatedVillage);
        check.expect(nearExpectedBranch(generatedVillage, site,
                        DiscardSiteService.resolveDriftBeachAnchor("village_center"),
                        DiscardSiteService.resolveDriftBeachAnchor("communal_heap")),
                "4セル: 捨て場生成済み×村成立では自分の捨て場へリスポーンする");

        shared.setVillageState(false, 0);
        ServerPlayer generatedNoVillage = respawnAfterDeath(server, generatedVillage);
        players.add(generatedNoVillage);
        check.expect(nearExpectedBranch(generatedNoVillage, site,
                        DiscardSiteService.resolveDriftBeachAnchor("village_center"),
                        DiscardSiteService.resolveDriftBeachAnchor("communal_heap")),
                "4セル: 捨て場生成済み×村未成立でも自分の捨て場へリスポーンする");

        ServerPlayer ungenerated = VerificationPlayers.realPlayer(country, "vs04_ungenerated");
        players.add(ungenerated);
        ungenerated.moveTo(COUNTRY_DEATH.getX() + 0.5, COUNTRY_DEATH.getY(), COUNTRY_DEATH.getZ() + 0.5, 0.0F, 0.0F);

        shared.setVillageState(true, 1);
        ServerPlayer villageRespawned = respawnAfterDeath(server, ungenerated);
        players.add(villageRespawned);
        check.expect(nearExpectedBranch(villageRespawned, DiscardSiteService.resolveDriftBeachAnchor("village_center"),
                        site, DiscardSiteService.resolveDriftBeachAnchor("communal_heap")),
                "4セル: 捨て場未生成×村成立では拾い人の村へリスポーンする");

        shared.setVillageState(false, 0);
        ServerPlayer heapRespawned = respawnAfterDeath(server, villageRespawned);
        players.add(heapRespawned);
        check.expect(nearExpectedBranch(heapRespawned, DiscardSiteService.resolveDriftBeachAnchor("communal_heap"),
                        site, DiscardSiteService.resolveDriftBeachAnchor("village_center")),
                "4セル: 捨て場未生成×村未成立では漂着浜の共同堆積へリスポーンする");
    }

    private static void verifyOverworldDeathStaysVanilla(VerificationChecker check, MinecraftServer server, ServerLevel overworld, List<ServerPlayer> players) {
        prepareFloor(overworld, OVERWORLD_DEATH);
        ServerPlayer victim = VerificationPlayers.realPlayer(overworld, "vs04_reality");
        players.add(victim);
        victim.moveTo(OVERWORLD_DEATH.getX() + 0.5, OVERWORLD_DEATH.getY(), OVERWORLD_DEATH.getZ() + 0.5, 0.0F, 0.0F);
        victim.getInventory().setItem(0, new ItemStack(Items.DIRT, 2));
        DropProbe probe = new DropProbe(victim.getUUID());
        NeoForge.EVENT_BUS.register(probe);
        try {
            victim.die(victim.damageSources().generic());
        } finally {
            NeoForge.EVENT_BUS.unregister(probe);
        }
        boolean vanillaDrop = probe.sawDirtDrop() && countInventory(victim, Items.DIRT) == 0;
        boolean noCustody = !DeathRespawnService.custody(server).contains(victim.getUUID());
        check.expect(vanillaDrop && noCustody, "現実での死亡はバニラどおりドロップし国の喪失規則を適用しない");
    }

    private static ServerPlayer respawnAfterDeath(MinecraftServer server, ServerPlayer victim) {
        victim.die(victim.damageSources().generic());
        return respawn(server, victim);
    }

    private static ServerPlayer respawn(MinecraftServer server, ServerPlayer victim) {
        return server.getPlayerList().respawn(victim, false, Entity.RemovalReason.KILLED);
    }

    private static boolean nearExpectedBranch(ServerPlayer player, BlockPos expected, BlockPos otherA, BlockPos otherB) {
        if (!player.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return false;
        }
        double distance = horizontalDistance(player.blockPosition(), expected);
        return distance <= 18.0
                && distance < horizontalDistance(player.blockPosition(), otherA)
                && distance < horizontalDistance(player.blockPosition(), otherB);
    }

    private static ItemStack salvage(ItemStack stack, UUID owner, boolean registered) {
        stack.set(UnderstoryDataComponents.ORIGIN.get(), OriginData.of(owner, "vs04", "検証用の浜", "がらくた",
                registered ? "死亡検証/登録済み" : "死亡検証"));
        return stack;
    }

    private static int countItems(MolderRemainsBlockEntity remains, net.minecraft.world.item.Item item) {
        int count = 0;
        for (int slot = 0; slot < remains.getContainerSize(); slot++) {
            ItemStack stack = remains.getItem(slot);
            if (stack.is(item)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private static int countInventory(ServerPlayer player, net.minecraft.world.item.Item item) {
        int count = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.is(item)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private static Optional<BlockPos> findRemainsNear(ServerLevel level, BlockPos center) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = 0; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    BlockPos pos = center.offset(dx, dy, dz);
                    if (level.getBlockState(pos).is(UnderstoryBlocks.MOLDER_REMAINS.get())) {
                        return Optional.of(pos);
                    }
                }
            }
        }
        return Optional.empty();
    }

    private static void prepareFloor(ServerLevel level, BlockPos center) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                level.setBlock(new BlockPos(center.getX() + dx, center.getY() - 1, center.getZ() + dz), Blocks.STONE.defaultBlockState(), 3);
                for (int dy = 0; dy <= 2; dy++) {
                    level.removeBlock(new BlockPos(center.getX() + dx, center.getY() + dy, center.getZ() + dz), false);
                }
            }
        }
    }

    private static void verifyCustodyPersistence(VerificationChecker check, ServerLevel level, UUID uuid) {
        DeathCustodyData data = DeathCustodyData.create();
        NonNullList<ItemStack> slots = NonNullList.withSize(com.understory.transfer.DeathLossCalculator.PLAYER_INVENTORY_SLOTS, ItemStack.EMPTY);
        slots.set(3, new ItemStack(Items.DIAMOND_SWORD, 1));
        data.put(uuid, slots, 4);
        CompoundTag tag = new CompoundTag();
        data.save(tag, level.registryAccess());
        DeathCustodyData loaded = DeathCustodyData.load(tag, level.registryAccess());
        DeathCustodyData.Entry entry = loaded.take(uuid);
        boolean roundTrip = entry != null
                && entry.selected() == 4
                && entry.slots().get(3).is(Items.DIAMOND_SWORD)
                && entry.slots().stream().filter(stack -> !stack.isEmpty()).count() == 1;
        check.expect(roundTrip, "死亡時保持品の預かりデータがSavedDataの保存/読込で失われない");
    }

    private static void verifyEquipmentProtection(VerificationChecker check, ServerPlayer donor) {
        net.minecraft.world.entity.player.Inventory inventory = new net.minecraft.world.entity.player.Inventory(donor);
        ItemStack salvageArmor = salvage(new ItemStack(Items.DIAMOND_CHESTPLATE, 1), donor.getUUID(), false);
        inventory.setItem(36, salvageArmor);
        inventory.setItem(40, salvage(new ItemStack(Items.PAPER, 4), donor.getUUID(), false));
        com.understory.transfer.DeathLossCalculator.Result result = com.understory.transfer.DeathLossCalculator.compute(inventory);
        int lostPaper = result.lostItems().stream().filter(stack -> stack.is(Items.PAPER)).mapToInt(ItemStack::getCount).sum();
        boolean armorRetained = result.retainedSlots().get(36).is(Items.DIAMOND_CHESTPLATE);
        boolean offhandPaperPartiallyLost = lostPaper == 1 && result.retainedSlots().get(40).getCount() == 3;
        check.expect(armorRetained && offhandPaperPartiallyLost && result.unregisteredCount() == 4,
                "拾得由来の装具は喪失対象外だがオフハンドの通常アイテムで喪失を回避できない");
    }

    private record Snapshot(BlockState state, CompoundTag entityTag) {
    }

    private static Snapshot snapshot(ServerLevel level, BlockPos pos) {
        BlockEntity entity = level.getBlockEntity(pos);
        return new Snapshot(level.getBlockState(pos), entity == null ? null : entity.saveWithFullMetadata(level.registryAccess()));
    }

    private static Map<BlockPos, Snapshot> snapshotArea(ServerLevel level, BlockPos center, int radius) {
        Map<BlockPos, Snapshot> snapshot = new LinkedHashMap<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -1; dy <= 3; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    BlockPos pos = center.offset(dx, dy, dz);
                    snapshot.put(pos, snapshot(level, pos));
                }
            }
        }
        return snapshot;
    }

    private static void restoreBlocks(ServerLevel level, Map<BlockPos, Snapshot> snapshot) {
        snapshot.forEach((pos, saved) -> {
            level.setBlock(pos, saved.state(), 3);
            if (saved.entityTag() != null) {
                BlockEntity restored = BlockEntity.loadStatic(pos, saved.state(), saved.entityTag(), level.registryAccess());
                if (restored != null) {
                    level.setBlockEntity(restored);
                }
            }
        });
    }

    private static void discardItemEntities(ServerLevel level, BlockPos center, int radius) {
        level.getEntitiesOfClass(ItemEntity.class, new AABB(center).inflate(radius)).forEach(ItemEntity::discard);
    }

    private static Path writeOfflineGenerated(MinecraftServer server, UUID owner) throws IOException {
        Path path = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(owner + ".dat");
        Files.createDirectories(path.getParent());
        CompoundTag root = new CompoundTag();
        CompoundTag attachments = new CompoundTag();
        PlayerDiscards data = PlayerDiscards.EMPTY.withDiscardSiteGenerated(true).withExpansionStage(1);
        Tag encoded = PlayerDiscards.CODEC.encodeStart(NbtOps.INSTANCE, data).result()
                .orElseThrow(() -> new IllegalStateException("個別層の NBT エンコードに失敗しました"));
        attachments.put("understory:player_discards", encoded);
        root.put("neoforge:attachments", attachments);
        NbtIo.writeCompressed(root, path);
        return path;
    }

    private static double horizontalDistance(BlockPos a, BlockPos b) {
        int dx = a.getX() - b.getX();
        int dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }


    private static final class DropProbe {
        private final UUID target;
        private boolean sawAnyDrop;
        private boolean sawUncanceledDrop;
        private boolean sawDirtDrop;

        private DropProbe(UUID target) {
            this.target = target;
        }

        @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
        public void onLivingDrops(LivingDropsEvent event) {
            if (!(event.getEntity() instanceof ServerPlayer player) || !player.getUUID().equals(target)) {
                return;
            }
            sawAnyDrop |= !event.getDrops().isEmpty();
            if (!event.isCanceled()) {
                sawUncanceledDrop |= !event.getDrops().isEmpty();
                if (event.getDrops().stream().anyMatch(entity -> entity.getItem().is(Items.DIRT))) {
                    sawDirtDrop = true;
                }
            }
        }

        private boolean sawAnyDrop() {
            return sawAnyDrop;
        }

        private boolean sawUncanceledDrop() {
            return sawUncanceledDrop;
        }

        private boolean sawDirtDrop() {
            return sawDirtDrop;
        }
    }

}
