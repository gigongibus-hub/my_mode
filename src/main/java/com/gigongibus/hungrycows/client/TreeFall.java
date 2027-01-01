package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.chop.Carve;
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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ConcretePowderBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * ЯК ВИГЛЯДАЄ ПАДІННЯ ДЕРЕВА (Fij, 1.01: «не подобається, як падають дерева», 8 відео). Лише вигляд, у грі гравця — фізика стовбура пряма
 * й тверда, як була. Стовбур гнеться: верхівка відстає від низу, а гупнувши, здригається. У зрубі тягнуться й рвуться волокна (`HingeFibres`). Після удару —
 * курява (її скільки й якого кольору — за землею й біомом) і ще кілька секунд сипле листям та корою. У воду — стіна бризок.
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
    public static final float FLUTTER = 0.05F;           // і тріпоче на льоту (бл. на рад/с)
    public static final float SEEN_FROM = 0.12F;         // повертається швидше (рад/с) — падає
    // волокна в зрубі — `HingeFibres`; тут лише тріски з них
    public static final int FIBRE_DUST = 3;                              // скільки летить, коли скалка лусне
    // гупнуло
    public static final int HAZE_PER_LOG = 9, HAZE_LOGS = 34;            // курява: клубків на колоду, не більше колод
    public static final float HAZE_BIG = 24;                             // дерево зі стількох колод — клубки вдвічі більші й летять далі
    public static final int SOIL_AROUND = 2;                             // землю міряє під колодою й на стільки блоків довкола
    public static final float SOIL_SAND = 3.6F, SOIL_GRAVEL = 1.3F, SOIL_CLAY = 1.5F, SOIL_DIRT = 0.5F, SOIL_GRASS = 0.15F, SOIL_WET = 0.04F,
            SOIL_SNOW = 0.9F, SOIL_STONE = 0.2F, SOIL_OTHER = 0.15F;     // скільки пилу з неї (1 — як було в 1.0.65)
    public static final float DRY_BIOME = 1.3F, WET_BIOME = 0.6F, RAINING = 0.3F;   // пустеля й сухі краї / болото, джунглі / мокро від дощу
    public static final float DUST_LONG = 2.8F;                          // найбільша курява висить у стільки разів довше
    public static final float DUST_WIDE = 1.6F;                         // і клубки більші
    public static final float LEAVES_GREEN = 3.5F;                       // де пилу майже немає — листя летить у стільки разів більше
    public static final float BURST = 1.1F;                              // у мить удару: листочків на кожен листок крони
    public static final int BURST_MAX = 420;
    public static final int RAIN_TICKS = 90;                             // ще 4,5 с сипле тим, що обламалось
    public static final float RAIN_LEAF = 0.05F, RAIN_BARK = 0.012F;      // на кожен листок крони за тік — стільки листочків і крихт гілля
    public static final float RAIN_MAX = 14;                             // (листя — ще × LEAVES_GREEN)
    public static final double RAIN_HIGH = 5;                            // з якої висоти над поваленим (бл.)
    // у воду
    public static final double SPRAY_SPEED = 2.5;                        // частина ввійшла у воду швидше (бл./с) — бризки
    public static final int SPRAY_PER_LOG = 60;
    public static final int MIST_PER_LOG = 7;                            // білі клубки водяного пилу

    /** Стан одного дерева */
    private static final class State {
        final Vector3f bend = new Vector3f(), vel = new Vector3f(), lastW = new Vector3f(), w = new Vector3f(), axis = new Vector3f();
        float height, flutter;
        final Vector3f old = new Vector3f();
        boolean active;
        int rain;
        HingeFibres fibres;                                           // недорубана частина стовбура: тягнеться й рветься
        Vec3 stump;                                                   // точка на пні, довкола якої хилився
        float leafy = 1;
        boolean[] wet;
        double[] lastY;
        final Vector3f lean = new Vector3f(), leanVel = new Vector3f(), leanOld = new Vector3f();      // як нахилені скалки (x, z — куди; довжина — рад)
        boolean leaning, freed;
        int cutPx;
        final java.util.Map<List<CarvedLog.Quad>, List<CarvedLog.Quad>> sliced = new java.util.IdentityHashMap<>();
        float cut;                                                    // де зруб у системі дерева (бл.)
        float midX, midZ;                                             // середина стовбура
        WoodBodyEntity of;
    }

    private static final java.util.Map<BlockPos, State> STUMPS = new java.util.HashMap<>();       // пні, чиї скалки зараз гнуться

    /** Як нахилені скалки пня в цій клітинці (x, z); null — рівні */
    static Vector3f stumpLean(BlockPos pos, float partial) {
        if (STUMPS.isEmpty()) return null;
        State s = STUMPS.get(pos);
        return s == null ? null : new Vector3f(s.leanOld).lerp(s.lean, partial);
    }

    private static State drawing;                                     // дерево, яке малюється саме зараз: його зламаний кінець гнеться

    static void drawing(WoodBodyEntity e) {
        State s = e == null ? null : state(e);
        drawing = s != null && s.leaning ? s : null;
    }

    /** Грані шматка дерева, що малюється зараз: поки скалки гнуться — порізані на рівнях згину */
    static List<CarvedLog.Quad> sliced(List<CarvedLog.Quad> mesh) {
        State s = drawing;
        return s == null ? mesh : s.sliced.computeIfAbsent(mesh, m -> CarvedLog.slice(m, s.cutPx));
    }

    static List<CarvedLog.Quad> sliced(BlockPos stump, List<CarvedLog.Quad> mesh) {
        State s = STUMPS.get(stump);
        return s == null ? mesh : s.sliced.computeIfAbsent(mesh, m -> CarvedLog.slice(m, s.cutPx));
    }

    private static void lean(WoodBodyEntity e, State s, boolean held) {
        if (!s.leaning) return;
        s.leanOld.set(s.lean);
        Vector3f up = e.curQ.transform(new Vector3f(0, 1, 0));
        float l = Mth.sqrt(up.x * up.x + up.z * up.z), tilt = (float) Math.atan2(l, up.y);
        if (!held || tilt > HingeFibres.LEAN_UNTIL) s.freed = true;
        if (!s.freed) {
            Vector3f to = l < 1e-4F ? new Vector3f() : new Vector3f(up.x, 0, up.z).mul(Math.min(HingeFibres.LEAN_MAX, tilt * HingeFibres.LEAN) / l);
            s.lean.lerp(to, 0.6F);
            return;
        }
        s.leanVel.fma(-HingeFibres.LEAN_SPRING, s.lean).mul(HingeFibres.LEAN_KEEP);
        s.lean.add(s.leanVel);
        if (s.lean.length() > 0.01F || s.leanVel.length() > 0.01F) return;
        s.leaning = false;
        s.sliced.clear();
        s.lean.zero(); s.leanOld.zero();
        STUMPS.values().removeIf(o -> o == s);
    }

    /**
     * Згин у мить кадру. Згинається кожна ВЕРШИНА за місцем у дереві, а не кожен блок окремо (Fij, 1.01: «коли прогинається, видно тріщини
     * блоків, так само з листям») — сусідні блоки мають спільні кути, тож щілин немає зовсім.
     */
    public static final class Shape implements MultiBufferSource {
        private final MultiBufferSource buf;
        private final Matrix4f to, from;
        private final Vector3f b;                                     // згин у системі дерева
        private final float h, flutter, time;
        private Vector3f lean;                                        // скалки на нижньому кінці
        private float cut, midX, midZ;

        private Shape(MultiBufferSource buf, Matrix4f to, Vector3f b, float h, float flutter, float time) {
            this.buf = buf; this.to = to; this.from = new Matrix4f(to).invert(); this.b = b; this.h = h; this.flutter = flutter; this.time = time;
        }

        private void bend(Vector3f v) {
            from.transformPosition(v);
            float below = (cut - v.y) * 16;
            if (lean != null && below > HingeFibres.LEAN_FROM) { float d = HingeFibres.lean(below, 1) / 16; v.add(lean.x * d, 0, lean.z * d); }
            float y = Mth.clamp(v.y, 0, h), k = y / h, x = v.x, z = v.z, arc = y * k / 2;
            // зсув уздовж дуги + поворот перерізу: b × (0, arc, 0) + k·b × (x, 0, z)
            v.add(-b.z * arc + k * b.y * z, k * (b.z * x - b.x * z), b.x * arc - k * b.y * x);
            float out = Mth.sqrt((x - midX) * (x - midX) + (z - midZ) * (z - midZ)) - 1.5F;               // стовбур не тріпоче, що далі від нього гілля — то дужче
            if (out > 0 && flutter > 0.02F) {
                float f = flutter * FLUTTER * Math.min(1, out / 2), s = x * 1.1F + y * 0.7F + z * 0.9F;
                v.add(f * Mth.sin(time * 1.3F + s), f * Mth.sin(time * 1.7F + s * 1.3F), f * Mth.cos(time * 1.1F + s));
            }
            to.transformPosition(v);
        }

        @Override
        public VertexConsumer getBuffer(RenderType type) { return new Bent(buf.getBuffer(type), this); }
    }

    private record Bent(VertexConsumer vc, Shape shape) implements VertexConsumer {
        @Override public VertexConsumer vertex(double x, double y, double z) {
            Vector3f v = new Vector3f((float) x, (float) y, (float) z);
            shape.bend(v);
            vc.vertex(v.x, v.y, v.z);
            return this;
        }
        @Override public VertexConsumer color(int r, int g, int b, int a) { vc.color(r, g, b, a); return this; }
        @Override public VertexConsumer uv(float u, float v) { vc.uv(u, v); return this; }
        @Override public VertexConsumer overlayCoords(int u, int v) { vc.overlayCoords(u, v); return this; }
        @Override public VertexConsumer uv2(int u, int v) { vc.uv2(u, v); return this; }
        @Override public VertexConsumer normal(float x, float y, float z) { vc.normal(x, y, z); return this; }
        @Override public void endVertex() { vc.endVertex(); }
        @Override public void defaultColor(int r, int g, int b, int a) { vc.defaultColor(r, g, b, a); }
        @Override public void unsetDefaultColor() { vc.unsetDefaultColor(); }
    }

    private static State state(WoodBodyEntity e) { return e.clientFall instanceof State s ? s : null; }

    static boolean bending(WoodBodyEntity e) {
        State s = state(e);
        return s != null && (s.active || s.leaning);
    }

    /** У зрубі ще є волокна — пень мусить лишатися в полі зору дерева */
    public static Vec3 stump(WoodBodyEntity e) {
        State s = state(e);
        return s == null || s.fibres == null ? null : s.stump;
    }

    /** Дерево гнеться — малювати крізь це; інакше сам buf. at — де зараз малюється тіло, q — його поворот */
    static MultiBufferSource shape(WoodBodyEntity e, Quaternionf q, PoseStack at, MultiBufferSource buf) {
        State s = state(e);
        if (s == null || !s.active && !s.leaning) return buf;
        float partial = Minecraft.getInstance().getFrameTime();
        Vector3f b = new Quaternionf(q).conjugate().transform(new Vector3f(s.old).lerp(s.bend, partial));
        Shape sh = new Shape(buf, new Matrix4f(at.last().pose()).rotate(q), b, Math.max(1, s.height), s.flutter, e.tickCount + partial);
        sh.midX = s.midX; sh.midZ = s.midZ; sh.cut = s.cut;
        if (s.leaning) sh.lean = new Vector3f(s.leanOld).lerp(s.lean, partial);       // куди падає — у системі дерева той самий бік: вісь шарніра лежить рівно
        return sh;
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
            int n = 0;
            for (Part p : e.body.parts) if (!p.gone && !p.leaf && p.c.y < 2) { s.midX += p.c.x; s.midZ += p.c.z; n++; }
            if (n > 0) { s.midX /= n; s.midZ /= n; }
            e.clientFall = s;
        }
        // поворот доходить від сервера раз на тік, інколи нерівно — трохи згладжено
        s.w.lerp(w, 0.5F);
        s.flutter = s.w.length();
        bend(s);
        CompoundTag hinge = e.hingeClient();
        tear(e, s, hinge);
        lean(e, s, !hinge.isEmpty());
        if (!STUMPS.isEmpty()) STUMPS.values().removeIf(o -> o.of.isRemoved() || o.of.level() != e.level());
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

    private static String wood(WoodBodyEntity e) {
        for (Part p : e.body.parts) if (!p.gone && p.kind == Part.PIECE) return p.piece.wood;
        return "oak";
    }

    /** Недорубана частина стовбура — з того самого зрубу, що й малюється на його кінці */
    private static HingeFibres fibres(WoodBodyEntity e, State s, CompoundTag h) {
        List<HingeFibres.Log> logs = new ArrayList<>();
        for (Part p : e.body.parts) {
            if (p.gone || p.kind != Part.PIECE || p.piece.carve == null) continue;
            for (Carve c = p.piece.carve; c != null; c = c.other) {
                if (c.hi == null || c.lo != null || c.m[0] != 1 || c.m[4] != 1 || c.m[8] != 1) continue;        // не низ стовбура, що стояв
                float[] o = c.point(p.piece, new float[]{ 0, 0, 0 });
                float x = (float) p.c.x + (o[0] - p.piece.x - p.piece.sx / 2F) / 16, y = (float) p.c.y + (o[1] - p.piece.y - p.piece.sy / 2F) / 16,
                        z = (float) p.c.z + (o[2] - p.piece.z - p.piece.sz / 2F) / 16;
                if (Math.abs(y + c.at / 16F) < 0.6F) logs.add(new HingeFibres.Log(x, y, z, c.hi, c.quad, c.at));             // саме той зруб, на якому хилиться
            }
        }
        s.of = e;
        for (HingeFibres.Log l : logs) {
            s.leaning = true;
            s.cut = l.y() + l.at() / 16F;
            s.cutPx = l.at();
            STUMPS.put(BlockPos.containing(s.stump.x + l.x() + 0.5, s.stump.y + l.y() + 0.5, s.stump.z + l.z() + 0.5), s);
        }
        return HingeFibres.of(logs, h.getFloat("DX"), h.getFloat("DZ"), e.getUUID().getLeastSignificantBits());
    }

    /** Тягнуться й рвуться; з кожного летять тріски (скалки зламу лишаються — вони частина дерева, `Notch.shards`) */
    private static void tear(WoodBodyEntity e, State s, CompoundTag h) {
        boolean fresh = false;
        if (s.stump == null) {
            if (h.isEmpty()) return;
            s.stump = new Vec3(h.getDouble("X"), h.getDouble("Y"), h.getDouble("Z"));
            s.fibres = fibres(e, s, h);
            fresh = true;
        }
        HingeFibres f = s.fibres;
        if (f == null) return;
        Vector3f off = e.position().subtract(s.stump).toVector3f();
        BlockState st = WoodPiece.block(wood(e), true).defaultBlockState();
        RandomSource r = e.level().random;
        var dust = new BlockParticleOption(Felling.SAWDUST.get(), st);
        for (HingeFibres.Slat k : f.tick(e.curQ, off, e.tickCount, !h.isEmpty(), fresh)) {
            Vector3f at = f.breakAt(k, e.curQ, off);
            for (int n = amount(FIBRE_DUST); n > 0; n--) chip(e, dust, s.stump, at, r);
        }
        if (f.done(e.tickCount)) s.fibres = null;
    }

    private static void chip(WoodBodyEntity e, BlockParticleOption dust, Vec3 stump, Vector3f at, RandomSource r) {
        e.level().addParticle(dust, stump.x + at.x, stump.y + at.y, stump.z + at.z, r.nextGaussian() * 0.05, 0.03 + r.nextDouble() * 0.09, r.nextGaussian() * 0.05);
    }

    /** origin — де зараз малюється тіло; pose — там само, ще не повернуто */
    static void drawFibres(WoodBodyEntity e, Quaternionf q, Vec3 origin, float partial, PoseStack pose, MultiBufferSource buf) {
        State s = state(e);
        if (s == null || s.fibres == null) return;
        Vector3f off = origin.subtract(s.stump).toVector3f();
        TextureAtlasSprite t = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS)
                .apply(new ResourceLocation(com.gigongibus.hungrycows.HungryCowsMod.MODID, "block/fresh_cut/fibre_" + wood(e)));
        VertexConsumer vc = buf.getBuffer(RenderType.solid());
        int sky = 0, block = 0;                                       // найсвітліше довкола пня: сам пень і стовбур світла не пускають
        for (int dx = -2; dx <= 2; dx += 2) for (int dz = -2; dz <= 2; dz += 2) {
            int l = LevelRenderer.getLightColor(e.level(), BlockPos.containing(s.stump.x + dx, s.stump.y + 0.2, s.stump.z + dz));
            block = Math.max(block, l & 0xFFFF);
            sky = Math.max(sky, l >>> 16);
        }
        int light = block | sky << 16;
        Matrix4f m = pose.last().pose();
        s.fibres.draw(q, off, e.tickCount + partial, (v, dim) -> {
            for (float[] p : v) vc.vertex(m, p[0] - off.x, p[1] - off.y, p[2] - off.z).color(dim, dim, dim, 1F).uv(t.getU(p[3]), t.getV(p[4]))
                    .uv2(light).normal(0, 1, 0).endVertex();
        });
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
        int step = Math.max(1, logs.size() / HAZE_LOGS), n = 0;
        float all = 0;
        for (int i = 0; i < logs.size(); i += step) {
            Vector3f c = at(e, logs.get(i));
            BlockPos g = BlockPos.containing(c.x, c.y, c.z);
            int air = 0;
            for (; air < 8 && level.getBlockState(g).isAir(); air++) g = g.below();
            BlockState ground = level.getBlockState(g);
            if (ground.isAir() || !level.getFluidState(g).isEmpty()) continue;
            Soil soil = soil(level, g);
            all += soil.dust;
            n++;
            float much = Math.min(1, soil.dust / SOIL_SAND), want = HAZE_PER_LOG * soil.dust * (0.5F + 0.5F * strength);
            for (int k = amount((int) (want + r.nextFloat())); k > 0; k--) {
                double a = r.nextDouble() * Math.PI * 2, far = 0.6 + r.nextDouble() * (0.6 + 1.6 * big) * (1 + 0.6 * much) + Math.min(3, air), v = 0.04 + r.nextDouble() * (0.12 + 0.2 * big) * (0.5 + strength);
                HazeParticle.add(level, c.x + Math.cos(a) * far, g.getY() + 1.15 + r.nextDouble() * (0.4 + 0.8 * much), c.z + Math.sin(a) * far, Math.cos(a) * v, 0.01 + r.nextDouble() * (0.05 + 0.08 * big), Math.sin(a) * v,
                        soil.color, (0.9F + 1.3F * r.nextFloat()) * (0.7F + 0.5F * strength) * (1 + big) * Mth.lerp(much, 0.8F, DUST_WIDE), Mth.lerp(much, 0.7F, DUST_LONG));
            }
        }
        s.leafy = Mth.lerp(Mth.clamp(n == 0 ? 0 : all / n, 0, 1), LEAVES_GREEN, 1);
        List<Part> crown = new ArrayList<>();
        for (Part p : e.body.parts) if (p.leaf && p.state != null) crown.add(p);
        if (!crown.isEmpty()) for (int k = amount((int) Math.min(BURST_MAX, crown.size() * BURST * s.leafy * (0.4F + 0.6F * strength))); k > 0; k--) {
            Part p = crown.get(r.nextInt(crown.size()));
            Vector3f c = at(e, p);
            level.addParticle(Felling.leafFx(p.state, ParticleTypes.FALLING_DUST), c.x + r.nextGaussian() * 1.4, c.y + 0.3 + r.nextDouble() * 2.5, c.z + r.nextGaussian() * 1.4, 0, 0, 0);
        }
    }

    /** Земля під деревом: скільки з неї пилу й якого він кольору */
    public record Soil(float dust, int color) { }

    /** Скільки пилу дає сам блок (1 — середньо) */
    public static float dust(BlockState st) {
        if (st.is(BlockTags.SAND) || st.getBlock() instanceof ConcretePowderBlock) return SOIL_SAND;
        if (st.is(BlockTags.SNOW)) return SOIL_SNOW;
        if (st.is(Blocks.MUD) || st.is(Blocks.MUDDY_MANGROVE_ROOTS) || st.is(Blocks.CLAY) || st.is(Blocks.MOSS_BLOCK) || st.is(BlockTags.ICE)) return SOIL_WET;
        if (st.is(Blocks.GRAVEL) || st.is(Blocks.SOUL_SAND) || st.is(Blocks.SOUL_SOIL)) return SOIL_GRAVEL;
        if (st.is(BlockTags.TERRACOTTA)) return SOIL_CLAY;
        if (st.is(Blocks.GRASS_BLOCK) || st.is(Blocks.PODZOL) || st.is(Blocks.MYCELIUM)) return SOIL_GRASS;
        if (st.is(BlockTags.DIRT) || st.is(Blocks.FARMLAND) || st.is(Blocks.DIRT_PATH)) return SOIL_DIRT;
        return st.is(BlockTags.MINEABLE_WITH_PICKAXE) ? SOIL_STONE : SOIL_OTHER;
    }

    /** Земля довкола g разом із біомом і погодою; колір — того, з чого пилу найбільше (трава здіймає землю, а не зелень) */
    public static Soil soil(Level level, BlockPos g) {
        float sum = 0, red = 0, green = 0, blue = 0;
        int n = 0;
        for (int dx = -SOIL_AROUND; dx <= SOIL_AROUND; dx += SOIL_AROUND) for (int dz = -SOIL_AROUND; dz <= SOIL_AROUND; dz += SOIL_AROUND) {
            BlockPos p = null;
            for (int dy = 1; dy >= -1 && p == null; dy--) {           // верх землі: ±1 блок; трава, квіти — не земля; шар снігу — так
                BlockPos q = g.offset(dx, dy, dz);
                BlockState st = level.getBlockState(q);
                if (!st.getFluidState().isEmpty()) break;
                if (st.is(Blocks.SNOW) || !st.getCollisionShape(level, q).isEmpty() && !st.is(BlockTags.LEAVES) && !st.is(BlockTags.LOGS)) p = q;
            }
            n++;
            if (p == null) continue;
            BlockState st = level.getBlockState(p);
            float d = dust(st);
            int c = (st.is(Blocks.GRASS_BLOCK) ? Blocks.DIRT.defaultBlockState() : st).getMapColor(level, p).col;
            sum += d;
            red += d * (c >> 16 & 255); green += d * (c >> 8 & 255); blue += d * (c & 255);
        }
        if (sum <= 0) return new Soil(0, 0x976D4D);
        int color = (int) (red / sum) << 16 | (int) (green / sum) << 8 | (int) (blue / sum);
        var biome = level.getBiome(g);
        float k = !biome.value().hasPrecipitation() ? DRY_BIOME : biome.value().getModifiedClimateSettings().downfall() > 0.85F ? WET_BIOME : 1;
        if (level.isRainingAt(g.above())) k *= RAINING;
        return new Soil(sum / n * k, color);
    }

    /** Ще кілька секунд з повітря сипле тим, що обламалось: листя, глиця, крихти гілля */
    private static void rain(WoodBodyEntity e, State s) {
        float left = s.rain-- / (float) RAIN_TICKS;
        List<Part> parts = e.body.parts;
        int leaves = 0;
        for (Part p : parts) if (p.leaf) leaves++;
        if (leaves == 0) return;
        RandomSource r = e.level().random;
        float n = Math.min(RAIN_MAX, leaves * RAIN_LEAF) * s.leafy * left * left, bark = Math.min(RAIN_MAX, leaves * RAIN_BARK) * left * left;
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
                    HazeParticle.add(level, c.x + r.nextGaussian() * 0.7, top + 0.3, c.z + r.nextGaussian() * 0.7, r.nextGaussian() * 0.07, (0.1 + 0.45 * r.nextDouble()) * power, r.nextGaussian() * 0.07, -1, 1.4F + r.nextFloat(), 1);
            }
            s.wet[i] = in;
        }
    }
}
