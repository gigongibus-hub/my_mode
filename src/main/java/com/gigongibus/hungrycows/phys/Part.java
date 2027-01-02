package com.gigongibus.hungrycows.phys;

import com.gigongibus.hungrycows.chop.WoodPiece;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import com.gigongibus.hungrycows.weight.Moist;
import com.gigongibus.hungrycows.weight.WoodWeight;
import org.joml.Vector3d;

/**
 * Частина фізичного тіла (Fij, 20.11: «реальна фізика дерева і шматків»): брусок у системі тіла — або цілий блок (колода, листок),
 * або шматок колоди з розрубки (`WoodPiece`). Брусок у системі тіла завжди рівний (вздовж осей), тіло ж повертається як завгодно.
 */
public final class Part {
    public static final byte BLOCK = 0, PIECE = 1;

    public final byte kind;
    public final BlockState state;        // BLOCK: який блок (для малювання й коли стане блоком)
    public final WoodPiece piece;         // PIECE: шматок
    public final Vector3d c;              // центр у системі тіла
    public final double hx, hy, hz;       // пів розмірів, бл.
    public double mass;                   // тонн: порода, розмір, волога (`WoodWeight`)
    public final double vol;              // скільки блока
    public Moist moist;                   // BLOCK: волога колоди (шматок пам'ятає сам)
    public final boolean leaf;            // листок (і ліана): м'який, ламається
    public boolean gone;                  // відламався / розчавлено
    public byte snow;                     // на яких боках лежить сніг: біт на бік у системі тіла, 0 — немає (`SnowOnWood`)

    /** BLOCK: чверть товстого стовбура — де серцевина (`WoodPiece.heart`; шматок пам'ятає сам) */
    public byte heart;
    private WoodPiece look;

    /** Ціла колода-чверть як шматок — намалювати й покласти (лише читати) */
    public WoodPiece look() { return look == null ? look = BodyChop.pieceOf(this) : look; }

    /** Горить (`Burning`): колода й листок — тут, шматок пам'ятає сам */
    private boolean lit;

    public boolean lit() { return piece != null ? piece.lit : lit; }
    public void lit(boolean on) { if (piece != null) piece.lit = on; else lit = on; }

    /** Для передачі гравцю */
    byte fire() { return (byte) (lit() ? 1 : 0); }
    void fire(byte f) { lit(f != 0); }

    public boolean snowOn(net.minecraft.core.Direction d) { return (snow >> d.ordinal() & 1) != 0; }

    /** Скільки бруска у воді (0…1) і куди тече вода там (бл./с) — рахує `PhysicsWorld` раз на тік, не зберігається */
    public double wet, flowX, flowZ;
    /** Точки дотику (у системі тіла), що не всередині сусідніх частин; null — ще не пораховано */
    double[] samples;

    private Part(byte kind, BlockState state, WoodPiece piece, Vector3d c, double hx, double hy, double hz, double mass, boolean leaf) {
        this.kind = kind;
        this.state = state;
        this.piece = piece;
        this.c = c;
        this.hx = hx;
        this.hy = hy;
        this.hz = hz;
        this.mass = mass;
        this.vol = 8 * hx * hy * hz * (piece == null || piece.dug == null ? 1 : piece.dug.left());
        this.leaf = leaf;
    }

    /** Котра це частина тіла (`RigidBody.parts`); base — для бруска зрубаної частини: сама частина */
    public int of;
    Part base;

    /** Тверда форма частини: рівна — сама вона; зі зрубом — кілька брусків, як вона виглядає (Fij, 27.12) */
    java.util.List<Part> solids() {
        if (piece == null || piece.plain()) return java.util.List.of(this);
        java.util.List<Part> l = new java.util.ArrayList<>();
        for (float[] b : piece.solids()) {
            Part p = new Part(kind, state, piece, new Vector3d(c).add(((b[0] + b[3]) / 2 - piece.x - piece.sx / 2.0) / 16, ((b[1] + b[4]) / 2 - piece.y - piece.sy / 2.0) / 16,
                    ((b[2] + b[5]) / 2 - piece.z - piece.sz / 2.0) / 16), (b[3] - b[0]) / 32.0, (b[4] - b[1]) / 32.0, (b[5] - b[2]) / 32.0, 0, false);
            p.base = this;
            l.add(p);
        }
        return l;
    }

    /** Цілий блок з нижнім кутом у local (система тіла) */
    private static Part block(BlockState state, Vector3d corner, double mass, boolean leaf) {
        return new Part(BLOCK, state, null, new Vector3d(corner).add(0.5, 0.5, 0.5), 0.5, 0.5, 0.5, mass, leaf);
    }

    public static Part leaf(BlockState state, Vector3d corner) {
        return block(state, corner, PhysicsWorld.LEAF_MASS, true);
    }

    /** Ціла колода; moist null — щойно зрубана */
    public static Part log(BlockState state, Vector3d corner, Moist moist) {
        Part p = block(state, corner, 0, false);
        p.moist = moist == null ? Moist.fresh() : moist;
        p.weigh();
        return p;
    }

    public Moist moist() {
        return piece != null ? piece.moist : moist;
    }

    void moist(Moist m) {
        if (piece != null) piece.moist = m; else moist = m;
        weigh();
    }

    /** Вага — за породою, розміром і вологою */
    void weigh() {
        if (!leaf) mass = WoodWeight.mass(piece != null ? piece.wood : com.gigongibus.hungrycows.chop.Chopping.woodOf(state), vol, moist());
    }

    /** Маса води, яку витісняє весь брусок */
    double water() {
        return leaf ? mass / PhysicsWorld.LEAF_DENSITY : WoodWeight.water(vol);
    }

    /** Шматок: брусок piece.x…x+sx (пікс.) у блоці з нижнім кутом corner */
    public static Part piece(WoodPiece p, Vector3d corner) {
        Vector3d c = new Vector3d(corner).add((p.x + p.sx / 2.0) / 16, (p.y + p.sy / 2.0) / 16, (p.z + p.sz / 2.0) / 16);
        Part part = new Part(PIECE, null, p.bare(), c, p.sx / 32.0, p.sy / 32.0, p.sz / 32.0, 0, false);
        if (p.snow) part.snow = (byte) (1 << net.minecraft.core.Direction.UP.ordinal());     // купа зі снігом стала тілом
        part.piece.snow = false;
        if (part.piece.moist == null) part.piece.moist = Moist.fresh();
        part.weigh();
        return part;
    }

    public double h(int axis) {
        return axis == 0 ? hx : axis == 1 ? hy : hz;
    }

    public double c(int axis) {
        return axis == 0 ? c.x : axis == 1 ? c.y : c.z;
    }

    /** Точка local (система тіла) усередині бруска, з запасом eps */
    public Part copy() {
        Part p = new Part(kind, state, piece == null ? null : piece.copy(), new Vector3d(c), hx, hy, hz, mass, leaf);
        p.gone = gone;
        p.snow = snow;
        p.moist = moist;
        p.lit = lit;
        p.heart = heart;
        return p;
    }

    public boolean contains(double x, double y, double z, double eps) {
        return Math.abs(x - c.x) < hx + eps && Math.abs(y - c.y) < hy + eps && Math.abs(z - c.z) < hz + eps;
    }

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putByte("K", kind);
        if (state != null) t.put("S", NbtUtils.writeBlockState(state));
        if (piece != null) t.put("P", piece.save());
        t.putDouble("X", c.x);
        t.putDouble("Y", c.y);
        t.putDouble("Z", c.z);
        t.putDouble("HX", hx);
        t.putDouble("HY", hy);
        t.putDouble("HZ", hz);
        t.putDouble("M", mass);
        if (moist != null) t.put("Moist", moist.save());
        if (leaf) t.putBoolean("L", true);
        if (gone) t.putBoolean("G", true);
        if (snow != 0) t.putByte("Snowy", snow);
        if (piece == null && lit) t.putBoolean("Lit", true);
        if (heart != 0) t.putByte("Heart", heart);
        return t;
    }

    public static Part load(CompoundTag t, Level level) {
        byte k = t.getByte("K");
        BlockState s = t.contains("S") ? NbtUtils.readBlockState(level == null ? net.minecraft.core.registries.BuiltInRegistries.BLOCK.asLookup() : level.holderLookup(Registries.BLOCK), t.getCompound("S")) : null;
        WoodPiece p = t.contains("P") ? WoodPiece.load(t.getCompound("P")) : null;
        Part part = new Part(k, s, p, new Vector3d(t.getDouble("X"), t.getDouble("Y"), t.getDouble("Z")),
                t.getDouble("HX"), t.getDouble("HY"), t.getDouble("HZ"), t.getDouble("M"), t.getBoolean("L"));
        part.gone = t.getBoolean("G");
        part.heart = t.getByte("Heart");
        part.snow = t.contains("Snow") ? (byte) (1 << t.getByte("Snow") - 1) : t.getByte("Snowy");      // "Snow" — 1.0.49: один бік
        if (t.contains("Moist")) part.moist = Moist.load(t.getCompound("Moist"));
        if (p == null) part.lit = t.getBoolean("Lit");
        part.weigh();
        if (t.contains("C") && p != null) p.carve = com.gigongibus.hungrycows.chop.Carve.old(t.getByteArray("C"), p);   // до 1.0.12
        return part;
    }

    /** Для передачі гравцю (без «gone» — його передає окремий список) */
    public void write(net.minecraft.network.FriendlyByteBuf buf) {
        buf.writeByte(kind);
        buf.writeVarInt(state == null ? 0 : Block.getId(state));
        if (kind == PIECE) buf.writeNbt(piece.save());
        buf.writeFloat((float) c.x);
        buf.writeFloat((float) c.y);
        buf.writeFloat((float) c.z);
        buf.writeFloat((float) hx);
        buf.writeFloat((float) hy);
        buf.writeFloat((float) hz);
        buf.writeBoolean(leaf);
        buf.writeByte(snow);
        buf.writeByte(fire());
        buf.writeByte(heart);
    }

    public static Part read(net.minecraft.network.FriendlyByteBuf buf) {
        byte k = buf.readByte();
        int sid = buf.readVarInt();
        WoodPiece p = k == PIECE ? WoodPiece.load(buf.readNbt()) : null;
        Vector3d c = new Vector3d(buf.readFloat(), buf.readFloat(), buf.readFloat());
        double hx = buf.readFloat(), hy = buf.readFloat(), hz = buf.readFloat();
        boolean leaf = buf.readBoolean();
        Part part = new Part(k, k == BLOCK ? Block.stateById(sid) : null, p, c, hx, hy, hz, 0, leaf);
        part.snow = buf.readByte();
        part.fire(buf.readByte());
        part.heart = buf.readByte();
        return part;
    }
}
