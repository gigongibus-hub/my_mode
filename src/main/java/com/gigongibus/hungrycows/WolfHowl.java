package com.gigongibus.hungrycows;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Вовки виють уночі (записи Fij, 25.12). Виє лише СПРАВЖНІЙ дикий вовк, з того місця, де стоїть: чутно виття — вовки десь там.
 * Зграя виє разом (один звук на зграю). Корови чують і підводять голову (`CowHearing`, звичайний звук — без переляку).
 */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID)
public final class WolfHowl {
    private WolfHowl() {
    }

    // ================= ТАБЛИЦЯ ЧИСЕЛ (ПРОПОЗИЦІЯ) =================
    public static final int NIGHT_FROM = 13000, NIGHT_TO = 22500;   // коли виють
    public static final int EVERY = 3000;                           // у середньому раз на 2,5 хв
    public static final double PACK_RADIUS = 24;                    // вовки ближче — одна зграя
    public static final int PACK_FROM = 3;                          // від трьох — виють разом
    public static final float VOLUME = 4F;                          // чути за 64 блоки

    @SubscribeEvent
    public static void onTick(LivingEvent.LivingTickEvent e) {
        if (!(e.getEntity() instanceof Wolf w) || !(w.level() instanceof ServerLevel level)) return;
        long t = level.getDayTime() % 24000;
        if (t < NIGHT_FROM || t > NIGHT_TO || w.getRandom().nextInt(EVERY) != 0 || !calm(w)) return;
        howl(level, w);
    }

    /** Дикий, дорослий і нічим не зайнятий */
    private static boolean calm(Wolf w) {
        return w.isAlive() && !w.isTame() && !w.isBaby() && w.getTarget() == null && !w.isInWater();
    }

    /** Виє зграя цього вовка; за всіх — один (найменший номер), інакше велика зграя вила б без упину. Повертає, скільки їх, 0 — мовчить */
    public static int howl(ServerLevel level, Wolf w) {
        var pack = level.getEntitiesOfClass(Wolf.class, w.getBoundingBox().inflate(PACK_RADIUS), WolfHowl::calm);
        for (Wolf other : pack) if (other.getId() < w.getId()) return 0;
        level.playSound(null, w.getX(), w.getEyeY(), w.getZ(), (pack.size() >= PACK_FROM ? ModSounds.HOWL_PACK : ModSounds.HOWL).get(),
                SoundSource.NEUTRAL, VOLUME, 0.95F + w.getRandom().nextFloat() * 0.1F);
        return pack.size();
    }
}
