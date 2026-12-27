package com.gigongibus.hungrycows.axe;

/**
 * Скалка в пальці: як вона сидить, тягнеться й вислизає (міні-гра Fij, 27.12). Чиста математика, без гри, — щоб перевіряв тест.
 * Усі місця — у пікселях малюнка Fij (виріз 168 × 86: x — від кінчика пальця праворуч, y — донизу).
 */
public final class SplinterSim {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final float WOUND_X = 28.5F, WOUND_Y = 43F;     // де скалка заходить у палець
    public static final float WIDTH = 168F;                       // довжина пальця (правий край малюнка нерухомий)
    public static final float LONG = 17F;                         // скільки скалки сидить у пальці
    public static final float TOP = 40F;                          // скільки стирчить
    public static final float GRAB = 9F;                          // узятись можна не далі стількох пікс. від середини скалки
    public static final float HOLDS = 4F;                         // слабший натяг скалку не зрушує (пікс. натягу)
    public static final float RATE = 0.62F;                       // пікс. за секунду на кожен піксель натягу
    public static final float[] SNAG = { 4.5F, 10.5F };           // зазублини: тут скалка чіпляється …
    public static final float SNAG_HOLDS = 12F, SNAG_LONG = 1.2F; // … і треба потягнути дужче (натяг; скільки пікс. вона чіпляється)
    public static final float LAST = 13F, LAST_FASTER = 2.2F;     // самий кінчик іде легше
    public static final float SLIP = 25F;                         // смикнув дужче — вислизнула з пальців
    public static final float SLIP_SIDE = 34F;                    // відвів мишку вбік далі — теж
    public static final float SLIP_BACK = 3F;                     // вислизнула — сідає назад на стільки
    public static final float LEAN = 0.5F;                        // найбільший нахил скалки (рад)
    public static final float FOLLOW = 0.32F, SKIN = 0.28F;       // за натягом тягнеться весь палець / шкіра довкола рани
    public static final float SPRING = 130F, DAMP = 9F;           // палець пружинить
    public static final float TWITCH = 95F, POP = 150F;           // здригається: вислизнула / витягнув
    public static final float GRAVITY = 260F;                     // вийнята скалка падає
    public static final float THROW_MAX = 700F, HAND = 25F;       // кинути можна не швидше (пікс./с); швидкість руки — згладжена (1/с)

    public float out;                    // на скільки вже вийшла
    public float lean;                   // нахил (рад; + праворуч)
    public float bend, bendV;            // кінчик пальця вище (−) / нижче (+)
    public float tug;                    // натяг зараз
    public boolean held, free;
    public float x = WOUND_X, y = WOUND_Y;   // де зараз місце скалки, що було врівень зі шкірою
    private float vx, vy, gripX, gripY;
    /** Що сталось за крок: вислизнула / витягнув / зрушила */
    public boolean slipped, popped, moved;

    /** Зсув точки пальця вниз (−: угору) */
    public float shift(float px, float py) {
        float s = 1 - px / WIDTH, k = (px - WOUND_X) / 13F;
        float skin = Math.max(0, Math.min(1, 1 - (py - WOUND_Y) / 30F));
        return bend * s * s - tug * SKIN * (float) Math.exp(-k * k) * skin;
    }

    public float woundY() {
        return WOUND_Y + shift(WOUND_X, WOUND_Y);
    }

    /** Точка екрана в системі скалки: {вбік, уздовж (− — угору)} */
    private float[] local(float mx, float my) {
        float dx = mx - x, dy = my - y, c = (float) Math.cos(lean), s = (float) Math.sin(lean);
        return new float[]{ dx * c + dy * s, -dx * s + dy * c };
    }

    public boolean over(float mx, float my) {
        float[] l = local(mx, my);
        return Math.abs(l[0]) <= GRAB && l[1] >= -TOP - 3 && l[1] <= (free ? LONG : 2 - out);
    }

    /** Узявся мишкою */
    public boolean grab(float mx, float my) {
        if (!over(mx, my)) return false;
        float[] l = local(mx, my);
        gripX = l[0];
        gripY = l[1];
        return held = true;
    }

    public void release() {
        held = false;
    }

    public float speed() { return (float) Math.hypot(vx, vy); }

    public void step(float dt, float mx, float my) {
        slipped = popped = moved = false;
        if (free) {
            loose(dt, mx, my);
        } else {
            float want = 0, lx = 0;
            if (held) {
                float c = (float) Math.cos(lean), s = (float) Math.sin(lean);
                float hx = x + gripX * c - gripY * s, hy = y + gripX * s + gripY * c;
                want = Math.max(0, (mx - hx) * s - (my - hy) * c);            // уздовж скалки, назовні
                lx = mx - gripX - WOUND_X;
                if (want > SLIP || Math.abs(lx) > SLIP_SIDE) {
                    held = false;
                    slipped = true;
                    want = 0;
                    out = Math.max(0, out - SLIP_BACK);
                    bendV += TWITCH;
                }
            }
            tug += (want - tug) * (1 - (float) Math.exp(-dt * 14));
            float to = held ? Math.max(-LEAN, Math.min(LEAN, (float) Math.atan2(lx, Math.max(8, -gripY + out)))) : 0;
            lean += (to - lean) * (1 - (float) Math.exp(-dt * 10));
            float hold = HOLDS;
            for (float g : SNAG) if (out >= g && out < g + SNAG_LONG) hold = SNAG_HOLDS;
            if (held && tug > hold) {
                out += (tug - HOLDS) * RATE * (out > LAST ? LAST_FASTER : 1) * dt;
                moved = true;
            }
        }
        // палець: пружина, що йде за натягом
        bendV += ((-(free ? 0 : tug) * FOLLOW - bend) * SPRING - bendV * DAMP) * dt;
        bend += bendV * dt;
        if (free) {
            tug *= (float) Math.exp(-dt * 20);
            return;
        }
        x = WOUND_X + (float) Math.sin(lean) * out;
        y = woundY() - (float) Math.cos(lean) * out;
        if (out >= LONG) {
            free = popped = true;
            vx = vy = 0;
            bendV += POP;
        }
    }

    /** Вийнята: у пальцях — іде за мишкою й гойдається, відпустив — падає */
    private void loose(float dt, float mx, float my) {
        float ox = x, oy = y;
        if (held) {
            float c = (float) Math.cos(lean), s = (float) Math.sin(lean), k = 1 - (float) Math.exp(-dt * 16);
            x += (mx - gripX * c + gripY * s - x) * k;
            y += (my - gripX * s - gripY * c - y) * k;
            float h = 1 - (float) Math.exp(-dt * HAND);               // мишка йде ривками — швидкість кидка середня
            vx += (Math.max(-THROW_MAX, Math.min(THROW_MAX, (x - ox) / dt)) - vx) * h;
            vy += (Math.max(-THROW_MAX, Math.min(THROW_MAX, (y - oy) / dt)) - vy) * h;
            float to = Math.max(-0.8F, Math.min(0.8F, vx * 0.006F));
            lean += (to - lean) * (1 - (float) Math.exp(-dt * 8));
        } else {
            vy += GRAVITY * dt;
            x += vx * dt;
            y += vy * dt;
            lean += (0.8F + vx * 0.02F) * dt;
        }
    }
}
