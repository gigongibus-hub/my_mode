package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Звуки природи (записи Fij, 25.12): птах співає З КРОНИ справжнього дерева, цвіркун — з трави. Вирубав ліс — птахів не чути.
 * Лише в грі гравця; гучність — повзунок «Оточення» в налаштуваннях.
 */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID, value = Dist.CLIENT)
public final class NatureSounds {
    private NatureSounds() {
    }

    // ================= ТАБЛИЦЯ ЧИСЕЛ (ПРОПОЗИЦІЯ) =================
    public static final int DAWN_FROM = 22800, DAWN_TO = 2500;      // світанок і ранок: птахи прокидаються, співають часто
    public static final int DAY_TO = 12200;                         // далі день — зрідка, а ввечері замовкають
    public static final int DAWN_EVERY = 160, DAY_EVERY = 800;      // пауза між піснями: у середньому 8 с на світанку, 40 с удень
    public static final int NIGHT_FROM = 12800, NIGHT_TO = 22600;   // цвіркуни
    public static final int CRICKET_EVERY = 130;                    // ... у середньому раз на 6–7 с
    public static final int RADIUS = 24, HEIGHT = 14;               // де шукати крону
    public static final int CRICKET_RADIUS = 10;                    // цвіркуна чути лише зблизька
    public static final int TRIES = 40;                             // випадкових місць за раз: менше дерев — рідше чути
    public static final int SHY = 6;                                // ближче до гравця мовчать
    public static final float WARM = 0.5F, COLD = 0.2F;             // цвіркуни — у теплих місцях; у снігах птахів немає
    public static final float BIRD_VOLUME = 1.6F, CRICKET_VOLUME = 1.0F;

    private static int wait = 100;

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.isPaused() || --wait > 0) return;
        ClientLevel level = mc.level;
        RandomSource rnd = level.random;
        int t = (int) (level.getDayTime() % 24000);
        boolean dawn = t >= DAWN_FROM || t < DAWN_TO, day = !dawn && t < DAY_TO, night = t >= NIGHT_FROM && t < NIGHT_TO;
        wait = 100;
        if (level.dimension() != Level.OVERWORLD || level.isRaining() || !dawn && !day && !night) return;
        wait = pause(rnd, dawn ? DAWN_EVERY : day ? DAY_EVERY : CRICKET_EVERY);
        BlockPos at = find(level, mc.player.blockPosition(), rnd, night);
        if (at == null) return;
        level.playLocalSound(at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5, (night ? ModSounds.CRICKET : ModSounds.BIRD).get(), SoundSource.AMBIENT,
                night ? CRICKET_VOLUME : BIRD_VOLUME, 0.95F + rnd.nextFloat() * 0.12F, false);
    }

    private static int pause(RandomSource rnd, int average) {
        return average / 2 + rnd.nextInt(average);
    }

    /** Звідки чути: птах — листя дерева (не поставлене гравцем), цвіркун — трав'яний блок під відкритим небом */
    private static BlockPos find(ClientLevel level, BlockPos me, RandomSource rnd, boolean night) {
        int r = night ? CRICKET_RADIUS : RADIUS;
        for (int i = 0; i < TRIES; i++) {
            BlockPos p = me.offset(rnd.nextInt(r * 2 + 1) - r, 0, rnd.nextInt(r * 2 + 1) - r);
            // верх світу в цьому місці: крона або земля
            p = level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, p).below();
            if (Math.abs(p.getY() - me.getY()) > HEIGHT || p.distSqr(me) < SHY * SHY) continue;
            var s = level.getBlockState(p);
            float warm = level.getBiome(p).value().getBaseTemperature();
            if (night ? s.is(Blocks.GRASS_BLOCK) && warm >= WARM
                    : s.is(BlockTags.LEAVES) && s.hasProperty(LeavesBlock.PERSISTENT) && !s.getValue(LeavesBlock.PERSISTENT) && warm >= COLD) return p;
        }
        return null;
    }
}
