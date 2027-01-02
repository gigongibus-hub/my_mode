package com.gigongibus.hungrycows.chop;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;

/**
 * Купа шматків колоди (Fij): малює `client/WoodPileRenderer`. ЛКМ сокирою (не присівши) — розруб шматка, на який дивишся
 * (`Chopping`); ПКМ порожньою рукою — забрати цей шматок; ПКМ шматком — докласти; зламав — усі шматки випадають.
 * Нитка (Fij, 18.11): ПКМ ниткою — +1, дві — перев'язана (не рубається, шматки не забрати й не докласти), зламав — одна
 * «в'язанка дров»; присів + ПКМ порожньою рукою — розв'язати, нитки назад.
 */
public class WoodPileBlock extends BaseEntityBlock {
    public WoodPileBlock(Properties p) {
        super(p);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return level.getBlockEntity(pos) instanceof WoodPileBlockEntity be ? be.snow() || !be.plants().isEmpty() ? net.minecraft.world.phys.shapes.Shapes.or(be.shape(), be.snowShape(), be.plants()) : be.shape() : box(4, 0, 4, 12, 4, 12);
    }

    /** Сніг видно й можна прицілитись у нього, але він не твердий */
    @Override
    @SuppressWarnings("deprecation")
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return level.getBlockEntity(pos) instanceof WoodPileBlockEntity be ? be.shape() : box(4, 0, 4, 12, 4, 12);
    }

    @Override
    @SuppressWarnings("deprecation")
    public BlockState updateShape(BlockState state, Direction dir, BlockState other, LevelAccessor level, BlockPos pos, BlockPos otherPos) {
        if (dir == Direction.DOWN && !level.isClientSide() && !held(level, pos)) level.scheduleTick(pos, this, 1);
        else if (!level.isClientSide()) level.scheduleTick(pos, this, 2);      // стінкою посудини міг бути сусідній блок
        return state;
    }

    private static boolean held(LevelAccessor level, BlockPos pos) {
        return level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP) || level.getBlockEntity(pos) instanceof WoodPileBlockEntity be && be.stands();
    }

    /** Під купою стало порожньо: падає, як справжнє дерево, а не розсипається предметами (більше пів колоди в інвентар не влазить — Fij, 24.12) */
    @Override
    @SuppressWarnings("deprecation")
    public void tick(BlockState state, net.minecraft.server.level.ServerLevel level, BlockPos pos, net.minecraft.util.RandomSource rnd) {
        if (held(level, pos)) { Vessel.settle(level, pos); return; }
        if (!(level.getBlockEntity(pos) instanceof WoodPileBlockEntity be)) return;
        if (com.gigongibus.hungrycows.phys.FallenLogs.get(level).isFallen(level, pos)) {          // обрубок поваленого дерева — разом зі стовбуром
            com.gigongibus.hungrycows.phys.Physics.wake(level, pos, net.minecraft.world.phys.Vec3.ZERO, net.minecraft.world.phys.Vec3.atCenterOf(pos));
            return;
        }
        be.air();
        List<WoodPiece> pieces = new ArrayList<>(be.pieces());
        float all = 0;
        for (WoodPiece p : pieces) all += p.fraction();
        if (be.tied() && !com.gigongibus.hungrycows.carry.Carrying.heavy(all)) { level.destroyBlock(pos, true); return; }      // легка в'язанка — цілою
        int strings = be.strings();
        List<Vessel.Liquid> wet = new ArrayList<>();
        for (WoodPiece p : pieces) wet.add(Vessel.take(be, p));
        level.removeBlock(pos, false);
        if (strings > 0) popResource(level, pos, new ItemStack(Items.STRING, strings));
        for (int i = 0; i < pieces.size(); i++)
            Ponds.add(com.gigongibus.hungrycows.phys.WoodBodyEntity.spawnPiece(level, pieces.get(i), new org.joml.Vector3d(pos.getX(), pos.getY(), pos.getZ()), new org.joml.Vector3d(), new org.joml.Vector3d()), wet.get(i));
    }

    @Override
    @SuppressWarnings("deprecation")
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (!(level.getBlockEntity(pos) instanceof WoodPileBlockEntity be)) return InteractionResult.PASS;
        ItemStack held = player.getMainHandItem();
        InteractionResult planted = Garden.use(level, pos, be, player, hand, hit);
        if (planted != null) return planted;
        InteractionResult poured = Vessel.bucket(level, pos, player, hand, hit);
        if (poured != null) return poured;
        // нитка (Fij): дві нитки — купа перев'язана
        if (held.is(Items.STRING)) {
            if (be.tied() || be.pieces().isEmpty() || be.pieces().stream().anyMatch(w -> w.garden != null)) return InteractionResult.PASS;
            if (!level.isClientSide) {
                be.setStrings(be.strings() + 1);
                if (!player.getAbilities().instabuild) held.shrink(1);
                level.playSound(null, pos, SoundEvents.WOOL_PLACE, SoundSource.BLOCKS, 0.8F, 1.3F);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (!held.isEmpty()) return InteractionResult.PASS;
        // присів + порожня рука — розв'язати, нитки назад
        if (be.strings() > 0) {
            if (!player.isShiftKeyDown()) return InteractionResult.PASS;
            if (!level.isClientSide) {
                ItemStack s = new ItemStack(Items.STRING, be.strings());
                be.setStrings(0);
                if (!player.getInventory().add(s)) player.drop(s, false);
                level.playSound(null, pos, SoundEvents.WOOL_BREAK, SoundSource.BLOCKS, 0.8F, 1.3F);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        if (!level.isClientSide) {
            int i = Chopping.pieceAt(be.pieces(), pos, hit.getLocation(), hit.getDirection());
            if (i < 0) return InteractionResult.PASS;
            if (com.gigongibus.hungrycows.phys.Burning.tooHot(player, be)) return InteractionResult.CONSUME;
            // більше половини блока в інвентар не влазить (Fij, 24.12) — у руки: присів + R
            if (com.gigongibus.hungrycows.carry.Carrying.heavy(Vessel.bulk(be, be.pieces().get(i))) && !player.getAbilities().instabuild || com.gigongibus.hungrycows.phys.Giant.joined(level, pos, be.pieces().get(i))) {
                com.gigongibus.hungrycows.carry.Carrying.creak((net.minecraft.server.level.ServerLevel) level, pos);
                return InteractionResult.CONSUME;
            }
            be.give(player, i);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moved) {
        if (!now.is(state.getBlock()) && level instanceof net.minecraft.server.level.ServerLevel l) com.gigongibus.hungrycows.phys.FallenLogs.get(l).unmark(pos);
        List<Basin.Pool> had = !now.is(state.getBlock()) && level.getBlockEntity(pos) instanceof WoodPileBlockEntity be ? List.copyOf(be.pools) : List.of();
        if (!now.is(state.getBlock()) && level instanceof net.minecraft.server.level.ServerLevel l && level.getBlockEntity(pos) instanceof WoodPileBlockEntity be)
            for (WoodPiece p : be.pieces()) Garden.drop(l, pos, p);
        super.onRemove(state, level, pos, now, moved);
        if (!now.is(state.getBlock())) Vessel.gone(level, pos, had);
    }

    @Override
    @SuppressWarnings("deprecation")
    public List<ItemStack> getDrops(BlockState state, LootParams.Builder b) {
        List<ItemStack> out = new ArrayList<>();
        if (b.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof WoodPileBlockEntity be) {
            if (be.tied()) { out.add(WoodBundleItem.of(be)); return out; }
            for (WoodPiece p : be.pieces()) out.add(WoodPieceItem.of(p.bare()));      // земля випадає окремо (`onRemove`)
            if (be.strings() > 0) out.add(new ItemStack(Items.STRING, be.strings()));
        }
        return out;
    }

    /** Сніг лягає й на купу (Fij, 28.12) */
    @Override
    public <T extends BlockEntity> net.minecraft.world.level.block.entity.BlockEntityTicker<T> getTicker(Level level, BlockState state,
            net.minecraft.world.level.block.entity.BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, Chopping.WOOD_PILE_BE.get(),
                (l, p, s, be) -> {
                    com.gigongibus.hungrycows.phys.SnowOnWood.pile((net.minecraft.server.level.ServerLevel) l, p, be);
                    Garden.tick((net.minecraft.server.level.ServerLevel) l, p, be);
                    Vessel.rain((net.minecraft.server.level.ServerLevel) l, p, be);
                    com.gigongibus.hungrycows.phys.Burning.pile((net.minecraft.server.level.ServerLevel) l, p, be);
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
        if (level.getBlockEntity(pos) instanceof WoodPileBlockEntity be && be.lit()) com.gigongibus.hungrycows.client.Flames.smoke(level, pos, r);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WoodPileBlockEntity(pos, state);
    }
}
