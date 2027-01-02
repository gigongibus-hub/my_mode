package com.gigongibus.hungrycows.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.SimpleParticleType;

/**
 * Крапля крові з рани (Fij, 29.11: «з рани повинна йти кров»): коротко висить на рані, потім падає й розбризкується об землю
 * (кадри ванільної краплі, червоні). ТИМЧАСОВО — Fij намалює свою кров.
 */
public class BloodDripParticle extends TextureSheetParticle {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final float R = 0.55F, G = 0.03F, B = 0.03F;
    public static final int HANG_TICKS = 4;        // висить на рані 0,2 с
    public static final float FALL_GRAVITY = 0.06F;

    private final SpriteSet sprites;
    private int stage = 0;   // 0 висить, 1 падає, 2 розбризкалась

    protected BloodDripParticle(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites) {
        super(level, x, y, z);
        this.sprites = sprites;
        lifetime = 60;
        gravity = 0;
        xd = dx; yd = dy; zd = dz;
        quadSize = 0.05F + random.nextFloat() * 0.03F;
        float shade = 0.8F + random.nextFloat() * 0.2F;
        setColor(R * shade, G, B);
        setSprite(sprites.get(0, 2));
    }

    @Override
    public void tick() {
        xo = x; yo = y; zo = z;
        if (age++ >= lifetime) { remove(); return; }
        if (stage == 0 && age > HANG_TICKS) { stage = 1; gravity = FALL_GRAVITY; setSprite(sprites.get(1, 2)); }
        if (stage == 1) {
            yd -= gravity;
            move(xd, yd, zd);
            xd *= 0.9; zd *= 0.9; yd *= 0.98;
            if (onGround) { stage = 2; setSprite(sprites.get(2, 2)); lifetime = age + 10; xd = yd = zd = 0; }
        }
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_OPAQUE;
    }

    public static class Provider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public Provider(SpriteSet sprites) {
            this.sprites = sprites;
        }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z, double dx, double dy, double dz) {
            return new BloodDripParticle(level, x, y, z, dx, dy, dz, sprites);
        }
    }
}
