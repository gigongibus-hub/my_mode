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

    private int passes;                // рухів по цьому боці
    private int end;                   // де був востаннє: 1 — вгорі, −1 — внизу
    private boolean sideDone, all;
    private double doneAt, turnAt = -9;
    private float turnFrom, turnTo;    // поворот держака (градуси)
    private Direction side;
    private WoodPiece stick;
    private float at = 0.5F;           // де пемза (0 внизу … 1 вгорі)
    private Button turn;
    private final Vec3 stood;

    private final BlockPos pos;        // держак: купа й номер у ній
    private final int index;

    private SandingScreen(BlockPos pos, int index, WoodPiece placed) {
        super(Component.empty());
        this.pos = pos;
        this.index = index;
        stick = placed.canonical();
        side = HandAxe.nextSide(stick);
        turnFrom = turnTo = angle(side);
        stood = Minecraft.getInstance().player.position();
    }

    private static boolean open(Minecraft mc, int[] at) {
        if (at == null || mc.screen != null) return false;
        BlockPos pos = new BlockPos(at[0], at[1], at[2]);
        WoodPiece w = HandAxe.placed(mc.level, pos, at[3]);
        if (w == null) return false;
        HandAxe.send(HandAxe.START, pos, at[3]);
        PlayerAnims.playLocal(PlayerAnim.SAND);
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
        return Minecraft.getInstance().screen instanceof SandingScreen s && s.index == i && s.pos.equals(at);
    }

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
        if (sideDone || now() - turnAt < TURN_SECONDS) return;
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
        if (!holds || p.hurtTime > 0 || p.position().distanceToSqr(stood) > 0.25 || all && now() - doneAt > DONE_SECONDS) onClose();
    }

    @Override
    public void removed() {
        HandAxe.send(HandAxe.STOP, pos, index);
        PlayerAnims.playLocal(PlayerAnim.NONE);
    }

    // ---------- руки від першої особи ----------

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onHand(RenderHandEvent e) {
        if (!(Minecraft.getInstance().screen instanceof SandingScreen s)) return;
        e.setCanceled(true);
        if (e.getHand() == InteractionHand.MAIN_HAND) s.drawHands(e.getPoseStack(), e.getMultiBufferSource(), e.getPackedLight());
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
}
