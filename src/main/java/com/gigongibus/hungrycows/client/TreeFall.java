package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.fell.Felling;
import com.gigongibus.hungrycows.phys.Part;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * ЯК ВИГЛЯДАЄ ПАДІННЯ ДЕРЕВА (Fij, 1.01: «не подобається, як падають дерева», 8 відео). Лише вигляд, у грі гравця — фізика стовбура пряма
 * й тверда, як була. Стовбур гнеться: верхівка відстає від низу, а гупнувши, здригається. У зрубі рвуться волокна. Після удару — курява, що
 * висить, і ще кілька секунд сипле листям та корою. У воду — стіна бризок.
 */
public final class TreeFall {
    private TreeFall() {
    }

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    // стовбур гнеться (пружина)
    public static final float MIN_HEIGHT = 4;            // нижче дерево не гнеться (бл.)
    public static final float STIFF = 480;               // пружність ÷ висота: 8 бл. хитається ~1,2 раза за с, 26 бл. — ~0,7
    public static final float DAMP = 3.2F;               // як швидко стихає
    public static final float GAIN = 1.8F;               // наскільки відстає від розгону
    public static final float LAG_MAX = 0.17F;           // найбільший згин верхівки назад (рад, ~10°)
    public static final float FORWARD_MAX = 0.03F;       // уперед (у землю) — майже ні …
    public static final float REBOUND = 0.12F;           // … лежачи лише здригається: частка швидкості назад
    public static final float LEAF_MORE = 1.5F;          // гілля гнеться дужче за стовбур
    public static final float FLUTTER = 0.05F;           // і тріпоче на льоту (бл. на рад/с)
    public static final float SEEN_FROM = 0.12F;         // повертається швидше (рад/с) — падає
    // волокна в зрубі
    public static final int FIBRES = 14, FIBRES_BIG = 34;                // скільки (звичайне дерево / велетень)
    public static final float FIBRE_MIN = 0.04F, FIBRE_LONG = 0.34F;     // розтягуються на стільки блоків і рвуться (у велетня — удвічі)
    public static final float FIBRE_W = 0.035F;                          // товщина (бл.)
    public static final int FIBRE_DUST = 5;                              // скільки трісок летить з одного
    // гупнуло
    public static final int HAZE_PER_LOG = 9, HAZE_LOGS = 34;            // курява: клубків на колоду, не більше колод
    public static final float HAZE_BIG = 24;                             // дерево зі стількох колод — клубки вдвічі більші й летять далі
    public static final int RAIN_TICKS = 90;                             // ще 4,5 с сипле тим, що обламалось
    public static final float RAIN_LEAF = 0.05F, RAIN_BARK = 0.012F;      // на кожен листок крони за тік — стільки листочків і крихт гілля
    public static final float RAIN_MAX = 14;
    public static final double RAIN_HIGH = 5;                            // з якої висоти над поваленим (бл.)
    // у воду
    public static final double SPRAY_SPEED = 2.5;                        // частина ввійшла у воду швидше (бл./с) — бризки
    public static final int SPRAY_PER_LOG = 60;
    public static final int MIST_PER_LOG = 7;                            // білі клубки водяного пилу

    /** Стан одного дерева */
    private static final class State {
        final Vector3f bend = new Vector3f(), vel = new Vector3f(), lastW = new Vector3f(), w = new Vector3f(), axis = new Vector3f();
        float height, prevTilt, prevBend, flutter;
        final Vector3f old = new Vector3f();
        boolean active;
        int rain, lastLeaf;
        boolean[] wet;
        double[] lastY;
    }

    /** Згин у мить кадру: для кожної частини — куди зсунути й довернути */
    public static final class Shape {
        private final Vector3f b;
        private final float h, flutter, time;

        private Shape(Vector3f b, float h, float flutter, float time) { this.b = b; this.h = h; this.flutter = flutter; this.time = time; }

        /** Повертає поворот частини, а wc (середина частини від початку тіла) зсуває на згин */
        Quaternionf turn(Part p, Quaternionf q, Vector3f wc) {
            float y = Mth.clamp((float) p.c.y, 0, h), k = y / h * (p.leaf ? LEAF_MORE : 1);
            Vector3f up = q.transform(new Vector3f(0, 1, 0)), side = q.transform(new Vector3f((float) p.c.x, 0, (float) p.c.z));
            Vector3f turn = new Vector3f(b).mul(k);
            wc.add(new Vector3f(b).cross(up).mul(y * y / (2 * h))).add(new Vector3f(turn).cross(side));
            if (p.leaf && flutter > 0.02F) {
                float f = flutter * FLUTTER, s = (float) (p.c.x * 3.1 + p.c.y * 1.7 + p.c.z * 2.3);
                wc.add(f * Mth.sin(time * 1.3F + s), f * Mth.sin(time * 1.7F + s * 1.9F), f * Mth.cos(time * 1.1F + s));
            }
            float a = turn.length();
            return a < 1e-5F ? q : new Quaternionf().rotateAxis(a, turn.x / a, turn.y / a, turn.z / a).mul(q);
        }
    }

    private static State state(WoodBodyEntity e) { return e.clientFall instanceof State s ? s : null; }

    static boolean bending(WoodBodyEntity e) {
        State s = state(e);
        return s != null && s.active;
    }

    static Shape shape(WoodBodyEntity e) {
        State s = state(e);
        if (s == null || !s.active) return null;
        float partial = Minecraft.getInstance().getFrameTime();
        return new Shape(new Vector3f(s.old).lerp(s.bend, partial), s.height, s.flutter, e.tickCount + partial);
    }

    private static int amount(int n) {
        ParticleStatus st = Minecraft.getInstance().options.particles().get();
        return st == ParticleStatus.ALL ? n : st == ParticleStatus.DECREASED ? n / 2 : 0;
    }

    // ---------- щотіку ----------

    public static void tick(WoodBodyEntity e) {
        Vector3f w = spin(e.prevQ, e.curQ).mul(20);
        State s = state(e);
        if (s == null) {
            if (w.length() < SEEN_FROM && e.hingeClient().isEmpty()) return;
            s = new State();
            for (Part p : e.body.parts) if (!p.gone) s.height = Math.max(s.height, (float) (p.c.y + p.hy));
            e.clientFall = s;
        }
        // поворот доходить від сервера раз на тік, інколи нерівно — трохи згладжено
        s.w.lerp(w, 0.5F);
        s.flutter = s.w.length();
        bend(s);
        Quaternionf q = e.curQ;
        float tilt = (float) Math.acos(Mth.clamp(q.transform(new Vector3f(0, 1, 0)).y, -1, 1));
        CompoundTag hinge = e.hingeClient();
        if (!hinge.isEmpty()) tear(e, hinge, s.prevTilt, tilt);
        s.prevTilt = tilt;
        water(e, s);
        if (s.rain > 0) rain(e, s);
    }

    private static void bend(State s) {
        s.old.set(s.bend);
        Vector3f dw = new Vector3f(s.w).sub(s.lastW);
        s.lastW.set(s.w);
        if (s.height < MIN_HEIGHT) return;
        if (s.w.length() > SEEN_FROM) { s.axis.set(s.w).normalize(); s.active = true; }
        if (!s.active) return;
        s.vel.fma(-GAIN, dw);
        float k = STIFF / s.height;
        for (int i = 0; i < 4; i++) {
            float dt = 0.0125F;
            s.vel.fma(-k * dt, s.bend).mul(1 - DAMP * dt);
            s.bend.fma(dt, s.vel);
        }
        float ahead = s.bend.dot(s.axis);
        if (ahead > FORWARD_MAX) {                                    // верхівка вже на землі — далі нікуди, лише здригається
            s.bend.fma(FORWARD_MAX - ahead, s.axis);
            float v = s.vel.dot(s.axis);
            if (v > 0) s.vel.fma(-v * (1 + REBOUND), s.axis);
        }
        float a = s.bend.length();
        if (a > LAG_MAX) s.bend.mul(LAG_MAX / a);
        if (a < 0.002F && s.vel.length() < 0.01F && s.w.length() < 0.02F) { s.active = false; s.bend.zero(); s.vel.zero(); s.old.zero(); }
    }

    /** Поворот a → b за тік: вісь × кут */
    private static Vector3f spin(Quaternionf a, Quaternionf b) {
        Quaternionf d = new Quaternionf(b).mul(new Quaternionf(a).conjugate());
        if (d.w < 0) d.set(-d.x, -d.y, -d.z, -d.w);
        Vector3f v = new Vector3f(d.x, d.y, d.z);
        float l = v.length();
        return l < 1e-6F ? v.zero() : v.mul((float) (2 * Math.atan2(l, d.w)) / l);
    }

    // ---------- волокна в зрубі ----------

    private record Fibre(float back, float side, float snap, float w, float slant) { }

    private static Fibre fibre(WoodBodyEntity e, int i, boolean big, float half) {
        RandomSource r = RandomSource.create(e.getUUID().getLeastSignificantBits() * 31 + i * 7919L);
        r.nextInt();
        return new Fibre(half * (0.45F + 1.25F * r.nextFloat()), half * (r.nextFloat() * 1.7F - 0.85F), (FIBRE_MIN + FIBRE_LONG * r.nextFloat() * r.nextFloat()) * (big ? 2 : 1),
                FIBRE_W * (0.6F + 0.9F * r.nextFloat()), (r.nextFloat() - 0.5F) * 0.12F);
    }

    private static float gap(Fibre f, float tilt) { return 2 * f.back * Mth.sin(tilt / 2); }

    private static String wood(WoodBodyEntity e) {
        for (Part p : e.body.parts) if (!p.gone && p.kind == Part.PIECE) return p.piece.wood;
        return "oak";
    }

    /** Волокна, що луснули за цей тік: летять тріски */
    private static void tear(WoodBodyEntity e, CompoundTag h, float from, float to) {
        float half = h.getFloat("H"), dx = h.getFloat("DX"), dz = h.getFloat("DZ");
        boolean big = half > 0.75F;
        BlockState st = WoodPiece.block(wood(e), true).defaultBlockState();
        RandomSource r = e.level().random;
        for (int i = 0; i < (big ? FIBRES_BIG : FIBRES); i++) {
            Fibre f = fibre(e, i, big, half);
            if (gap(f, from) >= f.snap || gap(f, to) < f.snap) continue;
            double x = h.getDouble("X") - dx * f.back - dz * f.side, y = h.getDouble("Y") + f.snap / 2, z = h.getDouble("Z") - dz * f.back + dx * f.side;
            for (int k = amount(FIBRE_DUST); k > 0; k--)
                e.level().addParticle(new BlockParticleOption(Felling.SAWDUST.get(), st), x, y, z, -dx * 0.06 + r.nextGaussian() * 0.05, 0.05 + r.nextDouble() * 0.1, -dz * 0.06 + r.nextGaussian() * 0.05);
        }
    }

    /** Поки стовбур тримається за пень — натягнуті світлі волокна між ними; тріснуле лишається двома скалками */
    static void fibres(WoodBodyEntity e, Quaternionf q, Vec3 origin, PoseStack pose, MultiBufferSource buf) {
        CompoundTag h = e.hingeClient();
        if (h.isEmpty()) return;
        float tilt = (float) Math.acos(Mth.clamp(q.transform(new Vector3f(0, 1, 0)).y, -1, 1));
        if (tilt < 0.01F) return;
        float half = h.getFloat("H"), dx = h.getFloat("DX"), dz = h.getFloat("DZ");
        boolean big = half > 0.75F;
        TextureAtlasSprite t = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(FellingCutRenderer.fresh(wood(e)));
        VertexConsumer vc = buf.getBuffer(RenderType.solid());
        int light = LevelRenderer.getLightColor(e.level(), BlockPos.containing(h.getDouble("X") - dx * half * 2, h.getDouble("Y") + 0.6, h.getDouble("Z") - dz * half * 2));
        Vector3f base = new Vector3f((float) (h.getDouble("X") - origin.x), (float) (h.getDouble("Y") - origin.y), (float) (h.getDouble("Z") - origin.z));
        float in = 0.1F;
        for (int i = 0; i < (big ? FIBRES_BIG : FIBRES); i++) {
            Fibre f = fibre(e, i, big, half);
            Vector3f foot = new Vector3f(-dx * f.back - dz * f.side, 0, -dz * f.back + dx * f.side);
            Vector3f low = new Vector3f(foot).add(0, -in, 0).add(base), high = q.transform(new Vector3f(foot).add(f.slant * dz, in, -f.slant * dx)).add(base);
            float gap = gap(f, tilt);
            if (gap < f.snap) { strip(vc, pose, low, high, f.w * (1 - 0.5F * gap / f.snap), t, light); continue; }
            // луснуло: нижня скалка стоїть на пні, верхня стирчить зі стовбура
            float stick = in + f.snap * 0.55F;
            strip(vc, pose, low, new Vector3f(low).add(-dx * 0.04F, stick, -dz * 0.04F), f.w * 0.7F, t, light);
            strip(vc, pose, high, new Vector3f(high).add(q.transform(new Vector3f(0, -in - f.snap * 0.45F, 0))), f.w * 0.7F, t, light);
        }
    }

    /** Тонкий брусочок від a до b */
    private static void strip(VertexConsumer vc, PoseStack pose, Vector3f a, Vector3f b, float w, TextureAtlasSprite t, int light) {
        Vector3f d = new Vector3f(b).sub(a);
        if (d.length() < 1e-3F) return;
        d.normalize();
        Vector3f s = new Vector3f(d).cross(Math.abs(d.y) > 0.9F ? new Vector3f(1, 0, 0) : new Vector3f(0, 1, 0)).normalize(w / 2), u = new Vector3f(d).cross(s).normalize(w / 2);
        Vector3f[] c = { new Vector3f(s).add(u), new Vector3f(s).negate().add(u), new Vector3f(s).negate().sub(u), new Vector3f(s).sub(u) };
        var m = pose.last();
        float u0 = t.getU(6), u1 = t.getU(7), v0 = t.getV(0), v1 = t.getV(Math.min(16, a.distance(b) * 16));
        for (int i = 0; i < 4; i++) {
            Vector3f p = c[i], n = c[(i + 1) % 4];
            float k = i % 2 == 0 ? 1F : 0.8F;
            vc.vertex(m.pose(), a.x + p.x, a.y + p.y, a.z + p.z).color(k, k, k, 1).uv(u0, v0).uv2(light).normal(0, 1, 0).endVertex();
            vc.vertex(m.pose(), a.x + n.x, a.y + n.y, a.z + n.z).color(k, k, k, 1).uv(u1, v0).uv2(light).normal(0, 1, 0).endVertex();
            vc.vertex(m.pose(), b.x + n.x, b.y + n.y, b.z + n.z).color(k, k, k, 1).uv(u1, v1).uv2(light).normal(0, 1, 0).endVertex();
            vc.vertex(m.pose(), b.x + p.x, b.y + p.y, b.z + p.z).color(k, k, k, 1).uv(u0, v1).uv2(light).normal(0, 1, 0).endVertex();
        }
    }

    // ---------- гупнуло ----------

    private static Vector3f at(WoodBodyEntity e, Part p) {
        return e.curQ.transform(new Vector3f((float) p.c.x, (float) p.c.y, (float) p.c.z)).add((float) e.getX(), (float) e.getY(), (float) e.getZ());
    }

    /** Упало на землю (strength 0…1): курява вздовж усього стовбура й обламане гілля зверху */
    public static void impact(WoodBodyEntity e, float strength) {
        if (e.kind != WoodBodyEntity.TREE || !(e.level() instanceof ClientLevel level)) return;
        State s = state(e);
        if (s == null) e.clientFall = s = new State();
        s.rain = RAIN_TICKS;
        List<Part> logs = new ArrayList<>();
        for (Part p : e.body.parts) if (!p.gone && !p.leaf) logs.add(p);
        if (logs.isEmpty()) return;
        RandomSource r = level.random;
        float big = Math.min(1, logs.size() / HAZE_BIG);
        int step = Math.max(1, logs.size() / HAZE_LOGS);
        for (int i = 0; i < logs.size(); i += step) {
            Vector3f c = at(e, logs.get(i));
            BlockPos g = BlockPos.containing(c.x, c.y, c.z);
            int air = 0;
            for (; air < 8 && level.getBlockState(g).isAir(); air++) g = g.below();
            BlockState ground = level.getBlockState(g);
            if (ground.isAir() || !level.getFluidState(g).isEmpty()) continue;
            int col = ground.getMapColor(level, g).col;
            for (int k = amount(Math.round(HAZE_PER_LOG * (0.5F + 0.5F * strength))); k > 0; k--) {
                double a = r.nextDouble() * Math.PI * 2, far = 0.6 + r.nextDouble() * (0.6 + 1.6 * big) + Math.min(3, air), v = 0.04 + r.nextDouble() * (0.12 + 0.2 * big) * (0.5 + strength);
                HazeParticle.add(level, c.x + Math.cos(a) * far, g.getY() + 1.15 + r.nextDouble() * 0.4, c.z + Math.sin(a) * far, Math.cos(a) * v, 0.01 + r.nextDouble() * (0.05 + 0.08 * big), Math.sin(a) * v,
                        col, (0.9F + 1.3F * r.nextFloat()) * (0.7F + 0.5F * strength) * (1 + big));
            }
        }
    }

    /** Ще кілька секунд з повітря сипле тим, що обламалось: листя, глиця, крихти гілля */
    private static void rain(WoodBodyEntity e, State s) {
        float left = s.rain-- / (float) RAIN_TICKS;
        List<Part> parts = e.body.parts;
        int leaves = 0;
        for (Part p : parts) if (p.leaf) leaves++;
        if (leaves == 0) return;
        RandomSource r = e.level().random;
        float n = Math.min(RAIN_MAX, leaves * RAIN_LEAF) * left * left, bark = Math.min(RAIN_MAX, leaves * RAIN_BARK) * left * left;
        for (int k = amount((int) (n + r.nextFloat())); k > 0; k--) {
            Part p = parts.get(r.nextInt(parts.size()));
            if (!p.leaf || p.state == null) continue;
            Vector3f c = at(e, p);
            e.level().addParticle(Felling.leafFx(p.state, ParticleTypes.FALLING_DUST), c.x + r.nextGaussian() * 1.2, c.y + 0.5 + r.nextDouble() * RAIN_HIGH * left, c.z + r.nextGaussian() * 1.2, 0, 0, 0);
        }
        BlockState log = WoodPiece.block(wood(e), false).defaultBlockState();
        if (left > 0.45F) for (int k = amount((int) (bark + r.nextFloat())); k > 0; k--) {
            Part p = parts.get(r.nextInt(parts.size()));
            Vector3f c = at(e, p);
            e.level().addParticle(new BlockParticleOption(ParticleTypes.BLOCK, log), c.x + r.nextGaussian() * 1.5, c.y + 1 + r.nextDouble() * RAIN_HIGH, c.z + r.nextGaussian() * 1.5, 0, 0, 0);
        }
    }

    // ---------- у воду ----------

    private static void water(WoodBodyEntity e, State s) {
        List<Part> parts = e.body.parts;
        if (s.wet == null || s.wet.length != parts.size()) { s.wet = new boolean[parts.size()]; s.lastY = new double[parts.size()]; java.util.Arrays.fill(s.lastY, Double.NaN); }
        if (s.w.length() < 0.05F && !s.active) return;
        RandomSource r = e.level().random;
        for (int i = 0; i < s.wet.length; i++) {
            Part p = parts.get(i);
            if (p.gone) continue;
            Vector3f c = at(e, p);
            double down = Double.isNaN(s.lastY[i]) ? 0 : (s.lastY[i] - c.y) * 20;
            s.lastY[i] = c.y;
            boolean in = e.level().getFluidState(BlockPos.containing(c.x, c.y - 0.4, c.z)).is(FluidTags.WATER);
            if (in && !s.wet[i] && down > SPRAY_SPEED && e.level() instanceof ClientLevel level) {
                double power = Math.min(1, down / 14), top = Math.floor(c.y - 0.4) + 1;
                for (int k = amount((int) (SPRAY_PER_LOG * (p.leaf ? 0.4 : 1) * (0.4 + power))); k > 0; k--) {
                    double a = r.nextDouble() * Math.PI * 2, out = (0.04 + 0.12 * r.nextDouble()) * (0.5 + power);
                    SprayParticle.add(level, c.x + Math.cos(a) * 0.6, top, c.z + Math.sin(a) * 0.6, Math.cos(a) * out, (0.25 + 0.75 * r.nextDouble()) * (0.25 + power * 0.75), Math.sin(a) * out);
                }
                if (!p.leaf) for (int k = amount(Math.round(MIST_PER_LOG * (float) (0.4 + power))); k > 0; k--)
                    HazeParticle.add(level, c.x + r.nextGaussian() * 0.7, top + 0.3, c.z + r.nextGaussian() * 0.7, r.nextGaussian() * 0.07, (0.1 + 0.45 * r.nextDouble()) * power, r.nextGaussian() * 0.07, -1, 1.4F + r.nextFloat());
            }
            s.wet[i] = in;
        }
    }
}
