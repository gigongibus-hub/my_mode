package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.CowWheel;
import com.gigongibus.hungrycows.CowWheelPacket;
import com.gigongibus.hungrycows.HungryCow;
import com.gigongibus.hungrycows.ModNetwork;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import org.joml.Matrix4f;

import java.util.List;

/**
 * Колесо дій (Fij, 09.12): кругле, без анімацій, відкривається одним клацанням, закривається Esc. По колу — де погладити,
 * посередині кругла кнопка «Оглянути» (колесо стає списком того, що оглянути; посередині тоді «Назад»).
 */
public class CowWheelScreen extends Screen {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    private static final int OUTER = 92, INNER = 40, CENTER = 34;   // радіуси кільця й середньої кнопки (пікселі інтерфейсу)
    private static final float GAP_DEG = 1.6F;                       // щілина між секторами
    private static final int RING = 0xC8211A15, RING_HOVER = 0xE88A6A3E, CENTER_COL = 0xD8130F0C, CENTER_HOVER = 0xE85E4A2C;
    private static final int EDGE = 0x60E8D9B8;                       // тонка світла обвідка
    private static final int TEXT = 0xFFEFE4CC, TEXT_DIM = 0xFFB8AB90, TITLE = 0xFFF5ECD6;

    private final int cowId;
    private final CowWheel.Part part;
    private boolean lookMode = false;

    private CowWheelScreen(int cowId, CowWheel.Part part) {
        super(Component.literal(part.label));
        this.cowId = cowId;
        this.part = part;
    }

    public static void open(int cowId, CowWheel.Part part) {
        Minecraft.getInstance().setScreen(new CowWheelScreen(cowId, part));
    }

    @Override
    public boolean isPauseScreen() { return false; }

    private HungryCow cow() {
        return Minecraft.getInstance().level != null && Minecraft.getInstance().level.getEntity(cowId) instanceof HungryCow c ? c : null;
    }

    @Override
    public void tick() {
        HungryCow c = cow();
        var p = Minecraft.getInstance().player;
        if (c == null || !c.isAlive() || p == null || p.distanceToSqr(c) > (CowWheel.REACH + 1) * (CowWheel.REACH + 1)) onClose();
    }

    private List<String> labels() {
        if (lookMode) return CowWheel.looks(part).stream().map(l -> l.label).toList();
        return CowWheel.spots(part).stream().map(s -> s.label).toList();
    }

    /** Під мишкою: −1 нічого, −2 середня кнопка, інакше номер сектора */
    private int hovered(double mx, double my) {
        double dx = mx - width / 2.0, dy = my - height / 2.0, r = Math.sqrt(dx * dx + dy * dy);
        if (r <= CENTER) return -2;
        if (r < INNER || r > OUTER) return -1;
        int n = labels().size();
        double a = Math.toDegrees(Math.atan2(dy, dx)) + 90;   // 0 — угорі, за годинниковою
        a = ((a % 360) + 360) % 360;
        return (int) (a / (360.0 / n)) % n;
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        int cx = width / 2, cy = height / 2;
        List<String> labels = labels();
        int n = labels.size(), hov = hovered(mx, my);
        Matrix4f m = g.pose().last().pose();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        float step = 360F / n;
        for (int i = 0; i < n; i++) {
            float a0 = i * step - 90 + GAP_DEG / 2, a1 = (i + 1) * step - 90 - GAP_DEG / 2;
            ring(b, m, cx, cy, INNER, OUTER, a0, a1, i == hov ? RING_HOVER : RING);
            ring(b, m, cx, cy, OUTER - 1.2F, OUTER, a0, a1, EDGE);
            ring(b, m, cx, cy, INNER, INNER + 1.2F, a0, a1, EDGE);
        }
        ring(b, m, cx, cy, 0, CENTER, 0, 360, hov == -2 ? CENTER_HOVER : CENTER_COL);
        ring(b, m, cx, cy, CENTER - 1.2F, CENTER, 0, 360, EDGE);
        BufferUploader.drawWithShader(b.end());
        RenderSystem.enableCull();
        RenderSystem.disableBlend();

        // написи
        for (int i = 0; i < n; i++) {
            double a = Math.toRadians((i + 0.5) * step - 90), r = (INNER + OUTER) / 2.0;
            int tx = cx + (int) Math.round(Math.cos(a) * r), ty = cy + (int) Math.round(Math.sin(a) * r) - 4;
            g.drawCenteredString(font, labels.get(i), tx, ty, i == hov ? TITLE : TEXT);
        }
        g.drawCenteredString(font, lookMode ? "Назад" : "Оглянути", cx, cy - 4, hov == -2 ? TITLE : TEXT_DIM);
        HungryCow c = cow();
        g.drawCenteredString(font, part.label, cx, cy - OUTER - 22, TITLE);
        if (c != null) g.drawCenteredString(font, c.getDisplayName().getString(), cx, cy - OUTER - 11, TEXT_DIM);
    }

    // Сектор кільця трикутниками (кут у градусах від осі x, за годинниковою на екрані)
    private static void ring(BufferBuilder b, Matrix4f m, float cx, float cy, float r0, float r1, float a0, float a1, int col) {
        int segs = Math.max(2, (int) Math.ceil((a1 - a0) / 4));
        float aa = (col >>> 24) / 255F, rr = (col >> 16 & 255) / 255F, gg = (col >> 8 & 255) / 255F, bb = (col & 255) / 255F;
        for (int s = 0; s < segs; s++) {
            double t0 = Math.toRadians(a0 + (a1 - a0) * s / segs), t1 = Math.toRadians(a0 + (a1 - a0) * (s + 1) / segs);
            float x0o = cx + (float) Math.cos(t0) * r1, y0o = cy + (float) Math.sin(t0) * r1;
            float x1o = cx + (float) Math.cos(t1) * r1, y1o = cy + (float) Math.sin(t1) * r1;
            float x0i = cx + (float) Math.cos(t0) * r0, y0i = cy + (float) Math.sin(t0) * r0;
            float x1i = cx + (float) Math.cos(t1) * r0, y1i = cy + (float) Math.sin(t1) * r0;
            b.vertex(m, x0i, y0i, 0).color(rr, gg, bb, aa).endVertex();
            b.vertex(m, x1o, y1o, 0).color(rr, gg, bb, aa).endVertex();
            b.vertex(m, x0o, y0o, 0).color(rr, gg, bb, aa).endVertex();
            b.vertex(m, x0i, y0i, 0).color(rr, gg, bb, aa).endVertex();
            b.vertex(m, x1i, y1i, 0).color(rr, gg, bb, aa).endVertex();
            b.vertex(m, x1o, y1o, 0).color(rr, gg, bb, aa).endVertex();
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button != 0) return super.mouseClicked(mx, my, button);
        int h = hovered(mx, my);
        if (h == -2) { lookMode = !lookMode; return true; }
        if (h < 0) return true;
        int ordinal = lookMode ? CowWheel.looks(part).get(h).ordinal() : CowWheel.spots(part).get(h).ordinal();
        ModNetwork.CHANNEL.sendToServer(new CowWheelPacket.Choose(cowId, lookMode, ordinal));
        return true;
    }
}
