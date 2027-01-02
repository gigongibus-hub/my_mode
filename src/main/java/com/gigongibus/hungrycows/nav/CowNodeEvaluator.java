package com.gigongibus.hungrycows.nav;

import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.core.Direction;

/**
 * Пошук шляху корови: те саме, що ванільний WalkNodeEvaluator, але клітинка біля стіни (стіна поруч чи навскіс,
 * на рівні ніг або голови) «дорожча». Тоді шлях іде серединою входу й на блок від стін, а не впритул — корова
 * завширшки майже з блок, і впритул до стіни найменше відхилення = удар об стіну (Fij: «б'ються в стіни»).
 * Де інакше не пройти (вхід завширшки 1 блок), шлях однаково знаходиться — просто трохи «дорожчий».
 */
public class CowNodeEvaluator extends WalkNodeEvaluator {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final float WALL_MALUS = 2.0F;   // «ціна» клітинки біля стіни (як 2 зайві блоки дороги)
    // СВОЯ РАМКА, КРОК 4 (Fij, 28.11): клітинка, де довге тіло корови не розвернеться (прохід в 1 блок, тісний кут), — ще дорожча:
    // дорога йде просторішими місцями, а тісними — лише коли інакше ніяк або обхід набагато довший (бик — так само, Fij «так, конечно»)
    public static final float TIGHT_MALUS = 4.0F;

    private final Long2BooleanOpenHashMap tight = new Long2BooleanOpenHashMap();

    private final Long2BooleanOpenHashMap nearWall = new Long2BooleanOpenHashMap();

    @Override
    public void prepare(PathNavigationRegion region, Mob mob) {
        super.prepare(region, mob);
        nearWall.clear();
        tight.clear();
        inWood.clear();
        double r = Math.max(16, mob.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.FOLLOW_RANGE));
        wood = com.gigongibus.hungrycows.phys.BodyCollision.near(mob.level(), mob.getBoundingBox().inflate(r, 16, r));
    }

    @Override
    public void done() {
        super.done();
        wood = java.util.List.of();
        inWood.clear();
        nearWall.clear();
        tight.clear();
    }

    // повалене дерево лежить косо й блоками не стає (Fij, 27.12) — корова обходить його, як стіну
    private java.util.List<com.gigongibus.hungrycows.phys.WoodBodyEntity> wood = java.util.List.of();
    private final Long2BooleanOpenHashMap inWood = new Long2BooleanOpenHashMap();

    private boolean inWood(int x, int y, int z) {
        if (wood.isEmpty()) return false;
        long key = BlockPos.asLong(x, y, z);
        if (inWood.containsKey(key)) return inWood.get(key);
        boolean in = com.gigongibus.hungrycows.phys.BodyCollision.blocks(wood, x, y, z);
        inWood.put(key, in);
        return in;
    }

    @Override
    protected Node findAcceptedNode(int x, int y, int z, int verticalDeltaLimit, double nodeFloorLevel, Direction direction,
                                    BlockPathTypes pathType) {
        if (inWood(x, y, z)) return null;
        Node node = super.findAcceptedNode(x, y, z, verticalDeltaLimit, nodeFloorLevel, direction, pathType);
        if (node != null && node.costMalus >= 0 && node.type == BlockPathTypes.WALKABLE && isNearWall(node.x, node.y, node.z)) {
            node.costMalus = Math.max(node.costMalus, WALL_MALUS);
            if (isTight(node.x, node.y, node.z)) node.costMalus = Math.max(node.costMalus, TIGHT_MALUS);
        }
        return node;
    }

    /** Чи тісно тут довгому тілу (не розвернеться) */
    public boolean isTight(int x, int y, int z) {
        if (!(this.mob instanceof com.gigongibus.hungrycows.HungryCow cow) || !com.gigongibus.hungrycows.CowBody.ENABLED) return false;
        long key = BlockPos.asLong(x, y, z);
        if (tight.containsKey(key)) return tight.get(key);
        boolean t = !com.gigongibus.hungrycows.CowBody.roomToTurn(this.level, cow, x + 0.5, y, z + 0.5);
        tight.put(key, t);
        return t;
    }

    // Чи є поруч (8 сусідніх клітинок) блок, у який не пройти, на рівні ніг або голови
    private boolean isNearWall(int x, int y, int z) {
        long key = BlockPos.asLong(x, y, z);
        if (nearWall.containsKey(key)) return nearWall.get(key);
        boolean wall = false;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        outer:
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                for (int dy = 0; dy <= 1; dy++) {
                    p.set(x + dx, y + dy, z + dz);
                    BlockState s = this.level.getBlockState(p);
                    if (!s.getCollisionShape(this.level, p).isEmpty()) {
                        // низенька перешкода під ногами (килим, півблок-сходинка) — не стіна
                        if (dy == 0 && s.getCollisionShape(this.level, p).max(Direction.Axis.Y) <= 0.5) continue;
                        wall = true;
                        break outer;
                    }
                }
            }
        }
        nearWall.put(key, wall);
        return wall;
    }
}
