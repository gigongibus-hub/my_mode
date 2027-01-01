package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.gigongibus.hungrycows.fell.FellingCutBlockEntity;
import com.gigongibus.hungrycows.phys.Part;
import com.gigongibus.hungrycows.phys.RigidBody;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * Полум'я на дереві (Fij, 1.01: «якщо дерево лежить, полум'я повинно йти вверх, а не боком»). Низ кожного язика лежить рівно на самій колоді —
 * під тим самим кутом, що й вона, — а верх завжди тягнеться прямо вгору, хоч як дерево лежить. Картинка — вогонь гри; на обвугленому тліють жаринки.
 */
public final class Flames {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    private static final float TOP_FROM = 0.3F;         // бік, що дивиться вгору хоч на стільки, — полум'я стоїть на ньому
    private static final float SIDE_FROM = -0.5F;       // … а від стількох — лиже бік знизу вгору; нижні боки не горять
    private static final float HIGH = 1.15F, LOW = 0.35F;       // заввишки (бл.): на цілій колоді / на тонкій паличці
    private static final float SIDE_MORE = 0.3F;        // по боку — на стільки вище за сам бік
    private static final float STEEP = 0.8F;            // ребро, крутіше за це, свого язика не має
    private static final float BUSH_LOW = 0.6F, BUSH_TALL = 1.7F, BUSH_ASIDE = 0.5F;   // язики на листі: від такої до такої висоти; наскільки збоку
    private static final float EDGE_UP = 0.6F;        // обидва ребра боку крутіші за це — колода лежить ребром угору
    private static final float LEAN = 0.1F;             // язики з країв трохи сходяться догори
    private static final float INSET = 0.06F;           // … і стоять на стільки від краю
    private static final float FULL_AT = 0.12F, FADE_AT = 0.85F;  // розгорілось, коли обгоріло стільки; під кінець стихає
    private static final float GROW = 0.06F;            // за тік
    private static final float EMBER_FROM = 0.1F;       // жаринки видно, коли обгоріло стільки
    private static final float BLACK = 0.16F, BLACK_AT = 0.55F;  // наскільки темне обвуглене і коли вже таке
    private static final int FULL_BRIGHT = 0xF000F0;

    private Flames() {}

    /** Наскільки темніша деревина, що обгоріла */
    static float dark(float burn) {
        return burn <= 0 ? 1 : Mth.lerp(Mth.sqrt(Math.min(1, burn / BLACK_AT)), 1, BLACK);
    }

    private static float strength(boolean lit, float burn) {
        if (!lit) return 0;
        return (0.35F + 0.65F * Math.min(1, burn / FULL_AT)) * (burn > FADE_AT ? 1 - 0.6F * (burn - FADE_AT) / (1 - FADE_AT) : 1);
    }

    // ---------- щотіку (лише в грі гравця) ----------

    public static void tick(WoodBodyEntity e) {
        List<Part> lit = null;
        for (Part p : e.body.parts) {
            float to = p.gone ? 0 : strength(p.lit(), p.burn());
            p.flame += Mth.clamp(to - p.flame, -GROW, GROW);
            if (p.gone || !p.lit()) continue;
            if (lit == null) lit = new ArrayList<>();
            lit.add(p);
        }
        if (lit == null) return;
        RandomSource r = e.level().random;
        Vector3d c = new Vector3d();
        for (int k = Math.min(5, 1 + lit.size() / 10); k > 0; k--) {
            Part p = lit.get(r.nextInt(lit.size()));
            e.body.toWorld(p.c.x + (r.nextDouble() * 2 - 1) * p.hx, p.c.y + (r.nextDouble() * 2 - 1) * p.hy, p.c.z + (r.nextDouble() * 2 - 1) * p.hz, c);
            smokeAt(e.level(), c.x, c.y + 0.7, c.z, p.leaf, r);
        }
        if (r.nextInt(Math.max(6, 24 - lit.size())) == 0) {
            Part p = lit.get(r.nextInt(lit.size()));
            e.body.toWorld(p.c.x, p.c.y, p.c.z, c);
            crackle(e.level(), c.x, c.y, c.z, Math.min(2, 0.8F + lit.size() * 0.03F), r);
        }
    }

    /** Пень чи купа, що горить (`animateTick` блока) */
    public static void smoke(Level level, BlockPos pos, RandomSource r) {
        for (int i = 0; i < 3; i++) smokeAt(level, pos.getX() + r.nextDouble(), pos.getY() + 0.7 + r.nextDouble() * 0.4, pos.getZ() + r.nextDouble(), false, r);
        if (r.nextInt(6) == 0) crackle(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 1, r);
    }

    private static void smokeAt(Level level, double x, double y, double z, boolean leaf, RandomSource r) {
        float n = r.nextFloat();
        if (n < 0.3F) level.addParticle(ParticleTypes.LARGE_SMOKE, x, y + 0.3, z, 0, 0.02, 0);
        else if (n < 0.34F) level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, x, y + 0.5, z, 0, 0.06, 0);
        else if (n < 0.44F) level.addParticle(ParticleTypes.SMALL_FLAME, x, y, z, (r.nextDouble() - 0.5) * 0.03, 0.04 + r.nextDouble() * 0.04, (r.nextDouble() - 0.5) * 0.03);
        else if (!leaf && n < 0.455F) level.addParticle(ParticleTypes.LAVA, x, y - 0.2, z, 0, 0, 0);
    }

    private static void crackle(Level level, double x, double y, double z, float volume, RandomSource r) {
        level.playLocalSound(x, y, z, SoundEvents.FIRE_AMBIENT, SoundSource.BLOCKS, volume + r.nextFloat() * 0.5F, r.nextFloat() * 0.7F + 0.3F, false);
    }

    // ---------- малюнок ----------

    /** Які боки частин відкриті; пам'ятається, поки частини ті самі */
    private record Open(RigidBody body, int gone, byte[] sides) {}

    private static byte[] open(WoodBodyEntity e) {
        List<Part> all = e.body.parts;
        int gone = 0;
        for (Part p : all) if (p.gone) gone++;
        if (e.clientFire instanceof Open o && o.body == e.body && o.gone == gone) return o.sides;
        byte[] s = new byte[all.size()];
        it.unimi.dsi.fastutil.longs.LongOpenHashSet cells = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (Part p : all) if (!p.gone && p.piece == null) cells.add(cell(p, 0, 0, 0));
        for (int i = 0; i < s.length; i++) {
            Part p = all.get(i);
            if (p.gone) continue;
            if (p.leaf) {                                            // крона: зовні — ті боки, за якими немає іншого листка чи колоди
                for (Direction d : Direction.values()) if (!cells.contains(cell(p, d.getStepX(), d.getStepY(), d.getStepZ()))) s[i] |= (byte) (1 << d.ordinal());
                continue;
            }
            for (Direction d : Direction.values()) {
                double k = p.h(d.getAxis().ordinal()) + 0.05;
                boolean shut = false;
                for (Part o : all) if (o != p && !o.gone && !o.leaf && o.contains(p.c.x + d.getStepX() * k, p.c.y + d.getStepY() * k, p.c.z + d.getStepZ() * k, 0)) { shut = true; break; }
                if (!shut) s[i] |= (byte) (1 << d.ordinal());
            }
        }
        e.clientFire = new Open(e.body, gone, s);
        return s;
    }

    private static long cell(Part p, int dx, int dy, int dz) {
        return BlockPos.asLong((int) Math.round((p.c.x + dx) * 2), (int) Math.round((p.c.y + dy) * 2), (int) Math.round((p.c.z + dz) * 2));
    }

    static void draw(WoodBodyEntity e, Quaternionf q, PoseStack pose, MultiBufferSource buf) {
        boolean any = false;
        for (Part p : e.body.parts) if (!p.gone && p.flame > 0.02F) { any = true; break; }
        if (!any) return;
        byte[] open = open(e);
        Pen pen = new Pen(pose.last(), buf.getBuffer(RenderType.cutout()), q);
        for (int i = 0; i < open.length; i++) {
            Part p = e.body.parts.get(i);
            if (p.gone || p.flame <= 0.02F) continue;
            pen.seed = (e.getId() * 31 + i * 7919) & 0xFFFF;
            Vector3f c = new Vector3f((float) p.c.x, (float) p.c.y, (float) p.c.z), h = new Vector3f((float) p.hx, (float) p.hy, (float) p.hz);
            if (p.leaf) { pen.bush(c, open[i], p.flame); continue; }
            pen.wood(c, h, open[i], p.flame);
            if (p.piece == null || p.piece.carve == null) pen.embers(c, h, open[i], p.burn());
        }
    }

    static void draw(FellingCutBlockEntity be, PoseStack pose, MultiBufferSource buf) {
        if (!be.lit() || be.getLevel() == null || be.solid().isEmpty()) return;
        AABB a = be.solid().bounds();
        byte open = 0;
        for (Direction d : Direction.values()) {
            BlockPos n = be.getBlockPos().relative(d);
            if (d == Direction.UP && a.maxY < 0.99 || !be.getLevel().getBlockState(n).isSolidRender(be.getLevel(), n) && !(be.getLevel().getBlockEntity(n) instanceof FellingCutBlockEntity))
                open |= (byte) (1 << d.ordinal());
        }
        Pen pen = new Pen(pose.last(), buf.getBuffer(RenderType.cutout()), new Quaternionf());
        pen.seed = (int) be.getBlockPos().asLong() & 0xFFFF;
        pen.wood(new Vector3f((float) (a.minX + a.maxX) / 2, (float) (a.minY + a.maxY) / 2, (float) (a.minZ + a.maxZ) / 2),
                new Vector3f((float) a.getXsize() / 2, (float) a.getYsize() / 2, (float) a.getZsize() / 2), open, strength(true, be.burn()));
    }

    static void draw(WoodPileBlockEntity be, PoseStack pose, MultiBufferSource buf) {
        if (!be.lit()) return;
        Pen pen = new Pen(pose.last(), buf.getBuffer(RenderType.cutout()), new Quaternionf());
        List<WoodPiece> all = be.pieces();
        for (int i = 0; i < all.size(); i++) {
            WoodPiece w = all.get(i);
            if (!w.lit) continue;
            byte open = 0;
            float cx = w.x + w.sx / 2F, cy = w.y + w.sy / 2F, cz = w.z + w.sz / 2F;
            for (Direction d : Direction.values()) {
                float k = w.size(d.getAxis()) / 2F + 0.5F;
                boolean shut = false;
                for (WoodPiece o : all) shut |= o != w && o.contains(cx + d.getStepX() * k, cy + d.getStepY() * k, cz + d.getStepZ() * k, 0);
                if (!shut) open |= (byte) (1 << d.ordinal());
            }
            pen.seed = (int) (be.getBlockPos().asLong() + i * 7919L) & 0xFFFF;
            Vector3f c = new Vector3f(cx / 16, cy / 16, cz / 16), h = new Vector3f(w.sx / 32F, w.sy / 32F, w.sz / 32F);
            pen.wood(c, h, open, strength(true, w.burn));
            if (w.carve == null) pen.embers(c, h, open, w.burn);
        }
    }

    /** Малює язики: усе рахується в системі дерева, повертається разом із ним, а «вгору» — справжнє */
    private static final class Pen {
        private final PoseStack.Pose at;
        private final VertexConsumer vc;
        private final Quaternionf q;
        private final TextureAtlasSprite[] fire = new TextureAtlasSprite[2];
        private final TextureAtlasSprite ember;
        private final float time = (System.nanoTime() / 1_000_000L % 1_000_000L) / 1000F;
        int seed;

        Pen(PoseStack.Pose at, VertexConsumer vc, Quaternionf q) {
            this.at = at;
            this.vc = vc;
            this.q = q;
            var atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS);
            for (int i = 0; i < 2; i++) fire[i] = atlas.apply(new ResourceLocation("minecraft", "block/fire_" + i));
            ember = atlas.apply(new ResourceLocation(HungryCowsMod.MODID, "block/ember"));
        }

        private static Vector3f axis(int a) { return new Vector3f(a == 0 ? 1 : 0, a == 1 ? 1 : 0, a == 2 ? 1 : 0); }

        /** Брусок c ± h; open — біт на кожен відкритий бік */
        void wood(Vector3f c, Vector3f h, byte open, float power) {
            Vector3f mid = q.transform(new Vector3f(c));
            for (Direction d : Direction.values()) {
                if ((open >> d.ordinal() & 1) == 0) continue;
                int n = d.getAxis().ordinal(), a = (n + 1) % 3, b = (n + 2) % 3;
                Vector3f nw = q.transform(new Vector3f(d.getStepX(), d.getStepY(), d.getStepZ())), face = new Vector3f(mid).fma(h.get(n), nw);
                Vector3f aw = q.transform(axis(a)), bw = q.transform(axis(b));
                if (nw.y > TOP_FROM) {
                    top(face, aw, h.get(a), bw, h.get(b), nw.y * power, d.ordinal());
                    top(face, bw, h.get(b), aw, h.get(a), nw.y * power, d.ordinal() + 8);
                } else if (nw.y > SIDE_FROM) {
                    // лиже бік: низ — уздовж нижнього краю
                    boolean flat = Math.abs(aw.y) <= Math.abs(bw.y);
                    Vector3f along = flat ? aw : bw, rise = flat ? bw : aw;
                    float half = h.get(flat ? a : b), up = h.get(flat ? b : a);
                    if (Math.abs(along.y) > EDGE_UP) {              // торець колоди, що лежить ребром угору: косий квадрат — низ рівно
                        along = new Vector3f(-nw.z, 0, nw.x).normalize();
                        rise = new Vector3f(0, 1, 0).fma(-nw.y, nw).normalize();
                        half = Math.max(h.get(a), h.get(b)) * 0.9F;
                        up = half * 0.6F;
                    }
                    if (rise.y < 0) rise.negate();
                    float high = (2 * up * rise.y + SIDE_MORE * Math.min(1, half * 2 + 0.3F)) * power * flicker(d.ordinal());
                    Vector3f low = new Vector3f(face).fma(-up, rise).fma(0.02F, nw);
                    sheet(low, along, half, new Vector3f(nw).mul(0.05F + Math.max(0, -nw.y) * high * 1.05F), high, d.ordinal());
                }
            }
        }

        /** Три язики вздовж along: посередині й біля країв */
        private void top(Vector3f face, Vector3f along, float half, Vector3f across, float wide, float power, int salt) {
            if (Math.abs(along.y) > STEEP) return;
            float high = Mth.lerp(Math.min(1, Math.max(half, wide) * 2), LOW, HIGH) * (0.55F + 0.45F * Math.min(1, wide * 2)) * power;
            for (int s = -1; s <= 1; s++) {
                if (s == 0 && wide < 0.2F) continue;
                float off = s * Math.max(0, wide - INSET);
                Vector3f low = new Vector3f(face).fma(off, across);
                float hi = high * flicker(salt + s * 3) * (s == 0 ? 1.12F : 0.95F);
                sheet(low, along, half, new Vector3f(across).mul(-s * LEAN * hi).setComponent(1, 0), hi, salt + s + 20);
            }
        }

        /** Листок: два язики навхрест — усередині, а зовні крони — ще й над ним і по боках */
        void bush(Vector3f c, byte open, float power) {
            Vector3f mid = q.transform(new Vector3f(c));
            for (Direction d : Direction.values()) {
                if ((open >> d.ordinal() & 1) == 0) continue;
                int k = seed * 31 + d.ordinal() * 57 & 0xFF;         // язики по кроні — нерівно: де вищий, де нижчий, де немає
                if (d != Direction.UP && k % 5 == 0) continue;
                float tall = BUSH_LOW + (BUSH_TALL - BUSH_LOW) * (k >> 2 & 15) / 15F, aside = ((k >> 1 & 7) / 7F - 0.5F) * BUSH_ASIDE;
                Vector3f nw = q.transform(new Vector3f(d.getStepX(), d.getStepY(), d.getStepZ()));
                if (nw.y > 0.6F) {
                    Vector3f low = new Vector3f(mid).fma(0.42F, nw);
                    for (int s = -1; s <= 1; s += 2) sheet(low, new Vector3f(0.7071F, 0, 0.7071F * s), 0.6F, new Vector3f(), HIGH * tall * power * flicker(s + 6), s + 9);
                } else if (Math.abs(nw.y) < 0.5F) {
                    Vector3f along = new Vector3f(-nw.z, 0, nw.x).normalize();
                    sheet(new Vector3f(mid).fma(0.52F, nw).fma(aside, along).add(0, -0.45F + aside * 0.8F, 0), along, 0.5F, new Vector3f(nw).mul(0.06F), 1.05F * tall * power * flicker(d.ordinal()), d.ordinal() + 11);
                }
            }
            mid.y -= 0.45F;
            for (int s = -1; s <= 1; s += 2) sheet(mid, new Vector3f(0.7071F, 0, 0.7071F * s), 0.68F, new Vector3f(), HIGH * 1.1F * power * flicker(s + 2), s + 3);
        }

        private float flicker(int salt) {
            return 0.9F + 0.1F * Mth.sin(time * 7 + seed * 1.7F + salt * 2.3F);
        }

        /** Один язик: низ — відрізок low ± along·half, верх — рівно вгору на high (і lean убік); видно з обох боків */
        private void sheet(Vector3f low, Vector3f along, float half, Vector3f lean, float high, int salt) {
            if (high < 0.03F) return;
            int k = seed + salt * 13 & 0xFF;
            TextureAtlasSprite t = fire[k & 1];
            float span = Math.min(16, 32 * half * Math.max(1, HIGH / high)), from = (16 - span) * ((k >> 1 & 7) / 7F);
            float u0 = t.getU(from + 0.02F), u1 = t.getU(from + span - 0.02F), v0 = t.getV(0.02F), v1 = t.getV(15.98F);
            if ((k >> 4 & 1) == 1) { float u = u0; u0 = u1; u1 = u; }
            Vector3f a = new Vector3f(low).fma(-half, along), b = new Vector3f(low).fma(half, along);
            float sway = Mth.sin(time * 2.1F + seed + salt) * 0.03F;
            Vector3f up = new Vector3f(lean).add(sway, high, sway);
            Vector3f c = new Vector3f(b).add(up), d = new Vector3f(a).add(up);
            put(a, u0, v1); put(b, u1, v1); put(c, u1, v0); put(d, u0, v0);
            put(d, u0, v0); put(c, u1, v0); put(b, u1, v1); put(a, u0, v1);
        }

        private void put(Vector3f p, float u, float v) {
            vc.vertex(at.pose(), p.x, p.y, p.z).color(1F, 1F, 1F, 1F).uv(u, v).uv2(FULL_BRIGHT).normal(at.normal(), 0, 1, 0).endVertex();
        }

        /** Жаринки в тріщинах обвугленої колоди */
        void embers(Vector3f c, Vector3f h, byte open, float burn) {
            float k = Mth.clamp((burn - EMBER_FROM) * 4, 0, 1);
            if (k <= 0) return;
            for (Direction d : Direction.values()) {
                if ((open >> d.ordinal() & 1) == 0) continue;
                int n = d.getAxis().ordinal(), a = (n + 1) % 3, b = (n + 2) % 3;
                float du = Math.min(16, h.get(a) * 32), dv = Math.min(16, h.get(b) * 32), ou = (16 - du) * ((seed >> 2 & 3) / 3F), ov = (16 - dv) * ((seed >> 4 & 3) / 3F);
                boolean flip = d.getAxisDirection() == Direction.AxisDirection.POSITIVE;
                for (int i = 0; i < 4; i++) {
                    int w = flip ? i : 3 - i;
                    boolean ua = w == 1 || w == 2, vb = w >= 2;
                    Vector3f v = new Vector3f(c);
                    v.setComponent(n, c.get(n) + (flip ? 1 : -1) * (h.get(n) + 0.004F));
                    v.setComponent(a, c.get(a) + (ua ? 1 : -1) * h.get(a));
                    v.setComponent(b, c.get(b) + (vb ? 1 : -1) * h.get(b));
                    q.transform(v);
                    vc.vertex(at.pose(), v.x, v.y, v.z).color(k, k, k, 1F).uv(ember.getU(ou + (ua ? du - 0.02F : 0.02F)), ember.getV(ov + (vb ? dv - 0.02F : 0.02F)))
                            .uv2(FULL_BRIGHT).normal(at.normal(), 0, 1, 0).endVertex();
                }
            }
        }
    }
}
