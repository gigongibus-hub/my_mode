package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.anim.PlayerAnim;
import com.gigongibus.hungrycows.axe.HandAxe;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPieceItem;
import com.gigongibus.hungrycows.pumice.Pumice;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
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
 * Шліфування держака (міні-гра Fij, 26.12): присів з держаком в одній руці й пемзою в другій —
 * держак перед ним, а пемзу веде мишкою вгору й униз.
 * Шість разів — бік гладкий (світліє на очах) і з'являється «Розвернути»; держак повертається, і так чотири боки. Вікно прозоре: усе
 * видно в руках гравця, інші бачать анімацію Fij (`sand`). Рахує сервер (`HandAxe.pass`).
 */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID, value = Dist.CLIENT)
public class SandingScreen extends Screen {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    // місця — у просторі погляду (x праворуч, y угору, z до гравця)
    static final float SCALE = 0.95F;                                // розмір держака
    static final Vector3f STICK = new Vector3f(0.0F, 0.02F, -0.95F);  // де його середина
    static final float LEAN = -12F, TILT = -20F;                     // нахил держака: верх праворуч і верх від себе (градуси)
    static final float FROM = -2F, TO = 5.5F;                        // докуди ходить пемза (пікс. від середини держака)
    static final float LEFT_AT = -5.2F;                              // де тримає ліва рука
    static final float PUMICE = 0.3F;                                // розмір пемзи
    static final float EDGE = 0.2F;                                  // рух зараховано, коли пемза дійшла до крайньої п'ятої
    static final float MOUSE_TOP = 0.3F, MOUSE_BOTTOM = 0.7F;        // мишка: від цієї до цієї частки висоти вікна — уся довжина
    static final double TURN_SECONDS = 0.4, DONE_SECONDS = 0.7;      // повертає держак; готово — мить дивиться й закриває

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

    private SandingScreen() {
        super(Component.empty());
        var p = Minecraft.getInstance().player;
        ItemStack handle = p.getItemInHand(HandAxe.handleHand(p));
        stick = WoodPieceItem.piece(handle).canonical();
        side = HandAxe.nextSide(handle);
        turnFrom = turnTo = angle(side);
        stood = p.position();
    }

    public static void open() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || mc.player.isSpectator() || !HandAxe.canSand(mc.player)) return;
        HandAxe.send(HandAxe.START);
        PlayerAnims.playLocal(PlayerAnim.SAND);
        mc.setScreen(new SandingScreen());
    }

    private static boolean was;        // уже присів готовий — удруге саме не відкриється, поки не встане

    /** Присів (або присівши взяв друге) з пемзою й держаком — починає (Fij, 26.12) */
    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        Minecraft mc = Minecraft.getInstance();
        if (e.phase != TickEvent.Phase.END || mc.screen != null) return;
        boolean ready = mc.player != null && mc.player.isShiftKeyDown() && HandAxe.canSand(mc.player);
        if (ready && !was) open();
        was = ready;
    }

    /** ПКМ з пемзою й держаком теж починає — інакше котресь із них ставилось би на землю */
    @SubscribeEvent
    public static void onClick(InputEvent.InteractionKeyMappingTriggered e) {
        Minecraft mc = Minecraft.getInstance();
        if (!e.isUseItem() || mc.player == null || !HandAxe.canSand(mc.player)) return;
        e.setCanceled(true);
        e.setSwingHand(false);
        open();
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
        HandAxe.send(HandAxe.PASS);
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
        boolean holds = p != null && HandAxe.handleHand(p) != null;
        if (!holds || p.hurtTime > 0 || p.position().distanceToSqr(stood) > 0.25 || all && now() - doneAt > DONE_SECONDS) onClose();
    }

    @Override
    public void removed() {
        HandAxe.send(HandAxe.STOP);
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
        InteractionHand handle = HandAxe.handleHand(mc.player);
        if (handle == null) return;
        // блок пемзи в руці виглядає як його шматок
        ItemStack stone = new ItemStack(Pumice.of(mc.player.getItemInHand(handle == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND)).piece.get());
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
