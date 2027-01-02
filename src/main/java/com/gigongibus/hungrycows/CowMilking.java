package com.gigongibus.hungrycows;

import com.gigongibus.hungrycows.anim.PlayerAnim;
import com.gigongibus.hungrycows.anim.PlayerAnimPacket;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * ДОЇННЯ — ЦЕ ЧАС (Fij, 21.12, анімації Fij): гравець сідає навпочіпки біля вимені (2,5 с), доїть руками по черзі — кожен рух
 * руки дає трохи молока в посуд (відро наповнюється частинами), — і встає (3 с). Скільки доїти — вибрав у колесі (25…100%) або
 * одне відро / одну кружку (ПКМ відром, кружкою). Корова, поки доять, стоїть. Перестає: гравець рушив з місця (будь-яка клавіша
 * руху), його вдарили, корова злякалась, її вдарили чи вона загинула, посуд скінчився, вим'я порожнє.
 */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID)
public final class CowMilking {
    private CowMilking() {}

    // ================= ТАБЛИЦЯ ЧИСЕЛ (ПРОПОЗИЦІЯ) =================
    public static final int SIT_TICKS = 50;            // сідає 2,5 с (довжина анімації Fij milk_sit)
    public static final int STAND_TICKS = 60;          // встає 3 с (milk_stand)
    public static final int STROKE_TICKS = 10;         // рух однієї руки — 0,5 с (у milk руки по черзі, кожна раз на 1 с)
    public static final int MILK_PER_STROKE = 2;       // молока за один рух (повне вим'я 100 → ~25 с, одне відро 25 → ~6 с)
    public static final double SIDE_GAP = 0.55;        // від боку корови до середини гравця, бл.
    public static final double SPOT_BACK = 0.25;       // і трохи ближче до заду: руки тягнуться вперед, а вим'я — ззаду (перевірено в грі)
    public static final double SIT_REACH = 4.0;        // поки сідає — гравець іде до місця (далі — кинув)
    public static final double MILK_REACH = 1.2;       // доїть — відійшов далі від місця → перестав
    public static final double COW_MOVED = 0.6;        // корову зсунули від місця, де стояла
    public static final int FEAR_STOP = 60;            // корова злякалась (страх) — перестає
    public static final int NO_ROOM_STROKES = 4;       // стільки рухів підряд молоку нікуди дітись — посуд скінчився

    enum Phase { SIT, MILK, STAND }

    static final class Session {
        final ServerPlayer player;
        final HungryCow cow;
        final int target;           // скільки молока подоїти
        final Vec3 spot, cowPos;
        final float yaw;
        Phase phase = Phase.SIT;
        int ticks, strokes, taken, pending, noRoom;
        String why;                 // чому перестав (повідомлення наприкінці)

        Session(ServerPlayer p, HungryCow cow, int target, Vec3 spot, float yaw) {
            this.player = p; this.cow = cow; this.target = target; this.spot = spot; this.yaw = yaw; this.cowPos = cow.position();
        }
    }

    private static final Map<UUID, Session> SESSIONS = new HashMap<>();

    /** Гравець зараз доїть (сідає, доїть чи встає) */
    public static boolean busy(ServerPlayer p) {
        return SESSIONS.containsKey(p.getUUID());
    }

    /** Корову зараз доять — стоїть (`HungryCow.isImmobile`) */
    public static boolean milked(HungryCow cow) {
        for (Session s : SESSIONS.values()) if (s.cow == cow && s.phase != Phase.STAND) return true;
        return false;
    }

    /** Почати доїти units молока (сервер). Повертає, чи почав */
    public static boolean start(HungryCow cow, ServerPlayer p, int units) {
        if (busy(p)) return false;
        if (cow.isBaby() || !cow.repro.isFemale() || !cow.milk.isLactating()) return false;
        if (cow.milk.amount() < MILK_PER_STROKE || units < 1) { p.displayClientMessage(Component.literal("Вим'я порожнє"), true); return false; }
        if (!CowWheel.hasRoom(cow, p)) { p.displayClientMessage(Component.literal("Вам нічим доїти"), true); return false; }
        if (milked(cow)) { p.displayClientMessage(Component.literal("Корову вже доять"), true); return false; }
        Vec3 udder = CowWheel.partPoint(cow, CowWheel.Part.UDDER);
        Vec3 spot = spotFor(cow, p, udder);
        if (spot == null) { p.displayClientMessage(Component.literal("Тут не присядеш"), true); return false; }
        double dx = udder.x - spot.x, dz = udder.z - spot.z;
        float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0);
        Session s = new Session(p, cow, units, spot, yaw);
        SESSIONS.put(p.getUUID(), s);
        cow.getNavigation().stop();
        cow.setDeltaMovement(0, cow.getDeltaMovement().y, 0);
        send(s, PlayerAnim.MILK_SIT);
        return true;
    }

    /** Місце біля вимені збоку корови (ближчий до гравця бік, зайнятий — інший); null — ніде присісти */
    static Vec3 spotFor(HungryCow cow, ServerPlayer p, Vec3 udder) {
        double a = Math.toRadians(cow.yBodyRot);
        Vec3 side = new Vec3(Math.cos(a), 0, Math.sin(a));        // упоперек корови
        Vec3 back = new Vec3(Math.sin(a), 0, -Math.cos(a)).scale(SPOT_BACK * cow.sizeScale());
        double off = cow.getBbWidth() * 0.5 + SIDE_GAP;
        double near = Math.signum((p.getX() - cow.getX()) * side.x + (p.getZ() - cow.getZ()) * side.z);
        if (near == 0) near = 1;
        for (double s : new double[]{ near, -near }) {
            Vec3 spot = new Vec3(udder.x + side.x * s * off + back.x, cow.getY(), udder.z + side.z * s * off + back.z);
            AABB box = p.getDimensions(Pose.STANDING).makeBoundingBox(spot);
            if (!cow.level().noCollision(p, box)) continue;
            if (cow.level().noCollision(p, box.move(0, -0.2, 0))) continue;   // під ногами порожньо
            return spot;
        }
        return null;
    }

    /** Гравець попросив перестати (рушив з місця) */
    public static void cancel(ServerPlayer p) {
        Session s = SESSIONS.get(p.getUUID());
        if (s != null) stop(s, null);
    }

    private static void stop(Session s, String why) {
        if (s.phase == Phase.STAND) return;
        if (s.phase == Phase.MILK && s.taken > 0) finishSound(s);
        s.phase = Phase.STAND;
        s.ticks = 0;
        s.why = why;
        send(s, PlayerAnim.MILK_STAND);
    }

    private static void finishSound(Session s) {
        s.cow.level().playSound(null, s.cow.getX(), s.cow.getY(), s.cow.getZ(), SoundEvents.COW_MILK, SoundSource.NEUTRAL, 0.8F, 1.0F);
    }

    private static void send(Session s, PlayerAnim kind) {
        PlayerAnimPacket.sendAll(s.player, new PlayerAnimPacket.Play(s.player.getId(), kind, s.cow.getId(), s.spot.x, s.spot.y, s.spot.z, s.yaw));
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || SESSIONS.isEmpty()) return;
        for (Iterator<Session> it = SESSIONS.values().iterator(); it.hasNext(); ) {
            Session s = it.next();
            if (tick(s)) {
                it.remove();
                if (!s.player.isRemoved()) PlayerAnimPacket.sendAll(s.player, PlayerAnimPacket.Play.of(s.player.getId(), PlayerAnim.NONE));
                if (s.why != null && !s.player.isRemoved()) s.player.displayClientMessage(Component.literal(s.why), true);
            }
        }
    }

    /** Один тік доїння; true — скінчилось */
    private static boolean tick(Session s) {
        s.ticks++;
        ServerPlayer p = s.player;
        HungryCow cow = s.cow;
        if (p.isRemoved() || !p.isAlive()) return true;
        if (s.phase == Phase.STAND) return s.ticks >= STAND_TICKS;
        // корова стоїть і час від часу озирається на того, хто доїть
        if (!cow.isAlive() || cow.isRemoved() || cow.level() != p.level()) { stop(s, null); return false; }
        if (cow.position().distanceTo(s.cowPos) > COW_MOVED) { stop(s, "Корова відійшла"); return false; }
        if (cow.fear >= FEAR_STOP || cow.hurtTime > 0) { stop(s, "Корова сіпнулась"); return false; }
        double reach = s.phase == Phase.SIT ? SIT_REACH : MILK_REACH;
        if (p.position().distanceTo(s.spot) > reach) { stop(s, null); return false; }
        cow.setDeltaMovement(0, cow.getDeltaMovement().y, 0);
        if ((cow.tickCount / 80) % 3 == 0) cow.getLookControl().setLookAt(p, 4F, 10F);
        cow.getLookControl().tick();
        if (s.phase == Phase.SIT) {
            if (s.ticks >= SIT_TICKS) { s.phase = Phase.MILK; s.ticks = 0; send(s, PlayerAnim.MILK); }
            return false;
        }
        // доїть: кожні півсекунди — рух руки
        if (s.ticks % STROKE_TICKS != 0) return false;
        int want = Math.min(MILK_PER_STROKE, s.target - s.taken);
        if (want <= 0 || cow.milk.amount() - s.pending < MILK_PER_STROKE) {
            stop(s, s.taken + s.pending >= s.target ? null : "Вим'я порожнє");
            return false;
        }
        s.pending += want;
        s.taken += want;
        int put = CowWheel.fillContainers(cow, p, s.pending);
        if (put > 0 && cow.milk.take(put)) { s.pending -= put; s.noRoom = 0; }
        else if (++s.noRoom >= NO_ROOM_STROKES) { stop(s, "Нема куди доїти"); return false; }
        s.strokes++;
        return false;
    }

    // гравця вдарили — підхоплюється
    @SubscribeEvent
    public static void onHurt(LivingHurtEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) {
            Session s = SESSIONS.get(p.getUUID());
            if (s != null) stop(s, null);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        SESSIONS.remove(e.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent e) {
        SESSIONS.remove(e.getEntity().getUUID());
    }

    /** Для тестів: місце, де сидить гравець (null — не доїть) */
    public static Vec3 spotOf(ServerPlayer p) {
        Session s = SESSIONS.get(p.getUUID());
        return s == null ? null : s.spot;
    }

    /** Для тестів: скільки вже подоєно (у посуді) гравцем p */
    public static int takenBy(ServerPlayer p) {
        Session s = SESSIONS.get(p.getUUID());
        return s == null ? -1 : s.taken - s.pending;
    }
}
