package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.carry.Carrying;
import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.gigongibus.hungrycows.phys.WoodBodyEntity;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayerFactory;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/** Дерево в руках (Fij, 24.12): ламає лише сокира, в інвентар — до половини блока, важче — в руках */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowCarryTests {
    private static final Logger LOG = LogUtils.getLogger();

    /** Гравець, що присів за 1,5 бл. на захід від середини блока й дивиться на нього */
    private static ServerPlayer player(GameTestHelper h, String name, BlockPos at, ItemStack hand) {
        var p = FakePlayerFactory.get(h.getLevel(), new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)), name));
        p.getInventory().clearContent();
        p.getAbilities().instabuild = false;
        p.setItemInHand(InteractionHand.MAIN_HAND, hand);
        p.setShiftKeyDown(true);
        look(p, h.absolutePos(at));
        return p;
    }

    private static void look(ServerPlayer p, BlockPos b) {
        p.moveTo(b.getX() - 1.5, b.getY(), b.getZ() + 0.5, -90, 0);
        p.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(b));
    }

    private static BlockHitResult top(BlockPos b) {
        return new BlockHitResult(new Vec3(b.getX() + 0.5, b.getY() + 1, b.getZ() + 0.5), Direction.UP, b, false);
    }

    private static List<WoodBodyEntity> bodies(GameTestHelper h, BlockPos at, double r) {
        return h.getLevel().getEntitiesOfClass(WoodBodyEntity.class, new AABB(h.absolutePos(at)).inflate(r));
    }

    // 1. Рукою й кайлом колода не ламається; сокирою — ламається, але не предметом, а колодою поруч; березу рукою — як раніше
    @GameTest(template = "arena", batch = "chop_carry", timeoutTicks = 100)
    public static void onlyAxeBreaksWood(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos at = new BlockPos(3, 3, 3), birch = new BlockPos(3, 2, 11);
        h.setBlock(at.below(), Blocks.STONE);
        h.setBlock(at, Blocks.OAK_LOG);
        h.setBlock(birch, Blocks.BIRCH_LOG);
        var p = player(h, "carry_axe", at, ItemStack.EMPTY);
        BlockPos abs = h.absolutePos(at);
        float hand = h.getBlockState(at).getDestroyProgress(p, h.getLevel(), abs);
        boolean byHand = p.gameMode.destroyBlock(abs);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
        boolean byPick = p.gameMode.destroyBlock(abs), birchHand = p.gameMode.destroyBlock(h.absolutePos(birch));
        boolean still = h.getBlockState(at).is(Blocks.OAK_LOG);
        ItemStack axe = new ItemStack(Items.IRON_AXE);
        p.setItemInHand(InteractionHand.MAIN_HAND, axe);
        float withAxe = h.getBlockState(at).getDestroyProgress(p, h.getLevel(), abs);
        p.gameMode.destroyBlock(abs);
        h.runAfterDelay(50, () -> {
            boolean gone = h.getBlockState(at).isAir();
            long items = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(abs).inflate(5)).stream().filter(e -> Carrying.heavy(Carrying.fraction(e.getItem()))).count();
            int logs = bodies(h, at, 4).size();
            for (BlockPos b : BlockPos.betweenClosed(abs.offset(-3, -2, -3), abs.offset(3, 2, 3))) if (h.getLevel().getBlockState(b).is(Blocks.OAK_LOG)) logs++;
            LOG.info("[тест] onlyAxeBreaksWood: рукою {} ({}), кайлом {}, ціла {}, сокира {} знос {}, зникла {}, предметів {}, колод поруч {}, береза рукою {}",
                    byHand, hand, byPick, still, withAxe, axe.getDamageValue(), gone, items, logs, birchHand);
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(!byHand && !byPick && still && hand <= 0, "ламається без сокири");
            h.assertTrue(gone && withAxe > 0 && axe.getDamageValue() == 1 && birchHand, "сокирою не зламалась (або береза рукою)");
            h.assertTrue(items == 0 && logs == 1, "колода мала випасти однією колодою, не предметом: " + items + " / " + logs);
            h.succeed();
        });
    }

    // 2. Присів + R — у руках, повільніший; ПКМ — блок, вісь від грані; кинув — летить уперед; ударили — випала
    @GameTest(template = "arena", batch = "chop_carry", timeoutTicks = 200)
    public static void carryPlaceTossDrop(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos at = new BlockPos(4, 2, 7), to = new BlockPos(4, 1, 9);
        h.setBlock(at, Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X));
        com.gigongibus.hungrycows.weight.WetLogs.put(h.getLevel(), h.absolutePos(at), com.gigongibus.hungrycows.weight.Moist.of(0));       // суха: свіжу не підняти (Fij, 28.12)
        var p = player(h, "carry_take", at, ItemStack.EMPTY);
        double was = p.getAttributeValue(Attributes.MOVEMENT_SPEED);
        p.setShiftKeyDown(false);
        boolean standing = Carrying.take(p, h.absolutePos(at));
        p.setShiftKeyDown(true);
        boolean took = Carrying.take(p, h.absolutePos(at)), gone = h.getBlockState(at).isAir();
        double slow = p.getAttributeValue(Attributes.MOVEMENT_SPEED) / was;
        look(p, h.absolutePos(to));
        p.setShiftKeyDown(false);
        boolean placed = Carrying.place(p, top(h.absolutePos(to)));
        boolean there = h.getBlockState(to.above()).is(Blocks.STRIPPED_SPRUCE_LOG) && h.getBlockState(to.above()).getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Y;
        double back = p.getAttributeValue(Attributes.MOVEMENT_SPEED) / was;
        boolean empty = !Carrying.busy(p) && p.getInventory().isEmpty();
        // кинути
        p.setShiftKeyDown(true);
        look(p, h.absolutePos(to.above()));
        boolean again = Carrying.take(p, h.absolutePos(to.above()));
        p.moveTo(p.getX(), p.getY(), p.getZ(), -90, 0);
        double x0 = p.getX();
        Carrying.toss(p);
        var fly = bodies(h, to, 4);
        h.runAfterDelay(80, () -> {
            double far = -1;
            for (var e : fly) far = Math.max(far, e.position().x - x0);
            BlockPos lies = null;
            for (int x = 0; x < 15 && lies == null; x++) for (int z = 0; z < 15; z++) if (h.getBlockState(new BlockPos(x, 2, z)).is(Blocks.STRIPPED_SPRUCE_LOG)) lies = new BlockPos(x, 2, z);
            // ударили (урон справжньою подією — тестовий гравець невразливий)
            BlockPos third = new BlockPos(4, 2, 12);
            h.setBlock(third, Blocks.OAK_LOG);
            com.gigongibus.hungrycows.weight.WetLogs.put(h.getLevel(), h.absolutePos(third), com.gigongibus.hungrycows.weight.Moist.of(0));
            look(p, h.absolutePos(third));
            boolean t3 = Carrying.take(p, h.absolutePos(third));
            net.minecraftforge.common.ForgeHooks.onLivingDamage(p, h.getLevel().damageSources().starve(), 1);
            boolean starving = Carrying.busy(p);
            net.minecraftforge.common.ForgeHooks.onLivingDamage(p, h.getLevel().damageSources().mobAttack(new net.minecraft.world.entity.monster.Zombie(h.getLevel())), 2);
            boolean dropped = !Carrying.busy(p);
            int body = bodies(h, third, 3).size();
            LOG.info("[тест] carryPlaceTossDrop: не присівши {}, узяв {} {}, швидкість ×{} → ×{}, поставив {} {}, руки порожні {}, кинув {} — {} бл., лежить {}; від голоду тримає {}, від удару випала {} ({} тіл)",
                    standing, took, gone, slow, back, placed, there, empty, again, far, lies, starving, dropped, body);
            HungryCowFellTests.clear(h, 0);
            h.assertTrue(!standing && took && gone, "не взялась (або взялась не присівши)");
            h.assertTrue(Math.abs(slow - (1 - Carrying.slow(com.gigongibus.hungrycows.weight.WoodWeight.SPRUCE_DRY))) < 0.01 && Math.abs(back - 1) < 0.01, "швидкість: " + slow + " / " + back);
            h.assertTrue(placed && there && empty, "не поставилась блоком");
            h.assertTrue(again && far > 2, "не кинулась: " + far);
            h.assertTrue(t3 && starving && dropped && body == 1, "від удару не випала");
            h.succeed();
        });
    }

    // 3. Купа: половинка — в інвентар, більша — лише в руки; перев'язана важка — цілою; дерево, що росте, не підняти
    @GameTest(template = "arena", batch = "chop_carry_tree", timeoutTicks = 100)
    public static void halfToPocketBiggerToHands(GameTestHelper h) {
        TestWorld.calm(h);
        BlockPos at = new BlockPos(3, 2, 3);
        BlockPos abs = h.absolutePos(at);
        WoodPiece[] kinds = { new WoodPiece(0, 0, 0, 8, 16, 16, Direction.Axis.Y), new WoodPiece(0, 0, 0, 10, 16, 16, Direction.Axis.Y) };
        boolean[] pocket = new boolean[2], hands = new boolean[2], back = new boolean[2];
        var p = player(h, "carry_pile", at, ItemStack.EMPTY);
        for (int i = 0; i < 2; i++) {
            for (int way = 0; way < 2; way++) {
                h.setBlock(at, Chopping.WOOD_PILE.get());
                var pile = (WoodPileBlockEntity) h.getBlockEntity(at);
                pile.pieces().add(kinds[i].copy());
                pile.changed();
                p.getInventory().clearContent();
                if (way == 0) {
                    p.setShiftKeyDown(false);
                    h.getBlockState(at).use(h.getLevel(), p, InteractionHand.MAIN_HAND, new BlockHitResult(new Vec3(abs.getX(), abs.getY() + 0.5, abs.getZ() + 0.5), Direction.WEST, abs, false));
                    pocket[i] = p.getInventory().countItem(Chopping.WOOD_PIECE.get()) == 1;
                } else {
                    p.setShiftKeyDown(true);
                    boolean got = Carrying.take(p, abs);
                    hands[i] = got && Carrying.busy(p);
                    if (i == 0) h.assertTrue(got && p.getInventory().countItem(Chopping.WOOD_PIECE.get()) == 1, "R: легкий шматок не в інвентарі");
                    if (hands[i]) back[i] = Carrying.place(p, top(abs.below())) && h.getBlockEntity(at) instanceof WoodPileBlockEntity b && b.pieces().size() == 1 && b.pieces().get(0).volume() == kinds[i].volume();
                }
                h.setBlock(at, Blocks.AIR);
            }
        }
        // в'язанка на 3/4 блока (суха)
        h.setBlock(at, Chopping.WOOD_PILE.get());
        var pile = (WoodPileBlockEntity) h.getBlockEntity(at);
        pile.pieces().add(new WoodPiece(0, 0, 0, 8, 16, 16, Direction.Axis.Y));
        pile.pieces().add(new WoodPiece(8, 0, 0, 4, 16, 16, Direction.Axis.Y));
        for (WoodPiece w : pile.pieces()) w.moist = com.gigongibus.hungrycows.weight.Moist.of(0);
        pile.setStrings(WoodPileBlockEntity.STRINGS_TO_TIE);
        p.setShiftKeyDown(true);
        boolean bundle = Carrying.take(p, abs), bundleBack = Carrying.place(p, top(abs.below())) && h.getBlockEntity(at) instanceof WoodPileBlockEntity b && b.tied() && b.pieces().size() == 2;
        // дерево
        BlockPos base = new BlockPos(9, 2, 9);
        boolean grown = HungryCowFellTests.growOak(h, base, 7), treeTaken = false;
        for (int y = 0; y < 3; y++) { look(p, h.absolutePos(base.above(y))); treeTaken |= Carrying.take(p, h.absolutePos(base.above(y))); }
        LOG.info("[тест] halfToPocketBiggerToHands: половинка — інвентар {}, руки {}; 10/16 — інвентар {}, руки {}, назад {}; в'язанка {} {}; дерево {} взялось {}",
                pocket[0], hands[0], pocket[1], hands[1], back[1], bundle, bundleBack, grown, treeTaken);
        HungryCowFellTests.clear(h, 0);
        h.assertTrue(pocket[0] && !hands[0], "половинка має йти в інвентар");
        h.assertTrue(!pocket[1] && hands[1] && back[1], "більша за половину — лише в руки й назад тією ж");
        h.assertTrue(bundle && bundleBack, "важка в'язанка не взялась або не стала назад");
        h.assertTrue(grown && !treeTaken, "колоду з дерева, що росте, взято в руки");
        h.succeed();
    }
}
