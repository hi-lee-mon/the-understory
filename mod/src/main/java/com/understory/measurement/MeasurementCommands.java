package com.understory.measurement;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.Set;
import java.util.regex.Pattern;

/** HG-0107aの観測運営コマンド。計測が有効な検証buildだけへ登録する。 */
public final class MeasurementCommands {
    private static final Set<String> SURVEY_POINTS = Set.of("F1", "F2", "F3", "F4");
    private static final Set<String> SURVEY_PHASES = Set.of("start", "end");
    private static final Set<String> SURVEY_MARKS = Set.of("live_observer", "posthoc", "form_ts");
    private static final Pattern TARGET_ID = Pattern.compile("none|[EATS]-[0-9]+");
    private static final Pattern KIND = Pattern.compile("verbal|hint|operation");

    private MeasurementCommands() {
    }

    public static void register(RegisterCommandsEvent event) {
        if (!shouldRegister()) {
            return;
        }
        event.getDispatcher().register(Commands.literal("understory_measure")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("intervention")
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("kind", StringArgumentType.word())
                                        .then(Commands.argument("target", StringArgumentType.word())
                                                .executes(ctx -> {
                                                    ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
                                                    String kind = StringArgumentType.getString(ctx, "kind");
                                                    String target = StringArgumentType.getString(ctx, "target");
                                                    if (!KIND.matcher(kind).matches() || !TARGET_ID.matcher(target).matches()) {
                                                        ctx.getSource().sendFailure(Component.literal("kind は verbal/hint/operation、target は検証IDまたは none です"));
                                                        return 0;
                                                    }
                                                    boolean recorded = MeasurementService.of(player.getServer()).recordIntervention(player, kind, target);
                                                    if (!recorded) {
                                                        ctx.getSource().sendFailure(Component.literal("計測sessionへ記録できませんでした"));
                                                        return 0;
                                                    }
                                                    ctx.getSource().sendSuccess(() -> Component.literal("observer.intervention を記録しました"), true);
                                                    return 1;
                                                })))))
                .then(Commands.literal("survey")
                        .then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("point_id", StringArgumentType.word())
                                        .then(Commands.argument("phase", StringArgumentType.word())
                                                .then(Commands.argument("mark", StringArgumentType.word())
                                                        .executes(ctx -> {
                                                            ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
                                                            String point = StringArgumentType.getString(ctx, "point_id");
                                                            String phase = StringArgumentType.getString(ctx, "phase");
                                                            String mark = StringArgumentType.getString(ctx, "mark");
                                                            if (!SURVEY_POINTS.contains(point) || !SURVEY_PHASES.contains(phase) || !SURVEY_MARKS.contains(mark)) {
                                                                ctx.getSource().sendFailure(Component.literal("survey.point は point_id=F1〜F4 phase=start/end mark=live_observer/posthoc/form_ts です"));
                                                                return 0;
                                                            }
                                                            if (!"live_observer".equals(mark)) {
                                                                ctx.getSource().sendFailure(Component.literal("liveコマンドの survey.point mark は live_observer です。posthoc/form_ts は事後追記scriptを使います"));
                                                                return 0;
                                                            }
                                                            boolean recorded = MeasurementService.of(player.getServer()).recordSurveyPoint(player, point, phase, mark);
                                                            if (!recorded) {
                                                                ctx.getSource().sendFailure(Component.literal("計測sessionへ記録できませんでした"));
                                                                return 0;
                                                            }
                                                            ctx.getSource().sendSuccess(() -> Component.literal("survey.point を記録しました"), true);
                                                            return 1;
                                                        }))))))
                .then(Commands.literal("close")
                        .then(Commands.argument("player", EntityArgument.player())
                                .executes(ctx -> {
                                    ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
                                    boolean closed = MeasurementService.of(player.getServer()).closeSession(player);
                                    if (!closed) {
                                        ctx.getSource().sendFailure(Component.literal("計測sessionを閉じられませんでした"));
                                        return 0;
                                    }
                                    ctx.getSource().sendSuccess(() -> Component.literal("計測sessionを閉じました"), true);
                                    return 1;
                                }))));
    }

    private static boolean shouldRegister() {
        return MeasurementGate.get().active();
    }
}
