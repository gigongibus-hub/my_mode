package com.gigongibus.hungrycows.pumice;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

/** Пемза: немає опори — падає ({@link PumiceEntity}); над нею вода — спливає; WATERLOGGED — плаває в верхній клітинці води */
public class PumiceBlock extends FallingBlock {
    public static final BooleanProperty WATERLOGGED = BlockStateProperties.WATERLOGGED;
    private final int dust;

    public PumiceBlock(int dust, Properties p) {
        super(p);
        this.dust = dust;
        registerDefaultState(defaultBlockState().setValue(WATERLOGGED, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(WATERLOGGED);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext c) {
        return in(defaultBlockState(), c.getLevel(), c.getClickedPos());
    }

    /** Той самий блок для цієї клітинки: у джерелі води — з водою (зламав чи сплив — вода лишається) */
    static BlockState in(BlockState st, LevelReader level, BlockPos pos) {
        FluidState f = level.getFluidState(pos);
        return st.setValue(WATERLOGGED, f.is(FluidTags.WATER) && f.isSource());
    }

    @Override
    public FluidState getFluidState(BlockState st) {
        return st.getValue(WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(st);
    }

    @Override
    public BlockState updateShape(BlockState st, Direction dir, BlockState other, LevelAccessor level, BlockPos pos, BlockPos otherPos) {
        if (st.getValue(WATERLOGGED)) level.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        return super.updateShape(st, dir, other, level, pos, otherPos);
    }

    @Override
    public void tick(BlockState st, ServerLevel level, BlockPos pos, RandomSource r) {
        if (pos.getY() >= level.getMinBuildHeight() && moves(st, level, pos)) PumiceEntity.release(level, pos, st);
    }

    static boolean moves(BlockState st, BlockGetter level, BlockPos pos) {
        BlockPos up = pos.above(), down = pos.below();
        FluidState above = level.getFluidState(up);
        if (above.is(FluidTags.WATER) && !above.getValue(net.minecraft.world.level.material.FlowingFluid.FALLING)
                && level.getBlockState(up).getCollisionShape(level, up).isEmpty()) return true;      // над нею вода — спливає
        BlockState under = level.getBlockState(down);
        if (!isFree(under)) return false;
        return !(st.getValue(WATERLOGGED) && level.getFluidState(down).is(FluidTags.WATER));         // плаває на воді — стоїть
    }

    @Override
    public int getDustColor(BlockState st, BlockGetter level, BlockPos pos) {
        return 0xFF000000 | dust;
    }

    @Override
    public void animateTick(BlockState st, net.minecraft.world.level.Level level, BlockPos pos, RandomSource r) {
        if (!st.getValue(WATERLOGGED)) super.animateTick(st, level, pos, r);      // плаває — пилу немає
    }
}
