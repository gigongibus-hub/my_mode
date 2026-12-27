package com.gigongibus.hungrycows.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * Кров, що тече по пальцю (Fij, 27.12): патьоки повзуть з рани донизу, по них ідуть хвильки свіжої крові, знизу набухає крапля й
 * відривається. Малюється пікселями в стилі малюнка Fij (червоне з чорною обвідкою). Усі місця — у пікселях малюнка.
 */
final class SplinterBlood {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    static final float CREEP = 7F;                       // патьок повзе донизу (пікс. за с, коли тече звичайно)
    static final float WAVE = 17F, WAVE_EVERY = 1.5F;    // хвилька свіжої крові: швидкість (пікс./с) і як часто (с)
    static final float TUGGED = 1.3F, PULLED = 2.6F;     // тече дужче: скалку тягнуть / щойно витягнули (додається до 1)
    static final float CALMS = 5F;                       // витягнув — за стільки секунд стихає …
    static final float CALM = 0.35F;                     // … до такої частки
    static final float DROP_GROWS = 0.55F, DROP_FULL = 2.6F;  // крапля знизу: на скільки більшає від хвильки, коли відривається (радіус)
    static final int EDGE = 80;                          // нижній край пальця (нижче — крапля висить)
    static final int RED = 0xFFA81F0B, FRESH = 0xFFD23A1E, BLACK = 0xFF000000;
    /** Патьоки: x, звідки, з якого рядка обвідка (вище — ще рана), скільки вже натекло на початку, пауза (с), ширина */
    private static final float[][] STREAMS = {
            { 25, 50, 55, 21, 0, 2 }, { 33, 50, 54, 15, 0.8F, 2 }, { 29, 53, 57, 0, -1, 2 } };   // третій — лише коли витягнули

    /** Відірвалась крапля: звідки й яка */
    interface Falls { void drop(float x, float y, float size); }

    /** Куди зігнуто палець у цій точці */
    interface Bend { float y(float x, float y); }

    private static final class Stream {
        float[] at;
        float end, wait, next, drop;
        boolean open;
        final List<Float> waves = new ArrayList<>();

        /** Патьок не рівний: обтікає складки шкіри */
        int x(int y) {
            float k = (y - at[1]) * 0.21F + at[0];
            return Math.round(at[0] + (float) (Math.sin(k) - Math.sin(at[0])) * Math.min(1, (y - at[1]) / 14F) * 1.3F);
        }
    }

    private final List<Stream> streams = new ArrayList<>();
    private float sincePulled = -1;

    SplinterBlood() {
        for (float[] a : STREAMS) {
            Stream s = new Stream();
            s.at = a;
            s.end = a[1] + a[3];
            s.wait = a[4];
            s.open = a[4] >= 0;
            streams.add(s);
        }
    }

    void pulled() {
        sincePulled = 0;
        for (Stream s : streams) {
            s.open = true;
            s.next = 0;
        }
    }

    void step(float dt, float tug, Falls falls) {
        if (sincePulled >= 0) sincePulled += dt;
        float left = sincePulled < 0 ? 0 : Math.max(0, 1 - sincePulled / CALMS);
        float flow = (sincePulled < 0 ? 1 : CALM + (1 - CALM) * left) + tug * TUGGED + left * PULLED;
        for (Stream s : streams) {
            if (!s.open) continue;
            if (s.wait > 0) { s.wait -= dt; continue; }
            if ((s.next -= dt * flow) <= 0) {
                s.next = WAVE_EVERY;
                s.waves.add(s.at[1]);
            }
            for (int i = s.waves.size() - 1; i >= 0; i--) {
                float w = s.waves.get(i) + WAVE * dt * (0.7F + 0.3F * flow);
                if (w < s.end) { s.waves.set(i, w); continue; }
                s.waves.remove(i);                                    // дійшла до кінця патьоку: або штовхає його далі, або живить краплю
                if (s.end >= EDGE) s.drop += DROP_GROWS;
                else s.end = Math.min(EDGE, s.end + 1.5F);
            }
            s.end = Math.min(EDGE, s.end + CREEP * dt * 0.35F * flow);
            if (s.drop >= DROP_FULL) {
                s.drop = 0.4F;
                falls.drop(s.x(EDGE) + 1, EDGE + 3, 3);
            }
        }
    }

    void draw(Matrix4f m, Bend bend) {
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        for (int pass = 0; pass < 2; pass++) for (Stream s : streams) {      // спершу всі обвідки, тоді все червоне
            if (!s.open || s.wait > 0) continue;
            int end = (int) s.end, from = (int) s.at[1], outline = (int) s.at[2];
            for (int y = from; y <= end; y++) {
                int x = s.x(y), w = (int) s.at[5];
                boolean wave = false;
                for (float v : s.waves) wave |= Math.abs(v - y) < 2;
                boolean head = end < EDGE && end - y < 3 && end - y > 0;         // голова патьоку — товстіша крапля
                int l = head ? 1 : 0, r = wave || head ? 1 : 0;
                if (pass == 0) {
                    if (y >= outline) cell(b, m, bend, x - l - 1, y, w + l + r + 2, BLACK);
                    if (y == end && end < EDGE) cell(b, m, bend, x, y + 1, w, BLACK);
                } else {
                    cell(b, m, bend, x - l, y, w + l + r, RED);
                    if (wave) cell(b, m, bend, x, y, 1, FRESH);
                }
            }
            if (end >= EDGE) hang(b, m, bend, s.x(EDGE) + 1, s.drop, pass);
        }
        BufferUploader.drawWithShader(b.end());
    }

    /** Крапля, що висить під пальцем */
    private static void hang(BufferBuilder b, Matrix4f m, Bend bend, int x, float size, int pass) {
        int r = Math.max(1, Math.round(Math.min(2, size))), tall = 1 + Math.round(size * 1.5F);
        for (int i = 0; i < tall; i++) {
            int half = i == tall - 1 || i == 0 ? 1 : r;
            if (pass == 0) {
                cell(b, m, bend, x - half - 1, EDGE + 1 + i, half * 2 + 2, BLACK);
                if (i == tall - 1) cell(b, m, bend, x - half, EDGE + 2 + i, half * 2, BLACK);
            } else {
                cell(b, m, bend, x - half, EDGE + 1 + i, half * 2, RED);
                if (i == tall / 2 && tall > 2) cell(b, m, bend, x - half, EDGE + 1 + i, 1, FRESH);
            }
        }
    }

    private static void cell(BufferBuilder b, Matrix4f m, Bend bend, int x, int y, int w, int color) {
        float a = bend.y(x, y), c = bend.y(x + w, y), d = bend.y(x, y + 1), e = bend.y(x + w, y + 1);
        b.vertex(m, x, a, 0).color(color).endVertex();
        b.vertex(m, x, d, 0).color(color).endVertex();
        b.vertex(m, x + w, e, 0).color(color).endVertex();
        b.vertex(m, x + w, c, 0).color(color).endVertex();
    }
}
