package com.gigongibus.hungrycows.weight;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.WorldClock;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.server.ServerLifecycleHooks;

/** Скільки всього минуло часу, сонця й дощу (один на світ гри) — за цим сохне й мокне деревина (`Moist`). Іде за `/hungrycows speed` */
public final class WoodClock extends SavedData {
    private static final String NAME = HungryCowsMod.MODID + "_wood_clock";

    // ================= ДОЩ (Fij, 2.01: «реалістично») =================
    // Міліметрів за ігрову годину (1000 тіків). Метеорологи (AMS): помірний дощ 2,6–7,6 мм/год, сильний — понад 7,6, злива — від 50. Котел самої гри під дощем
    // наповнюється в середньому на ~2,8 мм за ігрову годину — теж помірний дощ.
    public static final double RAIN_MM = 5;              // звичайний дощ
    public static final double STORM_MM = 30;            // гроза

    private double mm;

    /** Скільки міліметрів дощу випало, відколи світ почато; −1 — у цьому вимірі дощу немає */
    public static double rainMm(ServerLevel level) {
        WoodClock c = level.dimension() == net.minecraft.world.level.Level.OVERWORLD ? get() : null;
        return c == null ? -1 : c.mm;
    }

    long time, sun, rain;
    boolean raining;

    /** null — немає сервера (гра гравця на чужому сервері) */
    static WoodClock get() {
        MinecraftServer s = ServerLifecycleHooks.getCurrentServer();
        ServerLevel l = s == null ? null : s.overworld();
        return l == null ? null : l.getDataStorage().computeIfAbsent(WoodClock::load, WoodClock::new, NAME);
    }

    /** Щотіку у верхньому світі */
    public static void tick(ServerLevel level) {
        if (level.dimension() != net.minecraft.world.level.Level.OVERWORLD) return;
        WoodClock c = get();
        if (c == null) return;
        pass(c, level, WorldClock.speed(level));
        if (level.getGameTime() % 200 == 0) c.setDirty();
    }

    private static void pass(WoodClock c, ServerLevel level, long ticks) {
        c.raining = level.isRaining();
        c.time += ticks;
        if (c.raining) { c.rain += ticks; c.mm += (level.isThundering() ? STORM_MM : RAIN_MM) * ticks / 1000; }
        else if (level.isDay()) c.sun += ticks;
    }

    /** Для тестів і команд: минуло стільки тіків за теперішньої погоди */
    public static void skip(ServerLevel level, long ticks) {
        WoodClock c = get();
        if (c != null) { pass(c, level, ticks); c.setDirty(); }
    }

    private static WoodClock load(CompoundTag t) {
        WoodClock c = new WoodClock();
        c.time = t.getLong("Time");
        c.sun = t.getLong("Sun");
        c.rain = t.getLong("Rain");
        c.mm = t.getDouble("Mm");
        return c;
    }

    @Override
    public CompoundTag save(CompoundTag t) {
        t.putLong("Time", time);
        t.putLong("Sun", sun);
        t.putLong("Rain", rain);
        t.putDouble("Mm", mm);
        return t;
    }
}
