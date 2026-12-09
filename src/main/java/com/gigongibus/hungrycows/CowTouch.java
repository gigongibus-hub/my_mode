package com.gigongibus.hungrycows;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Дотик (план Fij, етап 5).
 * - Гладити: присісти + ПКМ порожньою рукою. Чужого (довіра ≤ 0) корова не підпускає — відходить.
 *   Де гладять — за тим, де стоїть гравець: спереду (голова, шия) найприємніше, боки — нормально,
 *   ззаду (сліпа зона) — лякається, інколи хвицає. Приємне: окситоцин ↑, кортизол ↓, довіра трохи ↑.
 * - Вилизування (GroomGoal): подруги, мати й теля вилизують одна одній шию — дружба ↑, обом приємно.
 *   Дружба з іншими коровами (−100…+100) зберігається; етап 6 (пам'ять) візьме її за основу.
 * - Погода на шкірі: мокра (дощ, вода), холодно (сніговий біом надворі), спека (CowHeat) — холод і мокро разом
 *   підвищують стрес; сухо й тепло під дахом уночі — приємно.
 * - Колючки (кущ троянди, ягідний кущ, кактус): поранилась — місце стає «поганим» (CowMemory) і корова його обходить.
 */
public class CowTouch {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final double PET_MEMORY = 0.2;          // гладили спереду — з шансом 20% запам'ятовує (щоб не забивати пам'ять)
    public static final int PET_COOLDOWN = 20;            // гладити можна раз на 1 с
    public static final int PET_TRUST_EVERY = 200;        // довіра від гладіння — не частіше раз на 10 с
    public static final double FRONT_ANGLE = 60;          // спереду = гравець у межах ±60° від морди
    public static final double BACK_ANGLE = 150;          // ззаду = далі 150° (сліпа зона)
    public static final double OXY_FRONT = 8, OXY_SIDE = 4;           // окситоцин за одне погладжування
    public static final double CALM_FRONT = 4, CALM_SIDE = 2;         // кортизол −
    public static final int TRUST_FRONT = 2, TRUST_SIDE = 1;          // довіра + (раз на 10 с)
    public static final int STRANGER_TRUST = 0;           // довіра ≤ 0 — чужий, не підпускає
    public static final int STRANGER_FEAR = 15;           // ... і лякається трохи
    public static final int BACK_FEAR = 25;               // чіпали ззаду — переляк
    public static final double BACK_KICK = 0.3;           // ... і 30% хвицне (друг 50+ — не хвицає)
    public static final float BACK_KICK_DAMAGE = 1.0F;    // × ген «сила удару»
    public static final double BOND_GROOM = 5;            // вилизали одна одну — дружба +5 обом
    public static final double BOND_FORGET = 1.0 / 2400;  // дружба забувається на 1 за 40 хв (за секунду)
    public static final int BONDS_MAX = 50;               // пам'ятає до 50 корів
    public static final double OXY_GROOM = 6;             // вилизування — окситоцин обом
    public static final int GROOM_REST_MIN = 6000;        // після вилизування (своє чи її) — 5–10 хв не вилизує знову (Fij: «занадто часто»)
    public static final int GROOM_REST_MAX = 12000;
    public static final double COLD_BELOW = 0.15;         // холодно: температура біому нижче 0,15 (сніжні) ...
    public static final double COLD_WET_STRESS = 0.3;     // ... і мокра — кортизол +0,3 за секунду
    public static final double COSY_CALM = 0.2;           // уночі під дахом суха й не спекотно — кортизол −0,2/с

    private final HungryCow cow;
    private final Map<UUID, Double> bonds = new HashMap<>();   // дружба з коровами (зберігається)
    private final Map<UUID, String> bondNames = new HashMap<>();
    private int nextPet = 0, nextPetTrust = 0;
    public boolean wet, cold, cosy;
    public double itch = 0;                               // свербіж 0…100 (етап 8: дія «чесатися»)
    public int lastTouchedTick = -100000;                 // коли востаннє гладили чи вилизували
    public static final double ITCH_PER_SECOND = 0.05;    // свербить потроху (+1 за 20 с) ...
    public static final double ITCH_WET_HOT = 0.05;       // ... мокра чи спекотно — удвічі швидше

    public CowTouch(HungryCow cow) {
        this.cow = cow;
    }

    // ---------- гладити ----------

    // Кут між мордою корови й гравцем (0 — спереду, 180 — позаду)
    private double angleTo(Vec3 p) {
        float toTarget = (float) (Mth.atan2(p.z - cow.getZ(), p.x - cow.getX()) * (180F / Math.PI)) - 90F;
        return Math.abs(Mth.wrapDegrees(toTarget - cow.yBodyRot));
    }

    // Гравець гладить (присів + ПКМ порожньою рукою). true — оброблено
    public boolean pet(Player player) {
        if (cow.tickCount < nextPet) return true;
        nextPet = cow.tickCount + PET_COOLDOWN;
        int trust = cow.trustOf(player);
        double angle = angleTo(player.position());
        if (angle > BACK_ANGLE) {
            // ззаду, у сліпій зоні: лякається, інколи хвицає
            cow.fear = Math.min(100, cow.fear + BACK_FEAR);
            if (trust < CowTrust.FRIEND_FROM && cow.getRandom().nextDouble() < BACK_KICK) {
                float dmg = (float) (BACK_KICK_DAMAGE * cow.gene(CowGenes.Gene.KICK_STRENGTH));
                player.hurt(cow.damageSources().mobAttack(cow), dmg);
                cow.tell(cow.family.name + " злякалась дотику ззаду й хвицнула");
            } else {
                cow.tell(cow.family.name + " смикнулась: її торкнулись ззаду");
            }
            return true;
        }
        if (trust <= STRANGER_TRUST) {
            cow.fear = Math.min(100, cow.fear + STRANGER_FEAR);
            cow.tell(cow.family.name + " не підпускає чужого — відходить");
            Vec3 away = net.minecraft.world.entity.ai.util.DefaultRandomPos.getPosAway(cow, 4, 2, player.position());
            if (away != null) cow.getNavigation().moveTo(away.x, away.y, away.z, 1.1);
            return true;
        }
        boolean front = angle <= FRONT_ANGLE;
        cow.chem.onPetted(front ? OXY_FRONT : OXY_SIDE, front ? CALM_FRONT : CALM_SIDE);
        cow.fear = Math.max(0, cow.fear - (front ? 6 : 3));
        if (cow.tickCount >= nextPetTrust) {
            nextPetTrust = cow.tickCount + PET_TRUST_EVERY;
            cow.addTrust(player, front ? TRUST_FRONT : TRUST_SIDE, front ? "гладили шию" : "гладили бік", false);
        }
        hearts(front ? 2 : 1);
        lastTouchedTick = cow.tickCount;
        cow.status(front ? "їй приємно" : "дозволяє погладити");
        if (front && cow.getRandom().nextDouble() < PET_MEMORY) cow.episodes.remember(CowEpisodes.Kind.PETTED, player.getName().getString());
        cow.getNavigation().stop();
        cow.getLookControl().setLookAt(player, 10F, 10F);
        return true;
    }

    /** Погладити в певне місце (колесо дій, Fij 09.12): різні місця — по-різному приємно */
    public static final int ENJOY_TICKS = 60;             // найприємніше (шия, холка, за вушком) — 3 с мружиться
    public static final int NOSE_FEAR = 10;               // чужий (не друг) торкнувся носа — смикає головою, страх +10

    public void petSpot(Player player, CowWheel.Spot spot) {
        if (cow.tickCount < nextPet) return;
        nextPet = cow.tickCount + PET_COOLDOWN;
        int trust = cow.trustOf(player);
        CowWheel.Feel f = spot.feel;
        boolean friend = trust >= CowTrust.FRIEND_FROM;
        if (f == CowWheel.Feel.BACK || (f == CowWheel.Feel.UDDER && !friend)) {
            // хвіст, круп, вим'я чужому: лякається, інколи хвицає (як ззаду)
            cow.fear = Math.min(100, cow.fear + BACK_FEAR);
            if (!friend && cow.getRandom().nextDouble() < BACK_KICK) {
                float dmg = (float) (BACK_KICK_DAMAGE * cow.gene(CowGenes.Gene.KICK_STRENGTH));
                player.hurt(cow.damageSources().mobAttack(cow), dmg);
                cow.tell(cow.family.name + " хвицнула: їй не сподобалось");
            } else {
                cow.tell(cow.family.name + " смикнулась");
            }
            return;
        }
        if (trust <= STRANGER_TRUST) {
            cow.fear = Math.min(100, cow.fear + STRANGER_FEAR);
            cow.tell(cow.family.name + " не підпускає чужого — відходить");
            Vec3 away = net.minecraft.world.entity.ai.util.DefaultRandomPos.getPosAway(cow, 4, 2, player.position());
            if (away != null) cow.getNavigation().moveTo(away.x, away.y, away.z, 1.1);
            return;
        }
        if (f == CowWheel.Feel.NOSE && !friend) {
            cow.fear = Math.min(100, cow.fear + NOSE_FEAR);
            cow.tell(cow.family.name + " смикнула головою від руки");
            cow.getLookControl().setLookAt(player.getX() * 2 - cow.getX(), cow.getEyeY(), player.getZ() * 2 - cow.getZ());
            return;
        }
        cow.chem.onPetted(f.oxy, f.calm);
        cow.fear = Math.max(0, cow.fear - (int) f.fearDown);
        if (f.trust > 0 && cow.tickCount >= nextPetTrust) {
            nextPetTrust = cow.tickCount + PET_TRUST_EVERY;
            cow.addTrust(player, f.trust, "гладили " + spot.label.toLowerCase(), false);
        }
        boolean best = f == CowWheel.Feel.BEST || f == CowWheel.Feel.GOOD || (f == CowWheel.Feel.NOSE);
        hearts(best ? 3 : f == CowWheel.Feel.TOLERATE ? 0 : f == CowWheel.Feel.SIDE ? 1 : 2);
        if (best) cow.enjoyUntil = cow.tickCount + ENJOY_TICKS;
        lastTouchedTick = cow.tickCount;
        cow.status(best ? "їй дуже приємно" : f == CowWheel.Feel.TOLERATE ? "терпить" : "дозволяє погладити");
        if (best && cow.getRandom().nextDouble() < PET_MEMORY) cow.episodes.remember(CowEpisodes.Kind.PETTED, player.getName().getString());
        cow.getNavigation().stop();
        if (f == CowWheel.Feel.BEST) cow.getLookControl().setLookAt(cow.getX(), cow.getEyeY() + 1.5, cow.getZ());   // тягне шию вгору
        else cow.getLookControl().setLookAt(player, 10F, 10F);
    }

    public void hearts(int n) {
        if (cow.level() instanceof ServerLevel s) {
            s.sendParticles(ParticleTypes.HEART, cow.getX(), cow.getEyeY() + 0.4, cow.getZ(), n, 0.3, 0.2, 0.3, 0);
        }
    }

    // ---------- дружба й вилизування ----------

    // Хто сильніший (пам'ять про корів): +1 — та сильніша, −1 — слабша (зберігається разом з дружбою)
    private final Map<UUID, Integer> stronger = new HashMap<>();

    public void setStronger(HungryCow other, boolean otherStronger) {
        stronger.put(other.getUUID(), otherStronger ? 1 : -1);
        bondNames.put(other.getUUID(), other.family.name);
    }

    public int stronger(HungryCow other) {
        return stronger.getOrDefault(other.getUUID(), 0);
    }

    public double bond(HungryCow other) {
        return bonds.getOrDefault(other.getUUID(), 0.0);
    }

    public void addBond(HungryCow other, double delta) {
        bonds.merge(other.getUUID(), delta, (a, b) -> Mth.clamp(a + b, -100, 100));
        bondNames.put(other.getUUID(), other.family.name);
        if (bonds.size() > BONDS_MAX) {
            UUID weakest = null;
            double w = Double.MAX_VALUE;
            for (Map.Entry<UUID, Double> e : bonds.entrySet()) {
                if (Math.abs(e.getValue()) < w) { w = Math.abs(e.getValue()); weakest = e.getKey(); }
            }
            if (weakest != null) { bonds.remove(weakest); bondNames.remove(weakest); }
        }
    }

    // Чи вже відпочила від минулого вилизування (не зберігається: після перезаходу можна одразу)
    private int nextGroomTick = 0;

    public boolean canGroom() {
        return cow.tickCount >= nextGroomTick;
    }

    // Вилизала (або її вилизали): обом приємно, дружба росте
    public void groomed(HungryCow other) {
        nextGroomTick = cow.tickCount + GROOM_REST_MIN + cow.getRandom().nextInt(GROOM_REST_MAX - GROOM_REST_MIN);
        addBond(other, BOND_GROOM);
        lastTouchedTick = cow.tickCount;
        cow.psyche.stimulate(0.15);
        cow.chem.onPetted(OXY_GROOM, CALM_SIDE);
        hearts(1);
    }

    public String bestFriend() {
        UUID best = null;
        double v = 10;
        for (Map.Entry<UUID, Double> e : bonds.entrySet()) {
            if (e.getValue() > v) { v = e.getValue(); best = e.getKey(); }
        }
        return best == null ? null : bondNames.getOrDefault(best, "?");
    }

    // ---------- шкіра (раз на секунду) ----------

    public void secondTick() {
        bonds.replaceAll((k, v) -> v > 0 ? Math.max(0, v - BOND_FORGET) : Math.min(0, v + BOND_FORGET));
        wet = cow.isInWater() || cow.rainedOn();
        var p = cow.blockPosition();
        boolean roof = CowHome.hasRoof(cow.level(), p);
        cold = !roof && cow.level().getBiome(p).value().getBaseTemperature() < COLD_BELOW;
        cosy = roof && !wet && cow.isNightTime() && cow.heat.heat < 30;
        itch = Math.min(100, itch + ITCH_PER_SECOND + (wet || cow.heat.heat >= 30 ? ITCH_WET_HOT : 0));
        if (cold && wet) cow.chem.addStress(COLD_WET_STRESS);
        if (cosy) cow.chem.onPetted(0, COSY_CALM);
    }

    // Об що почухатись: паркан, стіна, огорожа, стовбур дерева до 5 бл. (найближче), раз на секунду
    public static final int SCRATCH_RADIUS = 5;
    private net.minecraft.core.BlockPos postCache = null;
    private int postTick = -100;

    public net.minecraft.core.BlockPos findScratchPost() {
        if (cow.tickCount - postTick < 20) return postCache;
        postTick = cow.tickCount;
        postCache = null;
        net.minecraft.core.BlockPos o = cow.blockPosition();
        double best = Double.MAX_VALUE;
        for (net.minecraft.core.BlockPos p : net.minecraft.core.BlockPos.betweenClosed(o.offset(-SCRATCH_RADIUS, 0, -SCRATCH_RADIUS), o.offset(SCRATCH_RADIUS, 1, SCRATCH_RADIUS))) {
            var st = cow.level().getBlockState(p);
            if (!(st.is(net.minecraft.tags.BlockTags.FENCES) || st.is(net.minecraft.tags.BlockTags.WALLS) || st.is(net.minecraft.tags.BlockTags.LOGS))) continue;
            double d = p.distSqr(o);
            if (d < best) { best = d; postCache = p.immutable(); }
        }
        return postCache;
    }

    public void scratched() {
        itch = 0;
        cow.chem.onPetted(2, 3);
    }

    // Поранилась колючками (троянда, ягідний кущ, кактус): це місце погане — обходитиме
    public void onThorns() {
        cow.memory.addPlace(cow.blockPosition(), CowMemory.PLACE_HURT);
        cow.tell(cow.family.name + " вкололась — запам'ятала це місце");
    }

    public List<String> lines() {
        List<String> out = new ArrayList<>();
        out.add("#Дотик");
        out.add("Гладити: присісти + ПКМ порожньою рукою. Спереду (шия) — найприємніше, збоку — добре, ззаду — лякається.");
        out.add("Чужого (довіра 0 і менше) не підпускає.");
        StringBuilder skin = new StringBuilder("Шкіра: ");
        skin.append(wet ? "мокра" : "суха");
        if (cold) skin.append(", холодно");
        if (cow.heat.heat >= 30) skin.append(", спекотно");
        if (cosy) skin.append(", затишно");
        out.add(skin.toString());
        String f = bestFriend();
        out.add("Найкраща подруга: " + (f != null ? f : "немає"));
        int n = 0;
        for (Map.Entry<UUID, Double> e : bonds.entrySet()) {
            if (n >= 4 || Math.abs(e.getValue()) < 5) continue;
            int st = stronger.getOrDefault(e.getKey(), 0);
            out.add("- " + bondNames.getOrDefault(e.getKey(), "?") + ": дружба " + Math.round(e.getValue())
                    + (st > 0 ? ", сильніша" : st < 0 ? ", слабша" : ""));
            n++;
        }
        return out;
    }

    public void save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Map.Entry<UUID, Double> e : bonds.entrySet()) {
            CompoundTag c = new CompoundTag();
            c.putUUID("Id", e.getKey());
            c.putDouble("V", e.getValue());
            c.putString("N", bondNames.getOrDefault(e.getKey(), ""));
            c.putInt("S", stronger.getOrDefault(e.getKey(), 0));
            list.add(c);
        }
        tag.put("Bonds", list);
    }

    public void load(CompoundTag tag) {
        bonds.clear();
        bondNames.clear();
        for (Tag t : tag.getList("Bonds", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            bonds.put(c.getUUID("Id"), c.getDouble("V"));
            bondNames.put(c.getUUID("Id"), c.getString("N"));
            if (c.getInt("S") != 0) stronger.put(c.getUUID("Id"), c.getInt("S"));
        }
    }
}
