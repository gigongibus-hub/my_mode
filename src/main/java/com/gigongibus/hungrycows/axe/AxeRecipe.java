package com.gigongibus.hungrycows.axe;

import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

/** Рубило + держак будь-де → сокира (Fij, 26.12: «просто об'єднати»). Звичайний рецепт не бачить розміру шматка — тому свій */
public class AxeRecipe extends CustomRecipe {
    public AxeRecipe(ResourceLocation id, CraftingBookCategory category) {
        super(id, category);
    }

    /** Держак, якщо в сітці рівно рубило й держак; інакше порожньо */
    private static ItemStack handle(CraftingContainer c) {
        ItemStack handle = ItemStack.EMPTY;
        boolean head = false;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack s = c.getItem(i);
            if (s.isEmpty()) continue;
            if (s.is(HandAxe.HEAD.get()) && !head) head = true;
            else if (handle.isEmpty() && HandAxe.isHandle(s)) handle = s;
            else return ItemStack.EMPTY;
        }
        return head ? handle : ItemStack.EMPTY;
    }

    @Override
    public boolean matches(CraftingContainer c, Level level) {
        return !handle(c).isEmpty();
    }

    @Override
    public ItemStack assemble(CraftingContainer c, RegistryAccess access) {
        ItemStack h = handle(c);
        return h.isEmpty() ? ItemStack.EMPTY : HandAxe.make(h);
    }

    @Override
    public boolean canCraftInDimensions(int w, int h) {
        return w * h >= 2;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return HandAxe.RECIPE.get();
    }
}
