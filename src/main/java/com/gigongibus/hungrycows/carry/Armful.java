package com.gigongibus.hungrycows.carry;

import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.phys.Part;
import com.gigongibus.hungrycows.phys.RigidBody;
import com.gigongibus.hungrycows.weight.WoodWeight;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

/**
 * Довша за блок колода в руках — до 20 пікселів (Fij, 28.12). У тілі вона складається з кількох частин (колода 16 і короткий кінець), тож предмет
 * у руках — найбільша з них, а всі частини з місцями записано в ньому поруч (`HcParts`).
 */
public final class Armful {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final int LENGTH_MAX = 20;             // пікселів: довшу в руки не взяти

    private static final String KEY = "HcParts";

    private Armful() {}

    /** Межі деревини тіла, пікс. у його системі: {x0, y0, z0, x1, y1, z1} */
    private static double[] box(List<Part> parts) {
        double[] b = { 1e9, 1e9, 1e9, -1e9, -1e9, -1e9 };
        for (Part p : parts) for (int a = 0; a < 3; a++) {
            b[a] = Math.min(b[a], (p.c(a) - p.h(a)) * 16);
            b[a + 3] = Math.max(b[a + 3], (p.c(a) + p.h(a)) * 16);
        }
        return b;
    }

    private static List<Part> wood(RigidBody b) {
        List<Part> l = new ArrayList<>();
        for (Part p : b.parts) if (!p.gone && !p.leaf) l.add(p);
        return l;
    }

    /** Чи все тіло вміщається в руки: не довше LENGTH_MAX і не товще блока */
    public static boolean fits(RigidBody b) {
        List<Part> l = wood(b);
        if (l.isEmpty() || l.size() > 8) return false;
        double[] x = box(l);
        int longer = 0;
        for (int a = 0; a < 3; a++) {
            double s = x[a + 3] - x[a];
            if (s > LENGTH_MAX + 0.1) return false;
            if (s > WoodPiece.FULL + 0.1) longer++;
        }
        return longer <= 1;
    }

    /** Така колода з кількох частин */
    public static boolean joined(RigidBody b) {
        return wood(b).size() > 1 && fits(b);
    }

    /** До предмета main (найбільша частина) дописати всі частини тіла; осі — так, щоб найдовша була Y */
    public static ItemStack write(ItemStack main, RigidBody b) {
        List<Part> l = wood(b);
        double[] x = box(l);
        int longest = 0;
        for (int a = 1; a < 3; a++) if (x[a + 3] - x[a] > x[longest + 3] - x[longest] + 0.1) longest = a;
        ListTag t = new ListTag();
        for (Part p : l) {
            Part q = p.copy();
            q.snow = 0;
            for (int a = 0; a < 3; a++) q.c.setComponent(a, q.c.get(a) - (x[a] + x[a + 3]) / 32);     // середина всього — нуль
            t.add(q.save());
        }
        main.getOrCreateTag().put(KEY, t);
        main.getOrCreateTag().putByte("HcAxis", (byte) longest);
        return main;
    }

    public static boolean is(ItemStack s) {
        return !s.isEmpty() && s.getTag() != null && s.getTag().contains(KEY);
    }

    /** Частини навколо спільної середини */
    public static List<Part> parts(ItemStack s, Level level) {
        List<Part> l = new ArrayList<>();
        for (Tag t : s.getTag().getList(KEY, Tag.TAG_COMPOUND)) l.add(Part.load((CompoundTag) t, level));
        return l;
    }

    /** Посудина з кількох частин (Fij, 2.01): тіло, поворот отвором догори (довший бік — уздовж Z), скільки літрів */
    public record Ware(RigidBody body, Quaterniond turn, float litres) {}

    private static final java.util.Map<ListTag, Ware> WARES = new com.google.common.collect.MapMaker().weakKeys().makeMap();

    /** null — рідини не тримає */
    public static Ware ware(ItemStack s) {
        if (!is(s)) return null;
        Ware w = WARES.computeIfAbsent(s.getTag().getList(KEY, Tag.TAG_COMPOUND), k -> {
            RigidBody b = new RigidBody();
            b.parts.addAll(parts(s, null));
            b.recompute();
            net.minecraft.core.Direction best = net.minecraft.core.Direction.UP;
            float most = 0;
            double vol = 0;
            for (Part p : b.parts) vol += 8 * p.hx * p.hy * p.hz;
            for (var d : net.minecraft.core.Direction.values()) { float l = com.gigongibus.hungrycows.chop.Ponds.capacity(b, d); if (l > most + 0.01F) { most = l; best = d; } }
            Quaterniond q = new Quaterniond().rotationTo(new Vector3d(best.getStepX(), best.getStepY(), best.getStepZ()), new Vector3d(0, 1, 0));
            double[] x = box(b.parts);
            Vector3d size = q.transform(new Vector3d(x[3] - x[0], x[4] - x[1], x[5] - x[2])).absolute();
            if (size.x > size.z + 0.1) q.premul(new Quaterniond().rotateY(Math.PI / 2));
            return new Ware(b, q, most >= com.gigongibus.hungrycows.chop.Vessel.PRODUCT_FROM * vol * 1000 ? most : 0);
        });
        return w.litres > 0 ? w : null;
    }

    /** Поворот, що ставить найдовший бік уздовж Y (як волокна звичайної колоди-предмета) */
    public static Quaterniond upright(ItemStack s) {
        int a = s.getTag().getByte("HcAxis");
        return new Quaterniond().rotationTo(new Vector3d(a == 0 ? 1 : 0, a == 1 ? 1 : 0, a == 2 ? 1 : 0), new Vector3d(0, 1, 0));
    }

    public static double kg(ItemStack s) {
        double k = 0;
        for (Tag t : s.getTag().getList(KEY, Tag.TAG_COMPOUND)) k += ((CompoundTag) t).getDouble("M") * WoodWeight.UNIT;
        return k + com.gigongibus.hungrycows.chop.Vessel.litres(s);
    }

    static float fraction(ItemStack s) {
        double v = 0;
        for (Tag t : s.getTag().getList(KEY, Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            v += 8 * c.getDouble("HX") * c.getDouble("HY") * c.getDouble("HZ");
        }
        return (float) v + com.gigongibus.hungrycows.chop.Vessel.litres(s) / 1000;
    }
}
