package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.InventoryMenu;

import java.util.List;

/**
 * Купа шматків (Fij): кожен шматок — брусок з текстурами темного дуба: де була кора — кора, де розкололи вздовж волокон —
 * свіже дерево, торці — кільця (з того місця колоди, звідки шматок, тож візерунок «складається»).
 */
public class WoodPileRenderer implements BlockEntityRenderer<WoodPileBlockEntity> {
    /** Текстури за видом дерева шматка: кора, розкол (обтесана), торець */
    private static final java.util.Map<String, ResourceLocation[]> TEX = new java.util.HashMap<>();

    private static ResourceLocation[] tex(String wood) {
        return TEX.computeIfAbsent(wood, w -> new ResourceLocation[]{ new ResourceLocation("minecraft", "block/" + w + "_log"),
                new ResourceLocation("minecraft", "block/stripped_" + w + "_log"), new ResourceLocation("minecraft", "block/" + w + "_log_top"),
                new ResourceLocation("minecraft", "block/stripped_" + w + "_log_top") });
    }

    /** Торець: звичайний або великий 32×32 — одні кільця на весь товстий стовбур (Fij, 2.01; `tools/make_big_log_textures.py`) */
    private static TextureAtlasSprite end(WoodPiece w) {
        var atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS);
        return w.heart != 0 ? big(w.wood, w.anyBark()) : atlas.apply(tex(w.wood)[w.anyBark() ? 2 : 3]);      // без кори — зріз обтесаної, без темного кільця
    }

    static TextureAtlasSprite big(String wood, boolean bark) {
        return Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(new ResourceLocation(com.gigongibus.hungrycows.HungryCowsMod.MODID, "block/big_log/" + wood + (bark ? "_top" : "_bare_top")));
    }

    static boolean isBig(TextureAtlasSprite t) { return t.contents().width() > 16; }

    /** Місце на торці (пікс. від краю великого перерізу 32×32, уздовж першої й другої осі грані) → u, v (0…16) великого малюнка */
    static float[] bigUV(float a, float b) { return new float[]{ a / 2, 16 - b / 2 }; }

    private static float[] bigUV(WoodPiece w, float[] v) {
        float[] r = new float[2];
        int i = 0;
        for (Direction.Axis a : Direction.Axis.values()) if (a != w.grain) r[i++] = v[a.ordinal()] - w.pos(a) + w.inBig(a);
        return bigUV(r[0], r[1]);
    }

    public static final float GAP = 0F;               // щілина між шматками (Fij, 18.11: «дивно, ніби повітря» — було 0,2; тепер чорна лінія)
    public static final float SEAM_OUT = 0.04F;      // лінія стику трохи над поверхнею (пікс.), щоб не ховалась у грані
    public static final float SEAM_DARK = 0.03F;     // колір лінії стику (майже чорний)
    public static final float SEAM_OUT_FAR = 0.004F; // …і ще стільки за кожен блок відстані (далеко гра гірше розрізняє глибину)
    public static final float SEAM_WIDTH = 0.18F;    // ширина лінії стику на кожному шматку (пікс. дерева)
    public static final float NOTCH_WIDTH = 0.4F;    // ширина риски засічки (пікс. дерева)
    public static final float SEAM_FADE = 16, SEAM_GONE = 48;   // з такої відстані (блоки) лінії починають танути / їх уже не видно

    private static float gap(WoodPiece w, Direction d, float g) {
        return (w.cut >> d.get3DDataValue() & 1) != 0 ? g : 0;
    }

    public WoodPileRenderer(BlockEntityRendererProvider.Context ctx) {
    }

    private static float shade(Direction d) {
        return switch (d) { case UP -> 1F; case DOWN -> 0.5F; case NORTH, SOUTH -> 0.8F; default -> 0.6F; };
    }

    @Override
    public void render(WoodPileBlockEntity be, float partial, PoseStack pose, MultiBufferSource buf, int light, int overlay) {
        // шматок, що щойно ліг, — плавно довертається зі свого місця (Fij, 23.12: «різко розвертається»)
        List<WoodPiece> lying = be.pieces(), moving = new java.util.ArrayList<>();
        long now = System.nanoTime();
        for (WoodPiece w : be.pieces())
            if (w.fromMove != null && now - w.fromNanos < (WoodPileBlockEntity.HOLD_TICKS + WoodPileBlockEntity.GLIDE_TICKS) * 50_000_000L) moving.add(w);
        if (!moving.isEmpty()) {
            lying = new java.util.ArrayList<>(be.pieces());
            lying.removeAll(moving);
        }
        for (int i = 0; i < be.pieces().size(); i++) if (SandingScreen.takes(be.getBlockPos(), i)) {   // держак шліфують — він перед очима, не тут
            WoodPiece taken = be.pieces().get(i);
            lying = new java.util.ArrayList<>(lying);
            lying.removeIf(w -> w == taken);
            moving.removeIf(w -> w == taken);
        }
        if (!lying.isEmpty()) drawPile(lying, be.strings(), pose, buf, light, true, true, be.getLevel() == null ? null : new BlockLight(be.getLevel(), be.getBlockPos()), be.getLevel());
        if (be.snow() && moving.isEmpty() && be.getLevel() != null) {
            SnowMesh.draw(be.snowMesh(), pose.last(), buf.getBuffer(RenderType.solid()), new BlockLight(be.getLevel(), be.getBlockPos()), be.getLevel(), null);
        }
        for (WoodPiece w : lying) GardenRenderer.draw(w, pose, buf, light, be.getLevel(), be.getBlockPos());
        VesselRenderer.draw(be.pools, pose, buf, light, be.getLevel(), be.getBlockPos());
        Flames.draw(be, pose, buf);
        for (WoodPiece w : moving) {
            float k = 1 - WoodBodyRenderer.smooth(((now - w.fromNanos) / 5.0E7F - WoodPileBlockEntity.HOLD_TICKS) / WoodPileBlockEntity.GLIDE_TICKS);
            float cx = (w.x + w.sx / 2F) / 16, cy = (w.y + w.sy / 2F) / 16, cz = (w.z + w.sz / 2F) / 16;
            pose.pushPose();
            pose.translate(cx + w.fromMove.x * k, cy + w.fromMove.y * k, cz + w.fromMove.z * k);
            pose.mulPose(new org.joml.Quaternionf().slerp(w.fromTurn, k));
            pose.translate(-cx, -cy, -cz);
            drawPiece(w, buf.getBuffer(RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS)), pose.last(), light, true);
            drawCuts(w, pose, buf, light);
            pose.popPose();
        }
    }

    /** Уся купа: шматки, нитки, стики, засічки (і в світі, і в'язанка в руці чи інвентарі — `WoodItemRenderer`) */
    public static void drawPile(List<WoodPiece> all, int strings, PoseStack pose, MultiBufferSource buf, int light, boolean shaded, boolean seams) {
        drawPile(all, strings, pose, buf, light, shaded, seams, null, null);
    }

    /** lit — купа стоїть у світі: світло й тіні, як у сусідніх блоків */
    private static void drawPile(List<WoodPiece> all, int strings, PoseStack pose, MultiBufferSource buf, int light, boolean shaded, boolean seams, BlockLight lit,
                                 net.minecraft.world.level.Level level) {
        PoseStack.Pose p = pose.last();
        if (lit != null) {
            VertexConsumer solid = buf.getBuffer(RenderType.solid());
            for (WoodPiece w : all) drawPiece(w, solid, p, lit, level, new org.joml.Quaternionf());
        }
        VertexConsumer vc = buf.getBuffer(RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS));
        if (lit == null) for (WoodPiece w : all) drawPiece(w, vc, p, light, shaded);
        if (strings > 0) strings(all, strings, vc, p, light);   // до ліній: інший буфер закінчує цей
        if (!seams) return;
        // стики (Fij): де шматок торкається іншого або це грань розрубу — чорна лінія по краю грані
        for (WoodPiece w : all) {
            int seams6 = w.cut;
            for (Direction d : Direction.values())
                for (int i = 0; (seams6 >> d.get3DDataValue() & 1) == 0 && i < all.size(); i++)
                    if (all.get(i) != w && touches(w, all.get(i), d) && !oneLog(w, all.get(i), d)) seams6 |= 1 << d.get3DDataValue();
            ink(w, seams6, pose, buf, light);
        }
    }

    /**
     * Розруб на одному шматку (фізичне тіло, Fij 21.11): чорна лінія по краю граней розрубу й темна риска засічки — як у купі,
     * інакше розколота навпіл колода в тілі виглядала цілою.
     */
    public static void drawCuts(WoodPiece w, PoseStack pose, MultiBufferSource buf, int light) {
        if (w.cut == 0 && w.notchAxis < 0) return;
        ink(w, w.cut, pose, buf, light);
    }

    /**
     * Чорні лінії по краях граней seams6 (біт на грань) і риска засічки: смужки справжньої ширини на самому дереві. Раніше малювались
     * лініями гри, а ті завжди однаково товсті на екрані — здалеку закривали все дерево (Fij, 25.12). Далеко — тануть.
     */
    private static void ink(WoodPiece w, int seams6, PoseStack pose, MultiBufferSource buf, int light) {
        if (!w.plain()) seams6 = 0;                            // край зрубу нерівний — рівні лінії висіли б у повітрі
        if ((seams6 & 63) == 0 && w.notchAxis < 0) return;
        PoseStack.Pose p = pose.last();
        float[] mn = { w.x, w.y, w.z }, mx = { w.x + w.sx, w.y + w.sy, w.z + w.sz };
        float far = p.pose().transformPosition(new org.joml.Vector3f((mn[0] + mx[0]) / 32, (mn[1] + mx[1]) / 32, (mn[2] + mx[2]) / 32)).length();
        float alpha = Math.min(1, (SEAM_GONE - far) / (SEAM_GONE - SEAM_FADE));
        // тонша за піксель екрана лінія «рвалась» би й блимала — натомість рівно в піксель, але блідіша
        var mc = Minecraft.getInstance();
        float pixel = 32F * far * (float) Math.tan(Math.toRadians(mc.options.fov().get() / 2.0)) / Math.max(1, mc.getWindow().getHeight());
        float width = Math.max(SEAM_WIDTH, pixel * 1.05F), notch = Math.max(NOTCH_WIDTH, pixel * 1.05F), notchAlpha = alpha * NOTCH_WIDTH / notch;
        alpha *= SEAM_WIDTH / width;
        if (alpha < 0.1F) return;
        float out = SEAM_OUT + SEAM_OUT_FAR * far;
        VertexConsumer vc = buf.getBuffer(net.minecraft.client.renderer.Sheets.translucentCullBlockSheet());
        TextureAtlasSprite tex = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(STRING);
        for (Direction side : Direction.values()) {
            int n = side.getAxis().ordinal();
            for (Direction d : Direction.values()) {
                // край між гранями side і d — смужка на side, якщо лінія є хоч на одній з них
                if (w.heart != 0 && (w.heartTo(side) && (w.cut >> side.get3DDataValue() & 1) == 0 || w.heartTo(d) && (w.cut >> d.get3DDataValue() & 1) == 0)) continue;   // там іде далі той самий товстий стовбур
                if (d.getAxis() == side.getAxis() || ((seams6 >> d.get3DDataValue() | seams6 >> side.get3DDataValue()) & 1) == 0) continue;
                int a = d.getAxis().ordinal();
                boolean pos = d.getAxisDirection() == Direction.AxisDirection.POSITIVE;
                strip(vc, p, side, n, mn, mx, a, pos ? mx[a] - width : mn[a] - out, pos ? mx[a] + out : mn[a] + width, out, tex, alpha, light);
            }
            if (w.notchAxis >= 0 && w.notchAxis != n) {
                float at = mn[w.notchAxis] + w.notchAt;
                strip(vc, p, side, n, mn, mx, w.notchAxis, at - notch / 2, at + notch / 2, out, tex, notchAlpha, light);
            }
        }
    }

    /** Темна смужка на грані side: уздовж осі a — від from до to, далі — на всю грань */
    private static void strip(VertexConsumer vc, PoseStack.Pose p, Direction side, int n, float[] mn, float[] mx, int a, float from, float to, float out,
                              TextureAtlasSprite tex, float alpha, int light) {
        float[] lo = mn.clone(), hi = mx.clone();
        lo[a] = from; hi[a] = to;
        lo[n] -= out; hi[n] += out;
        float u = tex.getU(8), v = tex.getV(8);
        for (float[] c : corners(side, lo, hi))
            vc.vertex(p.pose(), c[0] / 16F, c[1] / 16F, c[2] / 16F).color(SEAM_DARK, SEAM_DARK, SEAM_DARK, alpha)
                    .uv(u, v).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light).normal(p.normal(), 0, 1, 0).endVertex();
    }

    static float[][] corners(Direction d, float[] lo, float[] hi) { return DugMesh.corners(d, lo, hi); }

    private static final ResourceLocation STRING = new ResourceLocation("minecraft", "block/white_wool");
    public static final float STRING_WIDTH = 0.8F;   // ширина нитки (пікс.)
    public static final float STRING_OUT = 0.05F;    // нитка над поверхнею шматка (пікс.)

    /**
     * Нитки (Fij): кільця навколо купи впоперек волокон — перша на ¼ довжини, друга на ¾. Fij: «вилазить за текстуру» — тепер
     * нитка лягає на кожен шматок, який перетинає, і лише на ті його грані, що зовні (не торкаються іншого шматка), впритул.
     */
    /** Один шматок (для фізичного тіла): грані з текстурами його дерева, як у купі */
    public static void drawPiece(WoodPiece w, VertexConsumer vc, PoseStack.Pose p, int light) {
        drawPiece(w, vc, p, light, true);
    }

    /**
     * shaded = false — без «запеченого» затінення граней (фізичне тіло, Fij: «обрубок темний»): світло там і так рахує гра за
     * поворотом, а колоди тіла теж малюються без нього — шматок виходив удвічі темнішим за колоди поруч.
     */
    public static void drawPiece(WoodPiece w, VertexConsumer vc, PoseStack.Pose p, int light, boolean shaded) {
        if (w.carve != null) { drawCarved(w, vc, p, null, null, null, light, shaded); return; }
        if (w.dug != null) { drawDug(w, vc, p, null, null, null, light, shaded); return; }
        var atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS);
        ResourceLocation[] rl = tex(w.wood);
        TextureAtlasSprite[] tex = { atlas.apply(rl[0]), atlas.apply(rl[1]), end(w) };   // без кори — зріз обтесаної, без темного кільця
        for (Direction d : Direction.values())
            face(vc, p, d, w, w.isSanded(d) ? atlas.apply(FellingCutRenderer.fresh(w.wood)) : tex[Math.max(0, Math.min(2, w.faces[d.get3DDataValue()]))], shaded ? shade(d) : 1F, light, shaded, null);
    }

    /** Шматок фізичного тіла: світло й тіні кожної точки — з `BodyLight` (як у блоків), turn — як він повернутий у світі */
    static void drawPiece(WoodPiece w, VertexConsumer vc, PoseStack.Pose p, FaceLight lit, net.minecraft.world.level.Level level, org.joml.Quaternionf turn) {
        if (w.carve != null) { drawCarved(w, vc, p, lit, level, turn, 0, false); return; }
        if (w.dug != null) { drawDug(w, vc, p, lit, level, turn, 0, false); return; }
        var atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS);
        ResourceLocation[] rl = tex(w.wood);
        TextureAtlasSprite[] tex = { atlas.apply(rl[0]), atlas.apply(rl[1]), end(w) };
        for (Direction d : Direction.values()) {
            if (w.inside(d)) {                                       // середина більшого дерева: як стінка вирізаного
                lit.carved(level, d, turn);
                face(vc, p, d, w, atlas.apply(FellingCutRenderer.fresh(w.wood)), DugMesh.shade(d, true), 0, false, lit);
                continue;
            }
            if (lit instanceof BlockLight b && !onEdge(w, d)) b.inner(d); else lit.face(level, d, turn);
            face(vc, p, d, w, w.isSanded(d) ? atlas.apply(FellingCutRenderer.fresh(w.wood)) : tex[Math.max(0, Math.min(2, w.faces[d.get3DDataValue()]))], 1F, 0, false, lit);
        }
    }

    /**
     * Шматок зі зрубом (`WoodPiece.carve`; Fij, 25.12): стовбур, що падає чи лежить, зламаний пень. lit — у фізичному тілі, null — у купі,
     * в руці (тоді light і shaded).
     */
    private static void drawCarved(WoodPiece w, VertexConsumer vc, PoseStack.Pose p, FaceLight lit, net.minecraft.world.level.Level level,
                                   org.joml.Quaternionf turn, int light, boolean shaded) {
        var atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS);
        ResourceLocation[] rl = tex(w.wood);
        TextureAtlasSprite[] tex = { atlas.apply(rl[w.anyBark() ? 0 : 1]), atlas.apply(FellingCutRenderer.fresh(w.wood)), end(w) };
        for (SnowShape.Cut c : SnowShape.cuts(w)) carved(w, c.of(), c.mesh(), tex, vc, p, lit, level, turn, light, shaded);
    }

    /** Вирізане зубилом (Fij, 1.01): зовні — та сама кора, розкол чи торець, що й були, всередині — свіже дерево */
    private static void drawDug(WoodPiece w, VertexConsumer vc, PoseStack.Pose p, FaceLight lit, net.minecraft.world.level.Level level,
                                org.joml.Quaternionf turn, int light, boolean shaded) {
        var atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS);
        ResourceLocation[] rl = tex(w.wood);
        TextureAtlasSprite fresh = atlas.apply(FellingCutRenderer.fresh(w.wood));
        TextureAtlasSprite[] tex = { atlas.apply(rl[0]), atlas.apply(rl[1]), end(w) };
        for (DugMesh.Quad q : DugMesh.of(w)) {
            Direction d = q.d();
            boolean inner = q.inner() || w.inside(d);
            if (lit != null) {
                if (inner) lit.carved(level, d, turn);
                else if (lit instanceof BlockLight b && !onEdge(w, d)) b.inner(d);
                else lit.face(level, d, turn);
            }
            TextureAtlasSprite t = inner || w.isSanded(d) ? fresh : tex[Math.max(0, Math.min(2, w.faces[d.get3DDataValue()]))];
            quad(vc, p, d, w, t, q.on(w, !q.inner() && inner), shaded ? shade(d) : 1F, inner ? q.shade(lit != null || !shaded) : 1F, light, shaded, lit, 1F);
        }
    }

    private static void carved(WoodPiece w, com.gigongibus.hungrycows.chop.Carve carve, java.util.List<CarvedLog.Quad> mesh, TextureAtlasSprite[] tex, VertexConsumer vc,
                               PoseStack.Pose p, FaceLight lit, net.minecraft.world.level.Level level, org.joml.Quaternionf turn, int light, boolean shaded) {
        boolean back = carve.mirrored();
        TextureAtlasSprite[] fresh = FellingCutRenderer.freshAll(w.wood);
        CarvedLog.draw(mesh, (d0, q, kind, dim) -> {
            Direction d = carve.dir(d0);
            TextureAtlasSprite t = CarvedLog.isCut(kind) ? fresh[CarvedLog.texture(kind)] : w.inside(d) ? fresh[0] : tex[kind];
            if (lit != null) { if (CarvedLog.isCut(kind)) lit.carved(level, d, turn); else lit.face(level, d, turn); }
            for (int i = 0; i < 4; i++) {
                float[] o = q[back ? 3 - i : i], v = carve.point(w, o);
                float c = dim;
                int l = light;
                if (lit != null) {
                    lit.at(v[0] / 16F, v[1] / 16F, v[2] / 16F);
                    c *= lit.bright;
                    l = lit.light;
                } else if (shaded && dim == 1) c *= shade(d);        // навскісні грані вже затінені за нахилом
                boolean flat = lit == null && shaded;
                float[] uv = isBig(t) && d.getAxis() == w.grain ? bigUV(w, v) : new float[]{ CarvedLog.u(d0, o), CarvedLog.v(d0, o) };
                vc.vertex(p.pose(), v[0] / 16F, v[1] / 16F, v[2] / 16F).color(c, c, c, 1F)
                        .uv(t.getU(uv[0]), t.getV(uv[1]))
                        .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(l)
                        .normal(p.normal(), flat ? 0 : d.getStepX(), flat ? 1 : d.getStepY(), flat ? 0 : d.getStepZ()).endVertex();
            }
        });
    }

    public static void drawStrings(List<WoodPiece> all, int count, PoseStack pose, MultiBufferSource buf, int light) {
        strings(all, count, buf.getBuffer(RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS)), pose.last(), light);
    }

    private static void strings(List<WoodPiece> all, int count, VertexConsumer vc, PoseStack.Pose p, int light) {
        float[] mn = { 16, 16, 16 }, mx = { 0, 0, 0 };
        int[] grainVol = new int[3];
        for (WoodPiece w : all) {
            int[] a = { w.x, w.y, w.z }, s = { w.sx, w.sy, w.sz };
            for (int k = 0; k < 3; k++) { mn[k] = Math.min(mn[k], a[k]); mx[k] = Math.max(mx[k], a[k] + s[k]); }
            grainVol[w.grain.ordinal()] += w.volume();
        }
        int g = 0;
        for (int k = 1; k < 3; k++) if (grainVol[k] > grainVol[g]) g = k;
        TextureAtlasSprite tex = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(STRING);
        for (int i = 0; i < count; i++) {
            float at = Math.round(mn[g] + (mx[g] - mn[g]) * (i == 0 ? 0.25F : 0.75F)) + 0.5F;
            for (WoodPiece w : all) {
                int[] a = { w.x, w.y, w.z }, s = { w.sx, w.sy, w.sz };
                if (at - STRING_WIDTH / 2 < a[g] || at + STRING_WIDTH / 2 > a[g] + s[g]) continue;   // нитка не на цьому шматку
                for (Direction d : Direction.values()) {
                    if (d.getAxis().ordinal() == g) continue;
                    boolean covered = false;
                    for (WoodPiece o : all) if (o != w && touches(w, o, d)) { covered = true; break; }
                    if (covered) continue;
                    float[] lo = { a[0], a[1], a[2] }, hi = { a[0] + s[0], a[1] + s[1], a[2] + s[2] };
                    int na = d.getAxis().ordinal();
                    if (d.getAxisDirection() == Direction.AxisDirection.POSITIVE) hi[na] += STRING_OUT; else lo[na] -= STRING_OUT;
                    lo[g] = at - STRING_WIDTH / 2; hi[g] = at + STRING_WIDTH / 2;
                    stringFace(vc, p, d, lo, hi, tex, shade(d) * 0.92F, light);
                }
            }
        }
    }

    private static void stringFace(VertexConsumer vc, PoseStack.Pose p, Direction d, float[] lo, float[] hi, TextureAtlasSprite tex, float c, int light) {
        float[][] q = corners(d, lo, hi);
        float[][] uv = { { 0, 0 }, { 0, 16 }, { 2, 16 }, { 2, 0 } };
        for (int i = 0; i < 4; i++) {
            float[] v = q[i];
            vc.vertex(p.pose(), v[0] / 16F, v[1] / 16F, v[2] / 16F).color(c, c, c * 0.92F, 1F)
                    .uv(tex.getU(uv[i][0]), tex.getV(uv[i][1])).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                    .normal(p.normal(), 0, 1, 0).endVertex();
        }
    }

    /** Два відрізки того самого стовбура, між якими не рубали: межі не видно (Fij, 26.12: «дерево — одне ціле») */
    private static boolean oneLog(WoodPiece w, WoodPiece o, Direction d) {
        if (w.grain != d.getAxis() || o.grain != d.getAxis() || !w.wood.equals(o.wood) || (w.cut >> d.get3DDataValue() & 1) != 0 || (o.cut >> d.getOpposite().get3DDataValue() & 1) != 0) return false;
        for (Direction.Axis a : Direction.Axis.values()) if (a != d.getAxis() && (w.size(a) != WoodPiece.FULL || o.size(a) != WoodPiece.FULL)) return false;
        return true;
    }

    /** Чи лежить грань d шматка на межі клітинки */
    private static boolean onEdge(WoodPiece w, Direction d) {
        return d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? w.pos(d.getAxis()) + w.size(d.getAxis()) == WoodPiece.FULL : w.pos(d.getAxis()) == 0;
    }

    /** Грань d шматка w прилягає до шматка o (та сама площина, перекриваються) */
    private static boolean touches(WoodPiece w, WoodPiece o, Direction d) {
        int a = d.getAxis().ordinal();
        int[] wp = { w.x, w.y, w.z }, ws = { w.sx, w.sy, w.sz }, op = { o.x, o.y, o.z }, os = { o.sx, o.sy, o.sz };
        int plane = d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? wp[a] + ws[a] : wp[a];
        int other = d.getAxisDirection() == Direction.AxisDirection.POSITIVE ? op[a] : op[a] + os[a];
        if (plane != other) return false;
        for (int k = 0; k < 3; k++) if (k != a && (wp[k] >= op[k] + os[k] || op[k] >= wp[k] + ws[k])) return false;
        return true;
    }

    /** Грань бруска (у пікселях) — текстура — з того місця колоди, звідки шматок (`WoodPiece.origin`), а не де він лежить */
    /** Бік, який саме шліфують: свіже світле дерево проступає крізь старе (part 0…1) */
    static void drawSanding(WoodPiece w, Direction d, VertexConsumer vc, PoseStack.Pose p, int light, float part) {
        var tex = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(FellingCutRenderer.fresh(w.wood));
        face(vc, p, d, w, tex, 1F, light, false, null, part);
    }

    private static void face(VertexConsumer vc, PoseStack.Pose p, Direction d, WoodPiece w, TextureAtlasSprite tex, float c, int light, boolean shaded,
                             FaceLight lit) {
        face(vc, p, d, w, tex, c, light, shaded, lit, 1F);
    }

    private static void face(VertexConsumer vc, PoseStack.Pose p, Direction d, WoodPiece w, TextureAtlasSprite tex, float c, int light, boolean shaded,
                             FaceLight lit, float alpha) {
        // Fij: розруб має бути видно — грані розрубу трохи «всередину», між шматками тонка щілина
        float g = GAP;
        float x0 = w.x + gap(w, Direction.WEST, g), y0 = w.y + gap(w, Direction.DOWN, g), z0 = w.z + gap(w, Direction.NORTH, g);
        float x1 = w.x + w.sx - gap(w, Direction.EAST, g), y1 = w.y + w.sy - gap(w, Direction.UP, g), z1 = w.z + w.sz - gap(w, Direction.SOUTH, g);
        // на волосинку більша, ніж шматок, а бік, схований між чвертями товстого стовбура, — менша: крізь стик світилась біла риска (Fij, 2.01)
        float l = w.heartTo(d) && (w.cut >> d.get3DDataValue() & 1) == 0 ? -DugMesh.HIDE : DugMesh.LAP;
        if (d.getAxis() != Direction.Axis.X) { x0 -= l; x1 += l; }
        if (d.getAxis() != Direction.Axis.Y) { y0 -= l; y1 += l; }
        if (d.getAxis() != Direction.Axis.Z) { z0 -= l; z1 += l; }
        float[][] q = switch (d) {
            case DOWN -> new float[][]{ { x0, y0, z0 }, { x1, y0, z0 }, { x1, y0, z1 }, { x0, y0, z1 } };
            case UP -> new float[][]{ { x0, y1, z0 }, { x0, y1, z1 }, { x1, y1, z1 }, { x1, y1, z0 } };
            case NORTH -> new float[][]{ { x0, y0, z0 }, { x0, y1, z0 }, { x1, y1, z0 }, { x1, y0, z0 } };
            case SOUTH -> new float[][]{ { x0, y0, z1 }, { x1, y0, z1 }, { x1, y1, z1 }, { x0, y1, z1 } };
            case WEST -> new float[][]{ { x0, y0, z0 }, { x0, y0, z1 }, { x0, y1, z1 }, { x0, y1, z0 } };
            default -> new float[][]{ { x1, y0, z0 }, { x1, y1, z0 }, { x1, y1, z1 }, { x1, y0, z1 } };
        };
        quad(vc, p, d, w, tex, q, c, lit == null ? 1F : c, light, shaded, lit, alpha);
    }

    /** Чотирикутник q (пікс.) на грані чи в глибині шматка; dim — додаткове затінення */
    private static void quad(VertexConsumer vc, PoseStack.Pose p, Direction d, WoodPiece w, TextureAtlasSprite tex, float[][] q, float c, float dim, int light, boolean shaded,
                             FaceLight lit, float alpha) {
        c *= dim;
        // дві осі грані: «довжина» текстури (V) — уздовж волокон, якщо вони лежать у грані
        int na = d.getAxis().ordinal(), ga = w.grain.ordinal();
        int ua = -1, va = -1;
        for (int a = 0; a < 3; a++) if (a != na) { if (ua < 0) ua = a; else va = a; }
        if (ga != na) { va = ga; ua = 3 - na - ga; }                 // бік: волокна вздовж V
        // у купі затінення вже в кольорі (як у звичайних блоків) — грань «дивиться вгору», щоб гра не затемнила її вдруге
        // (Fij, 23.12, фото: боки купи були майже чорні)
        float nx = shaded ? 0 : d.getStepX(), ny = shaded ? 1 : d.getStepY(), nz = shaded ? 0 : d.getStepZ();
        int[] at = { w.x - w.origin(Direction.Axis.X), w.y - w.origin(Direction.Axis.Y), w.z - w.origin(Direction.Axis.Z) };
        int off = ga != na ? w.shift(Direction.Axis.values()[ua]) : 0;   // лише боки: на торці кільця лишаються на місці
        for (float[] v : q) {
            float uu = v[ua] - at[ua] + off, vv = 16 - (v[va] - at[va]);
            if (ga == na && isBig(tex)) { float[] big = bigUV(w, v); uu = big[0]; vv = big[1]; }
            if (ga != na) {                                          // торець не віддзеркалюється: на ньому кільце кори — з боку кори
                if ((w.flip & 1) != 0) uu = 16 - uu;
                if ((w.flip & 2) != 0) vv = 16 - vv;
            }
            if (lit != null) {
                lit.at(v[0] / 16F, v[1] / 16F, v[2] / 16F);
                c = lit.bright * dim;
                light = lit.light;
            }
            vc.vertex(p.pose(), v[0] / 16F, v[1] / 16F, v[2] / 16F).color(c, c, c, alpha)
                    .uv(tex.getU(Math.max(0.01F, Math.min(15.99F, uu))), tex.getV(Math.max(0.01F, Math.min(15.99F, vv))))
                    .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                    .normal(p.normal(), nx, ny, nz).endVertex();
        }
    }
}
