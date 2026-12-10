package com.understory.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.understory.content.ReefSkyProfile;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * VS-14：国次元の空光エフェクト。
 * 浜・海は共有の月相を朝靄側の見え方で描き、月の林では共有の月に対する環礁別の時間表現として
 * 停止した欠けた月を描く。ワールド時刻・月齢のサーバー状態は変更しない。
 */
public final class UnderstorySkyEffects extends DimensionSpecialEffects.OverworldEffects {
    private static final ResourceLocation MOON_LOCATION = ResourceLocation.withDefaultNamespace("textures/environment/moon_phases.png");
    private static VertexBuffer skyBuffer;
    private static VertexBuffer starBuffer;

    @Override
    public boolean renderSky(ClientLevel level, int ticks, float partialTick, Matrix4f modelViewMatrix,
                             Camera camera, Matrix4f projectionMatrix, boolean isFoggy, Runnable setupFog) {
        if (!isMainUnderstory(level)) {
            return false;
        }
        ReefSkyProfile profile = profile(level, camera);
        if (profile == null || !profile.customSky()) {
            return false;
        }
        setupFog.run();
        if (isFoggy || blocksSky(camera)) {
            return true;
        }

        PoseStack poseStack = new PoseStack();
        poseStack.mulPose(modelViewMatrix);
        RenderSystem.depthMask(false);

        RenderSystem.setShader(GameRenderer::getPositionShader);
        RenderSystem.setShaderColor(profile.skyRed(), profile.skyGreen(), profile.skyBlue(), 1.0f);
        skyBuffer().bind();
        skyBuffer().drawWithShader(poseStack.last().pose(), projectionMatrix, RenderSystem.getShader());
        VertexBuffer.unbind();

        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(
                com.mojang.blaze3d.platform.GlStateManager.SourceFactor.SRC_ALPHA,
                com.mojang.blaze3d.platform.GlStateManager.DestFactor.ONE,
                com.mojang.blaze3d.platform.GlStateManager.SourceFactor.ONE,
                com.mojang.blaze3d.platform.GlStateManager.DestFactor.ZERO);

        poseStack.pushPose();
        float rainClearance = 1.0f - level.getRainLevel(partialTick);
        poseStack.mulPose(com.mojang.math.Axis.YP.rotationDegrees(-90.0f));
        poseStack.mulPose(com.mojang.math.Axis.XP.rotationDegrees(profile.moonRotationDegrees()));
        Matrix4f celestialMatrix = poseStack.last().pose();

        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, profile.moonAlpha() * rainClearance);
        int moonPhase = profile.useWorldMoonPhase() ? level.getMoonPhase() : profile.moonPhase();
        // VS-24：戦闘スコープの月齢は VS-14 のプロファイルを書き換えず、月の林でのみ上へ重ねる。
        // 浜側の朝靄・共有月のプロファイルには触れない。
        if (!profile.useWorldMoonPhase() && MoonAgeClientState.active() && MoonAgeClientState.moonTexturePhase() >= 0) {
            moonPhase = MoonAgeClientState.moonTexturePhase();
        }
        drawMoon(celestialMatrix, moonPhase);

        float starBrightness = profile.starBrightness() * rainClearance;
        if (starBrightness > 0.0f) {
            RenderSystem.setShader(GameRenderer::getPositionShader);
            RenderSystem.setShaderColor(starBrightness, starBrightness, starBrightness, starBrightness);
            FogRenderer.setupNoFog();
            starBuffer().bind();
            starBuffer().drawWithShader(poseStack.last().pose(), projectionMatrix, RenderSystem.getShader());
            VertexBuffer.unbind();
            setupFog.run();
        }

        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);
        RenderSystem.disableBlend();
        RenderSystem.defaultBlendFunc();
        poseStack.popPose();
        RenderSystem.depthMask(true);
        return true;
    }

    @Override
    public boolean renderClouds(ClientLevel level, int ticks, float partialTick, PoseStack poseStack,
                              double camX, double camY, double camZ,
                              Matrix4f modelViewMatrix, Matrix4f projectionMatrix) {
        if (!isMainUnderstory(level)) {
            return false;
        }
        ReefSkyProfile profile = ReefSkyProfiles.profileAt(level, BlockPos.containing(camX, camY, camZ));
        // バニラ雲は次元共通時刻で赤く染まるため、環礁別の空を描く領域ではいったん描かない。
        // 霧色と空色で朝靄・常夜を作り、雲形状は後続の演出チケットへ残す。
        return profile != null && profile.customSky();
    }

    @Override
    public void adjustLightmapColors(ClientLevel level, float partialTicks, float skyDarken,
                                     float blockLightRedFlicker, float skyLight,
                                     int pixelX, int pixelY, Vector3f colors) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || !isMainUnderstory(level)) {
            return;
        }
        ReefSkyProfile profile = ReefSkyProfiles.profileAt(level, minecraft.player.blockPosition());
        if (profile == null) {
            return;
        }
        float skyRatio = pixelY / 15.0f;
        float blockPreservation = Math.min(0.65f, pixelX / 15.0f * 0.65f);
        float influence = skyRatio * (1.0f - blockPreservation);
        colors.x *= Mth.lerp(1.0f, profile.skyRedScale(), influence);
        colors.y *= Mth.lerp(1.0f, profile.skyGreenScale(), influence);
        colors.z *= Mth.lerp(1.0f, profile.skyBlueScale(), influence);
    }

    private static boolean isMainUnderstory(ClientLevel level) {
        // H-01 の highsea/amplified 対照次元は同じ dimension_type を共有する。
        // 環礁別の空光は本線次元だけへ適用し、対照資産はバニラ描画のまま残す。
        return level.dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
    }

    private static ReefSkyProfile profile(ClientLevel level, Camera camera) {
        Entity entity = camera.getEntity();
        BlockPos pos = entity == null ? BlockPos.containing(camera.getPosition()) : entity.blockPosition();
        return ReefSkyProfiles.profileAt(level, pos);
    }

    private static boolean blocksSky(Camera camera) {
        FogType fogType = camera.getFluidInCamera();
        if (fogType == FogType.POWDER_SNOW || fogType == FogType.LAVA) {
            return true;
        }
        return camera.getEntity() instanceof LivingEntity living
                && (living.hasEffect(MobEffects.BLINDNESS) || living.hasEffect(MobEffects.DARKNESS));
    }

    private static void drawMoon(Matrix4f matrix, int moonPhase) {
        float size = 20.0f;
        int column = moonPhase % 4;
        int row = moonPhase / 4 % 2;
        float u0 = column / 4.0f;
        float v0 = row / 2.0f;
        float u1 = (column + 1) / 4.0f;
        float v1 = (row + 1) / 2.0f;
        RenderSystem.setShaderTexture(0, MOON_LOCATION);
        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        builder.addVertex(matrix, -size, -100.0f, size).setUv(u1, v1);
        builder.addVertex(matrix, size, -100.0f, size).setUv(u0, v1);
        builder.addVertex(matrix, size, -100.0f, -size).setUv(u0, v0);
        builder.addVertex(matrix, -size, -100.0f, -size).setUv(u1, v0);
        BufferUploader.drawWithShader(builder.buildOrThrow());
    }

    private static VertexBuffer skyBuffer() {
        if (skyBuffer == null) {
            skyBuffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
            skyBuffer.bind();
            skyBuffer.upload(buildSkyDisc(16.0f));
            VertexBuffer.unbind();
        }
        return skyBuffer;
    }

    private static VertexBuffer starBuffer() {
        if (starBuffer == null) {
            starBuffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
            starBuffer.bind();
            starBuffer.upload(buildStars());
            VertexBuffer.unbind();
        }
        return starBuffer;
    }

    private static MeshData buildSkyDisc(float y) {
        float radius = Math.signum(y) * 512.0f;
        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_FAN, DefaultVertexFormat.POSITION);
        builder.addVertex(0.0f, y, 0.0f);
        for (int degrees = -180; degrees <= 180; degrees += 45) {
            builder.addVertex(
                    radius * Mth.cos(degrees * (float) (Math.PI / 180.0)),
                    y,
                    512.0f * Mth.sin(degrees * (float) (Math.PI / 180.0)));
        }
        return builder.buildOrThrow();
    }

    private static MeshData buildStars() {
        RandomSource random = RandomSource.create(10842L);
        BufferBuilder builder = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        for (int i = 0; i < 1500; i++) {
            float x = random.nextFloat() * 2.0f - 1.0f;
            float y = random.nextFloat() * 2.0f - 1.0f;
            float z = random.nextFloat() * 2.0f - 1.0f;
            float size = 0.15f + random.nextFloat() * 0.1f;
            float lengthSquared = Mth.lengthSquared(x, y, z);
            if (lengthSquared <= 0.010000001f || lengthSquared >= 1.0f) {
                continue;
            }
            Vector3f center = new Vector3f(x, y, z).normalize(100.0f);
            float roll = (float) (random.nextDouble() * Math.PI * 2.0);
            Quaternionf rotation = new Quaternionf().rotateTo(new Vector3f(0.0f, 0.0f, -1.0f), center).rotateZ(roll);
            builder.addVertex(center.add(new Vector3f(size, -size, 0.0f).rotate(rotation)));
            builder.addVertex(center.add(new Vector3f(size, size, 0.0f).rotate(rotation)));
            builder.addVertex(center.add(new Vector3f(-size, size, 0.0f).rotate(rotation)));
            builder.addVertex(center.add(new Vector3f(-size, -size, 0.0f).rotate(rotation)));
        }
        return builder.buildOrThrow();
    }
}
