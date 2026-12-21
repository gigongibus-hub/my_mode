package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.CowHome;
import com.gigongibus.hungrycows.HungryCow;
import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModEntities;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;

/**
 * Тест сну в хліві (Forge GameTest), окрема партія "sleep".
 * Майданчик: data/hungrycows/structures/barn.nbt — камінь 17×17, скляна огорожа 2 бл.; хлів 7×7 з дощок
 * (усередині 5×5, дах, відкритий вхід 3×3 без дверей, як у будинках Fij).
 *
 * Механіка не змінюється: тест ставить 3 корови надворі, дає їм день, щоб знайти дім (як у звичайній грі),
 * потім ставить ніч і чекає, поки всі зайдуть у хлів і заснуть.
 * Провал = котрась корова не встигла: шкала сну дійшла до 100, а вона ще надворі (тоді засинає, де є), або час вийшов.
 * Усі числа зібрані на початку файлу.
 */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowSleepTests {
    private static final org.slf4j.Logger LOG = LogUtils.getLogger();

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    private static final String BARN = "barn";
    private static final String BATCH = "sleep";
    private static final long NOON = 6000;
    private static final long NIGHT = 13000;                 // ніч: шкала сну +2 кожні 2 с (100 за ~100 с)
    private static final int DAY_TICKS = 60 * 20;           // день, щоб корови знайшли дім
    private static final int NIGHT_TICKS = 150 * 20;         // ніч: на дорогу й сон щонайбільше 2,5 хв
    private static final int TIMEOUT = DAY_TICKS + NIGHT_TICKS + 100;
    // корови надворі, на захід від входу (координати тесту: y=1 — підлога, y=2 — над нею)
    private static final List<BlockPos> COWS = List.of(new BlockPos(2, 2, 6), new BlockPos(2, 2, 8), new BlockPos(2, 2, 10));

    // Прибрати після тесту хлів і огорожу: споруди тестів лишаються у світі, а наступна партія ставить свої майданчики на
    // тому самому місці — залишки даху робили з них «хлів» для чужих корів
    private static void clearBuilding(GameTestHelper h, int size, int x0, int x1, int z0, int z1, int top) {
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = 2; y <= top; y++) h.setBlock(new BlockPos(x, y, z), net.minecraft.world.level.block.Blocks.AIR);
            }
        }
        for (int i = 0; i < size; i++) {
            for (int y = 2; y <= 3; y++) {
                h.setBlock(new BlockPos(i, y, 0), net.minecraft.world.level.block.Blocks.AIR);
                h.setBlock(new BlockPos(i, y, size - 1), net.minecraft.world.level.block.Blocks.AIR);
                h.setBlock(new BlockPos(0, y, i), net.minecraft.world.level.block.Blocks.AIR);
                h.setBlock(new BlockPos(size - 1, y, i), net.minecraft.world.level.block.Blocks.AIR);
            }
        }
    }

    private static void clearBarn(GameTestHelper h, boolean big) {
        if (big) clearBuilding(h, 81, 32, 48, 32, 48, 12);
        else clearBuilding(h, 17, 9, 15, 5, 11, 5);
    }

    private static boolean inBarn(GameTestHelper h, HungryCow cow) {
        // під дахом (перевірка 20.12: «бали укриття» посеред великого хліва — 0, бо стіни далі 6 бл., і корову, що спала посередині,
        // тест рахував «надворі»)
        return CowHome.hasRoof(h.getLevel(), cow.blockPosition()) || CowHome.shelterScore(h.getLevel(), cow.blockPosition()) > 0;
    }

    private static String state(GameTestHelper h, HungryCow cow) {
        BlockPos home = cow.home.home();
        BlockPos ent = cow.home.entrance();
        return String.format("%s: %s, спить %s, сон %d, дім %s (бали %d) вхід %s, [%s]", cow.family.name,
                inBarn(h, cow) ? "у хліві" : "надворі", cow.sleeping ? "так" : "ні", Math.round(cow.sleep.sleepiness),
                home == null ? "немає" : home.toShortString(), cow.home.homeScore(), ent == null ? "невідомий" : ent.toShortString(),
                cow.getCustomName() == null ? "" : cow.getCustomName().getString());
    }

    // Нічлігом у хліві: 3 корови надворі вдень знаходять хлів, а вночі всі заходять і засинають
    @GameTest(template = BARN, batch = BATCH, timeoutTicks = TIMEOUT)
    public static void cowsSleepInBarn(GameTestHelper h) {
        sleepTest(h, COWS, "cowsSleepInBarn", false);
    }

    // Великий хлів (bigbarn.nbt: майданчик 81×81, щоб сусідні тести були далі 32 блоків; хлів посередині, усередині 15×15,
    // стеля на висоті 10 блоків, вхід 3×3 на заході): дах високо, стіни далеко
    private static final String BIG_BARN = "bigbarn";
    private static final List<BlockPos> BIG_COWS = List.of(new BlockPos(24, 2, 37), new BlockPos(24, 2, 40), new BlockPos(24, 2, 43));

    // Одна корова: без тисняви — видно, чи б'ється об стіни сама (Fij: «і так, і так буває»)
    @GameTest(template = BARN, batch = "sleep_alone", timeoutTicks = TIMEOUT)
    public static void cowSleepsInBarnAlone(GameTestHelper h) {
        sleepTest(h, List.of(COWS.get(1)), "cowSleepsInBarnAlone", false);
    }

    // Черга у вузькому проході (Fij: «встали в лінію і штовхають одна одну»): удень корови знаходять хлів, уночі стоять
    // в одну лінію в проході завширшки 1 блок, що веде до входу. Обійти одна одну не можуть — черга не має заклинити.
    private static final int CORRIDOR_Z = 8;                       // прохід уздовж z=8 до входу (вхід хліва x=9, z 7..9)
    private static final int[] CORRIDOR_COWS_X = { 1, 3, 5, 7 };
    private static final int CORRIDOR_NIGHT_TICKS = 120 * 20;      // усі мають заснути в хліві за 2 хв ночі

    @GameTest(template = BARN, batch = "sleep_corridor", timeoutTicks = DAY_TICKS + CORRIDOR_NIGHT_TICKS + 200)
    public static void cowsQueueInNarrowCorridor(GameTestHelper h) {
        h.getLevel().setDayTime(NOON);
        TestWorld.calm(h);
        List<HungryCow> cows = new java.util.ArrayList<>();
        for (int i = 0; i < CORRIDOR_COWS_X.length; i++) {
            HungryCow c = TestWorld.cow(h, COWS.get(i % COWS.size()));
            c.setAge(0);
            cows.add(c);
        }
        int[] nightStart = { -1 };
        int[] waited = new int[cows.size()];
        int[] waitStarts = new int[cows.size()];
        boolean[] was = new boolean[cows.size()];
        int[] asleep = new int[cows.size()];
        java.util.Arrays.fill(asleep, -1);
        h.onEachTick(() -> {
            if (nightStart[0] < 0) return;
            for (int i = 0; i < cows.size(); i++) {
                HungryCow c = cows.get(i);
                if (c.gate.waiting) waited[i]++;
                if (c.gate.waiting && !was[i]) waitStarts[i]++;
                was[i] = c.gate.waiting;
                if (asleep[i] < 0 && inBarn(h, c) && c.sleeping) asleep[i] = (int) h.getTick() - nightStart[0];
                // стан кожні 5 с ночі, поки не заснула в хліві (щоб знати, чому застрягла)
                if (asleep[i] < 0 && (h.getTick() - nightStart[0]) % 100 == 50) {
                    net.minecraft.world.phys.Vec3 o = h.absoluteVec(net.minecraft.world.phys.Vec3.ZERO);
                    net.minecraft.world.level.pathfinder.Path pp = c.getNavigation().getPath();
                    BlockPos gd = c.gate.door();
                    LOG.info("[тест] коридор, ніч {} с: {} ({}, {}) черга {} вхід {} | шлях {} | {} | {}", (h.getTick() - nightStart[0]) / 20,
                            c.family.name, String.format("%.1f", c.getX() - o.x), String.format("%.1f", c.getZ() - o.z), c.gate.waiting,
                            gd == null ? "-" : gd.subtract(h.absolutePos(BlockPos.ZERO)).toShortString(),
                            pp == null ? "немає" : pp.getNextNodeIndex() + "/" + pp.getNodeCount() + (pp.isDone() ? " готово" : ""),
                            c.goalSelector.getRunningGoals().map(g -> g.getGoal().getClass().getSimpleName()).collect(java.util.stream.Collectors.joining(",")),
                            state(h, c));
                }
            }
        });
        Runnable clear = () -> {
            cows.forEach(net.minecraft.world.entity.Entity::discard);
            for (int x = 0; x <= 8; x++) {
                for (int y = 2; y <= 3; y++) {
                    for (int z = CORRIDOR_Z - 1; z <= CORRIDOR_Z + 1; z += 2) h.setBlock(new BlockPos(x, y, z), net.minecraft.world.level.block.Blocks.AIR);
                }
            }
            clearBarn(h, false);
        };
        h.startSequence()
                .thenIdle(DAY_TICKS)
                .thenExecute(() -> {
                    // прохід 1 блок: скло з боків (z=7 і z=9) від краю майданчика до хліва
                    for (int x = 0; x <= 8; x++) {
                        for (int y = 2; y <= 3; y++) {
                            h.setBlock(new BlockPos(x, y, CORRIDOR_Z - 1), net.minecraft.world.level.block.Blocks.GLASS);
                            h.setBlock(new BlockPos(x, y, CORRIDOR_Z + 1), net.minecraft.world.level.block.Blocks.GLASS);
                        }
                    }
                    h.setBlock(new BlockPos(0, 2, CORRIDOR_Z), net.minecraft.world.level.block.Blocks.GLASS);
                    h.setBlock(new BlockPos(0, 3, CORRIDOR_Z), net.minecraft.world.level.block.Blocks.GLASS);
                    for (int i = 0; i < cows.size(); i++) {
                        net.minecraft.world.phys.Vec3 v = h.absoluteVec(net.minecraft.world.phys.Vec3.atBottomCenterOf(new BlockPos(CORRIDOR_COWS_X[i], 2, CORRIDOR_Z)));
                        cows.get(i).moveTo(v.x, v.y, v.z, 0, 0);
                        cows.get(i).getNavigation().stop();
                    }
                    for (HungryCow c : cows) LOG.info("[тест] cowsQueueInNarrowCorridor, кінець дня: {}", state(h, c));
                    h.getLevel().setDayTime(NIGHT);
                    nightStart[0] = (int) h.getTick();
                })
                .thenWaitUntil(() -> {
                    for (HungryCow c : cows) h.assertTrue(inBarn(h, c) && c.sleeping, "ще не спить у хліві: " + state(h, c));
                })
                .thenExecute(() -> {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < cows.size(); i++) {
                        HungryCow c = cows.get(i);
                        sb.append(String.format("%s%s (домінантність %.0f, у проході %d-а): заснула на %.1f с, у черзі %.1f с, ставала в чергу %d раз; ",
                                c.family.name, c.herd.isLeader() ? " [ватажок]" : "", com.gigongibus.hungrycows.CowHerd.dominance(c), CORRIDOR_COWS_X.length - i,
                                asleep[i] / 20.0, waited[i] / 20.0, waitStarts[i]));
                    }
                    LOG.info("[тест] cowsQueueInNarrowCorridor: {}", sb);
                    clear.run();
                })
                .thenSucceed();
        h.runAfterDelay(DAY_TICKS + CORRIDOR_NIGHT_TICKS + 199, clear);
    }

    @GameTest(template = BIG_BARN, batch = "sleep_big", timeoutTicks = TIMEOUT)   // окрема партія: інакше корови бачать сусідній хлів
    public static void cowsSleepInBigBarn(GameTestHelper h) {
        sleepTest(h, BIG_COWS, "cowsSleepInBigBarn", true);
    }

    // Вихід на пасовище: 3 корови посеред ВЕЛИКОГО хліва (звідти прогулянкою випадково не вийдеш), усередині кавуни, день →
    // за 3 хв хоча б одна виходить надвір (рішення за характером, GoOutGoal)
    private static final List<BlockPos> IN_BARN = List.of(new BlockPos(42, 2, 38), new BlockPos(42, 2, 40), new BlockPos(42, 2, 42));
    private static final int PASTURE_TICKS = 3 * 60 * 20;
    private static final double FAR_FROM_BARN = 10;  // «пішла на пасовище» = щонайменше 10 блоків від стін хліва (не стоїть біля виходу)

    // Скільки блоків від корови до найближчої стіни хліва ззовні (0 — усередині чи впритул)
    private static double outsideBarn(GameTestHelper h, HungryCow c) {
        net.minecraft.world.phys.Vec3 a = h.absoluteVec(new net.minecraft.world.phys.Vec3(32, 0, 32));
        net.minecraft.world.phys.Vec3 b = h.absoluteVec(new net.minecraft.world.phys.Vec3(49, 0, 49));
        double minX = Math.min(a.x, b.x), maxX = Math.max(a.x, b.x), minZ = Math.min(a.z, b.z), maxZ = Math.max(a.z, b.z);
        double dx = Math.max(0, Math.max(minX - c.getX(), c.getX() - maxX));
        double dz = Math.max(0, Math.max(minZ - c.getZ(), c.getZ() - maxZ));
        return Math.sqrt(dx * dx + dz * dz);
    }

    // Раніше падав: дорога надвір у обхід стін довша за 32 блоки (FOLLOW_RANGE = найдовша дорога пошуку шляху). Тепер 64.
    @GameTest(template = BIG_BARN, batch = "pasture", timeoutTicks = PASTURE_TICKS + 100)
    public static void cowsGoOutToPasture(GameTestHelper h) {
        h.getLevel().setDayTime(NOON);
        TestWorld.calm(h);
        h.setBlock(new BlockPos(45, 2, 36), net.minecraft.world.level.block.Blocks.MELON);
        h.setBlock(new BlockPos(45, 2, 44), net.minecraft.world.level.block.Blocks.MELON);
        List<HungryCow> cows = IN_BARN.stream().map(p -> {
            HungryCow c = TestWorld.cow(h, p);
            c.setAge(0);
            return c;
        }).toList();
        int[] firstOut = new int[cows.size()];
        java.util.Arrays.fill(firstOut, -1);
        double[] farthest = new double[cows.size()];   // найдалі від хліва (блоків від стін зовні)
        int[] maxInDoor = { 0 };
        int[] doorAt = new int[cows.size()];
        java.util.Arrays.fill(doorAt, -1);
        int[] waited = new int[cows.size()];
        h.onEachTick(() -> {
            int inDoor = 0;
            for (int i = 0; i < cows.size(); i++) {
                HungryCow c = cows.get(i);
                BlockPos gd = c.gate.door();
                boolean in = c.gate.active() && gd != null && c.distanceToSqr(gd.getX() + 0.5, gd.getY(), gd.getZ() + 0.5)
                        <= com.gigongibus.hungrycows.CowGate.DOORWAY * com.gigongibus.hungrycows.CowGate.DOORWAY;
                if (in) inDoor++;
                if (in && doorAt[i] < 0) doorAt[i] = (int) h.getTick();
                if (c.gate.waiting) waited[i]++;
            }
            maxInDoor[0] = Math.max(maxInDoor[0], inDoor);
            for (int i = 0; i < cows.size(); i++) {
                HungryCow c = cows.get(i);
                if (firstOut[i] < 0 && !com.gigongibus.hungrycows.CowHome.hasRoof(h.getLevel(), c.blockPosition())) firstOut[i] = (int) h.getTick();
                farthest[i] = Math.max(farthest[i], outsideBarn(h, c));
            }
        });
        h.startSequence()
                .thenIdle(PASTURE_TICKS)
                .thenExecute(() -> {
                    int out = 0, far = 0;
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < cows.size(); i++) {
                        HungryCow c = cows.get(i);
                        if (firstOut[i] >= 0) out++;
                        if (farthest[i] >= FAR_FROM_BARN) far++;
                        sb.append(String.format("%s (активність %d, допитливість %d, полохливість %d): %s; ", c.family.name,
                                c.character.get(com.gigongibus.hungrycows.CowCharacter.Trait.ACTIVITY),
                                c.character.get(com.gigongibus.hungrycows.CowCharacter.Trait.CURIOSITY),
                                c.character.get(com.gigongibus.hungrycows.CowCharacter.Trait.FEARFULNESS),
                                firstOut[i] < 0 ? "лишилась у хліві" : String.format("вийшла на %.0f с, відійшла від хліва на %.0f бл.", firstOut[i] / 20.0, farthest[i])))
                                .append(String.format(" [мозок %s, цілі %s, голод %.0f, втома %.0f, страх %.0f, неспокій %.0f]; ",
                                        com.gigongibus.hungrycows.CowBrain.enabled ? c.brain.current().name() : "вимк",
                                        c.goalSelector.getRunningGoals().map(g -> g.getGoal().getClass().getSimpleName()).collect(java.util.stream.Collectors.joining(",")),
                                        (double) c.hunger, (double) c.fatigue, (double) c.fear, (double) c.barnUnrest));
                    }
                    LOG.info("[тест] cowsGoOutToPasture: вийшло {} з {}, відійшли на {}+ бл. — {}: {}", out, cows.size(), (int) FAR_FROM_BARN, far, sb);
                    StringBuilder q = new StringBuilder();
                    for (int i = 0; i < cows.size(); i++) {
                        HungryCow c = cows.get(i);
                        q.append(String.format("%s%s (домінантність %.0f): у прохід на %.1f с, у черзі %.1f с; ", c.family.name,
                                c.herd.isLeader() ? " [ватажок]" : "", com.gigongibus.hungrycows.CowHerd.dominance(c), doorAt[i] / 20.0, waited[i] / 20.0));
                    }
                    LOG.info("[тест] cowsGoOutToPasture: черга — найбільше в проході разом {}; {}", maxInDoor[0], q);
                    cows.forEach(net.minecraft.world.entity.Entity::discard);   // прибрати: інакше вони стають «стадом» для сусідніх тестів
                    clearBarn(h, true);
                    h.assertTrue(far >= 1, "за 3 хв жодна корова не відійшла від хліва на " + (int) FAR_FROM_BARN + "+ блоків: " + sb);
                })
                .thenSucceed();
        h.runAfterDelay(PASTURE_TICKS + 99, () -> { cows.forEach(net.minecraft.world.entity.Entity::discard); clearBarn(h, true); });
    }

    private static void sleepTest(GameTestHelper h, List<BlockPos> spawns, String name, boolean big) {
        h.getLevel().setDayTime(NOON);
        TestWorld.calm(h);
        List<HungryCow> cows = spawns.stream().map(p -> {
            HungryCow c = TestWorld.cow(h, p);
            c.setAge(0);
            return c;
        }).toList();
        int[] nightStart = { -1 };
        int[] arrived = new int[cows.size()];
        java.util.Arrays.fill(arrived, -1);
        int[] bumps = new int[cows.size()];          // скільки разів уперлася в блок (удар об стіну) дорогою
        boolean[] wasBump = new boolean[cows.size()];
        StringBuilder bumpLog = new StringBuilder();
        int[] maxInDoor = { 0 };                     // найбільше корів одночасно в проході (черга: має бути 1)
        int[] cowBumps = { 0 };                      // зіткнень між коровами (торкнулись, і хоч одна йшла)
        java.util.Set<Long> touching = new java.util.HashSet<>();
        int[] doorAt = new int[cows.size()];         // коли кожна вперше ступила в прохід
        java.util.Arrays.fill(doorAt, -1);
        int[] waitedTicks = new int[cows.size()];    // скільки стояла в черзі
        boolean[] escaped = new boolean[cows.size()];
        net.minecraft.world.phys.Vec3[] lastPos = new net.minecraft.world.phys.Vec3[cows.size()];
        int size = big ? 81 : 17;
        h.onEachTick(() -> {
            // вийшла за огорожу майданчика: записати, як (перевірка 20.12)
            net.minecraft.world.phys.Vec3 o0 = h.absoluteVec(net.minecraft.world.phys.Vec3.ZERO);
            for (int i = 0; i < cows.size(); i++) {
                HungryCow c = cows.get(i);
                double rx = c.getX() - o0.x, rz = c.getZ() - o0.z;
                double ry = c.getY() - o0.y;
                if (!escaped[i] && lastPos[i] != null && (ry > 3.7 || c.getY() - lastPos[i].y > 1.5)) {
                    escaped[i] = true;
                    LOG.info("[тест] {}: {} ЗЛЕТІЛА тік {} y {} (було {}) Δ {} фаза {} лежить {} новонар {} цілі {}", name, c.family.name, h.getTick(),
                            String.format("%.2f", ry), String.format("%.2f", lastPos[i].y - o0.y), c.getDeltaMovement(), c.ragdollPhase,
                            c.ragdoll != null, c.newbornVisual(),
                            c.goalSelector.getRunningGoals().map(g -> g.getGoal().getClass().getSimpleName()).collect(java.util.stream.Collectors.joining(",")));
                }
                if (!escaped[i] && (rx < 0.5 || rz < 0.5 || rx > size - 0.5 || rz > size - 0.5)) {
                    escaped[i] = true;
                    LOG.info("[тест] {}: {} ЗА ОГОРОЖЕЮ тік {} ({}, {}, y {}) було {} рух {} землі {} м'яке {} фаза {} верхи {} цілі {}", name, c.family.name, h.getTick(),
                            String.format("%.2f", rx), String.format("%.2f", rz), String.format("%.2f", c.getY() - o0.y),
                            lastPos[i] == null ? "-" : String.format("(%.2f, %.2f, y %.2f)", lastPos[i].x - o0.x, lastPos[i].z - o0.z, lastPos[i].y - o0.y),
                            c.getDeltaMovement(), c.onGround(), c.tickCount < c.ghostUntil, c.ragdollPhase, c.isPassenger(),
                            c.goalSelector.getRunningGoals().map(g -> g.getGoal().getClass().getSimpleName()).collect(java.util.stream.Collectors.joining(",")));
                }
                lastPos[i] = c.position();
            }
            if (nightStart[0] < 0) return;
            for (int i = 0; i < cows.size(); i++) {
                HungryCow c = cows.get(i);
                if (arrived[i] < 0 && inBarn(h, c) && c.sleeping) arrived[i] = (int) h.getTick() - nightStart[0];
                boolean bump = arrived[i] < 0 && c.horizontalCollision && !c.sleeping;
                if (bump && !wasBump[i]) {
                    bumps[i]++;
                    if (bumpLog.length() < 1500) {
                        net.minecraft.world.level.pathfinder.Path p = c.getNavigation().getPath();
                        bumpLog.append(String.format("%s т%d (%.2f %.2f) рух (%.2f %.2f) точка %s [%s]; ", c.family.name, h.getTick() - nightStart[0],
                                c.getX() - h.absoluteVec(net.minecraft.world.phys.Vec3.ZERO).x, c.getZ() - h.absoluteVec(net.minecraft.world.phys.Vec3.ZERO).z,
                                c.getDeltaMovement().x, c.getDeltaMovement().z,
                                p == null || p.isDone() ? "-" : p.getNextNodePos().subtract(h.absolutePos(BlockPos.ZERO)).toShortString(),
                                c.goalSelector.getRunningGoals().map(g -> g.getGoal().getClass().getSimpleName()).collect(java.util.stream.Collectors.joining(","))));
                    }
                }
                wasBump[i] = bump;
                BlockPos gd = c.gate.door();
                if (c.gate.active() && gd != null && c.distanceToSqr(gd.getX() + 0.5, gd.getY(), gd.getZ() + 0.5)
                        <= com.gigongibus.hungrycows.CowGate.DOORWAY * com.gigongibus.hungrycows.CowGate.DOORWAY && doorAt[i] < 0) {
                    doorAt[i] = (int) h.getTick() - nightStart[0];
                }
                if (c.gate.waiting) waitedTicks[i]++;
                // стан кожні 20 с ночі (у знімку при провалі часто вже день — його ставить наступна партія тестів)
                if ((h.getTick() - nightStart[0]) % 200 == 0 && h.getTick() - nightStart[0] >= 600 && arrived[i] < 0) {
                    net.minecraft.world.level.pathfinder.Path pp = c.getNavigation().getPath();
                    net.minecraft.world.phys.Vec3 o = h.absoluteVec(net.minecraft.world.phys.Vec3.ZERO);
                    LOG.info("[тест] {}, ніч {} с: на майданчику ({}, {}), тік {}: {} | шлях {}", name, (h.getTick() - nightStart[0]) / 20,
                            String.format("%.1f", c.getX() - o.x), String.format("%.1f", c.getZ() - o.z), c.tickCount, state(h, c),
                            pp == null ? "немає" : pp.getNextNodeIndex() + "/" + pp.getNodeCount() + (pp.isDone() ? " готово" : "")
                                    + (pp == null || pp.isDone() ? "" : String.format(" корова (%.2f %.2f %.2f) точка (%.2f %.2f %.2f) ширина %.2f, черга %s, швидкість %.3f",
                                    c.getX(), c.getY(), c.getZ(), pp.getNextEntityPos(c).x, pp.getNextEntityPos(c).y, pp.getNextEntityPos(c).z,
                                    c.getBbWidth(), c.gate.waiting, c.getDeltaMovement().horizontalDistance())));
                }
            }
            int inDoor = 0;
            for (HungryCow c : cows) {
                BlockPos gd = c.gate.door();
                if (c.gate.active() && gd != null && c.distanceToSqr(gd.getX() + 0.5, gd.getY(), gd.getZ() + 0.5)
                        <= com.gigongibus.hungrycows.CowGate.DOORWAY * com.gigongibus.hungrycows.CowGate.DOORWAY) inDoor++;
            }
            maxInDoor[0] = Math.max(maxInDoor[0], inDoor);
            for (int a = 0; a < cows.size(); a++) {
                for (int b = a + 1; b < cows.size(); b++) {
                    HungryCow ca = cows.get(a), cb = cows.get(b);
                    long key = a * 100L + b;
                    boolean moving = ca.getDeltaMovement().horizontalDistance() > 0.03 || cb.getDeltaMovement().horizontalDistance() > 0.03;
                    boolean touch = ca.getBoundingBox().inflate(0.05).intersects(cb.getBoundingBox()) && !ca.sleeping && !cb.sleeping;
                    if (touch && moving && touching.add(key)) cowBumps[0]++;
                    if (!touch) touching.remove(key);
                }
            }
        });
        h.startSequence()
                .thenIdle(DAY_TICKS)
                .thenExecute(() -> {
                    for (HungryCow c : cows) LOG.info("[тест] {}, кінець дня: {}", name, state(h, c));
                    h.getLevel().setDayTime(NIGHT);
                    nightStart[0] = (int) h.getTick();
                })
                .thenWaitUntil(() -> {
                    for (HungryCow c : cows) {
                        if (!c.isAlive()) h.fail("корова загинула: " + c.family.name + " (здоров'я " + c.getHealth() + ", зникла: " + c.getRemovalReason() + ") від "
                                + (c.getLastDamageSource() == null ? "?" : c.getLastDamageSource().getMsgId()
                                + (c.getLastDamageSource().getEntity() == null ? "" : " (" + c.getLastDamageSource().getEntity().getName().getString() + ")"))
                                + ", " + state(h, c));
                    }
                    for (HungryCow c : cows) {
                        h.assertTrue(inBarn(h, c) && c.sleeping, "ще не спить у хліві: " + state(h, c));
                    }
                })
                .thenExecute(() -> {
                    cows.forEach(net.minecraft.world.entity.Entity::discard);   // прибрати: інакше вони стають «стадом» для сусідніх тестів
                    clearBarn(h, big);
                    for (int i = 0; i < cows.size(); i++) {
                        LOG.info("[тест] {}: {} заснула в хліві через {} с ночі, ударів об стіну {} (розмір {})", name, cows.get(i).family.name,
                                String.format("%.1f", arrived[i] / 20.0), bumps[i], String.format("%.2f", cows.get(i).sizeScale()));
                    }
                    if (bumpLog.length() > 0) LOG.info("[тест] {}: удари: {}", name, bumpLog);
                    StringBuilder order = new StringBuilder();
                    for (int i = 0; i < cows.size(); i++) {
                        HungryCow c = cows.get(i);
                        order.append(String.format("%s%s (домінантність %.0f): у прохід на %.1f с, у черзі %.1f с; ", c.family.name,
                                c.herd.isLeader() ? " [ватажок]" : "", com.gigongibus.hungrycows.CowHerd.dominance(c),
                                doorAt[i] / 20.0, waitedTicks[i] / 20.0));
                    }
                    LOG.info("[тест] {}: черга — найбільше в проході разом {}; {}", name, maxInDoor[0], order);
                    LOG.info("[тест] {}: зіткнень між коровами вночі {}", name, cowBumps[0]);
                })
                .thenSucceed();
        // час вийшов: сказати, хто де (раніше прибирання корів тут виглядало як «корова загинула»), і прибрати
        h.runAfterDelay(TIMEOUT - 1, () -> {
            StringBuilder sb = new StringBuilder();
            for (HungryCow c : cows) sb.append(state(h, c)).append("; ");
            cows.forEach(net.minecraft.world.entity.Entity::discard);
            clearBarn(h, big);
            h.fail("час вийшов, не всі сплять у хліві: " + sb);
        });
    }
}
