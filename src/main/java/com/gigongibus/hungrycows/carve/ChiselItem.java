package com.gigongibus.hungrycows.carve;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Зубило: дерево ним ріжуть (`chop/Chiseling`), а не ламають — і в творчому режимі. Fij (17.11): мале вирізає 1 піксель, середнє — 2,
 * велике — 3, широке — 2 × 3 (width — уздовж леза, thick — упоперек).
 */
public class ChiselItem extends Item {
    public final int width, thick;

    public ChiselItem(Properties p, int width, int thick) {
        super(p);
        this.width = width;
        this.thick = thick;
    }

    // зубило з команди `/hungrycows hollow [стінка]` (Fij, 1.01): одним ударом вирізає всю середину
    private static final String HOLLOW = "HcHollow";
    public static final int WALL = 1, WALL_MAX = 7;       // стінки й дно лишаються такі завтовшки (пікселі): звичайно, найбільше

    /** Якої товщини стінки лишає; 0 — звичайне зубило */
    public static int hollow(ItemStack s) { return s.getItem() instanceof ChiselItem && s.hasTag() ? Math.min(WALL_MAX, s.getTag().getInt(HOLLOW)) : 0; }

    public ItemStack hollowing(int wall) {
        ItemStack s = new ItemStack(this);
        s.getOrCreateTag().putInt(HOLLOW, wall);
        return s;
    }

    @Override
    public Component getName(ItemStack s) { return hollow(s) > 0 ? Component.translatable("item.hungrycows.chisel.hollow", hollow(s)) : super.getName(s); }

    @Override
    public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
        return com.gigongibus.hungrycows.chop.Chopping.woodOf(state) == null && !state.is(com.gigongibus.hungrycows.chop.Chopping.WOOD_PILE.get())
                && !state.is(com.gigongibus.hungrycows.fell.Felling.FELLING_CUT.get());
    }
}
