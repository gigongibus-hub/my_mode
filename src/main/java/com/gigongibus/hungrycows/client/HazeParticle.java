package com.gigongibus.hungrycows.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.*;
import net.minecraft.core.particles.SimpleParticleType;

/** Клубок куряви від упалого дерева (Fij, 1.01): кольору землі, розпливається, висить кілька секунд і тане */
public class HazeParticle extends TextureSheetParticle {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final int LIFE_MIN = 45, LIFE_MAX = 120;     // висить 2–6 с (× longer: на піску довше)
    public static final float MIST = 0.35F;                    // водяний пил тане втричі швидше
    public static final float ALPHA = 0.5F;                   // найгустіша
    public static final float GROW = 1.9F;                     // у стільки разів розпливається
    public static final float DUST = 0.25F;                    // домішка сірувато-жовтого пилу до кольору землі
    public static final float NEAR = 1.6F;                     // ближче до очей (бл.) — прозоріша, щоб не затуляла

    private static SpriteSet sprites;
    private final float size, thick;

    protected HazeParticle(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, int ground, float scale, float longer) {
        super(level, x, y, z);
        xd = dx; yd = dy; zd = dz;
        friction = 0.9F;
        gravity = 0;
        hasPhysics = true;
        thick = ALPHA * (1 + 0.5F * Math.max(0, Math.min(1, longer - 1)));       // над піском густіша
        size = quadSize = 0.45F * scale * (0.7F + random.nextFloat() * 0.6F);
        lifetime = (int) ((LIFE_MIN + random.nextInt(LIFE_MAX - LIFE_MIN)) * longer);
        if (ground < 0) lifetime *= MIST;
        roll = oRoll = random.nextInt(4) * (float) (Math.PI / 2);      // клубок «майнкрафтський» — без похилих пікселів
        alpha = 0;
        float l = 0.9F + random.nextFloat() * 0.1F;
        if (ground < 0) setColor(l, l, l);
        else setColor(mix(ground >> 16, 0.74F) * l, mix(ground >> 8, 0.69F) * l, mix(ground, 0.6F) * l);
        pickSprite(sprites);
    }

    private static float mix(int c, float dust) { return (c & 255) / 255F * (1 - DUST) + dust * DUST; }

    static void add(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, int ground, float scale, float longer) {
        if (sprites != null) Minecraft.getInstance().particleEngine.add(new HazeParticle(level, x, y, z, dx, dy, dz, ground, scale, longer));
    }

    @Override
    public void tick() {
        super.tick();
        float k = age / (float) lifetime;
        quadSize = size * (1 + (GROW - 1) * (float) Math.sqrt(k));
        var eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        float near = (float) Math.min(1, eye.distanceTo(new net.minecraft.world.phys.Vec3(x, y, z)) / NEAR);
        alpha = thick * Math.min(1, age / 4F) * (1 - k) * near * near;
        yd += 0.0006;
    }

    @Override
    public ParticleRenderType getRenderType() { return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT; }

    public static class Provider implements ParticleProvider<SimpleParticleType> {
        public Provider(SpriteSet s) { sprites = s; }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z, double dx, double dy, double dz) {
            return new HazeParticle(level, x, y, z, dx, dy, dz, -1, 1, 1);
        }
    }
}
