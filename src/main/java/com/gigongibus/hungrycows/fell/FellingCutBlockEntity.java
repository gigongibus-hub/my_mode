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
    private Direction.Axis axis = Direction.Axis.Y;   // уздовж чого йде колода: стовбур — угору, гілка — убік (Fij, 26.12)
    private boolean stripped;                    // колоду обтесали ще до зарубки
    private boolean hiStays;                     // після падіння лишилась дальня вздовж осі частина (у гілки), а не ближня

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

    public Direction.Axis axis() { return axis; }
    public boolean stripped() { return stripped; }
    public boolean hiStays() { return hiStays; }

    // ---------- колода лежить (гілка): зарубку рахуємо так, ніби вона стоїть ----------

    /** Поворот «колода, що стоїть» → так, як вона йде насправді */
    private org.joml.Matrix3d turn() {
        return axis == Direction.Axis.X ? new org.joml.Matrix3d().rotationZ(-Math.PI / 2)
                : axis == Direction.Axis.Z ? new org.joml.Matrix3d().rotationX(Math.PI / 2) : new org.joml.Matrix3d();
    }

    public net.minecraft.world.phys.Vec3 dirFromLog(net.minecraft.world.phys.Vec3 v) {
        var o = turn().transform(new org.joml.Vector3d(v.x, v.y, v.z));
        return new net.minecraft.world.phys.Vec3(o.x, o.y, o.z);
    }

    public net.minecraft.world.phys.Vec3 dirToLog(net.minecraft.world.phys.Vec3 v) {
        var o = turn().transformTranspose(new org.joml.Vector3d(v.x, v.y, v.z));
        return new net.minecraft.world.phys.Vec3(o.x, o.y, o.z);
    }

    /** Точка в пікселях блока ↔ у колоді, що стоїть */
    public net.minecraft.world.phys.Vec3 fromLog(net.minecraft.world.phys.Vec3 v) { return dirFromLog(v.subtract(8, 8, 8)).add(8, 8, 8); }
    public net.minecraft.world.phys.Vec3 toLog(net.minecraft.world.phys.Vec3 v) { return dirToLog(v.subtract(8, 8, 8)).add(8, 8, 8); }

    /** Частина колоди по один бік розрубу (hi — далі вздовж осі), зі зрубом, на своєму місці в клітинці */
    public com.gigongibus.hungrycows.chop.WoodPiece part(boolean hi) {
        return piece(hi ? at : 0, hi ? 16 : at, !hi, hi);
    }

    /** Те, що зараз стоїть у клітинці: колода із зарубкою або пень */
    public com.gigongibus.hungrycows.chop.WoodPiece rest() {
        return felled ? part(hiStays) : piece(0, 16, true, true);
    }

    private com.gigongibus.hungrycows.chop.WoodPiece piece(int y0, int y1, boolean lo, boolean hi) {
        var w = com.gigongibus.hungrycows.chop.WoodPiece.whole(Direction.Axis.Y, !stripped, false, wood);
        w.y = y0;
        w.sy = y1 - y0;
        for (Direction d : new Direction[]{ Direction.DOWN, Direction.UP }) if (d == Direction.DOWN ? y0 > 0 : y1 < 16) {
            w.cut |= (byte) (1 << d.get3DDataValue());
            w.faces[d.get3DDataValue()] = com.gigongibus.hungrycows.chop.WoodPiece.END;
        }
        w.carve = com.gigongibus.hungrycows.chop.Carve.of(lo ? profile()[0] : null, hi ? profile()[1] : null, at, w);
        if (axis == Direction.Axis.Y) return w;
        var o = w.rotated(turn());
        if (axis == Direction.Axis.X) o.x = y0; else o.z = y0;
        return o;
    }

    public void start(Direction side, int at, String wood, float tough, Direction.Axis axis, boolean stripped) {
        this.axis = axis;
        this.stripped = stripped;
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

    public void fell() { fell(false); }

    public void fell(boolean hiStays) {
        this.hiStays = hiStays;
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
        tag.putString("Axis", axis.getName());
        tag.putBoolean("Stripped", stripped);
        tag.putBoolean("HiStays", hiStays);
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
        Direction.Axis a = Direction.Axis.byName(tag.getString("Axis"));
        axis = a == null ? Direction.Axis.Y : a;
        stripped = tag.getBoolean("Stripped");
        hiStays = tag.getBoolean("HiStays");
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
