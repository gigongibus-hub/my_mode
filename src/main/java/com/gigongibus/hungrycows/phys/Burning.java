package com.gigongibus.hungrycows.phys;

import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.gigongibus.hungrycows.fell.Felling;
import com.gigongibus.hungrycows.fell.FellingCutBlockEntity;
import com.gigongibus.hungrycows.fell.TreeShape;
import com.gigongibus.hungrycows.weight.Moist;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * ДЕРЕВО ГОРИТЬ (Fij, 1.01: «щоб такі дерева могли горіти, бо вони не можуть»). Вогонь гри живе лише в рівних клітинках блоків, а повалене
 * дерево лежить, як упало. Тут горить сама деревина: фізичне дерево, купа шматків, пень і колода із зарубкою. Горить стільки ж, як
 * звичайні блоки в грі: вогонь може пройти далі, а може й згаснути на півдорозі. Перегоріла колода зникає, і стовбур розвалюється.
 * Дощ і вода гасять — обвуглене лишається чорним. Полум'я малює `client/Flames`.
 */
@Mod.EventBusSubscriber(modid = com.gigongibus.hungrycows.HungryCowsMod.MODID)
public final class Burning {
    // ================= ТАБЛИЦЯ ЧИСЕЛ (ПРОПОЗИЦІЯ) =================
    public static final int STEP = 10;                   // раз на стільки тіків
    public static final int LEVELS = 24;                 // стільки ступенів обгоряння бачить гравець
    // ГОРИТЬ ТАК САМО, ЯК БЛОКИ В ГРІ (Fij, 1.01: «не більше не менше»). Підібрано під заміри справжніх колод і листя, що горять у грі:
    // від вологи й товщини не залежить, згоріти може й за кілька секунд, і за хвилини — як пощастить (тест burnsLikeVanilla)
    public static final double LOG_TICKS = 900;          // колода горить у середньому ~45 с
    public static final double LEAF_TICKS = 120;         // листок — ~6 с
    public static final double CHARRED = 0.95, CHAR_FASTER = 1.5;   // поки горить, чорніє до стількох, настільки швидше, ніж згоряє
    public static final float DRIES = 0.02F;             // поки горить, сохне (частка за крок)
    public static final double LIGHTER = 0.7;            // згоріла майже вся важить на стільки менше
    // з якого на що перескакує за крок (пів секунди)
    public static final double LEAF_LEAF = 0.002, LOG_LEAF = 0.002, LEAF_LOG = 0.01, LOG_LOG = 0.01;
    public static final double LEAP_LEAF = 20, LEAP_LOG = 28;        // щойно згоріла — вогонь стає на її місце: тоді перескочить у стільки разів певніше
    public static final double UP_FASTER = 1.6, DOWN_SLOWER = 0.5;   // угору охочіше, вниз — неохоче
    public static final double NEAR = 0.15;              // частини ближче стількох блоків — торкаються
    public static final double HEAT_LOG = 0.1, HEAT_LEAF = 0.5, HEAT_LAVA = 4;   // від вогню поруч займається за крок; від лави — у стільки разів охочіше
    public static final double FIRE_TICKS = 35;          // вогонь гри пробує йти далі в середньому раз на стільки тіків
    public static final double TO_BLOCK = 0.05;          // горить — за крок пробує підпалити пень чи купу поруч
    public static final double TO_BODY = 0.02;           // … і сусіднє повалене дерево
    public static final double RAIN_SPREAD = 0;                     // під дощем вогонь далі не йде (як у грі)
    public static final double RAIN_LOG = 0.07, RAIN_LEAF = 0.07;      // дощ гасить за крок (лише просто неба)
    public static final int BURN_SECONDS = 4;            // хто торкнувся — горить стільки секунд
    public static final float TOUCH_DAMAGE = 1, GRAB_DAMAGE = 1;
    public static final int LIGHT = 14, LIGHTS = 14;     // світить, як вогонь; не більше стількох місць на дерево
    public static final int LIGHT_TICKS = 30;            // світло гасне, якщо стільки тіків ніхто не підтвердив
    public static final double DOUSE = 2.5;              // відро води гасить на стільки блоків довкола
    public static final double REACH = 5;

    private Burning() {}

    // ---------- щотіку ----------

    static void tick(ServerLevel level, List<WoodBodyEntity> bodies) {
        if (level.getGameTime() % STEP == 0) Lights.get(level).sweep(level);
        for (WoodBodyEntity e : new ArrayList<>(bodies)) {
            if (e.isRemoved() || e.left()) continue;
            if (!e.fireSeen) { e.fireSeen = true; look(level, e); }
            for (AbstractArrow a : level.getEntitiesOfClass(AbstractArrow.class, e.getBoundingBox().inflate(3), Entity::isOnFire)) arrow(e, a);
            if ((level.getGameTime() + e.getId()) % STEP == 0) step(level, e);
        }
    }

    /** Щойно з'явилось: вогонь, що горів на цих колодах блоками, — тепер на самому дереві */
    private static void look(ServerLevel level, WoodBodyEntity e) {
        BlockPos.MutableBlockPos n = new BlockPos.MutableBlockPos();
        Vector3d c = new Vector3d();
        for (Part p : e.body.parts) {
            if (p.gone) continue;
            e.body.toWorld(p.c.x, p.c.y, p.c.z, c);
            BlockPos at = BlockPos.containing(c.x, c.y, c.z);
            for (int d = -1; d < 6; d++) {
                n.set(at);
                if (d >= 0) n.move(Direction.from3DDataValue(d));
                BlockState s = level.getBlockState(n);
                if (Lights.get(level).was(level, n.asLong())) { light(e, p); continue; }
                if (s.isAir() || !hot(s)) continue;
                if (s.is(BlockTags.FIRE) && !s.canSurvive(level, n)) {
                    level.removeBlock(n, false);
                    light(e, p);
                } else e.heat.add(n.asLong());
            }
        }
        e.syncFire();
    }

    /** Ці колоди й листя зараз стануть тілом: вогонь, що стояв на них, гра одразу прибере — запам'ятати, де він був */
    public static void remember(ServerLevel level, java.util.Collection<BlockPos> cells) {
        BlockPos.MutableBlockPos n = new BlockPos.MutableBlockPos();
        for (BlockPos p : cells) for (Direction d : Direction.values())
            if (level.getBlockState(n.setWithOffset(p, d)).is(BlockTags.FIRE)) Lights.get(level).remember(level, n.asLong());
    }

    private static boolean hot(BlockState s) {
        return s.is(BlockTags.FIRE) || s.getFluidState().is(FluidTags.LAVA);
    }

    /** Один крок тіла */
    public static void step(ServerLevel level, WoodBodyEntity e) {
        RigidBody b = e.body;
        boolean moves = !b.asleep && !e.frozen;
        if (moves || !e.heat.isEmpty()) warm(level, e, moves);
        List<Integer> lit = new ArrayList<>();
        for (int i = 0; i < b.parts.size(); i++) if (!b.parts.get(i).gone && b.parts.get(i).lit()) lit.add(i);
        if (lit.isEmpty()) return;
        boolean rules = level.getGameRules().getBoolean(GameRules.RULE_DOFIRETICK);
        RandomSource r = level.random;
        Vector3d c = new Vector3d(), up = b.rot.transformTranspose(new Vector3d(0, 1, 0));
        boolean leaves = false;
        int burntLog = -1;
        for (int i : lit) {
            Part p = b.parts.get(i);
            b.toWorld(p.c.x, p.c.y, p.c.z, c);
            BlockPos at = BlockPos.containing(c.x, c.y, c.z);
            if (wet(level, p, c, at) || rained(level, BlockPos.containing(c.x, c.y + 0.9, c.z), p.leaf, r)) {
                p.lit(false);
                hiss(level, c.x, c.y + 0.4, c.z);
                continue;
            }
            if (p.snow != 0) p.snow = 0;
            if (!rules) continue;
            p.burn(more(p.burn(), p.leaf ? LEAF_TICKS : LOG_TICKS, r));
            if (!p.leaf && p.moist() != null && p.moist().wet() > 0) p.moist(Moist.of(Math.max(0, p.moist().wet() - DRIES)));
            inside(open(level, at) * (p.burn() < 1 ? 1 : p.leaf ? LEAP_LEAF : LEAP_LOG), b, p, up, r);
            if (r.nextDouble() < STEP / FIRE_TICKS) toWorld(level, at, p.burn(), r);
            if (p.burn() >= 1) {
                p.lit(false);
                p.gone = true;
                ash(level, c, p.leaf);
                if (p.leaf) leaves = true; else burntLog = i;
                continue;
            }
            if (r.nextDouble() < TO_BLOCK) toBlock(level, at.relative(Direction.getRandom(r)), r);
            toBodies(level, e, c, r);
        }
        touch(level, e, lit);
        lights(level, e, lit);
        if (burntLog >= 0) {
            b.dirty = true;
            if (b.onlyLeaves() || b.alive() == 0) { e.partsChanged(); e.body.asleep = false; }        // саме листя — осиплеться
            else BodyChop.rebuild(level, e, burntLog, List.of(), new Vector3d(b.parts.get(burntLog).c), Direction.Axis.Y, 0, false);
            return;
        }
        if (leaves) { e.partsChanged(); e.check = true; }
        e.syncFire();
        e.syncSnow();
        if (level.getGameTime() / STEP % 10 == 0) b.weigh();
    }

    /** Ще крок горіння: чорніє поволі, а згоріти може будь-якої миті — як блок у грі (1 — згоріла) */
    private static float more(float burn, double ticks, RandomSource r) {
        return burn > 0.99F || r.nextDouble() < STEP / ticks ? 1 : (float) Math.max(burn, burn + (CHARRED - burn) * STEP / ticks * CHAR_FASTER);
    }

    private static boolean wet(ServerLevel level, Part p, Vector3d c, BlockPos at) {
        return p.wet > 0.1 || level.getFluidState(at).is(FluidTags.WATER) || level.getFluidState(BlockPos.containing(c.x, c.y + 0.55, c.z)).is(FluidTags.WATER);
    }

    /** Наскільки легко вогню перейти сюди: під дощем — ледь-ледь */
    private static double open(ServerLevel level, BlockPos at) {
        return level.isRaining() && level.isRainingAt(at.above()) ? RAIN_SPREAD : 1;
    }

    private static boolean rained(ServerLevel level, BlockPos over, boolean leaf, RandomSource r) {
        return level.isRaining() && r.nextDouble() < (leaf ? RAIN_LEAF : RAIN_LOG) && level.isRainingAt(over);
    }

    /** Від вогню чи лави поруч займаються частини, що їх торкаються */
    private static void warm(ServerLevel level, WoodBodyEntity e, boolean moves) {
        RandomSource r = level.random;
        e.heat.removeIf((long l) -> !hot(level.getBlockState(BlockPos.of(l))));
        Vector3d c = new Vector3d();
        boolean any = false;
        for (Part p : e.body.parts) {
            if (p.gone || p.lit() || p.wet > 0.1) continue;
            e.body.toWorld(p.c.x, p.c.y, p.c.z, c);
            BlockPos at = BlockPos.containing(c.x, c.y, c.z);
            double k = 0;
            for (long l : e.heat) {
                BlockPos h = BlockPos.of(l);
                if (Math.abs(h.getX() + 0.5 - c.x) < 1.25 && Math.abs(h.getY() + 0.5 - c.y) < 1.25 && Math.abs(h.getZ() + 0.5 - c.z) < 1.25)
                    k = Math.max(k, level.getFluidState(h).is(FluidTags.LAVA) ? HEAT_LAVA : 1);
            }
            if (moves) for (BlockPos h : new BlockPos[]{ at, at.below() }) {
                BlockState s = level.getBlockState(h);
                if (!hot(s)) continue;
                e.heat.add(h.asLong());
                k = Math.max(k, s.getFluidState().is(FluidTags.LAVA) ? HEAT_LAVA : 1);
            }
            if (k > 0 && r.nextDouble() < k * open(level, at) * (p.leaf ? HEAT_LEAF : HEAT_LOG)) any |= light(e, p);
        }
        if (any) e.syncFire();
    }

    /** Далі по самому дереву */
    private static void inside(double ease, RigidBody b, Part from, Vector3d up, RandomSource r) {
        for (Part t : b.parts) {
            if (t.gone || t.lit() || t.wet > 0.1) continue;
            double dx = t.c.x - from.c.x, dy = t.c.y - from.c.y, dz = t.c.z - from.c.z;
            if (Math.abs(dx) - t.hx - from.hx > NEAR || Math.abs(dy) - t.hy - from.hy > NEAR || Math.abs(dz) - t.hz - from.hz > NEAR) continue;
            double k = ease * (from.leaf ? t.leaf ? LEAF_LEAF : LEAF_LOG : t.leaf ? LOG_LEAF : LOG_LOG), rise = dx * up.x + dy * up.y + dz * up.z;
            if (rise > 0.3) k *= UP_FASTER; else if (rise < -0.3) k *= DOWN_SLOWER;
            if (r.nextDouble() < k) { t.lit(true); t.snow = 0; }
        }
    }

    /** На світ довкола — за формулою вогню гри: кожна порожня клітинка біля того, що горить (від 1 нижче до 4 вище) */
    private static void toWorld(ServerLevel level, BlockPos at, float burn, RandomSource r) {
        boolean damp = level.getBiome(at).is(BiomeTags.INCREASED_FIRE_BURNOUT);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(), n = new BlockPos.MutableBlockPos();
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) for (int dy = -1; dy <= 4; dy++) {
            p.setWithOffset(at, dx, dy, dz);
            if (!level.isLoaded(p)) continue;
            BlockState s = level.getBlockState(p);
            if (!s.isAir() && !s.is(Blocks.LIGHT)) continue;
            int odds = 0;
            for (Direction d : Direction.values()) {
                n.setWithOffset(p, d);
                if (level.isLoaded(n)) odds = Math.max(odds, level.getBlockState(n).getFireSpreadSpeed(level, n, d.getOpposite()));
            }
            if (odds <= 0) continue;
            int k = (odds + 40 + level.getDifficulty().getId() * 7) / ((int) (Math.min(1, burn) * 15) + 30);
            if (damp) k /= 2;
            if (k > 0 && r.nextInt(100 + Math.max(0, dy - 1) * 100) <= k && !(level.isRaining() && level.isRainingAt(p)))
                level.setBlock(p.immutable(), BaseFireBlock.getState(level, p), 3);
        }
    }

    /** На пень чи купу поруч */
    private static void toBlock(ServerLevel level, BlockPos p, RandomSource r) {
        if (!level.isLoaded(p)) return;
        if (level.getBlockEntity(p) instanceof FellingCutBlockEntity f && !f.lit()) f.fire(true, f.burn());
        else if (level.getBlockEntity(p) instanceof WoodPileBlockEntity w && !w.lit() && !w.pieces().isEmpty()) light(w, r.nextInt(w.pieces().size()));
    }

    private static void toBodies(ServerLevel level, WoodBodyEntity from, Vector3d c, RandomSource r) {
        if (r.nextDouble() >= TO_BODY * open(level, BlockPos.containing(c.x, c.y, c.z)) || !PhysicsWorld.exists(level)) return;
        AABB box = new AABB(c.x, c.y, c.z, c.x, c.y, c.z).inflate(0.9, 1.3, 0.9);
        for (WoodBodyEntity e : PhysicsWorld.of(level).bodies()) {
            if (e == from || e.isRemoved() || e.left() || !e.getBoundingBox().intersects(box)) continue;
            for (Part p : e.body.parts) if (!p.gone && !p.lit() && BodyCollision.overlaps(box, e, p, 0)) {
                if (light(e, p)) e.syncFire();
                break;
            }
        }
    }

    private static boolean light(WoodBodyEntity e, Part p) {
        if (p.gone || p.lit() || p.wet > 0.1) return false;
        p.lit(true);
        if (p.snow != 0) { p.snow = 0; e.syncSnow(); }
        return true;
    }

    /** Хто торкається полум'я — загоряється; стріла, що горить, сама підпалює */
    private static void touch(ServerLevel level, WoodBodyEntity e, List<Integer> lit) {
        for (Entity t : level.getEntities(e, e.getBoundingBox().inflate(0.4), x -> x instanceof LivingEntity || x instanceof ItemEntity)) {
            if (t.fireImmune() || t instanceof Player pl && (pl.isSpectator() || pl.getAbilities().instabuild)) continue;
            AABB box = t.getBoundingBox().inflate(0.08, 0.1, 0.08);
            for (int i : lit) {
                Part p = e.body.parts.get(i);
                if (p.gone || !p.lit() || !BodyCollision.overlaps(box, e, p, 0)) continue;
                scorch(level, t);
                break;
            }
        }
    }

    private static void scorch(ServerLevel level, Entity t) {
        t.setSecondsOnFire(BURN_SECONDS);
        t.hurt(level.damageSources().inFire(), TOUCH_DAMAGE);
    }

    // ---------- пень, колода із зарубкою, купа ----------

    /** Пень чи колода із зарубкою (з тікера блока) */
    public static void stump(ServerLevel level, BlockPos pos, FellingCutBlockEntity be) {
        if ((level.getGameTime() + pos.asLong()) % STEP != 0) return;
        RandomSource r = level.random;
        if (!be.lit()) {
            double k = heat(level, pos);
            if (k > 0 && r.nextDouble() < k * HEAT_LOG) { be.fire(true, be.burn()); takeOver(level, pos); }
            return;
        }
        if (out(level, pos, r)) { be.fire(false, be.burn()); return; }
        if (!around(level, pos, r)) return;
        float burn = more(be.burn(), LOG_TICKS, r);
        if (burn < 1) { be.fire(true, burn); return; }
        BlockState log = WoodPiece.block(be.wood(), be.stripped()).defaultBlockState();
        boolean stood = !be.felled();
        level.removeBlock(pos, false);
        ash(level, new Vector3d(pos.getX() + 0.5, pos.getY() + 0.4, pos.getZ() + 0.5), false);
        if (stood) logBurnt(level, pos, log);
    }

    /** Купа шматків: кожен горить окремо */
    public static void pile(ServerLevel level, BlockPos pos, WoodPileBlockEntity be) {
        if ((level.getGameTime() + pos.asLong()) % STEP != 0 || be.pieces().isEmpty()) return;
        RandomSource r = level.random;
        if (!be.lit()) {
            double k = heat(level, pos);
            int i = r.nextInt(be.pieces().size());
            if (k > 0 && r.nextDouble() < k * HEAT_LOG) { light(be, i); takeOver(level, pos); }
            return;
        }
        if (out(level, pos, r)) { for (WoodPiece w : be.pieces()) w.lit = false; be.sync(); return; }
        if (!around(level, pos, r)) return;
        List<WoodPiece> all = be.pieces(), gone = new ArrayList<>();
        boolean show = false;
        for (WoodPiece w : List.copyOf(all)) {
            if (!w.lit) continue;
            int was = Math.round(w.burn * LEVELS);
            w.burn = more(w.burn, LOG_TICKS, r);
            if (w.moist != null && w.moist.wet() > 0) w.moist = Moist.of(Math.max(0, w.moist.wet() - DRIES));
            show |= was != Math.round(w.burn * LEVELS);
            if (w.burn >= 1) gone.add(w);
            for (WoodPiece o : all) if (!o.lit && o.x <= w.x + w.sx + 1 && w.x <= o.x + o.sx + 1 && o.y <= w.y + w.sy + 1 && w.y <= o.y + o.sy + 1
                    && o.z <= w.z + w.sz + 1 && w.z <= o.z + o.sz + 1 && r.nextDouble() < LOG_LOG * (w.burn >= 1 ? LEAP_LOG : 1) * open(level, pos) * (o.y > w.y ? UP_FASTER : 1)) { o.lit = true; o.snow = false; show = true; }
        }
        be.setChanged();
        if (!gone.isEmpty()) {
            for (WoodPiece w : gone) ash(level, new Vector3d(pos.getX() + (w.x + w.sx / 2.0) / 16, pos.getY() + (w.y + w.sy / 2.0) / 16, pos.getZ() + (w.z + w.sz / 2.0) / 16), false);
            all.removeIf(gone::contains);
            if (be.strings() > 0) be.burnStrings();
            if (all.isEmpty()) level.removeBlock(pos, false); else be.changed();
        } else if (show) be.sync();
    }

    /** Запалити шматок купи */
    private static void light(WoodPileBlockEntity be, int i) {
        WoodPiece w = be.pieces().get(i);
        w.lit = true;
        w.snow = false;
        be.sync();
    }

    /** Чи є вогонь або лава впритул: 0 — ні */
    private static double heat(ServerLevel level, BlockPos pos) {
        double k = 0;
        BlockPos.MutableBlockPos n = new BlockPos.MutableBlockPos();
        for (Direction d : Direction.values()) {
            BlockState s = level.getBlockState(n.setWithOffset(pos, d));
            if (s.is(BlockTags.FIRE)) k = Math.max(k, 1);
            else if (s.getFluidState().is(FluidTags.LAVA)) return HEAT_LAVA;
        }
        return k;
    }

    /** Вогонь, що стояв блоком просто над ним, — тепер на самому дереві */
    private static void takeOver(ServerLevel level, BlockPos pos) {
        if (level.getBlockState(pos.above()).is(BlockTags.FIRE)) level.removeBlock(pos.above(), false);
    }

    private static boolean out(ServerLevel level, BlockPos pos, RandomSource r) {
        boolean water = false;
        for (Direction d : Direction.values()) water |= d != Direction.DOWN && level.getFluidState(pos.relative(d)).is(FluidTags.WATER);
        if (!water && !rained(level, pos.above(), false, r)) return false;
        hiss(level, pos.getX() + 0.5, pos.getY() + 0.8, pos.getZ() + 0.5);
        return true;
    }

    /** Блок горить: світить, пече, підпалює довкола; false — вогонь у світі вимкнено, далі не горить */
    private static boolean around(ServerLevel level, BlockPos pos, RandomSource r) {
        if (!Lights.get(level).light(level, pos.above())) for (Direction d : Direction.Plane.HORIZONTAL) if (Lights.get(level).light(level, pos.relative(d))) break;
        for (Entity t : level.getEntities((Entity) null, new AABB(pos).inflate(0.08, 0.1, 0.08), x -> x instanceof LivingEntity || x instanceof ItemEntity))
            if (!t.fireImmune() && !(t instanceof Player pl && (pl.isSpectator() || pl.getAbilities().instabuild))) scorch(level, t);
        if (!level.getGameRules().getBoolean(GameRules.RULE_DOFIRETICK)) return false;
        if (r.nextDouble() < STEP / FIRE_TICKS) toWorld(level, pos, 0.5F, r);
        if (r.nextDouble() < TO_BLOCK) toBlock(level, pos.relative(Direction.getRandom(r)), r);
        toBodies(level, null, new Vector3d(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5), r);
        return true;
    }

    /**
     * Колода в дереві, що стоїть, перегоріла (і від вогню гри — `mixin/FireBlockMixin`): верх падає, а не висить у повітрі. Кличе ще до того, як
     * блок зник, — дивиться наступного тіку.
     */
    public static void logBurnt(Level l, BlockPos at, BlockState was) {
        if (!(l instanceof ServerLevel level) || TreeShape.woodOf(was) == null) return;
        BlockPos pos = at.immutable();
        level.getServer().tell(new net.minecraft.server.TickTask(level.getServer().getTickCount() + 1, () -> {
            if (!level.hasChunkAt(pos) || level.getBlockState(pos).is(BlockTags.LOGS)) return;
            BlockPos up = pos.above();
            FallenLogs fallen = FallenLogs.get(level);
            fallen.unmark(pos);
            if (fallen.isFallen(level, up)) Physics.wake(level, up, Vec3.ZERO, Vec3.atCenterOf(up));
            else if (TreeShape.woodAt(level, up) != null && !Felling.held(level, pos)) {
                double a = level.random.nextDouble() * Math.PI * 2;
                Felling.collapse(level, pos, new Vec3(Math.cos(a), 0, Math.sin(a)));
            }
        }));
    }

    /** Поруч з'явився вогонь чи лава: фізичне дерево це «відчуває», а повалене, що вже стало блоками, — знову тіло (і горить цілим, а не кубиками) */
    @SubscribeEvent
    public static void onNeighbour(BlockEvent.NeighborNotifyEvent e) {
        if (!(e.getLevel() instanceof ServerLevel level) || !hot(e.getState())) return;
        BlockPos pos = e.getPos().immutable();
        if (PhysicsWorld.exists(level)) {
            AABB box = new AABB(pos).inflate(0.8);
            for (WoodBodyEntity b : PhysicsWorld.of(level).bodies()) if (b.getBoundingBox().intersects(box)) b.heat.add(pos.asLong());
        }
        FallenLogs fallen = FallenLogs.get(level);
        for (Direction d : Direction.values()) {
            BlockPos n = pos.relative(d);
            if (!fallen.isFallen(level, n) || level.getBlockEntity(n) instanceof WoodPileBlockEntity) continue;
            level.getServer().tell(new net.minecraft.server.TickTask(level.getServer().getTickCount() + 1, () -> {
                if (level.hasChunkAt(n) && fallen.isFallen(level, n) && hot(level.getBlockState(pos))) Physics.wake(level, n, Vec3.ZERO, Vec3.atCenterOf(n));
            }));
            return;
        }
    }

    // ---------- гравець ----------

    public static boolean lights(ItemStack s) {
        return s.is(Items.FLINT_AND_STEEL) || s.is(Items.FIRE_CHARGE);
    }

    /** У котрій руці те, чим запалюють або гасять (null — ні в якій) */
    public static InteractionHand hand(Player p) {
        for (InteractionHand h : InteractionHand.values()) if (lights(p.getItemInHand(h)) || p.getItemInHand(h).is(Items.WATER_BUCKET)) return h;
        return null;
    }

    /** ПКМ кресалом, вогняним зарядом чи відром води по фізичному дереву (сервер); index — частина, на яку дивиться */
    public static boolean use(ServerPlayer p, WoodBodyEntity e, int index) {
        InteractionHand h = hand(p);
        if (h == null || p.isSpectator() || e.isRemoved() || e.left() || e.level() != p.level() || index < 0 || index >= e.body.parts.size()) return false;
        Part part = e.body.parts.get(index);
        Vector3d c = e.body.toWorld(part.c.x, part.c.y, part.c.z, new Vector3d());
        if (part.gone || p.getEyePosition().distanceTo(new Vec3(c.x, c.y, c.z)) > REACH + 1.5 || !p.serverLevel().mayInteract(p, BlockPos.containing(c.x, c.y, c.z))) return false;
        ServerLevel level = p.serverLevel();
        if (p.getItemInHand(h).is(Items.WATER_BUCKET)) {
            boolean any = false;
            for (Part o : e.body.parts) if (!o.gone && o.lit() && o.c.distance(part.c) < DOUSE) { o.lit(false); any = true; }
            if (!any) return false;
            e.syncFire();
            emptyBucket(p, h, c);
            return true;
        }
        if (!light(e, part)) return false;
        e.syncFire();
        struck(p, h, BlockPos.containing(c.x, c.y, c.z));
        return true;
    }

    private static void emptyBucket(ServerPlayer p, InteractionHand h, Vector3d c) {
        ServerLevel level = p.serverLevel();
        if (!p.getAbilities().instabuild) p.setItemInHand(h, new ItemStack(Items.BUCKET));
        level.sendParticles(ParticleTypes.SPLASH, c.x, c.y + 0.6, c.z, 50, 0.8, 0.2, 0.8, 0.1);
        level.playSound(null, BlockPos.containing(c.x, c.y, c.z), SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 1, 1);
        hiss(level, c.x, c.y + 0.5, c.z);
    }

    private static void struck(ServerPlayer p, InteractionHand h, BlockPos at) {
        ItemStack s = p.getItemInHand(h);
        boolean flint = s.is(Items.FLINT_AND_STEEL);
        p.serverLevel().playSound(null, at, flint ? SoundEvents.FLINTANDSTEEL_USE : SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 1, 0.8F + p.getRandom().nextFloat() * 0.4F);
        if (p.getAbilities().instabuild) return;
        if (flint) s.hurtAndBreak(1, p, x -> x.broadcastBreakEvent(h)); else s.shrink(1);
    }

    /** Кресалом по пеньку, колоді із зарубкою чи купі — горять вони самі, а не блок вогню поруч; водою по них — гаснуть */
    @SubscribeEvent
    public static void onUse(PlayerInteractEvent.RightClickBlock e) {
        ItemStack s = e.getItemStack();
        boolean water = s.is(Items.WATER_BUCKET);
        if (!lights(s) && !water) return;
        var be = e.getLevel().getBlockEntity(e.getPos());
        FellingCutBlockEntity cut = be instanceof FellingCutBlockEntity f ? f : null;
        WoodPileBlockEntity pile = be instanceof WoodPileBlockEntity w && !w.pieces().isEmpty() ? w : null;
        if (cut == null && pile == null || water != (cut != null ? cut.lit() : pile.lit()) && water) return;
        e.setCanceled(true);
        e.setCancellationResult(InteractionResult.sidedSuccess(e.getLevel().isClientSide));
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        Vector3d c = new Vector3d(e.getPos().getX() + 0.5, e.getPos().getY() + 0.4, e.getPos().getZ() + 0.5);
        if (water) {
            if (cut != null) cut.fire(false, cut.burn());
            else { for (WoodPiece w : pile.pieces()) w.lit = false; pile.sync(); }
            emptyBucket(p, e.getHand(), c);
            return;
        }
        if (cut != null) {
            if (cut.lit()) return;
            cut.fire(true, cut.burn());
        } else {
            int i = com.gigongibus.hungrycows.chop.Chopping.pieceAt(pile.pieces(), e.getPos(), e.getHitVec().getLocation(), e.getHitVec().getDirection());
            if (i < 0) i = 0;
            if (pile.pieces().get(i).lit) return;
            light(pile, i);
        }
        struck(p, e.getHand(), e.getPos());
    }

    /** Горить — голими руками не взяти: обпікся */
    public static boolean tooHot(Player p, WoodBodyEntity e) {
        for (Part a : e.body.parts) if (!a.gone && a.lit()) { ouch(p); return true; }
        return false;
    }

    public static boolean tooHot(Player p, WoodPileBlockEntity be) {
        if (be.lit()) ouch(p);
        return be.lit();
    }

    public static void ouch(Player p) {
        if (p.level().isClientSide || p.getAbilities().instabuild) return;
        p.hurt(p.level().damageSources().inFire(), GRAB_DAMAGE);
        p.level().playSound(null, p.blockPosition(), SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.4F, 1.6F);
    }

    /** Стріла, що горить, влетіла в дерево */
    private static void arrow(WoodBodyEntity e, AbstractArrow a) {
        Vec3 from = a.position(), go = a.getDeltaMovement();
        for (double t = 0; t <= 1; t += 0.1) {                         // стріла летить кілька блоків за тік
            Vector3d q = e.body.toLocal(new Vector3d(from.x - go.x * t, from.y - go.y * t, from.z - go.z * t), new Vector3d());
            for (Part p : e.body.parts) if (!p.gone && p.contains(q.x, q.y, q.z, 0.1)) { if (light(e, p)) e.syncFire(); return; }
        }
    }

    /** Найближче, що горить, до стількох блоків (для корів: чують дим, бояться); null — нічого */
    public static BlockPos near(Level l, BlockPos at, double radius) {
        if (!(l instanceof ServerLevel level) || !PhysicsWorld.exists(level)) return null;
        AABB box = new AABB(at).inflate(radius);
        Vector3d c = new Vector3d();
        BlockPos best = null;
        for (WoodBodyEntity e : PhysicsWorld.of(level).bodies()) {
            if (!e.getBoundingBox().intersects(box)) continue;
            for (Part p : e.body.parts) {
                if (p.gone || !p.lit()) continue;
                e.body.toWorld(p.c.x, p.c.y, p.c.z, c);
                BlockPos q = BlockPos.containing(c.x, c.y, c.z);
                if (q.distSqr(at) <= radius * radius && (best == null || q.distSqr(at) < best.distSqr(at))) best = q;
            }
        }
        return best;
    }

    // ---------- видно й чути ----------

    private static void ash(ServerLevel level, Vector3d c, boolean leaf) {
        level.sendParticles(ParticleTypes.LARGE_SMOKE, c.x, c.y, c.z, leaf ? 1 : 14, 0.3, 0.3, 0.3, 0.01);
        level.sendParticles(ParticleTypes.ASH, c.x, c.y, c.z, leaf ? 3 : 40, 0.4, 0.4, 0.4, 0.02);
        if (!leaf) {
            level.sendParticles(ParticleTypes.LAVA, c.x, c.y, c.z, 5, 0.3, 0.2, 0.3, 0);
            level.playSound(null, BlockPos.containing(c.x, c.y, c.z), com.gigongibus.hungrycows.ModSounds.CRACK.get(), SoundSource.BLOCKS, 0.8F, 0.8F);
        }
    }

    private static void hiss(ServerLevel level, double x, double y, double z) {
        level.sendParticles(ParticleTypes.CLOUD, x, y, z, 3, 0.25, 0.1, 0.25, 0.02);
        if (level.random.nextInt(3) == 0) level.playSound(null, BlockPos.containing(x, y, z), SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.5F, 2.2F);
    }

    /** Полум'я світить: невидимі блоки світла над тим, що горить, рідко розставлені */
    private static void lights(ServerLevel level, WoodBodyEntity e, List<Integer> lit) {
        Lights l = Lights.get(level);
        List<BlockPos> put = new ArrayList<>();
        Vector3d c = new Vector3d();
        for (int i : lit) {
            Part p = e.body.parts.get(i);
            if (p.gone || !p.lit() || put.size() >= LIGHTS) continue;
            e.body.toWorld(p.c.x, p.c.y, p.c.z, c);
            BlockPos at = BlockPos.containing(c.x, c.y + 0.9, c.z);
            boolean near = false;
            for (BlockPos o : put) near |= o.distManhattan(at) < 4;
            if (!near && l.light(level, at)) put.add(at);
        }
    }

    /** Де зараз наше світло й до якого часу. Зберігається: вийшов зі світу посеред пожежі — світло не лишиться назавжди */
    static final class Lights extends SavedData {
        private final it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap until = new it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap();

        private final it.unimi.dsi.fastutil.longs.LongOpenHashSet fires = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();   // де щойно був вогонь
        private long firesAt;

        void remember(ServerLevel level, long p) {
            if (level.getGameTime() - firesAt > 1) fires.clear();
            firesAt = level.getGameTime();
            fires.add(p);
        }

        boolean was(ServerLevel level, long p) { return !fires.isEmpty() && level.getGameTime() - firesAt <= 1 && fires.contains(p); }

        static Lights get(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(Lights::load, Lights::new, com.gigongibus.hungrycows.HungryCowsMod.MODID + "_fire_lights");
        }

        static Lights load(CompoundTag t) {
            Lights l = new Lights();
            for (long p : t.getLongArray("P")) l.until.put(p, 0);
            return l;
        }

        @Override
        public CompoundTag save(CompoundTag t) {
            t.putLongArray("P", until.keySet().toLongArray());
            return t;
        }

        boolean light(ServerLevel level, BlockPos p) {
            BlockState s = level.getBlockState(p);
            boolean ours = s.is(Blocks.LIGHT) && until.containsKey(p.asLong());
            if (!ours && !s.isAir()) return false;
            if (!ours) {
                level.setBlock(p, Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, LIGHT), 2);
                setDirty();
            }
            until.put(p.asLong(), level.getGameTime() + LIGHT_TICKS);
            return true;
        }

        void sweep(ServerLevel level) {
            if (until.isEmpty()) return;
            long now = level.getGameTime();
            until.long2LongEntrySet().removeIf(en -> {
                BlockPos p = BlockPos.of(en.getLongKey());
                if (en.getLongValue() >= now || !level.isLoaded(p)) return false;
                if (level.getBlockState(p).is(Blocks.LIGHT)) level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
                setDirty();
                return true;
            });
        }
    }
}
