package com.understory.chapter.effect.handlers;

import com.understory.chapter.effect.EndingEffectHandler;
import com.understory.chapter.effect.EndingEffectWorld;
import com.understory.content.ContentDefinitions;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.network.EndingVisualPayload;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/**
 * epilogue visual effect。幕開けの色・メッセージ・共有編纂・epilogue momentを届ける。
 * visual色はschemaのchoice visualパラメータから読み、効果時間はblackout schema値を使う。
 * clientへの一方通行なので世界状態で検証できない——欠落より重複を避け、発火後に完了を確定する。
 */
public class EpilogueVisualEffectHandler implements EndingEffectHandler {
    public static final String TYPE = "epilogue_visual";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public boolean reconcile(Context context) {
        var server = context.server();
        var chapter = context.chapter();
        var record = context.record();
        String chapterId = chapter.canonicalId();

        // 編纂はcrash後の再reconcileで重複しないよう、同じ行があるときは足さない。
        String chronicleEntry = record.binderName + "が" + chapterId + "を" + record.ending + "で綴じた";
        com.understory.world.SharedChronicleData chronicle = com.understory.world.SharedChronicleData.get(server);
        if (!chronicle.entries().contains(chronicleEntry)) {
            chronicle.addEntry(chronicleEntry);
        }
        String palette = resolvePalette(chapter, record.ending);
        int visualTicks = chapter.ending().map(e -> e.blackout().durationTicks()).orElse(200);
        String epilogueHook = measurementHook(chapter, "epilogue_viewed");
        List<ServerPlayer> visualRecipients = new ArrayList<>();
        for (ServerPlayer online : EndingEffectWorld.playersInUnderstory(server)) {
            if (online.level().dimension() == UnderstoryLevelStems.THE_UNDERSTORY_LEVEL) {
                visualRecipients.add(online);
                PacketDistributor.sendToPlayer(online, new EndingVisualPayload(chapterId, record.ending, palette, visualTicks));
                online.sendSystemMessage(Component.literal("幕が開いた。色と動きと音が、村へ戻ってくる。"));
                if (!epilogueHook.isEmpty()) {
                    MeasurementGameplayService.fireMomentsForHook(online, epilogueHook);
                }
            }
        }
        com.understory.measurement.MeasurementService.of(server).sendSyncMarker(visualRecipients, "scene_end");
        MeasurementGameplayService.recordSequenceStep(server, visualRecipients, "color_return");
        return true;
    }

    private static String resolvePalette(ContentDefinitions.ChapterDefinition chapter, String endingId) {
        if (chapter.ending().isEmpty()) {
            return "";
        }
        for (ContentDefinitions.EndingChoiceDefinition choice : chapter.ending().get().choices()) {
            if (choice.id().equals(endingId) && choice.visual().isJsonObject()
                    && choice.visual().getAsJsonObject().has("palette")) {
                return choice.visual().getAsJsonObject().get("palette").getAsString();
            }
        }
        return "";
    }

    private static String measurementHook(ContentDefinitions.ChapterDefinition chapter, String key) {
        if (chapter.postClear().isPresent() && chapter.postClear().get().measurementHooks().isJsonObject()
                && chapter.postClear().get().measurementHooks().getAsJsonObject().has(key)) {
            return chapter.postClear().get().measurementHooks().getAsJsonObject().get(key).getAsString();
        }
        return "";
    }
}
