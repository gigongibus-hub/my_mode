package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.fell.Felling;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.data.worldgen.features.TreeFeatures;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * ПОЛІГОН ХАТ (Fij, 31.12: «зробити десятки, а то й сотні домів з різних матеріалів, висоти і глибини стін»): велетень падає по черзі на
 * хати з різного матеріалу, товщини стін і висоти. Звичайно — коротка вибірка; повна — файл `run-gametest/town.txt`, у рядку:
 * дерево(spruce|dark) матеріал товщина висота [на скільки далі від дерева]; «стіна» в кінці — не хата, а окрема стіна завдовжки 11. Результати — у журналі «[тест] хата …».
 */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowTownTests {
    private static final Logger LOG = LogUtils.getLogger();
    private static final int W = 10, WAIT = 260, LONE = 11;                       // хата W × W; стільки тіків чекати, поки все вляжеться

    private static final class Site {
        String line;
        BlockPos b, corner;
        int thick, high;
        boolean lone;                                                  // окрема стіна, не хата
        final Map<BlockPos, BlockState> walls = new HashMap<>(), roof = new HashMap<>();
        WoodBodyEntity tree;
        int age;
        float mass;
        long worst;
        double hit;                                                    // з якою швидкістю (бл./с) стовбур підійшов до верху стіни
        boolean met;

        double arm() { return Math.hypot(corner.getX() - b.getX(), high); }
    }

    private static String speed(Site s) { return String.format(java.util.Locale.ROOT, "%.1f", s.hit); }

    record Result(String line, double walls, double roof, double tilt, long worst) {}

    @GameTest(template = "arena", batch = "giant_town", timeoutTicks = 200000)
    public static void town(GameTestHelper h) throws Exception {
        Path file = Path.of("town.txt");
        boolean full = Files.exists(file);
        List<String> lines = new ArrayList<>(full ? Files.readAllLines(file) : List.of("spruce oak_planks 1 5", "spruce cobblestone 1 5", "spruce cobblestone 3 5",
                "spruce deepslate_bricks 3 5", "dark oak_planks 1 5", "dark stone_bricks 2 5",
                "spruce21 cobblestone 1 3 10 стіна", "spruce21 cobblestone 2 6 10 стіна", "spruce21 cobblestone 3 3 10 стіна",
                "spruce13 cobblestone 3 6 4 стіна", "spruce10s cobblestone 1 3 7 стіна"));
        lines.removeIf(String::isBlank);
        // рядок «усі ДЕРЕВО ТОВЩИНА ВИСОТА ВІДСТАНЬ [частина ЧАСТИН]» — по хаті з КОЖНОГО блока гри, з якого можна скласти стіну
        for (String l : List.copyOf(lines)) if (l.startsWith("усі ")) {
            String[] a = l.split(" ");
            lines.remove(l);
            int n = 0;
            for (Block m : net.minecraftforge.registries.ForgeRegistries.BLOCKS) {
                BlockState st = m.defaultBlockState();
                var id = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(m);
                if (!id.getNamespace().equals("minecraft") || m.asItem() == net.minecraft.world.item.Items.AIR || st.getCollisionShape(h.getLevel(), BlockPos.ZERO).isEmpty() || st.getDestroySpeed(h.getLevel(), BlockPos.ZERO) < 0
                        || st.is(BlockTags.LEAVES) || id.getPath().matches("(white|orange|magenta|light_blue|yellow|lime|pink|gray|light_gray|cyan|purple|blue|green|brown|black)_.*(wool|carpet|terracotta|concrete|powder|glass|pane|bed|candle|box)")
                        || !st.isCollisionShapeFullBlock(h.getLevel(), BlockPos.ZERO) && !id.getPath().matches(".*(stairs|slab|_wall|_fence|bars|pane)") || id.getPath().startsWith("infested")) continue;
                if (a.length > 6 && n++ % Integer.parseInt(a[6]) != Integer.parseInt(a[5])) continue;
                lines.add(a[1] + " " + id.getPath() + " " + a[2] + " " + a[3] + " " + a[4]);
            }
        }
        ServerLevel lvl = h.getLevel();
        com.gigongibus.hungrycows.Wind.set(lvl, 0, true);      // штиль: з випадковим вітром та сама хата губить 7–16% стін
        List<BlockPos> floor = new ArrayList<>();
        List<Result> out = new ArrayList<>();
        Site[] now = { null };
        long[] tick = { System.nanoTime() };
        h.onEachTick(() -> {
            long t = System.nanoTime();
            if (now[0] != null) {
                Site s = now[0];
                if (s.age++ > 3) s.worst = Math.max(s.worst, (t - tick[0]) / 1000000);
                tick[0] = t;
                if (s.lone && s.tree != null && !s.met) {
                    s.met = gone(lvl, s.walls) > 0 || s.age > 20 && s.tree.body.w.length() < 0.6 * s.hit / s.arm();
                    if (!s.met) s.hit = Math.max(s.hit, s.tree.body.w.length() * s.arm());
                }
                boolean calm = s.tree == null || s.tree.isRemoved() || s.tree.body.asleep;
                if (s.age < 60 || s.age < WAIT && !(calm && s.age > 120)) return;
                Result r = measure(lvl, s);
                out.add(r);
                if (s.lone) LOG.info("[тест] хата-стіна {} | маса {} швидкість {} z {} нахил {} зникло блоків {} з {} ряди вздовж стіни: {}", r.line, Math.round(s.mass), speed(s), s.tree == null ? 0 : String.format("%.2f", s.tree.getBoundingBox().getCenter().z - s.corner.getZ()), Math.round(r.tilt), Math.round(r.walls * s.walls.size()), s.walls.size(), rows(lvl, s));
                LOG.info("[тест] хата {} | маса {} стіни {}% дах {}% нахил {} тік {} мс", r.line, Math.round(s.mass), Math.round(r.walls * 100), Math.round(r.roof * 100), Math.round(r.tilt), r.worst);
                clean(lvl, s.b);
                now[0] = null;
                return;
            }
            tick[0] = t;
            if (out.size() < lines.size()) { now[0] = build(h, lines.get(out.size()), floor); return; }
            floor.forEach(q -> lvl.setBlock(q, Blocks.AIR.defaultBlockState(), 2));
            if (!full) {
                Map<String, Result> by = new HashMap<>();
                out.forEach(r -> by.put(r.line, r));
                Result wood = by.get("spruce oak_planks 1 5"), thin = by.get("spruce cobblestone 1 5"), thick = by.get("spruce cobblestone 3 5"), hard = by.get("spruce deepslate_bricks 3 5");
                h.assertTrue(wood.walls > 0.08 && wood.tilt > 80 && wood.walls < 0.8, "дошки: " + wood);
                // окремі стіни з кругляку (таблиця Fij, 31.12): 1 × 3 — пролом до землі, 2 × 6 і 3 × 3 — низ лишається
                double one = by.get("spruce21 cobblestone 1 3 10 стіна").walls * 33, two = by.get("spruce21 cobblestone 2 6 10 стіна").walls * 132, three = by.get("spruce21 cobblestone 3 3 10 стіна").walls * 99;
                h.assertTrue(one >= 5 && one <= 13 && two >= 8 && two <= 27 && three >= 1 && three <= 15, "стіни: " + one + " " + two + " " + three);
                // найменша велика смерека впритул не бере товстої високої стіни, звичайна — жодної
                h.assertTrue(by.get("spruce13 cobblestone 3 6 4 стіна").walls < 0.02 && by.get("spruce10s cobblestone 1 3 7 стіна").walls == 0, "мала смерека ламає");
                h.assertTrue((thin.walls > 0.02 && thin.roof > 0.15) && thin.walls < 0.5 && thick.walls < thin.walls && hard.walls <= thick.walls + 0.02 && hard.walls < 0.12, "камінь: " + thin + thick + hard);
            }
            h.succeed();
        });
    }

    private static Site build(GameTestHelper h, String line, List<BlockPos> floor) {
        ServerLevel lvl = h.getLevel();
        String[] a = line.trim().split("\\s+");
        boolean spruce = a[0].startsWith("spruce");
        Block m = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getValue(new net.minecraft.resources.ResourceLocation(a[1]));
        int thick = Integer.parseInt(a[2]), high = Integer.parseInt(a[3]);
        Site s = new Site();
        s.line = line.trim();
        // spruce29 — велика смерека рівно з таким стовбуром, spruce8s — звичайна
        String size = a[0].replaceAll("[^0-9]", "");
        s.b = !size.isEmpty() ? HungryCowGiantTests.spruce(h, !a[0].endsWith("s"), Integer.parseInt(size), 5) : HungryCowGiantTests.grow(h, spruce ? TreeFeatures.MEGA_SPRUCE : TreeFeatures.DARK_OAK, 5);
        BlockPos b = s.b;
        for (int x = -10; x < 40; x++) for (int z = -16; z < 18; z++) {
            for (int y = 0; y < 4; y++) if (lvl.getBlockState(b.offset(x, y, z)).is(Blocks.GLASS)) lvl.setBlock(b.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
            BlockPos q = b.offset(x, -1, z);
            if (lvl.getBlockState(q).isAir()) { floor.add(q); lvl.setBlock(q, Blocks.STONE.defaultBlockState(), 2); }
        }
        int x0 = (!size.isEmpty() ? 0 : spruce ? 8 : 4) + (a.length > 4 ? Integer.parseInt(a[4]) : 0), z0 = -4;
        s.lone = a[a.length - 1].equals("стіна");
        s.thick = thick;
        s.high = high;
        s.corner = b.offset(x0, 0, z0);
        for (BlockPos q : BlockPos.betweenClosed(b.offset(x0, 0, z0), b.offset(x0 + W - 1, high, z0 + W - 1))) if (lvl.getBlockState(q).is(BlockTags.LEAVES)) lvl.setBlock(q, Blocks.AIR.defaultBlockState(), 18);
        if (s.lone) for (int x = 0; x < thick; x++) for (int z = 0; z < LONE; z++) for (int y = 0; y < high; y++) {
            lvl.setBlock(s.corner.offset(x, y, z), m.defaultBlockState(), 2);
            s.walls.put(s.corner.offset(x, y, z), m.defaultBlockState());
        }
        else for (int x = 0; x < W; x++) for (int z = 0; z < W; z++) for (int y = 0; y <= high; y++) {
            int edge = Math.min(Math.min(x, W - 1 - x), Math.min(z, W - 1 - z));
            boolean roof = y == high, wall = edge < thick;
            if (!roof && !wall && !(y % 4 == 3 && y < high - 1)) continue;                    // кожні 4 блоки — дерев'яний поверх
            BlockState st = roof || wall ? m.defaultBlockState() : Blocks.OAK_PLANKS.defaultBlockState();
            if (!roof && wall && edge < thick && z >= thick && z < W - thick && x < thick && (z - thick) % 3 == 1 && y % 4 == 1) st = Blocks.GLASS.defaultBlockState();   // вікна в стіні до дерева
            BlockPos q = b.offset(x0 + x, y, z0 + z);
            lvl.setBlock(q, st, 2);
            if (roof) s.roof.put(q, st); else if (wall) s.walls.put(q, st);
        }
        s.tree = Felling.fellAt(lvl, b, Direction.EAST);
        s.mass = s.tree == null ? 0 : (float) s.tree.body.mass;
        return s;
    }

    /** Скільки блоків лишилось у кожному стовпчику стіни (найнижчий ряд товщини) */
    private static String rows(ServerLevel lvl, Site s) {
        StringBuilder out = new StringBuilder();
        for (int z = 0; z < LONE; z++) {
            int left = 0;
            for (int x = 0; x < s.thick; x++) for (int y = 0; y < s.high; y++) if (lvl.getBlockState(s.corner.offset(x, y, z)).is(s.walls.get(s.corner.offset(x, y, z)).getBlock())) left++;
            out.append(' ').append(left).append('/').append(s.thick * s.high);
        }
        return out.toString();
    }

    private static double gone(ServerLevel lvl, Map<BlockPos, BlockState> what) {
        int n = 0;
        for (var e : what.entrySet()) if (!lvl.getBlockState(e.getKey()).is(e.getValue().getBlock())) n++;
        return what.isEmpty() ? 0 : n / (double) what.size();
    }

    private static Result measure(ServerLevel lvl, Site s) {
        double tilt = s.tree == null ? 0 : Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, s.tree.body.rot.get(1, 1)))));
        return new Result(s.line, gone(lvl, s.walls), gone(lvl, s.roof), tilt, s.worst);
    }

    private static void clean(ServerLevel lvl, BlockPos b) {
        AABB all = new AABB(b).inflate(60);
        lvl.getEntitiesOfClass(Entity.class, all, e -> e instanceof WoodBodyEntity || e instanceof ItemEntity || e instanceof FallingBlockEntity).forEach(Entity::discard);
        for (BlockPos q : BlockPos.betweenClosed(b.offset(-10, 0, -16), b.offset(40, 38, 18))) if (!lvl.getBlockState(q).isAir()) lvl.setBlock(q, Blocks.AIR.defaultBlockState(), 18);
    }

    /** Fij (31.12): під деревом, що оперлось на стіну, саджанець не росте; прибрали дерево — росте; збоку — росте одразу */
    @GameTest(template = "arena", batch = "tree_under", timeoutTicks = 400)
    public static void nothingGrowsUnderTree(GameTestHelper h) {
        ServerLevel lvl = h.getLevel();
        BlockPos b = HungryCowGiantTests.grow(h, TreeFeatures.OAK, 1), wall = b.offset(4, 0, 0), under = b.offset(2, 0, 0), aside = b.offset(-3, 0, 5);
        for (int z = -2; z <= 2; z++) for (int y = 0; y < 3; y++) lvl.setBlock(wall.offset(0, y, z), Blocks.BRICKS.defaultBlockState(), 2);
        WoodBodyEntity tree = Felling.fellAt(lvl, b, Direction.EAST);
        h.runAfterDelay(220, () -> {
            for (BlockPos q : List.of(under, aside)) {
                for (int y = 0; y < 14; y++) for (int x = -1; x < 2; x++) for (int z = -1; z < 2; z++) if (lvl.getBlockState(q.offset(x, y, z)).is(BlockTags.LEAVES)) lvl.setBlock(q.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
                lvl.setBlock(q.below(), Blocks.DIRT.defaultBlockState(), 2);
                lvl.setBlock(q, Blocks.OAK_SAPLING.defaultBlockState(), 2);
            }
            double tilt = Math.toDegrees(Math.acos(tree.body.rot.get(1, 1)));
            boolean a = tries(lvl, under), c = tries(lvl, aside);
            bodiesOff(lvl, b);
            boolean later = tries(lvl, under);
            String msg = String.format("нахил %.0f: під деревом виросло %s, збоку %s, коли прибрали %s", tilt, a, c, later);
            LOG.info("[тест] nothingGrowsUnderTree: {}", msg);
            clean(lvl, b);
            h.assertTrue(tilt > 20 && !a && c && later, msg);
            h.succeed();
        });
    }

    private static void bodiesOff(ServerLevel lvl, BlockPos b) { HungryCowGiantTests.bodies(lvl, b).forEach(WoodBodyEntity::discard); }

    private static boolean tries(ServerLevel lvl, BlockPos q) {
        for (int i = 0; i < 40; i++) {
            BlockState s = lvl.getBlockState(q);
            if (!(s.getBlock() instanceof net.minecraft.world.level.block.SaplingBlock sap)) return true;
            sap.advanceTree(lvl, q, s.setValue(net.minecraft.world.level.block.SaplingBlock.STAGE, 1), lvl.random);
        }
        return !(lvl.getBlockState(q).getBlock() instanceof net.minecraft.world.level.block.SaplingBlock);
    }
}
