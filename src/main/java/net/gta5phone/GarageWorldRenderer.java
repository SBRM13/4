package net.gta5phone;

import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Renders the custom pixel-art Los Santos Customs 3D facade elements in-world:
 * - Outer corrugated blue-steel roll-up door with crisp pixel text (lsc_door.png)
 * - Inner corrugated blue-steel roll-up door WITHOUT text (lsc_door_inner.png)
 * - Large circular Los Santos Customs roof sign (lsc_logo.png)
 * - "TUNE UPS • TIRES / MUFFLERS • SHOCKS" sign (lsc_tune_sign.png)
 * - "NO PARKING" sign (lsc_no_parking.png)
 * - Exterior AC units (lsc_ac_unit.png)
 */
public final class GarageWorldRenderer {
    private static final Identifier TEX_LOGO = Identifier.of(Gta5PhoneMod.MOD_ID, "textures/lsc/lsc_logo.png");
    private static final Identifier TEX_DOOR = Identifier.of(Gta5PhoneMod.MOD_ID, "textures/lsc/lsc_door.png");
    private static final Identifier TEX_DOOR_INNER = Identifier.of(Gta5PhoneMod.MOD_ID, "textures/lsc/lsc_door_inner.png");
    private static final Identifier TEX_TUNE = Identifier.of(Gta5PhoneMod.MOD_ID, "textures/lsc/lsc_tune_sign.png");
    private static final Identifier TEX_NO_PARK = Identifier.of(Gta5PhoneMod.MOD_ID, "textures/lsc/lsc_no_parking.png");
    private static final Identifier TEX_AC = Identifier.of(Gta5PhoneMod.MOD_ID, "textures/lsc/lsc_ac_unit.png");

    private static final List<GarageNetwork.GarageVisualEntry> GARAGES = new ArrayList<>();
    private static final Map<String, Float> SMOOTH_DOOR_OPEN = new HashMap<>();
    private static long lastNanos = System.nanoTime();

    private GarageWorldRenderer() {
    }

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(GarageNetwork.SyncGaragesS2CPayload.ID, (payload, ctx) ->
                ctx.client().execute(() -> {
                    GARAGES.clear();
                    GARAGES.addAll(payload.garages());
                }));

        WorldRenderEvents.AFTER_TRANSLUCENT.register(GarageWorldRenderer::onWorldRender);
    }

    private static void onWorldRender(WorldRenderContext ctx) {
        if (GARAGES.isEmpty() || ctx.matrixStack() == null || ctx.camera() == null) {
            return;
        }
        long now = System.nanoTime();
        float dt = (now - lastNanos) / 1_000_000_000.0f;
        lastNanos = now;
        if (dt < 0.0f) dt = 0.0f;
        if (dt > 0.05f) dt = 0.05f;

        Vec3d camPos = ctx.camera().getPos();
        MatrixStack matrices = ctx.matrixStack();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.enableDepthTest();
        RenderSystem.enableCull();
        RenderSystem.setShader(GameRenderer::getPositionTexProgram);
        RenderSystem.setShaderColor(1.0f, 1.0f, 1.0f, 1.0f);

        for (GarageNetwork.GarageVisualEntry g : GARAGES) {
            double cx = g.x() + 0.5;
            double cy = g.y() + 1.0;
            double cz = g.z() + 0.5;
            if (camPos.squaredDistanceTo(cx, cy, cz) > 96.0 * 96.0) {
                continue;
            }

            String key = g.x() + "," + g.y() + "," + g.z();
            float cur = SMOOTH_DOOR_OPEN.getOrDefault(key, g.doorOpenTarget());
            float next = cur + (g.doorOpenTarget() - cur) * Math.min(1.0f, dt * 3.8f);
            SMOOTH_DOOR_OPEN.put(key, next);

            float easedOpen = next * next * (3.0f - 2.0f * next);

            // Outward normal points OUTSIDE the garage (-dirX, -dirZ)
            float faceYaw = (float) Math.toDegrees(Math.atan2(g.dirX(), -g.dirZ()));

            matrices.push();
            matrices.translate(cx - camPos.x, cy - camPos.y, cz - camPos.z);
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-faceYaw));

            float facadeZ = 0.53f;

            // 1. Sliding corrugated blue-steel roll-up door (5w x 4h)
            // Outer face (+Z normal) shows lsc_door.png WITH crisp pixel text
            // Inner face (-Z normal) shows lsc_door_inner.png WITHOUT any text!
            float doorW = 5.0f;
            float doorH = 4.0f;
            float visibleH = doorH * (1.0f - easedOpen);
            if (visibleH > 0.04f) {
                float v0 = 1.0f - (visibleH / doorH);
                drawFrontQuad(matrices, TEX_DOOR, -doorW / 2.0f, doorH - visibleH, doorW / 2.0f, doorH,
                        0.12f, 0.0f, v0, 1.0f, 1.0f);
                drawBackQuad(matrices, TEX_DOOR_INNER, -doorW / 2.0f, doorH - visibleH, doorW / 2.0f, doorH,
                        0.04f, 0.0f, v0, 1.0f, 1.0f);
            }

            // 2. Large circular Los Santos Customs logo above canopy (3.8 x 3.8)
            drawFrontQuad(matrices, TEX_LOGO, -1.9f, 5.15f, 1.9f, 8.95f, facadeZ + 0.02f, 0.0f, 0.0f, 1.0f, 1.0f);

            // 3. "TUNE UPS • TIRES / MUFFLERS • SHOCKS" sign on left wing (5:1 aspect matching 320x64)
            drawFrontQuad(matrices, TEX_TUNE, -8.8f, 2.38f, -3.4f, 3.46f, facadeZ, 0.0f, 0.0f, 1.0f, 1.0f);

            // 4. "NO PARKING" sign next to the white door
            drawFrontQuad(matrices, TEX_NO_PARK, -4.15f, 1.15f, -3.45f, 2.02f, facadeZ, 0.0f, 0.0f, 1.0f, 1.0f);

            // 5. Exterior AC units (left & right of the signs)
            drawFrontQuad(matrices, TEX_AC, -9.8f, 2.2f, -8.95f, 3.05f, facadeZ, 0.0f, 0.0f, 1.0f, 1.0f);
            drawFrontQuad(matrices, TEX_AC, -3.25f, 2.55f, -2.55f, 3.25f, facadeZ, 0.0f, 0.0f, 1.0f, 1.0f);

            matrices.pop();
        }

        RenderSystem.disableBlend();
    }

    /** Front-facing quad (normal pointing +Z, visible from outside the garage). */
    private static void drawFrontQuad(MatrixStack matrices, Identifier tex,
                                      float x0, float y0, float x1, float y1, float z,
                                      float u0, float v0, float u1, float v1) {
        RenderSystem.setShaderTexture(0, tex);
        Matrix4f mat = matrices.peek().getPositionMatrix();
        BufferBuilder buf = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE);
        buf.vertex(mat, x0, y1, z).texture(u0, v0);
        buf.vertex(mat, x0, y0, z).texture(u0, v1);
        buf.vertex(mat, x1, y0, z).texture(u1, v1);
        buf.vertex(mat, x1, y1, z).texture(u1, v0);
        BufferRenderer.drawWithGlobalProgram(buf.end());
    }

    /** Back-facing quad (normal pointing -Z, visible from inside the garage — reversed winding). */
    private static void drawBackQuad(MatrixStack matrices, Identifier tex,
                                     float x0, float y0, float x1, float y1, float z,
                                     float u0, float v0, float u1, float v1) {
        RenderSystem.setShaderTexture(0, tex);
        Matrix4f mat = matrices.peek().getPositionMatrix();
        BufferBuilder buf = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE);
        buf.vertex(mat, x1, y1, z).texture(u0, v0);
        buf.vertex(mat, x1, y0, z).texture(u0, v1);
        buf.vertex(mat, x0, y0, z).texture(u1, v1);
        buf.vertex(mat, x0, y1, z).texture(u1, v0);
        BufferRenderer.drawWithGlobalProgram(buf.end());
    }
}
