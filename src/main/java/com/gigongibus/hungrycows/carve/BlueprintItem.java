package com.gigongibus.hungrycows.carve;

import net.minecraft.world.item.Item;

import java.util.function.Supplier;

/** Креслення (Fij): яку деталь вирізати. Поки нічого не робить — чекає, як працюватиме з новим зубилом */
public class BlueprintItem extends Item {
    public final String template;
    public final Supplier<Item> result;

    public BlueprintItem(String template, Supplier<Item> result, Properties p) {
        super(p);
        this.template = template;
        this.result = result;
    }
}
