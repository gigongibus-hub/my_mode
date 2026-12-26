package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModSounds;
import com.gigongibus.hungrycows.NatureSpots;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;

/**
 * Звуки природи (записи Fij, 25–26.12). Птахи живуть у кронах деяких справжніх дерев (`NatureSpots`) і співають саме звідти: зрубав дерево —
 * замовкли. Цвіркуни вночі — у траві. Часом зграя пролітає десь у небі над гравцем: звук справді рухається, самих птахів не видно.
 * Лише в грі гравця; гучність — повзунок «Оточення» в налаштуваннях.
 */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID, value = Dist.CLIENT)
public final class NatureSounds {
    private NatureSounds() {
    }

    // ================= ТАБЛИЦЯ ЧИСЕЛ (ПРОПОЗИЦІЯ) =================
    public static final int DAWN_FROM = 22800, DAWN_TO = 2500;      // світанок і ранок: птахи прокидаються, співають часто
    public static final int DAY_TO = 12200;                         // далі день — зрідка, а ввечері замовкають
    public static final int DAWN_EVERY = 500, DAY_EVERY = 1200;     // пауза між піснями ОДНОГО дерева: у середньому 25 с на світанку, 1 хв удень
    public static final int SONG_GAP = 50;                          // між піснями різних дерев щонайменше 2,5 с
    public static final int RADIUS = 24, HEIGHT = 30;               // де шукаємо дерева довкола гравця
    public static final int COLUMNS = 60;                           // стовпчиків світу за тік (усе довкола — за 2 с)
    public static final int FORGET = 200;                           // дерева не видно 10 с (зрубане або далеко) — забули
    public static final int NIGHT_FROM = 12800, NIGHT_TO = 22600;   // цвіркуни
    public static final int CRICKET_EVERY = 130;                    // ... у середньому раз на 6–7 с
    public static final int CRICKET_RADIUS = 10, CRICKET_HEIGHT = 4; // цвіркуна чути лише зблизька
    public static final int CRICKET_TRIES = 40;                     // випадкових місць за раз: менше трави — рідше чути
    public static final float WARM = 0.5F, COLD = 0.2F;             // цвіркуни — у теплих місцях; у снігах птахів немає
    public static final float BIRD_VOLUME = 1.6F, CRICKET_VOLUME = 1.0F;
    // пролітають у небі
    public static final int FLY_EVERY = 2400;                       // у середньому раз на 2 хв, лише вдень і без дощу
    public static final float GEESE = 0.2F, DUCKS = 0.2F;           // гуси, качки; решта — зграйка дрібних пташок
    public static final int GEESE_HEIGHT = 24, DUCKS_HEIGHT = 15, SMALL_HEIGHT = 9;   // як високо над гравцем
    public static final double GEESE_SPEED = 0.5, DUCKS_SPEED = 0.6, SMALL_SPEED = 0.5;   // блоків за тік
    public static final int GEESE_TICKS = 190, DUCKS_TICKS = 110, SMALL_TICKS = 90;    // скільки летять повз
    public static final int SIDE = 10;                              // пролітають не точно над головою, а й трохи збоку
    public static final int UNDERGROUND = 10;                       // глибше під землею неба не чути

    /** Змінна середовища: часто, і все пише в журнал (перевірка в грі) */
    private static final boolean DEBUG = System.getenv("HC_NATURE_DEBUG") != null;

    private static final class Home {
        NatureSpots.Tree tree;
        int seen, next;
    }

    private static final Map<BlockPos, Home> HOMES = new HashMap<>();
    private static Level known;
    private static int now, column, songAt, cricketAt, flyAt = FLY_EVERY / 2;
    private static Flight flight;

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.isPaused()) return;
        ClientLevel level = mc.level;
        if (level != known) {                                        // інший світ
            known = level;
            HOMES.clear();
            flight = null;
        }
        if (level.dimension() != Level.OVERWORLD) return;
        now++;
        RandomSource rnd = level.random;
        BlockPos me = mc.player.blockPosition();
        int t = (int) (level.getDayTime() % 24000);
        boolean dawn = t >= DAWN_FROM || t < DAWN_TO, day = !dawn && t < DAY_TO, night = t >= NIGHT_FROM && t < NIGHT_TO;
        if (flight != null && !flight.tick(level, rnd)) flight = null;
        if (level.isRaining()) return;
        if (dawn || day) {
            lookForTrees(level, me, rnd, dawn);
            sing(level, rnd, dawn);
            if (now >= flyAt) {
                flyAt = now + pause(rnd, DEBUG ? 260 : FLY_EVERY);
                if (me.getY() > level.getHeight(Heightmap.Types.MOTION_BLOCKING, me.getX(), me.getZ()) - UNDERGROUND) flight = new Flight(mc, rnd);
            }
        } else if (night && now >= cricketAt) {
            BlockPos at = cricket(level, me, rnd);
            cricketAt = now + (at == null ? 20 : pause(rnd, CRICKET_EVERY));
            if (at != null) play(level, Vec3.atCenterOf(at), ModSounds.CRICKET.get(), CRICKET_VOLUME, 0.95F + rnd.nextFloat() * 0.12F);
        }
    }

    private static int pause(RandomSource rnd, int average) {
        return average / 2 + rnd.nextInt(average);
    }

    private static void play(ClientLevel level, Vec3 at, SoundEvent sound, float volume, float pitch) {
        if (DEBUG) LogUtils.getLogger().info("[природа] {} {}", sound.getLocation().getPath(), at);
        level.playLocalSound(at.x, at.y, at.z, sound, SoundSource.AMBIENT, volume, pitch, false);
    }

    /** Потроху оглядає все довкола: де стоять дерева, в яких живуть птахи */
    private static void lookForTrees(ClientLevel level, BlockPos me, RandomSource rnd, boolean dawn) {
        int side = RADIUS * 2 + 1;
        for (int i = 0; i < COLUMNS; i++) {
            column = (column + 1) % (side * side);
            int x = me.getX() + column % side - RADIUS, z = me.getZ() + column / side - RADIUS;
            BlockPos top = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1, z);
            if (Math.abs(top.getY() - me.getY()) > HEIGHT) continue;
            var tree = NatureSpots.treeUnder(level, top);
            if (tree == null || !NatureSpots.hasBirds(tree) || level.getBiome(top).value().getBaseTemperature() < COLD) continue;
            Home h = HOMES.computeIfAbsent(tree.root(), k -> {
                Home n = new Home();
                n.next = now + rnd.nextInt(dawn ? DAWN_EVERY : DAY_EVERY);
                if (DEBUG) LogUtils.getLogger().info("[природа] птахи живуть у дереві {}", tree);
                return n;
            });
            h.tree = tree;
            h.seen = now;
        }
        HOMES.values().removeIf(h -> now - h.seen > FORGET);
    }

    private static void sing(ClientLevel level, RandomSource rnd, boolean dawn) {
        if (now < songAt) return;
        for (Home h : HOMES.values()) {
            if (now < h.next) continue;
            h.next = now + pause(rnd, dawn ? DAWN_EVERY : DAY_EVERY);
            songAt = now + SONG_GAP;
            // у птахів кожного дерева — трохи свій голос
            play(level, Vec3.atCenterOf(h.tree.crown()), ModSounds.BIRD.get(), BIRD_VOLUME, 0.92F + NatureSpots.roll(h.tree.root(), 7) * 0.16F);
            return;
        }
    }

    private static BlockPos cricket(ClientLevel level, BlockPos me, RandomSource rnd) {
        long day = level.getDayTime() / 24000;
        for (int i = 0; i < CRICKET_TRIES; i++) {
            BlockPos p = me.offset(rnd.nextInt(CRICKET_RADIUS * 2 + 1) - CRICKET_RADIUS, CRICKET_HEIGHT, rnd.nextInt(CRICKET_RADIUS * 2 + 1) - CRICKET_RADIUS);
            for (int y = 0; y <= CRICKET_HEIGHT * 2; y++, p = p.below()) {
                var s = level.getBlockState(p);
                if (s.hasProperty(DoublePlantBlock.HALF) && s.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.UPPER) continue;
                if (NatureSpots.hasCricket(s, p, day) && level.getBiome(p).value().getBaseTemperature() >= WARM) return p;
            }
        }
        return null;
    }

    /** Зграя, що пролітає десь над гравцем; її не видно — лише чути, звідки й куди летить */
    private static final class Flight {
        private final Vec3 from, step;
        private final int ticks, kind;                               // 0 гуси, 1 качки, 2 дрібні пташки
        private int age;

        Flight(Minecraft mc, RandomSource rnd) {
            float k = rnd.nextFloat();
            kind = k < GEESE ? 0 : k < GEESE + DUCKS ? 1 : 2;
            ticks = kind == 0 ? GEESE_TICKS : kind == 1 ? DUCKS_TICKS : SMALL_TICKS;
            double a = rnd.nextDouble() * Math.PI * 2, speed = kind == 0 ? GEESE_SPEED : kind == 1 ? DUCKS_SPEED : SMALL_SPEED;
            Vec3 dir = new Vec3(Math.cos(a), 0, Math.sin(a)), aside = new Vec3(-dir.z, 0, dir.x).scale((rnd.nextDouble() * 2 - 1) * SIDE);
            step = dir.scale(speed);
            from = mc.player.getEyePosition().add(aside).add(0, kind == 0 ? GEESE_HEIGHT : kind == 1 ? DUCKS_HEIGHT : SMALL_HEIGHT, 0).subtract(step.scale(ticks / 2.0));
            if (DEBUG) LogUtils.getLogger().info("[природа] летять: {}", kind == 0 ? "гуси" : kind == 1 ? "качки" : "пташки");
            if (kind == 0) mc.getSoundManager().play(new Moving(this, ModSounds.GEESE.get(), 4F, 0.95F + rnd.nextFloat() * 0.1F));
        }

        Vec3 at(int age) {
            return from.add(step.scale(age));
        }

        boolean tick(ClientLevel level, RandomSource rnd) {
            var sounds = Minecraft.getInstance().getSoundManager();
            if (kind == 1 && age % 50 == 0) sounds.play(new Moving(this, ModSounds.DUCKS.get(), 3F, 0.95F + rnd.nextFloat() * 0.1F));
            if (kind == 2) {
                if (age % 30 == 10) sounds.play(new Moving(this, ModSounds.CHIRP.get(), 2.5F, 0.95F + rnd.nextFloat() * 0.15F));
                if (rnd.nextInt(3) == 0)                             // кілька пташок поруч, кожна лопоче крильми
                    level.playLocalSound(at(age).x + rnd.nextGaussian() * 2, at(age).y, at(age).z + rnd.nextGaussian() * 2, ModSounds.WINGS.get(), SoundSource.AMBIENT,
                            2F, 1.1F + rnd.nextFloat() * 0.4F, false);
            }
            return ++age < ticks;
        }
    }

    /** Звук, що летить разом зі зграєю */
    private static final class Moving extends AbstractTickableSoundInstance {
        private final Flight flight;
        private int age;

        Moving(Flight flight, SoundEvent sound, float volume, float pitch) {
            super(sound, SoundSource.AMBIENT, net.minecraft.client.resources.sounds.SoundInstance.createUnseededRandom());
            this.flight = flight;
            this.age = flight.age;
            this.volume = volume;
            this.pitch = pitch;
            place();
        }

        private void place() {
            Vec3 p = flight.at(age);
            x = p.x;
            y = p.y;
            z = p.z;
        }

        @Override
        public void tick() {
            age++;
            place();
        }
    }
}
