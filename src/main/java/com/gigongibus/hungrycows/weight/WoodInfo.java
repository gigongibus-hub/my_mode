package com.gigongibus.hungrycows.weight;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModNetwork;
import com.gigongibus.hungrycows.carry.Carrying;
import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.gigongibus.hungrycows.fell.FellingCutBlockEntity;
import com.gigongibus.hungrycows.phys.BodyChop;
import com.gigongibus.hungrycows.phys.BodyCollision;
import com.gigongibus.hungrycows.phys.Part;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Supplier;

/**
 * ТЕСТОВЕ (Fij, 28.12: «поки для експериментів будуть числа типу ваги та наскільки воно мокре»): на що дивиться гравець — скільки важить і
 * яка вологість. Рахує сервер (він знає погоду й час), гравцю йде готовий рядок. Вимкнути — `WoodWeight.SHOW_NUMBERS`.
 */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID)
public final class WoodInfo {
    public static final int EVERY = 5;                 // оновлює раз на стільки тіків
    public static final double REACH = 6;

    private WoodInfo() {}

    private static final Map<ServerPlayer, String> SENT = new WeakHashMap<>();

    @SubscribeEvent
    public static void onTick(TickEvent.PlayerTickEvent e) {
        if (!WoodWeight.SHOW_NUMBERS || e.phase != TickEvent.Phase.END || !(e.player instanceof ServerPlayer p) || p instanceof FakePlayer
                || p.connection == null || (p.tickCount + p.getId()) % EVERY != 0) return;
        Component c = line(p);
        String s = c.getString();
        if (s.equals(SENT.put(p, s)) && p.tickCount % 40 >= EVERY) return;
        ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> p), new Packet(c));
    }

    /** Що несе або на що дивиться (порожньо — не деревина) */
    public static Component line(ServerPlayer p) {
        ItemStack held = Carrying.held(p);
        if (!held.isEmpty()) {
            Moist m = WoodWeight.moist(held);
            return text(WoodWeight.kg(held), m == null ? 1 : m.wet());
        }
        ServerLevel level = p.serverLevel();
        Vec3 eye = p.getEyePosition(), look = p.getLookAngle();
        HitResult hit = p.pick(REACH, 1, false);
        double limit = hit.getType() == HitResult.Type.MISS ? REACH : hit.getLocation().distanceTo(eye);
        WoodBodyEntity best = null;
        int part = -1;
        for (WoodBodyEntity b : BodyCollision.near(level, p.getBoundingBox().inflate(REACH))) {
            int[] h = BodyChop.pick(b.body, eye, look, limit);
            if (h == null) continue;
            limit = h[2] / 1000.0;
            best = b;
            part = h[0];
        }
        if (best != null) {
            best.air();
            Part a = best.body.parts.get(part);
            Component one = text((best.body.alive() < 2 ? best.body.mass : a.mass) * WoodWeight.UNIT, a.moist() == null ? 1 : a.moist().wet());
            return best.body.alive() < 2 ? one : Component.translatable("info.hungrycows.wood.whole", one, Math.round(best.body.mass * WoodWeight.UNIT));
        }
        if (!(hit instanceof BlockHitResult bh) || hit.getType() == HitResult.Type.MISS) return Component.empty();
        BlockPos pos = bh.getBlockPos();
        if (level.getBlockEntity(pos) instanceof WoodPileBlockEntity pile) {
            int[] h = Chopping.pick(pile.pieces(), pos, eye, look);
            if (h == null) return Component.empty();
            pile.air();
            double all = 0;
            for (WoodPiece w : pile.pieces()) all += WoodWeight.kg(w) + com.gigongibus.hungrycows.chop.Vessel.resting(pile, w);
            WoodPiece w = pile.pieces().get(h[0]);
            Component one = text(WoodWeight.kg(w) + com.gigongibus.hungrycows.chop.Vessel.resting(pile, w), w.moist.wet());
            return pile.pieces().size() < 2 ? one : Component.translatable("info.hungrycows.wood.pile", one, Math.round(all));
        }
        if (level.getBlockEntity(pos) instanceof FellingCutBlockEntity cut && cut.worked()) return text(WoodWeight.kg(cut.rest()), 1);
        String wood = Chopping.woodOf(level.getBlockState(pos));
        if (wood == null) return Component.empty();
        float wet = WetLogs.get(level, pos).wet();
        return text(WoodWeight.block(wood, wet), wet);
    }

    private static Component text(double kg, float wet) {
        return Component.translatable("info.hungrycows.wood", kg < 10 ? String.format("%.1f", kg) : Long.toString(Math.round(kg)), Math.round(wet * 100));
    }

    /** У підказці предмета — те саме */
    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent e) {
        if (!WoodWeight.SHOW_NUMBERS) return;
        ItemStack s = e.getItemStack();
        double kg = WoodWeight.kg(s);
        if (kg <= 0) return;
        Moist m = WoodWeight.moist(s);
        m = m == null ? null : m.now(Moist.Place.ROOF);
        e.getToolTip().add(text(kgNow(s, kg, m), m == null ? 1 : m.wet()).copy().withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    private static double kgNow(ItemStack s, double kg, Moist m) {
        if (m == null || !(s.getItem() instanceof com.gigongibus.hungrycows.chop.WoodPieceItem)) return kg;
        WoodPiece w = com.gigongibus.hungrycows.chop.WoodPieceItem.piece(s);
        w.moist = m;
        return WoodWeight.kg(w) + com.gigongibus.hungrycows.chop.Vessel.litres(s);
    }

    /** Гравцю: рядок біля прицілу */
    public static Component shown = Component.empty();
    public static long shownAt;

    public record Packet(Component line) {
        public static void encode(Packet m, FriendlyByteBuf b) { b.writeComponent(m.line); }
        public static Packet decode(FriendlyByteBuf b) { return new Packet(b.readComponent()); }
        public static void handle(Packet m, Supplier<NetworkEvent.Context> ctx) {
            ctx.get().enqueueWork(() -> { shown = m.line; shownAt = System.nanoTime(); });
            ctx.get().setPacketHandled(true);
        }
    }
}
