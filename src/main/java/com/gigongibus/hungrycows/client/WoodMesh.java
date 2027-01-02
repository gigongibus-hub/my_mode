package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ГОТОВИЙ МАЛЮНОК ДЕРЕВА, ЩО ЛЕЖИТЬ (Fij, 27.12: «таке дерево не буде весь час прораховуватись?»). Повалене дерево лишається у світі назавжди, тож
 * малювати кожну його грань щокадру — дорого. Щойно воно спокійне, вигляд один раз складається й лишається в пам'яті відеокарти (як гра
 * робить зі звичайними блоками); змінилось світло, місце чи частини — складається знову.
 */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID, value = Dist.CLIENT)
final class WoodMesh {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    static final int AFTER_TICKS = 10;               // не рухається стільки тіків — складати
    private static final int FORGET_TICKS = 200;     // не малювали стільки тіків (далеко, за спиною, зникло) — звільнити пам'ять
    private static final int SWEEP_EVERY = 40;

    interface Painter { void paint(PoseStack pose, MultiBufferSource buf); }

    private static final List<WoodMesh> ALL = new ArrayList<>();
    private static final Map<RenderType, BufferBuilder> BUILDERS = new LinkedHashMap<>();
    private static int clock;
    private static Boolean shaders;

    private final Map<RenderType, VertexBuffer> parts = new LinkedHashMap<>();
    private final Quaternionf q = new Quaternionf();
    private Object body;
    private int stamp, used;

    /** З модом шейдерів (Oculus) — по-старому: він сам підміняє, як гра малює */
    static boolean allowed() {
        if (shaders == null) shaders = ModList.get().isLoaded("oculus");
        return !shaders;
    }

    static void draw(WoodBodyEntity e, int stamp, Quaternionf q, PoseStack pose, Painter painter) {
        WoodMesh m = e.clientMesh instanceof WoodMesh w && !w.parts.isEmpty() ? w : null;
        if (m == null || m.stamp != stamp || m.body != e.body || Math.abs(m.q.dot(q)) < 0.9999999F) {
            if (m == null) {
                e.clientMesh = m = new WoodMesh();
                ALL.add(m);
            }
            m.build(q, painter);
            m.stamp = stamp;
            m.body = e.body;
        }
        m.used = clock;
        Matrix4f view = new Matrix4f(RenderSystem.getModelViewMatrix()).mul(pose.last().pose());
        for (var en : m.parts.entrySet()) {
            en.getKey().setupRenderState();
            en.getValue().bind();
            en.getValue().drawWithShader(view, RenderSystem.getProjectionMatrix(), RenderSystem.getShader());
            VertexBuffer.unbind();
            en.getKey().clearRenderState();
        }
    }

    private void build(Quaternionf turn, Painter painter) {
        q.set(turn);
        free();
        List<RenderType> open = new ArrayList<>();
        painter.paint(new PoseStack(), rt -> {
            BufferBuilder b = BUILDERS.computeIfAbsent(rt, t -> new BufferBuilder(t.bufferSize()));
            if (!open.contains(rt)) { open.add(rt); b.begin(rt.mode(), rt.format()); }
            return b;
        });
        for (RenderType rt : open) {
            VertexBuffer v = new VertexBuffer(VertexBuffer.Usage.STATIC);
            v.bind();
            v.upload(BUILDERS.get(rt).end());
            VertexBuffer.unbind();
            parts.put(rt, v);
        }
    }

    private void free() {
        parts.values().forEach(VertexBuffer::close);
        parts.clear();
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END || ++clock % SWEEP_EVERY != 0) return;
        ALL.removeIf(m -> {
            if (clock - m.used < FORGET_TICKS) return false;
            m.free();
            return true;
        });
    }
}
