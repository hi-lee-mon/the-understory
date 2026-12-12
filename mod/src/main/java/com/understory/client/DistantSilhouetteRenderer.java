package com.understory.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.understory.network.DistantSilhouetteSyncPayload;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * VS-13：未訪問環礁の遠望専用レイヤー。
 * 実座標は描画距離より遠いため、方位と見え角だけを保って描画距離内へ圧縮し、
 * 簡易な立面シルエットを描く。見晴らしの岬の近くでのみ表示する。
 */
public final class DistantSilhouetteRenderer {
    private static final double RENDER_DISTANCE = 150.0;
    private static volatile DistantSilhouetteSyncPayload layout;

    private DistantSilhouetteRenderer() {
    }

    public static void handlePayload(DistantSilhouetteSyncPayload payload) {
        layout = payload;
    }

    public static void onLoggedOut(ClientPlayerNetworkEvent.LoggingOut event) {
        layout = null;
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        DistantSilhouetteSyncPayload data = layout;
        Minecraft minecraft = Minecraft.getInstance();
        if (data == null || minecraft.level == null || minecraft.player == null
                || !minecraft.level.dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return;
        }
        double capeDx = minecraft.player.getX() - data.capeX();
        double capeDz = minecraft.player.getZ() - data.capeZ();
        boolean nearCape = capeDx * capeDx + capeDz * capeDz <= 42.0 * 42.0;
        double isletDx = minecraft.player.getX() - data.isletX();
        double isletDz = minecraft.player.getZ() - data.isletZ();
        boolean nearIslet = data.isletX() != 0 && isletDx * isletDx + isletDz * isletDz <= 55.0 * 55.0;
        if (!nearCape && !nearIslet) {
            return;
        }

        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        Vec3 camera = event.getCamera().getPosition();
        for (DistantSilhouetteSyncPayload.Silhouette silhouette : data.silhouettes()) {
            renderSilhouette(builder, camera, silhouette);
        }
        if (nearIslet) {
            for (DistantSilhouetteSyncPayload.VistaLight light : data.vistaLights()) {
                renderVistaLight(builder, camera, light);
            }
        }
        MeshData mesh = builder.build();
        if (mesh != null) {
            RenderType.debugStructureQuads().draw(mesh);
            mesh.close();
        }
    }

    private static void renderSilhouette(
            BufferBuilder builder,
            Vec3 camera,
            DistantSilhouetteSyncPayload.Silhouette silhouette) {
        double dx = silhouette.x() - camera.x;
        double dz = silhouette.z() - camera.z;
        double actualDistance = Math.hypot(dx, dz);
        if (actualDistance < 1.0) {
            return;
        }
        double dirX = dx / actualDistance;
        double dirZ = dz / actualDistance;
        double scale = Math.min(1.0, RENDER_DISTANCE / actualDistance);
        Frame frame = new Frame(
                camera.x + dirX * actualDistance * scale,
                camera.z + dirZ * actualDistance * scale,
                scale,
                -dirZ,
                dirX,
                dirX,
                dirZ,
                silhouette.y());
        String key = silhouette.chapterId() + "/" + silhouette.reefId();
        if (key.contains("unread_harbor")) {
            harbor(builder, camera, frame);
        } else if (key.contains("unheld_square")) {
            square(builder, camera, frame);
        } else if (key.contains("unchosen_mine")) {
            mine(builder, camera, frame);
        } else if (key.contains("unsung_tower")) {
            tower(builder, camera, frame);
        } else if (key.contains("final_seat")) {
            finalSeat(builder, camera, frame);
        } else {
            rect(builder, camera, frame, 0.0, 100.0, 62.5, 10.0, 22, 29, 36, 145);
        }
    }

    /** S2-04：小島から戻る方向へ読める、主線側の小さな灯り。シルエットより弱く細く出す。 */
    private static void renderVistaLight(
            BufferBuilder builder,
            Vec3 camera,
            DistantSilhouetteSyncPayload.VistaLight light) {
        double dx = light.x() - camera.x;
        double dz = light.z() - camera.z;
        double actualDistance = Math.hypot(dx, dz);
        if (actualDistance < 1.0) {
            return;
        }
        double dirX = dx / actualDistance;
        double dirZ = dz / actualDistance;
        double scale = Math.min(1.0, RENDER_DISTANCE / actualDistance);
        Frame frame = new Frame(
                camera.x + dirX * actualDistance * scale,
                camera.z + dirZ * actualDistance * scale,
                scale,
                -dirZ,
                dirX,
                dirX,
                dirZ,
                light.y());
        double width = "village_lights".equals(light.id()) ? 6.0 : 4.0;
        double height = "village_lights".equals(light.id()) ? 5.0 : 4.0;
        rect(builder, camera, frame, 0.0, width, light.y(), height, light.r(), light.g(), light.b(), 150);
        rect(builder, camera, frame, width * 0.45, Math.max(1.4, width * 0.25), light.y() + height,
                2.0, light.r(), light.g(), light.b(), 125);
    }

    private static void harbor(BufferBuilder builder, Vec3 camera, Frame frame) {
        rect(builder, camera, frame, 0.0, 108.0, 62.5, 8.0, 22, 29, 36, 145);
        rect(builder, camera, frame, -27.0, 5.0, 65.0, 25.0, 24, 31, 38, 150);
        rect(builder, camera, frame, -7.0, 4.0, 65.0, 30.0, 24, 31, 38, 150);
        rect(builder, camera, frame, 18.0, 13.0, 64.0, heightTo(64.0, frame.anchorY() + 33.0), 25, 32, 39, 170);
        rect(builder, camera, frame, 18.0, 19.0, frame.anchorY() + 29.0, 5.0, 190, 139, 65, 205);
    }

    private static void square(BufferBuilder builder, Vec3 camera, Frame frame) {
        rect(builder, camera, frame, 0.0, 112.0, 62.5, 9.0, 24, 29, 35, 145);
        rect(builder, camera, frame, 0.0, 50.0, frame.anchorY() - 2.0, 20.0, 28, 33, 39, 155);
        rect(builder, camera, frame, -29.0, 6.0, frame.anchorY(), 29.0, 39, 32, 45, 165);
        rect(builder, camera, frame, 29.0, 6.0, frame.anchorY(), 29.0, 39, 32, 45, 165);
        rect(builder, camera, frame, 0.0, 10.0, frame.anchorY() + 16.0, 13.0, 39, 32, 45, 165);
    }

    private static void mine(BufferBuilder builder, Vec3 camera, Frame frame) {
        rect(builder, camera, frame, 0.0, 122.0, 62.5, 9.0, 21, 27, 31, 145);
        rect(builder, camera, frame, -5.0, 70.0, 65.0, 18.0, 27, 30, 32, 155);
        rect(builder, camera, frame, -5.0, 28.0, frame.anchorY() - 2.0, 14.0, 7, 10, 13, 190);
        rect(builder, camera, frame, 28.0, 8.0, frame.anchorY(), 31.0, 31, 30, 28, 165);
        rect(builder, camera, frame, 28.0, 20.0, frame.anchorY() + 28.0, 5.0, 31, 30, 28, 165);
    }

    private static void tower(BufferBuilder builder, Vec3 camera, Frame frame) {
        rect(builder, camera, frame, 0.0, 88.0, 62.5, 7.0, 22, 28, 36, 140);
        rect(builder, camera, frame, 0.0, 15.0, 64.0, heightTo(64.0, frame.anchorY() + 35.0), 24, 29, 38, 175);
        rect(builder, camera, frame, -5.0, 8.0, frame.anchorY() + 28.0, 9.0, 24, 29, 38, 175);
        rect(builder, camera, frame, 4.0, 6.0, frame.anchorY() + 24.0, 6.0, 24, 29, 38, 175);
    }

    private static void finalSeat(BufferBuilder builder, Vec3 camera, Frame frame) {
        rect(builder, camera, frame, 0.0, 132.0, 62.5, 8.0, 52, 58, 64, 120);
        rect(builder, camera, frame, 0.0, 34.0, 65.0, heightTo(65.0, frame.anchorY() + 33.0), 190, 190, 172, 165);
        rect(builder, camera, frame, -29.0, 9.0, 66.0, heightTo(66.0, frame.anchorY() + 8.0), 150, 152, 141, 130);
        rect(builder, camera, frame, 31.0, 8.0, 66.0, heightTo(66.0, frame.anchorY() + 4.0), 150, 152, 141, 130);
    }

    private static void rect(
            BufferBuilder builder,
            Vec3 camera,
            Frame frame,
            double offset,
            double width,
            double bottomY,
            double height,
            int r,
            int g,
            int b,
            int a) {
        double scale = frame.scale();
        double layerShift = Math.max(0.035,
                (0.18 + (width % 7.0) * 0.015 + (height % 5.0) * 0.01) * scale);
        double scaledOffset = offset * scale;
        double cx = frame.x() + frame.rightX() * scaledOffset - frame.dirX() * layerShift;
        double cz = frame.z() + frame.rightZ() * scaledOffset - frame.dirZ() * layerShift;
        double scaledWidth = width * scale;
        double scaledBottom = camera.y + (bottomY - camera.y) * scale;
        double scaledTop = scaledBottom + height * scale;
        double halfX = frame.rightX() * scaledWidth * 0.5;
        double halfZ = frame.rightZ() * scaledWidth * 0.5;
        vertex(builder, camera, cx - halfX, scaledBottom, cz - halfZ, r, g, b, a);
        vertex(builder, camera, cx + halfX, scaledBottom, cz + halfZ, r, g, b, a);
        vertex(builder, camera, cx + halfX, scaledTop, cz + halfZ, r, g, b, a);
        vertex(builder, camera, cx - halfX, scaledTop, cz - halfZ, r, g, b, a);
    }

    private static double heightTo(double bottomY, double topY) {
        return Math.max(1.0, topY - bottomY);
    }

    private static void vertex(BufferBuilder builder, Vec3 camera,
                               double x, double y, double z, int r, int g, int b, int a) {
        builder.addVertex((float) (x - camera.x), (float) (y - camera.y), (float) (z - camera.z))
                .setColor(r, g, b, a);
    }

    private record Frame(
            double x,
            double z,
            double scale,
            double rightX,
            double rightZ,
            double dirX,
            double dirZ,
            double anchorY) {
    }
}
