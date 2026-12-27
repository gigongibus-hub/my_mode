package com.gigongibus.hungrycows;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.player.PlayerFlyableFallEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Лід ламається, коли на нього падають з висоти (Fij, 27.12: «приблизно з 6 блоків»): гравець, корова, будь-який моб */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID)
public final class ThinIce {
    private ThinIce() {}

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final float FALL_FROM = 6;              // падіння з такої висоти (бл.) і вище
    public static final float FALL_SLACK = 0.9F;          // гра не рахує останньої миті падіння (до 0,9 бл.): з 6 ламається завжди, з 5 — ніколи
    public static final float CRACK_CHANCE = 0.35F;       // сусідній блок льоду теж проломиться (шанс)

    @SubscribeEvent
    public static void onFall(LivingFallEvent e) {
        fell(e.getEntity(), e.getDistance());
    }

    /** У творчому гра шле окрему подію */
    @SubscribeEvent
    public static void onFlyableFall(PlayerFlyableFallEvent e) {
        fell(e.getEntity(), e.getDistance());
    }

    private static void fell(LivingEntity who, float distance) {
        if (distance < FALL_FROM - FALL_SLACK || !(who.level() instanceof ServerLevel level)) return;
        AABB b = who.getBoundingBox();
        int y = Mth.floor(b.minY - 0.05), x0 = Mth.floor(b.minX), x1 = Mth.floor(b.maxX), z0 = Mth.floor(b.minZ), z1 = Mth.floor(b.maxZ);
        boolean through = false;
        for (BlockPos p : BlockPos.betweenClosed(x0, y, z0, x1, y, z1)) through |= smash(level, p, who);
        if (!through) return;
        for (BlockPos p : BlockPos.betweenClosed(x0 - 1, y, z0 - 1, x1 + 1, y, z1 + 1))
            if (level.random.nextFloat() < CRACK_CHANCE) smash(level, p, who);
    }

    /** Лише звичайний лід (щільний і синій тримають); сніг, що на ньому лежав, падає разом. Лишається вода — як коли лід ламають руками */
    private static boolean smash(ServerLevel level, BlockPos at, LivingEntity who) {
        BlockPos p = level.getBlockState(at).is(Blocks.SNOW) ? at.below() : at;
        BlockState s = level.getBlockState(p);
        if (!s.is(Blocks.ICE) && !s.is(Blocks.FROSTED_ICE)) return false;
        BlockState under = level.getBlockState(p.below());
        level.destroyBlock(p, false, who);
        if (!level.dimensionType().ultraWarm() && (under.blocksMotion() || under.liquid())) level.setBlockAndUpdate(p, Blocks.WATER.defaultBlockState());
        return true;
    }
}
