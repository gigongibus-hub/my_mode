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

        // держак кладуть на блок звичайним ПКМ, пемза (блок) — у другій руці
        var floor = at.below();
        p.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 2);
        p.setItemInHand(InteractionHand.MAIN_HAND, raw.copy());
        p.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Pumice.Kind.ASH.item.get()));
        var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(floor).add(0, 0.5, 0), Direction.UP, floor, false);
        p.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, hit.getLocation());
        if (!com.gigongibus.hungrycows.phys.WoodPlacing.place(p, p.getMainHandItem(), hit)) h.fail("держак не ліг");
        // навівся на 3 пікселі повз — однаково знаходить; далеко — ні
        int[] f = HandAxe.find(h.getLevel(), hit.getLocation().add(0.2, 0, 0), HandAxe.AIM_NEAR, HandAxe::isRough);
        if (f == null || HandAxe.find(h.getLevel(), hit.getLocation().add(0.6, 0, 0.6), HandAxe.AIM_NEAR, HandAxe::isRough) != null) h.fail("не знайшов держак");
        var pos = new net.minecraft.core.BlockPos(f[0], f[1], f[2]);
        ItemStack stone = p.getOffhandItem();
        p.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        if (HandAxe.start(p, pos, f[3])) h.fail("шліфує без пемзи");
        p.setItemInHand(InteractionHand.MAIN_HAND, stone);
        if (!HandAxe.start(p, pos, f[3])) h.fail("не шліфує");
        // держак, що лежить фізичним тілом (косо після розрубу): від пемзи вирівнюється в купу й тоді шліфується
        var spot = at.offset(-4, 0, 3);
        var body = com.gigongibus.hungrycows.phys.WoodBodyEntity.spawnPiece(h.getLevel(), cutHandle(h, 13), new org.joml.Vector3d(spot.getX(), spot.getY(), spot.getZ()), new org.joml.Vector3d(), new org.joml.Vector3d());
        if (HandAxe.loose(body) == null) h.fail("фізичний держак не впізнав");
        HandAxe.lay(p, body);
        var near = net.minecraft.world.phys.Vec3.atBottomCenterOf(spot);
        if (!body.isRemoved() || HandAxe.find(h.getLevel(), near, 1.5, HandAxe::isRough) == null) h.fail("фізичний держак не ліг");
        h.getLevel().removeBlock(spot, false);
        int[] passes = { 0 }, sides = { 0 };
        boolean[] done = { false };
        h.onEachTick(() -> {
            if (done[0]) return;
            if (HandAxe.placed(h.getLevel(), pos, f[3]) != null) {
                if (HandAxe.pass(p)) sides[0]++;
                HandAxe.pass(p);                               // надто швидко — не зараховується
                passes[0]++;
                return;
            }
            done[0] = true;
            if (sides[0] != 4 || passes[0] < 4 * 2 * HandAxe.STROKES * HandAxe.PASS_EVERY - 2) h.fail("боків " + sides[0] + " за " + passes[0] + " тіків");
            // дошліфував — держак сам в інвентарі, на землі його вже немає (Fij, 26.12)
            HandAxe.finish(p);
            ItemStack smooth = ItemStack.EMPTY;
            for (ItemStack s : p.getInventory().items) if (HandAxe.isHandle(s)) smooth = s;
            if (smooth.isEmpty() || HandAxe.handleAt(h.getLevel(), pos, f[3]) != null) h.fail("гладкий держак не в інвентарі");
            ItemStack axe = craft(h, smooth, head);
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
            h.getLevel().removeBlock(pos, false);
            h.succeed();
        });
    }

    /** Держак з колоди, на якій був зруб (дерево валили сокирою), — теж держак (Fij, 27.12: «не можу відшліфувати палку») */
    @GameTest(template = "platform", batch = "axe")
    public static void handleFromNotchedLog(GameTestHelper h) {
        float[] low = new float[com.gigongibus.hungrycows.fell.Notch.CORNERS + 256];
        java.util.Arrays.fill(low, 0, com.gigongibus.hungrycows.fell.Notch.CORNERS, 8);
        WoodPiece w = WoodPiece.whole(Direction.Axis.Y, true, false, WoodPiece.OAK);
        w.carve = com.gigongibus.hungrycows.chop.Carve.of(low, null, 8, w);
        if (w.carve == null) h.fail("зрубу немає");
        WoodPiece half = w.split(Direction.Axis.X, 8, 0)[0];
        if (half.carve == null) h.fail("на половинці зруб пропав");
        WoodPiece stick = half.split(Direction.Axis.X, 1, 0)[0].split(Direction.Axis.Y, 13, 0)[0].split(Direction.Axis.Z, 1, 0)[0];
        if (!HandAxe.isHandle(stick) || !HandAxe.isRough(stick)) h.fail("не держак: " + stick.save());
        h.succeed();
    }

    private static int splinters(FakePlayer p, ItemStack axe) {
        p.setItemInHand(InteractionHand.MAIN_HAND, axe);
        int n = 0;
        for (int i = 0; i < 2000; i++) if (HandAxe.unlucky(p)) n++;
        return n;
    }
}
