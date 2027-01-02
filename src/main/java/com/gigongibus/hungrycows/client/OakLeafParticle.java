package com.gigongibus.hungrycows.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Листок дуба (9 текстур Fij, 26.12: зелені, пожовклі, сухі, дірчасті — «щоб воно падало замість старих партиклів»): перекидається й
 * гойдається з боку на бік, лягає пласко на землю чи на воду, лежить і зникає. Глиця ялини (3 текстури Fij, 27.12) — той самий рух зі своїми
 * числами: дрібніша, падає швидше й рівніше, сиплеться густіше.
 */
public class OakLeafParticle extends TextureSheetParticle {
    // ================= ТАБЛИЦЯ ЧИСЕЛ (ПРОПОЗИЦІЯ) =================
    /** Як часто трапляється кожна з 9 текстур Fij (1L … 9L): зелених більше, сухих менше */
    public static final Kind OAK = new Kind(new int[]{ 6, 2, 1, 2, 1, 2, 2, 3, 1 }, 0.2F, 0.32F, 0.075, 0.045, 1);
    /** Глиця: дві одиночні голки (найчастіше, Fij) і гілочка з голками */
    public static final Kind SPRUCE = new Kind(new int[]{ 8, 8, 1 }, 0.17F, 0.25F, 0.11, 0.02, 3);

    /**
     * often — як часто кожна текстура; sizeMin/Max — половина боку картинки (бл.), сам листок — близько третини; fall — найшвидше падає,
     * sway — гойдається з боку на бік (бл./тік); each — стільки штук замість однієї
     */
    public record Kind(int[] often, float sizeMin, float sizeMax, double fall, double sway, int each) {}
    public static final double SPREAD = 0.35;                            // …розкидані на стільки блоків
    public static final float SWAY_SPEED_MIN = 0.12F, SWAY_SPEED_MAX = 0.24F;    // як часто (рад/тік)
    public static final float TUMBLE = 0.9F;                             // нахиляється під час гойдання (рад)
    public static final int AIR_MAX = 300;                               // у повітрі не довше 15 с
    public static final int LIE_MIN = 60, LIE_MAX = 200;                 // лежить 3–10 с
    public static final int FADE = 20;                                   // зникає за 1 с

    private final Kind kind;
    private final float phase, rate, heading, turn;
    private final Quaternionf now = new Quaternionf(), old = new Quaternionf();
    private final float size;
    private boolean lies;

    protected OakLeafParticle(ClientLevel level, double x, double y, double z, double dx, double dy, double dz, SpriteSet sprites, Kind kind) {
        super(level, x, y, z);
        this.kind = kind;
        xd = dx; yd = dy; zd = dz;
        size = quadSize = kind.sizeMin + random.nextFloat() * (kind.sizeMax - kind.sizeMin);
        phase = random.nextFloat() * Mth.TWO_PI;
        rate = SWAY_SPEED_MIN + random.nextFloat() * (SWAY_SPEED_MAX - SWAY_SPEED_MIN);
        heading = random.nextFloat() * Mth.TWO_PI;
        turn = (random.nextFloat() - 0.5F) * 0.12F;
        lifetime = AIR_MAX;
        setSize(0.06F, 0.02F);
        int all = 0, k = 0;
        for (int n : kind.often) all += n;
        for (int r = random.nextInt(all); (r -= kind.often[k]) >= 0; ) k++;
        setSprite(sprites.get(k, kind.often.length - 1));
        float c = 0.85F + random.nextFloat() * 0.15F;                    // відтінок трохи різний
        setColor(c, c, c);
        pose(now);
        old.set(now);
    }

    /** Пласко, повернутий на heading; у повітрі — ще й нахилений туди, куди гойднувся */
    private void pose(Quaternionf q) {
        q.rotationY(heading + turn * age);
        if (!lies) q.rotateX(TUMBLE * Mth.sin(phase + rate * age)).rotateZ(TUMBLE * 0.6F * Mth.cos(phase * 1.7F + rate * 0.7F * age));
    }

    @Override
    public void tick() {
        xo = x; yo = y; zo = z;
        old.set(now);
        if (age++ >= lifetime) { remove(); return; }
        if (lies) {
            // те, на чому лежав, зникло — падає далі
            if (age % 10 == 0 && !water(y - 0.05) && level.noCollision(getBoundingBox().move(0, -0.1, 0))) { lies = false; lifetime = age + AIR_MAX; }
            quadSize = size * Math.min(1, (lifetime - age) / (float) FADE);
            return;
        }
        float s = Mth.cos(phase + rate * age);
        // гойдається впоперек свого напрямку; на краю гойдання зависає, посередині падає швидше
        double tx = Mth.sin(heading) * s * kind.sway, tz = Mth.cos(heading) * s * kind.sway, ty = -kind.fall * (0.35 + 0.65 * Math.abs(s));
        xd += (tx - xd) * 0.15;
        yd += (ty - yd) * 0.15;
        zd += (tz - zd) * 0.15;
        move(xd, yd, zd);
        pose(now);
        if (onGround || water(y)) {
            lies = true;
            if (!onGround) y = Math.floor(y) + level.getFluidState(BlockPos.containing(x, y, z)).getOwnHeight();
            else y += 0.004 + random.nextFloat() * 0.01;                 // кожен на своїй висоті — не миготять один крізь одного
            xd = yd = zd = 0;
            pose(now);
            lifetime = age + LIE_MIN + random.nextInt(LIE_MAX - LIE_MIN);
        }
    }

    private boolean water(double at) {
        BlockPos p = BlockPos.containing(x, at, z);
        return level.getFluidState(p).is(FluidTags.WATER) && at <= p.getY() + level.getFluidState(p).getOwnHeight() + 0.01;
    }

    /** Листок — справжня пласка площинка в просторі (з обох боків), а не картинка, що завжди дивиться на гравця */
    @Override
    public void render(VertexConsumer vc, Camera camera, float partial) {
        var cam = camera.getPosition();
        float px = (float) (Mth.lerp(partial, xo, x) - cam.x), py = (float) (Mth.lerp(partial, yo, y) - cam.y), pz = (float) (Mth.lerp(partial, zo, z) - cam.z);
        Quaternionf q = new Quaternionf(old).slerp(now, partial);
        int light = getLightColor(partial);
        float[][] c = { { -1, -1, getU0(), getV0() }, { -1, 1, getU0(), getV1() }, { 1, 1, getU1(), getV1() }, { 1, -1, getU1(), getV0() } };
        for (int side = 0; side < 2; side++) for (int i = 0; i < 4; i++) {
            float[] k = c[side == 0 ? i : 3 - i];
            Vector3f v = q.transform(new Vector3f(k[0] * quadSize, 0, k[1] * quadSize)).add(px, py, pz);
            vc.vertex(v.x, v.y, v.z).uv(k[2], k[3]).color(rCol, gCol, bCol, alpha).uv2(light).endVertex();
        }
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_OPAQUE;
    }

    public static class Provider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;
        private final Kind kind;

        public Provider(SpriteSet sprites) {
            this(sprites, OAK);
        }

        public Provider(SpriteSet sprites, Kind kind) {
            this.sprites = sprites;
            this.kind = kind;
        }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z, double dx, double dy, double dz) {
            for (int i = 1; i < kind.each; i++) {
                var r = level.random;
                net.minecraft.client.Minecraft.getInstance().particleEngine.add(new OakLeafParticle(level, x + (r.nextDouble() * 2 - 1) * SPREAD,
                        y + (r.nextDouble() * 2 - 1) * SPREAD * 0.5, z + (r.nextDouble() * 2 - 1) * SPREAD, dx, dy, dz, sprites, kind));
            }
            return new OakLeafParticle(level, x, y, z, dx, dy, dz, sprites, kind);
        }
    }
}
