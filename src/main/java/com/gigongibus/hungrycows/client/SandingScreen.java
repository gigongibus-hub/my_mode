package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.anim.PlayerAnim;
import com.gigongibus.hungrycows.axe.HandAxe;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.gigongibus.hungrycows.phys.BodyCollision;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.gigongibus.hungrycows.pumice.Pumice;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import com.gigongibus.hungrycows.anim.SandPose;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.CameraType;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.RenderHighlightEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import java.util.function.UnaryOperator;
import org.joml.Vector3f;

/**
 * Шліфування держака (міні-гра Fij, 26.12): держак лежить на блоці, ПКМ по ньому пемзою —
 * гравець нахиляється: держак великий перед очима, а пемзу веде мишкою вгору й униз.
 * Шість разів — бік гладкий (світліє на очах) і з'являється «Розвернути»; держак повертається, і так чотири боки. Вікно прозоре: усе
 * видно в руках гравця, інші бачать анімацію Fij (`sand`). Рахує сервер (`HandAxe.pass`).
 */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID, value = Dist.CLIENT)
public class SandingScreen extends Screen {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    // місця — у просторі погляду (x праворуч, y угору, z до гравця)
    static final float SCALE = 0.95F;                                // розмір держака
    static final Vector3f STICK = new Vector3f(0.0F, 0.02F, -0.95F);  // де його середина
    static final float LEAN = -12F, TILT = -48F;                     // нахил держака: верх праворуч і верх від себе (градуси)
    static final float FROM = -2F, TO = 5.5F;                        // докуди ходить пемза (пікс. від середини держака)
    static final float LEFT_AT = -5.2F;                              // де тримає ліва рука
    static final float PUMICE = 0.3F;                                // розмір пемзи
    static final float EDGE = 0.2F;                                  // рух зараховано, коли пемза дійшла до крайньої п'ятої
    static final float MOUSE_TOP = 0.3F, MOUSE_BOTTOM = 0.7F;        // мишка: від цієї до цієї частки висоти вікна — уся довжина
    static final double TURN_SECONDS = 0.4, DONE_SECONDS = 0.7;      // повертає держак; готово — мить дивиться й закриває

    static final int LAY_WAIT = 20;                                  // косий держак вирівнюється — чекати до секунди
    static final double LAY_NEAR = 1.5;                              // …і шукати його не далі стількох блоків

    static final double NEAR = 1.2, STEP = 0.13;                     // спершу підходить до держака: ближче стількох блоків, стільки бл. за тік
    static final int WALK_TICKS = 25;                                // …не довше
    static final float LOOK_DOWN = 33F, LOOK_STAND = 42F, LOOK_TIME = 0.15F;   // дивиться на держак сидячи / стоячи (градуси донизу; с — плавність)
    // вигляд збоку (F5): звідки дивиться камера, скільки повертає мишка вбік, відстань
    static final float SIDE_BACK = -70F, SIDE_FRONT = 140F, SIDE_MOUSE = 200F, SIDE_PITCH = 18F;
    static final float SIDE_DEAD = 0.06F, SIDE_TIME = 0.2F;          // мишка біля середини — камера стоїть; с — плавність
    static final double SIDE_DISTANCE = 2.6;
    static final float PUMICE_UP = 1.4F;                             // пемза над держаком (пікс. моделі)

    private boolean started;           // підійшов і почав
    private int walked, blocked;
    private final CameraType camera = Minecraft.getInstance().options.getCameraType();   // яким був вигляд — повернути
    private double mouseX = 0.5;
    private float sideYaw = Float.NaN;
    private long frame = System.nanoTime();
    private int passes;                // рухів по цьому боці
    private int end;                   // де був востаннє: 1 — вгорі, −1 — внизу
    private boolean sideDone, all;
    private double doneAt, turnAt = -9;
    private float turnFrom, turnTo;    // поворот держака (градуси)
    private Direction side;
    private WoodPiece stick;
    private float at = 0.5F;           // де пемза (0 внизу … 1 вгорі)
    private Button turn;
    private Vec3 stood;

    private final BlockPos pos;        // держак: купа й номер у ній
    private final int index;

    private SandingScreen(BlockPos pos, int index, WoodPiece placed) {
        super(Component.empty());
        this.pos = pos;
        this.index = index;
        stick = placed.canonical();
        side = HandAxe.nextSide(stick);
        turnFrom = turnTo = angle(side);
    }

    private static boolean open(Minecraft mc, int[] at) {
        if (at == null || mc.screen != null) return false;
        BlockPos pos = new BlockPos(at[0], at[1], at[2]);
        WoodPiece w = HandAxe.placed(mc.level, pos, at[3]);
        if (w == null) return false;
        mc.setScreen(new SandingScreen(pos, at[3], w));
        return true;
    }

    private static Vec3 waitAt;        // держак лежав косо: чекаємо, поки ляже рівно, — і починаємо
    private static int waitTicks;

    /** ПКМ пемзою (шматком чи блоком, у будь-якій руці) по держаку, що лежить на блоці, — починає (Fij, 26.12) */
    @SubscribeEvent
    public static void onClick(InputEvent.InteractionKeyMappingTriggered e) {
        Minecraft mc = Minecraft.getInstance();
        if (!e.isUseItem() || e.getHand() != InteractionHand.MAIN_HAND || mc.player == null || mc.player.isSpectator() || mc.hitResult == null
                || mc.hitResult.getType() == HitResult.Type.MISS || HandAxe.pumice(mc.player) == null) return;
        Vec3 at = mc.hitResult.getLocation();
        if (open(mc, HandAxe.find(mc.level, at, HandAxe.AIM_NEAR, HandAxe::isRough))) { taken(e); return; }
        Entity loose = looseNear(mc, at);
        if (loose != null) {
            HandAxe.send(HandAxe.LAY, loose.blockPosition(), loose.getId());
            waitAt = loose.position();
            waitTicks = LAY_WAIT;
            taken(e);
            return;
        }
        // навівся на те, що не прошліфуєш, — сказати чому, а не мовчати
        if (!Pumice.is(mc.player.getMainHandItem())) return;
        int[] f = HandAxe.find(mc.level, at, 0.03, w -> true);
        if (f == null || !(mc.level.getBlockEntity(new BlockPos(f[0], f[1], f[2])) instanceof WoodPileBlockEntity be)) return;
        WoodPiece w = be.pieces().get(f[3]);
        int len = w.size(w.grain), thick = w.volume() / len;
        boolean block = mc.player.getMainHandItem().getItem() instanceof BlockItem;
        if (block && thick > 4) return;                    // блоком пемзи по дровах — звичайне будування
        taken(e);
        mc.player.displayClientMessage(Component.translatable("gui.hungrycows.sand." + (HandAxe.isHandle(w) ? "smooth" : thick > 1 ? "thick"
                : len > HandAxe.HANDLE_LONG ? "long" : "short")), true);
        mc.player.playSound(com.gigongibus.hungrycows.ModSounds.KNOCK.get(), 0.25F, 1.5F);
    }

    private static void taken(InputEvent.InteractionKeyMappingTriggered e) {
        e.setCanceled(true);
        e.setSwingHand(false);
    }

    /** Держак, що лежить косо (фізичне тіло), біля прицілу */
    private static Entity looseNear(Minecraft mc, Vec3 at) {
        if (mc.hitResult instanceof EntityHitResult eh) return rough(eh.getEntity());
        for (WoodBodyEntity b : BodyCollision.near(mc.level, new AABB(at, at).inflate(HandAxe.AIM_NEAR))) if (rough(b) != null) return b;
        return null;
    }

    private static Entity rough(Entity e) {
        WoodPiece w = HandAxe.loose(e);
        return w != null && HandAxe.isRough(w) ? e : null;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END || waitAt == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null || waitTicks-- <= 0 || HandAxe.pumice(mc.player) == null
                || open(mc, HandAxe.find(mc.level, waitAt, LAY_NEAR, HandAxe::isRough))) waitAt = null;
    }

    /** Цей держак зараз «у руках» (великий, перед очима) — на блоці його не малювати */
    public static boolean takes(BlockPos at, int i) {
        return PlayerAnims.sands(at, i);
    }

    /** Вікно, в якому вже шліфують; null — ні */
    static SandingScreen active() {
        return Minecraft.getInstance().screen instanceof SandingScreen s && s.started ? s : null;
    }

    float at() { return at; }

    WoodPiece stick() { return stick; }

    /** На скільки повернути держак, щоб бік d дивився на гравця */
    private static float angle(Direction d) {
        return switch (d) { case NORTH -> 180; case EAST -> 270; case SOUTH -> 360; default -> 450; };
    }

    private static double now() {
        return System.nanoTime() / 1.0E9;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        turn = addRenderableWidget(Button.builder(Component.translatable("gui.hungrycows.turn_over"), b -> turnOver())
                .bounds(width * 2 / 3, height / 2 - 10, 80, 20).build());
        turn.visible = sideDone && !all;
    }

    private void turnOver() {
        Direction next = null;
        for (Direction d : HandAxe.SIDES) if (!stick.isSanded(d)) { next = d; break; }
        if (next == null) return;
        turnFrom = turnTo;
        turnTo = angle(next);
        while (turnTo <= turnFrom) turnTo += 360;
        turnAt = now();
        side = next;
        passes = 0;
        end = 0;
        sideDone = turn.visible = false;
        setFocused(null);
        Minecraft.getInstance().player.playSound(com.gigongibus.hungrycows.ModSounds.KNOCK.get(), 0.25F, 1.8F);
    }

    @Override
    public void mouseMoved(double mx, double my) {
        at = 1 - (float) Mth.clamp((my / height - MOUSE_TOP) / (MOUSE_BOTTOM - MOUSE_TOP), 0, 1);
        mouseX = mx / width;
        if (!started || sideDone || now() - turnAt < TURN_SECONDS) return;
        int e = at >= 1 - EDGE ? 1 : at <= EDGE ? -1 : 0;
        if (e == 0 || e == end) return;
        boolean moved = end != 0;                          // перший дотик до краю — лише початок руху
        if (moved && !HandAxePass.ready()) return;         // швидше, ніж зараховує сервер
        end = e;
        if (!moved) return;
        var p = Minecraft.getInstance().player;
        HandAxe.send(HandAxe.PASS, pos, index);
        p.playSound(SoundEvents.BRUSH_GENERIC, 0.6F, (e > 0 ? 1.35F : 1.15F) + p.getRandom().nextFloat() * 0.1F);
        if (++passes < 2 * HandAxe.STROKES) return;
        stick.sand(side);
        sideDone = true;
        doneAt = now();
        all = stick.sandedSides() == HandAxe.SIDES.length;
        turn.visible = !all;
    }

    /** Рухи не частіше, ніж їх зараховує сервер (з запасом) */
    private static final class HandAxePass {
        private static long last;

        static boolean ready() {
            long t = System.nanoTime();
            if (t - last < (HandAxe.PASS_EVERY + 1) * 50_000_000L) return false;
            last = t;
            return true;
        }
    }

    @Override
    public void tick() {
        var p = Minecraft.getInstance().player;
        boolean holds = p != null && HandAxe.pumice(p) != null && HandAxe.handleAt(p.level(), pos, index) != null;
        if (holds && !started && p.hurtTime == 0) { approach(p); return; }
        if (!holds || p.hurtTime > 0 || p.position().distanceToSqr(stood) > 0.25 || all && now() - doneAt > DONE_SECONDS) onClose();
    }

    /** Далеко від держака — спершу підійти (упертись чи край прірви — досить); тоді сісти (чи стати біля блока) і почати */
    private void approach(net.minecraft.client.player.LocalPlayer p) {
        Vec3 d = stickAt().subtract(p.position()).multiply(1, 0, 1);
        double far = d.length();
        Vec3 step = far < 1.0E-3 ? Vec3.ZERO : d.scale(STEP / far);
        if (walked > 0 && p.position().subtract(p.xo, p.getY(), p.zo).horizontalDistance() < 0.02) blocked++;
        boolean edge = p.level().noCollision(p, p.getBoundingBox().move(step.x * 2, -0.7, step.z * 2));
        if (far > NEAR && walked++ < WALK_TICKS && blocked < 3 && !edge && p.onGround()) {
            p.setDeltaMovement(step.x, p.getDeltaMovement().y, step.z);
            return;
        }
        p.setDeltaMovement(0, p.getDeltaMovement().y, 0);
        started = true;
        stood = p.position();
        HandAxe.send(HandAxe.START, pos, index);
        PlayerAnims.playSand(HandAxe.kind(p, pos, index), pos, index);
    }

    private Vec3 stickAt() {
        WoodPiece w = HandAxe.handleAt(Minecraft.getInstance().level, pos, index);
        return w == null ? Vec3.atCenterOf(pos) : new Vec3(pos.getX() + (w.x + w.sx / 2.0) / 16, pos.getY() + w.y / 16.0, pos.getZ() + (w.z + w.sz / 2.0) / 16);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        var p = Minecraft.getInstance().player;
        long t = System.nanoTime();
        float dt = Math.min(0.1F, (t - frame) / 1.0E9F), k = 1 - (float) Math.exp(-dt / LOOK_TIME);
        frame = t;
        // повертається до держака й дивиться на нього
        Vec3 d = stickAt().subtract(p.position());
        if (!started && d.horizontalDistance() > 0.4) {
            p.setYRot(p.getYRot() + Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(d.z, d.x)) - 90 - p.getYRot()) * k);
            p.yRotO = p.getYRot();
        }
        if (started) {
            p.setXRot(p.getXRot() + ((HandAxe.kind(p, pos, index) == PlayerAnim.SAND_SIT ? LOOK_DOWN : LOOK_STAND) - p.getXRot()) * k);
            p.xRotO = p.getXRot();
        }
        float base = Minecraft.getInstance().options.getCameraType() == CameraType.THIRD_PERSON_FRONT ? SIDE_FRONT : SIDE_BACK;
        double m = mouseX - 0.5;
        float want = base + (float) (Math.signum(m) * Math.max(0, Math.abs(m) - SIDE_DEAD)) * SIDE_MOUSE;
        sideYaw = Float.isNaN(sideYaw) ? want : sideYaw + (want - sideYaw) * (1 - (float) Math.exp(-dt / SIDE_TIME));
        super.render(g, mx, my, pt);
    }

    /** Клавіша вигляду (F5; F3 — теж) — подивитись на себе збоку, не припиняючи шліфувати */
    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        var o = Minecraft.getInstance().options;
        if (!o.keyTogglePerspective.matches(key, scan) && key != InputConstants.KEY_F3) return super.keyPressed(key, scan, mods);
        o.setCameraType(o.getCameraType().cycle());
        sideYaw = Float.NaN;
        return true;
    }

    /** Камера збоку: мишка вбік — обходить довкола гравця (вгору-вниз — пемза, як завжди) */
    static void sideView(ViewportEvent.ComputeCameraAngles e) {
        SandingScreen s = active();
        Minecraft mc = Minecraft.getInstance();
        if (s == null || Float.isNaN(s.sideYaw)) return;
        var p = mc.player;
        boolean sit = HandAxe.kind(p, s.pos, s.index) == PlayerAnim.SAND_SIT;
        float yaw = p.getYRot() + s.sideYaw;
        Vec3 mid = p.getPosition((float) e.getPartialTick()).add(Vec3.directionFromRotation(0, p.getYRot()).scale(0.4)).add(0, sit ? 0.6 : 1.1, 0);
        Vec3 to = mid.subtract(Vec3.directionFromRotation(SIDE_PITCH, yaw).scale(SIDE_DISTANCE));
        var hit = mc.level.clip(new ClipContext(mid, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, p));
        if (hit.getType() != HitResult.Type.MISS) to = mid.add(hit.getLocation().subtract(mid).scale(0.9));
        PlayerAnims.moveCamera(e.getCamera(), to);
        e.setYaw(yaw);
        e.setPitch(SIDE_PITCH);
    }

    // рамка держака на землі (його там уже немає — він у руках) і приціл — зайві (Fij, 26.12: «видно обводку, коли шліфуєш»)
    @SubscribeEvent
    public static void onOutline(RenderHighlightEvent.Block e) {
        if (Minecraft.getInstance().screen instanceof SandingScreen) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void onCrosshair(RenderGuiOverlayEvent.Pre e) {
        if (active() != null && e.getOverlay().id().equals(VanillaGuiOverlay.CROSSHAIR.id())) e.setCanceled(true);
    }

    @Override
    public void removed() {
        Minecraft.getInstance().options.setCameraType(camera);
        if (!started) return;
        HandAxe.send(HandAxe.STOP, pos, index);
        PlayerAnims.playLocal(PlayerAnim.NONE);
    }

    // ---------- руки від першої особи ----------

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onHand(RenderHandEvent e) {
        SandingScreen s = active();
        if (s == null) return;
        e.setCanceled(true);
        if (e.getHand() != InteractionHand.MAIN_HAND) return;
        var p = Minecraft.getInstance().player;
        if (HandAxe.kind(p, s.pos, s.index) == PlayerAnim.SAND_SIT)
            PlayerAnims.drawSandingFirst(p, s, e.getPoseStack(), e.getMultiBufferSource(), e.getPackedLight(), e.getInterpolatedPitch(), e.getPartialTick());
        else s.drawHands(e.getPoseStack(), e.getMultiBufferSource(), e.getPackedLight());
    }

    private void drawHands(PoseStack pose, MultiBufferSource buf, int light) {
        Minecraft mc = Minecraft.getInstance();
        float k = (float) Mth.clamp((now() - turnAt) / TURN_SECONDS, 0, 1);
        k = k * k * (3 - 2 * k);
        float px = SCALE / 16F, rub = sideDone ? 1 : Math.min(1, passes / (2F * HandAxe.STROKES));
        Vector3f dir = new Vector3f(0, 1, 0).rotateX(TILT * Mth.DEG_TO_RAD).rotateZ(LEAN * Mth.DEG_TO_RAD);
        // держак
        pose.pushPose();
        pose.translate(STICK.x, STICK.y, STICK.z);
        pose.mulPose(Axis.ZP.rotationDegrees(LEAN));
        pose.mulPose(Axis.XP.rotationDegrees(TILT));
        pose.mulPose(Axis.YP.rotationDegrees(Mth.lerp(k, turnFrom, turnTo)));
        pose.scale(SCALE, SCALE, SCALE);
        pose.translate(-(stick.x + stick.sx / 2F) / 16, -(stick.y + stick.sy / 2F) / 16, -(stick.z + stick.sz / 2F) / 16);
        WoodPileRenderer.drawPiece(stick, buf.getBuffer(RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS)), pose.last(), light, false);
        if (!sideDone && rub > 0) WoodPileRenderer.drawSanding(stick, side, buf.getBuffer(RenderType.entityTranslucentCull(InventoryMenu.BLOCK_ATLAS)), pose.last(), light, rub);
        pose.popPose();
        // пемза — на держаку, там, куди веде мишка; коли бік готовий чи держак повертається — трохи відведена
        float off = sideDone ? 0.1F : 0.1F * (1 - k);
        Vector3f on = new Vector3f(dir).mul(Mth.lerp(at, FROM, TO) * px).add(STICK).add(off, 0, px * 1.4F);
        ItemStack held = HandAxe.pumice(mc.player);
        if (held == null) return;
        ItemStack stone = new ItemStack(Pumice.of(held).piece.get());   // блок пемзи в руці виглядає як його шматок
        pose.pushPose();
        pose.translate(on.x, on.y, on.z);
        pose.mulPose(Axis.ZP.rotationDegrees(LEAN));
        pose.mulPose(Axis.XP.rotationDegrees(TILT));
        pose.scale(PUMICE, PUMICE, PUMICE);
        mc.getItemRenderer().renderStatic(mc.player, stone, ItemDisplayContext.NONE, false, pose, buf, mc.level, light, OverlayTexture.NO_OVERLAY, 0);
        pose.popPose();
        if (mc.player.isInvisible()) return;
        PlayerAnims.arm(pose, buf, light, true, new Vector3f(on).add(0.13F, -0.06F, 0.02F), new Vector3f(0.55F, -0.75F, 0.1F), dir);
        PlayerAnims.arm(pose, buf, light, false, new Vector3f(dir).mul(LEFT_AT * px).add(STICK), new Vector3f(-0.5F, -0.75F, 0.1F), dir);
    }

    /**
     * Держак, пемза й грудка землі довкола воткнутого кінця за `SandPose`: у третій особі й від першої, коли сидить. s — моє вікно
     * (null — шліфує інший гравець); at — точка моделі → де малювати, turn — напрям; one — блок у цих одиницях.
     */
    static void drawAll(Player p, SandingScreen s, WoodPiece piece, SandPose g, PoseStack pose, MultiBufferSource buf, int light, boolean soil,
                        UnaryOperator<Vector3f> at, UnaryOperator<Vector3f> turn, float one) {
        if (s != null) piece = s.stick;
        Vector3f y = turn.apply(new Vector3f(g.dir)), z = turn.apply(new Vector3f(g.face));
        Quaternionf q = new Quaternionf().setFromNormalized(new Matrix3f(new Vector3f(y).cross(z), y, z));
        if (piece != null) {
            float k = s == null ? 1 : (float) Mth.clamp((now() - s.turnAt) / TURN_SECONDS, 0, 1);
            k = k * k * (3 - 2 * k);
            Vector3f mid = at.apply(new Vector3f(g.far).add(g.top).mul(0.5F));
            pose.pushPose();
            pose.translate(mid.x, mid.y, mid.z);
            pose.mulPose(q);
            pose.mulPose(Axis.YP.rotationDegrees(s == null ? angle(Direction.SOUTH) : Mth.lerp(k, s.turnFrom, s.turnTo)));
            pose.scale(one, one, one);
            pose.translate(-(piece.x + piece.sx / 2F) / 16, -(piece.y + piece.sy / 2F) / 16, -(piece.z + piece.sz / 2F) / 16);
            WoodPileRenderer.drawPiece(piece, buf.getBuffer(RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS)), pose.last(), light, false);
            if (s != null && !s.sideDone && s.passes > 0) WoodPileRenderer.drawSanding(piece, s.side, buf.getBuffer(RenderType.entityTranslucentCull(InventoryMenu.BLOCK_ATLAS)),
                    pose.last(), light, Math.min(1, s.passes / (2F * HandAxe.STROKES)));
            pose.popPose();
        }
        ItemStack held = HandAxe.pumice(p);
        if (held != null) {
            Vector3f on = at.apply(new Vector3f(g.face).mul(PUMICE_UP).add(g.rub));
            pose.pushPose();
            pose.translate(on.x, on.y, on.z);
            pose.mulPose(q);
            pose.scale(PUMICE * one, PUMICE * one, PUMICE * one);
            Minecraft.getInstance().getItemRenderer().renderStatic(p, new ItemStack(Pumice.of(held).piece.get()), ItemDisplayContext.NONE, false, pose, buf, p.level(),
                    light, OverlayTexture.NO_OVERLAY, 0);
            pose.popPose();
        }
        if (soil) clod(p, g, pose, buf, light, at, turn);
    }

    static final float CLOD = 1.7F, CLOD_UP = 1.1F;                  // грудка землі довкола воткнутого кінця: пів ширини й висота (пікс. моделі)

    private static void clod(Player p, SandPose g, PoseStack pose, MultiBufferSource buf, int light, UnaryOperator<Vector3f> at, UnaryOperator<Vector3f> turn) {
        Vec3 spot = p.position().add(Vec3.directionFromRotation(0, p.getYRot()).scale(-g.far.z * SandPose.PX));
        BlockPos under = BlockPos.containing(spot.x, p.getY() - 0.1, spot.z);
        BlockState st = p.level().getBlockState(under);
        if (st.isAir() || st.getCollisionShape(p.level(), under).isEmpty()) return;
        var tex = Minecraft.getInstance().getBlockRenderer().getBlockModelShaper().getParticleIcon(st);
        VertexConsumer out = buf.getBuffer(RenderType.entityCutoutNoCull(InventoryMenu.BLOCK_ATLAS));
        float ground = g.far.y - SandPose.IN_GROUND, x = g.far.x, z = g.far.z + 0.5F;
        for (int step = 0; step < 2; step++) {             // два шари: ширший унизу, вужчий згори
            float w = CLOD * (step == 0 ? 1 : 0.6F), y0 = ground - CLOD_UP * step * 0.5F, y1 = y0 - CLOD_UP * 0.5F;
            for (Direction d : Direction.values()) {
                if (d == Direction.UP) continue;           // y моделі — донизу: UP тут дно
                face(out, pose, tex, light, d, x - w, y1, z - w, x + w, y0, z + w, at, turn);
            }
        }
    }

    private static void face(VertexConsumer out, PoseStack pose, TextureAtlasSprite tex, int light, Direction d, float x0, float y0, float z0, float x1, float y1, float z1,
                             UnaryOperator<Vector3f> at, UnaryOperator<Vector3f> turn) {
        Vector3f n = turn.apply(new Vector3f(d.getStepX(), -d.getStepY(), d.getStepZ()));
        for (int i = 0; i < 4; i++) {
            boolean a = i == 1 || i == 2, b = i >= 2;
            float x = d.getAxis() == Direction.Axis.X ? (d.getStepX() > 0 ? x1 : x0) : a ? x1 : x0;
            float y = d.getAxis() == Direction.Axis.Y ? (d == Direction.DOWN ? y0 : y1) : b ? y1 : y0;
            float z = d.getAxis() == Direction.Axis.Z ? (d.getStepZ() > 0 ? z1 : z0) : (d.getAxis() == Direction.Axis.X ? a : b) ? z1 : z0;
            Vector3f v = at.apply(new Vector3f(x, y, z));
            out.vertex(pose.last().pose(), v.x, v.y, v.z).color(255, 255, 255, 255).uv(tex.getU(a ? 7 : 3), tex.getV(b ? 7 : 3)).overlayCoords(OverlayTexture.NO_OVERLAY)
                    .uv2(light).normal(pose.last().normal(), n.x, n.y, n.z).endVertex();
        }
    }

    /** Третя особа: держак і пемза в руках гравця */
    static final class Layer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
        Layer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> r) {
            super(r);
        }

        @Override
        public void render(PoseStack pose, MultiBufferSource buf, int light, AbstractClientPlayer p, float a, float b, float c, float d, float f, float g) {
            PlayerAnims.drawSanding(p, pose, buf, light);
        }
    }
}
