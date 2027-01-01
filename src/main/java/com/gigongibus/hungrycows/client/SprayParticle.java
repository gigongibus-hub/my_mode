package com.gigongibus.hungrycows.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.SimpleParticleType;

/** Бризка зі стіни води, коли дерево впало у ставок (Fij, 1.01): летить угору, падає назад і зникає */
public class SprayParticle extends TextureSheetParticle {
    private static SpriteSet sprites;

    protected SprayParticle(ClientLevel level, double x, double y, double z, double dx, double dy, double dz) {
        super(level, x, y, z);
        xd = dx; yd = dy; zd = dz;
        gravity = 0.9F;
        friction = 0.985F;
        quadSize = 0.07F + random.nextFloat() * 0.16F;
        lifetime = 80;
        int c = net.minecraft.client.renderer.BiomeColors.getAverageWaterColor(level, BlockPos.containing(x, y, z));
        float w = 0.55F + random.nextFloat() * 0.4F;                   // біла піна, ледь забарвлена водою
        setColor(w + (1 - w) * (c >> 16 & 255) / 255F, w + (1 - w) * (c >> 8 & 255) / 255F, w + (1 - w) * (c & 255) / 255F);
        setAlpha(0.85F);
        pickSprite(sprites);
    }

    static void add(ClientLevel level, double x, double y, double z, double dx, double dy, double dz) {
        if (sprites != null) Minecraft.getInstance().particleEngine.add(new SprayParticle(level, x, y, z, dx, dy, dz));
    }

    @Override
    public void tick() {
        super.tick();
        if (onGround || yd < 0 && !level.getFluidState(BlockPos.containing(x, y, z)).isEmpty()) remove();
    }

    @Override
    public ParticleRenderType getRenderType() { return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT; }

    public static class Provider implements ParticleProvider<SimpleParticleType> {
        public Provider(SpriteSet s) { sprites = s; }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z, double dx, double dy, double dz) {
            return new SprayParticle(level, x, y, z, dx, dy, dz);
        }
    }
}
