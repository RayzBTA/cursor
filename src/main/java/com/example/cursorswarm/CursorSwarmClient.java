package com.example.cursorswarm;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Frustum;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Optional;

public class CursorSwarmClient implements ClientModInitializer {
    static final Identifier CURSOR_TEX = Identifier.of(CursorSwarmMod.ID, "textures/entity/cursor.png");
    static final Identifier[] PANELS = {
        Identifier.of(CursorSwarmMod.ID, "textures/entity/panel.png"),
        Identifier.of(CursorSwarmMod.ID, "textures/entity/panel2.png"),
        Identifier.of(CursorSwarmMod.ID, "textures/entity/panelf.png")};
    static final int FULL = 0xF000F0;

    @Override public void onInitializeClient() {
        EntityRendererRegistry.register(CursorSwarmMod.CURSOR, CursorRenderer::new);
        EntityRendererRegistry.register(CursorSwarmMod.HOLO, HoloRenderer::new);
    }

    static void quad(MatrixStack.Entry e, VertexConsumer vc, float x0, float y0, float x1, float y1, float z, int light, int rgb, int a) {
        Matrix4f m = e.getPositionMatrix();
        int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
        vc.vertex(m, x0, y0, z).color(r, g, b, a).texture(0, 1).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(e, 0, 0, 1);
        vc.vertex(m, x1, y0, z).color(r, g, b, a).texture(1, 1).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(e, 0, 0, 1);
        vc.vertex(m, x1, y1, z).color(r, g, b, a).texture(1, 0).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(e, 0, 0, 1);
        vc.vertex(m, x0, y1, z).color(r, g, b, a).texture(0, 0).overlay(OverlayTexture.DEFAULT_UV).light(light).normal(e, 0, 0, 1);
    }

    static class CursorRenderer extends EntityRenderer<CursorEntity> {
        // direção (ângulo) em que a ponta da seta da textura aponta
        static final float TIP_ANGLE = 2.06f;

        CursorRenderer(EntityRendererFactory.Context ctx) { super(ctx); }
        @Override public Identifier getTexture(CursorEntity e) { return CURSOR_TEX; }
        @Override public boolean shouldRender(CursorEntity e, Frustum f, double x, double y, double z) { return true; }

        @Override public void render(CursorEntity e, float yaw, float td, MatrixStack m, VertexConsumerProvider vcp, int light) {
            Quaternionf cam = this.dispatcher.getRotation();

            // --- orientação: a ponta aponta para onde o cursor está indo (no plano da tela) ---
            Vec3d vel = e.getPos().subtract(new Vec3d(e.prevX, e.prevY, e.prevZ));
            if (vel.lengthSquared() > 0.0004) {
                Vector3f v = new Vector3f((float) vel.x, (float) vel.y, (float) vel.z);
                cam.conjugate(new Quaternionf()).transform(v);
                e.angle = lerpAngle(e.angle, (float) Math.atan2(v.y, v.x), 0.25f);
            }

            // --- linhas finas curvas ligando os cursores ---
            Entity other = e.getLink() >= 0 ? e.getWorld().getEntityById(e.getLink()) : null;
            if (other instanceof CursorEntity && other != e) {
                Vec3d d = other.getLerpedPos(td).subtract(e.getLerpedPos(td));
                float len = (float) d.length();
                if (len > 0.05f && len < 48f) {
                    MatrixStack.Entry en = m.peek();
                    VertexConsumer lc = vcp.getBuffer(RenderLayer.getLines());
                    float sag = len * 0.12f * ((e.getId() & 1) == 0 ? 1 : -1);
                    float cx = (float) d.x / 2, cy = (float) d.y / 2 + sag, cz = (float) d.z / 2;
                    float px = 0, py = 0, pz = 0;
                    for (int i = 1; i <= 10; i++) {
                        float t = i / 10f, u = 1 - t;
                        float x = 2 * u * t * cx + t * t * (float) d.x, y = 2 * u * t * cy + t * t * (float) d.y, z = 2 * u * t * cz + t * t * (float) d.z;
                        float dx = x - px, dy = y - py, dz = z - pz, l = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                        if (l > 1e-5f) { dx /= l; dy /= l; dz /= l; }
                        lc.vertex(en, px, py, pz).color(255, 238, 215, 120).normal(en, dx, dy, dz);
                        lc.vertex(en, x, y, z).color(255, 238, 215, 120).normal(en, dx, dy, dz);
                        px = x; py = y; pz = z;
                    }
                }
            }

            m.push();
            m.multiply(cam);

            // --- item em 2D / cubo isométrico junto da ponta ---
            ItemStack held = e.getHeld();
            if (!held.isEmpty()) {
                m.push();
                m.translate(0.17f, 0.12f, 0.01f);
                m.scale(0.3f, 0.3f, 0.05f);
                MinecraftClient.getInstance().getItemRenderer().renderItem(held, ModelTransformationMode.GUI, FULL,
                    OverlayTexture.DEFAULT_UV, m, vcp, e.getWorld(), e.getId());
                m.pop();
            }

            // --- seta (ponta na origem) girada para a direção do movimento ---
            m.multiply(new Quaternionf().rotateZ(e.angle - TIP_ANGLE));
            float s = 0.26f;
            quad(m.peek(), vcp.getBuffer(RenderLayer.getEntityCutoutNoCull(CURSOR_TEX)), 0, -s, s, 0, 0, FULL, e.getColor(), 255);
            m.pop();
        }

        static float lerpAngle(float a, float b, float f) {
            float d = b - a;
            while (d > Math.PI) d -= 2 * Math.PI;
            while (d < -Math.PI) d += 2 * Math.PI;
            return a + d * f;
        }
    }

    static class HoloRenderer extends EntityRenderer<CraftHologramEntity> {
        HoloRenderer(EntityRendererFactory.Context ctx) { super(ctx); }
        @Override public Identifier getTexture(CraftHologramEntity e) { return PANELS[0]; }
        @Override public boolean shouldRender(CraftHologramEntity e, Frustum f, double x, double y, double z) { return true; }

        @Override public void render(CraftHologramEntity e, float yaw, float td, MatrixStack m, VertexConsumerProvider vcp, int light) {
            // caixa branca fina no bloco alvo
            Optional<BlockPos> tp = e.getTarget();
            if (tp.isPresent()) {
                Vec3d o = e.getLerpedPos(td);
                Box box = new Box(tp.get()).offset(-o.x, -o.y, -o.z).expand(0.002);
                WorldRenderer.drawBox(m, vcp.getBuffer(RenderLayer.getLines()), box, 1f, 1f, 1f, 0.75f);
            }

            boolean any = false;
            for (int i = 0; i < 10; i++) if (!e.getSlot(i).isEmpty()) { any = true; break; }
            if (!any) return;
            int mode = Math.max(0, Math.min(2, e.getMode()));
            final float k = PanelLayout.K;
            m.push();
            m.multiply(this.dispatcher.getRotation());
            quad(m.peek(), vcp.getBuffer(RenderLayer.getEntityTranslucent(PANELS[mode])), -48 * k, -28 * k, 48 * k, 28 * k, 0, FULL, 0xFFFFFF, 255);
            for (int i = 0; i < 10; i++) {
                ItemStack s = e.getSlot(i);
                if (s.isEmpty()) continue;
                float[] sp = PanelLayout.slotPos(mode, i);
                m.push();
                m.translate((sp[0] - 48) * k, (28 - sp[1]) * k, 0.01f);
                m.scale(15 * k, 15 * k, 0.01f);
                MinecraftClient.getInstance().getItemRenderer().renderItem(s, ModelTransformationMode.GUI, FULL,
                    OverlayTexture.DEFAULT_UV, m, vcp, e.getWorld(), e.getId());
                m.pop();
            }
            m.pop();
        }
    }
}
