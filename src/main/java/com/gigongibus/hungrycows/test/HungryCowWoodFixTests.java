package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.carry.Carrying;
import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.WoodBundleItem;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.gigongibus.hungrycows.fell.Felling;
import com.gigongibus.hungrycows.fell.FellingCutBlockEntity;
import com.gigongibus.hungrycows.phys.BodyChop;
import com.gigongibus.hungrycows.phys.FallenLogs;
import com.gigongibus.hungrycows.phys.Physics;
import com.gigongibus.hungrycows.phys.Rope;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.gigongibus.hungrycows.weight.Moist;
import com.gigongibus.hungrycows.weight.WetLogs;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Vector3d;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.UUID;

/** Повна перевірка дерева (Fij, 28.12: «повну перевірку коду зв'язаного з деревами»): по тесту на кожен знайдений баг */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowWoodFixTests {
    private static final Logger LOG = LogUtils.getLogger();

    private static FakePlayer player(GameTestHelper h, String name, ItemStack hand) {
        FakePlayer p = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name));
        p.getInventory().clearContent();
        p.getAbilities().instabuild = false;
        p.setShiftKeyDown(false);
        p.getInventory().selected = 0;
        p.getInventory().setItem(0, hand);
        return p;
    }

    private static WoodPileBlockEntity pile(GameTestHelper h, BlockPos rel, WoodPiece... w) {
        h.setBlock(rel, Chopping.WOOD_PILE.get());
        WoodPileBlockEntity be = (WoodPileBlockEntity) h.getBlockEntity(rel);
        be.setPieces(new ArrayList<>(List.of(w)));
        return be;
    }

    private static WoodPiece half(int x) {
        WoodPiece w = new WoodPiece(x, 0, 0, 8, 16, 16, Direction.Axis.Y);
        w.wood = WoodPiece.OAK;
        return w;
    }

    private static int bodies(GameTestHelper h, BlockPos rel, double r) {
        return h.getLevel().getEntitiesOfClass(WoodBodyEntity.class, new AABB(h.absolutePos(rel)).inflate(r)).size();
    }

    private static int items(GameTestHelper h, BlockPos rel, double r) {
        return h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(h.absolutePos(rel)).inflate(r)).size();
    }

    // 1. З нижньої купи забрали обидві половинки — верхня (ціла колода) падає деревом, а не висить і не стає предметом
    // 2. З колоди, на якій стоїть купа, стесали кору — купа зверху ціла
    // 3. Кинута гілка: недорубану зарубку на гілці руками не взяти
    @GameTest(template = "arena", batch = "wood_fix", timeoutTicks = 100)
    public static void pileOverPile(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        BlockPos a = new BlockPos(3, 2, 3), b = new BlockPos(8, 2, 3), c = new BlockPos(3, 2, 10), d = new BlockPos(11, 2, 10);
        WoodPileBlockEntity low = pile(h, a, half(0), half(8));
        pile(h, a.above(), WoodPiece.whole(Direction.Axis.Y, true, false, WoodPiece.OAK));
        low.pieces().remove(1);
        low.changed();
        low.pieces().remove(0);
        lvl.removeBlock(h.absolutePos(a), false);

        // нижня лишається, але вже надто вузька, щоб тримати
        WoodPileBlockEntity thin = pile(h, d, half(0), half(8));
        pile(h, d.above(), WoodPiece.whole(Direction.Axis.Y, true, false, WoodPiece.OAK));
        WoodPiece bit = new WoodPiece(0, 0, 0, 2, 2, 16, Direction.Axis.Z);
        bit.wood = WoodPiece.OAK;
        thin.setPieces(new ArrayList<>(List.of(bit)));

        h.setBlock(b, Blocks.OAK_LOG);
        pile(h, b.above(), half(0));
        FakePlayer p = player(h, "wood_fix_1", new ItemStack(Items.IRON_AXE));
        BlockPos ab = h.absolutePos(b);
        p.moveTo(ab.getX() + 0.5, ab.getY(), ab.getZ() + 2.5, 180, 0);
        var r = Chopping.chop(lvl, p, ab, 0, Direction.Axis.Z, 15, 1F);

        h.runAfterDelay(4, () -> {
            boolean up = h.getBlockState(a.above()).is(Chopping.WOOD_PILE.get()), up2 = h.getBlockState(d.above()).is(Chopping.WOOD_PILE.get()),
                    stands = h.getBlockState(b.above()).is(Chopping.WOOD_PILE.get());
            int na = bodies(h, a, 1.2), nd = bodies(h, d, 1.2), it = items(h, a, 2) + items(h, d, 2);
            LOG.info("[тест] pileOverPile: верхня висить {} / {}, тіл {} / {}, предметів {}; стесав {} — купа зверху ціла {}", up, up2, na, nd, it, r, stands);
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(!up && !up2, "купа висить у повітрі");
            h.assertTrue(na == 1 && nd == 1 && it == 0, "верхня купа не впала деревом: тіл " + na + "/" + nd + ", предметів " + it);
            h.assertTrue(r == Chopping.Result.CLEAN || r == Chopping.Result.HARD, "не стесалось: " + r);
            h.assertTrue(stands, "купа на колоді розсипалась від удару по колоді");
            h.succeed();
        });
    }

    // Зарубка на гілці не береться руками; форма зарубки в грі гравця йде за новими ударами; волога старої колоди не лишається на місці
    @GameTest(template = "arena", batch = "wood_fix", timeoutTicks = 60)
    public static void cutShapeAndMoist(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        BlockPos a = new BlockPos(5, 2, 5), b = new BlockPos(9, 2, 5);
        // «клієнт» отримує зарубку двічі: форма мусить змінитись
        h.setBlock(a, Felling.FELLING_CUT.get());
        FellingCutBlockEntity server = (FellingCutBlockEntity) h.getBlockEntity(a);
        server.start(Direction.NORTH, 8, WoodPiece.OAK, 1, Direction.Axis.Y, false);
        server.deepen(2);
        FellingCutBlockEntity client = new FellingCutBlockEntity(h.absolutePos(a), server.getBlockState());
        client.load(server.getUpdateTag());
        double v1 = volume(client);
        server.deepen(10);
        client.load(server.getUpdateTag());
        double v2 = volume(client), v = volume(server);

        // гілка
        h.setBlock(b, Felling.FELLING_CUT.get());
        FellingCutBlockEntity branch = (FellingCutBlockEntity) h.getBlockEntity(b);
        branch.start(Direction.NORTH, 8, WoodPiece.OAK, 1, Direction.Axis.X, false);
        branch.deepen(4);
        FakePlayer p = player(h, "wood_fix_2", ItemStack.EMPTY);
        BlockPos ab = h.absolutePos(b);
        p.moveTo(ab.getX() + 0.5, ab.getY(), ab.getZ() + 2.5, 180, 0);
        p.setShiftKeyDown(true);
        boolean taken = Carrying.take(p, ab);
        p.setShiftKeyDown(false);
        p.getPersistentData().remove("HcCarry");

        // суху колоду порубали; на тому самому місці — нова
        BlockPos w = new BlockPos(5, 2, 10), aw = h.absolutePos(w);
        h.setBlock(w, Blocks.OAK_LOG);
        WetLogs.put(lvl, aw, Moist.of(0));
        p.getInventory().setItem(0, new ItemStack(Items.IRON_AXE));
        p.moveTo(aw.getX() + 0.5, aw.getY(), aw.getZ() + 2.5, 180, 0);
        var r = Chopping.chop(lvl, p, aw, 0, Direction.Axis.X, 8, 1F);
        h.setBlock(w, Blocks.OAK_LOG);
        float wet = WetLogs.get(lvl, aw).wet();
        LOG.info("[тест] cutShapeAndMoist: форма в гравця {} → {} (на сервері {}), гілку взяв {}, розруб {}, нова колода волога {}", v1, v2, v, taken, r, wet);
        HungryCowFellTests.clear(h, 0);
        h.assertTrue(v2 < v1 - 0.05 && Math.abs(v2 - v) < 1e-3, "форма зарубки в гравця застаріла: " + v1 + " → " + v2 + ", має бути " + v);
        h.assertTrue(!taken, "зарубку на гілці взяв руками");
        h.assertTrue(wet > 0.99F, "нова колода успадкувала стару вологу: " + wet);
        h.succeed();
    }

    private static double volume(FellingCutBlockEntity be) {
        double v = 0;
        for (AABB b : be.solid().toAabbs()) v += b.getXsize() * b.getYsize() * b.getZsize();
        return v;
    }

    // Під поваленим стовбуром (блоками) стояла звичайна колода — зламали її: стовбур не висить
    // Вибух зачепив лише зарубку: дерево падає, а не лишається висіти
    @GameTest(template = "arena", batch = "wood_fix_tree", timeoutTicks = 100)
    public static void nothingHangs(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        FakePlayer p = player(h, "wood_fix_3", new ItemStack(Items.IRON_AXE));
        BlockPos t = new BlockPos(3, 3, 12);
        h.setBlock(t.below(), Blocks.OAK_LOG);
        for (int i = 0; i < 3; i++) {
            h.setBlock(t.east(i), Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X));
            FallenLogs.get(lvl).mark(h.absolutePos(t.east(i)));
        }
        BlockPos under = h.absolutePos(t.below());
        p.moveTo(under.getX() + 0.5, under.getY(), under.getZ() - 1.5, 0, 0);
        p.gameMode.destroyBlock(under);

        BlockPos base = new BlockPos(7, 2, 5), ab = h.absolutePos(base);
        boolean grown = HungryCowFellTests.growOak(h, base, 13);
        p.moveTo(ab.getX() + 0.5, ab.getY(), ab.getZ() + 1.8, 180, 0);
        Chopping.chop(lvl, p, ab, 0, Direction.Axis.Y, 8, 1F);
        boolean cut = lvl.getBlockEntity(ab) instanceof FellingCutBlockEntity f && f.real();
        List<BlockPos> hit = new ArrayList<>(List.of(ab));
        Explosion ex = new Explosion(lvl, null, ab.getX() + 0.5, ab.getY() + 0.5, ab.getZ() - 1, 2, false, Explosion.BlockInteraction.DESTROY, hit);
        net.minecraftforge.event.ForgeEventFactory.onExplosionDetonate(lvl, ex, new ArrayList<>(), 4);
        for (BlockPos q : ex.getToBlow()) lvl.setBlock(q, Blocks.AIR.defaultBlockState(), 3);
        h.runAfterDelay(4, () -> {
            boolean hangs = h.getBlockState(t).is(Blocks.OAK_LOG), tree = lvl.getBlockState(ab.above(2)).is(Blocks.OAK_LOG);
            int n = bodies(h, base, 8);
            LOG.info("[тест] nothingHangs: стовбур висить {}, дуб {} із зарубкою {} — висить після вибуху {}, тіл {}", hangs, grown, cut, tree, n);
            lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(ab).inflate(14)).forEach(e -> e.discard());
            HungryCowFellTests.clear(h);
            h.assertTrue(!hangs, "повалений стовбур висить без опори");
            h.assertTrue(grown && cut && !tree && n >= 1, "дерево над зарубкою висить після вибуху");
            h.succeed();
        });
    }

    // Дерево пам'ятає свій пень: після удару сокирою, коли відламалась частина, і після виходу зі світу
    @GameTest(template = "arena", batch = "wood_fix", timeoutTicks = 60)
    public static void stumpRemembered(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        BlockPos a = h.absolutePos(new BlockPos(3, 2, 7));
        WoodBodyEntity e = Physics.spawnLog(lvl, a, 0, 4);
        e.body.pivot.set(a.getX(), a.getY(), a.getZ());
        e.body.fallDir.set(1, 0, 0);
        CompoundTag tag = e.saveWithoutId(new CompoundTag());
        WoodBodyEntity again = (WoodBodyEntity) e.getType().create(lvl);
        again.load(tag);
        boolean saved = again.body.fallDir.x == 1 && again.body.pivot.x == a.getX();
        BitSet last = new BitSet();
        last.set(3);
        boolean split = again.body.split(last).fallDir.x == 1;
        FakePlayer p = player(h, "wood_fix_4", new ItemStack(Items.IRON_AXE));
        p.moveTo(a.getX() + 1.5, a.getY(), a.getZ() + 2.5, 180, 0);
        var r = BodyChop.chop(lvl, p, e, 1, Direction.Axis.X, 8, 0.1F);
        var now = lvl.getEntitiesOfClass(WoodBodyEntity.class, new AABB(a).inflate(5));
        boolean chop = !now.isEmpty() && now.stream().allMatch(x -> x.body.fallDir.x == 1);
        LOG.info("[тест] stumpRemembered: збереження {}, відламане {}, удар {} → {}", saved, split, r, chop);
        now.forEach(x -> x.discard());
        h.assertTrue(saved && split && chop, "пень забуто: збереження " + saved + ", відламане " + split + ", удар " + chop);
        h.succeed();
    }

    // Колода на мотузці, а кінь ще не завантажився: мотузка чекає; зникла колода — повідець не пропадає, кінь знову швидкий
    // В'язанка дров не ставиться в тварину
    @GameTest(template = "arena", batch = "wood_fix_rope", timeoutTicks = 260)
    public static void ropeWaitsForHorse(GameTestHelper h) {
        TestWorld.calm(h);
        var lvl = h.getLevel();
        FakePlayer p = player(h, "wood_fix_5", ItemStack.EMPTY);
        BlockPos a = h.absolutePos(new BlockPos(2, 2, 4)), b = h.absolutePos(new BlockPos(2, 2, 10));
        WoodBodyEntity lost = Physics.spawnLog(lvl, a, 0, 2), kept = Physics.spawnLog(lvl, b, 0, 2);
        var horse = h.spawn(EntityType.HORSE, new BlockPos(5, 2, 10));
        horse.setNoAi(true);
        double speed = horse.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
        lost.ropeHorse = UUID.randomUUID();
        Rope.tie(kept, horse, new Vector3d(1.9, 0.5, 0.5), p, new ItemStack(Items.LEAD));
        BlockPos cow = new BlockPos(11, 2, 4);
        var pig = h.spawn(EntityType.PIG, cow);
        pig.setNoAi(true);
        ItemStack bundle = new ItemStack(Chopping.WOOD_BUNDLE.get());
        BlockPos ground = h.absolutePos(cow.below());
        ((WoodBundleItem) bundle.getItem()).useOn(new net.minecraft.world.item.context.UseOnContext(lvl, null, net.minecraft.world.InteractionHand.MAIN_HAND, bundle,
                new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(ground).add(0, 0.5, 0), Direction.UP, ground, false)));
        boolean inPig = h.getBlockState(cow).is(Chopping.WOOD_PILE.get());
        boolean[] waits = { false };
        double[] slow = { 0 };
        h.runAfterDelay(40, () -> {
            waits[0] = lost.ropeHorse != null;
            slow[0] = horse.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
            kept.discard();
        });
        h.runAfterDelay(160, () -> {
            double now = horse.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
            int leads = 0;
            for (ItemEntity i : lvl.getEntitiesOfClass(ItemEntity.class, new AABB(b).inflate(5, 3, 2.5))) if (i.getItem().is(Items.LEAD)) leads += i.getItem().getCount();
            LOG.info("[тест] ropeWaitsForHorse: чекає {}, порвалась потім {}; швидкість коня {} → {} → {}, повідців {}; в'язанка у свині {}", waits[0], lost.ropeHorse == null,
                    speed, slow[0], now, leads, inPig);
            lost.discard();
            horse.discard();
            pig.discard();
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(waits[0] && lost.ropeHorse == null, "мотузка: чекала " + waits[0] + ", порвалась " + (lost.ropeHorse == null));
            h.assertTrue(slow[0] < speed && Math.abs(now - speed) < 1e-6 && leads == 1, "кінь лишився повільним або повідець пропав: " + now + ", " + leads);
            h.assertTrue(!inPig, "в'язанка стала просто у свиню");
            h.succeed();
        });
    }
}
