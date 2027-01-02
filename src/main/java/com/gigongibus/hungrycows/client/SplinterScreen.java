package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModNetwork;
import com.gigongibus.hungrycows.axe.Splinter;
import com.gigongibus.hungrycows.axe.SplinterSim;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/**
 * Витягнути скалку (міні-гра й малюнок Fij, 27.12): палець перед очима, береш скалку мишкою й тягнеш угору. Тягнеш рівно — виходить,
 * смикнув чи потяг убік — вислизає й палець здригається. Палець живий: тягнеться за скалкою, шкіра довкола рани теж. Рахує `SplinterSim`.
 */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID, value = Dist.CLIENT)
public class SplinterScreen extends Screen {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    static final int DELAY = 9;                                  // після удару палець з'являється за стільки тіків (сокира вже опустилась)
    static final int WAIT = 100;                                 // відкрите інше вікно — чекати не довше
    static final float VIEW = 125F, WOUND_AT = 0.55F;            // пікс. малюнка на висоту вікна; рана — на цій частці висоти
    static final float IN_FOR = 2.2F;                            // палець поволі виходить справа (с)
    static final float READY = 0.05F;                            // брати скалку можна, коли до місця лишилось менше (частка дороги)
    static final float SHAKE_IN = 2.2F, SHAKE = 0.8F;            // тремтить угору-вниз: поки виходить / коли вже на місці (пікс. малюнка)
    static final float SHAKE_CALM = 1.2F;                        // за стільки секунд після виходу тремтіння слабшає
    static final float LEAVE_AFTER = 0.5F, LEAVE_FOR = 1.0F;     // скалку КИНУТО й вона зникла за краєм: ще мить, тоді палець ховається (с)
    static final float GONE = 46F;                               // вийнята скалка зникла: стільки пікс. за краєм екрана
    static final float THROWN = 120F;                            // кинув із розмаху — свист (пікс./с)
    static final int DIM = 0x78000000;                           // світ за пальцем темніший
    static final float CLIP = 8F;                                // нижче рани на стільки скалку не малювати (вона в пальці)
    static final float DROP_GRAVITY = 190F, DROP_LIFE = 1.4F;    // краплі крові
    static final int BLOOD = 0xA81F0B;                           // колір крові з малюнка Fij
    static final int SLIP_DROPS = 5, POP_DROPS = 16;
    static final int W = 168, H = 86, CELL = 4;                  // виріз малюнка; сітка, за якою гнеться палець

    private static final ResourceLocation FINGER = tex("finger"), WOOD = tex("splinter"), WOUND = tex("blood");

    private static ResourceLocation tex(String n) {
        return new ResourceLocation(HungryCowsMod.MODID, "textures/gui/splinter/" + n + ".png");
    }

    private static final class Drop {
        float x, y, vx, vy, age, size;
    }

    private final SplinterSim sim = new SplinterSim();
    private final List<Drop> drops = new ArrayList<>();
    private final RandomSource random = RandomSource.create();
    private long frame = System.nanoTime();
    private final SplinterBlood blood = new SplinterBlood();
    private float time, away = 1, freeFor, nextSound;
    private boolean gone;
    private int hurt = -1;

    private SplinterScreen() {
        super(Component.empty());
    }

    private static int in = -1, waited;

    /** Сервер каже: скалка в пальці — показати, щойно опуститься сокира */
    public static void soon() {
        if (Minecraft.getInstance().screen instanceof SplinterScreen || in >= 0) return;
        in = DELAY;
        waited = 0;
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END || in < 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !mc.player.isAlive() || ++waited > WAIT) { in = -1; return; }
        if (in > 0) { in--; return; }
        if (mc.screen != null) return;
        in = -1;
        mc.setScreen(new SplinterScreen());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Витягнуту скалку треба викинути: Esc її просто випускає з пальців, а палець сховається, коли вона впаде */
    @Override
    public boolean shouldCloseOnEsc() {
        if (!sim.free) return true;
        sim.release();
        return false;
    }

    /** Когось ударили — не до скалки */
    @Override
    public void tick() {
        var p = Minecraft.getInstance().player;
        if (p == null || hurt >= 0 && p.hurtTime > hurt) { onClose(); return; }
        hurt = p.hurtTime;
    }

    // ---------- мишка ----------

    private float scale() { return Math.min(height / VIEW, width / (float) (W + 12)); }
    private float left() { return width - W * scale(); }
    private float top() { return height * WOUND_AT - SplinterSim.WOUND_Y * scale(); }
    private float artX(double mx) { return (float) (mx - left()) / scale(); }
    private float artY(double my) { return (float) (my - top()) / scale(); }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0 && away < READY && !gone && sim.grab(artX(mx), artY(my))) sound(SoundEvents.WOOD_HIT, 0.25F, 1.8F);
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (button != 0) return true;
        if (sim.free && sim.held && sim.speed() > THROWN) sound(SoundEvents.PLAYER_ATTACK_WEAK, 0.4F, 1.5F);
        sim.release();
        return true;
    }

    private void sound(SoundEvent s, float volume, float pitch) {
        Minecraft.getInstance().player.playSound(s, volume, pitch + random.nextFloat() * 0.1F);
    }

    // ---------- кадр ----------

    private void advance(float dt, float mx, float my) {
        time += dt;
        float still = 1 - Math.min(1, time / IN_FOR), leave = Math.min(1, Math.max(0, (freeFor - LEAVE_AFTER) / LEAVE_FOR));
        away = Math.max((float) Math.pow(still, 1.8), leave * leave);          // виходить поволі й спиняється м'яко; ховається з розгоном
        // дрібними кроками: пружина пальця не розгойдується й на поганому комп'ютері
        for (int n = Math.max(1, (int) Math.ceil(dt / 0.008F)), i = 0; i < n; i++) {
            sim.step(dt / n, mx, my);
            if (sim.slipped) {
                sound(SoundEvents.PLAYER_HURT_SWEET_BERRY_BUSH, 0.7F, 0.95F);
                spill(SLIP_DROPS, 45);
            }
            if (sim.popped) {
                sound(SoundEvents.SLIME_BLOCK_BREAK, 0.7F, 1.5F);
                sound(SoundEvents.PLAYER_HURT_SWEET_BERRY_BUSH, 0.4F, 1.25F);
                spill(POP_DROPS, 80);
                blood.pulled();
                ModNetwork.CHANNEL.sendToServer(new Splinter.Packet());
            }
        }
        if (sim.moved && time > nextSound) {
            nextSound = time + 0.35F + random.nextFloat() * 0.2F;
            sound(SoundEvents.SLIME_BLOCK_STEP, 0.3F, 1.5F);
        }
        if (away < 0.6F) blood.step(dt, sim.free ? 0 : Math.min(1, sim.tug / 14), (x, y, size) -> {
            Drop d = new Drop();
            d.x = x;
            d.y = bent(x, y);
            d.size = size;
            drops.add(d);
        });
        for (Drop d : drops) {
            d.vy += DROP_GRAVITY * dt;
            d.x += d.vx * dt;
            d.y += d.vy * dt;
            d.age += dt;
        }
        drops.removeIf(d -> d.age > DROP_LIFE);
        // поки скалку не викинуто — палець лишається
        if (sim.free && !sim.held && !gone && (sim.y > (height - top()) / scale() + GONE || sim.x < -left() / scale() - GONE || sim.x > W + GONE)) {
            gone = true;
            sound(SoundEvents.WOOD_HIT, 0.3F, 1.7F);
        }
        if (gone) freeFor += dt;
        if (freeFor > LEAVE_AFTER + LEAVE_FOR) onClose();
    }

    private void spill(int n, float speed) {
        for (int i = 0; i < n; i++) {
            Drop d = new Drop();
            d.x = SplinterSim.WOUND_X + (random.nextFloat() - 0.5F) * 9;
            d.y = sim.woundY() - 1;
            d.vx = (random.nextFloat() - 0.5F) * speed * 1.4F;
            d.vy = -speed * (0.35F + random.nextFloat() * 0.65F);
            d.size = 1 + random.nextInt(2);
            drops.add(d);
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        long t = System.nanoTime();
        float dt = Math.min(0.1F, (t - frame) / 1.0E9F);
        frame = t;
        var mouse = Minecraft.getInstance().mouseHandler;
        var win = Minecraft.getInstance().getWindow();
        advance(Math.max(dt, 1.0E-4F), artX(mouse.xpos() * width / win.getScreenWidth()), artY(mouse.ypos() * height / win.getScreenHeight()));

        float shown = Math.max(0, 1 - away);
        g.fill(0, 0, width, height, (int) ((DIM >>> 24) * Math.min(1, shown)) << 24);
        float k = scale();
        g.pose().pushPose();
        g.pose().translate(left() + away * W * k * 1.02F, top() + tremble() * k, 0);
        g.pose().scale(k, k, 1);
        g.flush();
        Matrix4f m = g.pose().last().pose();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        skin(m, FINGER);
        if (!sim.free) wood(m);
        skin(m, WOUND);
        blood.draw(m, this::bent);
        RenderSystem.setShader(GameRenderer::getPositionTexShader);
        if (sim.free && !gone) wood(m);
        for (Drop d : drops) {
            g.pose().pushPose();
            g.pose().translate(d.x, d.y, 0);
            g.fill(0, 0, (int) d.size, (int) d.size + (d.vy > 60 ? 1 : 0), 0xFF000000 | BLOOD);
            g.pose().popPose();
        }
        g.flush();
        g.pose().popPose();
    }

    /** Рука тремтить угору-вниз: дужче, поки палець виходить, тоді тихіше; нерівно — то стихне, то знову */
    private float tremble() {
        float calm = Math.min(1, Math.max(0, (time - IN_FOR) / SHAKE_CALM));
        float wave = (float) (Math.sin(time * 31) * 0.6 + Math.sin(time * 43 + 1) * 0.4);
        return wave * (SHAKE_IN + (SHAKE - SHAKE_IN) * calm) * (0.7F + 0.3F * (float) Math.sin(time * 2.3F));
    }

    /** Палець ледь ворушиться сам: дихає й тремтить від натягу */
    private float bent(float x, float y) {
        float s = 1 - x / W;
        float idle = (float) Math.sin(time * 1.7F) * 0.9F + (float) Math.sin(time * 47) * Math.min(1, sim.tug / 16) * 0.5F;
        return y + sim.shift(x, y) + idle * s * s;
    }

    private void skin(Matrix4f m, ResourceLocation tex) {
        RenderSystem.setShaderTexture(0, tex);
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        for (int x = 0; x < W; x += CELL) for (int y = 0; y < H; y += CELL) {
            int x1 = Math.min(W, x + CELL), y1 = Math.min(H, y + CELL);
            corner(b, m, x, y);
            corner(b, m, x, y1);
            corner(b, m, x1, y1);
            corner(b, m, x1, y);
        }
        BufferUploader.drawWithShader(b.end());
    }

    private void corner(BufferBuilder b, Matrix4f m, float x, float y) {
        b.vertex(m, x, bent(x, y), 0).uv(x / W, y / H).endVertex();
    }

    /** Скалка — рядок за рядком: те, що в пальці, не малюється */
    private void wood(Matrix4f m) {
        RenderSystem.setShaderTexture(0, WOOD);
        BufferBuilder b = Tesselator.getInstance().getBuilder();
        b.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        float c = (float) Math.cos(sim.lean), s = (float) Math.sin(sim.lean);
        float idle = sim.free ? 0 : bent(SplinterSim.WOUND_X, SplinterSim.WOUND_Y) - sim.woundY();
        float cut = sim.free ? Float.MAX_VALUE : sim.woundY() + CLIP;
        int from = 10, to = 46;                                  // стовпці малюнка, де скалка
        for (int y = 0; y < 62; y++) {
            float ry = y - SplinterSim.WOUND_Y;
            if (sim.y + ry * c > cut) break;
            for (int i = 0; i < 4; i++) {
                float px = i < 2 ? from : to, py = i == 0 || i == 3 ? y : y + 1;
                float rx = px - SplinterSim.WOUND_X, r = py - SplinterSim.WOUND_Y;
                b.vertex(m, sim.x + rx * c - r * s, sim.y + idle + rx * s + r * c, 0).uv(px / W, py / H).endVertex();
            }
        }
        BufferUploader.drawWithShader(b.end());
    }
}
