package com.gigongibus.hungrycows.phys;

import com.gigongibus.hungrycows.HungryCowsMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration;
import net.minecraft.world.level.levelgen.feature.trunkplacers.DarkOakTrunkPlacer;
import net.minecraft.world.level.levelgen.feature.trunkplacers.GiantTrunkPlacer;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.level.SaplingGrowTreeEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * ПІД ДЕРЕВОМ НЕ РОСТЕ (Fij, 31.12: «дерево на щось оперлось, під ним виростити ще одне — воно виросте просто в нього»): саджанець (і від
 * кісткового борошна) чекає, поки над ним лежить, висить чи стоїть сперте фізичне дерево. Прибрали його — росте, як завжди.
 */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class Growing {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    static final int CROWN_FROM = 3;                 // крона — з такої висоти над саджанцем; нижче потрібне місце лише для стовбура
    static final int CROWN = 2, CROWN_BIG = 3;       // на скільки блоків убік від стовбура має бути вільно (велетень — 2×2)
    static final int ABOVE = 3;                      // … і над верхівкою
    static final int OTHER = 10;                     // висота того, що не дерево (великий гриб)
    static final int SAMPLES = 24;                   // висота дерева випадкова — береться найбільша з стількох

    private Growing() {}

    @SubscribeEvent
    public static void onGrow(SaplingGrowTreeEvent e) {
        if (!(e.getLevel() instanceof ServerLevel level) || e.getFeature() == null) return;
        int high = OTHER;
        boolean big = false;
        if (e.getFeature().value().config() instanceof TreeConfiguration t) {
            RandomSource r = RandomSource.create(e.getPos().asLong());
            for (int i = 0; i < SAMPLES; i++) high = Math.max(i == 0 ? 0 : high, t.trunkPlacer.getTreeHeight(r));
            big = t.trunkPlacer instanceof GiantTrunkPlacer || t.trunkPlacer instanceof DarkOakTrunkPlacer;
        }
        if (covered(level, e.getPos(), high + ABOVE, big)) e.setResult(Event.Result.DENY);
    }

    static boolean covered(ServerLevel level, BlockPos p, int high, boolean big) {
        int side = big ? 1 : 0, crown = big ? CROWN_BIG : CROWN;         // велетень: котрий це з 4 саджанців, не відомо — дивиться з обох боків
        AABB trunk = new AABB(p.getX() - side, p.getY(), p.getZ() - side, p.getX() + 1 + side, p.getY() + high, p.getZ() + 1 + side);
        return BodyBlocks.touches(level, trunk)
                || BodyBlocks.touches(level, new AABB(p.getX() - side - crown, p.getY() + CROWN_FROM, p.getZ() - side - crown, p.getX() + 1 + side + crown, p.getY() + high, p.getZ() + 1 + side + crown));
    }
}
