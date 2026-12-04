package com.gigongibus.hungrycows.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.SimpleParticleType;

/**
 * «!» і «?» над головою теляти (текстури Fij, 02.12): новонароджене впало — здивувалось («!»), потім не розуміє, що сталось («?»).
 * Вискакує (швидко виростає), повільно пливе вгору, наприкінці тане.
 */
public class CalfMarkParticle extends TextureSheetParticle {
    // ================= ТАБЛИЦЯ ЧИСЕЛ (ПРОПОЗИЦІЯ) =================
    public static final float SIZE = 0.045F;       // Fij (03.12): дрібні, ~2 пікселі (було 0,16)
    public static final int LIFE = 30;             // живе 1,5 с (±0,4 с)
    public static final int POP_TICKS = 4;         // за 0,2 с виростає до повного розміру
    public static final double RISE = 0.008;       // пливе вгору (бл./тік)
    public static final double DRIFT = 0.01;       // трохи розлітаються вбік

    protected CalfMarkParticle(ClientLevel level, double x, double y, double z, SpriteSet sprites) {
        super(level, x, y, z);
        lifetime = LIFE - 8 + random.nextInt(17);
        gravity = 0;
        xd = (random.nextDouble() - 0.5) * DRIFT;
        zd = (random.nextDouble() - 0.5) * DRIFT;
        yd = RISE;
        hasPhysics = false;
        quadSize = SIZE;
        pickSprite(sprites);
    }

    @Override
    public float getQuadSize(float partial) {
        float t = (age + partial) / POP_TICKS;
        return quadSize * Math.min(1.0F, t < 1 ? 0.3F + 0.9F * t : 1.0F);   // трохи «вискакує»
    }

    @Override
    public void tick() {
        super.tick();
        yd = RISE;   // без гальмування
        xd *= 0.96; zd *= 0.96;
        int left = lifetime - age;
        alpha = left < LIFE / 3 ? Math.max(0, left / (LIFE / 3.0F)) : 1.0F;
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    public static class Provider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public Provider(SpriteSet sprites) {
            this.sprites = sprites;
        }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z, double dx, double dy, double dz) {
            return new CalfMarkParticle(level, x, y, z, sprites);
        }
    }
}
