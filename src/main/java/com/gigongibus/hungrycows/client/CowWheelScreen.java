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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * Колесо дій (Fij, 09.12): кругле, без анімацій, відкривається одним клацанням, закривається Esc.
 * Середня кругла кнопка перемикає кола по колу: Ласка → Огляд → Догляд → Годування → Ласка… Угорі — назва кола.
 * Догляд: подоїти 25/50/75/100% (від молока у вимені). Годування: що є в інвентарі (іконки); відро — частинами
 * (25/50/75/100% відра), решта — по одній. Немає чим — угорі «Вам нічим …», кола немає.
 */
public class CowWheelScreen extends Screen {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    private static final int OUTER = 92, INNER = 40, CENTER = 34;   // радіуси кільця й середньої кнопки (пікселі інтерфейсу)
    private static final float GAP_DEG = 1.6F;                       // щілина між секторами
    // напівпрозоре (Fij, 10.12: за колесом не видно, що робить корова)
    private static final int RING = 0x7A211A15, RING_HOVER = 0xB08A6A3E, CENTER_COL = 0x96130F0C, CENTER_HOVER = 0xC05E4A2C;
    private static final int EDGE = 0x60E8D9B8;                       // тонка світла обвідка
    private static final int TEXT = 0xFFEFE4CC, TEXT_DIM = 0xFFB8AB90, TITLE = 0xFFF5ECD6;

    private final int cowId;
    private final CowWheel.Part part;
    private final boolean milkable;
    private CowWheel.Mode mode = CowWheel.Mode.CARESS;
    private int liquidSlot = -1;                 // годування: вибране відро — кільце відсотків

    /** Один сектор: напис, предмет (іконка) і що надіслати */
    private record Sector(String label, ItemStack icon, int ordinal, int slot, int pct, boolean liquid) {}

    private CowWheelScreen(int cowId, CowWheel.Part part, boolean milkable) {
        super(Component.literal(part.label));
        this.cowId = cowId;
        this.part = part;
        this.milkable = milkable;
    }

    public static void open(int cowId, CowWheel.Part part, boolean milkable) {
        Minecraft.getInstance().setScreen(new CowWheelScreen(cowId, part, milkable));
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

    private boolean hasMilkContainer() {
        var p = Minecraft.getInstance().player;
        if (p == null) return false;
        for (ItemStack s : p.getInventory().items) {
            if (s.is(Items.BUCKET)) return true;
            if (s.is(com.gigongibus.hungrycows.ModItems.QUALITY_MILK_BUCKET.get()) && CowWheel.fill(s) < 100) return true;
            if (s.is(com.gigongibus.hungrycows.carve.Carving.MUG.get()) && com.gigongibus.hungrycows.carve.MugItem.drink(s).isEmpty()) return true;
        }
        return false;
    }

    /** Що зараз на колі; null — нічого (і чому — у `emptyText`) */
    private String emptyText = null;

    private List<Sector> sectors() {
        List<Sector> l = new ArrayList<>();
        emptyText = null;
        HungryCow c = cow();
        var p = Minecraft.getInstance().player;
        switch (mode) {
            case CARESS -> { for (CowWheel.Spot s : CowWheel.spots(part)) l.add(new Sector(s.label, ItemStack.EMPTY, s.ordinal(), -1, 0, false)); }
            case LOOK -> { for (CowWheel.Look s : CowWheel.looks(part)) l.add(new Sector(s.label, ItemStack.EMPTY, s.ordinal(), -1, 0, false)); }
            case CARE -> {
                if (!milkable) emptyText = "Нема чого доїти";
                else if (!hasMilkContainer()) emptyText = "Вам нічим доїти";
                else for (int pct : CowWheel.PORTIONS) l.add(new Sector("Подоїти " + pct + "%", new ItemStack(Items.MILK_BUCKET), 0, -1, pct, false));
            }
            case FEED -> {
                if (c == null || p == null) break;
                List<CowWheel.FeedOption> opts = CowWheel.feedOptions(p, c);
                if (liquidSlot >= 0) {
                    ItemStack s = p.getInventory().getItem(liquidSlot);
                    if (s.is(Items.WATER_BUCKET) || CowWheel.isMilkBucket(s)) {
                        for (int pct : CowWheel.PORTIONS) if (pct <= CowWheel.fill(s) || pct == 100)
                            l.add(new Sector(Math.min(pct, CowWheel.fill(s)) + "%", s, 0, liquidSlot, pct, false));
                        break;
                    }
                    liquidSlot = -1;
                }
                if (opts.isEmpty()) emptyText = c.isBaby() ? "Вам нічим поїти" : "Вам нічим годувати чи поїти";
                for (CowWheel.FeedOption o : opts) l.add(new Sector(o.stack().getHoverName().getString(), o.stack(), 0, o.slot(), 100, o.liquid()));
            }
        }
        return l;
    }

    /** Під мишкою: −1 нічого, −2 середня кнопка, інакше номер сектора */
    private int hovered(double mx, double my, int n) {
        double dx = mx - width / 2.0, dy = my - height / 2.0, r = Math.sqrt(dx * dx + dy * dy);
        if (r <= CENTER) return -2;
        if (n == 0 || r < INNER || r > OUTER) return -1;
        double a = Math.toDegrees(Math.atan2(dy, dx)) + 90;   // 0 — угорі, за годинниковою
        a = ((a % 360) + 360) % 360;
        return (int) (a / (360.0 / n)) % n;
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        int cx = width / 2, cy = height / 2;
        List<Sector> secs = sectors();
        int n = secs.size(), hov = hovered(mx, my, n);
        Matrix4f m = g.pose().last().pose();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        float step = n == 0 ? 360 : 360F / n;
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

        // сектори: напис або іконка (годування — іконка, назва під мишкою — угорі)
        for (int i = 0; i < n; i++) {
            Sector s = secs.get(i);
            double a = Math.toRadians((i + 0.5) * step - 90), r = (INNER + OUTER) / 2.0;
            int tx = cx + (int) Math.round(Math.cos(a) * r), ty = cy + (int) Math.round(Math.sin(a) * r);
            if (!s.icon.isEmpty()) {
                g.renderItem(s.icon, tx - 8, ty - 12);
                if (mode == CowWheel.Mode.FEED && liquidSlot < 0 && !s.liquid) g.renderItemDecorations(font, s.icon, tx - 8, ty - 12);
                String small = mode == CowWheel.Mode.CARE ? s.pct + "%" : s.liquid ? CowWheel.fill(s.icon) + "%" : liquidSlot >= 0 ? s.label : "";
                if (!small.isEmpty()) g.drawCenteredString(font, small, tx, ty + 6, i == hov ? TITLE : TEXT);
            } else {
                g.drawCenteredString(font, s.label, tx, ty - 4, i == hov ? TITLE : TEXT);
            }
        }
        String center = liquidSlot >= 0 ? "Назад" : mode.next().label;
        g.drawCenteredString(font, center, cx, cy - 4, hov == -2 ? TITLE : TEXT_DIM);

        // угорі: назва кола, корова; під мишкою — що це (годування)
        HungryCow c = cow();
        String title = mode.label + (mode == CowWheel.Mode.CARESS || mode == CowWheel.Mode.LOOK ? " · " + part.label : "");
        g.drawCenteredString(font, title, cx, cy - OUTER - 22, TITLE);
        if (c != null) g.drawCenteredString(font, c.getDisplayName().getString(), cx, cy - OUTER - 11, TEXT_DIM);
        if (emptyText != null && n == 0) g.drawCenteredString(font, emptyText, cx, cy - CENTER - 18, TEXT);
        if (hov >= 0 && hov < n && !secs.get(hov).icon.isEmpty() && mode == CowWheel.Mode.FEED && liquidSlot < 0)
            g.drawCenteredString(font, secs.get(hov).label, cx, cy + OUTER + 6, TITLE);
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
        List<Sector> secs = sectors();
        int h = hovered(mx, my, secs.size());
        if (h == -2) {
            if (liquidSlot >= 0) liquidSlot = -1;
            else mode = mode.next();
            return true;
        }
        if (h < 0 || h >= secs.size()) return true;
        Sector s = secs.get(h);
        if (mode == CowWheel.Mode.FEED && s.liquid && liquidSlot < 0) { liquidSlot = s.slot; return true; }   // відро — вибрати, скільки
        ModNetwork.CHANNEL.sendToServer(new CowWheelPacket.Choose(cowId, mode, s.ordinal, s.slot, s.pct));
        return true;
    }
}
