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

    // з-під пемзи (Fij, 26.12: «більше, менші й більш рандомні»): здебільшого порох, зрідка крупинка чи завиток
    public static final float FINE_MIN = 0.002F, FINE_MAX = 0.009F, FINE_FLAKES = 0.04F, FINE_FLAKE = 0.013F;
    public static final int FINE_LIFE_MIN = 25, FINE_LIFE_MAX = 160;     // 1–8 с: дещо лишається лежати

    private final float u, v;
    private float spin, size;

    /** Дрібна тирса від шліфування: кожна частинка — свого розміру, відтінку, ваги */
    static SawdustParticle fine(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, String wood) {
        return new SawdustParticle(level, x, y, z, dx, dy, dz, wood, true);
    }

    protected SawdustParticle(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, String wood) {
        this(level, x, y, z, dx, dy, dz, wood, false);
    }

    private SawdustParticle(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, String wood, boolean fine) {
        super(level, x, y, z);
        xd = dx; yd = dy; zd = dz;
        boolean flake = random.nextFloat() < (fine ? FINE_FLAKES : FLAKES);
        float r = random.nextFloat();
        size = quadSize = fine ? flake ? FINE_FLAKE * (0.7F + 0.6F * r) : FINE_MIN + r * r * (FINE_MAX - FINE_MIN) : flake ? FLAKE_MIN + random.nextFloat() * (FLAKE_MAX - FLAKE_MIN) : DUST_MIN + random.nextFloat() * (DUST_MAX - DUST_MIN);
        gravity = flake ? 0.9F : fine ? 0.12F + random.nextFloat() * 0.5F : 0.6F;
        friction = flake ? 0.97F : fine ? 0.82F + random.nextFloat() * 0.13F : 0.93F;
        spin = flake ? (random.nextFloat() * 2 - 1) * SPIN : 0;
        lifetime = fine ? FINE_LIFE_MIN + random.nextInt(FINE_LIFE_MAX - FINE_LIFE_MIN) : LIFE_MIN + random.nextInt(LIFE_MAX - LIFE_MIN);
        float c = fine ? 0.68F + random.nextFloat() * 0.32F : 0.85F + random.nextFloat() * 0.15F;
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

    // з-під зубила (Fij, 1.01: «давай меншу і трохи іншу»): кілька тонких завитків і дрібки, одразу падають
    public static final float CURL_MIN = 0.012F, CURL_MAX = 0.024F, CRUMB = 0.008F, CURLS = 0.55F;
    public static final int CURL_LIFE_MIN = 20, CURL_LIFE_MAX = 50;      // 1–2,5 с

    public static class Shaving implements ParticleProvider<BlockParticleOption> {
        @Override
        public Particle createParticle(BlockParticleOption o, ClientLevel level, double x, double y, double z, double dx, double dy, double dz) {
            String wood = Chopping.woodOf(o.getState());
            if (wood == null) return null;
            SawdustParticle p = new SawdustParticle(level, x, y, z, dx, dy, dz, wood, true);
            boolean curl = p.random.nextFloat() < CURLS;
            p.size = p.quadSize = curl ? CURL_MIN + p.random.nextFloat() * (CURL_MAX - CURL_MIN) : CRUMB;
            p.spin = curl ? (p.random.nextFloat() * 2 - 1) * SPIN * 1.5F : 0;
            p.gravity = 0.7F;
            p.friction = 0.94F;
            p.lifetime = CURL_LIFE_MIN + p.random.nextInt(CURL_LIFE_MAX - CURL_LIFE_MIN);
            return p;
        }
    }

    public static class Provider implements ParticleProvider<BlockParticleOption> {
        @Override
        public Particle createParticle(BlockParticleOption o, ClientLevel level, double x, double y, double z, double dx, double dy, double dz) {
            String wood = Chopping.woodOf(o.getState());
            return wood == null ? null : new SawdustParticle(level, x, y, z, dx, dy, dz, wood);
        }
    }
}
