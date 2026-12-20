package com.understory.foreign;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ForeignWorldDataIndexTest {
    @Test
    void nearQueryReturnsBoundaryAndNegativeCoordinateSites() {
        ForeignWorldData data = ForeignWorldData.create();
        data.putSite("inside", ForeignWorldData.KIND_FOREIGN, new BlockPos(48, 70, 0), 8, 0, null);
        data.putSite("outside", ForeignWorldData.KIND_FOREIGN, new BlockPos(49, 70, 0), 8, 0, null);
        data.putSite("negative", ForeignWorldData.KIND_FOREIGN, new BlockPos(-48, 70, 0), 8, 0, null);

        List<ForeignWorldData.ForeignSite> result = data.foreignSitesNear(new BlockPos(0, 70, 0), 48.0D);

        assertEquals(List.of("inside", "negative"), result.stream().map(site -> site.id).toList());
    }

    @Test
    void candidatesAcrossCellsKeepLedgerInsertionOrder() {
        ForeignWorldData data = ForeignWorldData.create();
        data.putSite("first_east", ForeignWorldData.KIND_FOREIGN, new BlockPos(70, 70, 0), 8, 0, null);
        data.putSite("second_west", ForeignWorldData.KIND_FOREIGN, new BlockPos(-70, 70, 0), 8, 0, null);
        data.putSite("third_center", ForeignWorldData.KIND_FOREIGN, new BlockPos(0, 70, 0), 8, 0, null);

        List<ForeignWorldData.ForeignSite> result = data.foreignSitesNear(new BlockPos(0, 70, 0), 72.0D);

        assertEquals(List.of("first_east", "second_west", "third_center"), result.stream().map(site -> site.id).toList());
    }

    @Test
    void replacementRemovalAndClearInvalidateOldCandidates() {
        ForeignWorldData data = ForeignWorldData.create();
        data.putSite("target", ForeignWorldData.KIND_FOREIGN, new BlockPos(10, 70, 0), 8, 0, null);
        assertEquals(1, data.foreignSitesNear(new BlockPos(0, 70, 0), 48.0D).size());

        data.putSite("target", ForeignWorldData.KIND_FOREIGN, new BlockPos(200, 70, 0), 8, 0, null);
        assertTrue(data.foreignSitesNear(new BlockPos(0, 70, 0), 48.0D).isEmpty());
        assertEquals(1, data.foreignSitesNear(new BlockPos(200, 70, 0), 48.0D).size());

        data.removeSite("target");
        assertTrue(data.foreignSitesNear(new BlockPos(200, 70, 0), 48.0D).isEmpty());

        data.putSite("other", ForeignWorldData.KIND_FOREIGN, new BlockPos(10, 70, 0), 8, 0, UUID.randomUUID());
        data.clearSites();
        assertTrue(data.foreignSitesNear(new BlockPos(0, 70, 0), 48.0D).isEmpty());
    }

    @Test
    void restoreRebuildsCandidatesAndInsertionOrder() {
        ForeignWorldData source = ForeignWorldData.create();
        source.putSite("first", ForeignWorldData.KIND_FOREIGN, new BlockPos(10, 70, 0), 8, 0, null);
        source.putSite("second", ForeignWorldData.KIND_FOREIGN, new BlockPos(-10, 70, 0), 8, 0, null);
        HolderLookup.Provider registries = HolderLookup.Provider.create(Stream.empty());
        CompoundTag tag = source.save(new CompoundTag(), registries);

        ForeignWorldData restored = ForeignWorldData.create();
        restored.putSite("stale", ForeignWorldData.KIND_FOREIGN, new BlockPos(200, 70, 0), 8, 0, null);
        restored.restoreFrom(tag, registries);

        assertEquals(List.of("first", "second"), restored.foreignSitesNear(new BlockPos(0, 70, 0), 48.0D).stream().map(site -> site.id).toList());
        assertTrue(restored.foreignSitesNear(new BlockPos(200, 70, 0), 48.0D).isEmpty());
    }

    @Test
    void structureVersionChangesOnlyWhenMembershipIsRestoredOrChanged() {
        ForeignWorldData data = ForeignWorldData.create();
        long initial = data.siteStructureVersion();

        data.putSite("target", ForeignWorldData.KIND_FOREIGN, new BlockPos(10, 70, 0), 8, 0, null);
        long added = data.siteStructureVersion();
        data.removeSite("missing");
        assertTrue(added > initial);
        assertEquals(added, data.siteStructureVersion());

        data.removeSite("target");
        assertTrue(data.siteStructureVersion() > added);
    }

    @Test
    void sitesNearIncludesEdgeLandAndKeepsInsertionOrderAcrossKinds() {
        ForeignWorldData data = ForeignWorldData.create();
        data.putSite("foreign_first", ForeignWorldData.KIND_FOREIGN, new BlockPos(30, 70, 0), 8, 0, null);
        data.putSite("edge_second", ForeignWorldData.KIND_EDGE_LAND, new BlockPos(-30, 70, 0), 8, 0, null);
        data.putSite("foreign_far", ForeignWorldData.KIND_FOREIGN, new BlockPos(80, 70, 0), 8, 0, null);

        List<ForeignWorldData.ForeignSite> result = data.sitesNear(new BlockPos(0, 70, 0), 40.0D);

        assertEquals(List.of("foreign_first", "edge_second"), result.stream().map(site -> site.id).toList());
    }

    @Test
    void ownRadiusQueryUsesEachSitesRadiusAndMinimum() {
        ForeignWorldData data = ForeignWorldData.create();
        data.putSite("small_inside", ForeignWorldData.KIND_FOREIGN, new BlockPos(5, 70, 0), 8, 0, null);
        data.putSite("large_inside", ForeignWorldData.KIND_FOREIGN, new BlockPos(18, 70, 0), 20, 0, null);
        data.putSite("outside_own_radius", ForeignWorldData.KIND_FOREIGN, new BlockPos(21, 70, 0), 20, 0, null);
        data.putSite("edge_not_foreign", ForeignWorldData.KIND_EDGE_LAND, new BlockPos(4, 70, 0), 20, 0, null);

        List<ForeignWorldData.ForeignSite> result = data.foreignSitesWithinOwnRadius(new BlockPos(0, 70, 0), 4);

        assertEquals(List.of("small_inside", "large_inside"), result.stream().map(site -> site.id).toList());
    }

    @Test
    void maxSiteRadiusTracksReplacementAndRemoval() {
        ForeignWorldData data = ForeignWorldData.create();
        data.putSite("small", ForeignWorldData.KIND_FOREIGN, new BlockPos(0, 70, 0), 8, 0, null);
        data.putSite("large", ForeignWorldData.KIND_EDGE_LAND, new BlockPos(20, 70, 0), 20, 0, null);
        assertEquals(20, data.maxSiteRadius());

        data.putSite("large", ForeignWorldData.KIND_EDGE_LAND, new BlockPos(20, 70, 0), 12, 0, null);
        assertEquals(12, data.maxSiteRadius());

        data.removeSite("large");
        assertEquals(8, data.maxSiteRadius());
    }

    @Test
    void edgeLandIsNotAForeignCandidate() {
        ForeignWorldData data = ForeignWorldData.create();
        data.putSite("edge", ForeignWorldData.KIND_EDGE_LAND, new BlockPos(10, 70, 0), 8, 0, null);

        assertTrue(data.foreignSitesNear(new BlockPos(0, 70, 0), 48.0D).isEmpty());
    }
}
