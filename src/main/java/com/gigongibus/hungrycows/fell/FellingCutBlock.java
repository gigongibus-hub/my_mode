package com.gigongibus.hungrycows.fell;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;

/**
 * Колода стовбура дуба з зарубкою (Fij): малює `client/FellingCutRenderer` (дуб із вирізаним клином). Дерево над нею стоїть, поки
 * зарубка не глибока; впало — лишається пень. Зламав — дубова колода.
 */
public class FellingCutBlock extends BaseEntityBlock {
    public FellingCutBlock(Properties p) {
        super(p);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        if (level.getBlockEntity(pos) instanceof FellingCutBlockEntity be && be.felled()) return be.snow() ? net.minecraft.world.phys.shapes.Shapes.or(be.solid(), be.snowShape()) : be.solid();      // і прицілитись можна лише в саме дерево
        return Shapes.block();
    }

    /** Тверде — лише те, що справді лишилось (Fij, 27.12): раніше і пень, і колода із зарубкою були цілим невидимим блоком, і дерево зависало над пнем */
    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return level.getBlockEntity(pos) instanceof FellingCutBlockEntity be ? be.solid() : Shapes.block();
    }

    @Override
    @SuppressWarnings("deprecation")
    public List<ItemStack> getDrops(BlockState state, LootParams.Builder b) {
        var be = b.getOptionalParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.BLOCK_ENTITY);
        return List.of(new ItemStack(be instanceof FellingCutBlockEntity f ? com.gigongibus.hungrycows.chop.WoodPiece.block(f.wood(), f.stripped()) : net.minecraft.world.level.block.Blocks.OAK_LOG));
    }

    @Override
    public ItemStack getCloneItemStack(BlockGetter level, BlockPos pos, BlockState state) {
        return new ItemStack(level.getBlockEntity(pos) instanceof FellingCutBlockEntity f ? com.gigongibus.hungrycows.chop.WoodPiece.block(f.wood(), f.stripped()) : net.minecraft.world.level.block.Blocks.OAK_LOG);
    }

    /** Наполовину дорубане з часом падає само (`Felling.weaken`) */
    @Override
    public <T extends BlockEntity> net.minecraft.world.level.block.entity.BlockEntityTicker<T> getTicker(net.minecraft.world.level.Level level, BlockState state,
            net.minecraft.world.level.block.entity.BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, Felling.FELLING_CUT_BE.get(),
                (l, p, s, be) -> {
                    com.gigongibus.hungrycows.phys.SnowOnWood.stump((net.minecraft.server.level.ServerLevel) l, p, be);
                    com.gigongibus.hungrycows.phys.Burning.stump((net.minecraft.server.level.ServerLevel) l, p, be);
                    if (be.isRemoved()) return;
                    Felling.weaken((net.minecraft.server.level.ServerLevel) l, p, be);
                });
    }

    /** Вогонь тримається біля нього й перекидається далі; саме горіння — своє (`phys/Burning`), блок вогню його не з'їдає */
    @Override
    public boolean isFlammable(BlockState state, BlockGetter level, BlockPos pos, net.minecraft.core.Direction face) { return true; }

    @Override
    public int getFlammability(BlockState state, BlockGetter level, BlockPos pos, net.minecraft.core.Direction face) { return 0; }

    @Override
    public int getFireSpreadSpeed(BlockState state, BlockGetter level, BlockPos pos, net.minecraft.core.Direction face) { return 5; }

    @Override
    public void animateTick(BlockState state, net.minecraft.world.level.Level level, BlockPos pos, net.minecraft.util.RandomSource r) {
        if (level.getBlockEntity(pos) instanceof FellingCutBlockEntity be && be.lit()) com.gigongibus.hungrycows.client.Flames.smoke(level, pos, r);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new FellingCutBlockEntity(pos, state);
    }
}
