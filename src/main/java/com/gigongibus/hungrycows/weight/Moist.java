package com.gigongibus.hungrycows.weight;

import com.gigongibus.hungrycows.CowHome;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;

/**
 * Скільки води в деревині (Fij, 28.12): 1 — щойно зрубана чи намокла, 0 — суха. Разом із нею записано, котра тоді була година
 * (`WoodClock`), тож сохне й мокне вона і в скрині, і там, де гравця немає: скільки минуло сонця й дощу, рахується, коли по неї приходять.
 */
public record Moist(float wet, long time, long sun, long rain) {
    // ================= ТАБЛИЦЯ ЧИСЕЛ (ПРОПОЗИЦІЯ) =================
    public static final double DRY_TICKS = 3 * 24000;    // під дахом із мокрої стає сухою за 3 доби (Fij)
    public static final double SUN_FASTER = 2;           // на сонці — у стільки разів швидше
    public static final double RAIN_TICKS = 24000;       // під дощем суха намокає за добу
    public static final double SOAK_TICKS = 12000;       // у воді — за пів доби

    /** Де лежить */
    public enum Place { ROOF, OPEN, WATER }

    public static Moist of(float wet) {
        WoodClock c = WoodClock.get();
        return c == null ? new Moist(wet, 0, 0, 0) : new Moist(wet, c.time, c.sun, c.rain);
    }

    /** Живе чи щойно зрубане дерево */
    public static Moist fresh() {
        return of(1);
    }

    /** Те саме тепер, якщо весь цей час лежало там */
    public Moist now(Place where) {
        WoodClock c = WoodClock.get();
        if (c == null || c.time <= time) return this;        // гра гравця на чужому сервері: годинника немає
        double dt = c.time - time, ds = c.sun - sun, dr = c.rain - rain, w = wet;
        switch (where) {
            case WATER -> w += dt / SOAK_TICKS;
            case ROOF -> w -= dt / DRY_TICKS;
            default -> {
                double dry = (dt - dr + ds * (SUN_FASTER - 1)) / DRY_TICKS, soak = dr / RAIN_TICKS;
                w = c.raining ? Math.min(1, Math.max(0, w - dry) + soak) : Math.max(0, Math.min(1, w + soak) - dry);
            }
        }
        return new Moist((float) Math.max(0, Math.min(1, w)), c.time, c.sun, c.rain);
    }

    public static Moist now(Moist m, Place where) {
        return m == null ? fresh() : m.now(where);
    }

    /** Що там довкола: вода, дах чи відкрите небо */
    public static Place at(Level level, BlockPos pos) {
        if (level.getFluidState(pos).is(FluidTags.WATER)) return Place.WATER;
        return !level.dimensionType().hasSkyLight() || CowHome.hasRoof(level, pos) ? Place.ROOF : Place.OPEN;
    }

    /** Склали разом a (na штук) і b (nb) — волога порівну */
    public static Moist mix(Moist a, double na, Moist b, double nb) {
        Moist x = now(a, Place.ROOF), y = now(b, Place.ROOF);
        return of((float) ((x.wet * na + y.wet * nb) / Math.max(1e-6, na + nb)));
    }

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putFloat("W", wet);
        t.putLong("T", time);
        t.putLong("S", sun);
        t.putLong("R", rain);
        return t;
    }

    public static Moist load(CompoundTag t) {
        return t.contains("W") ? new Moist(t.getFloat("W"), t.getLong("T"), t.getLong("S"), t.getLong("R")) : null;
    }
}
