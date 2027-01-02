package com.gigongibus.hungrycows.phys;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3d;

/** Важке впало — слід на землі (Fij, 28.12): дернина збита до землі (потім сама заростає), глибокий сніг примʼятий */
final class Dents {
    // ================= ТАБЛИЦЯ ЧИСЕЛ (ПРОПОЗИЦІЯ) =================
    static final double ENERGY = 12;                   // слід лишає удар із такою енергією (колода з висоти 1 бл. — 15)
    static final int TICKS = 10;                       // стовбур лягає не весь одразу — стільки тіків після удару ще мне землю
    static final double NEAR = 0.2;                    // частина нижче стількох бл. над землею — торкнулась
    static final float GRASS = 0.6F;                   // з таким шансом збиває дернину (на колоду)
    static final float SMALL = 0.2F;                   // частка блока: менші шматки сліду не лишають

    private Dents() {}

    static void press(ServerLevel level, WoodBodyEntity e) {
        Vector3d c = new Vector3d();
        for (Part p : e.body.parts) {
            if (p.gone || p.leaf || p.vol < SMALL) continue;
            e.body.toWorld(p.c.x, p.c.y, p.c.z, c);
            double low = Trunk.low(e.body, p, c);
            BlockPos at = BlockPos.containing(c.x, low - NEAR, c.z);
            if (!e.dented.add(at.asLong())) continue;
            BlockState s = level.getBlockState(at), up = level.getBlockState(at.above());
            if (up.getBlock() instanceof SnowLayerBlock) { s = up; at = at.above(); }
            if (s.getBlock() instanceof SnowLayerBlock) {
                int n = s.getValue(SnowLayerBlock.LAYERS);
                if (n > 1) level.setBlock(at, s.setValue(SnowLayerBlock.LAYERS, Math.max(1, n / 2)), 3);
            } else if (s.is(Blocks.GRASS_BLOCK) && level.random.nextFloat() < GRASS) level.setBlock(at, Blocks.DIRT.defaultBlockState(), Block.UPDATE_ALL);
            else continue;
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), c.x, at.getY() + 1.05, c.z, 12, 0.4, 0.05, 0.4, 0.08);
        }
    }
}
