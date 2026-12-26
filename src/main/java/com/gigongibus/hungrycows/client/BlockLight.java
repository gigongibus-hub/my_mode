package com.gigongibus.hungrycows.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import org.joml.Quaternionf;

/**
 * Світло блока, який малює мод (колода із зарубкою, купа), — за тими самими правилами, що й у звичайних блоків гри: затінення боків і м'які
 * тіні в кутках. Без цього колода із зарубкою була іншого кольору за сусідні, і на стовбурі було видно, де межі блоків (Fij, 26.12).
 */
final class BlockLight extends FaceLight {
    private final Level level;
    private final BlockPos pos;
    private final float[] ao = new float[4], ls = new float[4], lb = new float[4];
    private final float[][][] ready = new float[6][][];      // грань уже пораховано на цей кадр
    private final BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
    private float shade;
    private int ua, va;

    BlockLight(Level level, BlockPos pos) {
        this.level = level;
        this.pos = pos;
    }

    @Override
    void face(Level l, Direction d, Quaternionf turn) {
        int a = d.getAxis().ordinal();
        ua = a == 0 ? 1 : 0;
        va = a == 2 ? 1 : 2;
        shade = level.getShade(d, true);
        float[][] r = ready[d.ordinal()];
        if (r == null) {
            r = ready[d.ordinal()] = new float[3][4];
            boolean smooth = Minecraft.useAmbientOcclusion();
            for (int c = 0; c < 4; c++) {
                int su = (c & 1) == 0 ? -1 : 1, sv = (c & 2) == 0 ? -1 : 1;
                float sum = 0, sky = 0, block = 0, dark = 0;
                boolean open1 = false, open2 = false;
                for (int k = 0; k < (smooth ? 4 : 1); k++) {
                    int du = (k & 1) * su, dv = (k >> 1) * sv;
                    p.setWithOffset(pos, d.getStepX() + (ua == 0 ? du : 0), d.getStepY() + (ua == 1 ? du : va == 1 ? dv : 0), d.getStepZ() + (va == 2 ? dv : 0));
                    var s = level.getBlockState(p);
                    boolean open = !s.isSolidRender(level, p);
                    if (k == 1) open1 = open;
                    if (k == 2) open2 = open;
                    if (k == 3 && !open1 && !open2) { dark += 0.8F; continue; }      // куток за двома блоками не світить
                    dark += 1 - s.getShadeBrightness(level, p);
                    if (!open) continue;
                    sum++;
                    sky += level.getBrightness(LightLayer.SKY, p);
                    block += level.getBrightness(LightLayer.BLOCK, p);
                }
                r[0][c] = smooth ? 1 - dark / 4 : 1;
                r[1][c] = sum > 0 ? sky / sum : level.getBrightness(LightLayer.SKY, pos);
                r[2][c] = sum > 0 ? block / sum : level.getBrightness(LightLayer.BLOCK, pos);
            }
        }
        System.arraycopy(r[0], 0, ao, 0, 4);
        System.arraycopy(r[1], 0, ls, 0, 4);
        System.arraycopy(r[2], 0, lb, 0, 4);
    }

    @Override
    void carved(Level l, Direction d, Quaternionf turn) {
        inside();
        shade = 1;
    }

    /** Грань не на межі клітинки: світло найсвітлішого сусіда, без тіней у кутках */
    void inner(Direction d) {
        inside();
        shade = level.getShade(d, true);
    }

    private float inSky = -1, inBlock;

    private void inside() {
        if (inSky < 0) {
            inSky = level.getBrightness(LightLayer.SKY, pos);
            inBlock = level.getBrightness(LightLayer.BLOCK, pos);
            for (Direction o : Direction.values()) {
                p.setWithOffset(pos, o);
                if (level.getBlockState(p).isSolidRender(level, p)) continue;
                inSky = Math.max(inSky, level.getBrightness(LightLayer.SKY, p));
                inBlock = Math.max(inBlock, level.getBrightness(LightLayer.BLOCK, p));
            }
        }
        ua = 0;
        va = 1;
        java.util.Arrays.fill(ao, 1);
        java.util.Arrays.fill(ls, inSky);
        java.util.Arrays.fill(lb, inBlock);
    }

    @Override
    void at(float x, float y, float z) {
        float u = Mth.clamp(ua == 0 ? x : y, 0, 1), v = Mth.clamp(va == 1 ? y : z, 0, 1);
        bright = shade * mix(ao, u, v);
        light = Math.round(mix(lb, u, v) * 16) | Math.round(mix(ls, u, v) * 16) << 16;
    }

    private static float mix(float[] c, float u, float v) {
        return (c[0] * (1 - u) + c[1] * u) * (1 - v) + (c[2] * (1 - u) + c[3] * u) * v;
    }
}
