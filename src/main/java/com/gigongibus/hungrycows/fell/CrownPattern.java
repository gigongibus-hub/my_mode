package com.gigongibus.hungrycows.fell;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * «Малюнок» крони (Fij, 24.12: «у кожного дерева патерн листя; сусіднє падає зі своїм листям, а друге одразу спавнить те, якого
 * йому не вистачає»). Гра ростить крони за сталими правилами, тож малюнок видно з колод: звичайний дуб — 4 шари біля верхівки,
 * розлогий — куля на кінці кожної гілки, ялина — круглі яруси довкола стовбура. Малюнок зараховано, лише коли крона справді така.
 */
final class CrownPattern {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    static final double OAK_MATCH = 0.7;             // звичайний дуб: стільки обов'язкових місць малюнка мають бути зайняті листям чи колодами
    static final double BALL_MATCH = 0.85;           // куля розлогого дуба
    static final double ROW_MATCH = 0.95;            // ярус ялини
    static final int SPRUCE_MAX = 4;                 // ярус ялини не ширший (радіус)
    static final int COVER = 6;                      // колода «має малюнок», якщо він починається не далі стількох блоків від неї

    /** Обов'язкові місця листя */
    final Set<BlockPos> sure = new HashSet<>();
    /** Кутики крони дуба: гра ставить їх навмання */
    final Set<BlockPos> maybe = new HashSet<>();
    private final List<BlockPos> centers = new ArrayList<>();

    boolean has(BlockPos p) {
        return sure.contains(p) || maybe.contains(p);
    }

    /** Чи знайдено малюнок біля цієї колоди */
    boolean covers(BlockPos log) {
        for (BlockPos c : centers)
            if (Math.abs(c.getX() - log.getX()) <= COVER && Math.abs(c.getZ() - log.getZ()) <= COVER) return true;
        return false;
    }

    static CrownPattern of(BlockGetter level, Collection<BlockPos> logs, String wood) {
        CrownPattern t = new CrownPattern();
        if ("dark_oak".equals(wood)) return t;                          // крона темного дуба без сталого малюнка — ділимо за відстанню до колод
        for (BlockPos l : logs) {
            if (TreeShape.logAt(level, l.above(), wood)) continue;      // крона — від верхівок стовбура й гілок
            if ("spruce".equals(wood)) { t.spruce(level, l, wood); continue; }
            Set<BlockPos> oak = new HashSet<>(), corners = new HashSet<>(), ball = new HashSet<>();
            // як `BlobFoliagePlacer` (радіус 2, висота 3): два верхні шари вузькі, два нижні — 5×5; кути навмання, вгорі їх немає
            for (int i = 0; i < 4; i++) {
                int r = i < 2 ? 1 : 2;
                for (int x = -r; x <= r; x++)
                    for (int z = -r; z <= r; z++) {
                        BlockPos p = l.offset(x, 1 - i, z);
                        if (Math.abs(x) != r || Math.abs(z) != r) oak.add(p);
                        else if (i > 0) corners.add(p);
                    }
            }
            // як `FancyFoliagePlacer`: 5 шарів угору від кінця гілки, середні ширші
            for (int y = 0; y <= 4; y++) {
                int r = y == 0 || y == 4 ? 2 : 3;
                for (int x = -r; x <= r; x++)
                    for (int z = -r; z <= r; z++) {
                        double ax = Math.abs(x) + 0.5, az = Math.abs(z) + 0.5;
                        if (ax * ax + az * az <= r * r) ball.add(l.offset(x, y, z));
                    }
            }
            double so = match(level, oak, wood), sb = match(level, ball, wood);
            if (sb >= BALL_MATCH && sb >= so) {
                t.sure.addAll(ball);
                t.centers.add(l);
            } else if (so >= OAK_MATCH) {
                t.sure.addAll(oak);
                t.maybe.addAll(corners);
                t.centers.add(l);
            }
        }
        return t;
    }

    /** Ялина: на кожній висоті — найширший цілий круг (квадрат без кутів) */
    private void spruce(BlockGetter level, BlockPos top, String wood) {
        BlockPos p = top.above(3);
        for (int down = 0; down < TreeShape.HEIGHT; down++, p = p.below()) {
            boolean trunk = TreeShape.logAt(level, p, wood);
            if (p.getY() <= top.getY() && !trunk) break;
            Set<BlockPos> best = null;
            for (int r = 0; r <= SPRUCE_MAX; r++) {
                Set<BlockPos> row = new HashSet<>();
                for (int x = -r; x <= r; x++)
                    for (int z = -r; z <= r; z++)
                        if (r == 0 || Math.abs(x) != r || Math.abs(z) != r) row.add(p.offset(x, 0, z));
                if (match(level, row, wood) < ROW_MATCH) break;
                best = row;
            }
            if (best == null || best.size() == 1 && trunk) continue;
            sure.addAll(best);
            if (!centers.contains(top)) centers.add(top);
        }
    }

    private static double match(BlockGetter level, Set<BlockPos> cells, String wood) {
        int n = 0;
        for (BlockPos p : cells) {
            BlockState s = level.getBlockState(p);
            if (TreeShape.isLeaf(s, wood) || TreeShape.logAt(level, p, wood)) n++;
        }
        return (double) n / cells.size();
    }
}
