package com.understory.chapter.effect.handlers;

import com.understory.chapter.effect.EndingEffectHandler;
import com.understory.content.ContentDefinitions;

/**
 * 村報発行effect。post_clearのtemplate IDを参照し、ledgerへ号を発行する。
 * template自体は発火しない——発行・採番・副作用はこのeffectの責務（checklist D127）。
 * `VillageReportData.issue` は(reportType, chapter, trigger)で冪等なので、再実行しても二重発行しない。
 */
public class VillageReportEffectHandler implements EndingEffectHandler {
    public static final String TYPE = "village_report";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public boolean reconcile(Context context) {
        String templateId = context.configString("template", "");
        ContentDefinitions.VillageReportTemplateDefinition template = findTemplate(context.chapter(), templateId);
        String chapterId = context.chapter().canonicalId();
        String trigger = template != null && !template.trigger().isEmpty() ? template.trigger() : "rescuer_arrived";
        String title = titleOf(template, templateId);
        String headline = template != null ? template.headline() : "";
        java.util.List<String> bodyPages = template != null ? template.bodyPages() : java.util.List.of();
        com.understory.village.VillageReportData.get(context.server()).issue(
                context.configString("report_type", "rescuer_arrival"), chapterId, trigger, title, headline, bodyPages,
                context.server().overworld().getGameTime());
        context.record().setEffectFlag(context.effect().id(), "issued", true);
        return true;
    }

    /** frameのpaper_nameと号labelから表題を組み立てる。template欠損時はtemplate IDを残して倒れない。 */
    private static String titleOf(ContentDefinitions.VillageReportTemplateDefinition template, String templateId) {
        if (template == null) {
            return templateId.isEmpty() ? "むらだより" : templateId;
        }
        String paper = template.frame().paperName();
        String label = template.issueLabel();
        return label.isEmpty() ? paper : paper + " " + label;
    }

    private static ContentDefinitions.VillageReportTemplateDefinition findTemplate(
            ContentDefinitions.ChapterDefinition chapter, String templateId) {
        if (templateId.isEmpty() || chapter.postClear().isEmpty()) {
            return null;
        }
        for (ContentDefinitions.VillageReportTemplateDefinition template : chapter.postClear().get().villageReportTemplates()) {
            if (templateId.equals(template.id())) {
                return template;
            }
        }
        return null;
    }
}
