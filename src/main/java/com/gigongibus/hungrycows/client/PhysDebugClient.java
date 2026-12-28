package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Налагодження фізики (вмикається властивістю -Dhungrycows.physdebug=true): щотіку пише в журнал висоту гравця біля фізичних тіл */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID, value = Dist.CLIENT)
public final class PhysDebugClient {
    private static final boolean ON = Boolean.getBoolean("hungrycows.physdebug");

    private PhysDebugClient() {
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ClientTickEvent e) {
        if (!ON || e.phase != TickEvent.Phase.END) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        var near = mc.level.getEntitiesOfClass(WoodBodyEntity.class, mc.player.getBoundingBox().inflate(4));
        if (near.isEmpty()) return;
        var p = mc.player;
        for (WoodBodyEntity b : near) {                                // де тіло намальоване і де воно на сервері: середина ваги, нахил, поворот
            var srv = mc.getSingleplayerServer() == null ? null : mc.getSingleplayerServer().getLevel(mc.level.dimension()).getEntity(b.getId());
            var com = new org.joml.Vector3f();                         // у гри гравця `com` немає — середина частин
            int n = 0;
            for (var x : b.body.parts) if (!x.gone && !x.leaf) { com.add((float) x.c.x, (float) x.c.y, (float) x.c.z); n++; }
            com.div(Math.max(1, n));
            var c = b.curQ.transform(new org.joml.Vector3f(com));
            var ax = b.curQ.transform(new org.joml.Vector3f(1, 0, 0));
            var up = b.curQ.transform(new org.joml.Vector3f(0, 1, 0));
            var rock = b.rock();
            var sc = srv instanceof WoodBodyEntity w ? w.body.comWorld(new org.joml.Vector3d()) : new org.joml.Vector3d();
            System.out.printf(java.util.Locale.ROOT, "[тіло] %d %d %.4f %.4f %.4f %.3f %.3f %.3f | %.4f %.4f %.4f | %.4f %.4f %d%n", mc.level.getGameTime(), b.getId(),
                    b.getX() + c.x, b.getY() + c.y, b.getZ() + c.z, Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, ax.y)))), Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, up.y)))), rock == null ? 0 : Math.toDegrees(rock.angle()) * Math.signum(rock.x + rock.z + rock.y),
                    sc.x, sc.y, sc.z, p.getX(), p.getZ(), b.draggerId(null));
        }
        System.out.printf("[гравець] %d y %.4f x %.3f z %.3f на землі %s, стоїть на тілі %s, тіл поруч %d%n", mc.level.getGameTime(), p.getY(), p.getX(), p.getZ(),
                p.onGround(), com.gigongibus.hungrycows.phys.BodyCollision.standsOn(p) != null, near.size());
    }
}
