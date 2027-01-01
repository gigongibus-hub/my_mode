package com.gigongibus.hungrycows.carve;

import com.gigongibus.hungrycows.HungryCowsMod;
import net.minecraft.world.item.Item;
import net.minecraftforge.registries.RegistryObject;

/**
 * РЕМЕСЛО (Fij, 16.11): зубила, креслення, деталі кружки й сама кружка. Сама різьба — `chop/Chiseling` (по колодах, шматках і деревах). Стару, на верстаку
 * (вікно й кубики), і киянку прибрано (Fij, 30.12): киянку зробимо наново; креслення — ще придумати, як працюють із новим зубилом, а доти деталі кружки —
 * лише з творчої вкладки. Їхні малюнки — `models_todo/blueprints/`.
 */
@net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = HungryCowsMod.MODID)
public final class Carving {
    private Carving() {
    }

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final int CHISEL_DURABILITY = 250;      // міцність зубила: −1 за удар (Fij, 1.01: «поки так, нагадаєш — може, змінимо»)

    // поперечний зріз удару (Fij, 1.01): мале 1 × 1, середнє 2 × 1, велике 3 × 1, широке 2 × 3
    public static final RegistryObject<Item> CHISEL = HungryCowsMod.ITEMS.register("chisel", () ->
            new ChiselItem(new Item.Properties().durability(CHISEL_DURABILITY), 2, 1));
    public static final RegistryObject<Item> CHISEL_SMALL = HungryCowsMod.ITEMS.register("chisel_small", () ->
            new ChiselItem(new Item.Properties().durability(CHISEL_DURABILITY), 1, 1));
    public static final RegistryObject<Item> CHISEL_WIDE = HungryCowsMod.ITEMS.register("chisel_wide", () ->
            new ChiselItem(new Item.Properties().durability(CHISEL_DURABILITY), 3, 2));
    public static final RegistryObject<Item> CHISEL_LARGE = HungryCowsMod.ITEMS.register("chisel_large", () ->
            new ChiselItem(new Item.Properties().durability(CHISEL_DURABILITY), 3, 1));
    // креслення (Fij: «поки текстура паперу з написами»), деталі й кружка (модель і текстура Fij)
    public static final RegistryObject<Item> MUG_BODY = HungryCowsMod.ITEMS.register("mug_body", () -> new CarvedPartItem(new Item.Properties()));
    public static final RegistryObject<Item> MUG_EARS = HungryCowsMod.ITEMS.register("mug_ears", () -> new CarvedPartItem(new Item.Properties()));
    public static final RegistryObject<Item> MUG_HANDLE = HungryCowsMod.ITEMS.register("mug_handle", () -> new CarvedPartItem(new Item.Properties()));
    public static final RegistryObject<Item> BLUEPRINT_MUG_BODY = HungryCowsMod.ITEMS.register("blueprint_mug_body", () ->
            new BlueprintItem("mug_body", MUG_BODY, new Item.Properties().stacksTo(1)));
    public static final RegistryObject<Item> BLUEPRINT_MUG_EARS = HungryCowsMod.ITEMS.register("blueprint_mug_ears", () ->
            new BlueprintItem("mug_ears", MUG_EARS, new Item.Properties().stacksTo(1)));
    public static final RegistryObject<Item> BLUEPRINT_MUG_HANDLE = HungryCowsMod.ITEMS.register("blueprint_mug_handle", () ->
            new BlueprintItem("mug_handle", MUG_HANDLE, new Item.Properties().stacksTo(1)));
    public static final RegistryObject<Item> MUG = HungryCowsMod.ITEMS.register("mug", () -> new MugItem(new Item.Properties()));
    // Fij (19.11): кружку більше НЕ складають у верстаку — лише склеюють смолою (пакет `glue/`)

    public static void init() {
    }

    /** Скільки разів можна випити з кружки такої точності */
    public static int usesFor(float q) {
        return Math.round(MugItem.MIN_USES + (MugItem.MAX_USES - MugItem.MIN_USES) * Math.max(0, Math.min(1, q)));
    }

    /** Старі світи пам'ятають заготовку на верстаку й киянку — їх більше немає, це не помилка */
    @net.minecraftforge.eventbus.api.SubscribeEvent
    public static void onMissing(net.minecraftforge.registries.MissingMappingsEvent e) {
        for (var key : java.util.List.of(net.minecraft.core.registries.Registries.BLOCK, net.minecraft.core.registries.Registries.ITEM, net.minecraft.core.registries.Registries.BLOCK_ENTITY_TYPE)) ignore(e, key);
    }

    private static <T> void ignore(net.minecraftforge.registries.MissingMappingsEvent e, net.minecraft.resources.ResourceKey<? extends net.minecraft.core.Registry<T>> key) {
        for (var m : e.getMappings(key, HungryCowsMod.MODID)) if (java.util.List.of("workpiece", "mallet").contains(m.getKey().getPath())) m.ignore();
    }
}
