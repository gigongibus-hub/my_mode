package com.gigongibus.hungrycows;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Вовки виють уночі (записи Fij, 25.12). Справжній дикий вовк виє з того місця, де стоїть; а ще зрідка — далекий вовчий ліс.
 * Зграя виє разом (один звук на зграю). Корови чують і підводять голову (`CowHearing`, звичайний звук — без переляку).
 */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID)
public final class WolfHowl {
    private WolfHowl() {
    }

    // ================= ТАБЛИЦЯ ЧИСЕЛ (ПРОПОЗИЦІЯ) =================
    public static final int NIGHT_FROM = 13000, NIGHT_TO = 22500;   // коли виють
    public static final int EVERY = 1500;                           // у середньому раз на 75 с (було 2,5 хв — Fij, 26.12: «вовків не чую»)
    public static final double PACK_RADIUS = 24;                    // вовки ближче — одна зграя
    public static final int PACK_FROM = 3;                          // від трьох — виють разом
    public static final float VOLUME = 6F;                          // чути за 96 блоків
    // Далекі вовки (Fij, 26.12): справжніх у світі дуже мало, тож уночі виє й ліс, де вовки ВОДЯТЬСЯ, — десь далеко, їх не видно
    public static final int FAR_EVERY = 3000;                       // у середньому раз на 2,5 хв, поки ніч, — 3–4 рази за ніч
    public static final int FAR_CHECK = 100;                        // перевіряти раз на 5 с
    public static final int FAR_MIN = 50, FAR_MAX = 90;             // за скільки блоків від гравця
    public static final int FAR_TRIES = 12;                         // скільки місць довкола оглянути, шукаючи вовчий ліс
    public static final float FAR_VOLUME = 9F;                      // чути за 144 блоки: здалеку тихо, але виразно
    public static final float FAR_PACK = 0.4F;                      // так часто виє ціла зграя

    @SubscribeEvent
    public static void onTick(LivingEvent.LivingTickEvent e) {
        if (!(e.getEntity() instanceof Wolf w) || !(w.level() instanceof ServerLevel level)) return;
        long t = level.getDayTime() % 24000;
        if (t < NIGHT_FROM || t > NIGHT_TO || w.getRandom().nextInt(EVERY) != 0 || !calm(w)) return;
        howl(level, w);
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent e) {
        if (e.phase != TickEvent.Phase.END || !(e.level instanceof ServerLevel level) || level.getGameTime() % FAR_CHECK != 0) return;
        long t = level.getDayTime() % 24000;
        if (level.dimension() != Level.OVERWORLD || t < NIGHT_FROM || t > NIGHT_TO) return;
        for (var p : level.players()) {
            if (level.random.nextInt(FAR_EVERY / FAR_CHECK) != 0) continue;
            BlockPos at = wolfForest(level, p.blockPosition());
            if (at == null) continue;
            level.playSound(null, at, (level.random.nextFloat() < FAR_PACK ? ModSounds.HOWL_PACK : ModSounds.HOWL).get(),
                    SoundSource.NEUTRAL, FAR_VOLUME, 0.92F + level.random.nextFloat() * 0.12F);
            return;                                                  // один раз на всіх гравців
        }
    }

    /** Місце за 50–90 блоків, де у грі водяться вовки (ліс, тайга…); null — довкола таких немає */
    public static BlockPos wolfForest(ServerLevel level, BlockPos me) {
        for (int i = 0; i < FAR_TRIES; i++) {
            double a = level.random.nextDouble() * Math.PI * 2, d = FAR_MIN + level.random.nextDouble() * (FAR_MAX - FAR_MIN);
            BlockPos at = me.offset((int) (Math.cos(a) * d), 0, (int) (Math.sin(a) * d));
            if (!level.isLoaded(at)) continue;
            at = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at);
            for (var s : level.getBiome(at).value().getMobSettings().getMobs(MobCategory.CREATURE).unwrap())
                if (s.type == EntityType.WOLF) return at;
        }
        return null;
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
