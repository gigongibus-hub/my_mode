package com.gigongibus.hungrycows.phys;

import com.gigongibus.hungrycows.CowHearing;
import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPieceItem;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.entity.IEntityAdditionalSpawnData;
import net.minecraftforge.network.NetworkHooks;
import org.joml.Quaterniond;
import org.joml.Quaternionf;
import org.joml.Vector3d;

import java.util.BitSet;

/**
 * Фізичне тіло з дерева у світі (Fij, 20.11): повалене дерево (колоди, обрубок над зарубкою, листя) або шматок з розрубки.
 * Рахує його `PhysicsWorld`; сутність лише зберігає, передає гравцям і робить те, що видно й чути. Дерево, що лежить нерухомо
 * 20 с, стає звичайними блоками (колоди лежать, листя лишається); шматок за 3 с — купою (`WoodPileBlock`). Шматок можна
 * забрати ПКМ і штовхнути ЛКМ.
 */
public class WoodBodyEntity extends Entity implements IEntityAdditionalSpawnData {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final int TREE_REST_TICKS = 400;     // дерево лежить нерухомо 20 с — стає блоками
    public static final int FREEZE_TICKS = 40;         // дерево лежить нерухомо 2 с — «застигло»: стоїть, як упало, і більше не рахується (Fij, 27.12)
    public static final int PIECE_REST_TICKS = 30;     // шматок — 1,5 с, і стає купою (рубати далі; було 3 с)
    public static final int CHIP_VOLUME = 60;          // тріска — до 60 кубічних пікселів …
    public static final double CHIP_FLAT = 0.9;        // … лежить пласко, коли нахилена менше ~25°
    public static final double SETTLE_TURN_DEG = 10;    // розрублене, що лежить косіше, саме не довертається — лишається фізичним (Fij, 24.12)
    public static final int JAM_TICKS = 60;             // шматок стільки тіків тупцює на місці й не засинає — лягає купою
    public static final double JAM_MOVE = 0.3;          // «на місці» — зсунувся не більше (бл.)
    public static final int INSIDE_TICKS = 4;           // стільки тіків середина шматка всередині блока — лягає купою поруч
    public static final int SLOW_AFTER = 120;           // стільки тіків після розрубу ледь повзе — теж досить, лягає купою
    public static final double SLOW_V = 0.5;            // «ледь повзе» (бл./с)
    public static final double JAM_CORE = 0.02;         // «середина» — кубик такої половини (бл.)
    public static final int GLIDE_TICKS = 14;           // повалене дерево: стільки тіків плавно довертається по сітці, потім стає блоками
    public static final int LEAVE_TICKS = 4;            // блоки вже стоять, а тіло ще стільки тіків видно: гра малює нові блоки не одразу, дерево блимало
    public static final int THUD_GAP = 6;              // гупає не частіше раз на 0,3 с
    public static final double HEAVY = 12;             // стільки тонн — найсильніше тремтіння землі (Fij «важче»: було 40, потім 20)
    public static final double SHAKES = 2, DULL = 0.45;    // від стількох тонн земля здригається; від стількох гупає глухо
    public static final double PUNCH = 0.9;            // ЛКМ по шматку: поштовх (маса × бл./с; Fij «важче»: було 1,5)
    public static final int CREAK_EVERY = 9;           // поки хилиться на пні — тріщить
    public static final double LEAF_SHED = 0.25;       // листя обривається в польоті: частинок за тік на рад/с
    public static final int LEAF_SHED_TIMES = 12;    // …і стільки разів за тік: листя видно, поки дерево летить (Fij, 26.12: справжні листки; було 4)
    public static final int MAX_AGE = 20 * 120;        // 2 хв і досі рухається — однаково стає блоками
    public static final double BESIDE = 1.5;           // відрубана колода ближче стількох блоків до стовбура — ще «біля нього»
    public static final byte TREE = 0, PIECE = 1;
    public static final double RUSH_FROM = 0.5, RUSH_TILT = 0.85;      // повернулось швидше 0,5 рад/с і нахилилось далі ~32° — крона зашуміла
    public static final double BIG_SPLASH_MASS = 4, BIG_SPLASH_SPEED = 3;   // від 4 т і 3 бл./с — стіна води
    public static final double SPLASH_SPEED = 1.5;     // упало у воду швидше — сплеск і бризки

    private static final EntityDataAccessor<Quaternionf> DATA_Q = SynchedEntityData.defineId(WoodBodyEntity.class, EntityDataSerializers.QUATERNION);
    private static final EntityDataAccessor<CompoundTag> DATA_GONE = SynchedEntityData.defineId(WoodBodyEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> DATA_SNOW = SynchedEntityData.defineId(WoodBodyEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> DATA_FIRE = SynchedEntityData.defineId(WoodBodyEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<Integer> DATA_THUD = SynchedEntityData.defineId(WoodBodyEntity.class, EntityDataSerializers.INT);
    // мотузка до коня (`Rope`): гравцю — id коня й вузол у системі тіла (−1 — немає)
    private static final EntityDataAccessor<CompoundTag> DATA_ROPE = SynchedEntityData.defineId(WoodBodyEntity.class, EntityDataSerializers.COMPOUND_TAG);

    // дерево ось-ось стане блоками (Fij, 23.12: «різко розвертається»): куди плавно їде кожна частина (місце; вісь — у «A»; 3 — зникне)
    private static final EntityDataAccessor<CompoundTag> DATA_GLIDE = SynchedEntityData.defineId(WoodBodyEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private int glide = -1;                            // сервер: скільки тіків уже довертається (−1 — ні)
    public Object clientFire;                          // гравець: які боки відкриті вогню (`client/Flames`)
    public Object clientMesh;                          // гравець: готовий малюнок (`client/WoodMesh`)
    public Object clientLight;                         // гравець: світло й тіні тіла (`client/BodyLight`)
    public long glideNanos;                            // гравець: коли почало

    public java.util.UUID ropeHorse;                   // сервер: до якого коня прив'язана
    int ropeMissing;                                 // стільки тіків коня немає у світі
    public int ropeHorseId = -1;
    public final Vector3d ropeLocal = new Vector3d();  // вузол на колоді (система тіла)
    // нитки до інших колод і парканів (`Tether`); пов'язана колода не стає блоками
    public final java.util.List<Tether.Tie> ties = new java.util.ArrayList<>();
    public boolean tethered;
    private static final EntityDataAccessor<CompoundTag> DATA_TIES = SynchedEntityData.defineId(WoodBodyEntity.class, EntityDataSerializers.COMPOUND_TAG);

    // ЗАСТИГЛЕ ДЕРЕВО (Fij, 27.12: «щоб дерево ставало блоком, але впало не звично»): лежить так, як упало, тверде, а гра його не рахує — ні
    // падіння, ні ваги, ні опори. Прокидається (`body.asleep` = false) лише від події: рубають, штовхають, вибух, зникла опора, хтось налетів.
    public boolean frozen;
    boolean check;                                     // щось поруч змінилось — раз перевірити, чи є ще опора
    /** Зсунули руками (удар, перетягування): по сітці блоків уже не вирівнюється */
    public boolean moved;
    long lastNudge;
    // гравець тягне за собою (`Trunk`): хто, за яке місце (система тіла), на чому лежить
    net.minecraft.server.level.ServerPlayer dragger;
    final Vector3d dragLocal = new Vector3d();
    double[] dragGround;
    double dragHold, dragSpeed, dragMax;               // відстань, на якій тримає; теперішня швидкість; межа за землею й вагою
    double dragAway;                                   // згладжене «на скільки гравець далі, ніж тримає»
    // удар зсуває плавно (`Trunk.nudge`): куди їде
    Vector3d easePos;
    org.joml.Quaterniond easeQ;
    private final Vector3d easeV = new Vector3d(), easeW = new Vector3d();   // з якою швидкістю вже їде (бл. і рад за тік)
    public static final byte ROCK = 80, ROCK_BACK = 81;   // гравцю: стовбур перекотився й вертається
    public static final float ROCK_DEG = 1.2F, ROCK_FADE = 7;   // стовбур з кроною: на скільки градусів хитнеться і як швидко вертається (за с); голий лежить рівно
    private float rockA, rockV;                        // кут і швидкість у мить останнього удару — наступний додається, а не починає з нуля
    private long rockNanos;
    private boolean rocking;
    private static final EntityDataAccessor<CompoundTag> DATA_HINGE = SynchedEntityData.defineId(WoodBodyEntity.class, EntityDataSerializers.COMPOUND_TAG);   // тримається за пень: де й куди падає (гравцю — волокна в зрубі)
    public Object clientFall;                          // гравцю: як гнеться стовбур (`client/TreeFall`)
    private static final EntityDataAccessor<CompoundTag> DATA_DRAG = SynchedEntityData.defineId(WoodBodyEntity.class, EntityDataSerializers.COMPOUND_TAG);

    public RigidBody body = new RigidBody();
    public byte kind = TREE;
    int seamKey;                                       // стик колод, у який уже били (`BodyChop.chopSeam`) …
    public boolean parted;                             // відрубане рівно по стику: поки лежить біля стовбура, блоком не стає (зрослося б назад)
    private boolean beside;                            // … і чи є поруч стовбур (перевіряє раз на секунду)
    float seamForce;                                   // … і скільки сили набралось
    private long lastThud = -100;
    private boolean wasInWater;
    private int thudSeq;
    private boolean thudded, shook, rushed;
    // гравцю: попередній і теперішній поворот (плавно між тіками)
    public final Quaternionf prevQ = new Quaternionf(), curQ = new Quaternionf();
    private boolean gotQ;

    public WoodBodyEntity(EntityType<? extends WoodBodyEntity> type, Level level) {
        super(type, level);
        noPhysics = true;
    }

    public WoodBodyEntity(Level level, RigidBody body, byte kind) {
        this(Physics.WOOD_BODY.get(), level);
        this.body = body;
        this.kind = kind;
        if (body.dirty) body.recompute();
        setPos(body.pos.x, body.pos.y, body.pos.z);
        syncQ();
    }

    // ---------- тверде (по ньому ходять) ----------
    // Fij (21.11, «як у Create Aeronautics»): рамок-латок більше немає — крок кожної істоти перевіряється з повернутими брусками
    // точно (`BodyCollision`, через mixin у `Entity.collide`).

    @Override
    protected void defineSynchedData() {
        entityData.define(DATA_Q, new Quaternionf());
        entityData.define(DATA_GONE, new CompoundTag());
        entityData.define(DATA_THUD, 0);
        entityData.define(DATA_SNOW, new CompoundTag());
        entityData.define(DATA_FIRE, new CompoundTag());
        entityData.define(DATA_ROPE, new CompoundTag());
        entityData.define(DATA_TIES, new CompoundTag());
        entityData.define(DATA_GLIDE, new CompoundTag());
        entityData.define(DATA_HOLDER, -1);
        entityData.define(DATA_DRAG, new CompoundTag());
        entityData.define(DATA_HINGE, new CompoundTag());
        entityData.define(DATA_PONDS, new CompoundTag());
    }

    private static final EntityDataAccessor<CompoundTag> DATA_PONDS = SynchedEntityData.defineId(WoodBodyEntity.class, EntityDataSerializers.COMPOUND_TAG);   // рідина у видовбаному
    public double rainSeen = -1;                       // скільки міліметрів дощу вже враховано (`WoodClock.rainMm`)
    public Object pondsSeen, clientPonds;              // гравцю: за якою звісткою пораховано воду; готова поверхня (`client/VesselRenderer`)

    /** Рідина змінилась — показати гравцям */
    public void syncPonds() {
        CompoundTag t = new CompoundTag();
        if (!body.ponds.isEmpty()) t.put("P", com.gigongibus.hungrycows.chop.Ponds.save(body.ponds));
        if (!t.equals(entityData.get(DATA_PONDS))) entityData.set(DATA_PONDS, t);
    }

    /** Гравцю: рідина, як її назвав сервер */
    public ListTag pondsTag() { return entityData.get(DATA_PONDS).getList("P", Tag.TAG_COMPOUND); }

    private void syncQ() {
        entityData.set(DATA_Q, new Quaternionf((float) body.q.x, (float) body.q.y, (float) body.q.z, (float) body.q.w));
    }

    private void syncHinge() {
        if (body.hinged != entityData.get(DATA_HINGE).isEmpty()) return;
        CompoundTag t = new CompoundTag();
        if (body.hinged) {
            t.putDouble("X", body.pivot.x);
            t.putDouble("Y", body.pivot.y);
            t.putDouble("Z", body.pivot.z);
            t.putFloat("DX", (float) body.fallDir.x);
            t.putFloat("DZ", (float) body.fallDir.z);
            t.putFloat("H", (float) body.hingeHalf);
        }
        entityData.set(DATA_HINGE, t);
    }

    /** Гравцю: зруб, за який ще тримається (порожньо — уже відірвалось) */
    public CompoundTag hingeClient() {
        return entityData.get(DATA_HINGE);
    }

    void syncRope() {
        CompoundTag t = new CompoundTag();
        t.putInt("H", ropeHorse == null ? -1 : ropeHorseId);
        t.putDouble("X", ropeLocal.x);
        t.putDouble("Y", ropeLocal.y);
        t.putDouble("Z", ropeLocal.z);
        entityData.set(DATA_ROPE, t);
    }

    void syncTies() {
        entityData.set(DATA_TIES, Tether.clientTag(ties));
    }

    /** Гравцю: нитки цієї колоди (`Tether.clientTag`) */
    public CompoundTag clientTies() {
        return entityData.get(DATA_TIES);
    }

    /** Гравцю: id коня, до якого прив'язана (−1 — ні), і вузол */
    public int ropeHorseClient(Vector3d knotLocal) {
        CompoundTag t = entityData.get(DATA_ROPE);
        if (!t.contains("H")) return -1;
        knotLocal.set(t.getDouble("X"), t.getDouble("Y"), t.getDouble("Z"));
        return t.getInt("H");
    }

    public void partsChanged() {
        BitSet b = new BitSet();
        for (int i = 0; i < body.parts.size(); i++) if (body.parts.get(i).gone) b.set(i);
        CompoundTag t = new CompoundTag();
        t.putLongArray("G", b.toLongArray());
        entityData.set(DATA_GONE, t);
        body.dirty = true;
    }

    /** Сніг на колодах змінився — показати гравцям */
    void syncSnow() {
        byte[] s = new byte[body.parts.size()];
        for (int i = 0; i < s.length; i++) s[i] = body.parts.get(i).snow;
        CompoundTag t = new CompoundTag();
        t.putByteArray("S", s);
        entityData.set(DATA_SNOW, t);
    }

    /** Що горить — показати гравцям */
    void syncFire() {
        byte[] s = new byte[body.parts.size()];
        for (int i = 0; i < s.length; i++) s[i] = body.parts.get(i).fire();
        if (java.util.Arrays.equals(s, entityData.get(DATA_FIRE).getByteArray("F"))) return;
        CompoundTag t = new CompoundTag();
        t.putByteArray("F", s);
        entityData.set(DATA_FIRE, t);
    }

    /** Вогонь: де поруч горить щось чуже, чи вже оглянули місце — веде `Burning` */
    final it.unimi.dsi.fastutil.longs.LongOpenHashSet heat = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
    boolean fireSeen;

    /** Хоч одна частина горить — блоками не стає */
    private boolean burning() {
        for (Part p : body.parts) if (!p.gone && p.lit()) return true;
        return false;
    }

    public boolean isPiece() {
        return !left() && kind == PIECE && body.alive() == 1 && body.parts.stream().anyMatch(p -> !p.gone && p.kind == Part.PIECE);
    }

    // ---------- щотіку ----------

    @Override
    public void onAddedToWorld() {
        super.onAddedToWorld();
        BodyCollision.add(this);
        if (level() instanceof ServerLevel sl) PhysicsWorld.of(sl).add(this);
    }

    @Override
    public void onRemovedFromWorld() {
        super.onRemovedFromWorld();
        // зникла назавжди (стала блоками, розсипалась) — її нитки падають на землю; вивантаження чанка — ні
        if (!level().isClientSide && !ties.isEmpty() && getRemovalReason() != null && getRemovalReason().shouldDestroy()) Tether.dropAll(this);
        if (level() instanceof ServerLevel sl) {
            if (getRemovalReason() != null && getRemovalReason().shouldDestroy()) for (var p : body.ponds) {      // згоріло, зламали — вода розлилась
                Vector3d w = body.toWorld(p.mid.x, p.mid.y, p.mid.z, new Vector3d());
                com.gigongibus.hungrycows.chop.Vessel.splash(sl, new Vec3(w.x, w.y, w.z), p.kind, p.litres);
            }
            pressing.clear(sl, this);
            if (ropeHorse != null) {                                    // зникла — повідець падає; вивантажили — кінь поки вільний
                if (getRemovalReason() != null && getRemovalReason().shouldDestroy()) Rope.untie(this, null);
                else if (sl.getEntity(ropeHorse) instanceof net.minecraft.world.entity.animal.horse.AbstractHorse h) Rope.slow(h, 0);
            }
        }
        BodyCollision.remove(this);
        if (dragger != null) setDragger(null, null);
        if (level() instanceof ServerLevel sl) { PhysicsWorld.of(sl).remove(this); PhysicsWorld.of(sl).recheck(this); }
    }

    @Override
    public void tick() {
        if (!level().isClientSide && leaving == 0) com.gigongibus.hungrycows.chop.Ponds.tick(this);
        if (frozen && body.asleep) return;
        super.tick();
        if (level().isClientSide) {
            prevQ.set(curQ);
            curQ.set(entityData.get(DATA_Q));
            if (!gotQ) { prevQ.set(curQ); gotQ = true; }
            glideDragged();
            body.q.set(curQ.x, curQ.y, curQ.z, curQ.w);
            body.pos.set(getX(), getY(), getZ());
            body.updateWorld();
            shedLeaves();
            net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(net.minecraftforge.api.distmarker.Dist.CLIENT, () -> () -> com.gigongibus.hungrycows.client.Flames.tick(this));
            if (kind == TREE) net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(net.minecraftforge.api.distmarker.Dist.CLIENT, () -> () ->
                    com.gigongibus.hungrycows.client.TreeFall.tick(this));
            return;
        }
        if (leaving > 0) { if (--leaving == 0) discard(); return; }
        if (level() instanceof ServerLevel sl) PhysicsWorld.of(sl).add(this);
    }

    // ---------- гравцю: стовбур, який тягнуть, їде рівно (Fij, 27.12, відео: «дерево все одно трясеться») ----------
    // Сервер шле місце раз на тік, але доходить воно нерівно: то нічого, то одразу два — стовбур перед очима стояв і стрибав. Тепер гра
    // гравця веде його сама за виміряною швидкістю й лише м'яко підправляє до того, що каже сервер.
    private static final double GLIDE_FIX = 0.3, GLIDE_LEARN = 0.05;   // за тік: частка похибки в місці … і у швидкості
    private static final double GLIDE_JUMP = 1.5;                      // розійшлось більше (бл.) — одразу на місце
    private static final double GLIDE_HIT = 0.4, GLIDE_HIT_GROW = 3;    // від удару: частка похибки за тік, а розійшлось більше — швидше
    private static final int GLIDE_HIT_TICKS = 60;                     // … і стільки тіків після удару
    private boolean glideHit;
    private static final int GLIDE_AFTER = 20;                         // відпустили — ще стільки тіків плавно доїжджає
    private final Vector3d netPos = new Vector3d(), glideLocal = new Vector3d(), glideAt = new Vector3d(), glideV = new Vector3d(), glideW = new Vector3d();
    private final Quaterniond glideQ = new Quaterniond();
    private int gliding;

    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps, boolean teleport) {
        netPos.set(x, y, z);
        if (gliding == 0) super.lerpTo(x, y, z, yRot, xRot, steps, teleport);
    }

    /** Гравцю: по стовбуру вдарили — зсув від удару теж показувати рівно (місце від сервера доходить сходинками) */
    private void glideFromHit() {
        if (draggerId(null) >= 0) return;
        if (gliding == 0) {
            Vector3d mid = new Vector3d();
            int n = 0;
            for (Part p : body.parts) if (!p.gone && !p.leaf) { mid.add(p.c); n++; }
            glideLocal.set(mid.div(Math.max(1, n)));
            netPos.set(getX(), getY(), getZ());
            glideQ.set(curQ.x, curQ.y, curQ.z, curQ.w);
            glideQ.transform(glideAt.set(glideLocal)).add(getX(), getY(), getZ());
        }
        glideHit = true;
        gliding = GLIDE_HIT_TICKS;
    }

    private void glideDragged() {
        Vector3d local = new Vector3d();
        boolean now = draggerId(local) >= 0;
        if (!now && gliding == 0) return;
        Quaterniond net = new Quaterniond(curQ.x, curQ.y, curQ.z, curQ.w);
        if (now && (gliding == 0 || !local.equals(glideLocal))) {          // узялись (або взялись за інше місце)
            if (gliding == 0) { netPos.set(getX(), getY(), getZ()); glideQ.set(prevQ.x, prevQ.y, prevQ.z, prevQ.w); glideV.zero(); glideW.zero(); }
            glideLocal.set(local);
            glideQ.transform(glideAt.set(local)).add(getX(), getY(), getZ());
        }
        if (now) glideHit = false;
        if (glideHit) { glideV.zero(); glideW.zero(); }
        gliding = now ? GLIDE_AFTER : gliding - 1;
        Vector3d miss = net.transform(new Vector3d(glideLocal)).add(netPos).sub(glideAt.add(glideV));
        turnBy(glideQ, glideW, 1);
        Vector3d turn = turnTo(glideQ, net);
        if (gliding == 0 && miss.length() + turn.length() > 0.004) gliding = 1;            // ще не доїхав
        if (gliding == 0 || miss.length() > GLIDE_JUMP) {
            glideV.zero(); glideW.zero();
            glideQ.set(net);
            net.transform(glideAt.set(glideLocal)).add(netPos);
        } else if (glideHit) {
            glideAt.fma(Math.min(1, GLIDE_HIT + GLIDE_HIT_GROW * miss.length()), miss);
            turnBy(glideQ, turn, Math.min(1, GLIDE_HIT + GLIDE_HIT_GROW * turn.length()));
        } else {
            glideAt.fma(GLIDE_FIX, miss);
            glideV.fma(GLIDE_LEARN, miss);
            turnBy(glideQ, turn, GLIDE_FIX);
            glideW.fma(GLIDE_LEARN, turn);
        }
        curQ.set((float) glideQ.x, (float) glideQ.y, (float) glideQ.z, (float) glideQ.w);
        Vector3d o = glideQ.transform(new Vector3d(glideLocal)).negate().add(glideAt);
        setPos(o.x, o.y, o.z);
    }

    /** Найкоротший поворот від a до b: вісь × кут */
    private static Vector3d turnTo(Quaterniond a, Quaterniond b) {
        Quaterniond dq = new Quaterniond(b).mul(new Quaterniond(a).conjugate());
        if (dq.w < 0) dq.set(-dq.x, -dq.y, -dq.z, -dq.w);
        Vector3d turn = new Vector3d(dq.x, dq.y, dq.z);
        double s = turn.length();
        return turn.mul(s < 1e-9 ? 2 : 2 * Math.atan2(s, dq.w) / s);
    }

    /** Повернути q на вектор w (вісь × кут) × k */
    private static void turnBy(Quaterniond q, Vector3d w, double k) {
        double a = w.length() * k;
        if (a > 1e-9 || a < -1e-9) q.premul(new Quaterniond().rotateAxis(a, w.x, w.y, w.z)).normalize();
    }

    private final Pressing pressing = new Pressing();
    final it.unimi.dsi.fastutil.longs.LongOpenHashSet dented = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();   // де вже примʼяло землю
    private int denting;

    private int leaving;

    /** Стало блоками, лише домальовується */
    public boolean left() {
        return leaving > 0;
    }

    /** Стати блоками без блимання: блоки — одразу, саме тіло зникає трохи згодом (уже не тверде, не рахується, не зберігається) */
    private void settleDown() {
        layDown();
        leaving = LEAVE_TICKS;
        PhysicsWorld.of((ServerLevel) level()).remove(this);
        BodyCollision.remove(this);
    }

    @Override
    public boolean shouldBeSaved() {
        return leaving == 0 && super.shouldBeSaved();
    }

    private static final double SLIDE_SPEED = 1.6;      // з'їжджає з пня (бл./с) …
    private static final int SLIDE_TICKS = 60;          // … щонайдовше 3 с
    private static final double SLIDE_CLEAR = 0.1;      // … поки не відійде від нього на 0,1 бл.
    private int slide;
    private double slideX, slideZ, slideDx, slideDz, slideHalf;

    /** Голий верх пня впав — хай не зависає, спершись на пень: з'їжджає в бік падіння, поки весь не опиниться поруч (Fij, 26.12) */
    public void slideOff(double x, double z, net.minecraft.world.phys.Vec3 dir, double half) {
        slide = SLIDE_TICKS;
        slideX = x;
        slideZ = z;
        slideDx = dir.x;
        slideDz = dir.z;
        slideHalf = half;
    }

    private void slide() {
        if (slide <= 0 || body.hinged) return;
        slide--;
        Vector3d w = new Vector3d();
        double near = 1e9;
        for (Part p : body.parts) if (!p.gone && !p.leaf) for (int k = 0; k < 8; k++) {
            body.toWorld(p.c.x + ((k & 1) == 0 ? -p.hx : p.hx), p.c.y + ((k & 2) == 0 ? -p.hy : p.hy), p.c.z + ((k & 4) == 0 ? -p.hz : p.hz), w);
            near = Math.min(near, (w.x - slideX) * slideDx + (w.z - slideZ) * slideDz);
        }
        if (near > slideHalf + SLIDE_CLEAR) { slide = 0; return; }
        double add = SLIDE_SPEED - body.v.x * slideDx - body.v.z * slideDz;
        if (add > 0) body.v.add(slideDx * add, 0, slideDz * add);
        body.asleep = false;
        body.still = 0;
    }

    private Vector3d calmAt, calmUp, calmSide;
    private int calmTicks;

    /** Швидкість ніби є, а дерево стоїть на місці: тремтить на гілках — без цього великий дуб не засинав і за півхвилини */
    private boolean calm() {
        RigidBody b = body;
        if (b.mass < PhysicsWorld.KNOCK_MASS || b.hinged || b.inWater || dragger != null || tied() || slide != 0) { calmAt = null; return false; }
        Vector3d c = b.comWorld(new Vector3d()), up = b.rot.getColumn(1, new Vector3d()), side = b.rot.getColumn(0, new Vector3d());
        if (calmAt == null || calmAt.distance(c) > PhysicsWorld.CALM_MOVE || calmUp.distance(up) > PhysicsWorld.CALM_TURN || calmSide.distance(side) > PhysicsWorld.CALM_TURN) {
            calmAt = c; calmUp = up; calmSide = side; calmTicks = 0;
            return false;
        }
        if (++calmTicks < PhysicsWorld.CALM_TICKS) return false;
        calmAt = null;
        return true;
    }

    /** Після кроку фізики (з `PhysicsWorld.tick`): сон, блоки, істоти, звуки, передача гравцям */
    void afterPhysics() {
        ServerLevel level = (ServerLevel) level();
        PhysicsWorld world = PhysicsWorld.of(level);
        RigidBody b = body;
        if (holder != null) { easePos = null; Turning.step(this, world); syncQ(); return; }
        if (easing() && easeStep()) return;
        if (!keepFinite()) { lostPlace++;                                        // запасний захист: місце стало «не-числом» — назад, де було
            com.mojang.logging.LogUtils.getLogger().warn("[фізика] тіло {} втратило місце (NaN) — повернуто на {}", getId(), position());
            if (kind == PIECE) { toBlocks(); return; }
        }
        if (b.alive() == 0 || b.onlyLeaves()) {                       // від дерева лишилось саме листя — осипалось
            for (int i = 0; i < b.parts.size(); i++) {
                Part p = b.parts.get(i);
                if (p.gone || p.state == null) continue;
                Vector3d c = b.toWorld(p.c.x, p.c.y, p.c.z, new Vector3d());
                level.sendParticles(com.gigongibus.hungrycows.fell.Felling.leafFx(p.state, ParticleTypes.BLOCK), c.x, c.y, c.z, 3, 0.3, 0.3, 0.3, 0.05);
            }
            discard();
            return;
        }
        if (tickCount % AIR_EVERY == 0) air();
        slide();
        if (!b.asleep) {
            world.crushPlants(this);
            if (b.v.length() < PhysicsWorld.SLEEP_V && b.w.length() < PhysicsWorld.SLEEP_W && !b.hinged) {
                if (b.still > 5) b.falling = false;
                if (++b.still >= PhysicsWorld.SLEEP_TICKS) { b.asleep = true; b.slick = false; b.v.zero(); b.w.zero(); }
            } else {
                if (PhysicsWorld.DEBUG_WAKE && b.still >= 3) com.mojang.logging.LogUtils.getLogger().info("[фізика] тіло {} спокій {} → 0: v {} w {} шарнір {} вода {}",
                        getId(), b.still, String.format("%.3f", b.v.length()), String.format("%.3f", b.w.length()), b.hinged, b.inWater);
                b.still = 0;
            }
            if (!b.asleep && calm()) { b.falling = false; b.asleep = true; b.slick = false; b.v.zero(); b.w.zero(); }
        } else calmAt = null;
        if (b.inWater && !wasInWater && b.v.length() > SPLASH_SPEED) splash(level);
        wasInWater = b.inWater;
        setPos(b.pos.x, b.pos.y, b.pos.z);
        world.entities(this);
        b.asleepTicks = b.asleep ? b.asleepTicks + 1 : 0;
        // тисне на те, на чому лежить (Fij, 28.12); поки тріщить — не застигає й блоками не стає
        if (!b.asleep) pressing.clear(level, this);
        else if (Math.floorMod(b.asleepTicks, Pressing.EVERY) == 1 && !b.inWater && !b.hinged) {
            if (pressing.step(level, this, world.load(b))) { b.asleep = false; b.still = b.asleepTicks = 0; freeSince = tickCount; }
            else if (pressing.busy()) b.asleepTicks = 1 - Pressing.EVERY;
        }
        if ((laid || restsForever() && !b.hinged && !tied() && dragger == null) && !b.asleep && !b.inWater && tickCount - freeSince > MAX_AGE) { b.asleep = true; b.v.zero(); b.w.zero(); free(); }
        // на воді — завжди фізичне (Fij, 21.11): пливе, гойдається, тече за водою; блоками не стає
        if (!b.inWater && ropeHorse == null && !tethered && dragger == null && (b.asleepTicks >= (kind == TREE && !turned ? TREE_REST_TICKS : PIECE_REST_TICKS) && !staysAsLies()
                || !b.asleep && tickCount - freeSince > MAX_AGE)) {
            if (kind == PIECE || ++glide >= GLIDE_TICKS) { settleDown(); return; }
            if (glide == 0) {
                // Fij (27.12): «відрубана частина може поділитись на дві» — не лягає блоками цілим, то лежить одним тілом, як упало
                if (b.leafMass <= 0 && !Lattice.whole(Lattice.of(level, b, c -> chips(level, c)), b)) { glide = -1; moved = true; return; }
                entityData.set(DATA_GLIDE, glidePlan(level));
            }
        } else if (glide >= 0) {                                       // штовхнули, прив'язали — знову просто тіло
            glide = -1;
            entityData.set(DATA_GLIDE, new CompoundTag());
        }
        if (denting > 0) { denting--; Dents.press(level, this); if (denting == 0) dented.clear(); }
        if (b.asleepTicks >= FREEZE_TICKS && canSettle() && !pressing.busy()) {
            frozen = true;
            check = false;
            syncQ();
            return;
        }
        if (kind == PIECE && !b.inWater && ropeHorse == null && !tethered && dragger == null && jammed(level)) {
            if (insideTicks < INSIDE_TICKS && staysAsLies()) { b.asleep = true; b.v.zero(); b.w.zero(); jamTicks = 0; }   // тремтить косо — хай уже лежить
            else { settleDown(); return; }
        }
        if (b.pos.y < level.getMinBuildHeight() - 32) { discard(); return; }
        setPos(b.pos.x, b.pos.y, b.pos.z);
        syncQ();
        syncHinge();
        if (b.hinged && level.random.nextInt(CREAK_EVERY) == 0)       // тріщать волокна в зарубці — не рівно, як годинник, а як попало
            level.playSound(null, BlockPos.containing(b.pivot.x, b.pivot.y, b.pivot.z), com.gigongibus.hungrycows.ModSounds.CREAK.get(), SoundSource.BLOCKS, 0.8F, 0.6F + level.random.nextFloat() * 0.3F);
        if (kind == TREE && !rushed && b.leafMass > 0 && b.w.length() > RUSH_FROM && b.rot.get(1, 1) < RUSH_TILT) {     // крона розтинає повітря
            rushed = true;
            Vector3d c = b.comWorld(new Vector3d());
            level.playSound(null, BlockPos.containing(c.x, c.y, c.z), com.gigongibus.hungrycows.ModSounds.RUSH.get(), SoundSource.BLOCKS, b.mass > com.gigongibus.hungrycows.fell.Felling.GIANT_MASS ? 3F : 1.8F,
                    b.mass > com.gigongibus.hungrycows.fell.Felling.GIANT_MASS ? 0.75F : 1F);
        }
        if (kind == TREE && tickCount % 8 == 0 && b.w.length() > 0.25 && b.leafMass > 0) {   // крона шумить у польоті
            Vector3d c = b.comWorld(new Vector3d());
            level.playSound(null, BlockPos.containing(c.x, c.y, c.z), SoundEvents.GRASS_BREAK, SoundSource.BLOCKS,
                    0.5F + (float) Math.min(1, b.w.length()), 0.6F);
        }
    }

    /** Листя, крізь яке тіло вже пройшло (`PhysicsWorld.crushPlants`) */
    final it.unimi.dsi.fastutil.longs.LongOpenHashSet brushed = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();

    /** Скільки разів фізика видала NaN (має бути 0 — перевіряють тести) */
    public static int lostPlace;
    private final Vector3d goodPos = new Vector3d();
    private final org.joml.Quaterniond goodRot = new org.joml.Quaterniond();
    private boolean hasGood;

    /** Пам'ятає останнє справжнє місце; якщо фізика видала NaN — повертає тіло туди й зупиняє (дерево не має зникати ніколи) */
    private boolean keepFinite() {
        RigidBody b = body;
        double sum = b.pos.lengthSquared() + b.v.lengthSquared() + b.w.lengthSquared() + b.q.x * b.q.x + b.q.y * b.q.y + b.q.z * b.q.z + b.q.w * b.q.w;
        if (Double.isFinite(sum)) { goodPos.set(b.pos); goodRot.set(b.q); hasGood = true; return true; }
        if (hasGood) { b.pos.set(goodPos); b.q.set(goodRot); } else { b.pos.set(getX(), getY(), getZ()); b.q.identity(); }
        b.v.zero();
        b.w.zero();
        b.updateWorld();
        return false;
    }

    private Vector3d jamAt;
    private int jamTicks, insideTicks;

    /**
     * Застряг (Fij, 23.12: «з двох сторін шматки, розрубати середній — половинки пропадають»): між сусідами тремтів без кінця або
     * заходив усередину сусідньої колоди, де його не видно. Тупцює на місці чи опинився в блоці — одразу лягає купою.
     */
    private boolean jammed(ServerLevel level) {
        Vector3d c = body.comWorld(new Vector3d());
        if (jamAt == null || jamAt.distance(c) > JAM_MOVE) { jamAt = c; jamTicks = 0; } else jamTicks++;
        AABB core = new AABB(c.x - JAM_CORE, c.y - JAM_CORE, c.z - JAM_CORE, c.x + JAM_CORE, c.y + JAM_CORE, c.z + JAM_CORE);
        insideTicks = level.getBlockCollisions(null, core).iterator().hasNext() ? insideTicks + 1 : 0;
        if (insideTicks >= INSIDE_TICKS) return true;
        if (body.asleep) { jamTicks = 0; return false; }              // заснув — ляже купою як завжди
        return jamTicks >= JAM_TICKS || tickCount - freeSince > SLOW_AFTER && body.v.length() < SLOW_V;
    }

    /** На скільки (градуси) довелось би довернути тіло, щоб стало рівно по сітці блоків */
    public double turnToGrid() {
        var t = WoodPiece.turnsNear(body.q).get(0);
        double dot = Math.abs(t.x * body.q.x + t.y * body.q.y + t.z * body.q.z + t.w * body.q.w);
        return Math.toDegrees(2 * Math.acos(Math.min(1, dot)));
    }

    /**
     * Розрублене, ціла колода чи голий стовбур (без крони), що лежить косо, лишається лежати як є — фізичним (Fij, 24.12:
     * «чому розрублене дерево розвертається саме, хоча не повинно?»). Блоками стає лише те, що лежить майже рівно.
     */
    /** Чи лежить поруч (ближче клітинки) інша колода — блоком чи тілом */
    private boolean besideTrunk() {
        if (kind == PIECE) return false;                              // шматок стає купою там, де ліг, піксель у піксель
        if (tickCount % 20 != 0 && beside) return true;
        beside = false;
        java.util.List<WoodBodyEntity> others = level().getEntitiesOfClass(WoodBodyEntity.class, new net.minecraft.world.phys.AABB(blockPosition()).inflate(body.radius + 24),
                e -> e != this && !e.isRemoved() && e.kind == TREE);
        for (Part p : body.parts) {
            if (p.gone || p.leaf) continue;
            Vector3d c = body.toWorld(p.c.x, p.c.y, p.c.z, new Vector3d());
            BlockPos at = BlockPos.containing(c.x, c.y, c.z);
            for (BlockPos n : BlockPos.betweenClosed(at.offset(-1, -1, -1), at.offset(1, 1, 1)))
                if (Chopping.woodOf(level().getBlockState(n)) != null && n.getCenter().distanceTo(new Vec3(c.x, c.y, c.z)) < BESIDE) return beside = true;
            for (WoodBodyEntity e : others) for (Part o : e.body.parts)
                if (!o.gone && !o.leaf && e.body.toWorld(o.c.x, o.c.y, o.c.z, new Vector3d()).distance(c) < BESIDE) return beside = true;
        }
        return false;
    }

    private boolean staysAsLies() {
        return laid || restsForever() || parted && body.leafMass <= 0 && besideTrunk() || (kind == PIECE || body.leafMass <= 0) && turnToGrid() > SETTLE_TURN_DEG && !leaningChip();
    }

    /** Дерево з кроною або стовбур, який уже зсували руками, — блоками по сітці не стає ніколи, лежить, як упало (Fij, 27.12) */
    private boolean restsForever() {
        // колода трохи довша за блок (до 20 пікс.) — теж одне ціле: блоками розпалась би на колоду й окремий кінець (Fij, 28.12)
        return kind == TREE && (body.leafMass > 0 || moved || burning() || com.gigongibus.hungrycows.carry.Armful.joined(body)) || kind == PIECE && body.alive() > 1;
    }

    private boolean canSettle() {
        return body.asleep && !body.inWater && !body.hinged && holder == null && dragger == null && !tied()
                && (kind == TREE || laid || body.mass >= PhysicsWorld.PUSHABLE_MASS)
                && (laid || restsForever() || (kind == PIECE || body.leafMass <= 0) && turnToGrid() > SETTLE_TURN_DEG && !leaningChip());
    }

    /**
     * Скільки підсохло чи намокло, відколи дивились востаннє (Fij, 28.12), — і нова вага. Лежить на місці — усе однаково: просто неба, під
     * дахом чи у воді; плаваюче — кожна частина за тим, чи вона у воді.
     */
    public void air() {
        if (level().isClientSide || body.alive() == 0) return;
        Vector3d c = body.comWorld(new Vector3d());
        var where = com.gigongibus.hungrycows.weight.Moist.at(level(), BlockPos.containing(c.x, body.aabb()[4], c.z));
        double was = 0, now = 0;
        for (Part p : body.parts) {
            if (p.gone || p.leaf) continue;
            was += p.mass;
            p.moist(com.gigongibus.hungrycows.weight.Moist.now(p.moist(), p.wet > 0.1 ? com.gigongibus.hungrycows.weight.Moist.Place.WATER : where));
            now += p.mass;
        }
        if (Math.abs(now - was) > was * REWEIGH) body.weigh();
    }

    public static final double REWEIGH = 1e-4;         // вага змінилась хоч на таку частку — перерахувати
    public static final int AIR_EVERY = 100;           // поки не застигло — сохне й мокне раз на стільки тіків

    /** Знову рахується */
    void thaw() {
        if (!frozen) return;
        frozen = false;
        air();
        body.still = body.asleepTicks = 0;
        free();
        PhysicsWorld.of((ServerLevel) level()).recheck(this);
    }

    /** Переставити тіло руками (удар, `Trunk`): трохи відлежується й знову застигає */
    void moveTo(Vector3d pos, org.joml.Quaterniond q) {
        body.pos.set(pos);
        body.q.set(q);
        body.updateWorld();
        body.v.zero();
        body.w.zero();
        body.asleep = false;
        body.landed = true;
        body.still = body.asleepTicks = 0;
        moved = true;
        thaw();
        free();
        setPos(pos.x, pos.y, pos.z);
        syncQ();
    }

    boolean easing() {
        return easePos != null;
    }

    /** Плавно зсунути туди (удар) */
    void ease(Vector3d pos, org.joml.Quaterniond q) {
        if (!easing()) { thaw(); easeV.zero(); easeW.zero(); }
        easePos = pos;
        easeQ = q;
        body.v.zero();
        body.w.zero();
        body.asleep = body.landed = moved = true;
    }

    /** Руки більше не тримають — рахує фізика */
    void fall() {
        easePos = null;
        thaw();
        body.asleep = false;
        body.still = body.asleepTicks = 0;
        moved = true;
        free();
    }

    /** Крок зсуву; false — щось завадило (налетіло інше тіло), далі рахує фізика */
    private boolean easeStep() {
        if (!body.asleep || dragger != null || body.hinged) { easePos = null; return false; }
        if (!PhysicsWorld.of((ServerLevel) level()).balanced(body)) {       // зсунули за край — далі падає, як усяке дерево (Fij, 27.12)
            fall();
            return false;
        }
        // як пружина без перегойдування: рушає й спиняється плавно, новий удар лише відсуває ціль
        double k = Trunk.EASE;
        Vector3d left = new Vector3d(easePos).sub(body.pos), turn = turnTo(body.q, easeQ);
        easeV.mul(1 - 2 * k).fma(k * k, left);
        easeW.mul(1 - 2 * k).fma(k * k, turn);
        if (left.length() + turn.length() + easeV.length() + easeW.length() < 1e-3) {
            Vector3d to = easePos;
            easePos = null;
            moveTo(to, easeQ);
            // лежить твердо (`balanced` вище) — спинилось і все; фізика, прокинувшись, ще совала його туди-сюди на третину пікселя (Fij, 28.12: «скаче»)
            body.asleep = true;
            return true;
        }
        body.pos.add(easeV);
        turnBy(body.q, easeW, 1);
        body.updateWorld();
        setPos(body.pos.x, body.pos.y, body.pos.z);
        syncQ();
        return true;
    }

    /** Вісь стовбура у світі (уздовж волокон першої колоди) */
    private Vector3d trunkAxis() {
        for (Part p : body.parts) {
            WoodPiece w = BodyChop.pieceOf(p);
            if (w != null) return body.q.transform(new Vector3d(w.grain == Direction.Axis.X ? 1 : 0, w.grain == Direction.Axis.Y ? 1 : 0, w.grain == Direction.Axis.Z ? 1 : 0));
        }
        return new Vector3d(1, 0, 0);
    }

    /** У який бік перекочується від поштовху вздовж u */
    double rockSide(Vector3d u) {
        return new Vector3d(0, 1, 0).cross(u).dot(trunkAxis());
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id != ROCK && id != ROCK_BACK) { super.handleEntityEvent(id); return; }
        glideFromHit();
        if (body.parts.stream().noneMatch(p -> p.leaf && !p.gone)) return;      // голий стовбур (і одна колода) лежить на грані — не хитається
        float[] now = rockNow();
        rockA = now[0];
        rockV = now[1] + (id == ROCK ? 1 : -1) * ROCK_DEG * ROCK_FADE * (float) Math.E;
        rockV = Math.max(-ROCK_DEG * ROCK_FADE * 4, Math.min(ROCK_DEG * ROCK_FADE * 4, rockV));
        rockNanos = System.nanoTime();
        rocking = true;
    }

    /** Кут (градуси) і його швидкість зараз: хитнувся й один раз вернувся, без тремтіння */
    private float[] rockNow() {
        if (!rocking) return new float[2];
        float t = (System.nanoTime() - rockNanos) / 1e9F, b = rockV + ROCK_FADE * rockA, k = (float) Math.exp(-ROCK_FADE * t);
        return new float[]{ (rockA + b * t) * k, (b - ROCK_FADE * (rockA + b * t)) * k };
    }

    /** Гравцю: на скільки зараз перекотився стовбур (null — лежить) — лише вигляд */
    public Quaternionf rock() {
        if (!rocking) return null;
        float a = rockNow()[0];
        if (System.nanoTime() - rockNanos > 1_500_000_000L) { rocking = false; return null; }
        Vector3d ax = trunkAxis();
        return new Quaternionf().rotationAxis((float) Math.toRadians(a), (float) ax.x, (float) ax.y, (float) ax.z);
    }

    /** Сервер: гравець узявся тягти (null — відпустив) */
    void setDragger(net.minecraft.server.level.ServerPlayer p, Vector3d local) {
        if (p == null && dragger != null) Trunk.slow(dragger, 0);
        if (p == null) { helpers.keySet().forEach(o -> Trunk.slow(o, 0)); helpers.clear(); }
        dragger = p;
        dragGround = null;
        dragSpeed = 0;
        easePos = null;
        if (p != null) {
            dragLocal.set(local);
            if (kind == TREE && !turned) moved = true;             // окрему колоду переволочив — вона лишається звичайною
        }
        syncDrag();
        thaw();
        body.asleep = false;
        body.landed = true;
        body.still = body.asleepTicks = 0;
        free();
    }

    /** Помічники (Fij, 28.12: «двоє гравців»): хто й за яке місце взявся */
    final java.util.Map<net.minecraft.server.level.ServerPlayer, Vector3d> helpers = new java.util.LinkedHashMap<>();

    void syncDrag() {
        CompoundTag t = new CompoundTag();
        if (dragger != null) {
            grip(t, dragger, dragLocal);
            ListTag l = new ListTag();
            helpers.forEach((p, at) -> { CompoundTag x = new CompoundTag(); grip(x, p, at); l.add(x); });
            if (!l.isEmpty()) t.put("Help", l);
        }
        entityData.set(DATA_DRAG, t);
    }

    private static void grip(CompoundTag t, Player p, Vector3d at) {
        t.putInt("P", p.getId());
        t.putDouble("X", at.x);
        t.putDouble("Y", at.y);
        t.putDouble("Z", at.z);
    }

    /** Чи цей гравець тягне (сам чи допомагає) і за яке місце взявся; і в гравця */
    public boolean gripOf(int player, Vector3d local) {
        CompoundTag t = entityData.get(DATA_DRAG);
        if (!t.contains("P")) return false;
        ListTag l = t.getList("Help", Tag.TAG_COMPOUND);
        for (int i = -1; i < l.size(); i++) {
            CompoundTag x = i < 0 ? t : l.getCompound(i);
            if (x.getInt("P") != player) continue;
            if (local != null) local.set(x.getDouble("X"), x.getDouble("Y"), x.getDouble("Z"));
            return true;
        }
        return false;
    }

    /** Id гравця, що тягне (−1 — ніхто), і місце, за яке взявся (система тіла); і в гравця */
    public int draggerId(Vector3d local) {
        CompoundTag t = entityData.get(DATA_DRAG);
        if (!t.contains("P")) return -1;
        if (local != null) local.set(t.getDouble("X"), t.getDouble("Y"), t.getDouble("Z"));
        return t.getInt("P");
    }

    /** Дрібна тріска, що сперлась сторчма на інші (Fij, 25.12): не лишається стирчати — лягає в купу; пласкі лежать, як упали */
    private boolean leaningChip() {
        if (kind != PIECE || body.parts.size() != 1 || body.parts.get(0).piece == null) return false;
        var w = body.parts.get(0).piece;
        if (w.volume() > CHIP_VOLUME) return false;
        int thin = Math.min(w.sx, Math.min(w.sy, w.sz));
        Vector3d n = body.q.transform(new Vector3d(w.sx == thin ? 1 : 0, w.sx != thin && w.sy == thin ? 1 : 0, w.sx != thin && w.sy != thin ? 1 : 0));
        return Math.abs(n.y) < CHIP_FLAT;
    }

    // ---------- гравець повертає руками (Fij, 24.12) — `Turning` ----------

    /** Сервер: хто повертає; null — ніхто */
    net.minecraft.server.level.ServerPlayer holder;
    byte holdKeys;
    double holdFloor;                                  // на чому лежало: низ тіла, коли взяли
    private static final EntityDataAccessor<Integer> DATA_HOLDER = SynchedEntityData.defineId(WoodBodyEntity.class, EntityDataSerializers.INT);
    /** Ціла колода, яку гравець узяв повернути (Fij, 24.12): рівно лягла — стає блоком швидко, як шматок */
    public boolean turned;
    /** ...і вона не з поваленого дерева: стане такою самою звичайною колодою, без позначки `FallenLogs` */
    public boolean plain;
    /** Шматок, який гравець поклав з руки (Fij, 24.12): лежить, як поклали, — по сітці не вирівнюється */
    public boolean laid;
    private int freeSince;                             // тік, коли востаннє штовхнули чи відпустили

    void setHolder(net.minecraft.server.level.ServerPlayer p) {
        thaw();
        if (kind == TREE && !turned && body.parts.stream().filter(x -> !x.gone && !x.leaf).count() > 1) moved = true;   // стовбур лежить, як його повернули
        holder = p;
        holdKeys = 0;
        entityData.set(DATA_HOLDER, p == null ? -1 : p.getId());
        body.v.zero();
        body.w.zero();
        body.still = body.asleepTicks = 0;
        body.asleep = p != null;
        body.landed = true;
        free();
    }

    private void free() {
        freeSince = tickCount;
        jamAt = null;
        jamTicks = insideTicks = 0;
    }

    /** На мотузці чи нитці */
    public boolean tied() {
        return ropeHorse != null || tethered || !ties.isEmpty();
    }

    /** Id гравця, що повертає (−1 — ніхто); і в гравця */
    public int holderId() {
        return entityData.get(DATA_HOLDER);
    }

    /** Удар об землю (з `PhysicsWorld`): гупає, пил; важке — гуркіт на всю округу, корови чують, земля здригається */
    void impact(Vector3d at, double speed, double energy, BlockPos ground) {
        ServerLevel level = (ServerLevel) level();
        long now = level.getGameTime();
        if (now - lastThud < THUD_GAP) return;
        lastThud = now;
        BlockPos pos = BlockPos.containing(at.x, at.y, at.z);
        if (ground != null) {
            BlockState g = level.getBlockState(ground);
            if (!g.isAir()) level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, g), at.x, at.y, at.z,
                    (int) Math.min(30, 3 + energy / 4), 0.3, 0.05, 0.3, 0.1);
        }
        if (ground != null && energy > Dents.ENERGY && denting == 0) denting = Dents.TICKS;
        float vol = (float) Math.min(3, 0.3 + energy / 25);           // Fij «гупає» (було / 40)
        boolean first = body.mass >= SHAKES && energy > 20 && !shook;
        if (first) {                                                  // гупнуло: справжній гуркіт упалого дерева (Fij, 1.01, з відео)
            boolean giant = body.mass > com.gigongibus.hungrycows.fell.Felling.GIANT_MASS;
            level.playSound(null, pos, (giant ? com.gigongibus.hungrycows.ModSounds.CRASH_BIG : com.gigongibus.hungrycows.ModSounds.CRASH).get(), SoundSource.BLOCKS,
                    giant ? 5F : body.mass > 4 ? 3F : 1.6F, 0.92F + level.random.nextFloat() * 0.14F);
            level.playSound(null, pos, SoundEvents.GENERIC_BIG_FALL, SoundSource.BLOCKS, vol, 0.5F);
        } else if (body.mass >= 3) {
            level.playSound(null, pos, com.gigongibus.hungrycows.ModSounds.CRACK.get(), SoundSource.BLOCKS, vol, 0.6F);
            level.playSound(null, pos, SoundEvents.GENERIC_BIG_FALL, SoundSource.BLOCKS, vol, 0.5F);
        }
        if (first) { }
        else if (body.mass >= 3) level.playSound(null, pos, SoundEvents.WOOD_BREAK, SoundSource.BLOCKS, Math.min(1.5F, vol + 0.3F), 0.5F);
        else if (body.mass >= DULL) level.playSound(null, pos, SoundEvents.GENERIC_BIG_FALL, SoundSource.BLOCKS, vol, 0.6F);   // і одна колода — тонна: глухо
        if (body.mass < 3) level.playSound(null, pos, com.gigongibus.hungrycows.ModSounds.KNOCK.get(), SoundSource.BLOCKS, Math.min(1.5F, vol + 0.3F), 0.9F + level.random.nextFloat() * 0.25F);
        if (!thudded && energy > 15) {
            CowHearing.onSound(level, "hungrycows:tree_fall", new Vec3(at.x, at.y, at.z), this, vol);
            thudded = true;
        }
        // земля здригається один раз — від першого великого удару (Fij: «екран бігає вгору-вниз» — раніше від кожного підскоку)
        if (body.mass >= SHAKES && energy > 20 && !shook && (shook = true))
            entityData.set(DATA_THUD, ++thudSeq * 1000 + (int) Math.min(100, body.mass / HEAVY * 100 * Math.min(1, speed / 8)));
    }

    /** Упало у воду: сплеск (гучніше від важчого) і бризки вздовж частин, що у воді */
    private void splash(ServerLevel level) {
        float vol = (float) Math.min(2, 0.4 + body.mass / 10);
        if (body.mass >= BIG_SPLASH_MASS && body.v.length() > BIG_SPLASH_SPEED)
            level.playSound(null, blockPosition(), com.gigongibus.hungrycows.ModSounds.SPLASH.get(), SoundSource.BLOCKS, 3F, body.mass > com.gigongibus.hungrycows.fell.Felling.GIANT_MASS ? 0.85F : 1.05F);
        level.playSound(null, blockPosition(), SoundEvents.GENERIC_SPLASH, SoundSource.BLOCKS, vol, body.mass > 3 ? 0.6F : 1.1F);
        Vector3d c = new Vector3d();
        int n = 0;
        for (Part p : body.parts) {
            if (p.gone || p.wet <= 0 || n++ > 24) continue;
            body.toWorld(p.c.x, p.c.y, p.c.z, c);
            level.sendParticles(ParticleTypes.SPLASH, c.x, c.y + 0.5, c.z, 12, 0.4, 0.1, 0.4, 0.2);
            level.sendParticles(ParticleTypes.BUBBLE, c.x, c.y, c.z, 4, 0.3, 0.2, 0.3, 0.05);
        }
    }

    // ---------- стати блоками ----------

    /** Лягло: колоди — блоками на землю (лежачи, за тим, як лягли), листя — де вільно, шматки — купою */
    public void toBlocks() {
        if (isRemoved() || level().isClientSide || left()) return;
        layDown();
        discard();
    }

    private void layDown() {
        ServerLevel level = (ServerLevel) level();
        air();
        RigidBody b = body;
        b.updateWorld();
        FallenLogs fallen = FallenLogs.get(level);
        java.util.List<BlockPos> laid = new java.util.ArrayList<>();
        java.util.Map<Part, BlockPos> placedAt = new java.util.HashMap<>();
        Lattice whole = kind == TREE ? Lattice.of(level, b, c -> chips(level, c)) : null;
        for (int i = 0; i < b.parts.size(); i++) {                       // чверть товстого стовбура лягає шматком: блок гри не пам'ятає, де серцевина
            Part p = b.parts.get(i);
            if (p.heart == 0 || p.gone) continue;
            Part q = Part.piece(BodyChop.pieceOf(p), BodyChop.cellOf(p));
            q.snow = p.snow;
            b.parts.set(i, q);
        }
        for (int pass = 0; pass < 3; pass++)
            for (int i = 0; i < b.parts.size(); i++) {
                Part p = b.parts.get(i);
                if (p.gone) continue;
                BlockPos own = whole == null ? null : whole.cells[i];
                boolean logPass = pass == 0 && p.kind == Part.BLOCK && !p.leaf, piecePass = pass == 1 && p.kind == Part.PIECE,
                        leafPass = pass == 2 && p.leaf;
                if (!logPass && !piecePass && !leafPass) continue;
                Vector3d c = b.toWorld(p.c.x, p.c.y, p.c.z, new Vector3d());
                if (piecePass) {
                    p.piece.snow = p.snow != 0;                            // сніг лишається й на купі
                    if (own != null && placeOwn(level, own, whole.piece(p.piece))) fallen.mark(own);
                    else if (!placeAtLog(level, p, placedAt, fallen)) placePiece(level, p, c);
                    continue;
                }
                BlockState st = settled(p, whole);
                if (leafPass && st.hasProperty(LeavesBlock.PERSISTENT)) st = st.setValue(LeavesBlock.PERSISTENT, false);
                BlockPos cell = own != null ? own : BlockPos.containing(c.x, c.y, c.z);
                boolean placed = false;
                for (int k = 0; k < (logPass ? 3 : 1) && !placed; k++, cell = cell.above()) {
                    BlockState there = level.getBlockState(cell);
                    if (!there.canBeReplaced() && !(logPass && chips(level, cell)) || leafPass && (!there.isAir() || !st.canSurvive(level, cell))) continue;
                    if (!there.isAir()) level.destroyBlock(cell, true);
                    level.setBlock(cell, st, Block.UPDATE_ALL);
                    if (leafPass) {
                        level.scheduleTick(cell, st.getBlock(), 1);     // листя саме перерахує відстань до колод
                        laid.add(cell);
                    }
                    if (logPass) com.gigongibus.hungrycows.weight.WetLogs.put(level, cell, p.moist);
                    if (logPass && !plain) fallen.mark(cell);
                    if (logPass) placedAt.put(p, cell);
                    placed = true;
                }
                if (!placed && logPass) Block.popResource(level, BlockPos.containing(c.x, c.y, c.z), new ItemStack(st.getBlock()));
            }
        placedAt.forEach((p, cell) -> { if (p.snow != 0) SnowOnWood.lay(level, cell); });
        // вода — у ті самі ямки, тепер уже купи
        for (var pond : com.gigongibus.hungrycows.chop.Ponds.out(b)) {
            Vector3d at = b.toWorld(pond.at.x, pond.at.y, pond.at.z, new Vector3d());
            if (whole != null) for (int i = 0; i < b.parts.size(); i++) {
                Part p = b.parts.get(i);
                if (!p.gone && whole.cells[i] != null && p.contains(pond.at.x, pond.at.y, pond.at.z, 1e-4))
                    at = whole.turn.transform(new Vector3d(pond.at).sub(BodyChop.cellOf(p)).sub(0.5, 0.5, 0.5)).add(whole.cells[i].getX() + 0.5, whole.cells[i].getY() + 0.5, whole.cells[i].getZ() + 0.5);
            }
            com.gigongibus.hungrycows.chop.Vessel.refill(level, new Vec3(at.x, at.y, at.z), pond.kind, pond.litres);
        }
        syncPonds();
        // Fij (25.12): листок, який ліг далеко від будь-якої колоди, не висить у повітрі — одразу осипається
        for (BlockPos p : com.gigongibus.hungrycows.fell.TreeShape.hanging(level, laid, java.util.Set.of()))
            level.destroyBlock(p, level.random.nextFloat() < PhysicsWorld.LEAF_DROP);
    }

    /** Купка самих трісок з-під сокири (Fij, 25.12): колода лягає на її місце, тріски випадають — інакше колода висіла б на блок вище */
    private static boolean chips(ServerLevel level, BlockPos cell) {
        return level.getBlockEntity(cell) instanceof com.gigongibus.hungrycows.chop.WoodPileBlockEntity be
                && be.pieces().stream().allMatch(w -> w.volume() <= CHIP_VOLUME);
    }

    /** Блок частини так, як ляже: колода — віссю за поворотом тіла */
    private BlockState settled(Part p, Lattice whole) {
        BlockState st = p.state;
        if (p.leaf || !st.hasProperty(RotatedPillarBlock.AXIS)) return st;
        Direction.Axis a = st.getValue(RotatedPillarBlock.AXIS);
        return st.setValue(RotatedPillarBlock.AXIS, whole != null ? whole.axis(a) : worldAxis(a));
    }

    /** Шматок дерева (обрубок зі зрубом) — рівно на своє місце біля стовбура */
    /** Дереву не вдалось лягти цілим — обрубок однаково впритул до торця своєї колоди, а не де прийдеться (Fij, 25.12, фото зі щілиною) */
    private boolean placeAtLog(ServerLevel level, Part p, java.util.Map<Part, BlockPos> placedAt, FallenLogs fallen) {
        int g = p.piece.grain.ordinal();
        for (java.util.Map.Entry<Part, BlockPos> en : placedAt.entrySet()) {
            Part o = en.getKey();
            if (Math.abs(Math.abs(o.c(g) - p.c(g)) - o.h(g) - p.h(g)) > 0.02 || new Vector3d(o.c).sub(p.c).setComponent(g, 0).length() > 0.3) continue;
            BlockState log = level.getBlockState(en.getValue());
            if (!log.hasProperty(RotatedPillarBlock.AXIS)) continue;
            Direction.Axis axis = log.getValue(RotatedPillarBlock.AXIS);
            Vector3d out = body.rot.transform(new Vector3d(p.c).sub(o.c));    // від колоди до обрубка, у світі
            double d = out.get(axis.ordinal());
            BlockPos at = en.getValue().relative(axis, d < 0 ? -1 : 1);
            for (org.joml.Quaterniond t : WoodPiece.turnsNear(body.q)) {
                if (Math.abs(t.transform(new Vector3d(p.c).sub(o.c)).normalize().get(axis.ordinal()) - Math.signum(d)) > 0.05) continue;
                WoodPiece w = p.piece.rotated(new org.joml.Matrix3d().rotation(t));
                w.x = (WoodPiece.FULL - w.sx) / 2;
                w.y = 0;
                w.z = (WoodPiece.FULL - w.sz) / 2;
                int flush = d < 0 ? WoodPiece.FULL - w.size(axis) : 0;
                if (axis == Direction.Axis.X) w.x = flush; else if (axis == Direction.Axis.Y) w.y = flush; else w.z = flush;
                if (!placeOwn(level, at, w)) return false;
                fallen.mark(at);
                return true;
            }
        }
        return false;
    }

    private static boolean placeOwn(ServerLevel level, BlockPos at, WoodPiece w) {
        if (!(level.getBlockEntity(at) instanceof WoodPileBlockEntity)) {
            BlockState there = level.getBlockState(at);
            if (!there.canBeReplaced() || !there.getFluidState().isEmpty()) return false;
            if (!there.isAir()) level.destroyBlock(at, true);
            level.setBlock(at, Chopping.WOOD_PILE.get().defaultBlockState(), 3);
        }
        return level.getBlockEntity(at) instanceof WoodPileBlockEntity pile && pile.addExactly(w);
    }

    /** Куди ляже кожна частина — той самий вибір місць, що в `toBlocks`, але нічого не ставить */
    private CompoundTag glidePlan(ServerLevel level) {
        body.updateWorld();
        java.util.Set<BlockPos> taken = new java.util.HashSet<>();
        long[] cells = new long[body.parts.size()];
        byte[] axes = new byte[cells.length];
        java.util.Arrays.fill(axes, (byte) 3);
        Lattice whole = kind == TREE ? Lattice.of(level, body, c -> chips(level, c)) : null;
        for (int pass = 0; pass < 2; pass++)
            for (int i = 0; i < cells.length; i++) {
                Part p = body.parts.get(i);
                if (p.gone || p.leaf != (pass == 1)) continue;
                BlockPos own = whole == null ? null : whole.cells[i];
                if (p.kind != Part.BLOCK) {                               // обрубок їде разом зі стовбуром
                    if (own != null) { cells[i] = own.asLong(); axes[i] = 1; }
                    continue;
                }
                Vector3d c = body.toWorld(p.c.x, p.c.y, p.c.z, new Vector3d());
                BlockPos cell = own != null ? own : BlockPos.containing(c.x, c.y, c.z);
                BlockState st = settled(p, whole);
                for (int k = 0; k < (p.leaf ? 1 : 3); k++, cell = cell.above()) {
                    BlockState there = level.getBlockState(cell);
                    if (taken.contains(cell) || !there.canBeReplaced() && (p.leaf || !chips(level, cell)) || p.leaf && !there.isAir()) continue;
                    taken.add(cell);
                    cells[i] = cell.asLong();
                    axes[i] = (byte) (st.hasProperty(RotatedPillarBlock.AXIS) ? st.getValue(RotatedPillarBlock.AXIS).ordinal() : 1);
                    break;
                }
            }
        CompoundTag t = new CompoundTag();
        t.putLongArray("C", cells);
        t.putByteArray("A", axes);
        if (whole != null) for (int i = 0; i < 4; i++) t.putFloat("Q" + i, (float) (i == 0 ? whole.turn.x : i == 1 ? whole.turn.y : i == 2 ? whole.turn.z : whole.turn.w));
        return t;
    }

    /** Гравцю: план (порожній — просто тіло) */
    public CompoundTag glidePlanClient() {
        return entityData.get(DATA_GLIDE);
    }

    /** Вісь колоди у світі після повороту тіла */
    private Direction.Axis worldAxis(Direction.Axis local) {
        Vector3d a = new Vector3d(local == Direction.Axis.X ? 1 : 0, local == Direction.Axis.Y ? 1 : 0, local == Direction.Axis.Z ? 1 : 0);
        body.rot.transform(a);
        double x = Math.abs(a.x), y = Math.abs(a.y), z = Math.abs(a.z);
        return y >= x && y >= z ? Direction.Axis.Y : x >= z ? Direction.Axis.X : Direction.Axis.Z;
    }

    /** Шматок лягає в купу на тому місці, де лежить (або докладається до купи під ним) */
    private void placePiece(ServerLevel level, Part p, Vector3d c) {
        WoodPiece w = p.piece.copy();
        Direction.Axis g = worldAxis(w.grain);
        // окремий шматок — так, як лежить (Fij, 24.12: сам не розвертається); ніде не влазить — пласко, найдовшим боком туди, куди ліг
        Direction.Axis longest = w.sx >= w.sy && w.sx >= w.sz ? Direction.Axis.X : w.sy >= w.sz ? Direction.Axis.Y : Direction.Axis.Z;
        Direction.Axis along = worldAxis(longest) == Direction.Axis.Y ? Direction.Axis.X : worldAxis(longest);
        double halfY = Math.abs(body.rot.m01()) * p.hx + Math.abs(body.rot.m11()) * p.hy + Math.abs(body.rot.m21()) * p.hz;
        BlockPos cell = BlockPos.containing(c.x, c.y - halfY + 0.05, c.z);
        // спершу там, де лежить, потім вище, потім поруч (на пні, на колоді — місце зайняте)
        BlockPos base = cell;
        BlockPos[] tries = { base, base.above(), base.above(2), base.north(), base.south(), base.east(), base.west(),
                base.north().above(), base.south().above(), base.east().above(), base.west().above() };
        if (kind == PIECE) {                                          // шматок — поруч на землю, найближче; вище — лише коли поруч зайнято
            BlockPos[] sides = { base.north(), base.south(), base.east(), base.west() };
            java.util.Arrays.sort(sides, java.util.Comparator.comparingDouble(q -> q.getCenter().distanceToSqr(c.x, q.getY() + 0.5, c.z)));
            tries = new BlockPos[]{ base, sides[0], sides[1], sides[2], sides[3], base.above(), sides[0].above(), sides[1].above(),
                    sides[2].above(), sides[3].above(), base.above(2) };
        }
        // нову купу — спершу лише туди, де під нею рівне й тверде (інакше висить над низькою купою й осипається)
        // тонка пластинка, що сперлась на щось і не впала, сторчма не лишається — лягає (хіба що так поставив гравець)
        int thin = Math.min(w.sx, Math.min(w.sy, w.sz));
        boolean propped = !turned && (thin <= Chopping.SLAB_FALLS && halfY * 32 > 4 * Chopping.SLAB_FALLS || !laid && leaningChip());
        for (int step = kind == PIECE && !propped ? 0 : 2; step < 4; step++)
            for (BlockPos at : tries) {
                int pass = step % 2;
                boolean asLies = step < 2;
                if (level.getBlockEntity(at) instanceof WoodPileBlockEntity pile) {
                    if (pass == 0 && (asLies ? pile.addAsLies(w, body.q, c) : kind == PIECE ? pile.addBody(w, body.q, c, true, along) : pile.addBody(w, body.q, c, false, g))) {
                        level.playSound(null, at, com.gigongibus.hungrycows.ModSounds.KNOCK.get(), SoundSource.BLOCKS, 0.4F, 0.8F);
                        return;
                    }
                    continue;
                }
                BlockState there = level.getBlockState(at);
                if (!there.canBeReplaced() || !there.getFluidState().isEmpty()) continue;
                if (kind == PIECE && pass == 0 && !level.getBlockState(at.below()).isFaceSturdy(level, at.below(), Direction.UP)) continue;
                if (!there.isAir()) level.destroyBlock(at, true);
                level.setBlock(at, Chopping.WOOD_PILE.get().defaultBlockState(), 3);
                if (level.getBlockEntity(at) instanceof WoodPileBlockEntity pile && (asLies ? pile.addAsLies(w, body.q, c) : kind == PIECE ? pile.addBody(w, body.q, c, true, along) : pile.addBody(w, body.q, c, false, g))) return;
                level.removeBlock(at, false);
            }
        // ніде не вмістився — предметом, і не всередині блока
        BlockPos drop = BlockPos.containing(c.x, c.y, c.z);
        for (int i = 0; i < 8 && !level.getBlockState(drop).getCollisionShape(level, drop).isEmpty(); i++) drop = drop.above();
        Block.popResource(level, drop, WoodPieceItem.of(w));
    }

    // ---------- гравець ----------

    @Override
    public boolean isPickable() {
        return isPiece();
    }

    @Override
    public boolean isAttackable() {
        return isPiece();
    }

    /** ПКМ по шматку — забрати */
    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (!isPiece() || holderId() >= 0) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (Burning.tooHot(player, this)) return InteractionResult.CONSUME;
        // у руці шматок — покласти поруч чи зверху (Fij, 24.12), а не забрати цей
        if (player.getItemInHand(hand).getItem() instanceof WoodPieceItem)
            return WoodPlacing.place(player, player.getItemInHand(hand), WoodPlacing.blockUnderLook(player)) ? InteractionResult.CONSUME : InteractionResult.FAIL;
        // товстий кругляк чи половина — одне дерево: чвертями в інвентар не розбирається (Fij, 2.01)
        for (int i = 0; i < body.parts.size(); i++) if (!body.parts.get(i).gone && Giant.members(body, i).size() > 1) {
            com.gigongibus.hungrycows.carry.Carrying.creak((ServerLevel) level(), blockPosition());
            return InteractionResult.CONSUME;
        }
        // більше половини блока в інвентар не влазить (Fij, 24.12) — у руки: присів + R
        var liquid = com.gigongibus.hungrycows.chop.Ponds.all(body);
        float more = liquid == null ? 0 : liquid.litres() / 1000;
        if (!player.getAbilities().instabuild) for (Part p : body.parts) if (!p.gone && p.kind == Part.PIECE && com.gigongibus.hungrycows.carry.Carrying.heavy(p.piece.fraction() + more)) {
            com.gigongibus.hungrycows.carry.Carrying.creak((ServerLevel) level(), blockPosition());
            return InteractionResult.CONSUME;
        }
        for (Part p : body.parts) {
            if (p.gone || p.kind != Part.PIECE) continue;
            ItemStack s = com.gigongibus.hungrycows.chop.Vessel.with(WoodPieceItem.of(p.piece), com.gigongibus.hungrycows.chop.Ponds.take(body));
            if (!player.getInventory().add(s)) player.drop(s, false);
        }
        level().playSound(null, blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.4F, 1.2F);
        discard();
        return InteractionResult.CONSUME;
    }

    /** ЛКМ по шматку — штовхнути туди, куди дивишся */
    @Override
    public boolean hurt(DamageSource src, float amount) {
        if (level().isClientSide || !isPiece() || holder != null) return false;
        if (src.is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION)) return false;   // вибух штовхає сам (`Blast`), не як удар гравця
        if (src.getEntity() instanceof net.minecraft.server.level.ServerPlayer pl && !Chopping.holdsAxe(pl) && SnowOnWood.sweep(pl, this)) return true;
        if (src.getEntity() instanceof Player pl && Chopping.holdsAxe(pl) && !pl.isShiftKeyDown()) {
            // Fij (20.11: «фізичні частинки не можна розрубити»): сокирою — шматок одразу лягає купою, і його рубаєш як завжди
            toBlocks();
            return true;
        }
        if (src.getEntity() instanceof Player pl && pl.getAbilities().instabuild && !Chopping.holdsAxe(pl)) {      // у творчому — ламається, як блок (Fij, 2.01)
            int[] at = BodyChop.pick(body, pl.getEyePosition(), pl.getLookAngle(), Trunk.REACH + 1);
            if (at == null) return false;
            Trunk.fx((ServerLevel) level(), body.parts.get(at[0]), pl.getEyePosition().add(pl.getLookAngle().scale(at[2] / 1000.0)), 12);
            BodyChop.carved((ServerLevel) level(), this, at[0], java.util.List.of(), Direction.Axis.Y);
            return true;
        }
        if (src.getEntity() instanceof Player pl) {
            Vec3 look = pl.getLookAngle();
            Vector3d cw = body.comWorld(new Vector3d());
            Vector3d at = new Vector3d(cw).add(-look.x * 0.1, 0.05, -look.z * 0.1);
            double k = PUNCH * (pl.isSprinting() ? 1.5 : 1);
            body.impulse(new Vector3d(look.x, Math.max(0.25, look.y + 0.3), look.z).mul(k), at, cw);
            body.asleep = false;
            body.still = 0;
            body.asleepTicks = 0;
            free();
            level().playSound(null, blockPosition(), SoundEvents.WOOD_HIT, SoundSource.BLOCKS, 0.8F, 1F);
            return true;
        }
        return false;
    }

    // ---------- гравцю ----------

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (!level().isClientSide) return;
        if (DATA_GONE.equals(key)) {
            BitSet g = BitSet.valueOf(entityData.get(DATA_GONE).getLongArray("G"));
            for (int i = 0; i < body.parts.size(); i++) body.parts.get(i).gone = g.get(i);
            body.boxDirty();
            body.tanks = null;
            refreshDimensions();
        }
        if (DATA_SNOW.equals(key)) {
            byte[] s = entityData.get(DATA_SNOW).getByteArray("S");
            if (s.length == body.parts.size()) for (int i = 0; i < s.length; i++) body.parts.get(i).snow = s[i];
        }
        if (DATA_FIRE.equals(key)) {
            byte[] s = entityData.get(DATA_FIRE).getByteArray("F");
            if (s.length == body.parts.size()) for (int i = 0; i < s.length; i++) body.parts.get(i).fire(s[i]);
        }
        if (DATA_GLIDE.equals(key)) glideNanos = System.nanoTime();
        if (DATA_THUD.equals(key) && entityData.get(DATA_THUD) > 0 && tickCount > 0) {      // щойно з'явилось у грі (зайшов у світ) — впало давно
            Vector3d c = new Vector3d();
            int n = 0;
            for (Part p : body.parts) if (!p.gone) { c.add(body.toWorld(p.c.x, p.c.y, p.c.z, new Vector3d())); n++; }
            if (n > 0) c.div(n);
            float s = entityData.get(DATA_THUD) % 1000 / 100F;
            net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(net.minecraftforge.api.distmarker.Dist.CLIENT, () -> () ->
                    { com.gigongibus.hungrycows.client.TreeShakeClient.thud(c.x, c.y, c.z, s); com.gigongibus.hungrycows.client.TreeFall.impact(this, s); });
        }
    }

    private void shedLeaves() {
        if (body.parts.isEmpty() || kind != TREE) return;
        float speed = prevQ.angle() == curQ.angle() && prevQ.equals(curQ) ? 0 : new Quaternionf(curQ).mul(new Quaternionf(prevQ).invert()).angle() * 20;
        if (speed < 0.2F) return;
        int n = (int) (speed * LEAF_SHED * LEAF_SHED_TIMES) + (random.nextFloat() < speed * LEAF_SHED ? 1 : 0);
        for (int k = 0; k < n; k++) {
            Part p = body.parts.get(random.nextInt(body.parts.size()));
            if (!p.leaf || p.gone || p.state == null) continue;
            if (!p.state.is(net.minecraft.world.level.block.Blocks.OAK_LEAVES) && random.nextInt(3) > 0) continue;      // ялина — старі частинки, як було
            Vector3d c = body.toWorld(p.c.x, p.c.y, p.c.z, new Vector3d());
            level().addParticle(com.gigongibus.hungrycows.fell.Felling.leafFx(p.state, ParticleTypes.FALLING_DUST), c.x + random.nextGaussian() * 0.4,
                    c.y + random.nextGaussian() * 0.4, c.z + random.nextGaussian() * 0.4, 0, 0, 0);
        }
    }

    @Override
    protected AABB makeBoundingBox() {
        if (body == null || body.parts.isEmpty()) return super.makeBoundingBox();
        double dx = getX() - body.pos.x, dy = getY() - body.pos.y, dz = getZ() - body.pos.z;
        double[] b = body.aabb();
        if (b[0] > b[3]) return super.makeBoundingBox();
        return new AABB(b[0] + dx, b[1] + dy, b[2] + dz, b[3] + dx, b[4] + dy, b[5] + dz);
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return getBoundingBox().inflate(1.3);
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double d) {
        return d < 160 * 160;
    }

    // ---------- збереження ----------

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        ListTag l = new ListTag();
        for (Part p : body.parts) l.add(p.save());
        tag.put("Parts", l);
        tag.putByte("Kind", kind);
        if (turned) tag.putBoolean("Turned", true);
        if (plain) tag.putBoolean("Plain", true);
        if (laid) tag.putBoolean("Laid", true);
        if (moved) tag.putBoolean("Moved", true);
        if (frozen) tag.putBoolean("Frozen", true);
        if (parted) tag.putBoolean("Parted", true);
        RigidBody b = body;
        putD(tag, "State", new double[]{ b.pos.x, b.pos.y, b.pos.z, b.q.x, b.q.y, b.q.z, b.q.w, b.v.x, b.v.y, b.v.z, b.w.x, b.w.y, b.w.z });
        if (b.hinged) {
            putD(tag, "Hinge", new double[]{ b.pivot.x, b.pivot.y, b.pivot.z, b.anchor.x, b.anchor.y, b.anchor.z,
                    b.axis.x, b.axis.y, b.axis.z, b.fallDir.x, b.fallDir.y, b.fallDir.z, b.hingeRelease, b.kickOmega });
        } else if (b.fallDir.lengthSquared() > 0) putD(tag, "Stump", new double[]{ b.pivot.x, b.pivot.y, b.pivot.z, b.fallDir.x, b.fallDir.y, b.fallDir.z });
        tag.putBoolean("Asleep", b.asleep);
        if (ropeHorse != null) {
            tag.putUUID("RopeHorse", ropeHorse);
            putD(tag, "RopeKnot", new double[]{ ropeLocal.x, ropeLocal.y, ropeLocal.z });
        }
        if (!ties.isEmpty()) tag.put("Ties", Tether.save(ties));
        tag.putInt("AsleepTicks", b.asleepTicks);
        if (!b.ponds.isEmpty()) tag.put("Ponds", com.gigongibus.hungrycows.chop.Ponds.save(b.ponds));
        tag.putDouble("RainSeen", rainSeen);
    }

    private static void putD(CompoundTag t, String k, double[] a) {
        ListTag l = new ListTag();
        for (double d : a) l.add(net.minecraft.nbt.DoubleTag.valueOf(d));
        t.put(k, l);
    }

    private static double[] getD(CompoundTag t, String k) {
        ListTag l = t.getList(k, Tag.TAG_DOUBLE);
        double[] a = new double[l.size()];
        for (int i = 0; i < a.length; i++) a[i] = l.getDouble(i);
        return a;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        turned = tag.getBoolean("Turned");
        plain = tag.getBoolean("Plain");
        laid = tag.getBoolean("Laid");
        moved = tag.getBoolean("Moved");
        frozen = tag.getBoolean("Frozen") && tag.getBoolean("Asleep");
        parted = beside = tag.getBoolean("Parted");
        RigidBody b = new RigidBody();
        for (Tag t : tag.getList("Parts", Tag.TAG_COMPOUND)) b.parts.add(Part.load((CompoundTag) t, level()));
        kind = tag.getByte("Kind");
        double[] s = getD(tag, "State");
        if (s.length == 13) {
            b.pos.set(s[0], s[1], s[2]);
            b.q.set(s[3], s[4], s[5], s[6]).normalize();
            b.v.set(s[7], s[8], s[9]);
            b.w.set(s[10], s[11], s[12]);
        } else b.pos.set(getX(), getY(), getZ());
        double[] h = getD(tag, "Hinge");
        if (h.length == 14) {
            b.hinged = true;
            b.pivot.set(h[0], h[1], h[2]);
            b.anchor.set(h[3], h[4], h[5]);
            b.axis.set(h[6], h[7], h[8]);
            b.fallDir.set(h[9], h[10], h[11]);
            b.hingeRelease = h[12];
            b.kickOmega = h[13];
        }
        double[] st = getD(tag, "Stump");
        if (st.length == 6) {
            b.pivot.set(st[0], st[1], st[2]);
            b.fallDir.set(st[3], st[4], st[5]);
        }
        b.asleep = tag.getBoolean("Asleep");
        if (tag.hasUUID("RopeHorse")) {
            ropeHorse = tag.getUUID("RopeHorse");
            double[] k = getD(tag, "RopeKnot");
            if (k.length == 3) ropeLocal.set(k[0], k[1], k[2]);
        }
        Tether.load(tag.getList("Ties", Tag.TAG_COMPOUND), ties);
        tethered = !ties.isEmpty();
        b.asleepTicks = tag.getInt("AsleepTicks");
        b.recompute();
        body = b;
        rainSeen = tag.contains("RainSeen") ? tag.getDouble("RainSeen") : -1;
        if (tag.contains("Ponds")) {
            b.ponds = com.gigongibus.hungrycows.chop.Ponds.load(tag.getList("Ponds", Tag.TAG_COMPOUND));
            com.gigongibus.hungrycows.chop.Ponds.settle(b);
            syncPonds();
        }
        syncQ();
    }

    @Override
    public void writeSpawnData(FriendlyByteBuf buf) {
        buf.writeByte(kind);
        buf.writeVarInt(body.parts.size());
        for (Part p : body.parts) p.write(buf);
        BitSet g = new BitSet();
        for (int i = 0; i < body.parts.size(); i++) if (body.parts.get(i).gone) g.set(i);
        buf.writeLongArray(g.toLongArray());
        buf.writeDouble(body.pos.x);
        buf.writeDouble(body.pos.y);
        buf.writeDouble(body.pos.z);
        buf.writeFloat((float) body.q.x);
        buf.writeFloat((float) body.q.y);
        buf.writeFloat((float) body.q.z);
        buf.writeFloat((float) body.q.w);
    }

    @Override
    public void readSpawnData(FriendlyByteBuf buf) {
        kind = buf.readByte();
        int n = buf.readVarInt();
        RigidBody b = new RigidBody();
        for (int i = 0; i < n; i++) b.parts.add(Part.read(buf));
        BitSet g = BitSet.valueOf(buf.readLongArray());
        for (int i = 0; i < n; i++) b.parts.get(i).gone = g.get(i);
        b.pos.set(buf.readDouble(), buf.readDouble(), buf.readDouble());
        curQ.set(buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat());
        prevQ.set(curQ);
        gotQ = true;
        b.q.set(curQ.x, curQ.y, curQ.z, curQ.w);
        b.dirty = false;
        b.updateWorld();
        body = b;
        setPos(b.pos.x, b.pos.y, b.pos.z);
    }

    @Override
    public Packet<ClientGamePacketListener> getAddEntityPacket() {
        return NetworkHooks.getEntitySpawningPacket(this);
    }

    /** Для тестів і команд: тіло в одному шматку */
    public static WoodBodyEntity spawnPiece(ServerLevel level, WoodPiece piece, Vector3d corner, Vector3d v, Vector3d w) {
        RigidBody b = new RigidBody();
        b.parts.add(Part.piece(piece, new Vector3d()));
        b.pos.set(corner);
        b.recompute();
        b.v.set(v);
        b.w.set(w);
        WoodBodyEntity e = new WoodBodyEntity(level, b, PIECE);
        level.addFreshEntity(e);
        return e;
    }

}
