package com.gigongibus.hungrycows;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/**
 * АМІТИСТОВА ЛУПА І ПІДКАЗКИ ПОРУЧ (Fij, 22.11, крок 2 хвороб). ПКМ лупою по корові — над рівнем досвіду коротка фраза про ту
 * частину тіла, куди клацнув (рот і морда, очі й ніс, ноги й копита, вим'я, шкіра): що там не так або що там усе як треба.
 * Без лупи гравець, проходячи біля хворої корови, інколи сам щось помічає («Фу, що за гнилісний запах від Ромашки…»). Назв хвороб
 * гра не каже — лише те, що видно (стиль мода: гравець сам здогадується).
 */
@Mod.EventBusSubscriber(modid = HungryCowsMod.MODID)
public final class CowInspect {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final double LOUPE_REACH = 4;        // лупою — з 4 бл.
    public static final double HINT_RANGE = 4;         // гравець ближче 4 бл. до хворої …
    public static final int HINT_EVERY = 20 * 5;       // … раз на 5 с кидок …
    public static final double HINT_CHANCE = 0.15;     // … 15% помітити щось
    public static final int HINT_COOLDOWN = 20 * 90;   // і потім 90 с нічого нового (не набридати)

    public enum Part {
        MOUTH, EYES, HOOVES, UDDER, SKIN
    }

    private CowInspect() {}

    /** Куди клацнув: у системі корови (вперед — куди дивиться тулуб), за висотою й довжиною */
    public static Part partAt(HungryCow cow, Vec3 hit) {
        double yaw = Math.toRadians(cow.yBodyRot);
        double fx = -Math.sin(yaw), fz = Math.cos(yaw);
        double along = (hit.x - cow.getX()) * fx + (hit.z - cow.getZ()) * fz;   // + уперед
        double half = cow.getBbWidth() * 0.5 + 0.2;                               // корова довша за свою рамку — голова попереду
        double up = (hit.y - cow.getY()) / cow.getBbHeight();                     // 0 — копита, 1 — спина
        if (up < 0.35) return along < -0.05 && up > 0.2 && !cow.isBaby() && cow.repro.isFemale() ? Part.UDDER : Part.HOOVES;
        if (along > half * 0.6) return up > 0.75 ? Part.EYES : Part.MOUTH;
        return Part.SKIN;
    }

    /** Що видно лупою */
    public static String look(HungryCow cow, Part p) {
        CowInfection inf = cow.infection;
        boolean fmd = inf.ill() && inf.kind == CowInfection.Kind.FMD;
        boolean lsd = inf.ill() && inf.kind == CowInfection.Kind.LSD;
        boolean cough = cow.disease.sick();
        return switch (p) {
            case MOUTH -> fmd ? "Пухирі на губах і язиці… тягнеться слина" : "Губи чисті, ясна рожеві";
            case EYES -> lsd ? "З очей і носа тече, очі червоні" : cough ? "Ніс мокрий, чути хрипи" : fmd ? "Очі мутні, гаряча на дотик" : "Очі ясні, ніс вологий";
            case HOOVES -> fmd ? "Між копитами тріснуті пухирі" : lsd ? "Ноги набряклі" : "Копита цілі, між ними чисто";
            case UDDER -> fmd ? "На вимені пухирі" : lsd ? "Вим'я набрякле, у горбках" : "Вим'я м'яке, без ран";
            case SKIN -> lsd ? "Під шкірою тверді вузлики… їх багато" : "Шерсть гладка, шкіра чиста";
        };
    }

    /** ПКМ лупою по корові (з `HungryCow.mobInteract`, на сервері) */
    public static void useLoupe(HungryCow cow, Player p) {
        Vec3 eye = p.getEyePosition(), end = eye.add(p.getLookAngle().scale(LOUPE_REACH));
        // куди влучив промінь: у саму корову або в її голову чи зад (частини тіла), найближче
        Vec3 hit = null;
        double best = Double.MAX_VALUE;
        java.util.List<net.minecraft.world.phys.AABB> boxes = new java.util.ArrayList<>();
        boxes.add(cow.getBoundingBox());
        if (cow.parts != null) for (CowPart part : cow.parts) boxes.add(part.getBoundingBox());
        for (net.minecraft.world.phys.AABB b : boxes) {
            java.util.Optional<Vec3> h = b.inflate(0.1).clip(eye, end);
            if (h.isPresent() && h.get().distanceToSqr(eye) < best) { best = h.get().distanceToSqr(eye); hit = h.get(); }
        }
        if (hit == null) hit = cow.position().add(0, cow.getBbHeight() * 0.5, 0);
        p.displayClientMessage(Component.literal(look(cow, partAt(cow, hit))), true);
    }

    /** Що гравець помічає сам, без лупи (null — нічого) */
    static String noticed(HungryCow cow, net.minecraft.util.RandomSource r) {
        CowInfection inf = cow.infection;
        String n = cow.family.name;
        List<String> say;
        if (inf.ill() && inf.kind == CowInfection.Kind.FMD) say = List.of("Хм... у " + n + " тече слина", n + " якось дивно кульгає...",
                "Якась млява ця корова...", "Хм.. дивні пухлини на губі");
        else if (inf.ill() && inf.kind == CowInfection.Kind.LSD) say = List.of("Над " + n + " в'ються комахи...", "Хм... дивні горбки на шкірі " + n,
                "Фу, що за гнилісний запах від " + n + "... це дивно...", "Якась млява ця корова...");
        else if (cow.disease.sick()) say = List.of(n + " кашляє...", "Якась млява ця корова...");
        else return null;
        return say.get(r.nextInt(say.size()));
    }

    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent e) {
        Player p = e.player;
        if (e.phase != TickEvent.Phase.END || p.level().isClientSide || p.isSpectator() || (p.tickCount + p.getId()) % HINT_EVERY != 0) return;
        long now = p.level().getGameTime();
        if (now < p.getPersistentData().getLong("HcHintUntil")) return;
        for (HungryCow cow : p.level().getEntitiesOfClass(HungryCow.class, p.getBoundingBox().inflate(HINT_RANGE), c -> c.isAlive())) {
            if (p.getRandom().nextDouble() >= HINT_CHANCE) continue;
            String s = noticed(cow, p.getRandom());
            if (s == null) continue;
            p.displayClientMessage(Component.literal(s), true);
            p.getPersistentData().putLong("HcHintUntil", now + HINT_COOLDOWN);
            return;
        }
    }
}
