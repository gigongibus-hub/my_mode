package com.gigongibus.hungrycows;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
 * Лід ламається, коли на нього з висоти падає ДЕРЕВО (Fij, 27.12: «приблизно з 6 блоків»; «я мав на увазі тільки про дерево» — гравець і
 * моби лід не ламають). Кличе `PhysicsWorld`. Висота — на скільки опустилась середина ваги: звичайний дуб, зрубаний просто на льоду, лід
 * не проломить (його тягнуть), а висока ялина чи дерево, що впало з кручі, — так.
 */
public final class ThinIce {
    private ThinIce() {
    }

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final double FALL_FROM = 6;             // дерево впало з такої висоти (бл.) …
    public static final double SLACK = 0.3;               // … з невеликим запасом
    public static final double SPEED = 3;                 // і ця його частина справді б'є (бл./с), а не лягає
    public static final double MASS = 0.9;                // важче за таке (1 — колода): шматки й скіпки лід не ламають
    public static final double KEEP = 0.3;                // проламав — утратив 30% швидкості в місці удару
    public static final double CALM = 0.5;                // повільніше (бл./с) — уже не падає, висота рахується з початку
    public static final float CRACK_CHANCE = 0.35F;       // сусідній блок льоду теж проломиться (шанс)

    /** Проломити лід у цьому місці; що проламалось (порожньо — тут не звичайний лід) */
    public static List<BlockPos> smash(ServerLevel level, BlockPos at) {
        List<BlockPos> holes = new ArrayList<>();
        BlockPos p = level.getBlockState(at).is(Blocks.SNOW) ? at.below() : at;
        if (!hole(level, p, holes)) return holes;
        for (BlockPos q : BlockPos.betweenClosed(p.offset(-1, 0, -1), p.offset(1, 0, 1)))
            if (level.random.nextFloat() < CRACK_CHANCE) hole(level, q, holes);
        return holes;
    }

    /** Лише звичайний лід (щільний і синій тримають); сніг, що на ньому лежав, падає разом. Лишається вода — як коли лід ламають руками */
    private static boolean hole(ServerLevel level, BlockPos p, List<BlockPos> holes) {
        BlockState s = level.getBlockState(p);
        if (!s.is(Blocks.ICE) && !s.is(Blocks.FROSTED_ICE)) return false;
        BlockState under = level.getBlockState(p.below());
        level.destroyBlock(p, false);
        if (!level.dimensionType().ultraWarm() && (under.blocksMotion() || under.liquid())) level.setBlockAndUpdate(p, Blocks.WATER.defaultBlockState());
        holes.add(p.immutable());
        return true;
    }
}
