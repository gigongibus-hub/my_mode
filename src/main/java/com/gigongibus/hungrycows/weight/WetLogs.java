package com.gigongibus.hungrycows.weight;

import com.gigongibus.hungrycows.HungryCowsMod;
import com.gigongibus.hungrycows.chop.Chopping;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;

/** Волога колод, що стоять чи лежать звичайними блоками (блок сам такого не пам'ятає). Немає запису — живе дерево */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID)
public final class WetLogs extends SavedData {
    private static final String NAME = HungryCowsMod.MODID + "_wet_logs";
    private final Map<Long, Moist> logs = new HashMap<>();

    private static WetLogs of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(WetLogs::load, WetLogs::new, NAME);
    }

    /** Волога колоди тепер */
    public static Moist get(ServerLevel level, BlockPos pos) {
        WetLogs w = of(level);
        Moist m = w.logs.get(pos.asLong());
        if (m == null) return Moist.fresh();
        if (Chopping.woodOf(level.getBlockState(pos)) == null) {         // колоди вже давно немає
            w.logs.remove(pos.asLong());
            w.setDirty();
        }
        return m.now(Moist.at(level, pos));
    }

    public static void put(ServerLevel level, BlockPos pos, Moist m) {
        WetLogs w = of(level);
        w.logs.put(pos.asLong(), m == null ? Moist.fresh() : m);
        w.setDirty();
    }

    /** Колоду забирають: її волога; запису більше немає */
    public static Moist take(ServerLevel level, BlockPos pos) {
        Moist m = get(level, pos);
        WetLogs w = of(level);
        if (w.logs.remove(pos.asLong()) != null) w.setDirty();
        return m;
    }

    @SubscribeEvent
    public static void onPlace(BlockEvent.EntityPlaceEvent e) {
        if (e.getLevel() instanceof ServerLevel level && Chopping.woodOf(e.getPlacedBlock()) != null) put(level, e.getPos().immutable(), Moist.fresh());
    }

    private static WetLogs load(CompoundTag t) {
        WetLogs w = new WetLogs();
        for (Tag x : t.getList("Logs", Tag.TAG_COMPOUND)) {
            Moist m = Moist.load((CompoundTag) x);
            if (m != null) w.logs.put(((CompoundTag) x).getLong("P"), m);
        }
        return w;
    }

    @Override
    public CompoundTag save(CompoundTag t) {
        ListTag l = new ListTag();
        logs.forEach((p, m) -> {
            CompoundTag x = m.save();
            x.putLong("P", p);
            l.add(x);
        });
        t.put("Logs", l);
        return t;
    }
}
