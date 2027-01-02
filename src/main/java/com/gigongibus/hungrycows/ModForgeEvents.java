package com.gigongibus.hungrycows;

import net.minecraft.world.item.ItemStack;
import net.minecraft.core.BlockPos;
import com.gigongibus.hungrycows.CowCharacter.Experience;
import com.mojang.logging.LogUtils;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.ZombifiedPiglin;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import java.lang.reflect.Field;

// Події гри (не завантаження мода): зомбі нападають на корів, корови лякаються вибухів
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public class ModForgeEvents {
    /** Світ закрився (вихід у меню, зміна виміру в гравця): забути все, що мод пам'ятав про нього. Перевірка 15.12: фізика дерев
     *  і слух корів тримали старий світ у пам'яті (WeakHashMap не відпускає, коли значення посилається на сам світ) —
     *  кожен перезахід у світ за одну сесію лишав у пам'яті ще один світ. */
    @SubscribeEvent
    public static void onLevelUnload(net.minecraftforge.event.level.LevelEvent.Unload e) {
        if (e.getLevel() instanceof net.minecraft.world.level.Level level) forgetLevel(level);
    }

    public static void forgetLevel(net.minecraft.world.level.Level level) {
        com.gigongibus.hungrycows.phys.PhysicsWorld.forget(level);
        com.gigongibus.hungrycows.phys.BodyCollision.forget(level);
        CowHearing.forget(level);
        CowSmell.forget(level);
        CowInfection.forget(level);
        CowHayBlock.forget(level);
        Wind.forget(level);
    }


    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final int TEST_LABOR_IN_SECONDS = 10;  // команда /hungrycows birth: через скільки секунд почнуться пологи
    public static final int ZOMBIE_TARGET_PRIORITY = 4;
    public static final boolean REMOVE_VANILLA_COWS = true;   // етап 10: ванільних корів прибрати повністю
    public static final int CALF_PRICE = 30;                  // теля у мандрівного торговця — 30 смарагдів
    public static final int CALF_TRADES = 1;                  // продає одне (рідкісна пропозиція)  // у зомбі: 2 гравець, 3 селянин і залізний голем, 4 корова, 5 черепаха

    // Список «на кого нападати» (Mob.targetSelector) закритий, тому беремо його через рефлексію.
    // "f_21346_" — внутрішня назва поля targetSelector у Forge 1.20.1. Якщо поле не знайдеться,
    // гра не впаде: зомбі просто не нападатимуть на корів, а в лозі буде попередження.
    private static Field targetSelectorField = null;
    private static boolean targetSelectorFailed = false;

    private static GoalSelector targetSelector(Mob mob) {
        if (targetSelectorFailed) return null;
        try {
            if (targetSelectorField == null) {
                targetSelectorField = ObfuscationReflectionHelper.findField(Mob.class, "f_21346_");
            }
            return (GoalSelector) targetSelectorField.get(mob);
        } catch (Exception e) {
            targetSelectorFailed = true;
            LogUtils.getLogger().warn("Hungry Cows: не вдалося дати зомбі ціль «корова»", e);
            return null;
        }
    }

    /** Заховане теля (Fij, 01.12: «злі моби справді не повинні їх бачити») — злий моб не бере його за ціль */
    @SubscribeEvent
    public static void onChangeTarget(net.minecraftforge.event.entity.living.LivingChangeTargetEvent event) {
        if (event.getNewTarget() instanceof HungryCow calf && calf.hiding && event.getEntity() instanceof net.minecraft.world.entity.monster.Enemy)
            event.setCanceled(true);
    }

    // Зомбі (і кадавр, утоплений, зомбі-селянин) полюють на корів. Зомбований піглін — ні: він не ворожий сам по собі.
    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        // етап 10: ванільних корів немає зовсім (не з'являються й зникають зі старих світів); грибні корови лишаються
        if (event.getEntity().getType() == net.minecraft.world.entity.EntityType.COW && REMOVE_VANILLA_COWS) {
            event.setCanceled(true);
            return;
        }
        if (event.getEntity() instanceof Zombie zombie && !(zombie instanceof ZombifiedPiglin)) {
            GoalSelector targets = targetSelector(zombie);
            if (targets != null) {
                targets.addGoal(ZOMBIE_TARGET_PRIORITY, new NearestAttackableTargetGoal<>(zombie, HungryCow.class, true));
            }
        }
        // павуки (і печерні) полюють на корів, як зомбі (Fij), але як і на гравців — лише в темряві (вдень не агресивні)
        if (event.getEntity() instanceof net.minecraft.world.entity.monster.Spider spider) {
            GoalSelector targets = targetSelector(spider);
            if (targets != null) {
                targets.addGoal(ZOMBIE_TARGET_PRIORITY, new NearestAttackableTargetGoal<>(spider, HungryCow.class, true) {
                    @Override
                    public boolean canUse() {
                        return spiderInDark(spider) && super.canUse();
                    }
                });
            }
        }
    }

    // Як у ванільного павука: яскравість місця менше 0,5 — темно, агресивний; на світлі (вдень) — ні
    public static final float SPIDER_DARK = 0.5F;
    public static final int SPIDER_CALM_CHANCE = 100;   // на світлі павук кидає корову з шансом 1/100 за тік (як гравця)

    public static boolean spiderInDark(net.minecraft.world.entity.monster.Spider spider) {
        return spider.getLightLevelDependentMagicValue() < SPIDER_DARK;
    }

    // павук на світлі потроху кидає корову (ванільний SpiderAttackGoal робить так з гравцем)
    @SubscribeEvent
    public static void onLivingTick(net.minecraftforge.event.entity.living.LivingEvent.LivingTickEvent event) {
        if (event.getEntity() instanceof net.minecraft.world.entity.monster.Spider spider && !spider.level().isClientSide
                && spider.getTarget() instanceof HungryCow && !spiderInDark(spider)
                && spider.getRandom().nextInt(SPIDER_CALM_CHANCE) == 0) {
            spider.setTarget(null);
        }
    }

    // Команди для тестів (потрібні права оператора / чити):
    //   /hungrycows birth single — вагітна самка, за 10 с пологи, одне теля
    //   /hungrycows birth twins  — те саме, але двійнята
    //   /hungrycows hay          — скрині з усіма видами сіна мода (стадії × стани × нитки), поруч із гравцем
    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("hungrycows")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("brain")
                        .then(Commands.literal("on").executes(c -> setBrain(c.getSource(), true)))
                        .then(Commands.literal("off").executes(c -> setBrain(c.getSource(), false))))
                .then(Commands.literal("path").executes(c -> pathTest(c.getSource())))
                .then(Commands.literal("old").executes(c -> spawnOld(c.getSource())))
                .then(Commands.literal("hungry").executes(c -> spawnFed(c.getSource(), HUNGRY_COW_HUNGER))
                        .then(Commands.argument("голод", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 100))
                                .executes(c -> spawnFed(c.getSource(), com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "голод")))))
                .then(Commands.literal("full").executes(c -> spawnFed(c.getSource(), 0)))
                // Fij (28.11): спрагла / перегріта корова, теля з матір'ю, стан корови під прицілом, змінити її стан
                .then(Commands.literal("thirsty").executes(c -> spawnWith(c.getSource(), "thirst", THIRSTY_COW))
                        .then(Commands.argument("спрага", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 100))
                                .executes(c -> spawnWith(c.getSource(), "thirst", com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "спрага")))))
                .then(Commands.literal("heat").executes(c -> spawnWith(c.getSource(), "heat", HOT_COW))
                        .then(Commands.argument("спека", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 100))
                                .executes(c -> spawnWith(c.getSource(), "heat", com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "спека")))))
                .then(Commands.literal("calf").executes(c -> spawnCalf(c.getSource(), 0))
                        // /hungrycows calf <доба 1–99> — теля вже такого віку (не новонароджене) з матір'ю, для перевірки етапів дитинства
                        .then(Commands.argument("доба", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 99))
                                .executes(c -> spawnCalf(c.getSource(), com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "доба")))
                                // /hungrycows calf <доба> reject — мати не приймає це теля (перевірка відкидання й привчання на повідку)
                                .then(Commands.literal("reject").executes(c -> spawnCalf(c.getSource(),
                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "доба"), true)))))
                .then(Commands.literal("blind").executes(c -> spawnBlind(c.getSource())))
                // падає тілом (Fij, 29.11): /hungrycows ragdoll [сила 1–10] — найближчу корову (до 16 бл.) штовхнути від гравця й збити з ніг
                .then(Commands.literal("wound").executes(c -> woundNearest(c.getSource(), false))
                        .then(Commands.literal("all").executes(c -> woundNearest(c.getSource(), true))))
                .then(Commands.literal("ragdoll").executes(c -> ragdollNearest(c.getSource(), 3))
                        .then(Commands.literal("pose").executes(c -> ragdollPose(c.getSource())))
                        .then(Commands.argument("сила", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 10))
                                .executes(c -> ragdollNearest(c.getSource(), com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "сила")))))
                .then(Commands.literal("info").executes(c -> cowInfo(c.getSource())))
                .then(Commands.literal("set")
                        .then(Commands.argument("що", com.mojang.brigadier.arguments.StringArgumentType.word())
                                .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(SET_FIELDS, b))
                                .then(Commands.argument("число", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 100))
                                        .executes(c -> setOnLooked(c.getSource(), com.mojang.brigadier.arguments.StringArgumentType.getString(c, "що"),
                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "число"))))))
                .then(Commands.literal("sick").executes(c -> spawnSick(c.getSource(), null))
                        // Fij (22.11): /hungrycows sick fmd|lsd — корова, що вже хворіє ящуром / вузликовою (без тихого часу)
                        .then(Commands.literal("fmd").executes(c -> spawnSick(c.getSource(), CowInfection.Kind.FMD)))
                        .then(Commands.literal("lsd").executes(c -> spawnSick(c.getSource(), CowInfection.Kind.LSD))))
                .then(Commands.literal("hay").executes(c -> hayChests(c.getSource())))
                // звалити дерево (Fij, падіння дуба): /hungrycows fell <де стовбур> <куди: north|south|east|west>
                .then(Commands.literal("fell").then(Commands.argument("де", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                        .then(Commands.argument("куди", com.mojang.brigadier.arguments.StringArgumentType.word())
                                .executes(c -> {
                                    var pos = net.minecraft.commands.arguments.coordinates.BlockPosArgument.getLoadedBlockPos(c, "де");
                                    var d = net.minecraft.core.Direction.byName(com.mojang.brigadier.arguments.StringArgumentType.getString(c, "куди"));
                                    if (d == null || d.getAxis().isVertical()) d = net.minecraft.core.Direction.EAST;
                                    boolean ok = com.gigongibus.hungrycows.fell.Felling.fellAt(c.getSource().getLevel(), pos, d) != null;
                                    c.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(ok ? "Дерево падає" : "Тут не дерево"), false);
                                    return ok ? 1 : 0;
                                }))))
                // сила сокири в руці (Fij, 31.12): /hungrycows axe <1–100>; без числа — показати
                .then(Commands.literal("hollow").executes(c -> giveHollow(c.getSource(), com.gigongibus.hungrycows.carve.ChiselItem.WALL))
                        .then(Commands.argument("стінка", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, com.gigongibus.hungrycows.carve.ChiselItem.WALL_MAX))
                                .executes(c -> giveHollow(c.getSource(), com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "стінка")))))
                .then(Commands.literal("axe").executes(c -> axeStrength(c.getSource(), 0))
                        .then(Commands.argument("сила", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, com.gigongibus.hungrycows.fell.Felling.STRENGTH_MAX))
                                .executes(c -> axeStrength(c.getSource(), com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "сила")))))
                // мотузка (Fij, кінь тягне колоду): /hungrycows rope — найближча фізична колода до найближчого коня (до 16 бл.)
                // скалка в палець (Fij, 27.12): /hungrycows splinter — подивитись міні-гру, не чекаючи невдалого удару
                .then(Commands.literal("splinter").executes(c -> {
                    com.gigongibus.hungrycows.axe.HandAxe.sting(c.getSource().getPlayerOrException());
                    return 1;
                }))
                .then(Commands.literal("rope").executes(c -> ropeNearest(c.getSource())))
                // нитка (Fij, 21.11): /hungrycows tie — дві найближчі фізичні колоди одна до одної, а є паркан до 6 бл. — і до нього
                .then(Commands.literal("tie").executes(c -> tieNearest(c.getSource())))
                // фізична колода для перевірки (Fij, фізика): /hungrycows log <де> <поворот°> [довжина]
                .then(Commands.literal("log").then(Commands.argument("де", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                        .then(Commands.argument("кут", com.mojang.brigadier.arguments.IntegerArgumentType.integer(-180, 180))
                                .executes(c -> spawnLog(c, 1))
                                .then(Commands.argument("довжина", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 12))
                                        .executes(c -> spawnLog(c, com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "довжина")))))))
                .then(Commands.literal("grass")
                        .then(Commands.literal("on").executes(c -> setGrass(c.getSource(), true)))
                        .then(Commands.literal("off").executes(c -> setGrass(c.getSource(), false))))
                .then(Commands.literal("speed").executes(c -> showSpeed(c.getSource()))
                        .then(Commands.argument("разів", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, WorldClock.SPEED_MAX))
                                .executes(c -> setSpeed(c.getSource(), com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "разів")))))
                .then(Commands.literal("star").executes(c -> spawnInfected(c.getSource(), true, 0))
                        .then(Commands.argument("рівень", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, HungryCow.STAR_MAX))
                                .executes(c -> spawnInfected(c.getSource(), true, com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "рівень")))))
                .then(Commands.literal("fire").executes(c -> spawnInfected(c.getSource(), false, 0))
                        .then(Commands.argument("рівень", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, HungryCow.FUNGUS_CRAVE_MAX))
                                .executes(c -> spawnInfected(c.getSource(), false, com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "рівень")))))
                .then(Commands.literal("birth")
                        .then(Commands.literal("single").executes(c -> spawnPregnant(c.getSource(), 1)))
                        .then(Commands.literal("twins").executes(c -> spawnPregnant(c.getSource(), 2)))));
    }

    // /hungrycows star [рівень] — корова, що з'їла зірочник стільки разів (без рівня — 10 корів, рівні 1–10, рядком на схід)
    // /hungrycows fire [рівень] — корова з тягою до вогняного гриба (з рівнем — ще й у грибній люті; без рівня — 10 корів без люті,
    //                            бо в люті вони б'ються між собою)
    public static final int INFECTED_SPACING = 3;   // між коровами рядка 3 бл.

    private static int spawnInfected(CommandSourceStack source, boolean star, int level) {
        ServerLevel world = source.getLevel();
        int from = level > 0 ? level : 1, to = level > 0 ? level : (star ? HungryCow.STAR_MAX : HungryCow.FUNGUS_CRAVE_MAX);
        net.minecraft.world.phys.Vec3 p = source.getPosition();
        int n = 0;
        for (int i = from; i <= to; i++) {
            HungryCow cow = ModEntities.HUNGRY_COW.get().create(world);
            if (cow == null) continue;
            cow.moveTo(p.x + 2 + (i - from) * INFECTED_SPACING, p.y, p.z, 0, 0);
            cow.setAge(0);
            world.addFreshEntity(cow);
            if (star) {
                cow.setStarEaten(i);
            } else {
                cow.fungusEaten = i;
                if (level > 0) {
                    cow.addEffect(new net.minecraft.world.effect.MobEffectInstance(ModEffects.MUSHROOM_RAGE.get(), HungryCow.MUSHROOM_RAGE_SECONDS * 20));
                    cow.rageCenter = cow.blockPosition();
                }
            }
            n++;
        }
        int count = n;
        source.sendSuccess(() -> Component.literal(star
                ? "Корови із зірочником: " + count + " (рівні " + from + "–" + to + ")"
                : "Корови з вогняним грибом: " + count + " (тяга " + from + "–" + to + (level > 0 ? ", у люті" : ", без люті") + ")"), true);
        return n;
    }

    // /hungrycows grass on|off — ріст трави (відростання, розростання, заростання стежок) у всіх вимірах
    private static int setGrass(CommandSourceStack source, boolean on) {
        for (ServerLevel l : source.getServer().getAllLevels()) WorldClock.setGrassGrowth(l, on);
        source.sendSuccess(() -> Component.literal(on ? "Трава знову росте" : "Ріст трави зупинено"), true);
        return 1;
    }

    // /hungrycows speed [N] — прискорити все, що росте й псується само (трава, мох, квіти, стежки, сіно), у N разів; корів і мобів — ні
    private static int setSpeed(CommandSourceStack source, int n) {
        for (ServerLevel l : source.getServer().getAllLevels()) WorldClock.setSpeed(l, n);
        source.sendSuccess(() -> Component.literal("Світ мода прискорено в " + n + " раз(и) (корови й моби — як завжди)"), true);
        return n;
    }

    private static int showSpeed(CommandSourceStack source) {
        ServerLevel l = source.getLevel();
        int n = WorldClock.speed(l);
        boolean g = WorldClock.grassGrowth(l);
        source.sendSuccess(() -> Component.literal("Прискорення: " + n + "×, ріст трави: " + (g ? "так" : "зупинено")), false);
        return n;
    }

    // /hungrycows old — доросла корова віком 999 діб (перевірити старість)
    public static final double OLD_COW_DAYS = 999;

    // /hungrycows hungry [голод] — голодна корова; /hungrycows full — повністю сита (і не спрагла)
    public static final int HUNGRY_COW_HUNGER = 55;   // «голодна» без числа: шукає їжу всюди, але ще не гине (з 60 — урон)

    private static int spawnFed(CommandSourceStack source, int hunger) {
        ServerLevel level = source.getLevel();
        HungryCow cow = ModEntities.HUNGRY_COW.get().create(level);
        if (cow == null) return 0;
        net.minecraft.world.phys.Vec3 p = source.getPosition();
        cow.moveTo(p.x, p.y, p.z, 0, 0);
        cow.hunger = hunger;
        if (hunger == 0) cow.thirst = 0;
        level.addFreshEntity(cow);
        source.sendSuccess(() -> Component.literal(cow.family.name + ": голод " + cow.hunger + (hunger == 0 ? " (сита)" : "")), true);
        return 1;
    }

    // /hungrycows thirsty [спрага], /hungrycows heat [спека], /hungrycows calf, /hungrycows info, /hungrycows set <що> <число>
    public static final int THIRSTY_COW = 50;     // «спрагла» без числа: п'є з 30, урон від зневоднення з 70
    public static final int HOT_COW = 60;         // «перегріта» без числа: шукає тінь з 30, тепловий удар з 50, без тями — 100
    public static final double LOOK_RANGE = 16;   // info/set — корова під прицілом до 16 бл.
    public static final java.util.List<String> SET_FIELDS = java.util.List.of("hunger", "thirst", "fatigue", "fear", "heat", "sleep");

    // /hungrycows blind — сліпа від народження корова (вроджена вада)
    /** Налагодження: найближча корова застигає у відомій позі (`CowRagdoll.debugPose`), щоб перевірити напрямки кісток */
    private static int ragdollPose(net.minecraft.commands.CommandSourceStack src) {
        net.minecraft.world.phys.Vec3 at = src.getPosition();
        HungryCow best = null;
        for (HungryCow c : src.getLevel().getEntitiesOfClass(HungryCow.class, new net.minecraft.world.phys.AABB(at, at).inflate(16)))
            if (best == null || c.distanceToSqr(at) < best.distanceToSqr(at)) best = c;
        if (best == null) return 0;
        best.ragdollPoseTest = true;
        best.startRagdoll(net.minecraft.world.phys.Vec3.ZERO, net.minecraft.world.phys.Vec3.ZERO, net.minecraft.world.phys.Vec3.ZERO, 40);
        best.ragdoll.debugPose();
        return 1;
    }

    /** Найближчій корові відірвати праву передню ногу, хвіст і ліве вухо (all — ще й голову з рештою), як від вибуху з-під неї */
    private static int woundNearest(net.minecraft.commands.CommandSourceStack src, boolean all) {
        net.minecraft.world.phys.Vec3 at = src.getPosition();
        HungryCow best = null;
        for (HungryCow c : src.getLevel().getEntitiesOfClass(HungryCow.class, new net.minecraft.world.phys.AABB(at, at).inflate(16)))
            if (best == null || c.distanceToSqr(at) < best.distanceToSqr(at)) best = c;
        if (best == null) { src.sendFailure(net.minecraft.network.chat.Component.literal("Поруч немає корови")); return 0; }
        int lost = all ? 0xFF : com.gigongibus.hungrycows.wounds.Wounds.LEG0 | com.gigongibus.hungrycows.wounds.Wounds.TAIL | com.gigongibus.hungrycows.wounds.Wounds.EAR_L;
        com.gigongibus.hungrycows.wounds.Wounds.sever(best, lost, best.position().add(0, -1, 0));
        src.sendSuccess(() -> net.minecraft.network.chat.Component.literal("Відірвано"), false);
        return 1;
    }

    private static int ragdollNearest(net.minecraft.commands.CommandSourceStack src, int power) {
        net.minecraft.world.phys.Vec3 at = src.getPosition();
        HungryCow best = null;
        for (HungryCow c : src.getLevel().getEntitiesOfClass(HungryCow.class, new net.minecraft.world.phys.AABB(at, at).inflate(16)))
            if (best == null || c.distanceToSqr(at) < best.distanceToSqr(at)) best = c;
        if (best == null) { src.sendFailure(net.minecraft.network.chat.Component.literal("Поруч немає корови")); return 0; }
        net.minecraft.world.phys.Vec3 d = best.position().subtract(at);
        d = new net.minecraft.world.phys.Vec3(d.x, 0, d.z);
        if (d.lengthSqr() < 1e-4) d = new net.minecraft.world.phys.Vec3(1, 0, 0);
        best.knockDown(d.normalize().scale(0.12 * power).add(0, 0.05 * power, 0), 40);
        src.sendSuccess(() -> net.minecraft.network.chat.Component.literal("Корову збито з ніг"), false);
        return 1;
    }

    private static int spawnBlind(CommandSourceStack source) {
        HungryCow cow = newCowHere(source);
        if (cow == null) return 0;
        cow.inbreeding.blind = true;
        source.getLevel().addFreshEntity(cow);
        source.sendSuccess(() -> Component.literal(cow.family.name + ": сліпа від народження"), true);
        return 1;
    }

    private static HungryCow newCowHere(CommandSourceStack source) {
        HungryCow cow = ModEntities.HUNGRY_COW.get().create(source.getLevel());
        if (cow == null) return null;
        net.minecraft.world.phys.Vec3 p = source.getPosition();
        cow.moveTo(p.x, p.y, p.z, 0, 0);
        return cow;
    }

    /** Записати значення стану корови; false — такої назви немає */
    private static boolean setField(HungryCow cow, String what, int v) {
        switch (what) {
            case "hunger" -> cow.hunger = v;
            case "thirst" -> cow.thirst = v;
            case "fatigue" -> cow.fatigue = v;
            case "fear" -> cow.fear = v;
            case "heat" -> cow.heat.heat = v;
            case "sleep" -> cow.sleep.sleepiness = v;
            default -> { return false; }
        }
        return true;
    }

    private static int spawnWith(CommandSourceStack source, String what, int v) {
        HungryCow cow = newCowHere(source);
        if (cow == null) return 0;
        setField(cow, what, v);
        source.getLevel().addFreshEntity(cow);
        source.sendSuccess(() -> Component.literal(cow.family.name + ": " + what + " " + v), true);
        return 1;
    }

    /** Доросла самка з новонародженим телям (її власним: родовід, молоко, запах) */
    private static int spawnCalf(CommandSourceStack source, int days) {
        return spawnCalf(source, days, false);
    }

    private static int spawnCalf(CommandSourceStack source, int days, boolean reject) {
        HungryCow mother = newCowHere(source);
        HungryCow calf = newCowHere(source);
        if (mother == null || calf == null) return 0;
        mother.repro.setFemaleForTest();
        mother.setAge(0);
        mother.refreshBullModel();
        calf.setBaby(true);
        calf.moveTo(mother.getX() + 1, mother.getY(), mother.getZ(), 0, 0);
        calf.family.setupNewborn(mother, null);
        calf.aging.newborn();
        mother.family.addChild(calf.family.name);
        mother.cycle.onBirth();
        mother.milk.startLactation(true);
        mother.yBodyRot = mother.getYRot();
        net.minecraft.world.phys.Vec3 at = CowCalfhood.birthSpot(mother, calf);   // Fij (04.12): теля позаду матері
        calf.moveTo(at.x, at.y, at.z, mother.getRandom().nextFloat() * 360F, 0);
        source.getLevel().addFreshEntity(mother);
        source.getLevel().addFreshEntity(calf);
        if (days > 0) {   // старше теля — одразу потрібного віку
            calf.setAge(-HungryCow.CALF_GROW_TICKS + days * 24000);
            calf.updateGrowth();
        } else calf.startNewborn();
        if (reject) mother.bond.reject(calf);
        source.sendSuccess(() -> Component.literal(mother.family.name + " і її теля " + calf.family.name
                + (reject ? " (не приймає)" : "")), true);
        return 1;
    }

    /** Корова, на яку дивиться гравець (до LOOK_RANGE), — і по голові/заду */
    private static HungryCow lookedAt(CommandSourceStack source) {
        if (!(source.getEntity() instanceof net.minecraft.world.entity.player.Player player)) return null;
        net.minecraft.world.phys.Vec3 eye = player.getEyePosition(), end = eye.add(player.getViewVector(1).scale(LOOK_RANGE));
        HungryCow best = null;
        double bestD = Double.MAX_VALUE;
        for (HungryCow c : source.getLevel().getEntitiesOfClass(HungryCow.class, player.getBoundingBox().inflate(LOOK_RANGE))) {
            java.util.List<net.minecraft.world.phys.AABB> boxes = new java.util.ArrayList<>();
            boxes.add(c.getBoundingBox());
            for (var part : c.getParts()) boxes.add(part.getBoundingBox());
            for (var b : boxes) {
                var hit = b.inflate(0.1).clip(eye, end);
                if (hit.isPresent() && hit.get().distanceToSqr(eye) < bestD) { bestD = hit.get().distanceToSqr(eye); best = c; }
            }
        }
        return best;
    }

    private static int cowInfo(CommandSourceStack source) {
        HungryCow c = lookedAt(source);
        if (c == null) { source.sendFailure(Component.literal("Подивись на корову (до " + (int) LOOK_RANGE + " бл.)")); return 0; }
        String goals = c.goalSelector.getRunningGoals().map(g -> g.getGoal().getClass().getSimpleName().replace("Goal", ""))
                .collect(java.util.stream.Collectors.joining(", "));
        String[] lines = {
                "== " + c.family.name + " (" + (c.repro.isFemale() ? "самка" : "самець") + (c.isBaby() ? ", теля" : "") + ") ==",
                "Голод " + c.hunger + " | спрага " + c.thirst + " | втома " + c.fatigue + " | страх " + c.fear,
                "Спека " + Math.round(c.heat.heat) + " | сон " + Math.round(c.sleep.sleepiness) + " | здоров'я " + Math.round(c.getHealth()) + "/" + Math.round(c.getMaxHealth()),
                c.aging.line(),
                "Мозок: " + (CowBrain.enabled ? c.brain.current().title : "вимкнено") + " | цілі: " + (goals.isEmpty() ? "—" : goals),
                "Напис: " + c.stateLabel()
        };
        for (String l : lines) source.sendSuccess(() -> Component.literal(l), false);
        return 1;
    }

    private static int setOnLooked(CommandSourceStack source, String what, int v) {
        HungryCow c = lookedAt(source);
        if (c == null) { source.sendFailure(Component.literal("Подивись на корову (до " + (int) LOOK_RANGE + " бл.)")); return 0; }
        if (!setField(c, what, v)) { source.sendFailure(Component.literal("Можна: " + String.join(", ", SET_FIELDS))); return 0; }
        source.sendSuccess(() -> Component.literal(c.family.name + ": " + what + " " + v), true);
        return 1;
    }

    private static int spawnOld(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        HungryCow cow = ModEntities.HUNGRY_COW.get().create(level);
        if (cow == null) return 0;
        net.minecraft.world.phys.Vec3 p = source.getPosition();
        cow.moveTo(p.x, p.y, p.z, 0, 0);
        cow.aging.ageSeconds = OLD_COW_DAYS * CowCycle.SECONDS_PER_DAY;
        level.addFreshEntity(cow);
        source.sendSuccess(() -> Component.literal(cow.family.name + ": " + cow.aging.line()), true);
        return 1;
    }

    // /hungrycows sick — заражена «кашлем» корова (перевірити хворобу)
    // ================= /hungrycows hay =================
    public static final int HAY_CHEST_COUNT_EACH = 64;   // скільки кожного виду в скрині

    /** Усі можливі види сіна: 4 стадії × стани (зірочник лише свіже, вогняний гриб лише сухе, яблуко/морква лише свіже) × нитки */
    public static java.util.List<ItemStack> allHayKinds() {
        java.util.List<ItemStack> out = new java.util.ArrayList<>();
        net.minecraft.world.level.block.state.BlockState base = ModBlocks.HAY.get().defaultBlockState();
        for (boolean bound : new boolean[] { true, false }) {
            for (CowHayBlock.Stage st : CowHayBlock.Stage.values()) {
                for (CowHayBlock.Cond c : CowHayBlock.Cond.values()) {
                    if ((c == CowHayBlock.Cond.STAR_FUNGUS || c == CowHayBlock.Cond.APPLE || c == CowHayBlock.Cond.CARROT) && st != CowHayBlock.Stage.FRESH) continue;
                    if (c == CowHayBlock.Cond.FIRE_FUNGUS && st != CowHayBlock.Stage.DRY) continue;
                    ItemStack s = CowHayBlock.stackOf(base.setValue(CowHayBlock.STAGE, st).setValue(CowHayBlock.COND, c).setValue(CowHayBlock.BOUND, bound));
                    s.setCount(HAY_CHEST_COUNT_EACH);
                    out.add(s);
                }
            }
        }
        return out;
    }

    // Ставить скрині в ряд перед гравцем (на схід) і кладе в них усі види сіна
    private static int hayChests(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        java.util.List<ItemStack> kinds = allHayKinds();
        BlockPos start = BlockPos.containing(source.getPosition()).east(2);
        int chests = 0;
        for (int i = 0; i < kinds.size(); i += 27, chests++) {
            BlockPos pos = start.east(chests);
            level.setBlockAndUpdate(pos, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState());
            if (level.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity chest) {
                for (int j = 0; j < 27 && i + j < kinds.size(); j++) chest.setItem(j, kinds.get(i + j));
            }
        }
        int n = chests;
        source.sendSuccess(() -> Component.literal("Скрині з сіном: " + kinds.size() + " видів у " + n + " скринях (на схід від тебе)"), true);
        return 1;
    }

    private static int spawnSick(CommandSourceStack source, CowInfection.Kind kind) {
        ServerLevel level = source.getLevel();
        HungryCow cow = ModEntities.HUNGRY_COW.get().create(level);
        if (cow == null) return 0;
        net.minecraft.world.phys.Vec3 p = source.getPosition();
        cow.moveTo(p.x, p.y, p.z, 0, 0);
        level.addFreshEntity(cow);
        if (kind == null) cow.disease.infect();
        else cow.infection.startIll(kind);
        source.sendSuccess(() -> Component.literal(cow.family.name + ": " + (kind == null ? cow.disease.line() : cow.infection.line())), true);
        return 1;
    }

    // /hungrycows brain on|off — увімкнути чи вимкнути мозок усіх корів (до перезапуску гри)
    private static int setBrain(CommandSourceStack source, boolean on) {
        CowBrain.enabled = on;
        source.sendSuccess(() -> Component.literal(on
                ? "Мозок корів увімкнено"
                : "Мозок корів вимкнено: діють старі правила"), true);
        return 1;
    }

    // ================= ПЕРЕВІРКА ШЛЯХУ (/hungrycows path) =================
    private static final double PATH_TEST_RANGE = 48;   // які корови перевіряють шлях до гравця
    private static final int PATH_TEST_COWS = 3;        // скільки найближчих корів

    // /hungrycows path — чи можуть корови дійти до місця, де стоїть гравець, і що саме заважає
    private static int pathTest(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        net.minecraft.core.BlockPos target = net.minecraft.core.BlockPos.containing(source.getPosition());
        source.sendSuccess(() -> Component.literal("Місце " + target.toShortString() + ": можна стати "
                + (CowHome.standable(level, target) ? "так" : "ні") + ", дах " + (CowHome.hasRoof(level, target) ? "так" : "ні")
                + ", стін " + CowHome.walls(level, target) + ", бали дому " + CowHome.shelterScore(level, target)), false);
        java.util.List<HungryCow> cows = level.getEntitiesOfClass(HungryCow.class,
                new net.minecraft.world.phys.AABB(target).inflate(PATH_TEST_RANGE), c -> c.isAlive() && !c.isBaby());
        cows.sort(java.util.Comparator.comparingDouble(c -> c.distanceToSqr(source.getPosition())));
        if (cows.isEmpty()) {
            source.sendSuccess(() -> Component.literal("Поруч немає дорослих корів"), false);
            return 0;
        }
        for (int i = 0; i < Math.min(PATH_TEST_COWS, cows.size()); i++) {
            HungryCow cow = cows.get(i);
            cow.getNavigation().setMaxVisitedNodesMultiplier(CowHome.PATH_SEARCH_MULTIPLIER);
            net.minecraft.world.level.pathfinder.Path path = cow.getNavigation().createPath(target, 1);
            cow.getNavigation().resetMaxVisitedNodesMultiplier();
            String name = cow.family.name + " (" + cow.blockPosition().toShortString() + ")";
            net.minecraft.core.BlockPos home = cow.home.home();
            net.minecraft.core.BlockPos door = cow.home.entrance();
            String homeText = home == null ? "дому немає" : "дім " + home.toShortString() + ", бали " + cow.home.homeScore()
                    + ", вхід " + (door == null ? "невідомий" : door.toShortString());
            String result;
            if (path == null || path.getEndNode() == null) {
                result = "шляху немає зовсім";
            } else {
                net.minecraft.core.BlockPos end = path.getEndNode().asBlockPos();
                if (end.distManhattan(target) <= 1) {
                    result = "дійде (" + path.getNodeCount() + " кроків)";
                } else {
                    result = "шлях обривається в " + end.toShortString() + "; далі " + obstacle(level, end, target);
                }
            }
            String text = name + ": " + homeText + "; " + result;
            source.sendSuccess(() -> Component.literal(text), false);
        }
        return 1;
    }

    // Що лежить на один блок далі від кінця шляху в бік цілі: під ногами, на рівні ніг і голови
    private static String obstacle(ServerLevel level, net.minecraft.core.BlockPos end, net.minecraft.core.BlockPos target) {
        int dx = target.getX() - end.getX();
        int dz = target.getZ() - end.getZ();
        net.minecraft.core.BlockPos next = Math.abs(dx) >= Math.abs(dz)
                ? end.offset(Integer.signum(dx), 0, 0) : end.offset(0, 0, Integer.signum(dz));
        net.minecraft.world.level.pathfinder.BlockPathTypes type =
                net.minecraft.world.level.pathfinder.WalkNodeEvaluator.getBlockPathTypeStatic(level, next.mutable());
        return next.toShortString() + " [" + type.name() + "]: під ногами " + blockName(level, next.below())
                + ", ноги " + blockName(level, next) + ", голова " + blockName(level, next.above());
    }

    private static String blockName(ServerLevel level, net.minecraft.core.BlockPos pos) {
        net.minecraft.resources.ResourceLocation key =
                net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(level.getBlockState(pos).getBlock());
        return key == null ? "?" : key.getPath();
    }

    private static int spawnPregnant(CommandSourceStack source, int calves) {
        ServerLevel level = source.getLevel();
        HungryCow cow = ModEntities.HUNGRY_COW.get().create(level);
        if (cow == null) return 0;
        Vec3 pos = source.getPosition();
        cow.moveTo(pos.x, pos.y, pos.z, source.getRotation().y, 0.0F);
        cow.repro.startTestPregnancy(TEST_LABOR_IN_SECONDS, calves);
        cow.family.name = CowNames.random(true, level.getRandom());
        level.addFreshEntity(cow);
        String what = calves == 2 ? "двійнят" : "одне теля";
        source.sendSuccess(() -> Component.literal("Вагітна корова " + cow.family.name + ": через "
                + TEST_LABOR_IN_SECONDS + " с пологи, народить " + what), true);
        return 1;
    }

    // Відростання трави й моху: раз на секунду в кожному світі
    // Слух: кожен звук, який грає сервер (вибух, удар, дзвін, мукання…), — у CowHearing
    @SubscribeEvent
    public static void onSoundAtPosition(net.minecraftforge.event.PlayLevelSoundEvent.AtPosition event) {
        if (event.getLevel().isClientSide || event.getSound() == null) return;
        event.getSound().unwrapKey().ifPresent(k -> CowHearing.onSound(event.getLevel(), k.location().toString(), event.getPosition(), null, event.getOriginalVolume()));
    }

    @SubscribeEvent
    public static void onSoundAtEntity(net.minecraftforge.event.PlayLevelSoundEvent.AtEntity event) {
        if (event.getLevel().isClientSide || event.getSound() == null || event.getEntity() == null) return;
        Entity e = event.getEntity();
        event.getSound().unwrapKey().ifPresent(k -> CowHearing.onSound(event.getLevel(), k.location().toString(), e.position().add(0, e.getBbHeight() / 2, 0), e, event.getOriginalVolume()));
    }

    // етап 10: нове село — корови для нього
    @SubscribeEvent
    public static void onChunkLoad(net.minecraftforge.event.level.ChunkEvent.Load event) {
        if (event.isNewChunk() && event.getLevel() instanceof ServerLevel level) VillageCows.onNewChunk(level, event.getChunk());
    }

    // етап 10: мандрівний торговець іноді продає теля
    @SubscribeEvent
    public static void onWandererTrades(net.minecraftforge.event.village.WandererTradesEvent event) {
        event.getRareTrades().add((trader, random) -> new net.minecraft.world.item.trading.MerchantOffer(
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.EMERALD, CALF_PRICE),
                new net.minecraft.world.item.ItemStack(ModItems.CALF_TICKET.get()), CALF_TRADES, 10, 0.05F));
    }

    private static int ropeNearest(net.minecraft.commands.CommandSourceStack src) {
        ServerLevel level = src.getLevel();
        var at = src.getPosition();
        var box = new net.minecraft.world.phys.AABB(at, at).inflate(16);
        var horse = level.getEntitiesOfClass(net.minecraft.world.entity.animal.horse.AbstractHorse.class, box).stream()
                .min(java.util.Comparator.comparingDouble(h -> h.distanceToSqr(at))).orElse(null);
        var log = com.gigongibus.hungrycows.phys.BodyCollision.near(level, box).stream()
                .min(java.util.Comparator.comparingDouble(e -> e.body.comWorld(new org.joml.Vector3d()).distanceSquared(at.x, at.y, at.z))).orElse(null);
        if (horse == null || log == null) { src.sendFailure(Component.literal("Немає коня чи фізичної колоди поруч")); return 0; }
        // вузол — на тій частині колоди, що найближча до коня
        org.joml.Vector3d best = null;
        double bd = Double.MAX_VALUE;
        for (var p : log.body.parts) {
            if (p.gone || p.leaf) continue;
            double d = log.body.toWorld(p.c.x, p.c.y, p.c.z, new org.joml.Vector3d()).distanceSquared(horse.getX(), horse.getY(), horse.getZ());
            if (d < bd) { bd = d; best = new org.joml.Vector3d(p.c); }
        }
        if (best == null) return 0;
        var p = src.getPlayer();
        com.gigongibus.hungrycows.phys.Rope.tie(log, horse, best, p != null ? p : net.minecraftforge.common.util.FakePlayerFactory.getMinecraft(level),
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.LEAD));
        return 1;
    }

    private static int tieNearest(net.minecraft.commands.CommandSourceStack src) {
        ServerLevel level = src.getLevel();
        var at = src.getPosition();
        var logs = new java.util.ArrayList<>(com.gigongibus.hungrycows.phys.BodyCollision.near(level, new net.minecraft.world.phys.AABB(at, at).inflate(16)));
        logs.sort(java.util.Comparator.comparingDouble(e -> e.body.comWorld(new org.joml.Vector3d()).distanceSquared(at.x, at.y, at.z)));
        if (logs.isEmpty()) { src.sendFailure(Component.literal("Немає фізичної колоди поруч")); return 0; }
        var a = logs.get(0);
        int made = 0;
        if (logs.size() > 1) {
            var b = logs.get(1);
            org.joml.Vector3d wa = null, wb = null;
            double bd = Double.MAX_VALUE;
            for (var pa : a.body.parts) for (var pb : b.body.parts) {
                if (pa.gone || pa.leaf || pb.gone || pb.leaf) continue;
                var x = a.body.toWorld(pa.c.x, pa.c.y, pa.c.z, new org.joml.Vector3d());
                var y = b.body.toWorld(pb.c.x, pb.c.y, pb.c.z, new org.joml.Vector3d());
                if (x.distanceSquared(y) < bd) { bd = x.distanceSquared(y); wa = x; wb = y; }
            }
            if (wa != null) {
                var dir = new org.joml.Vector3d(wb).sub(wa).normalize();
                com.gigongibus.hungrycows.phys.Tether.tie(a, a.body.toLocal(new org.joml.Vector3d(wa).fma(0.5, dir), new org.joml.Vector3d()),
                        b, b.body.toLocal(new org.joml.Vector3d(wb).fma(-0.5, dir), new org.joml.Vector3d()), null, null, null);
                made++;
            }
        }
        var c = a.body.comWorld(new org.joml.Vector3d());
        BlockPos fence = null;
        double fd = 36;
        for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(c.x - 6, c.y - 3, c.z - 6), BlockPos.containing(c.x + 6, c.y + 3, c.z + 6)))
            if (level.getBlockState(p).is(net.minecraft.tags.BlockTags.FENCES) && p.distToCenterSqr(c.x, c.y, c.z) < fd) { fd = p.distToCenterSqr(c.x, c.y, c.z); fence = p.immutable(); }
        if (fence != null) {
            var dir = new org.joml.Vector3d(fence.getX() + 0.5, c.y, fence.getZ() + 0.5).sub(c).normalize();
            com.gigongibus.hungrycows.phys.Tether.tie(a, a.body.toLocal(new org.joml.Vector3d(c).fma(0.5, dir), new org.joml.Vector3d()), null, null, fence, null, null);
            made++;
        }
        int n = made;
        src.sendSuccess(() -> Component.literal("Ниток: " + n), false);
        return made;
    }

    private static int spawnLog(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> c, int len) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var pos = net.minecraft.commands.arguments.coordinates.BlockPosArgument.getLoadedBlockPos(c, "де");
        int angle = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "кут");
        com.gigongibus.hungrycows.phys.Physics.spawnLog(c.getSource().getLevel(), pos, angle, len);
        return 1;
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.level instanceof ServerLevel level) {
            VillageCows.tick(level);
            WorldClock.tick(level);
            com.gigongibus.hungrycows.weight.WoodClock.tick(level);
            Regrowth.tick(level);
            GrassSpread.tick(level);
            if (level.getGameTime() % CowSmell.TRAIL_EVERY == 0) CowSmell.recordTrails(level);   // сліди запаху
        }
    }

    // Гравець зламав блок: на цьому місці нічого не відросте (наприклад, перекопав землю з-під моху)
    @SubscribeEvent
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            Regrowth.blockChanged(level, event.getPos());
            // слух: звук ламання гра грає лише в гравця (не на сервері) — корови «чують» саму подію
            CowHearing.onSound(level, event.getState().getSoundType().getBreakSound().getLocation().toString(), Vec3.atCenterOf(event.getPos()), event.getPlayer());
            // трава мотикою чи ножицями (не присівши) — пучок свіжої трави (Fij)
            if (GrassHarvest.harvest(level, event.getPos(), event.getState(), event.getPlayer())) event.setCanceled(true);
            // ліани мечем чи ножицями (не присівши) — 1–4 лози (Fij, сіль)
            if (com.gigongibus.hungrycows.salt.WickerHarvest.harvest(level, event.getPos(), event.getState(), event.getPlayer())) event.setCanceled(true);
            // трава (рослина) згодом відросте на тому самому місці (Fij); у творчому — ні (будують)
            net.minecraft.world.level.block.state.BlockState st = event.getState();
            if ((st.is(net.minecraft.world.level.block.Blocks.GRASS) || st.is(net.minecraft.world.level.block.Blocks.TALL_GRASS))
                    && (event.getPlayer() == null || !event.getPlayer().isCreative())) {
                BlockPos plant = st.is(net.minecraft.world.level.block.Blocks.TALL_GRASS)
                        && st.getValue(net.minecraft.world.level.block.DoublePlantBlock.HALF) == net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER
                        ? event.getPos().below() : event.getPos();
                Regrowth.plantBroken(level, plant);
            }
        }
    }

    // Вода крізь сіно: сіно з водою гра вважає «джерелом». Біля нього НЕ можна народитися новому джерелу (вода між двома
    // такими блоками сіна стала б вічним джерелом і живила б сіно далі, навіть коли справжнє джерело прибрали)
    @SubscribeEvent
    public static void onFluidSource(BlockEvent.CreateFluidSourceEvent event) {
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
            net.minecraft.world.level.block.state.BlockState n = event.getLevel().getBlockState(event.getPos().relative(d));
            if (n.getBlock() instanceof CowHayBlock && n.getValue(CowHayBlock.WATERLOGGED)) {
                event.setResult(net.minecraftforge.eventbus.api.Event.Result.DENY);
                return;
            }
        }
    }

    // Гравець поставив блок: теж скасовує відростання на цьому місці
    @SubscribeEvent
    public static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            Regrowth.blockChanged(level, event.getPos());
            CowHearing.onSound(level, event.getPlacedBlock().getSoundType().getPlaceSound().getLocation().toString(), Vec3.atCenterOf(event.getPos()), event.getEntity());
        }
    }

    // Вибух поруч: корови, яких він зачепив, отримують досвід «поруч вибух»
    @SubscribeEvent
    public static void onExplosion(ExplosionEvent.Detonate event) {
        if (event.getLevel().isClientSide()) return;
        // слух: звук вибуху гра грає лише в гравця — корови «чують» сам вибух (до 64 бл.)
        CowHearing.onSound(event.getLevel(), "minecraft:entity.generic.explode", event.getExplosion().getPosition(), null);
        for (Entity e : event.getAffectedEntities()) {
            if (e instanceof HungryCow cow && cow.isAlive()) {
                cow.experience(Experience.EXPLOSION, HungryCow.EXPLOSION_EXPERIENCE_COOLDOWN);
            }
        }
    }

    /** /hungrycows hollow [стінка] — дати зубило, що одним ударом вирізає середину */
    private static int giveHollow(CommandSourceStack source, int wall) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var p = source.getPlayerOrException();
        var s = ((com.gigongibus.hungrycows.carve.ChiselItem) com.gigongibus.hungrycows.carve.Carving.CHISEL.get()).hollowing(wall);
        if (!p.getInventory().add(s)) p.drop(s, false);
        return 1;
    }

    private static int axeStrength(net.minecraft.commands.CommandSourceStack src, int v) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var axe = com.gigongibus.hungrycows.chop.Chopping.axe(src.getPlayerOrException());
        if (axe.isEmpty()) { src.sendFailure(net.minecraft.network.chat.Component.literal("Візьми сокиру в руку")); return 0; }
        if (v > 0) com.gigongibus.hungrycows.fell.Felling.strength(axe, v);
        int now = com.gigongibus.hungrycows.fell.Felling.strength(axe);
        src.sendSuccess(() -> net.minecraft.network.chat.Component.literal("Сила сокири: " + now + " зі 100"
                + (now == 1 ? " (як у виживанні)" : now == 100 ? " (будь-яке дерево з одного удару)" : "")), false);
        return now;
    }
}
