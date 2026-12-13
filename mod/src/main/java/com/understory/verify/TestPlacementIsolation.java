package com.understory.verify;

import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.salvage.ContentPlacementService;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

import java.util.List;

/** 検証配置が別suiteの通常回帰へ混ざらないことを、各suiteから明示ログへ残す。 */
final class TestPlacementIsolation {
    private static final List<String> VS35_PROBES = List.of(
            "understory:test/vs35/environment_lifecycle_probe",
            "understory:test/vs35/lifecycle_probe",
            "understory:test/vs35/lifecycle_npc_probe",
            "understory:test/vs35/lifecycle_beast_hidden_probe",
            "understory:test/vs35/lifecycle_beast_join_probe");

    private TestPlacementIsolation() {
    }

    static void expectVs35ProbesInactive(VerificationChecker check, ServerLevel level) {
        var data = ContentPlacementService.placementData(level.getServer());
        String directProbeId = "understory:test/vs35/lifecycle_probe";
        PlacementDefinition directProbe = UnderstoryContentManager.placements().get(ResourceLocation.parse(directProbeId));
        boolean directBlocked = directProbe != null
                && ContentPlacementService.resolvePosition(directProbe)
                        .map(pos -> !ContentPlacementService.materialize(level, directProbeId, directProbe, pos))
                        .orElse(false);
        check.expect(directBlocked && !data.isMaterialized(directProbeId),
                "検証配置分離: VS-35 probeは別suiteでdirect materializeも拒否される");
        for (String id : VS35_PROBES) {
            PlacementDefinition placement = UnderstoryContentManager.placements().get(ResourceLocation.parse(id));
            boolean absentOrInactive = placement == null || !ContentPlacementService.isPlacementActive(level, placement);
            boolean notMaterialized = !data.isMaterialized(id);
            check.expect(absentOrInactive && notMaterialized,
                    "検証配置分離: VS-35 probe " + id + " は別suiteでabsent/inactiveかつ未実体化");
        }
    }
}
