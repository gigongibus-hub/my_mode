package com.gigongibus.hungrycows.fell;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModNetwork;
import com.gigongibus.hungrycows.chop.Chopping;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * СОКИРА ЗАСТРЯГЛА В СТОВБУРІ (Fij, 25.12: «інколи застрягла сокира»): після сильного удару часом не виходить — видно, що вона
 * лишилась у дереві. Клацання ЛКМ — смикнути; з кількох разів виходить. Відійшов, відвернувся чи взяв інше — вирвав.
 */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID)
public final class AxeStuck {
    private AxeStuck() {
    }

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final float CHANCE = 0.09F;             // повний удар застрягає з шансом 9% …
    public static final float CHANCE_DEEP = 0.09F;        // … і ще до +9% у глибокій зарубці
    public static final float POWER_FROM = 0.5F;          // слабкий удар (менше половини шкали) не застрягає
    public static final float FREE = 0.45F;               // смикнув — вийшла з шансом 45% …
    public static final int MAX_TUGS = 4;                 // … а на 4-й раз — завжди
    public static final int TUG_EVERY = 6;                // смикати не частіше, ніж раз на 0,3 с
    public static final double KEEP_DIST = 3.6;           // відійшов далі (до середини стовбура) — вирвав
    public static final double KEEP_LOOK_DEG = 40;        // відвернувся більше — теж (було 50: руки вже на краю екрана)

    private static final class Held {
        BlockPos pos;
        ServerLevel level;
        int tugs, at;
        net.minecraft.world.InteractionHand hand;
        long last;
    }

    private static final Map<UUID, Held> HELD = new HashMap<>();
    /** Лише для тестів: шанс застрягти (інакше −1); несправжнім гравцям без цього сокира не застрягає */
    public static float testChance = System.getenv("HC_AXE_STUCK") == null ? -1 : 1;   // HC_AXE_STUCK — застрягає щоразу (перевірка в грі)

    public static boolean is(Player p) {
        return HELD.containsKey(p.getUUID());
    }

    /** Після удару: чи застрягла */
    static boolean roll(ServerLevel level, Player p, BlockPos pos, float power, float depth) {
        if (p instanceof FakePlayer && testChance < 0) return false;
        float c = testChance >= 0 ? testChance : power < POWER_FROM ? 0 : (CHANCE + CHANCE_DEEP * Math.min(1, depth / Felling.FELL_DEPTH)) * power;
        if (level.random.nextFloat() >= c) return false;
        Held h = new Held();
        h.pos = pos.immutable();
        h.level = level;
        h.hand = Chopping.axeHand(p);
        h.at = level.getBlockEntity(pos) instanceof FellingCutBlockEntity be ? be.at() : 8;
        h.last = level.getGameTime() + 4;                 // спершу удар видно, потім можна смикати
        HELD.put(p.getUUID(), h);
        level.playSound(null, pos, SoundEvents.WOOD_HIT, SoundSource.BLOCKS, 1F, 0.5F);
        send(p, STUCK);
        return true;
    }

    /** Смикнув; true — вийшла */
    public static boolean tug(Player p) {
        Held h = HELD.get(p.getUUID());
        if (h == null) return true;
        long now = h.level.getGameTime();
        if (now - h.last < TUG_EVERY) return false;
        h.last = now;
        if (++h.tugs >= MAX_TUGS || h.level.random.nextFloat() < FREE) { free(p); return true; }
        h.level.playSound(null, h.pos, com.gigongibus.hungrycows.ModSounds.CREAK.get(), SoundSource.BLOCKS, 0.6F, 1.1F + h.level.random.nextFloat() * 0.3F);
        chips(h, p, 0.15F);
        Felling.shedLeaves(h.level, h.pos, 1);
        send(p, TUG);
        return false;
    }

    private static void free(Player p) {
        Held h = HELD.remove(p.getUUID());
        if (h == null) return;
        h.level.playSound(null, h.pos, com.gigongibus.hungrycows.ModSounds.KNOCK.get(), SoundSource.BLOCKS, 0.7F, 1.4F);
        chips(h, p, 0.7F);
        send(p, FREED);
    }

    /** З-під леза сиплеться тирса */
    private static void chips(Held h, Player p, float power) {
        if (!(h.level.getBlockEntity(h.pos) instanceof FellingCutBlockEntity be)) return;
        Vec3 look = Vec3.directionFromRotation(0, p.getYRot());
        Felling.sawdust(h.level, be.wood(), Vec3.atBottomCenterOf(h.pos).add(0, h.at / 16.0, 0).subtract(look.scale(0.5)), look, power);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent e) {
        if (e.phase != TickEvent.Phase.END || e.player.level().isClientSide) return;
        Held h = HELD.get(e.player.getUUID());
        if (h == null) return;
        Player p = e.player;
        Vec3 to = Vec3.atCenterOf(h.pos).subtract(p.getEyePosition()).multiply(1, 0, 1);
        Vec3 look = Vec3.directionFromRotation(0, p.getYRot());
        boolean away = p.level() != h.level || !p.isAlive() || !Chopping.holdsAxe(p) || Chopping.axeHand(p) != h.hand || to.length() > KEEP_DIST
                || to.normalize().dot(look) < Math.cos(Math.toRadians(KEEP_LOOK_DEG))
                || !(h.level.getBlockEntity(h.pos) instanceof FellingCutBlockEntity be) || be.felled();
        if (away) free(p);
    }

    @SubscribeEvent
    public static void onLeave(PlayerEvent.PlayerLoggedOutEvent e) {
        HELD.remove(e.getEntity().getUUID());
    }

    // ---------- пакет: сервер → усі, хто бачить (застрягла / смикає / вийшла); гравець → сервер (смикнув) ----------

    public static final int STUCK = 0, TUG = 1, FREED = 2;

    private static void send(Player p, int state) {
        if (p instanceof ServerPlayer sp && !(p instanceof FakePlayer) && sp.connection != null)
            ModNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> sp), new Packet(p.getId(), state));
    }

    public record Packet(int player, int state) {
        public static void encode(Packet m, FriendlyByteBuf b) {
            b.writeVarInt(m.player);
            b.writeByte(m.state);
        }

        public static Packet decode(FriendlyByteBuf b) {
            return new Packet(b.readVarInt(), b.readByte());
        }

        public static void handle(Packet m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> {
                ServerPlayer p = ctx.get().getSender();
                if (p != null) { if (m.state == TUG) tug(p); }
                else DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> com.gigongibus.hungrycows.client.PlayerAnims.stuck(m.player, m.state));
            });
            ctx.get().setPacketHandled(true);
        }
    }
}
