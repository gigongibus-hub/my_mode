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

/**
 * ВАРІАНТИ ШКУРИ (Fij, 29.11): Fij намалював 8 текстур породи, кожна ледь інша (`textures/entity/cow_coats/coat_0..7.png`,
 * з `models_todo/cow/coats/` через `tools/make_cow_model.py`; coat_0 — основна). Кожна корова — СУМІШ цих 8 текстур:
 *  - частки — від генів масті й візерунка (дві точки 0–100): кожна текстура «стоїть» у своїй точці, ближча — більша частка;
 *    теля має гени між батьками, тож і шкуру — щось середнє між ними;
 *  - «яскравість» (coatBoost, корова з яйця / дика — ×1,5…×3, теля — середнє батьків) підсилює різницю від основної текстури.
 * Нових кольорів код не вигадує: кожен піксель — суміш пікселів Fij (лише посилена різниця). Однакові на око корови ділять
 * текстуру (гени по 4, яскравість по 0,1). Лише в грі гравця.
 */
public final class CowCoatMix {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final int COATS = 8;               // скільки текстур Fij (coat_0 — основна, посередині)
    public static final float RING = 38F;            // інші 7 стоять по колу з радіусом 38 довкола середини (50, 50)
    public static final float SPREAD = 16F;          // наскільки «розмита» частка кожної: менше — корови ближчі до одного варіанта
    public static final int GENE_STEP = 4;           // гени округлюються до 4 (однакові на око корови ділять текстуру)

    private CowCoatMix() {}

    private static final Map<Integer, ResourceLocation> CACHE = new HashMap<>();
    private static NativeImage[] coats;
    private static boolean failed = false;

    /** Текстура цієї корови (fallback — основна текстура моделі) */
    public static ResourceLocation texture(HungryCow cow, ResourceLocation fallback) {
        return texture(cow.coatMix(), fallback);
    }

    /** Те саме за числом суміші (`HungryCow.coatMix`; відірвані частини — `SeveredPartEntity`) */
    public static ResourceLocation texture(int mix, ResourceLocation fallback) {
        int color = (mix & 0x7F) / GENE_STEP, pattern = ((mix >> 7) & 0x7F) / GENE_STEP, boost = (mix >> 14) & 0x1F;
        int key = color | pattern << 8 | boost << 16;
        ResourceLocation rl = CACHE.get(key);
        if (rl != null) return rl;
        if (!load()) return fallback;
        NativeImage img = paint(color * GENE_STEP + GENE_STEP / 2F, pattern * GENE_STEP + GENE_STEP / 2F, boost / 10F);
        rl = new ResourceLocation(HungryCowsMod.MODID, "coat_mix/" + Integer.toHexString(key));
        Minecraft.getInstance().getTextureManager().register(rl, new DynamicTexture(img));
        CACHE.put(key, rl);
        return rl;
    }

    private static boolean load() {
        if (coats != null) return true;
        if (failed) return false;
        NativeImage[] out = new NativeImage[COATS];
        for (int i = 0; i < COATS; i++) {
            ResourceLocation rl = new ResourceLocation(HungryCowsMod.MODID, "textures/entity/cow_coats/coat_" + i + ".png");
            try (InputStream in = Minecraft.getInstance().getResourceManager().getResourceOrThrow(rl).open()) {
                out[i] = NativeImage.read(in);
            } catch (Exception e) {
                failed = true;
                return false;
            }
        }
        coats = out;
        return true;
    }

    /** Де стоїть текстура i у «просторі генів» (масть, візерунок): 0 — посередині, решта по колу */
    static float[] place(int i) {
        if (i == 0) return new float[] { 50, 50 };
        double a = 2 * Math.PI * (i - 1) / (COATS - 1);
        return new float[] { 50 + RING * (float) Math.cos(a), 50 + RING * (float) Math.sin(a) };
    }

    /** Частки 8 текстур для генів (сума 1) */
    public static float[] weights(float color, float pattern) {
        float[] w = new float[COATS];
        float sum = 0;
        for (int i = 0; i < COATS; i++) {
            float[] p = place(i);
            float d2 = (color - p[0]) * (color - p[0]) + (pattern - p[1]) * (pattern - p[1]);
            w[i] = (float) Math.exp(-d2 / (2 * SPREAD * SPREAD));
            sum += w[i];
        }
        for (int i = 0; i < COATS; i++) w[i] = sum > 0 ? w[i] / sum : (i == 0 ? 1 : 0);
        return w;
    }

    static NativeImage paint(float color, float pattern, float boost) {
        float[] w = weights(color, pattern);
        NativeImage base = coats[0];
        NativeImage img = new NativeImage(base.getWidth(), base.getHeight(), true);
        img.copyFrom(base);
        for (int y = 0; y < base.getHeight(); y++) {
            for (int x = 0; x < base.getWidth(); x++) {
                int b = base.getPixelRGBA(x, y);
                if ((b >>> 24) == 0) continue;
                float r = 0, g = 0, bl = 0;
                for (int i = 0; i < COATS; i++) {
                    int c = coats[i].getPixelRGBA(x, y);
                    r += w[i] * (c & 0xFF);
                    g += w[i] * ((c >> 8) & 0xFF);
                    bl += w[i] * ((c >> 16) & 0xFF);
                }
                // різниця від основної — підсилена «яскравістю»
                float br = b & 0xFF, bg = (b >> 8) & 0xFF, bb = (b >> 16) & 0xFF;
                int nr = clamp(br + (r - br) * boost), ng = clamp(bg + (g - bg) * boost), nb = clamp(bb + (bl - bb) * boost);
                img.setPixelRGBA(x, y, (b & 0xFF000000) | nb << 16 | ng << 8 | nr);
            }
        }
        return img;
    }

    private static int clamp(float v) {
        return Math.max(0, Math.min(255, Math.round(v)));
    }
}
