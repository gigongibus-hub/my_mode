package com.gigongibus.hungrycows.pumice;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.ModEntities;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraftforge.registries.RegistryObject;

import java.util.ArrayList;
import java.util.List;

/**
 * ПЕМЗА (Fij, 26.12: «пенза»; текстури Fij — `textures/block/pumice/`, `textures/item/pumice/`). Сім видів, кожен — блок і шматок.
 * Падає, як пісок і гравій, а у воді НЕ тоне: спливає, гойдається, пливе за течією; у спокійній воді стає блоком на поверхні.
 * У світі сама поки не з'являється (Fij) — лише творчий інвентар.
 */
public final class Pumice {
    private Pumice() {
    }

    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final float STRENGTH = 0.9F;            // міцність: крихка, м'якша за камінь (1,5)
    public static final float RESISTANCE = 0.9F;          // від вибуху
    static final double GRAVITY = 0.04;                   // падіння за тік — як у піску
    static final double AIR_DRAG = 0.98;                  // опір повітря — як у піску
    static final double FLOAT_DEPTH = 0.9;                // яка частка блока під водою, коли плаває спокійно (верх ледь над водою)
    static final double RISE = 0.25;                      // як сильно виштовхує, коли занурена глибше
    static final double WATER_DRAG = 0.85;                // опір води, коли вся під водою
    static final double BOB_DRAG = 0.93;                  // опір, коли гойдається на поверхні (більше — гойдається довше)
    static final double WATERFALL_LIFT = 0.5;             // у водоспаді вода майже не тримає (частка звичайного)
    static final double CURRENT = 0.014;                  // як тягне течія — як предмети
    static final double SIDE_DRAG = 0.92;                 // опір води вбік
    static final double SLIDE_DEPTH = 0.4;                // з якої глибини течія тягне пемзу по дну
    static final double CENTER_PULL = 0.004;              // у спокійній воді поволі стає рівно в клітинку
    static final double STILL = 0.012;                    // повільніше цього — «зупинилась», бл./тік
    static final int SETTLE_TICKS = 20;                   // стільки спокою — і стає блоком (1 с)
    static final double SPLASH_FROM = 0.2;                // з якої швидкості падіння у воду — сплеск

    public enum Kind {
        GRAY(MapColor.COLOR_GRAY, 0x55554F), RED(MapColor.TERRACOTTA_RED, 0x4E4040), BLUE(MapColor.TERRACOTTA_BLUE, 0x3A4448),
        ASH(MapColor.STONE, 0x555555), BLACK(MapColor.COLOR_BLACK, 0x2A2A2A), BROWN(MapColor.TERRACOTTA_BROWN, 0x3E342C),
        LIGHT(MapColor.SAND, 0x77725F);

        public final RegistryObject<Block> block;
        public final RegistryObject<Item> item, piece;

        Kind(MapColor map, int dust) {
            String id = "pumice_" + name().toLowerCase(java.util.Locale.ROOT);
            block = HungryCowsMod.BLOCKS.register(id, () -> new PumiceBlock(dust,
                    BlockBehaviour.Properties.of().mapColor(map).strength(STRENGTH, RESISTANCE).sound(SoundType.TUFF)));
            item = HungryCowsMod.ITEMS.register(id, () -> new BlockItem(block.get(), new Item.Properties()));
            piece = HungryCowsMod.ITEMS.register(id + "_piece", () -> new Item(new Item.Properties()));
        }
    }

    public static final RegistryObject<EntityType<PumiceEntity>> ENTITY = ModEntities.ENTITIES.register("pumice", () ->
            EntityType.Builder.<PumiceEntity>of(PumiceEntity::new, MobCategory.MISC).sized(0.98F, 0.98F)
                    .clientTrackingRange(10).updateInterval(10).setShouldReceiveVelocityUpdates(true).build("pumice"));

    /** Котра це пемза (блок чи шматок); null — не пемза */
    public static Kind of(ItemStack s) {
        for (Kind k : Kind.values()) if (s.is(k.item.get()) || s.is(k.piece.get())) return k;
        return null;
    }

    public static boolean is(ItemStack s) {
        return of(s) != null;
    }

    /** Усі блоки й шматки — для творчої вкладки */
    public static List<Item> all() {
        List<Item> out = new ArrayList<>();
        for (Kind k : Kind.values()) out.add(k.item.get());
        for (Kind k : Kind.values()) out.add(k.piece.get());
        return out;
    }

    public static void init() {
        Kind.values();
    }
}
