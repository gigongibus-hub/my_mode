package com.gigongibus.hungrycows.wounds;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * ПЛЯМА КРОВІ на землі (Fij, 29.11: «від динаміту хай відриває частини тіла і звідти хай їде кров»): тоненький шар на верху блока,
 * крізь неї ходять, вона нічого не тримає. Висихає й зникає за 1 хв; дощ змиває швидше (з випадкових тіків). Вигляд — `variant` 0–3.
 */
public class BloodStainBlock extends Block {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final int DRY_MIN = 1200, DRY_MAX = 1200;   // зникає за 1 хв (Fij: «так само, як частини»)
    public static final double RAIN_WASH = 0.3;               // під дощем кожен випадковий тік — 30%, що змиє

    public static final IntegerProperty VARIANT = IntegerProperty.create("variant", 0, 3);
    private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 0.2, 16);

    public BloodStainBlock(Properties p) {
        super(p);
        registerDefaultState(stateDefinition.any().setValue(VARIANT, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(VARIANT);
    }

    @Override
    public VoxelShape getShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) {
        return SHAPE;
    }

    @Override
    public VoxelShape getCollisionShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) {
        return Shapes.empty();
    }

    @Override
    public boolean canSurvive(BlockState s, LevelReader level, BlockPos pos) {
        return level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP);
    }

    @Override
    public BlockState updateShape(BlockState s, Direction d, BlockState n, LevelAccessor level, BlockPos pos, BlockPos np) {
        return d == Direction.DOWN && !canSurvive(s, level, pos) ? net.minecraft.world.level.block.Blocks.AIR.defaultBlockState() : s;
    }

    @Override
    public boolean canBeReplaced(BlockState s, net.minecraft.world.item.context.BlockPlaceContext ctx) {
        return true;
    }

    @Override
    public void onPlace(BlockState s, net.minecraft.world.level.Level level, BlockPos pos, BlockState old, boolean moving) {
        if (!level.isClientSide) level.scheduleTick(pos, this, DRY_MIN + level.random.nextInt(DRY_MAX - DRY_MIN + 1));
    }

    @Override
    public void tick(BlockState s, ServerLevel level, BlockPos pos, RandomSource r) {
        level.removeBlock(pos, false);   // висохла
    }

    @Override
    public boolean isRandomlyTicking(BlockState s) {
        return true;
    }

    @Override
    public void randomTick(BlockState s, ServerLevel level, BlockPos pos, RandomSource r) {
        if (level.isRainingAt(pos) && r.nextDouble() < RAIN_WASH) level.removeBlock(pos, false);   // змило дощем
    }

    /** Покласти пляму на землю біля точки (шукає верх твердого блока на 3 вниз; не на воду, не на інші блоки) */
    public static void splat(net.minecraft.world.level.Level level, BlockPos near, RandomSource r) {
        for (int dy = 1; dy >= -3; dy--) {
            BlockPos p = near.above(dy);
            BlockState here = level.getBlockState(p);
            if (!(here.isAir() || here.getBlock() instanceof BloodStainBlock)) continue;
            BlockState stain = Wounds.BLOOD_STAIN.get().defaultBlockState().setValue(VARIANT, r.nextInt(4));
            if (stain.canSurvive(level, p)) {
                level.setBlock(p, stain, 3);
                return;
            }
        }
    }
}
