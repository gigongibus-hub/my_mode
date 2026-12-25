package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.chop.Chopping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.world.inventory.InventoryMenu;

/** Тирса й дрібні трісочки з-під сокири (Fij, 25.12: «у вигляді партиклів, а не шматків»): летять, падають, трохи лежать і зникають */
public class SawdustParticle extends TextureSheetParticle {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final float FLAKES = 0.3F;                             // 30% — трісочки, решта — дрібна тирса
    public static final float DUST_MIN = 0.012F, DUST_MAX = 0.028F;      // розмір тирси (бл., половина боку)
    public static final float FLAKE_MIN = 0.03F, FLAKE_MAX = 0.048F;     // розмір трісочки
    public static final int LIFE_MIN = 40, LIFE_MAX = 90;                // живе 2–4,5 с
    public static final int FADE = 12;                                   // наприкінці маліє
    public static final float SPIN = 0.5F;                               // трісочка крутиться (рад/тік)

    private final float u, v, spin, size;

    protected SawdustParticle(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, String wood) {
        super(level, x, y, z);
        xd = dx; yd = dy; zd = dz;
        boolean flake = random.nextFloat() < FLAKES;
        size = quadSize = flake ? FLAKE_MIN + random.nextFloat() * (FLAKE_MAX - FLAKE_MIN) : DUST_MIN + random.nextFloat() * (DUST_MAX - DUST_MIN);
        gravity = flake ? 0.9F : 0.6F;
        friction = flake ? 0.97F : 0.93F;
        spin = flake ? (random.nextFloat() * 2 - 1) * SPIN : 0;
        lifetime = LIFE_MIN + random.nextInt(LIFE_MAX - LIFE_MIN);
        float c = 0.85F + random.nextFloat() * 0.15F;
        setColor(c, c, c);
        setSprite(Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(FellingCutRenderer.fresh(wood)));
        u = random.nextFloat() * 3;
        v = random.nextFloat() * 3;
    }

    @Override
    public void tick() {
        super.tick();
        oRoll = roll;
        if (!onGround) roll += spin;
        quadSize = size * Math.min(1, (lifetime - age) / (float) FADE);
    }

    @Override
    protected float getU0() { return sprite.getU(u * 4); }

    @Override
    protected float getU1() { return sprite.getU((u + 1) * 4); }

    @Override
    protected float getV0() { return sprite.getV(v * 4); }

    @Override
    protected float getV1() { return sprite.getV((v + 1) * 4); }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.TERRAIN_SHEET;
    }

    public static class Provider implements ParticleProvider<BlockParticleOption> {
        @Override
        public Particle createParticle(BlockParticleOption o, ClientLevel level, double x, double y, double z, double dx, double dy, double dz) {
            String wood = Chopping.woodOf(o.getState());
            return wood == null ? null : new SawdustParticle(level, x, y, z, dx, dy, dz, wood);
        }
    }
}
