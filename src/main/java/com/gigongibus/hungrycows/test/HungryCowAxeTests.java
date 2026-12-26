package com.gigongibus.hungrycows.test;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.axe.HandAxe;
import com.gigongibus.hungrycows.chop.Chopping;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPieceItem;
import com.gigongibus.hungrycows.pumice.Pumice;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Сокира своїми руками (Fij, 26.12): держак 1 × 1 × 13, шліфування пемзою, збірка, скалки */
@GameTestHolder(HungryCowsMod.MODID)
@PrefixGameTestTemplate(false)
public class HungryCowAxeTests {
    /** Вирубати держак з колоди — справжніми розрубами */
    private static WoodPiece cutHandle(GameTestHelper h, int length) {
        List<WoodPiece> l = new ArrayList<>(List.of(WoodPiece.whole(Direction.Axis.X, true, false, WoodPiece.OAK)));
        for (int[] c : new int[][]{ { 2, 8 }, { 2, 1 }, { 1, 8 }, { 1, 1 }, { 0, length } }) {
            Chopping.Result r = Chopping.chopPieces(l, 0, Direction.Axis.values()[c[0]], c[1], 1, h.getLevel().random);
            if (r != Chopping.Result.CLEAN && r != Chopping.Result.HARD) h.fail("розруб " + c[0] + "/" + c[1] + ": " + r);
        }
        return l.get(0);
    }

    private static ItemStack craft(GameTestHelper h, ItemStack... in) {
        var menu = new net.minecraft.world.inventory.AbstractContainerMenu(null, 0) {
            public ItemStack quickMoveStack(net.minecraft.world.entity.player.Player p, int i) { return ItemStack.EMPTY; }
            public boolean stillValid(net.minecraft.world.entity.player.Player p) { return true; }
        };
        var c = new TransientCraftingContainer(menu, 2, 2, NonNullList.withSize(4, ItemStack.EMPTY));
        for (int i = 0; i < in.length; i++) c.setItem(i, in[i]);
        return h.getLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, c, h.getLevel())
                .map(r -> r.assemble(c, h.getLevel().registryAccess())).orElse(ItemStack.EMPTY);
    }

    @GameTest(template = "arena", batch = "axe", timeoutTicks = 500)
    public static void handleSandAxe(GameTestHelper h) {
        TestWorld.calm(h);
        FakePlayer p = new FakePlayer(h.getLevel(), new GameProfile(UUID.randomUUID(), "sander"));
        var at = h.absolutePos(new net.minecraft.core.BlockPos(7, 2, 7));
        p.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        ItemStack raw = WoodPieceItem.of(cutHandle(h, 13)), shorter = WoodPieceItem.of(cutHandle(h, 12)), head = new ItemStack(HandAxe.HEAD.get());
        if (!HandAxe.isHandle(raw) || HandAxe.isHandle(shorter)) h.fail("держак: 13 — " + HandAxe.isHandle(raw) + ", 12 — " + HandAxe.isHandle(shorter));
        ItemStack rough = craft(h, head, raw);
        if (!rough.is(Items.IRON_AXE) || HandAxe.rough(rough) != 4) h.fail("шорстка сокира: " + rough + " " + rough.getTag());
        if (!craft(h, head, shorter).isEmpty() || !craft(h, raw).isEmpty() || !craft(h, head, raw, raw.copy()).isEmpty()) h.fail("зайвий рецепт");

        raw.setCount(3);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Pumice.Kind.RED.piece.get()));
        p.setItemInHand(InteractionHand.OFF_HAND, raw);
        if (!HandAxe.canSand(p)) h.fail("не шліфує");
        p.setItemInHand(InteractionHand.MAIN_HAND, raw);                                   // навпаки й блоком — теж
        p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Pumice.Kind.ASH.item.get()));
        if (HandAxe.handleHand(p) != InteractionHand.MAIN_HAND || !HandAxe.canSand(p)) h.fail("навпаки не шліфує");
        HandAxe.start(p);
        if (p.getMainHandItem().getCount() != 1) h.fail("у правій руці не один держак");
        p.getInventory().clearContent();
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Pumice.Kind.RED.piece.get()));
        raw.setCount(3);
        p.setItemInHand(InteractionHand.OFF_HAND, raw);
        HandAxe.start(p);
        if (p.getOffhandItem().getCount() != 1) h.fail("у лівій руці не один держак");
        int[] passes = { 0 }, sides = { 0 };
        boolean[] done = { false };
        h.onEachTick(() -> {
            if (done[0]) return;
            if (HandAxe.canSand(p)) {
                if (HandAxe.pass(p)) sides[0]++;
                HandAxe.pass(p);                               // надто швидко — не зараховується
                passes[0]++;
                return;
            }
            done[0] = true;
            if (sides[0] != 4 || passes[0] < 4 * 2 * HandAxe.STROKES * HandAxe.PASS_EVERY - 2) h.fail("боків " + sides[0] + " за " + passes[0] + " тіків");
            ItemStack smooth = p.getOffhandItem(), axe = craft(h, smooth, head);
            if (!axe.is(Items.IRON_AXE) || axe.hasTag() && HandAxe.rough(axe) != 0) h.fail("гладка сокира: " + axe.getTag());
            WoodPiece saved = WoodPiece.load(WoodPieceItem.piece(smooth).save());
            if (saved.sandedSides() != 4 || saved.reoriented(new int[]{ 1, 0, 2 }).sandedSides() != 4 || WoodPieceItem.stacks(smooth, raw)) h.fail("гладкість не зберігається");
            int a = splinters(p, axe), b = splinters(p, rough);
            if (a != 0 || b < 55 || b > 150) h.fail("скалки з 2000 ударів: гладка " + a + ", шорстка " + b);
            var pig = h.spawnWithNoFreeWill(net.minecraft.world.entity.EntityType.PIG, new net.minecraft.core.BlockPos(4, 2, 4));
            float hp = pig.getHealth();
            pig.hurt(HandAxe.splinterSource(h.getLevel()), HandAxe.SPLINTER_DAMAGE);     // сам вид урону є і б'є на ½ серця
            if (hp - pig.getHealth() != 1) h.fail("скалка: " + (hp - pig.getHealth()));
            pig.discard();
            h.succeed();
        });
    }

    private static int splinters(FakePlayer p, ItemStack axe) {
        p.setItemInHand(InteractionHand.MAIN_HAND, axe);
        int n = 0;
        for (int i = 0; i < 2000; i++) if (HandAxe.unlucky(p)) n++;
        return n;
    }
}
