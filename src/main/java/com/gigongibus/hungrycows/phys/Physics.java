package com.gigongibus.hungrycows.phys;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.weight.WetLogs;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.joml.Vector3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Реєстрація фізичних тіл і події світу: крок фізики щотіку, удар по поваленій колоді, зламана опора */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID)
public final class Physics {
    private Physics() {
    }

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final int WAKE_LEAF_STEPS = 2;     // разом з колодами прокидається листя до 2 кроків від них
    public static final int WAKE_MAX = 300;

    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, HungryCowsMod.MODID);
    public static final RegistryObject<EntityType<WoodBodyEntity>> WOOD_BODY = ENTITIES.register("wood_body", () ->
            EntityType.Builder.<WoodBodyEntity>of(WoodBodyEntity::new, MobCategory.MISC).sized(0.5F, 0.5F)
                    .clientTrackingRange(10).updateInterval(1).fireImmune().build("wood_body"));

    public static void register(IEventBus bus) {
        ENTITIES.register(bus);
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent e) {
        if (e.phase == TickEvent.Phase.END && e.level instanceof ServerLevel level) {
            Burning.tick(level, PhysicsWorld.of(level).bodies());
            PhysicsWorld.of(level).tick();
        }
    }

    /** Зламали блок — тіла, що на ньому лежали, прокидаються; повалені колоди над ним — знову фізичні */
    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent e) {
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        PhysicsWorld.of(level).wakeNear(e.getPos());
        boolean lying = FallenLogs.get(level).isFallen(level, e.getPos());
        FallenLogs.get(level).unmark(e.getPos());
        // у творчому повалене дерево просто розбирають по блоку — решта лежить, як лежала (Fij, 25.12)
        if (lying && e.getPlayer() != null && e.getPlayer().getAbilities().instabuild) return;
        BlockPos pos = e.getPos().immutable(), up = pos.above();
        // зламали колоду (чи зарубку) під деревом — дерево над нею падає (Fij, 21.11: «зламав нижній — дерево не падає»)
        boolean trunk = com.gigongibus.hungrycows.fell.TreeShape.woodOf(e.getState()) != null || e.getState().is(com.gigongibus.hungrycows.fell.Felling.FELLING_CUT.get());
        Vec3 from = e.getPlayer() != null ? e.getPlayer().position() : Vec3.atCenterOf(pos);
        // наступного тіку: подія ламання — ДО того, як блок зникає (`execute` на потоці сервера виконується одразу)
        level.getServer().tell(new net.minecraft.server.TickTask(level.getServer().getTickCount() + 1, () -> {
            if (!level.hasChunkAt(pos)) return;
            if (level.getBlockState(pos).isAir()) WetLogs.take(level, pos);           // нове дерево на цьому місці — знову свіже
            // спершу повалений стовбур: під ним могла стояти й поставлена колода (раніше він тоді лишався висіти)
            if (FallenLogs.get(level).isFallen(level, up)) {
                if (!level.getBlockState(pos).isFaceSturdy(level, pos, Direction.UP)) wake(level, up, new Vec3(0, 0, 0), Vec3.atCenterOf(up));
            } else if (trunk && level.getBlockState(pos).isAir() && com.gigongibus.hungrycows.fell.TreeShape.woodAt(level, up) != null
                    && !com.gigongibus.hungrycows.fell.Felling.held(level, pos))
                com.gigongibus.hungrycows.fell.Felling.collapse(level, pos, Vec3.atCenterOf(pos).subtract(from));
        }));
    }

    /** Блок зник чи став водою — застигле дерево, що на нього спиралось, прокидається (`PhysicsWorld.changedNear`) */
    @SubscribeEvent
    public static void onNeighbour(BlockEvent.NeighborNotifyEvent e) {
        if (e.getLevel() instanceof ServerLevel level && PhysicsWorld.exists(level) && !PhysicsWorld.of(level).bodies().isEmpty()
                && e.getState().getCollisionShape(level, e.getPos()).isEmpty()) PhysicsWorld.of(level).changedNear(e.getPos());
    }

    /** ЛКМ без сокири по колоді поваленого дерева — стовбур ледь зсувається від удару (Fij, 27.12; `Trunk.nudge`) */
    @SubscribeEvent
    public static void onLeftClick(PlayerInteractEvent.LeftClickBlock e) {
        if (!(e.getLevel() instanceof ServerLevel level) || e.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        Player p = e.getEntity();
        if (Chopping.holdsAxe(p) && !p.isShiftKeyDown()) return;          // сокирою — рубати
        if (p.getAbilities().instabuild) return;                          // у творчому — ламається, як простий блок (Fij, 25.12)
        if (!FallenLogs.get(level).isFallen(level, e.getPos())) return;
        e.setCanceled(true);
        Vec3 look = p.getLookAngle();
        var hit = p.pick(Trunk.REACH + 1, 1, false);
        Vec3 at = hit instanceof net.minecraft.world.phys.BlockHitResult bh && bh.getBlockPos().equals(e.getPos()) ? hit.getLocation() : Vec3.atCenterOf(e.getPos());
        WoodBodyEntity b = wake(level, e.getPos(), Vec3.ZERO, Vec3.atCenterOf(e.getPos()));
        if (b != null) Trunk.nudge(level, b, at, look, p.isSprinting() ? 1.5 : 1);
    }

    /** Лежача дубова колода з len блоків уздовж x, повернута на angle° довкола свого центру (команда для перевірки) */
    public static WoodBodyEntity spawnLog(ServerLevel level, BlockPos pos, double angle, int len) {
        RigidBody b = new RigidBody();
        BlockState log = net.minecraft.world.level.block.Blocks.OAK_LOG.defaultBlockState().setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS, Direction.Axis.X);
        for (int i = 0; i < len; i++) b.parts.add(Part.log(log, new Vector3d(i, 0, 0), null));
        b.recompute();
        Vector3d mid = new Vector3d(pos.getX() + len / 2.0, pos.getY() + 0.5 + 0.01, pos.getZ() + 0.5);
        b.q.rotateY(Math.toRadians(angle));
        b.updateWorld();
        b.pos.set(mid).sub(b.rot.transform(new Vector3d(b.com)));
        WoodBodyEntity e = new WoodBodyEntity(level, b, WoodBodyEntity.TREE);
        level.addFreshEntity(e);
        return e;
    }

    /** Тіло з готових частин, рівно по клітинках від pos (тести) */
    public static WoodBodyEntity spawnParts(ServerLevel level, BlockPos pos, List<Part> parts) {
        RigidBody b = new RigidBody();
        b.parts.addAll(parts);
        b.recompute();
        b.updateWorld();
        b.pos.set(pos.getX(), pos.getY() + 0.01, pos.getZ()).add(b.com);
        WoodBodyEntity e = new WoodBodyEntity(level, b, WoodBodyEntity.TREE);
        level.addFreshEntity(e);
        return e;
    }

    /** Колоди поваленого дерева, з'єднані з pos, і листя біля них — знову одне фізичне тіло */
    public static WoodBodyEntity wake(ServerLevel level, BlockPos start, Vec3 impulse, Vec3 at) {
        WoodBodyEntity ent = raise(level, start);
        if (ent == null) return null;
        RigidBody b = ent.body;
        Vector3d cw = b.comWorld(new Vector3d());
        b.impulse(new Vector3d(impulse.x, impulse.y, impulse.z), new Vector3d(at.x, at.y, at.z), cw);
        level.playSound(null, start, SoundEvents.WOOD_HIT, SoundSource.BLOCKS, 1F, 0.6F);
        return ent;
    }

    /** …тихо й без поштовху; null — це не повалене дерево */
    static WoodBodyEntity raise(ServerLevel level, BlockPos start) {
        FallenLogs fallen = FallenLogs.get(level);
        if (!fallen.isFallen(level, start)) return null;
        List<BlockPos> logs = new ArrayList<>(), leaves = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> q = new ArrayDeque<>();
        q.add(start);
        seen.add(start);
        while (!q.isEmpty() && logs.size() < WAKE_MAX) {
            BlockPos p = q.poll();
            logs.add(p);
            for (BlockPos n : BlockPos.betweenClosed(p.offset(-1, -1, -1), p.offset(1, 1, 1))) {
                BlockPos c = n.immutable();
                if (seen.add(c) && fallen.isFallen(level, c)) q.add(c);
            }
        }
        ArrayDeque<long[]> lq = new ArrayDeque<>();
        for (BlockPos l : logs) lq.add(new long[]{ l.asLong(), 0 });
        while (!lq.isEmpty() && leaves.size() < WAKE_MAX * 4) {
            long[] e = lq.poll();
            if (e[1] >= WAKE_LEAF_STEPS) continue;
            for (Direction d : Direction.values()) {
                BlockPos n = BlockPos.of(e[0]).relative(d);
                if (seen.contains(n)) continue;
                BlockState s = level.getBlockState(n);
                if (!s.is(BlockTags.LEAVES) || s.getValue(LeavesBlock.PERSISTENT)) continue;
                // листя дерева, що стоїть поруч, — не наше (Fij, 24.12)
                if (com.gigongibus.hungrycows.fell.TreeShape.standingLeaf(level, n, c -> fallen.isFallen(level, c))) continue;
                seen.add(n);
                leaves.add(n);
                lq.add(new long[]{ n.asLong(), e[1] + 1 });
            }
        }
        // листя, якого без цих колод ніщо не тримає, — теж разом із ними, а не в повітрі (Fij, 25.12)
        leaves.addAll(com.gigongibus.hungrycows.fell.TreeShape.hanging(level, logs, new HashSet<>(leaves)));
        return lift(level, logs, leaves, start);
    }

    /** Тіло з цих колод, куп і листя (світ не міняється) */
    static RigidBody bodyOf(ServerLevel level, java.util.Collection<BlockPos> logs, List<BlockPos> leaves, BlockPos o) {
        RigidBody b = new RigidBody();
        for (BlockPos p : logs) {
            Vector3d at = new Vector3d(p.getX() - o.getX(), p.getY() - o.getY(), p.getZ() - o.getZ());
            if (level.getBlockEntity(p) instanceof com.gigongibus.hungrycows.chop.WoodPileBlockEntity pile) {
                pile.air();
                for (com.gigongibus.hungrycows.chop.WoodPiece w : pile.pieces()) b.parts.add(Part.piece(w, at));
            } else {
                Part log = Part.log(level.getBlockState(p), at, WetLogs.get(level, p));
                if (SnowOnWood.on(level, p)) log.snow = (byte) (1 << Direction.UP.ordinal());
                b.parts.add(log);
            }
        }
        for (BlockPos p : leaves) b.parts.add(Part.leaf(level.getBlockState(p), new Vector3d(p.getX() - o.getX(), p.getY() - o.getY(), p.getZ() - o.getZ())));
        b.pos.set(o.getX(), o.getY(), o.getZ());
        return b;
    }

    /**
     * Дерево зрушило — сніг, ліани й інше, що трималось на ньому, не висить у небі, а осипається (Fij, 27.12: «сніг чомусь залишається в
     * небі»). Листя прибирається тихо, без оновлення сусідів, тож гра сама цього не помічала.
     */
    public static void shedOver(ServerLevel level, java.util.Collection<BlockPos> gone) {
        int snow = 0;
        for (BlockPos p : gone) {
            if (!level.getBlockState(p).isAir()) continue;
            for (Direction d : Direction.values()) {
                BlockPos n = p.relative(d);
                BlockState s = level.getBlockState(n);
                if (s.isAir() || s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS) || !s.getFluidState().isEmpty()) continue;
                BlockState now = net.minecraft.world.level.block.Block.updateFromNeighbourShapes(s, level, n);
                if (now == s) continue;
                if (!(s.getBlock() instanceof net.minecraft.world.level.block.SnowLayerBlock)) { net.minecraft.world.level.block.Block.updateOrDestroy(s, now, level, n, 3); continue; }
                level.setBlock(n, now, 3);
                level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(net.minecraft.core.particles.ParticleTypes.BLOCK, s), n.getX() + 0.5, n.getY() + 0.1, n.getZ() + 0.5, 6, 0.4, 0.05, 0.4, 0.02);
                if (snow++ % 8 == 0) level.playSound(null, n, SoundEvents.SNOW_BREAK, SoundSource.BLOCKS, 0.8F, 0.7F);
            }
        }
    }

    /** Ці колоди, купи й листя зі світу — одним фізичним тілом, на тому самому місці */
    static WoodBodyEntity lift(ServerLevel level, List<BlockPos> logs, List<BlockPos> leaves, BlockPos o) {
        Burning.remember(level, logs);
        Burning.remember(level, leaves);
        FallenLogs fallen = FallenLogs.get(level);
        BlockState air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        List<BlockPos> piles = new ArrayList<>();
        for (BlockPos p : logs) if (level.getBlockEntity(p) instanceof com.gigongibus.hungrycows.chop.WoodPileBlockEntity) piles.add(p);
        RigidBody b = bodyOf(level, logs, leaves, o);
        for (BlockPos p : piles) {                                            // вода — разом із деревом
            var pile = (com.gigongibus.hungrycows.chop.WoodPileBlockEntity) level.getBlockEntity(p);
            for (var q : pile.pools) b.ponds.add(new com.gigongibus.hungrycows.chop.Ponds.Pond(new Vector3d(p.getX() - o.getX() + (com.gigongibus.hungrycows.chop.Basin.x(q.cell) + 0.5) / 16,
                    p.getY() - o.getY() + (com.gigongibus.hungrycows.chop.Basin.y(q.cell) + 0.5) / 16, p.getZ() - o.getZ() + (com.gigongibus.hungrycows.chop.Basin.z(q.cell) + 0.5) / 16), q.kind, q.litres));
            pile.pools.clear();
        }
        WholeLogs.join(b);
        boolean whole = false;
        for (Part p : b.parts) whole |= p.kind == Part.BLOCK && !p.leaf;
        b.recompute();
        for (BlockPos p : logs) if (!piles.contains(p) && SnowOnWood.on(level, p)) level.setBlock(p.above(), air, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);   // уже на тілі
        for (BlockPos p : leaves) level.setBlock(p, air, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        for (BlockPos p : piles) { fallen.unmark(p); level.setBlock(p, air, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE); }   // спершу купи: без опори вони розсипаються
        for (BlockPos p : logs) { fallen.unmark(p); WetLogs.take(level, p); if (!piles.contains(p)) level.setBlock(p, air, Block.UPDATE_ALL); }
        shedOver(level, leaves);
        shedOver(level, logs);
        WoodBodyEntity e = new WoodBodyEntity(level, b, whole ? WoodBodyEntity.TREE : WoodBodyEntity.PIECE);
        level.addFreshEntity(e);
        return e;
    }
}
