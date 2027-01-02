package com.gigongibus.hungrycows.fell;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.carry.Carrying;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * ШТОВХАТИ ПІДРУБАНЕ ДЕРЕВО (Fij, 25.12: «якщо надрубати дерево, залишити, підійти з іншого боку й бити кулаком — воно швидше впаде»):
 * ЛКМ порожньою рукою по стовбуру (зарубка й колоди над нею). Саму силу рахує `Felling.push`.
 */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID)
public final class Pushing {
    private Pushing() {
    }

    /** На скільки колод над зарубкою ще дістає рука */
    public static final int REACH_UP = 3;

    /** Зарубка дерева, на стовбур якого дивиться гравець; null — не підрубане */
    public static BlockPos cutOf(BlockGetter level, BlockPos pos) {
        for (int i = 0; i <= REACH_UP; i++, pos = pos.below()) {
            if (level.getBlockEntity(pos) instanceof FellingCutBlockEntity be && be.real()) return be.felled() ? null : pos;
            if (TreeShape.woodAt(level, pos) == null) return null;
        }
        return null;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onPunch(PlayerInteractEvent.LeftClickBlock e) {
        Player p = e.getEntity();
        if (!p.getMainHandItem().isEmpty() || p.isShiftKeyDown() || p.isSpectator() || Carrying.busy(p) || com.gigongibus.hungrycows.chop.Chopping.holdsAxe(p)) return;   // сокира в лівій руці — рубає
        BlockPos cut = cutOf(e.getLevel(), e.getPos());
        if (cut == null) return;
        e.setCanceled(true);                                   // і в творчому кулак штовхає, а не ламає (Shift — ламає, як було)
        if (e.getLevel() instanceof ServerLevel level && e.getAction() == PlayerInteractEvent.LeftClickBlock.Action.START) Felling.push(level, p, cut);
    }
}
