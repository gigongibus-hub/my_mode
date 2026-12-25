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
    public static final int[] PORTIONS = { 25, 50, 75, 100 };   // доїти / поїти частинами: відсотки
    public static final int WATER_BUCKET_THIRST = 100; // повне відро води знімає 100 спраги (з джерела корова п'є по 50)
    public static final int MUG_THIRST = 25;           // кружка води — чверть відра
    public static final double MUG_MILK_SHARE = 0.24;  // кружка молока — ~¼ відра (6 з 25)
    public static final int FEED_MAX = 8;              // на колесі годування — до 8 різних речей

    /** Кола колеса: середня кнопка перемикає їх по колу (Fij: «кругова механіка») */
    public enum Mode {
        CARESS("Ласка"), LOOK("Огляд"), CARE("Догляд"), FEED("Годування");
        public final String label;
        Mode(String label) { this.label = label; }
        public Mode next() { return values()[(ordinal() + 1) % values().length]; }
    }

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
        boolean milkable = !cow.isBaby() && cow.repro.isFemale() && cow.milk.isLactating();
        ModNetwork.CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> p), new CowWheelPacket.Open(cow.getId(), part, milkable));
    }

    /** Гравець вибрав у колесі (сервер). ordinal — номер місця / огляду / відсотка; slot — клітинка інвентаря (годування) */
    public static void choose(ServerPlayer p, int cowId, Mode mode, int ordinal, int slot, int pct) {
        if (!(p.level().getEntity(cowId) instanceof HungryCow cow) || !cow.isAlive()) return;
        if (p.distanceToSqr(cow) > (REACH + 1) * (REACH + 1)) return;
        p.swing(net.minecraft.world.InteractionHand.MAIN_HAND, true);   // рука тягнеться до корови — видно й іншим
        switch (mode) {
            case LOOK -> {
                if (ordinal >= 0 && ordinal < Look.values().length) examine(cow, p, Look.values()[ordinal]);
            }
            case CARESS -> {
                if (ordinal < 0 || ordinal >= Spot.values().length) return;
                Spot s = Spot.values()[ordinal];
                if (s.part == Part.UDDER && (cow.isBaby() || !cow.repro.isFemale())) return;
                cow.touch.petSpot(p, s);
            }
            case CARE -> {
                // Fij (21.12): доїти — це час: сідає біля вимені, доїть руками, встає. Несправжній гравець (тести) — одразу, як було
                if (p instanceof net.minecraftforge.common.util.FakePlayer || p.connection == null) milk(cow, p, clampPct(pct));
                else CowMilking.start(cow, p, (int) Math.floor(cow.milk.amount() * clampPct(pct) / 100.0));
            }
            case FEED -> feed(cow, p, slot, clampPct(pct));
        }
    }

    private static int clampPct(int pct) { return Math.max(1, Math.min(100, pct)); }

    // ---------- відро частинами ----------

    /** Скільки у відрі (вода, молоко): 1…100%; без позначки — повне */
    public static int fill(ItemStack s) {
        return s.hasTag() && s.getTag().contains("HcFill") ? s.getTag().getInt("HcFill") : 100;
    }

    public static void setFill(ItemStack s, int pct) {
        if (pct >= 100) { if (s.hasTag()) s.getTag().remove("HcFill"); }
        else s.getOrCreateTag().putInt("HcFill", Math.max(1, pct));
    }

    // ---------- годування ----------

    /** Що можна дати з інвентаря (клітинка, чи рідина частинами). Однакове — один раз */
    public record FeedOption(int slot, ItemStack stack, boolean liquid) {}

    public static boolean isMilkBucket(ItemStack s) { return s.is(Items.MILK_BUCKET) || s.is(ModItems.QUALITY_MILK_BUCKET.get()); }

    public static List<FeedOption> feedOptions(Player p, HungryCow cow) {
        List<FeedOption> out = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize() && out.size() < FEED_MAX; i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) continue;
            boolean liquid = false, ok;
            String key = net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(s.getItem()).toString();
            if (s.is(Items.WATER_BUCKET)) { ok = true; liquid = true; }
            else if (isMilkBucket(s)) { ok = cow.isBaby(); liquid = true; }
            else if (s.is(com.gigongibus.hungrycows.carve.Carving.MUG.get())) {
                String d = com.gigongibus.hungrycows.carve.MugItem.drink(s);
                ok = d.equals("water") || (d.equals("milk") && cow.isBaby());
                key += d;
            } else ok = !cow.isBaby() && CowFood.get(s.getItem()) != null;
            if (!ok || seen.contains(key)) continue;
            seen.add(key);
            out.add(new FeedOption(i, s, liquid));
        }
        return out;
    }

    static void feed(HungryCow cow, ServerPlayer p, int slot, int pct) {
        if (slot < 0 || slot >= p.getInventory().getContainerSize()) return;
        ItemStack s = p.getInventory().getItem(slot);
        if (s.isEmpty()) return;
        boolean creative = p.getAbilities().instabuild;
        if (s.is(Items.WATER_BUCKET) || isMilkBucket(s)) {
            boolean milk = isMilkBucket(s);
            if (milk && !cow.isBaby()) return;
            int give = Math.min(pct, fill(s));
            if (milk) cow.drinkMilkPortion(p, give / 100.0);
            else cow.drinkWaterPortion(give * WATER_BUCKET_THIRST / 100);
            if (!creative) {
                int left = fill(s) - give;
                if (left <= 0) p.getInventory().setItem(slot, new ItemStack(Items.BUCKET));
                else setFill(s, left);
            }
            return;
        }
        if (s.is(com.gigongibus.hungrycows.carve.Carving.MUG.get())) {
            String d = com.gigongibus.hungrycows.carve.MugItem.drink(s);
            if (d.equals("water")) cow.drinkWaterPortion(MUG_THIRST);
            else if (d.equals("milk") && cow.isBaby()) cow.drinkMilkPortion(p, MUG_MILK_SHARE);
            else return;
            if (!creative) {
                s.getTag().remove("Drink");
                s.getTag().remove("Milk");
                s.hurtAndBreak(1, p, pl -> {});
            }
            return;
        }
        cow.feedFromHand(p, s);
    }

    // ---------- доїння частинами ----------

    /** Подоїти pct% того, що у вимені: у відра з інвентаря (спершу недолиті того ж молока, потім порожні), далі в порожні кружки */
    static void milk(HungryCow cow, ServerPlayer p, int pct) {
        if (cow.isBaby() || !cow.repro.isFemale() || !cow.milk.isLactating()) return;
        int units = (int) Math.floor(cow.milk.amount() * pct / 100.0);
        int taken = fillContainers(cow, p, units);
        if (taken > 0 && cow.milk.take(taken)) {
            cow.playSound(net.minecraft.sounds.SoundEvents.COW_MILK, 1.0F, 1.0F);
            cow.getLookControl().setLookAt(p, 10F, 10F);
            milkFx(cow, taken);
        } else {
            p.displayClientMessage(Component.literal(cow.milk.amount() < 2 ? "Вим'я порожнє" : "Нема куди доїти"), true);
        }
    }

    /** Скільки молока вміщує відро для цього гравця */
    public static int bucketCap(net.minecraft.world.entity.player.Player p) {
        return p.hasEffect(ModEffects.COW_FRIEND.get()) ? CowMilk.FRIEND_BUCKET_COST : CowMilk.BUCKET_COST;
    }

    /**
     * Розлити units молока цієї корови по посуду гравця (спершу недолиті відра того ж молока, потім порожні відра, далі порожні
     * кружки — по MUG_COST); повертає, скільки влізло. З вимені НЕ забирає — це робить той, хто кличе.
     */
    public static int fillContainers(HungryCow cow, ServerPlayer p, int units) {
        int cap = bucketCap(p);
        MilkQuality q = cow.milk.quality();
        var inv = p.getInventory();
        int taken = 0;
        // 1) недолиті відра того ж молока
        for (int i = 0; i < inv.getContainerSize() && units > 0; i++) {
            ItemStack s = inv.getItem(i);
            if (!s.is(ModItems.QUALITY_MILK_BUCKET.get()) || QualityMilkBucketItem.quality(s) != q || fill(s) >= 100) continue;
            int room = (int) Math.round((100 - fill(s)) / 100.0 * cap);
            int put = Math.min(units, room);
            if (put <= 0) continue;
            setFill(s, fill(s) + (int) Math.round(put * 100.0 / cap));
            units -= put; taken += put;
        }
        // 2) порожні відра
        for (int i = 0; i < inv.getContainerSize() && units > 0; i++) {
            ItemStack s = inv.getItem(i);
            if (!s.is(Items.BUCKET)) continue;
            while (!s.isEmpty() && units > 0) {
                int put = Math.min(units, cap);
                ItemStack full = QualityMilkBucketItem.create(q);
                setFill(full, (int) Math.round(put * 100.0 / cap));
                s.shrink(1);
                if (!inv.add(full)) p.drop(full, false);
                units -= put; taken += put;
            }
        }
        // 3) порожні кружки
        for (int i = 0; i < inv.getContainerSize() && units >= CowMilk.MUG_COST; i++) {
            ItemStack s = inv.getItem(i);
            if (!s.is(com.gigongibus.hungrycows.carve.Carving.MUG.get()) || !com.gigongibus.hungrycows.carve.MugItem.drink(s).isEmpty()) continue;
            com.gigongibus.hungrycows.carve.MugItem.fillMilk(s, q);
            units -= CowMilk.MUG_COST; taken += CowMilk.MUG_COST;
        }
        return taken;
    }

    /** Чи є в гравця куди доїти молоко цієї корови (недолите відро того ж молока, порожнє відро чи порожня кружка) */
    public static boolean hasRoom(HungryCow cow, net.minecraft.world.entity.player.Player p) {
        MilkQuality q = cow.milk.quality();
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.is(Items.BUCKET)) return true;
            if (s.is(ModItems.QUALITY_MILK_BUCKET.get()) && QualityMilkBucketItem.quality(s) == q && fill(s) < 100) return true;
            if (s.is(com.gigongibus.hungrycows.carve.Carving.MUG.get()) && com.gigongibus.hungrycows.carve.MugItem.drink(s).isEmpty()) return true;
        }
        return false;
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
        if (p.level() instanceof net.minecraft.server.level.ServerLevel sl) {          // торкнувся — легкий шелест шерсті
            Vec3 at = partPoint(cow, l.part);
            sl.sendParticles(net.minecraft.core.particles.ParticleTypes.WHITE_ASH, at.x, at.y, at.z, 6, 0.15, 0.1, 0.15, 0.01);
        }
        cow.playSound(net.minecraft.sounds.SoundEvents.WOOL_HIT, 0.4F, 1.4F);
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
        if (!pages.isEmpty() && last.startsWith(header) && last.length() + line.length() + 2 < BOOK_PAGE_CHARS) {
            pages.set(pages.size() - 1, StringTag.valueOf(last + "\n\n" + line));
        } else {
            if (pages.size() >= BOOK_MAX_PAGES) return;
            if (pages.size() == 1 && last.isEmpty()) pages.remove(0);   // порожня перша сторінка нової книги
            pages.add(StringTag.valueOf(header + "\n\n" + line));
        }
        book.getOrCreateTag().put("pages", pages);
    }

    /** Відро води, налите не до краю: підказка «Налито на N%»; вилити на землю не можна — розхлюпується (відро порожніє) */
    @net.minecraftforge.fml.common.Mod.EventBusSubscriber(modid = HungryCowsMod.MODID)
    public static final class Events {
        @net.minecraftforge.eventbus.api.SubscribeEvent
        public static void onTooltip(net.minecraftforge.event.entity.player.ItemTooltipEvent e) {
            if (e.getItemStack().is(Items.WATER_BUCKET) && fill(e.getItemStack()) < 100)
                e.getToolTip().add(Component.literal("Налито на " + fill(e.getItemStack()) + "%").withStyle(net.minecraft.ChatFormatting.GRAY));
        }

        @net.minecraftforge.eventbus.api.SubscribeEvent
        public static void onUse(net.minecraftforge.event.entity.player.PlayerInteractEvent.RightClickItem e) {
            ItemStack s = e.getItemStack();
            if (!s.is(Items.WATER_BUCKET) || fill(s) >= 100) return;
            e.setCanceled(true);
            e.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
            Player p = e.getEntity();
            if (p.level().isClientSide) return;
            p.setItemInHand(e.getHand(), new ItemStack(Items.BUCKET));
            p.level().playSound(null, p.blockPosition(), net.minecraft.sounds.SoundEvents.BUCKET_EMPTY, net.minecraft.sounds.SoundSource.PLAYERS, 0.6F, 1.3F);
            if (p.level() instanceof net.minecraft.server.level.ServerLevel sl)
                sl.sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH, p.getX(), p.getY() + 0.3, p.getZ(), 12, 0.4, 0.1, 0.4, 0.1);
        }
    }

    // ---------- що видно у світі (Fij, 10.12: «не видно, що ти зробив») ----------
    public static final int EAT_CRUMBS = 10;            // крихти їжі з рота
    public static final int REFUSE_PUFFS = 3;           // пирхнула — клубочки з носа
    public static final int MILK_DROPS_PER_10 = 4;      // краплі молока: 4 на кожні 10 подоєного

    /** Де морда (у бика далеко попереду), на висоті рота */
    public static Vec3 muzzle(HungryCow cow) {
        double a = Math.toRadians(cow.getYHeadRot());
        double ahead = cow.bullModel() ? 1.3 : 0.9 * cow.sizeScale() * cow.ageScale();
        return cow.position().add(-Math.sin(a) * ahead, cow.getBbHeight() * 0.7, Math.cos(a) * ahead);
    }

    /** Точка частини тіла (голова, бік, зад, вим'я) — для частинок */
    public static Vec3 partPoint(HungryCow cow, Part part) {
        double a = Math.toRadians(cow.yBodyRot), k = cow.sizeScale() * cow.ageScale();
        Vec3 fwd = new Vec3(-Math.sin(a), 0, Math.cos(a));
        return switch (part) {
            case HEAD -> muzzle(cow);
            case BODY -> cow.position().add(0, cow.getBbHeight() * 0.75, 0);
            case REAR -> cow.position().add(fwd.scale(-0.7 * k)).add(0, cow.getBbHeight() * 0.7, 0);
            case UDDER -> cow.position().add(fwd.scale(-0.45 * k)).add(0, cow.getBbHeight() * 0.3, 0);
        };
    }

    /** З'їла з рук: крихти тієї їжі з рота, голова донизу */
    public static void eatFx(HungryCow cow, ItemStack food) {
        if (!(cow.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
        Vec3 m = muzzle(cow);
        sl.sendParticles(new net.minecraft.core.particles.ItemParticleOption(net.minecraft.core.particles.ParticleTypes.ITEM, food),
                m.x, m.y - 0.1, m.z, EAT_CRUMBS, 0.12, 0.08, 0.12, 0.05);
        cow.graze(m.add(0, -0.6, 0));
    }

    /** Не взяла: пирхає (клубочки з носа, тихе мукання) і відвертає голову від гравця */
    public static void refuseFx(HungryCow cow, Player p) {
        if (!(cow.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
        Vec3 m = muzzle(cow);
        sl.sendParticles(net.minecraft.core.particles.ParticleTypes.POOF, m.x, m.y, m.z, REFUSE_PUFFS, 0.05, 0.02, 0.05, 0.01);
        cow.playSound(com.gigongibus.hungrycows.ModSounds.BREATH.get(), 0.9F, 1.3F);
        cow.getLookControl().setLookAt(cow.getX() * 2 - p.getX(), cow.getEyeY(), cow.getZ() * 2 - p.getZ());
    }

    /** Попила з відра: бризки з морди (молоко — білі краплі) */
    public static void drinkFx(HungryCow cow, boolean milk) {
        if (!(cow.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
        Vec3 m = muzzle(cow);
        if (milk) sl.sendParticles(net.minecraft.core.particles.ParticleTypes.SNOWFLAKE, m.x, m.y - 0.15, m.z, 6, 0.1, 0.05, 0.1, 0.0);
        else sl.sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH, m.x, m.y - 0.15, m.z, 10, 0.12, 0.05, 0.12, 0.1);
        cow.graze(m.add(0, -0.6, 0));
    }

    /** Подоїла: білі краплі з-під вимені, що більше — то більше */
    static void milkFx(HungryCow cow, int units) {
        if (!(cow.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
        Vec3 u = partPoint(cow, Part.UDDER);
        int n = Math.max(3, units * MILK_DROPS_PER_10 / 10);
        sl.sendParticles(net.minecraft.core.particles.ParticleTypes.SNOWFLAKE, u.x, u.y, u.z, n, 0.12, 0.05, 0.12, 0.0);
        sl.sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH, u.x, cow.getY() + 0.05, u.z, n, 0.2, 0.0, 0.2, 0.05);
    }
}
