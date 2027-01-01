package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.carry.Carrying;
import com.gigongibus.hungrycows.chop.Basin;
import com.gigongibus.hungrycows.chop.Garden;
import com.gigongibus.hungrycows.chop.Vessel;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPieceItem;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.gigongibus.hungrycows.weight.WoodWeight;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/** Земля й рослини у видовбаному дереві (Fij, 1.01) */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowGardenTests {
    private static final Logger LOG = LogUtils.getLogger();

    private static void put(FakePlayer p, BlockPos pos, Item i, double x, double y, double z) {
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(i, 2));
        HungryCowVesselTests.click(p, pos, x, y, z);
    }

    private static int plants(WoodPileBlockEntity be) {
        int n = 0;
        for (WoodPiece w : be.pieces()) if (w.garden != null) for (Garden.Bed b : w.garden.beds) {
            n += b.plants.size();
            for (Garden.Plant p : b.plants) if (b.top(p.x(), p.z()) != p.y()) return -100;      // стебло не над землею
        }
        return n;
    }

    private static int drops(GameTestHelper h, BlockPos pos, Item i) {
        return h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2), e -> e.getItem().is(i)).stream().mapToInt(e -> e.getItem().getCount()).sum();
    }

    // 1. Засипав, посадив, забрав, вибрав лопатою; котра рослина на чому; малий горщик — лише дрібні; скільки влазить; дірочка в дні не заважає
    @GameTest(template = "arena", batch = "garden", timeoutTicks = 40)
    public static void soilAndPlants(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos at = new BlockPos(4, 2, 4), pos = h.absolutePos(at);
        WoodPiece pot = HungryCowVesselTests.tub(7, 8, 7).carved(HungryCowVesselTests.box(3, 0, 3, 4, 1, 4)).get(0);      // дірочка в дні, як у горщика
        WoodPileBlockEntity be = HungryCowVesselTests.pile(h, at, pot);
        FakePlayer p = HungryCowVesselTests.player(h, ItemStack.EMPTY, Vec3.atCenterOf(pos).add(0, 2, 0.1), Vec3.atCenterOf(pos));
        put(p, pos, Items.DIRT, 3.5, 1, 2.5);
        Garden g = be.pieces().get(0).garden;
        h.assertTrue(g != null && Math.abs(g.litres() - (5 * 5 * 7 + 1) * Basin.LITRES) < 0.01 && p.getMainHandItem().getCount() == 1, "земля: " + (g == null ? "-" : g.litres()));
        double top = be.shape().max(Direction.Axis.Y);
        put(p, pos, Items.OAK_SAPLING, 3.5, 8, 3.5);
        h.assertTrue(plants(be) == 0, "саджанець у малому горщику");
        put(p, pos, Items.CACTUS, 3.5, 8, 3.5);
        h.assertTrue(plants(be) == 0, "кактус на землі");
        put(p, pos, Items.POPPY, 1.5, 8, 1.5);
        h.assertTrue(plants(be) == 1 && p.getMainHandItem().getCount() == 1, "мак");
        Garden.Plant poppy = be.pieces().get(0).garden.beds.get(0).plants.get(0);
        h.assertTrue(poppy.x() == 1 && poppy.z() == 1 && poppy.y() == 7, "не там, куди клацнув: " + poppy);
        for (int i = 0; i < 9; i++) put(p, pos, Items.DANDELION, 1.5 + i % 3 * 2, 8, 1.5 + i / 3 * 2);
        int small = plants(be);
        // порожньою рукою по рослині — забрав
        p.getInventory().clearContent();
        HungryCowVesselTests.click(p, pos, 1.5, 8, 1.5);
        h.assertTrue(plants(be) == small - 1 && p.getInventory().countItem(Items.POPPY) == 1, "забрав мак: " + plants(be));
        p.getInventory().clearContent();
        put(p, pos, Items.IRON_SHOVEL, 5.5, 8, 3.5);
        h.assertTrue(be.pieces().get(0).garden == null && p.getInventory().countItem(Items.DIRT) == 1 && p.getInventory().countItem(Items.DANDELION) == small - 1, "лопатою");
        // велика: різні рослини, великі теж
        WoodPileBlockEntity big = HungryCowVesselTests.pile(h, at.offset(3, 0, 0), HungryCowVesselTests.tub(16, 16, 16));
        BlockPos b = pos.offset(3, 0, 0);
        put(p, b, Items.GRASS_BLOCK, 8, 1, 8);
        Item[] kinds = { Items.OAK_SAPLING, Items.ROSE_BUSH, Items.POPPY, Items.FERN, Items.GRASS, Items.TALL_GRASS, Items.AZALEA, Items.SWEET_BERRIES, Items.BLUE_ORCHID, Items.CACTUS };
        for (int i = 0; i < 36; i++) put(p, b, kinds[i % kinds.length], 1.5 + i % 6 * 2.5, 16, 1.5 + i / 6 * 2.5);
        int many = plants(big);
        h.assertTrue(small == 1 || small == 4, "у малому: " + small);
        h.assertTrue(many == 9 && big.pieces().get(0).garden.beds.get(0).plants.stream().noneMatch(x -> x.block() == Blocks.CACTUS), "у великому: " + many);
        h.assertTrue(Garden.grows(Blocks.CACTUS, Blocks.SAND) && Garden.grows(Blocks.DEAD_BUSH, Blocks.RED_SAND) && Garden.grows(Blocks.NETHER_WART, Blocks.SOUL_SAND) && Garden.grows(Blocks.CRIMSON_FUNGUS, Blocks.CRIMSON_NYLIUM)
                && Garden.grows(Blocks.RED_MUSHROOM, Blocks.MYCELIUM) && !Garden.grows(Blocks.POPPY, Blocks.SAND) && !Garden.grows(Blocks.SEAGRASS, Blocks.DIRT) && !Garden.grows(Blocks.LILY_PAD, Blocks.DIRT), "на чому росте");
        LOG.info("[тест] soilAndPlants: верх {}, у малому {}, у великому {}", top, small, many);
        h.assertTrue(top == 0.5, "земля не тверда: " + top);
        h.succeed();
    }

    // 2. Повернув, поклав, забрав, зламав, різав: нічого не губиться й не подвоюється
    @GameTest(template = "arena", batch = "garden", timeoutTicks = 60)
    public static void gardenCarried(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos at = new BlockPos(4, 2, 10), pos = h.absolutePos(at);
        WoodPileBlockEntity be = HungryCowVesselTests.pile(h, at, HungryCowVesselTests.tub(14, 6, 8));
        FakePlayer p = HungryCowVesselTests.player(h, ItemStack.EMPTY, Vec3.atCenterOf(pos).add(0, 2, 0.1), Vec3.atCenterOf(pos));
        Vessel.put(be, be.pieces().get(0), new Vessel.Liquid(Vessel.WATER, 30));
        put(p, pos, Items.DIRT, 7, 1, 4);
        h.assertTrue(HungryCowVesselTests.water(be) < 0.1F && be.pieces().get(0).garden != null, "вода під землею: " + HungryCowVesselTests.water(be));
        put(p, pos, Items.POPPY, 2.5, 6, 3.5);
        put(p, pos, Items.ALLIUM, 11.5, 6, 5.5);
        WoodPiece w = be.pieces().get(0);
        for (int i = 0; i < 4; i++) {
            WoodPiece r = w.rotated(new org.joml.Matrix3d().rotateY(i * Math.PI / 2));
            for (Garden.Plant q : r.garden.beds.get(0).plants) h.assertTrue(r.garden.beds.get(0).top(q.x(), q.z()) == q.y(), "поворот " + i + ": " + q);
        }
        WoodPiece saved = WoodPiece.load(w.save());
        h.assertTrue(saved.garden.litres() == w.garden.litres() && saved.garden.beds.get(0).plants.equals(w.garden.beds.get(0).plants), "збереження");
        p.getInventory().clearContent();
        HungryCowVesselTests.click(p, pos, 7, 6, 0.5);                 // по вінцях — забрати посудину
        ItemStack s = ItemStack.EMPTY;
        for (ItemStack x : p.getInventory().items) if (x.getItem() instanceof WoodPieceItem) s = x;
        h.assertTrue(!s.isEmpty() && WoodPieceItem.piece(s).garden != null && WoodPieceItem.piece(s).garden.beds.get(0).plants.size() == 2 && !WoodPieceItem.stacks(s, s.copy()), "в інвентарі: " + s);
        h.assertTrue(h.getLevel().getBlockState(pos).isAir() && drops(h, pos, Items.DIRT) == 0, "випало, коли забрав");
        p.getInventory().clearContent();
        p.setItemInHand(InteractionHand.MAIN_HAND, s);
        p.setYRot(90);
        HungryCowVesselTests.click(p, pos.below(), 8, 16, 8);
        be = (WoodPileBlockEntity) h.getLevel().getBlockEntity(pos);
        h.assertTrue(be != null && plants(be) == 2 && be.pieces().get(0).sy == 6, "поставив");
        // різав стінку зовні — земля на місці; відрізав кінець — висипалась один раз
        be.setPieces(new ArrayList<>(be.pieces().get(0).carved(List.of(new int[]{ 0, 5, 0 }))));
        h.assertTrue(plants(be) == 2 && drops(h, pos, Items.DIRT) == 0, "після зубила");
        be.setPieces(new ArrayList<>(List.of(be.pieces().get(0).split(Direction.Axis.X, 4, 0))));
        h.assertTrue(plants(be) == 0 && drops(h, pos, Items.DIRT) == 1 && drops(h, pos, Items.POPPY) == 1 && drops(h, pos, Items.ALLIUM) == 1, "після розрубу: " + drops(h, pos, Items.DIRT));
        // велика: лише в руках; упустив — усе випало; зламав сокирою — теж по одному
        BlockPos b = pos.offset(6, 0, 0);
        WoodPileBlockEntity big = HungryCowVesselTests.pile(h, at.offset(6, 0, 0), HungryCowVesselTests.tub(16, 16, 16));
        put(p, b, Items.PODZOL, 8, 1, 8);
        put(p, b, Items.SPRUCE_SAPLING, 8, 16, 8);
        double kg = WoodWeight.kg(big.pieces().get(0));
        p.getInventory().clearContent();
        HungryCowVesselTests.click(p, b, 8, 16, 0.5);
        h.assertTrue(plants(big) == 1 && p.getMainHandItem().isEmpty(), "важка влізла в інвентар");
        p.setPos(b.getX() + 0.5, b.getY(), b.getZ() - 1.5);
        p.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(b));
        p.setShiftKeyDown(true);
        h.assertTrue(Carrying.take(p, b) && WoodPieceItem.piece(Carrying.held(p)).garden != null && drops(h, b, Items.PODZOL) == 0, "у руки, " + kg);
        h.assertTrue(Carrying.place(p, new BlockHitResult(Vec3.atCenterOf(b.below()).add(0, 0.5, 0), Direction.UP, b.below(), false)) && plants((WoodPileBlockEntity) h.getLevel().getBlockEntity(b)) == 1, "поставив велику");
        h.assertTrue(Carrying.take(p, b), "узяв знову");
        Carrying.drop(p);
        h.assertTrue(drops(h, p.blockPosition(), Items.PODZOL) == 1 && drops(h, p.blockPosition(), Items.SPRUCE_SAPLING) == 1, "упустив");
        LOG.info("[тест] gardenCarried: велика із землею {} кг", Math.round(kg));
        h.succeed();
    }

    // 3. Діжка на чотири блоки: у кожному блоці своя земля; зламав один — висипалась лише його
    @GameTest(template = "arena", batch = "garden_big", timeoutTicks = 40)
    public static void fourSoils(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos at = new BlockPos(5, 2, 5), pos = h.absolutePos(at);
        WoodPileBlockEntity[] all = HungryCowVesselTests.barrel(h, at, true);
        FakePlayer p = HungryCowVesselTests.player(h, ItemStack.EMPTY, Vec3.atCenterOf(pos).add(0, 2, 0.1), Vec3.atCenterOf(pos));
        Item[] soils = { Items.DIRT, Items.SAND, Items.SOUL_SAND, Items.MOSS_BLOCK }, plants = { Items.OAK_SAPLING, Items.CACTUS, Items.NETHER_WART, Items.SUNFLOWER };
        for (int i = 0; i < 4; i++) {
            BlockPos b = pos.offset(i & 1, 0, i >> 1);
            put(p, b, soils[i], 8, 1, 8);
            put(p, b, plants[i], 8, 16, 8);
            Garden g = all[i].pieces().get(0).garden;
            h.assertTrue(g != null && Math.abs(g.litres() - 15 * 15 * 15 * Basin.LITRES) < 0.01 && plants(all[i]) == 1, i + ": " + (g == null ? "немає землі" : g.litres() + " рослин " + plants(all[i])));
        }
        h.getLevel().destroyBlock(pos.offset(1, 0, 0), true);
        h.assertTrue(drops(h, pos, Items.SAND) == 1 && drops(h, pos, Items.CACTUS) == 1 && drops(h, pos, Items.DIRT) == 0 && plants(all[0]) == 1, "зламав чверть");
        for (ItemEntity e : h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(3))) if (e.getItem().getItem() instanceof WoodPieceItem)
            h.assertTrue(WoodPieceItem.piece(e.getItem()).garden == null, "земля подвоїлась");
        h.succeed();
    }
}
