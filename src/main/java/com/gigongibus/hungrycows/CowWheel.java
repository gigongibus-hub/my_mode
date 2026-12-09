package com.gigongibus.hungrycows;

import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * КОЛЕСО ДІЙ (Fij, 09.12): присів + ПКМ порожньою рукою по корові — кругле колесо для тієї частини тіла, куди клацнув
 * (голова, бік, зад, вим'я). По колу — де погладити (за вушком, біля рогів, шия, холка…: різні місця — по-різному
 * приємно, як у справжніх корів), посередині — кругла кнопка «Оглянути»: колесо стає списком того, що можна оглянути на цій
 * частині (вухо, очі, зуби, губи, ніс…). Що побачив — у чат, а якщо в інвентарі є книга з пером — ще й запис туди з днем.
 * Відкривається одним клацанням, закривається Esc. Лупа лишається як була (Fij: «на потім»).
 * Наступний крок (Fij): після огляду середня кнопка дає догляд — нагодувати, подоїти 25/50/75/100% (від молока у вимені).
 */
public final class CowWheel {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final double REACH = 5;              // колесо діє, поки гравець ближче 5 бл. до корови
    public static final int BOOK_PAGE_CHARS = 220;     // сторінка книги з пером: дописувати, поки менше 220 знаків
    public static final int BOOK_MAX_PAGES = 100;      // книга з пером вміщує 100 сторінок

    /** Частина тіла, по якій клацнули */
    public enum Part {
        HEAD("Голова"), BODY("Бік"), REAR("Зад"), UDDER("Вим'я");
        public final String label;
        Part(String label) { this.label = label; }
    }

    /** Що відчуває корова від погладжування (таблиця: окситоцин, кортизол −, страх −, довіра +) */
    public enum Feel {
        BEST(10, 5, 7, 2),        // шия, холка — найприємніше
        GOOD(8, 4, 6, 2),         // за вушком
        MEDIUM(5, 2.5, 4, 1),     // лоб, біля рогів, щока
        SIDE(4, 2, 3, 1),         // спина, бік
        TOLERATE(2, 1, 1, 0),     // стегно — терпить
        NOSE(8, 4, 6, 2),         // ніс — лише другові, чужого лякає
        BACK(0, 0, 0, 0),         // хвіст, круп — лякається, може хвицнути
        UDDER(4, 2, 3, 1);        // вим'я — другові можна, іншим — як ззаду
        public final double oxy, calm, fearDown;
        public final int trust;
        Feel(double oxy, double calm, double fearDown, int trust) { this.oxy = oxy; this.calm = calm; this.fearDown = fearDown; this.trust = trust; }
    }

    /** Де погладити */
    public enum Spot {
        EAR(Part.HEAD, "За вушком", Feel.GOOD), HORNS(Part.HEAD, "Біля рогів", Feel.MEDIUM), FOREHEAD(Part.HEAD, "Лоб", Feel.MEDIUM),
        NOSE(Part.HEAD, "Ніс", Feel.NOSE), CHEEK(Part.HEAD, "Щоку", Feel.MEDIUM),
        NECK(Part.BODY, "Шию", Feel.BEST), WITHERS(Part.BODY, "Холку", Feel.BEST), BACK(Part.BODY, "Спину", Feel.SIDE), FLANK(Part.BODY, "Бік", Feel.SIDE),
        THIGH(Part.REAR, "Стегно", Feel.TOLERATE), RUMP(Part.REAR, "Круп", Feel.BACK), TAIL(Part.REAR, "Хвіст", Feel.BACK),
        UDDER(Part.UDDER, "Вим'я", Feel.UDDER), BELLY(Part.UDDER, "Живіт", Feel.SIDE);
        public final Part part;
        public final String label;
        public final Feel feel;
        Spot(Part part, String label, Feel feel) { this.part = part; this.label = label; this.feel = feel; }
    }

    /** Що оглянути */
    public enum Look {
        EAR(Part.HEAD, "Вухо"), EYES(Part.HEAD, "Очі"), NOSE(Part.HEAD, "Ніс"), LIPS(Part.HEAD, "Губи"), TEETH(Part.HEAD, "Зуби"),
        SKIN(Part.BODY, "Шкіра"), BREATH(Part.BODY, "Дихання"), FRONT_HOOVES(Part.BODY, "Копита"),
        HIND_HOOVES(Part.REAR, "Копита"), TAIL(Part.REAR, "Хвіст"), REAR_SKIN(Part.REAR, "Шкіра"),
        UDDER(Part.UDDER, "Вим'я"), TEATS(Part.UDDER, "Дійки");
        public final Part part;
        public final String label;
        Look(Part part, String label) { this.part = part; this.label = label; }
    }

    private CowWheel() {}

    public static List<Spot> spots(Part p) {
        List<Spot> l = new ArrayList<>();
        for (Spot s : Spot.values()) if (s.part == p) l.add(s);
        return l;
    }

    public static List<Look> looks(Part p) {
        List<Look> l = new ArrayList<>();
        for (Look s : Look.values()) if (s.part == p) l.add(s);
        return l;
    }

    /** Куди влучив погляд гравця: у корову або в її голову чи зад (частини тіла), найближче */
    public static Vec3 hitPoint(HungryCow cow, Player p, double reach) {
        Vec3 eye = p.getEyePosition(), end = eye.add(p.getLookAngle().scale(reach));
        Vec3 hit = null;
        double best = Double.MAX_VALUE;
        List<AABB> boxes = new ArrayList<>();
        boxes.add(cow.getBoundingBox());
        if (cow.parts != null) for (CowPart part : cow.parts) boxes.add(part.getBoundingBox());
        for (AABB b : boxes) {
            Optional<Vec3> h = b.inflate(0.1).clip(eye, end);
            if (h.isPresent() && h.get().distanceToSqr(eye) < best) { best = h.get().distanceToSqr(eye); hit = h.get(); }
        }
        return hit != null ? hit : cow.position().add(0, cow.getBbHeight() * 0.5, 0);
    }

    /** Частина тіла за точкою (у системі корови: уперед — куди дивиться тулуб) */
    public static Part partAt(HungryCow cow, Vec3 hit) {
        double yaw = Math.toRadians(cow.yBodyRot);
        double fx = -Math.sin(yaw), fz = Math.cos(yaw);
        double along = (hit.x - cow.getX()) * fx + (hit.z - cow.getZ()) * fz;   // + уперед
        double half = cow.getBbWidth() * 0.5 + 0.2;
        double up = (hit.y - cow.getY()) / cow.getBbHeight();
        if (along > half * 0.6) return Part.HEAD;
        if (up < 0.45 && along < 0.1 && along > -half * 0.9 && !cow.isBaby() && cow.repro.isFemale()) return Part.UDDER;
        if (along < -half * 0.5) return Part.REAR;
        return Part.BODY;
    }

    /** Присів + ПКМ порожньою рукою (сервер): відкрити колесо гравцю */
    public static void open(HungryCow cow, ServerPlayer p) {
        // несправжній гравець (тести, блоки інших модів) вікна не має — гладить по-старому
        if (p instanceof net.minecraftforge.common.util.FakePlayer || p.connection == null) { cow.touch.pet(p); return; }
        Part part = partAt(cow, hitPoint(cow, p, REACH));
        ModNetwork.CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> p), new CowWheelPacket.Open(cow.getId(), part));
    }

    /** Гравець вибрав у колесі (сервер) */
    public static void choose(ServerPlayer p, int cowId, boolean look, int ordinal) {
        if (!(p.level().getEntity(cowId) instanceof HungryCow cow) || !cow.isAlive()) return;
        if (p.distanceToSqr(cow) > (REACH + 1) * (REACH + 1)) return;
        if (look) {
            if (ordinal < 0 || ordinal >= Look.values().length) return;
            examine(cow, p, Look.values()[ordinal]);
        } else {
            if (ordinal < 0 || ordinal >= Spot.values().length) return;
            Spot s = Spot.values()[ordinal];
            if (s.part == Part.UDDER && (cow.isBaby() || !cow.repro.isFemale())) return;
            cow.touch.petSpot(p, s);
        }
    }

    // ---------- огляд ----------

    /** Що видно, коли оглядаєш (без назв хвороб — лише те, що видно) */
    public static String see(HungryCow cow, Look l) {
        CowInfection inf = cow.infection;
        boolean fmd = inf.ill() && inf.kind == CowInfection.Kind.FMD;
        boolean lsd = inf.ill() && inf.kind == CowInfection.Kind.LSD;
        boolean cough = cow.disease.sick();
        boolean fever = cow.disease.fever() + inf.fever() > 0 || cow.heat.heat >= CowHeat.STROKE_AT;
        int missing = cow.missing();
        return switch (l) {
            case EAR -> fever ? "вухо гаряче, аж пече долоню" : "вухо тепле, всередині чисто";
            case EYES -> cow.inbreeding.blind ? "очі каламутні, наче молоком залиті" : lsd ? "очі червоні, з них тече"
                    : fmd ? "очі мутні, дивиться мляво" : "очі ясні, блищать";
            case NOSE -> lsd ? "з носа тече" : cough ? "ніс мокрий, у ньому щось хрипить" : fever ? "ніс сухий і гарячий"
                    : "ніс вологий і прохолодний";
            case LIPS -> fmd ? "на губах і язиці пухирі, тягнеться слина" : "губи чисті, ясна рожеві";
            case TEETH -> fmd ? "на яснах пухирі" : cow.isBaby() ? "зубки ще маленькі, гострі"
                    : cow.aging.old() ? "зуби стерті майже до ясен" : "зуби міцні, рівно стерті";
            case SKIN, REAR_SKIN -> lsd ? "під шкірою тверді вузлики… їх багато" : cow.touch.wet ? "шерсть мокра, злиплась"
                    : cow.touch.itch > 60 ? "шкіра подряпана — десь терлась" : "шерсть гладка, шкіра чиста";
            case BREATH -> cough ? "дихає важко, з хрипом" : cow.heat.heat >= CowHeat.STROKE_AT ? "дихає часто, роззявивши рота"
                    : "дихає рівно й спокійно";
            case FRONT_HOOVES, HIND_HOOVES -> {
                int legs = com.gigongibus.hungrycows.wounds.Wounds.legsMissing(missing);
                if (legs > 0) yield "однієї ноги немає… рана";
                yield fmd ? "між копитами тріснуті пухирі" : lsd ? "ноги набряклі" : "копита цілі, між ними чисто";
            }
            case TAIL -> (missing & com.gigongibus.hungrycows.wounds.Wounds.TAIL) != 0 ? "хвоста немає… рана" : "хвіст чистий, без ковтунів";
            case UDDER -> {
                if (fmd) yield "на вимені пухирі";
                if (lsd) yield "вим'я набрякле, у горбках";
                if (!cow.milk.isLactating()) yield "вим'я маленьке, сухе";
                double full = cow.milk.amount() / (double) Math.max(1, cow.milk.max());
                yield full > 0.75 ? "вим'я туге, повне" : full > 0.35 ? "вим'я м'яке, ще є молоко" : "вим'я майже порожнє";
            }
            case TEATS -> fmd ? "на дійках пухирі" : "дійки чисті, без тріщин";
        };
    }

    public static void examine(HungryCow cow, ServerPlayer p, Look l) {
        String text = see(cow, l);
        String head = l.label + ": ";
        p.sendSystemMessage(Component.literal(cow.family.name + " — " + head + text));
        cow.getLookControl().setLookAt(p, 10F, 10F);
        writeToBook(p, cow, head + text);
    }

    /** Є книга з пером — записати (за днями: «День 3 — Ромашка», далі рядки) */
    static void writeToBook(Player p, HungryCow cow, String line) {
        ItemStack book = null;
        for (ItemStack s : p.getInventory().items) if (s.is(Items.WRITABLE_BOOK)) { book = s; break; }
        if (book == null && p.getOffhandItem().is(Items.WRITABLE_BOOK)) book = p.getOffhandItem();
        if (book == null) return;
        long day = p.level().getDayTime() / 24000L + 1;
        String header = "День " + day + " — " + cow.family.name;
        ListTag pages = book.getOrCreateTag().getList("pages", 8);
        String last = pages.isEmpty() ? "" : pages.getString(pages.size() - 1);
        if (!pages.isEmpty() && last.startsWith(header) && last.length() + line.length() + 1 < BOOK_PAGE_CHARS) {
            pages.set(pages.size() - 1, StringTag.valueOf(last + "\n" + line));
        } else {
            if (pages.size() >= BOOK_MAX_PAGES) return;
            if (pages.size() == 1 && last.isEmpty()) pages.remove(0);   // порожня перша сторінка нової книги
            pages.add(StringTag.valueOf(header + "\n" + line));
        }
        book.getOrCreateTag().put("pages", pages);
    }
}
