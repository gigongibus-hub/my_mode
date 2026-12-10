package com.gigongibus.hungrycows;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/**
 * Книга «Корововедення»: збирає сторінки про корову на сервері й надсилає гравцю.
 * Кожен розділ починається з рядка "#Назва" і відкривається з нової сторінки.
 * Нова механіка = новий розділ у pages().
 */
public final class CowBook {

    private CowBook() {
    }

    public static void open(ServerPlayer player, HungryCow cow) {
        ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new OpenCowBookPacket(pages(player, cow)));
    }

    // Fij (28.11): порода корів (модель Fij, поки одна масть на вигляд; гени масті лишаються й передаються)
    public static final String BREED = "Древенська-степова";

    // «Корововед» (духовний документ, Fij): лише головне — ім'я, вік, стать, масть, молоко, родовід, характер, гени
    public static List<String> essentials(HungryCow cow) {
        List<String> out = new ArrayList<>();
        boolean female = cow.repro.isFemale();
        out.add("#" + cow.family.name);
        out.add("Стать: " + (female ? "самка" : "бик"));
        out.add("Вік: " + (cow.isBaby() ? "теля, " + CowCalfhood.stage(cow).title + " (доба " + (int) CowCalfhood.days(cow) + " з " + HungryCow.CALF_GROW_DAYS + ")" : "доросла"));
        out.add(cow.aging.line());
        out.add("Порода: " + BREED);
        out.add("Масть: " + cow.genes.coatName());
        out.add("#Молоко");
        if (!female) out.add("Бик: молока не дає");
        else {
            String milk = cow.milk.label();
            out.add(milk != null ? milk + " з " + cow.milk.max() : "Молока немає (лише після пологів)");
            out.add("Якість: " + cow.milk.quality().letter + " — " + cow.milk.quality().description);
            out.add("Раціон з останніх пологів: " + cow.milk.dietText());
        }
        out.add("#Родовід");
        out.addAll(cow.family.familyLines());
        out.addAll(cow.inbreeding.lines());
        out.add("#Характер");
        for (CowCharacter.Trait trait : CowCharacter.Trait.values()) out.add(trait.title + ": " + cow.character.get(trait));
        out.add("#Гени");
        out.add("Число = середнє двох копій. 50 — як у звичайної корови.");
        out.addAll(cow.genes.lines());
        return out;
    }

    /** Розділ «Мати й теля» */
    static List<String> bondLines(HungryCow cow) {
        List<String> out = new ArrayList<>();
        if (cow.isBaby()) {
            CowCalfhood.Stage st = CowCalfhood.stage(cow);
            out.add("Етап: " + st.title);
            HungryCow m = cow.family.findMother();
            if (m != null) {
                out.add("Мати: " + m.family.name + " (" + Math.round(cow.distanceTo(m)) + " бл.)");
                if (m.bond.rejects(cow)) out.add("Мати його не приймає: відганяє від вимені. Прив'язана на повідку — терпить ("
                        + m.bond.acceptFeeds + "/" + CowBond.ACCEPT_FEEDS + ")");
            } else if (cow.family.hasPlayerMother()) out.add("Мати — гравець, що вигодував");
            else if (cow.family.hasCowMother()) out.add("Мати далеко");
            else out.add("Сирота: шукає самку з молоком");
            double far = CowCalfhood.maxDistance(cow);
            out.add(far < 0 ? "Уже не тримається матері" : "Відходить від матері до " + Math.round(far) + " бл.");
            if (cow.bond.lost) out.add("Загубилось: кличе матір, іде туди, де бачило її востаннє");
            if (cow.bond.weakTwin) out.add("Друге з двійні: слабше (менше здоров'я, швидше голодніє)");
        } else if (cow.repro.isFemale()) {
            HungryCow calf = CowCalfhood.ownCalf(cow, 96);
            out.add(calf != null ? "Теля: " + calf.family.name + " (" + Math.round(cow.distanceTo(calf)) + " бл., "
                    + CowCalfhood.stage(calf).title + ")" : "Теляти поруч немає");
            if (cow.bond.rejected != null) out.add("Не прийняла одне теля (на повідку терпить і з часом приймає)");
            if (cow.bond.searching) out.add("Шукає теля: мукає, іде до нього якомога ближче");
            if (cow.bond.grieving()) out.add("Нещодавно втратила теля: чуже прийме охочіше");
            out.add("Материнський інстинкт: " + Math.round(cow.character.fraction(CowCharacter.Trait.MATERNAL) * 100) + "%");
        } else {
            out.add("Бик: до телят байдужий");
        }
        return out;
    }

    static List<String> pages(Player reader, HungryCow cow) {
        List<String> out = new ArrayList<>();
        boolean female = cow.repro.isFemale();

        // 1. Загальне
        out.add("#" + cow.family.name);
        out.add("Стать: " + (female ? "самка" : "бик"));
        out.add("Вік: " + (cow.isBaby() ? "теля, " + CowCalfhood.stage(cow).title + " (доба " + (int) CowCalfhood.days(cow) + " з " + HungryCow.CALF_GROW_DAYS + ")" : "доросла"));
        out.add(cow.aging.line());
        out.add("Порода: " + BREED);
        out.add("Масть: " + cow.genes.coatName());
        out.add("Здоров'я: " + Math.round(cow.getHealth()) + " з " + Math.round(cow.getMaxHealth()));
        if (cow.repro.isExhausted()) out.add("Більше не народжує, ходить повільніше");

        // 2. Потреби
        out.add("#Потреби");
        BlockPos home = cow.home.home();
        BlockPos tree = cow.home.treeSpot();
        out.add("Дім: " + (home == null ? (tree != null ? "немає, спить під деревом (" + tree.getX() + " " + tree.getY() + " " + tree.getZ() + ")" : "ще не знайшла") : home.getX() + " " + home.getY() + " " + home.getZ()
                + " (" + Math.round(Math.sqrt(cow.distanceToSqr(home.getX(), home.getY(), home.getZ()))) + " бл.)")
                + (home != null ? ", бали " + cow.home.homeScore() + " з 13" : "")
                + (cow.sleeping ? " — спить" : ""));
        out.add("Спрага: " + cow.thirst + " (п'є з " + HungryCow.THIRSTY_AT + ", зневоднення з " + HungryCow.DEHYDRATE_AT + ")"
                + (cow.inSun() ? " — на сонці" : ""));
        out.add("Голод: " + cow.hunger + " (шукає їжу з " + cow.hungryAt() + " з урахуванням апетиту, голодує з "
                + HungryCow.STARVE_AT + ")");
        out.add("Втома: " + cow.fatigue + " (відпочиває за відчуттям з " + HungryCow.TIRED_AT + ")");
        out.add("Страх: " + cow.fear + " (тікає за відчуттям з " + cow.scaredAt() + ")");
        out.add(cow.heat.line());
        {
            BlockPos floor = cow.floorPos();
            net.minecraft.world.level.block.state.BlockState fs = cow.level().getBlockState(floor);
            String what = fs.getBlock() instanceof CowHayBlock
                    ? "сіно (" + CowHayBlock.describe(fs.getValue(CowHayBlock.STAGE).id, fs.getValue(CowHayBlock.COND).id, null) + ")"
                    : fs.getBlock().getName().getString();
            if (cow.starEaten > 0) out.add("Зірочник: з'їла " + cow.starEaten + " р. — світиться (" + cow.starGlowLevel() + "), приманює злих мобів");
            if (cow.fungusEaten > 0) out.add("Вогняний гриб: з'їла " + cow.fungusEaten + " р. — тягне до нього");
            out.add("Під ногами: " + what + ", зручність " + CowHayBlock.comfort(cow.level(), floor));
        }
        out.add(cow.disease.line());
        if (cow.infection.line() != null) out.add(cow.infection.line());
        if (cow.choking) out.add("ПОДАВИЛАСЯ! Вдар її, щоб урятувати");
        if (cow.isBaby()) out.add(CowCalfhood.grassShare(cow) <= 0 ? "Теля п'є лише молоко" : "Теля п'є молоко й пробує траву (бере з неї " + Math.round(CowCalfhood.grassShare(cow) * 100) + "%)");

        // 2б. Самопочуття і речовини
        out.addAll(cow.chem.lines());

        // 3. Довіра
        out.add("#Довіра");
        int t = cow.realTrustOf(reader);
        if (HungryCow.isDisguised(reader)) out.add("Ти в гарбузі: корова тебе не впізнає");
        out.add("До тебе: " + t);
        out.add(trustStatus(t));
        out.add("Пам'ятає гравців: " + cow.trust.knownPlayers());

        // 4. Розмноження й молоко
        out.add("#Розмноження і молоко");
        if (cow.isBaby()) {
            out.add("Теля ще не розмножується");
        } else {
            if (female) {
                out.add("Телят народила: " + cow.repro.births() + " з " + cow.repro.birthLimit());
                out.add("Цикл: " + cow.cycle.phase().title
                        + (cow.cycle.phase() != CowCycle.Phase.NONE && cow.cycle.phase() != CowCycle.Phase.PREGNANT
                        ? ", ще " + cow.cycle.daysLeft() + " діб" : ""));
                if (cow.repro.isFreemartin()) out.add("Безплідна: фримартинізм (сестра бика-двійняти)");
                else if (cow.repro.isInfertile()) out.add("Безплідна від народження");
                if (cow.repro.inLabor()) {
                    out.add("Пологи: ще " + cow.repro.laborSecondsLeft() + " с"
                            + (cow.repro.isAssisted() ? " (допомогли)" : ""));
                    out.add("Допомогти: підійди ззаду, присядь і тримай ПКМ порожньою рукою 3 с");
                } else if (cow.cycle.pregnancyVisible()) {
                    out.add("Вагітна: ще " + cow.repro.pregnancyText());
                } else if ((cow.cycle.inEstrus() && cow.cycle.matedThisEstrus()) || cow.cycle.inMetestrus()) {
                    out.add("Чи вагітна: поки невідомо (стане видно в діеструсі)");
                } else if (cow.cycle.phase() == CowCycle.Phase.DIESTRUS && cow.cycle.matedThisEstrus()) {
                    out.add("Цього разу не завагітніла");
                }
                String milk = cow.milk.label();
                out.add(milk != null ? milk + " з " + cow.milk.max() : "Молока немає (лише після пологів)");
                out.add("Раціон з останніх пологів: " + cow.milk.dietText());
            } else {
                out.add("Бик: молока не дає");
            }
        }

        // 4б. Мати й теля (Fij прийняв ідею, 08.12)
        out.add("#Мати й теля");
        out.addAll(bondLines(cow));

        // 5. Родовід
        out.add("#Родовід");
        out.addAll(cow.family.familyLines());
        out.addAll(cow.inbreeding.lines());

        // 6. Характер
        out.add("#Характер");
        out.add("Риса = ген " + Math.round(CowCharacter.GENE_SHARE * 100) + "% + досвід");
        for (CowCharacter.Trait trait : CowCharacter.Trait.values()) {
            out.add(trait.title + ": " + cow.character.get(trait));
        }
        out.add("Дощ: " + cow.rainAttitude());
        if (cow.inHotBiome()) out.add("Жаркий біом: удень спить, вночі пасеться");
        // 6а. Зір
        out.addAll(cow.vision.lines());
        out.addAll(cow.smell.lines());
        out.addAll(cow.hearing.lines());
        out.addAll(cow.taste.lines());
        out.addAll(cow.touch.lines());
        out.addAll(cow.episodes.lines());
        out.addAll(cow.psyche.lines());
        // 6б. Мозок
        out.addAll(cow.brain.lines());

        // 6г. Стадо
        out.addAll(cow.herd.lines());

        // 6в. Пам'ять
        out.addAll(cow.memory.lines(reader));

        // 7. Гени
        out.add("#Гени");
        out.add("Число = середнє двох копій (від матері / від батька).");
        out.add("50 — як у звичайної корови. ▲ — вище 65, ▼ — нижче 35.");
        out.add("Ген 100 або 0 змінює звичайне число на ±30%.");
        out.addAll(cow.genes.lines());
        return out;
    }

    private static String trustStatus(int t) {
        if (t >= CowTrust.BOND_FROM) return "Найкращий друг: ходить за тобою";
        if (t >= CowTrust.FRIEND_FROM) return "Друг: не боїться, підходить";
        if (t > 0) return "Трохи довіряє";
        if (t == 0) return "Не знає тебе";
        return "Ворожа: може напасти";
    }
}
