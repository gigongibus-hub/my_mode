package com.gigongibus.hungrycows.weight;

import com.gigongibus.hungrycows.carry.Carrying;
import com.gigongibus.hungrycows.chop.WoodBundleItem;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPieceItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;

/**
 * СПРАВЖНЯ ВАГА ДЕРЕВИНИ (Fij, 28.12: «зробити для наших дерев реальну тяжкість»). Кілограми — за породою й вологою. Фізика рахує в тоннах:
 * 1 = 1000 кг, тобто свіжа дубова колода — рівно та одиниця, під яку підібрано всі її числа.
 */
public final class WoodWeight {
    // ================= ТАБЛИЦЯ ЧИСЕЛ (ПРОПОЗИЦІЯ) =================
    /** ТЕСТОВЕ (Fij: «поки для експериментів будуть числа»): вага й вологість біля прицілу та в підказці предмета. Прибрати — false */
    public static boolean SHOW_NUMBERS = true;
    // кілограмів у цілому блоці деревини: свіжа / суха
    public static final double OAK_WET = 1000, OAK_DRY = 670;
    public static final double DARK_OAK_WET = 1040, DARK_OAK_DRY = 690;
    public static final double SPRUCE_WET = 800, SPRUCE_DRY = 480;
    public static final double WATER = 1060;             // блок води (кг): свіжий дуб ледь не тоне, суха ялина пливе високо
    public static final double UNIT = 1000;              // стільки кг — одиниця маси у фізиці

    private WoodWeight() {}

    /** Скільки кг у цілому блоці */
    public static double block(String wood, float wet) {
        double full = OAK_WET, dry = OAK_DRY;
        if (WoodPiece.DARK_OAK.equals(wood)) { full = DARK_OAK_WET; dry = DARK_OAK_DRY; }
        else if (WoodPiece.SPRUCE.equals(wood)) { full = SPRUCE_WET; dry = SPRUCE_DRY; }
        return dry + (full - dry) * wet;
    }

    /** Маса для фізики */
    public static double mass(String wood, double fraction, Moist m) {
        return block(wood, m == null ? 1 : m.wet()) * fraction / UNIT;
    }

    /** Маса води, яку витісняє така частка блока */
    public static double water(double fraction) {
        return WATER * fraction / UNIT;
    }

    public static double kg(WoodPiece w) {
        return block(w.wood, w.moist == null ? 1 : w.moist.wet()) * w.fraction() + (w.garden == null ? 0 : w.garden.kg());
    }

    // ---------- предмет ----------
    private static final String KEY = "HcMoist";         // волога цілої колоди (шматки пам'ятають самі)

    /** Скільки кг в одному предметі (0 — не деревина) */
    public static double kg(ItemStack s) {
        if (s.isEmpty()) return 0;
        if (com.gigongibus.hungrycows.carry.Armful.is(s)) return com.gigongibus.hungrycows.carry.Armful.kg(s);
        if (s.getItem() instanceof WoodPieceItem) return kg(WoodPieceItem.piece(s)) + com.gigongibus.hungrycows.chop.Vessel.litres(s);
        if (s.getItem() instanceof WoodBundleItem) {
            double k = 0;
            for (WoodPiece w : WoodBundleItem.pieces(s)) k += kg(w);
            return k;
        }
        if (!Carrying.isLog(s)) return 0;
        Moist m = moist(s);
        return block(com.gigongibus.hungrycows.chop.Chopping.woodOf(((BlockItem) s.getItem()).getBlock().defaultBlockState()), m == null ? 1 : m.wet());
    }

    /** Волога предмета (в'язанка — середня); null — ще не записано (свіже) */
    public static Moist moist(ItemStack s) {
        if (s.getItem() instanceof WoodPieceItem) return WoodPieceItem.piece(s).moist;
        if (s.getItem() instanceof WoodBundleItem) {
            Moist m = null;
            double n = 0;
            for (WoodPiece w : WoodBundleItem.pieces(s)) { m = n == 0 ? w.moist : Moist.mix(m, n, w.moist, w.volume()); n += w.volume(); }
            return m;
        }
        return s.getTag() != null && s.getTag().contains(KEY) ? Moist.load(s.getTag().getCompound(KEY)) : null;
    }

    /** Записати вологу цілій колоді (предмет) */
    public static ItemStack wet(ItemStack log, Moist m) {
        if (m != null) log.getOrCreateTag().put(KEY, m.save());
        return log;
    }

    /** У звичайний інвентар — без запису, щоб колоди складались у стос */
    public static ItemStack plain(ItemStack log) {
        if (log.getTag() != null) { log.getTag().remove(KEY); if (log.getTag().isEmpty()) log.setTag(null); }
        return log;
    }
}
