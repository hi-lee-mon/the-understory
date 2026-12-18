package com.understory.village;

import com.understory.chapter.ChapterGateService;
import com.understory.chapter.ChapterProgressData;
import com.understory.chapter.effect.EndingEffectWorld;
import com.understory.encounter.UnreadShipEncounterData;
import com.understory.encounter.UnreadShipEncounterService;
import com.understory.persistence.PersistentEntityLifecycleService;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;

import java.util.Optional;

/**
 * C2-06：灯台守の救出身体と村の手紙屋への移転を担う境界。
 * 役割は1人だけなので配置ではなくrole identityを正本にし、船尾と村を跨ぐbounded areaで畳み込む。
 */
public final class LighthouseKeeperService {
    public static final String ROLE = "lighthouse_keeper";
    public static final String DISPLAY_NAME = "灯台守";
    public static final String PLACEMENT_ID = "understory:chapter01/village/village_letter_office";
    public static final String OFFICE_OPEN_EFFECT_ID = "letter_office_open";
    public static final String MOVE_EFFECT_ID = "lighthouse_keeper_move";
    private static final ResourceLocation UNREAD_HARBOR = ResourceLocation.fromNamespaceAndPath("understory", "unread_harbor");

    private LighthouseKeeperService() {
    }

    /** ボス完了直後の救出身体を船尾へ置く。未解放章へは出さない。 */
    public static Optional<Villager> ensureRescuedAtShip(ServerLevel level, boolean deferWhenUnloaded) {
        MinecraftServer server = level.getServer();
        if (!ChapterGateService.isUnlocked(server, UnreadShipEncounterService.CHAPTER_ID)
                || UnreadShipEncounterService.data(server).state() != UnreadShipEncounterData.EncounterState.COMPLETED) {
            return Optional.empty();
        }
        BlockPos stern = shipSternAnchor();
        PersistentEntityLifecycleService.Resolution<Villager> resolution = reconcileAt(level, stern, deferWhenUnloaded);
        return resolution.entity();
    }

    /** 結末effectから、船尾またはhidden chunkへ残る身体を村の手紙屋へ移す。 */
    public static boolean moveToVillage(ServerLevel level) {
        BlockPos office = officeAnchor();
        PersistentEntityLifecycleService.Resolution<Villager> resolution = reconcileAt(level, office);
        if (resolution.action() == PersistentEntityLifecycleService.LifecycleAction.DEFERRED_UNLOADED
                || resolution.entity().isEmpty()) {
            return false;
        }
        Villager keeper = resolution.entity().orElseThrow();
        // 中央の書見台へ重ねず、カウンター内側の立ち位置へ置く。南入口の歩行線も塞がない。
        keeper.teleportTo(office.getX() + 0.5D, office.getY() + 1.0D, office.getZ() - 0.5D);
        // 南入口へ向けて、店へ入った人と自然に目が合う向きへする。
        keeper.setYRot(0.0F);
        keeper.setYHeadRot(0.0F);
        return true;
    }

    public static PersistentEntityLifecycleService.Resolution<Villager> reconcileAt(ServerLevel level, BlockPos pos) {
        return reconcileAt(level, pos, true);
    }

    public static PersistentEntityLifecycleService.Resolution<Villager> reconcileAt(
            ServerLevel level, BlockPos pos, boolean deferWhenUnloaded) {
        return VillageNpcService.materialize(
                level,
                PLACEMENT_ID,
                ROLE,
                Optional.of(DISPLAY_NAME),
                pos,
                deferWhenUnloaded,
                VillageNpcService.searchAreaFor(ROLE, pos));
    }

    public static BlockPos shipSternAnchor() {
        return EndingEffectWorld.anchor(UNREAD_HARBOR, "ship_ending_stern").orElse(new BlockPos(568, 72, -261));
    }

    public static BlockPos officeAnchor() {
        return EndingEffectWorld.driftAnchor("village_letter_office_plot").orElse(new BlockPos(-58, 66, -7));
    }

    /** 手紙屋開放effectが完了しているか。開放前に店の日常台詞を出さないための共有判定。 */
    public static boolean officeOpened(MinecraftServer server) {
        ChapterProgressData.ChapterRecord record = ChapterProgressData.get(server)
                .existingChapter(UnreadShipEncounterService.CHAPTER_ID);
        return record != null && "completed".equals(record.effectState(OFFICE_OPEN_EFFECT_ID).getString("status"));
    }

    /** SER02開放セレモニー済みか。effect stateは結末recordと一緒に保存される。 */
    public static boolean openingCeremonyDone(MinecraftServer server) {
        ChapterProgressData.ChapterRecord record = ChapterProgressData.get(server)
                .existingChapter(UnreadShipEncounterService.CHAPTER_ID);
        return record != null && record.effectState(OFFICE_OPEN_EFFECT_ID).getBoolean("ceremony_done");
    }

    public static void markOpeningCeremonyDone(MinecraftServer server) {
        ChapterProgressData.ChapterRecord record = ChapterProgressData.get(server)
                .chapter(UnreadShipEncounterService.CHAPTER_ID);
        record.effectStateForWrite(OFFICE_OPEN_EFFECT_ID).putBoolean("ceremony_done", true);
        ChapterProgressData.get(server).markDirty();
    }

    public static Optional<Villager> findKeeperNear(ServerPlayer player, double radius) {
        for (Villager villager : player.serverLevel().getEntitiesOfClass(
                Villager.class, player.getBoundingBox().inflate(radius))) {
            if (ROLE.equals(VillageNpcService.roleOf(villager)) && !villager.isRemoved()) {
                return Optional.of(villager);
            }
        }
        return Optional.empty();
    }

    /** 船尾と村を跨ぐ監査域。広域走査せず、救出元と移転先だけを読む。 */
    public static PersistentEntityLifecycleService.SearchArea lifecycleSearchArea() {
        PersistentEntityLifecycleService.SearchArea ship = PersistentEntityLifecycleService.SearchArea.aroundBlock(shipSternAnchor(), 16);
        PersistentEntityLifecycleService.SearchArea village = PersistentEntityLifecycleService.SearchArea.aroundBox(
                VillageDailyLifeService.villageBox().inflate(8.0D, 0.0D, 8.0D));
        return PersistentEntityLifecycleService.SearchArea.union(ship, village);
    }
}
