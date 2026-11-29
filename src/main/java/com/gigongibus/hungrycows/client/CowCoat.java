package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCow;
import com.gigongibus.hungrycows.HungryCowsMod;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * МАСТІ ПОРОДИ «Древенська-степова» (Fij, 28.11: «трохи міняти текстури, щоб були по стилю такі самі, але відрізнялись деталями;
 * порода — коричнево-темна шерсть, у самця світла смуга на спині, у самок її менше видно»). Лише в грі гравця.
 * Текстура кожної корови малюється з текстури Fij (`cow_model.png` / `bull.png`) — нічого не перемальовується, лише підфарбовується:
 *  - ВІДТІНОК — ген масті (0 — рудувато-світліша, 100 — темніша, майже чорно-бура); теля успадковує ген, тож і відтінок;
 *  - СВІТЛА СМУГА вздовж спини (холка → шия → круп): бик — яскрава, корова — ледь помітна; ширина й яскравість — свої в кожної;
 *  - ПІДПАЛИНИ — ген візерунка: світліші рудуваті морда, кільце довкола очей, низ ніг, черево; ПЛЯМИ — кілька ледь світліших чи
 *    темніших плям на боках (своє розташування в кожної);
 *  - СИВИНА — стара (з 85% життя): сиві волоски на морді й довкола очей, що старша, то більше.
 * Однакові за виглядом корови ділять текстуру (ключ — числа вигляду), різні — мають свою (~64 КБ).
 */
public final class CowCoat {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final float SHADE_LIGHT = 1.22F;     // ген масті 0 — шерсть світліша на 22% (і трохи рудіша) …
    public static final float SHADE_DARK = 0.80F;      // … 100 — темніша на 20%
    public static final float WARM = 0.10F;            // світліша — тепліша (рудіша) на 10%
    public static final int[] STRIPE_COLOR = { 0xB8, 0x86, 0x52 };   // смуга — світла солом'яно-бура
    public static final float BULL_STRIPE_MIN = 0.45F, BULL_STRIPE_MAX = 0.75F;   // бик: смуга яскрава …
    public static final float COW_STRIPE_MIN = 0.06F, COW_STRIPE_MAX = 0.22F;     // … корова — ледь помітна
    public static final int STRIPE_W_MIN = 1, STRIPE_W_MAX = 3;      // ширина смуги в корови (пікс. текстури; бик +1)
    public static final int[] TAN_COLOR = { 0x8E, 0x5A, 0x2E };      // підпалини — рудувато-бурі
    public static final float TAN_MAX = 0.55F;         // ген візерунка 100 — підпалини на 55% до рудого
    public static final int SPOTS_MAX = 4;             // плям на боках 0–4 …
    public static final float SPOT_STRENGTH = 0.13F;   // … кожна світліша чи темніша до 13%
    public static final int[] GREY_COLOR = { 0x9C, 0x97, 0x92 };     // сивина
    public static final float GREY_CHANCE = 0.12F;     // кожен рівень сивини (1–3) — ще 12% волосків на морді й довкола очей сиві

    private CowCoat() {}

    // Кубики моделей (box UV): u, v, розмір по x, y, z (з geo-файлів Fij)
    private static final int[][] COW_BODY = { { 0, 0, 16, 15, 18 }, { 0, 33, 18, 15, 16 } };
    private static final int[] COW_NECK = { 1, 65, 14, 13, 7 }, COW_HEAD = { 45, 65, 8, 8, 9 }, COW_NOSE = { 19, 86, 6, 4, 2 };
    private static final int[][] COW_SHINS = { { 68, 7, 5, 7, 5 }, { 68, 26, 5, 7, 5 }, { 68, 45, 5, 7, 5 }, { 80, 64, 5, 7, 5 } };
    private static final int[][] BULL_BODY = { { 0, 0, 20, 16, 19 }, { 0, 35, 20, 18, 16 } };
    private static final int[] BULL_NECK = { 0, 69, 14, 14, 9 }, BULL_HEAD = { 49, 72, 10, 10, 10 }, BULL_NOSE = { 72, 54, 6, 5, 3 };
    private static final int[][] BULL_SHINS = { { 92, 44, 5, 6, 5 }, { 92, 26, 5, 6, 5 }, { 78, 7, 5, 7, 5 }, { 72, 42, 5, 7, 5 } };

    private static final Map<String, ResourceLocation> CACHE = new HashMap<>();
    private static final Map<ResourceLocation, NativeImage> BASE = new HashMap<>();
    private static int made = 0;
    static final String DUMP = System.getenv("HC_COAT_DUMP");

    /** Текстура саме цієї корови (base — текстура Fij для її моделі) */
    public static ResourceLocation texture(HungryCow cow, boolean bullModel, ResourceLocation base) {
        int looks = cow.looks();
        int color = looks & 0x7F, pattern = (looks >> 7) & 0x7F, grey = (looks >> 14) & 3;
        int seed = (int) ((cow.getUUID().getLeastSignificantBits() ^ cow.getUUID().getMostSignificantBits()) & 0x7FFFFFFF) % 32;
        boolean male = ((looks >> 16) & 1) != 0;   // самець (теля-бичок — смуга трохи помітніша, ніж у корови)
        // числа вигляду, округлені: відтінок по 5, підпалини по 10 — однакові на око корови ділять текстуру
        String key = base.getPath() + "_" + (bullModel ? "b" : male ? "m" : "f") + "_" + color / 5 + "_" + pattern / 10 + "_" + grey + "_" + seed;
        ResourceLocation rl = CACHE.get(key);
        if (rl != null) return rl;
        NativeImage src = base(base);
        if (src == null) return base;
        NativeImage img = new NativeImage(src.getWidth(), src.getHeight(), true);
        img.copyFrom(src);
        paint(img, bullModel, male, (color / 5) * 5 + 2, (pattern / 10) * 10 + 5, grey, seed);
        if (DUMP != null) {   // налагодження: зберегти текстуру у файл (змінна середовища HC_COAT_DUMP = тека)
            try { java.nio.file.Files.createDirectories(java.nio.file.Path.of(DUMP)); img.writeToFile(java.nio.file.Path.of(DUMP, key.replace('/', '_') + ".png")); }
            catch (Exception ignored) {}
        }
        rl = new ResourceLocation(HungryCowsMod.MODID, "coat/" + (made++));
        Minecraft.getInstance().getTextureManager().register(rl, new DynamicTexture(img));
        CACHE.put(key, rl);
        return rl;
    }

    private static NativeImage base(ResourceLocation base) {
        return BASE.computeIfAbsent(base, b -> {
            try (InputStream in = Minecraft.getInstance().getResourceManager().getResourceOrThrow(b).open()) {
                return NativeImage.read(in);
            } catch (Exception e) {
                return null;
            }
        });
    }

    // ---------- малювання ----------

    static void paint(NativeImage img, boolean bull, boolean male, int color, int pattern, int grey, int seed) {
        Random r = new Random(seed * 7919L + 17);
        int[][] body = bull ? BULL_BODY : COW_BODY;
        int[] neck = bull ? BULL_NECK : COW_NECK, head = bull ? BULL_HEAD : COW_HEAD, nose = bull ? BULL_NOSE : COW_NOSE;
        int[][] shins = bull ? BULL_SHINS : COW_SHINS;
        // 1) відтінок — уся шерсть
        float t = color / 100F;
        float k = SHADE_LIGHT + (SHADE_DARK - SHADE_LIGHT) * t;
        float warm = WARM * (1 - t) - WARM * 0.5F * t;
        for (int y = 0; y < img.getHeight(); y++) for (int x = 0; x < img.getWidth(); x++) {
            int c = img.getPixelRGBA(x, y);
            if (!fur(c)) continue;
            int rr = c & 0xFF, gg = (c >> 8) & 0xFF, bb = (c >> 16) & 0xFF;
            set(img, x, y, rr * k * (1 + warm), gg * k, bb * k * (1 - warm));
        }
        // 2) плями на боках: кілька ледь світліших/темніших плям (свої в кожної)
        int spots = r.nextInt(SPOTS_MAX + 1);
        for (int i = 0; i < spots; i++) {
            int[] c = body[r.nextInt(body.length)];
            int sx = c[0], sy = c[1] + c[4], w = 2 * c[4] + 2 * c[2], h = c[3];   // смуга боків кубика
            int cx = sx + r.nextInt(w), cy = sy + 2 + r.nextInt(Math.max(1, h - 4));
            float rad = 1.5F + r.nextFloat() * 2F;
            float s = (r.nextBoolean() ? 1 : -1) * SPOT_STRENGTH * (0.5F + 0.5F * r.nextFloat());
            for (int y = (int) (cy - rad); y <= cy + rad; y++) for (int x = (int) (cx - rad); x <= cx + rad; x++) {
                if (x < sx || x >= sx + w || y < sy || y >= sy + h) continue;
                double d = Math.hypot(x - cx, y - cy) / rad;
                if (d > 1 || r.nextFloat() < 0.15F) continue;
                scale(img, x, y, 1 + s * (float) (1 - d * 0.6));
            }
        }
        // 3) світла смуга вздовж спини: верх тулуба (обох половин) і шиї, посередині
        float strength = bull ? lerp(BULL_STRIPE_MIN, BULL_STRIPE_MAX, r.nextFloat())
                : lerp(COW_STRIPE_MIN, COW_STRIPE_MAX, r.nextFloat()) * (male ? 1.6F : 1);
        int width = STRIPE_W_MIN + r.nextInt(STRIPE_W_MAX - STRIPE_W_MIN + 1) + (bull ? 1 : 0);
        for (int[] c : new int[][] { body[0], body[1], neck }) {
            int u0 = c[0] + c[4], v0 = c[1], sx = c[2], sz = c[4];
            float mid = u0 + sx / 2F - 0.5F;
            for (int v = v0; v < v0 + sz; v++) for (int u = u0; u < u0 + sx; u++) {
                float d = Math.abs(u - mid) - width / 2F + 0.5F;
                float a = d <= 0 ? 1 : d < 1 ? 0.45F : 0;   // м'який край
                if (a > 0) blend(img, u, v, STRIPE_COLOR, strength * a * (0.85F + 0.3F * r.nextFloat()));
            }
        }
        // 4) підпалини (ген візерунка): морда (низ голови, ніс), кільце довкола очей, низ ніг, черево
        float tan = TAN_MAX * pattern / 100F;
        if (tan > 0.02F) {
            int hu = head[0], hv = head[1], hx = head[2], hy = head[3], hz = head[4];
            for (int v = hv + hz; v < hv + hz + hy; v++) {   // боки голови: нижня половина рудіша, що нижче — то більше
                float f = (v - (hv + hz + hy / 2F)) / (hy / 2F);
                if (f <= 0) continue;
                for (int u = hu; u < hu + 2 * hz + 2 * hx; u++) blend(img, u, v, TAN_COLOR, tan * f);
            }
            for (int u = hu + hz + hx; u < hu + hz + 2 * hx; u++) for (int v = hv; v < hv + hz; v++) blend(img, u, v, TAN_COLOR, tan * 0.8F);   // підборіддя
            int fy = hv + hz;                                 // лице: кільце довкола очей (рядки біля очей)
            for (int v = fy + 2; v <= fy + 4 && v < fy + hy; v++) for (int u = hu + hz; u < hu + hz + hx; u++) blend(img, u, v, TAN_COLOR, tan * 0.55F);
            for (int u = nose[0]; u < nose[0] + 2 * nose[4] + 2 * nose[2]; u++) for (int v = nose[1]; v < nose[1] + nose[4] + nose[3]; v++)
                blend(img, u, v, TAN_COLOR, tan);
            for (int[] c : shins) {                           // низ ніг: що нижче — то рудіше
                for (int v = c[1] + c[4]; v < c[1] + c[4] + c[3]; v++) {
                    float f = (v - c[1] - c[4] + 1) / (float) c[3];
                    for (int u = c[0]; u < c[0] + 2 * c[4] + 2 * c[2]; u++) blend(img, u, v, TAN_COLOR, tan * f);
                }
            }
            for (int[] c : body) {                            // черево (низ тулуба)
                int u0 = c[0] + c[4] + c[2];
                for (int v = c[1]; v < c[1] + c[4]; v++) for (int u = u0; u < u0 + c[2]; u++) blend(img, u, v, TAN_COLOR, tan * 0.5F);
            }
        }
        // 5) сивина: стара — сиві волоски на морді й довкола очей
        if (grey > 0) {
            float p = GREY_CHANCE * grey;
            int hu = head[0], hv = head[1], hx = head[2], hy = head[3], hz = head[4];
            for (int v = hv + hz; v < hv + hz + hy; v++) for (int u = hu; u < hu + 2 * hz + 2 * hx; u++) {
                boolean face = u >= hu + hz && u < hu + hz + hx;   // лице — більше
                if (r.nextFloat() < p * (face ? 1 : 0.5F)) blend(img, u, v, GREY_COLOR, 0.35F + 0.25F * r.nextFloat());
            }
            for (int u = nose[0]; u < nose[0] + 2 * nose[4] + 2 * nose[2]; u++) for (int v = nose[1]; v < nose[1] + nose[4] + nose[3]; v++)
                if (r.nextFloat() < p) blend(img, u, v, GREY_COLOR, 0.6F);
        }
    }

    /** Чи це шерсть (бура): не прозоре, не рожеве (вим'я, ніс), не сіро-чорне (копита), не біле (очі) */
    static boolean fur(int c) {
        int a = c >>> 24, r = c & 0xFF, g = (c >> 8) & 0xFF, b = (c >> 16) & 0xFF;
        if (a < 200) return false;
        if (r > 150) return false;                     // рожеве, світле
        return r > b + 6 && r >= g;                    // бурі відтінки
    }

    private static void set(NativeImage img, int x, int y, float r, float g, float b) {
        int c = img.getPixelRGBA(x, y);
        int ri = clamp(r), gi = clamp(g), bi = clamp(b);
        img.setPixelRGBA(x, y, (c & 0xFF000000) | bi << 16 | gi << 8 | ri);
    }

    private static void scale(NativeImage img, int x, int y, float k) {
        if (x < 0 || y < 0 || x >= img.getWidth() || y >= img.getHeight()) return;
        int c = img.getPixelRGBA(x, y);
        if (!fur(c)) return;
        set(img, x, y, (c & 0xFF) * k, ((c >> 8) & 0xFF) * k, ((c >> 16) & 0xFF) * k);
    }

    private static void blend(NativeImage img, int x, int y, int[] to, float a) {
        if (x < 0 || y < 0 || x >= img.getWidth() || y >= img.getHeight() || a <= 0) return;
        int c = img.getPixelRGBA(x, y);
        if (!fur(c)) return;
        a = Math.min(1, a);
        // зберегти малюнок шерсті Fij: колір іде до потрібного, але темніші/світліші пікселі лишаються темнішими/світлішими
        int r = c & 0xFF, g = (c >> 8) & 0xFF, b = (c >> 16) & 0xFF;
        float lum = (r + g + b) / 3F / 45F;   // ~45 — середня яскравість шерсті Fij
        lum = Math.max(0.6F, Math.min(1.4F, lum));
        set(img, x, y, r + (to[0] * lum - r) * a, g + (to[1] * lum - g) * a, b + (to[2] * lum - b) * a);
    }

    private static int clamp(float v) {
        return Math.max(0, Math.min(255, Math.round(v)));
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
