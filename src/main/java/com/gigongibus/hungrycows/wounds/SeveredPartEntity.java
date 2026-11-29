package com.gigongibus.hungrycows.wounds;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * ВІДІРВАНА ЧАСТИНА (Fij, 29.11: «справжні 3D-моделі, які пропадають не разом з основним тілом»): шматок моделі тієї самої корови
 * (нога нижче коліна з копитом, голова, хвіст, вухо) — з її шкурою й розміром. Летить від вибуху, крутиться, підскакує, лягає на бік
 * і лежить окремо від корови (корова загинула й зникла — частина лишається). З кінця, де відірвало, якийсь час капає кров.
 * Предметом НЕ стає (Fij, 29.11: «щоб не було частин тіла як предметів»): удар гравця лише штовхає. З часом зникає з тим самим
 * димком, що й мертві моби. У воді спливає й лежить на поверхні (Fij: «їдуть на дно з крученням»).
 */
public class SeveredPartEntity extends Entity {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final double GRAVITY = 0.04, AIR_DRAG = 0.98, GROUND_DRAG = 0.6;
    public static final double BOUNCE = 0.3, BOUNCE_FROM = 0.12;   // підскакує на 30% швидкості, якщо падала швидше 0,12 бл./тік
    public static final float SPIN = 0.5F;                          // крутиться в польоті до 0,5 рад/тік
    public static final float SETTLE = 0.25F;                       // на землі лягає на бік: 25% за тік
    public static final int DRIP_TICKS = 300;                       // з кінця капає кров 15 с
    public static final int LIFETIME = 6000;                        // лежить 5 хв, потім зникає димком, як мертвий моб (ПРОПОЗИЦІЯ)
    public static final double FLOAT_UP = 0.06;                     // вода штовхає вгору (більше за GRAVITY — спливає)
    public static final double WATER_DRAG = 0.8;                    // у воді швидкість гасне на 20% за тік
    public static final float WATER_SPIN_KEEP = 0.6F;               // у воді крутіння гасне (лишається 60% за тік)
    public static final double PUNCH = 0.2, PUNCH_UP = 0.15;         // удар гравця штовхає (~1,5–2 бл.)

    private static final EntityDataAccessor<Integer> DATA_PART = SynchedEntityData.defineId(SeveredPartEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_BULL = SynchedEntityData.defineId(SeveredPartEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_COAT = SynchedEntityData.defineId(SeveredPartEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_SCALE = SynchedEntityData.defineId(SeveredPartEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> DATA_GONE = SynchedEntityData.defineId(SeveredPartEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<org.joml.Quaternionf> DATA_Q = SynchedEntityData.defineId(SeveredPartEntity.class, EntityDataSerializers.QUATERNION);

    public final Quaternionf q = new Quaternionf(), qPrev = new Quaternionf();
    private Vector3f spin = new Vector3f();
    private Quaternionf rest;
    /** Гравцю: де кінець, з якого капає (у системі частини, блоки; ставить рендерер) */
    public Vec3 clientCut;

    public SeveredPartEntity(EntityType<? extends SeveredPartEntity> type, Level level) {
        super(type, level);
    }

    /** Нова частина: як стояла на корові (поворот тіла yawDeg), летить зі швидкістю v */
    public static SeveredPartEntity of(Level level, int part, boolean bull, int coat, float scale, int alreadyMissing, float yawDeg, Vec3 at, Vec3 v) {
        SeveredPartEntity e = new SeveredPartEntity(Wounds.SEVERED_PART.get(), level);
        e.entityData.set(DATA_PART, part);
        e.entityData.set(DATA_BULL, bull);
        e.entityData.set(DATA_COAT, coat);
        e.entityData.set(DATA_SCALE, scale);
        e.entityData.set(DATA_GONE, alreadyMissing);
        e.setPos(at);
        e.setDeltaMovement(v);
        // модель дивиться в −z; корова повернута на yaw (як у звичайного рендерера тварин: 180 − yaw довкола Y)
        e.q.rotationY((float) Math.toRadians(180 - yawDeg));
        e.qPrev.set(e.q);
        var r = level.random;
        e.spin = new Vector3f((float) r.nextGaussian(), (float) r.nextGaussian(), (float) r.nextGaussian()).mul(SPIN * 0.6F);
        e.entityData.set(DATA_Q, new Quaternionf(e.q));
        return e;
    }

    public int part() { return entityData.get(DATA_PART); }
    public boolean bull() { return entityData.get(DATA_BULL); }
    public int coat() { return entityData.get(DATA_COAT); }
    public float scale() { return entityData.get(DATA_SCALE); }
    /** Чого вже не було на корові, коли відірвало (голова без вуха — без вуха) */
    public int gone() { return entityData.get(DATA_GONE); }

    @Override
    protected void defineSynchedData() {
        entityData.define(DATA_PART, Wounds.LEG0);
        entityData.define(DATA_BULL, false);
        entityData.define(DATA_COAT, 0);
        entityData.define(DATA_SCALE, 0.85F);
        entityData.define(DATA_GONE, 0);
        entityData.define(DATA_Q, new Quaternionf());
    }

    @Override
    public void tick() {
        super.tick();
        qPrev.set(q);
        if (level().isClientSide) {
            q.set(entityData.get(DATA_Q));
            if (tickCount == 1) qPrev.set(q);
            if (clientCut != null && tickCount < DRIP_TICKS && tickCount % (tickCount < 60 ? 2 : 6) == 0) {
                Vector3f c = new Vector3f((float) clientCut.x, (float) clientCut.y, (float) clientCut.z);
                q.transform(c);
                level().addParticle(new DustParticleOptions(Wounds.BLOOD, 0.9F), getX() + c.x, getY() + getBbHeight() / 2 + c.y, getZ() + c.z, 0, -0.05, 0);
            }
            return;
        }
        if (tickCount > LIFETIME) { vanish(); return; }
        Vec3 v = getDeltaMovement();
        if (!isNoGravity()) v = v.add(0, -GRAVITY, 0);
        boolean water = isInWater();
        if (water) {
            // спливає: що глибше занурена (до половини висоти), то сильніше штовхає; на поверхні — гойдається й стоїть
            double depth = Math.min(1, getFluidHeight(net.minecraft.tags.FluidTags.WATER) / (getBbHeight() * 0.5));
            v = v.scale(WATER_DRAG).add(0, FLOAT_UP * depth, 0);
        }
        double vyBefore = v.y;
        setDeltaMovement(v);   // move() сам гасить швидкість об блоки — у тій, що задали
        move(MoverType.SELF, v);
        v = getDeltaMovement();
        if (onGround()) {
            if (vyBefore < -BOUNCE_FROM) {
                v = new Vec3(v.x * 0.7, -vyBefore * BOUNCE, v.z * 0.7);
                spin.mul(0.6F);
                if (vyBefore < -0.3) level().playSound(null, getX(), getY(), getZ(), SoundEvents.SLIME_SQUISH_SMALL, SoundSource.NEUTRAL, 0.5F, 0.8F);
            } else v = new Vec3(v.x * GROUND_DRAG, v.y, v.z * GROUND_DRAG);
        }
        setDeltaMovement(v.x * AIR_DRAG, v.y * AIR_DRAG, v.z * AIR_DRAG);
        boolean resting = water || onGround() && Math.abs(v.y) < 0.05;
        if (water) spin.mul(WATER_SPIN_KEEP);
        if (!resting) {
            float a = spin.length();
            if (a > 1e-4F) q.premul(new Quaternionf().fromAxisAngleRad(spin.x / a, spin.y / a, spin.z / a, a)).normalize();
        } else {
            // лягла: на бік (поворот довкола своєї осі туди, куди найближче), далі не крутиться
            if (rest == null) rest = restOf(q, part());
            q.slerp(rest, SETTLE).normalize();
            spin.mul(0);
        }
        entityData.set(DATA_Q, new Quaternionf(q));
    }

    /** Як лежатиме: «вгору» моделі (Y) — горизонтально (на бік), напрямок у площині землі той, що був */
    static Quaternionf restOf(Quaternionf q, int part) {
        Vector3f up = q.transform(new Vector3f(0, 1, 0));
        Vector3f flat = new Vector3f(up.x, 0, up.z);
        if (flat.lengthSquared() < 1e-3F) flat.set(1, 0, 0);
        flat.normalize();
        // повернути up → flat найкоротшим поворотом
        Quaternionf turn = new Quaternionf().rotationTo(up, flat);
        return turn.mul(q, new Quaternionf()).normalize();
    }

    /** Зникнути з димком, як мертвий моб (ванільні частинки POOF, як у `LivingEntity.makePoofParticles`) */
    public void vanish() {
        if (level() instanceof net.minecraft.server.level.ServerLevel sl)
            sl.sendParticles(net.minecraft.core.particles.ParticleTypes.POOF, getX(), getY() + getBbHeight() / 2, getZ(), 12,
                    getBbWidth() * 0.6, getBbHeight() * 0.6, getBbWidth() * 0.6, 0.02);
        discard();
    }

    @Override
    public boolean hurt(DamageSource src, float amount) {
        if (level().isClientSide || isRemoved()) return true;
        if (src.getEntity() instanceof Player p && src.getDirectEntity() == p) {   // удар гравця — штовхнув
            Vec3 d = p.getLookAngle();
            setDeltaMovement(getDeltaMovement().add(d.x * PUNCH, PUNCH_UP, d.z * PUNCH));
            var r = level().random;
            spin.set((float) r.nextGaussian(), (float) r.nextGaussian(), (float) r.nextGaussian()).mul(SPIN * 0.4F);
            rest = null;
            level().playSound(null, getX(), getY(), getZ(), SoundEvents.SLIME_SQUISH_SMALL, SoundSource.PLAYERS, 0.5F, 1.0F);
        } else if (src.is(net.minecraft.tags.DamageTypeTags.IS_FIRE) || src.is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION) && tickCount > 5) {
            vanish();   // згоріла / рознесло ще раз
        }
        return true;
    }

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag t) {
        entityData.set(DATA_PART, t.getInt("Part"));
        entityData.set(DATA_BULL, t.getBoolean("Bull"));
        entityData.set(DATA_COAT, t.getInt("Coat"));
        entityData.set(DATA_SCALE, t.contains("Scale") ? t.getFloat("Scale") : 0.85F);
        entityData.set(DATA_GONE, t.getInt("Gone"));
        q.set(t.getFloat("QX"), t.getFloat("QY"), t.getFloat("QZ"), t.contains("QW") ? t.getFloat("QW") : 1).normalize();
        qPrev.set(q);
        entityData.set(DATA_Q, new Quaternionf(q));
        tickCount = Math.max(t.getInt("Age"), DRIP_TICKS);   // після завантаження вже не капає
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag t) {
        t.putInt("Part", part());
        t.putBoolean("Bull", bull());
        t.putInt("Coat", coat());
        t.putFloat("Scale", scale());
        t.putInt("Gone", gone());
        t.putFloat("QX", q.x); t.putFloat("QY", q.y); t.putFloat("QZ", q.z); t.putFloat("QW", q.w);
        t.putInt("Age", tickCount);
    }
}
