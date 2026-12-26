package com.gigongibus.hungrycows.pumice;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Пемза в русі: падає, спливає, гойдається, пливе за течією. Рух однаково рахують сервер і гра гравця (плавно), блоком її
 * робить лише сервер: на землі — одразу, у воді — після секунди спокою. Удар гравця — предмет.
 */
public class PumiceEntity extends Entity {
    private static final EntityDataAccessor<BlockState> STATE = SynchedEntityData.defineId(PumiceEntity.class, EntityDataSerializers.BLOCK_STATE);
    private static final double SIZE = 0.98;
    private int still;          // скільки тіків стоїть на місці
    private boolean wet;        // минулого тіку була у воді (сплеск — раз)

    public PumiceEntity(EntityType<? extends PumiceEntity> type, Level level) {
        super(type, level);
    }

    /** Блок рушив з місця: на його місці лишається вода (якщо була) */
    static PumiceEntity release(ServerLevel level, BlockPos pos, BlockState st) {
        PumiceEntity e = new PumiceEntity(Pumice.ENTITY.get(), level);
        e.entityData.set(STATE, st.setValue(PumiceBlock.WATERLOGGED, false));
        e.setPos(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
        e.setOldPosAndRot();
        e.wet = st.getValue(PumiceBlock.WATERLOGGED);
        level.setBlock(pos, st.getFluidState().createLegacyBlock(), 3);
        level.addFreshEntity(e);
        return e;
    }

    public BlockState state() {
        return entityData.get(STATE);
    }

    @Override
    protected void defineSynchedData() {
        entityData.define(STATE, Pumice.Kind.GRAY.block.get().defaultBlockState());
    }

    @Override
    public void tick() {
        setOldPosAndRot();
        // вода: де її поверхня над низом пемзи, куди тече, чи це водоспад
        double surface = -1e9;
        boolean falling = false;
        Vec3 flow = Vec3.ZERO;
        for (int i = 0; i <= 1; i++) {
            BlockPos p = BlockPos.containing(getX(), getY() + 0.01 + i, getZ());
            FluidState f = level().getFluidState(p);
            if (!f.is(FluidTags.WATER)) continue;
            double top = p.getY() + f.getHeight(level(), p);
            if (top <= getY()) continue;
            surface = Math.max(surface, top);
            flow = flow.add(f.getFlow(level(), p));
            falling |= f.hasProperty(FlowingFluid.FALLING) && f.getValue(FlowingFluid.FALLING);
        }
        double depth = Math.max(0, Math.min(1, (surface - getY()) / SIZE));
        Vec3 v = getDeltaMovement();
        if (depth > 0 && !wet && v.y < -Pumice.SPLASH_FROM) splash(v.y);
        wet = depth > 0;

        double vy = v.y - Pumice.GRAVITY, vx = v.x, vz = v.z;
        if (depth > 0) {
            double lift = Pumice.GRAVITY * depth / Pumice.FLOAT_DEPTH + Math.max(0, depth - Pumice.FLOAT_DEPTH) * Pumice.RISE;
            vy = (vy + (falling ? lift * Pumice.WATERFALL_LIFT : lift)) * (depth >= 1 ? Pumice.WATER_DRAG : Pumice.BOB_DRAG);
            Vec3 side = new Vec3(flow.x, 0, flow.z);
            if (side.lengthSqr() > 1e-6) {
                if (depth >= Pumice.SLIDE_DEPTH) {
                    side = side.normalize().scale(Pumice.CURRENT);
                    vx += side.x;
                    vz += side.z;
                }
            } else {                                                // спокійна вода — поволі рівно в клітинку
                vx += (Math.floor(getX()) + 0.5 - getX()) * Pumice.CENTER_PULL;
                vz += (Math.floor(getZ()) + 0.5 - getZ()) * Pumice.CENTER_PULL;
            }
            vx *= Pumice.SIDE_DRAG;
            vz *= Pumice.SIDE_DRAG;
        } else {
            vx *= Pumice.AIR_DRAG;
            vy *= Pumice.AIR_DRAG;
            vz *= Pumice.AIR_DRAG;
        }
        setDeltaMovement(vx, vy, vz);
        Vec3 from = position();
        move(MoverType.SELF, getDeltaMovement());

        if (level().isClientSide) return;
        if (getY() < level().getMinBuildHeight() - 64) {
            discard();
            return;
        }
        still = position().distanceToSqr(from) < Pumice.STILL * Pumice.STILL ? still + 1 : 0;
        if (onGround() && depth < Pumice.SLIDE_DEPTH) settle(true);                    // упала — як пісок
        else if (still >= Pumice.SETTLE_TICKS) settle(false);
    }

    /** Стати блоком. dry — лежить на землі: не вміщається (півблок, трава не замінюється) — випадає предметом, як пісок */
    private void settle(boolean dry) {
        BlockPos pos = BlockPos.containing(getX(), dry ? getY() + 0.01 : getY() + SIZE / 2, getZ());
        BlockState there = level().getBlockState(pos);
        if (there.is(net.minecraft.world.level.block.Blocks.MOVING_PISTON)) return;
        BlockState st = PumiceBlock.in(state(), level(), pos);
        boolean fits = there.canBeReplaced() || there.isAir();
        if (!dry) {
            // у воді: лише де блок справді втримається, і не на голову тому, хто там пливе
            if (!fits || PumiceBlock.moves(st, level(), pos)
                    || !level().getEntitiesOfClass(LivingEntity.class, new AABB(pos)).isEmpty()) return;
        }
        if (fits && level().setBlock(pos, st, 3)) {
            if (dry) level().playSound(null, pos, st.getSoundType().getPlaceSound(), SoundSource.BLOCKS, 0.6F, 0.8F);
            discard();
        } else if (dry) {
            drop();
        }
    }

    private void drop() {
        if (level().getGameRules().getBoolean(GameRules.RULE_DOENTITYDROPS)) spawnAtLocation(new ItemStack(state().getBlock()));
        discard();
    }

    private void splash(double vy) {
        if (!(level() instanceof ServerLevel s)) return;
        s.sendParticles(ParticleTypes.SPLASH, getX(), getY() + 0.5, getZ(), 24, 0.4, 0.1, 0.4, 0.1);
        s.sendParticles(ParticleTypes.BUBBLE, getX(), getY(), getZ(), 12, 0.3, 0.2, 0.3, 0.05);
        s.playSound(null, getX(), getY(), getZ(), SoundEvents.GENERIC_SPLASH, SoundSource.BLOCKS, (float) Math.min(1, 0.3 - vy), 1.1F);
    }

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    @Override
    public boolean hurt(DamageSource src, float amount) {
        if (level().isClientSide || isRemoved() || !(src.getEntity() instanceof Player p)) return false;
        level().playSound(null, blockPosition(), state().getSoundType().getBreakSound(), SoundSource.BLOCKS, 0.8F, 1F);
        if (p.getAbilities().instabuild) discard();
        else drop();
        return true;
    }

    /** Гра гравця рахує рух сама; місце від сервера лише підправляє (без ривків) */
    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps, boolean teleport) {
        double d = distanceToSqr(x, y, z);
        if (d > 1) setPos(x, y, z);
        else setPos(getX() + (x - getX()) * 0.3, getY() + (y - getY()) * 0.3, getZ() + (z - getZ()) * 0.3);
    }

    @Override
    protected MovementEmission getMovementEmission() {
        return MovementEmission.NONE;
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag t) {
        t.put("BlockState", NbtUtils.writeBlockState(state()));
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag t) {
        BlockState st = NbtUtils.readBlockState(level().holderLookup(Registries.BLOCK), t.getCompound("BlockState"));
        if (st.getBlock() instanceof PumiceBlock) entityData.set(STATE, st);
    }
}
