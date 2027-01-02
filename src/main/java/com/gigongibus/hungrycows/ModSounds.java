package com.gigongibus.hungrycows;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * Свої звуки мода (Fij, 25.12: записи Fij, порізані `tools/make_sounds.py`; які файли грає кожен звук — `assets/hungrycows/sounds.json`).
 * Назву міняти обережно: за нею корови розуміють, що почули (`CowHearing.classify`).
 */
public final class ModSounds {
    private ModSounds() {
    }

    private static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(ForgeRegistries.SOUND_EVENTS, HungryCowsMod.MODID);

    // корова
    public static final RegistryObject<SoundEvent> MOO = sound("entity.cow.moo");         // мукання
    public static final RegistryObject<SoundEvent> HUM = sound("entity.cow.hum");         // тихе «м-м-м» матері до теляти
    public static final RegistryObject<SoundEvent> BREATH = sound("cow.breath");          // дихає, пирхає
    public static final RegistryObject<SoundEvent> BITE = sound("cow.bite");              // скубе й жує траву
    public static final RegistryObject<SoundEvent> SICK_MOO = sound("entity.cow.sick");   // хрипке мукання: хвора або тужить
    public static final RegistryObject<SoundEvent> RUSTLE = sound("cow.rustle");          // іде крізь траву
    // дерево
    public static final RegistryObject<SoundEvent> CHOP = sound("wood.chop");             // сокира вдарила
    public static final RegistryObject<SoundEvent> SPLIT = sound("wood.split");           // розкололось, половинки падають
    public static final RegistryObject<SoundEvent> CRACK = sound("wood.crack");           // сильний тріск: стовбур ламається
    public static final RegistryObject<SoundEvent> CREAK = sound("wood.creak");           // потріскують волокна
    public static final RegistryObject<SoundEvent> KNOCK = sound("wood.knock");           // шматок стукнув об шматок
    // дерево падає (Fij, 1.01 — вирізано з його відео, `tools/make_fall_sounds.py`)
    public static final RegistryObject<SoundEvent> FALL = sound("wood.fall");             // волокна рвуться, зруб відкривається
    public static final RegistryObject<SoundEvent> FALL_BIG = sound("wood.fall_big");     // те саме у велетня: довше й нижче
    public static final RegistryObject<SoundEvent> RUSH = sound("tree.rush");             // крона летить крізь повітря
    public static final RegistryObject<SoundEvent> CRASH = sound("wood.crash");           // гупнуло
    public static final RegistryObject<SoundEvent> CRASH_BIG = sound("wood.crash_big");   // гупнув велетень
    public static final RegistryObject<SoundEvent> SPLASH = sound("tree.splash");         // упало у воду
    // природа (лише в грі гравця — `client/NatureSounds`)
    public static final RegistryObject<SoundEvent> BIRD = sound("nature.bird");
    public static final RegistryObject<SoundEvent> CRICKET = sound("nature.cricket");
    // пролітають десь у небі над гравцем (Fij, 26.12)
    public static final RegistryObject<SoundEvent> GEESE = sound("nature.geese");
    public static final RegistryObject<SoundEvent> DUCKS = sound("nature.ducks");
    public static final RegistryObject<SoundEvent> CHIRP = sound("nature.chirp");
    public static final RegistryObject<SoundEvent> WINGS = sound("nature.wings");        // лопотять крила

    // вовки: виють справжні дикі вовки світу (`WolfHowl`)
    public static final RegistryObject<SoundEvent> HOWL = sound("nature.howl");
    public static final RegistryObject<SoundEvent> HOWL_PACK = sound("nature.howl_pack");

    private static RegistryObject<SoundEvent> sound(String name) {
        return SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(new ResourceLocation(HungryCowsMod.MODID, name)));
    }

    public static void register(IEventBus bus) {
        SOUNDS.register(bus);
    }
}
