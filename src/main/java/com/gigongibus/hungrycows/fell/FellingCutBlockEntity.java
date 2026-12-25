package com.gigongibus.hungrycows.fell;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Зарубка на стовбурі (Fij): з якого боку рубають, на якій висоті й наскільки глибоко; після падіння — пень (`felled`) */
public class FellingCutBlockEntity extends BlockEntity {
    private Direction side = Direction.NORTH;   // бік, з якого рубають (куди дивиться зарубка)
    private int at = 8;                          // висота розрубу, пікс. від низу колоди
    private final Notch notch = new Notch();     // що вже вирубано в перерізі стовбура (з усіх боків)
    private float tough = 1;                     // у скільки разів довше рубати (велике дерево — більше 1)
    private int hits;                            // скільки разів ударили (знос сокири)
    private float[][] profile;                   // форма зарубки для малювання; null — порахувати знову
    public float standFor;                              // скільки ще простоїть наполовину дорубане дерево (тіки; 0 — ще не пораховано)
    public float pushed;                      // розхитали руками (0…1, 1 — падає); не зберігається
    public long lastPush = -100;
    private boolean felled;                      // дерево впало — лишився пень заввишки at
    private String wood = "oak";                 // вид дерева (дуб, ялина)

    public FellingCutBlockEntity(BlockPos pos, BlockState state) {
        super(Felling.FELLING_CUT_BE.get(), pos, state);
    }

    public Direction side() { return side; }
    public int at() { return at; }
    /** Скільки вирубано, як «глибина» 0…16 (16 — увесь переріз) */
    public float depth() { return notch.removed() / 16F; }
    public Notch notch() { return notch; }
    public float tough() { return tough; }
    public int hits() { return hits; }

    /** Форма зарубки (див. `Notch.profile`); рахується раз на зміну */
    public float[][] profile() {
        if (profile == null) profile = notch.profile(at);
        return profile;
    }
    public boolean felled() { return felled; }
    public String wood() { return wood; }

    public void start(Direction side, int at, String wood, float tough) {
        this.side = side;
        this.at = at;
        this.wood = wood;
        this.tough = tough;
        changed();
    }

    /** Рівно на px пікселів з боку side (команда) */
    public void deepen(float px) {
        notch.slab(side, px);
        changed();
    }

    /** Удар сокирою (див. `Notch.strike`) */
    public net.minecraft.world.phys.Vec2 strike(double px, double pz, double dx, double dz, float force, net.minecraft.util.RandomSource rnd) {
        var chip = notch.strike(px, pz, dx, dz, force, rnd);
        hits++;
        standFor = 0;                                // вирубано більше — відлік наново
        changed();
        return chip;
    }

    public void fell() {
        felled = true;
        changed();
    }

    public void changed() {
        profile = null;
        setChanged();
        if (level != null && !level.isClientSide) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        super.saveAdditional(tag);
        tag.putString("Side", side.getName());
        tag.putInt("At", at);
        tag.putLongArray("Notch", notch.data());
        tag.putFloat("Tough", tough);
        tag.putInt("Hits", hits);
        tag.putFloat("StandFor", standFor);
        tag.putBoolean("Felled", felled);
        tag.putString("Wood", wood);
    }

    @Override
    public void load(CompoundTag tag) {
        super.load(tag);
        Direction d = Direction.byName(tag.getString("Side"));
        side = d == null || d.getAxis().isVertical() ? Direction.NORTH : d;
        at = tag.contains("At") ? tag.getInt("At") : 8;
        if (tag.contains("Notch")) notch.load(tag.getLongArray("Notch"));
        else { notch.load(new long[4]); notch.slab(side, tag.getFloat("Depth")); }    // збережено до 1.0.8
        tough = tag.contains("Tough") ? tag.getFloat("Tough") : 1;
        hits = tag.getInt("Hits");
        standFor = tag.getFloat("StandFor");
        profile = null;
        felled = tag.getBoolean("Felled");
        wood = tag.contains("Wood") ? tag.getString("Wood") : "oak";
    }

    @Override
    public CompoundTag getUpdateTag() {
        return saveWithoutMetadata();
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public net.minecraft.world.phys.AABB getRenderBoundingBox() {
        return new net.minecraft.world.phys.AABB(worldPosition).inflate(0.25);
    }
}
