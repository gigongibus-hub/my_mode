package com.gigongibus.hungrycows;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.PanicGoal;
import net.minecraft.world.entity.ai.goal.TemptGoal;
import net.minecraft.world.entity.ai.goal.WaterAvoidingRandomStrollGoal;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Spider;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.Items;
import net.minecraft.tags.BlockTags;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import com.gigongibus.hungrycows.CowCharacter.Experience;
import com.gigongibus.hungrycows.CowCharacter.Trait;
import com.gigongibus.hungrycows.ai.GrieveGoal;
import com.gigongibus.hungrycows.ai.UnconsciousGoal;
import java.util.EnumMap;
import java.util.UUID;
import net.minecraftforge.registries.ForgeRegistries;
import com.gigongibus.hungrycows.ai.ApproachPlayerGoal;
import com.gigongibus.hungrycows.ai.AvoidBadPlaceGoal;
import com.gigongibus.hungrycows.ai.BullCourtGoal;
import com.gigongibus.hungrycows.ai.HerdCohesionGoal;
import com.gigongibus.hungrycows.ai.HerdUpGoal;
import com.gigongibus.hungrycows.ai.PersonalSpaceGoal;
import com.gigongibus.hungrycows.ai.InvestigateGoal;
import com.gigongibus.hungrycows.ai.MotherCalfGoal;
import com.gigongibus.hungrycows.ai.RuminateGoal;
import com.gigongibus.hungrycows.ai.SeekShadeGoal;
import com.gigongibus.hungrycows.ai.SleepGoal;
import com.gigongibus.hungrycows.ai.ScanGoal;
import com.gigongibus.hungrycows.ai.GoOutGoal;
import com.gigongibus.hungrycows.ai.WatchGoal;
import com.gigongibus.hungrycows.ai.SwimGoal;
import com.gigongibus.hungrycows.ai.MateGoal;
import com.gigongibus.hungrycows.ai.DefendCalfGoal;
import com.gigongibus.hungrycows.ai.DrinkMilkGoal;
import com.gigongibus.hungrycows.ai.DrinkWaterGoal;
import com.gigongibus.hungrycows.ai.FindFosterGoal;
import com.gigongibus.hungrycows.ai.FollowMotherGoal;
import com.gigongibus.hungrycows.ai.NurseGoal;
import com.gigongibus.hungrycows.ai.AvoidBluetGoal;
import com.gigongibus.hungrycows.ai.FearGoal;
import com.gigongibus.hungrycows.ai.LaborGoal;
import com.gigongibus.hungrycows.ai.RestGoal;
import com.gigongibus.hungrycows.ai.SeekGrassGoal;

import java.util.stream.Collectors;

public class HungryCow extends Cow implements software.bernie.geckolib.animatable.GeoEntity {
    public static final int TIME_SPEED = 1;              // у скільки разів швидше росте голод і втома (1 = звичайно)
    public static final int NIGHT_EAT_AT = 40;           // уночі голод 40+ — встає й іде їсти (Fij: раніше лише з 60 і гинули)
    public static final int NIGHT_DRINK_AT = 45;         // спрага 45+ — іде пити, навіть уночі зі сну
    public static final double SLEEP_NEEDS = 0.5;        // уві сні голод і спрага ростуть удвічі повільніше (Fij)
    public static final double HUNGER_EFFECT_MULTIPLIER = 2.0; // ефект «Голод» (брудне сіно): голод росте вдвічі швидше (Fij)
    // «Грибна лють» (план Fij): вогняний гриб — 1 доба люті, потім жар. ЛЮТЬ: рекомендації Claude, Fij ще не підтвердив
    public static final int MUSHROOM_RAGE_SECONDS = 1200;  // 1 ігрова доба
    public static final double RAGE_RADIUS = 8;            // б'є всіх навколо місця, де з'їла, у радіусі 8 бл.
    public static final double RAGE_FEAR = 25;             // інші корови бояться корову в люті: +25 страху за секунду поруч (6 бл.)
    public static final double RAGE_STAY = 4;              // у люті ходить біля місця, де з'їла гриб (до 4 бл.)
    // тяга до вогняного гриба (Fij: «чим більше з'їсть, тим більше хоче»)
    public static final int FUNGUS_CRAVE_MAX = 10;         // рахує до 10 з'їдених (далі тяга не росте)
    public static final double FUNGUS_CRAVE_SCORE = 10;    // кожен з'їдений: +10 балів грибу при виборі їжі
    public static final double FUNGUS_CRAVE_TASTY = 3;     // ... і смачніше: дофамін +3 за кожен
    public static final int FUNGUS_CRAVE_HUNGER = 20;      // з'їла хоч раз — іде до гриба вже з голоду 20 ...
    public static final int FUNGUS_CRAVE_HUNGER_STEP = 2;  // ... і ще на 2 раніше за кожен з'їдений ...
    public static final int FUNGUS_CRAVE_HUNGER_MIN = 5;   // ... але не раніше голоду 5
    // зірочник (Fij, 14.11): з'їла — назавжди світиться в темряві й приманює злих мобів; що більше з'їла, то сильніше
    public static final int STAR_MAX = 10;                 // рахує до 10 з'їдених
    public static final int STAR_GLOW_FIRST = 4;           // перший раз — трохи світиться (яскравість 4 з 15) ...
    public static final int STAR_GLOW_STEP = 2;            // ... кожен наступний +2 (до 15)
    public static final double STAR_LURE_RANGE = 8;        // приманює: радіус 8 бл. × (1 + з'їдено) («в 1 раз більше» за кожен), ...
    public static final double STAR_LURE_RANGE_MAX = 48;   // ... не далі 48 бл.
    public static final double STAR_LURE_CHANCE = 0.1;     // кожні 5 с злий моб у радіусі без цілі йде на неї: 10% × (1 + з'їдено)
    public static final int STAR_LURE_EVERY = 5;           // перевірка раз на 5 с
    public static final int STAR_CLOSE_FIRST = 3;          // скелети й крипери (Fij): після першого разу помічають з 3 бл. ...
    public static final int STAR_CLOSE_STEP = 1;           // ... і щоразу на 1 бл. далі (завжди йдуть на неї)
    public static final int STAR_LIGHT_EVERY = 4;          // світло навколо (невидимий блок світла) переставляє раз на 4 тіки
    public static final int FEVER_SECONDS = 300;           // потім 5 хв «горить зсередини» ...
    public static final double FEVER_HEAT_PER_SECOND = 1.5; // ... перегрівання +1,5/с (вода охолоджує, як від спеки)
    public static final int HUNGER_EVERY_SECONDS = 7;    // голод росте на 1 раз на стільки секунд (було 10) (для швидких тестів постав 1)
    public static final int FATIGUE_EVERY_SECONDS = 10;  // втома росте на 1 раз на стільки секунд
    // ================= ОБМІН РЕЧОВИН І ВТОМА (6б) =================
    public static final double PREGNANT_HUNGER = 0.2;    // вагітна голодніє на 20% швидше
    // ================= СПРАГА (ідея 10) =================
    public static final int THIRST_EVERY_SECONDS = 10;   // спрага +1 раз на стільки секунд (ген «швидкість спраги» ±30%)
    public static final double CALF_THIRST = 0.5;        // теля відчуває спрагу вдвічі повільніше (п'є молоко)
    public static final double SUN_THIRST = 2.0;         // на сонці (день, видно небо, без дощу) — удвічі швидше
    public static final double HOT_THIRST = 1.5;         // у спекотному біомі (пустеля, савана…) — у 1,5 раза
    public static final float HOT_BIOME = 1.0F;          // «спекотний» = температура біому вища за це
    public static final double RUN_THIRST = 2.0;         // бігає — удвічі
    public static final double LACTATING_THIRST = 0.5;   // дійна — на 50% швидше (молоко — це вода)
    public static final int THIRSTY_AT = 30;             // з цієї відчутої спраги корова йде пити
    public static final int DEHYDRATE_AT = 70;           // з такої спраги втрачає здоров'я і йде пити за будь-якого рішення
    public static final int DEHYDRATE_DAMAGE_SECONDS = 5; // урон 1 HP раз на стільки секунд
    public static final int DRINK_AMOUNT = 50;           // одне пиття знімає стільки спраги
    public static final int CALF_MILK_THIRST = 35;       // теля: один раз попити молока знімає стільки спраги

    public static final int SLEEP_FROM_TIME = 12000;     // з сутінків (12000 — захід сонця) іде на ночівлю
    public static final int SLEEP_UNTIL_TIME = 23500;    // до світанку
    public static final double SLEEP_FEAR = 0.5;         // сплячу корову гравець лякає вдвічі менше
    public static final double FIELD_BONUS = 10;         // вдень трава на відкритому місці (поле) привабливіша на стільки балів

    public static final double LACTATING_HUNGER = 0.3;   // дійна (є молоко) — на 30% швидше (разом з вагітністю +50%)
    public static final double RUN_HUNGER = 2.0;         // бігає (тікає, гасає в тічку) — голодніє вдвічі швидше
    public static final double REST_HUNGER = 0.5;        // відпочиває — удвічі повільніше
    public static final double RUN_FATIGUE = 2.0;        // бігає — втомлюється вдвічі швидше
    public static final double RUN_BLOCKS_PER_SECOND = 3.5; // «бігає» = за секунду пройшла більше стількох блоків
    public static final int TIRED_AT = 40;               // з якої відчутої втоми корова йде відпочивати
    // ================= СТРАХ ВІД ГРАВЦЯ (за секунду) =================
    // Що ближче гравець, то сильніше лякає (на краю радіуса 0, біля самої корови найбільше),
    // а кожен крок ДО корови додає ще; присівши — усе вдвічі менше.
    public static final double FEAR_RANGE = 6.0;         // з якої відстані корова лякається незнайомого гравця
    public static final double FEAR_WALKING = 3;         // гравець ходить поруч (біля самої корови)
    public static final double FEAR_RUNNING = 40;        // біжить
    public static final double FEAR_JUMPING = 35;        // стрибає
    public static final int FEAR_STILL = 2;              // стоїть на місці (корова за цей час заспокоюється на 1–3)
    public static final double FEAR_PER_BLOCK = 2;       // за кожен блок, на який гравець наблизився (на краю) ...
    public static final double FEAR_PER_BLOCK_CLOSE = 2; // ... + стільки ще біля самої корови (тобто до 4 за блок)
    public static final double FEAR_CROUCH_FACTOR = 0.67; // присівши — страх у півтора раза менший
    public static final double FEAR_PUMPKIN_FACTOR = 1.5; // у вирізаному гарбузі — страх у півтора раза більший (і корова не впізнає)
    public static final double STILL_MOVE = 0.5;         // «стоїть на місці» = за секунду зрушив менше ніж на пів блока
    public static final double ALARM_RADIUS = 8;         // корова тікає — корови ближче цього лякаються теж
    public static final int ALARM_FEAR = 25;             // скільки страху передається (× чутливість до стресу 0.5–1.5)
    public static final int ALARM_HIT_FEAR = 35;         // бачила, як гравець ударив корову: страх одразу
    public static final double FRIEND_ALARM_FACTOR = 0.3; // стадо тікає від твого друга-гравця: корова лякається лише на 30% і не тікає
    public static final int FRIEND_HIT_SCARY_TICKS = 100; // друг, що вдарив, страшний ще 5 с
    public static final int ALARM_MEMORY_TICKS = 200;    // 10 с пам'ятає, від кого тікати ...
    public static final double ALARM_MEMORY_RANGE = 20;  // ... навіть якщо він далі (до 20 блоків)
    public static final int ALARM_COOLDOWN_TICKS = 100;  // одна корова «заражається» страхом не частіше раз на 5 с
    public static final int PANIC_AT = 80;               // з такого страху тікає за будь-якого відчуття (рефлекс)
    public static final int EXHAUSTED_AT = 100;          // з такої справжньої втоми відпочиває за будь-якого відчуття

    public static final int CALF_GROW_DAYS = 100;        // за скільки діб виростає теля
    public static final int CALF_GROW_TICKS = CALF_GROW_DAYS * 24000; // вік теляти в тіках (росте на 1 за тік)
    public static final int HUNGRY_AT = 30;              // з цього голоду корова шукає їжу (ген HUNGER_THRESHOLD ±30%)
    public static final int STARVE_DAMAGE_SECONDS = 4;   // при голодуванні урон раз на стільки секунд (ген STARVE_RESIST ±30%)
    // Ванільний пошук шляху: корова точно в центрі блока (так ставить яйце призову чи /summon) за деякої ширини
    // (ген розміру) ніколи не «проходить» першу точку шляху — стоїть, доки її не штовхнуть. Виправлення:
    public static final int PATH_STUCK_TICKS = 10;       // стоїть на першій точці у своїй клітинці стільки тіків — до наступної точки
    // Неспокій біля хліва (Fij): удень надворі ближче NEAR_BARN блоків від даху корова стає неспокійною (тут витоптано, тісно)
    // і йде на пасовище (GoOutGoal), коли неспокій дійде до UNREST_GO. Активна й допитлива — швидше; на пасовищі спадає.
    public static final int NEAR_BARN = 6;               // «біля хліва» = дах ближче 6 блоків
    public static final double UNREST_GAIN = 2.0;        // щосекунди біля хліва: +2 × (0,5 + активність) + 1 × допитливість
    public static final double UNREST_CURIOUS = 1.0;
    public static final double UNREST_DECAY = 3.0;       // не біля хліва (або вночі, або в хліві) — спадає на 3 щосекунди
    public static final double UNREST_GO = 30;           // з такого неспокою йде на пасовище
    // Зіткнення корів (Fij): друга корова врізалась у цю — 5% шансу, що ця хвицне її
    public static final double KICK_COW_CHANCE = 0.05;   // шанс хвицнути ту, що врізалась
    public static final float KICK_COW_DAMAGE = 1.0F;    // урон (пів серця) × ген «сила удару»
    public static final float KICK_COW_KNOCKBACK = 0.4F; // відкидає трохи
    public static final double BUMP_SPEED = 0.04;        // «врізалась» = ішла на неї швидше 0,04 блока за тік
    public static final int BUMP_COOLDOWN = 60;          // зіткнення однієї корови рахується не частіше раз на 3 с
    public static final int KICK_FEAR = 20;              // страх тієї, кого хвицнули (від хижака — 50)
    // Бики й «бий або тікай» (ідея Fij 12)
    public static final double BULL_DAMAGE = 2.0;        // бик б'є вдвічі сильніше (1 серце замість пів)
    public static final double BULL_KNOCKBACK = 1.5;     // і відкидає в 1,5 раза далі
    public static final double BULL_SPEED = 0.15;        // бик на 15% швидший
    public static final double FIGHT_CHANCE_BULL = 0.8;  // замість утечі напасти: бик 80% ...
    public static final double FIGHT_CHANCE_COW = 0.4;   // ... корова 40%
    public static final double FIGHT_AGGRESSION = 0.3;   // агресивність 100 → +15%, 0 → −15%
    public static final double FIGHT_BRAVERY = 0.2;      // сміливість 100 → +10%, 0 → −10%
    public static final double FIGHT_FEARFULNESS = 0.3;  // полохливість 100 → −15%, 0 → +15%
    public static final double FIGHT_MIN = 0.02, FIGHT_MAX = 0.97;
    public static final double FIGHT_HEALTH_MIN = 1.0 / 3.0; // поранена до третини здоров'я — не б'ється, тікає
    public static final int FIGHT_TICKS = 200;           // б'ється щонайдовше 10 с
    public static final double FIGHT_SPEED = 1.3;        // іде на ворога швидше звичайного
    public static final int FIGHT_PLAYER_HIT_TICKS = 200; // на гравця нападає, лише якщо той бив її за останні 10 с
    public static final double RAM_REACH = 1.0;          // б'є, коли між ними менше 1 блока (від краю до краю)
    public double barnUnrest = 0;
    public static final int DAY_EAT_AT = 25;             // удень з цього голоду йде пастися завжди (не чекає мозку)
    public static final int MORNING_EAT_AT = 5;          // уранці (після сну) з цього голоду виходить пастися
    public static final int MORNING_FROM = 23500;        // ранок: від світанку ...
    public static final int MORNING_UNTIL = 3000;        // ... до 3000 (≈ 3 хв гри)
    public static final int STARVE_AT = 60;              // з цього голоду корова отримує урон
    public static final int GRASS_BLOCK_FOOD = 15;       // трав'яний блок: скільки голоду знімає (було 30)
    public static final float GRASS_BLOCK_HEAL = 2.0F;   // трав'яний блок: скільки лікує
    public static final int PLANT_FOOD = 10;             // трава-рослина: скільки голоду знімає (було 50; корова пасеться часто й потроху)
    public static final float PLANT_HEAL = 4.0F;         // трава-рослина: скільки лікує
    public static final int TALL_PLANT_FOOD = 15;        // висока трава: трохи більше за низьку (було 65)
    public static final float TALL_PLANT_HEAL = 5.0F;    // висока трава: скільки лікує
    public static final int MOSS_BLOCK_FOOD = 10;        // моховий блок: скільки голоду знімає

    public static final float CHOKE_MULTIPLIER = 1.0F;   // множник шансу подавитися: 100 = завжди (для тестів), 1 = звичайно
    public static final float CHOKE_TEST_CHANCE = 0.0F;  // тест: однаковий шанс подавитися для всієї такої їжі (0.5 = 50%);
                                                         // 0 = шанс із CowFood × CHOKE_MULTIPLIER
    public static final float CHOKE_DAMAGE = 1.0F;       // урон від подавлення кожні 4 секунди
    public static final int CHOKE_SLOWNESS = 1;          // сповільнення: 0 = I, 1 = II
    public static final int CURE_FEAR = 10;              // скільки страху, якщо вдарити подавлену корову
    public static final int CALF_BUCKET_FOOD = 175;      // скільки голоду теляти знімає відро молока з рук гравця (≈25 одиниць)

    // ================= ЗАХИСТ ТЕЛЯТИ =================
    public static final int DEFEND_TICKS = 140;          // скільки корови б'ють того, хто вдарив теля (7 сек)
    public static final double DEFEND_RADIUS = 10.0;     // з якої відстані інші корови заступаються
    // шанс, що інша доросла корова заступиться (мати завжди), залежить від материнського інстинкту: див. DEFEND_CHANCE_MIN/MAX
    public static final float MOTHER_DAMAGE_MULTIPLIER = 2.0F; // мати б'є вдвічі сильніше
    public static final int DEFEND_TRUST_MOTHER = 30;    // скільки довіри втрачає мати
    public static final int DEFEND_TRUST_OTHERS = 10;    // скільки довіри втрачають інші
    public static final int FEAR_AFTER_DEFEND = 60;      // страх після захисту: корова тікає

    // ================= ДРУГ КОРОВИ =================
    public static final double FRIEND_EFFECT_RANGE = 8.0;    // з якої відстані корова з довірою 200 дає ефект
    public static final int FRIEND_EFFECT_TICKS = 6000;      // скільки діє ефект після того, як гравець відійшов (5 хв)

    // ================= ХАРАКТЕР: як риси змінюють поведінку =================
    public static final int SCARED_AT_CALM = 15;         // з якого страху тікає найменш полохлива (полохливість 0)
    public static final int SCARED_AT_TIMID = 5;         // з якого страху тікає найполохливіша (полохливість 100)
    public static final int FEAR_DECAY_MIN = 1;          // на скільки за секунду спадає страх: сміливість 0 ...
    public static final int FEAR_DECAY_MAX = 3;          // ... і сміливість 100 (при 50 — 2, як було)
    public static final double TRUST_GAIN_MIN = 0.5;     // множник росту довіри: прив'язаність до людей 0 ...
    public static final double TRUST_GAIN_MAX = 1.5;     // ... і 100 (при 50 — ×1)
    public static final double CHARGE_PAUSE_MAX = 1.5;   // пауза між нападами ворожої корови: агресивність 0 — ×1.5 ...
    public static final double CHARGE_PAUSE_MIN = 0.5;   // ... агресивність 100 — ×0.5
    public static final float DEFEND_CHANCE_MIN = 0.2F;  // шанс заступитися за чуже теля: материнський інстинкт 0 ...
    public static final float DEFEND_CHANCE_MAX = 0.8F;  // ... і 100 (при 50 — 50%, як було)
    public static final double PAIN_FEAR_MIN = 0.5;      // страх від удару: чутливість до болю 0 — ×0.5 ...
    public static final double PAIN_FEAR_MAX = 1.5;      // ... і 100 — ×1.5

    // ================= ДОСВІД: паузи, щоб повтори не накопичувались =================
    public static final int HIT_EXPERIENCE_COOLDOWN = 20;      // удар гравця: не частіше раз на 1 с
    public static final int SAW_HIT_EXPERIENCE_COOLDOWN = 200; // бачила удар іншої корови: раз на 10 с
    public static final int EXPLOSION_EXPERIENCE_COOLDOWN = 100; // вибух поруч: раз на 5 с
    public static final int FIRE_EXPERIENCE_COOLDOWN = 1200;   // вогонь поруч: раз на хвилину
    public static final int FIRE_CHECK_SECONDS = 5;            // як часто дивитись, чи щось горить поруч
    public static final int FIRE_RADIUS = 4;                   // на скільки блоків навколо

    // ================= ПОВОРОТ ГОЛОВИ (Fij, 16.12: «корови надто різко повертають голову») =================
    // Цілі просять повернути голову з будь-якою швидкістю (часто 30° за тік = 600° за секунду) — корова її не перевищує
    public static final float HEAD_TURN_CALM = 6F;       // спокійна: не швидше 6° за тік (90° — за ~0,75 с)
    public static final float HEAD_TURN_ALERT = 15F;     // налякана, бик націлився чи б'є: не швидше 15° за тік (90° — за 0,3 с)

    // ================= ТІЛО (гени) =================
    public static final float SIZE_MIN = 0.85F;          // розмір: ген 0 → 85% звичайного ...
    public static final float SIZE_MAX = 1.15F;          // ... ген 100 → 115%
    public static final double SIZE_HEALTH = 1.0;        // більша на 15% → здоров'я +15% (×1.0 від різниці розміру)
    public static final double SIZE_SLOWDOWN = 0.5;      // більша на 15% → повільніша на 7.5% (×0.5 від різниці)
    public static final double KNOCKBACK_RESIST_MAX = 0.3; // ген «стійкість до відкидання» 100 → 30% стійкості (нижче 50 — 0)
    private static final UUID HEALTH_GENE_ID = UUID.fromString("3b0f6f7e-0c55-4a8e-8f61-6f3c8f0a9b21");
    private static final UUID SPEED_GENE_ID = UUID.fromString("a8f3d2c4-5e71-4b0a-9c2d-1e6f7a8b9c30");
    private static final UUID KNOCKBACK_GENE_ID = UUID.fromString("c1d2e3f4-a5b6-4c7d-8e9f-0a1b2c3d4e5f");

    public static final boolean DEBUG_MESSAGES = false;  // писати в чат про подавлення, довіру, напади та пологи

    public int hunger = 0;
    public int microActions = 0;   // скільки мікро-дій (шар простою) зробила — для заміру «живості» в тестах
    public final com.gigongibus.hungrycows.life.IdleLife life = new com.gigongibus.hungrycows.life.IdleLife(this, new LifeHost());
    private int chewUntil = 0;

    public int microCount() {
        return microActions;
    }
    public int thirst = 0;                          // спрага (ідея 10)
    private double thirstCarry = 0;
    private int dehydrateTimer = 0;
    public int fatigue = 0;
    public int fear = 0;
    public boolean choking = false;
    public int eatingTicksLeft = 0;                 // скільки тіків ще їсть блок, який поставив гравець

    public final CowTrust trust = new CowTrust();   // довіра до кожного гравця
    public final CowReproduction repro = new CowReproduction(this);   // стать, вагітність, пологи
    public final CowCycle cycle = new CowCycle(this);                 // статевий цикл самки (тічка)
    public final CowGenes genes = new CowGenes(this.getRandom());     // 71 ген, по дві копії
    public final CowMilk milk = new CowMilk(this);                    // шкала молока і якість
    public final CowFamily family = new CowFamily(this);              // ім'я, мати, родинне дерево
    public final CowBond bond = new CowBond(this);                    // мати й теля: загубилось, шукає, відкидання, двійнята (Fij 08.12)
    public final CowCharacter character = new CowCharacter(genes, this.getRandom()); // 14 рис: гени + досвід
    public final CowChemistry chem = new CowChemistry(this);          // речовини в крові й відчуття
    public final CowBrain brain = new CowBrain(this);                 // мозок: вибирає дії (крок 7)
    public final CowMemory memory = new CowMemory(this);              // відраза до їжі, звикання, місця
    public final CowHome home = new CowHome(this);                    // дім (укриття) і тінь (ідея 9)
    public final CowHerd herd = new CowHerd(this);                    // стадо, ватажок, ранг (ідея 11)
    public final CowSleep sleep = new CowSleep(this);                 // шкала сну і запам'ятована дорога додому
    public BlockPos smelledFood = null;                                 // їжа, яку чує носом (не бачить)
    public int smelledFoodTick = -100000;
    public final java.util.Map<BlockPos, Integer> smellIgnore = new java.util.HashMap<>();   // їжа на запах, до якої не дійти (до якого тіку не йти)
    public int foodNotSeenTick = -100000;                               // коли востаннє не побачила жодної їжі (SearchFoodGoal)
    // Напис над головою (етап 11): що зараз робить чи відчуває — показується 5 с
    public int stuckUntil = 0;   // справді застрягла (CowBody, рідко) — до якого тіку
    public float rearYaw = Float.NaN;   // згинається на повороті (CowBody): куди повернутий зад (перед — куди йде); NaN — пряма
    public String statusText = "";
    public int statusUntil = 0;

    public void status(String text) {
        statusText = text;
        statusUntil = this.tickCount + STATUS_TICKS;
    }

    public static final int STATUS_TICKS = 100;
    public static final double LABEL_RANGE = 8;     // напис над головою видно ближче 8 бл.

    // Що написати над головою: свіжа дія/подія (5 с), інакше тривалий стан, інакше що робить мозок (лише цікаве)
    public String stateLabel() {
        if (this.tickCount < statusUntil && !statusText.isEmpty()) return capital(statusText);
        if (heat.unconscious) return "Без тями";
        if (rageCenter != null && this.hasEffect(ModEffects.MUSHROOM_RAGE.get())) return "Грибна лють";
        if (feverLeft > 0) return "Жар від гриба";
        if (sleeping) return "Спить";
        if (bond.lost) return "Кличе матір";
        if (bond.searching) return "Шукає теля";
        if (psyche.grief > 0.3) return "Тужить";
        if (psyche.stereotypy >= CowPsyche.STEREO_FROM) return "Нудьгує";
        if (psyche.helpless > 0.5) return "Пригнічена";
        if (limping()) return "Кульгає";
        if (disease.sick()) return "Хворіє";
        if (infection.ill()) return "Млява";                // що саме — видно лише лупою
        if (chem.fearFelt() >= scaredAt()) return "Боїться";
        if (CowBrain.enabled) {
            CowBrain.Action a = brain.current();
            if (a != CowBrain.Action.WANDER && a != CowBrain.Action.EAT && a != CowBrain.Action.REST && isDoing(a)) return capital(a.title);
        }
        if (psyche.content > 0.6) return "Задоволена";
        return "";
    }

    private static String capital(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    public final CowVision vision = new CowVision(this);
    public final CowSmell smell = new CowSmell(this);
    public final CowHearing hearing = new CowHearing(this);
    public final CowTaste taste = new CowTaste(this);
    public final CowTouch touch = new CowTouch(this);
    public final CowPsyche psyche = new CowPsyche(this);                // психологічні стани (етап 9)
    public final CowEpisodes episodes = new CowEpisodes(this);          // спогади й корисні місця (етап 6)                   // дотик (план Fij, етап 5)                   // смак (план Fij, етап 4)             // слух (план Fij, етап 3)                   // нюх (план Fij, етап 2)                // зір (план Fij, етап 1)
    public BlockPos rageCenter = null;   // де з'їла вогняний гриб (лють б'є навколо цього місця)
    public int feverLeft = 0;           // секунд жару після люті
    public int fungusEaten = 0;         // скільки разів їла вогняний гриб (тяга; зберігається)
    public int starEaten = 0;           // скільки разів їла зірочник (світіння й приманювання; назавжди)

    /** Яскравість світіння від зірочника (0 — не світиться) */
    public int starGlowLevel() {
        int n = this.level().isClientSide ? this.entityData.get(DATA_GLOW) : starEaten;
        return n <= 0 ? 0 : Math.min(15, STAR_GLOW_FIRST + STAR_GLOW_STEP * (n - 1));
    }

    // Зірочник (Fij): світяться й блоки навколо — у повітрі там, де корова, стоїть невидимий ванільний блок світла,
    // він іде за коровою; старий прибирається (і коли корова зникла / чанк вивантажено, і після завантаження)
    private BlockPos lightPos = null;

    private void updateStarLight() {
        int level = starGlowLevel();
        if (level <= 0 || this.tickCount % STAR_LIGHT_EVERY != 0) return;
        BlockPos want = this.blockPosition();
        if (!this.level().getBlockState(want).isAir() && !isOurLight(want)) want = want.above();   // у траві/килимі — блоком вище
        if (want.equals(lightPos) && isOurLight(want)) return;
        clearStarLight();
        if (this.level().getBlockState(want).isAir()) {
            this.level().setBlock(want, net.minecraft.world.level.block.Blocks.LIGHT.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.LightBlock.LEVEL, level), 3);
            lightPos = want;
        }
    }

    private boolean isOurLight(BlockPos p) {
        return this.level().getBlockState(p).is(net.minecraft.world.level.block.Blocks.LIGHT);
    }

    private void clearStarLight() {
        if (lightPos != null && this.level().hasChunkAt(lightPos) && isOurLight(lightPos)) {
            this.level().setBlock(lightPos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
        }
        lightPos = null;
    }

    @Override
    public void remove(Entity.RemovalReason reason) {
        // вивантаження чанка світ не чіпає: світло збережеться разом з місцем і прибереться після завантаження
        if (!this.level().isClientSide && reason != Entity.RemovalReason.UNLOADED_TO_CHUNK
                && reason != Entity.RemovalReason.UNLOADED_WITH_PLAYER) clearStarLight();
        super.remove(reason);
    }

    // зірочник: злі моби поруч ідуть на корову
    private void lureMonsters() {
        if (starEaten <= 0) return;
        // скелети й крипери поруч — щосекунди (вони близько, чекати 5 с задовго); решта — раз на 5 с
        boolean full = this.tickCount % (STAR_LURE_EVERY * 20) == 0;
        double range = Math.min(STAR_LURE_RANGE_MAX, STAR_LURE_RANGE * (1 + starEaten));
        double chance = Math.min(1.0, STAR_LURE_CHANCE * (1 + starEaten));
        double close = STAR_CLOSE_FIRST + STAR_CLOSE_STEP * (starEaten - 1);   // скелети й крипери
        for (net.minecraft.world.entity.monster.Monster m : this.level().getEntitiesOfClass(
                net.minecraft.world.entity.monster.Monster.class, this.getBoundingBox().inflate(Math.max(range, close)),
                m -> m.isAlive() && m.getTarget() == null)) {
            double d2 = m.distanceToSqr(this);
            if (m instanceof AbstractSkeleton || m instanceof Creeper) {   // ці — лише зблизька, але завжди
                if (d2 <= close * close) m.setTarget(this);
            } else if (m instanceof net.minecraft.world.entity.monster.Spider sp && !ModForgeEvents.spiderInDark(sp)) {
                // павук на світлі (вдень) не агресивний — і зірочник його не приманює (Fij)
            } else if (full && d2 <= range * range && this.getRandom().nextDouble() < chance) {
                m.setTarget(this);
            }
        }
    }

    /** Для команд і тестів: скільки разів «з'їла» зірочник */
    public void setStarEaten(int n) {
        starEaten = Math.max(0, Math.min(STAR_MAX, n));
        this.entityData.set(DATA_GLOW, starEaten);
    }

    public boolean raging() {
        return rageCenter != null && this.hasEffect(ModEffects.MUSHROOM_RAGE.get());
    }

    /** Тяга до вогняного гриба: з якого голоду йде до нього (0 — тяги немає) */
    public int fungusCraveHunger() {
        if (fungusEaten <= 0) return 0;
        return Math.max(FUNGUS_CRAVE_HUNGER_MIN, FUNGUS_CRAVE_HUNGER - FUNGUS_CRAVE_HUNGER_STEP * (fungusEaten - 1));
    }
    public final CowHeat heat = new CowHeat(this);                    // перегрівання на сонці (ідея Fij)
    public final CowGate gate = new CowGate(this);
    public final CowInbreeding inbreeding = new CowInbreeding(this);
    public final CowAging aging = new CowAging(this);                 // вік і старість (~1000 діб)
    public final CowInfection infection = new CowInfection(this);     // ящур, вузликова (Fij, 22.11)
    public final CowDisease disease = new CowDisease(this);           // хвороба «кашель» (ідея 14, для проби)
    public com.gigongibus.hungrycows.ai.ConfrontGoal confront;         // протистояння з гравцем (бодає, бик попереджає)
    public boolean headDown = false;                                    // бик опустив голову (гра не скидає нахил)  // спорідненість батьків і вади (ідеї 14–15)                    // черга біля входу: по одній, ватажок перша
    public BlockPos foodTarget = null;                                // куди зараз іде їсти (щоб поступатися сильнішим)
    public boolean sleeping = false;                                  // зараз спить (SleepGoal)
    // ОБЛИЧЧЯ (Fij, 28.11: очі за поглядом, повіки, вуха на звук, ніс нюхає) — сервер рахує, гравцю передає `DATA_FACE/EAR/LOOK`
    public int sniffUntil = 0;                                        // нюхає до цього тіку (повітря, запах їжі, страшний запах)
    private int earCount = 0;                                         // лічильник почутих звуків (гравець бачить, що звук новий)
    // для гри гравця (лише вигляд, `client/CowFace`)
    public float lidNow = 0, lidTarget = 0, whiteNow = 0;
    public float pupilX = 0, pupilY = 0;
    public int blinkUntil = 0, blinkNext = 0, saccadeNext = 0, earSeen = -1, earUntil = 0, earSide = 0;
    public boolean earLoud = false;
    public float earL = 0, earR = 0, earSwing = 0, idleLookX = 0, idleLookY = 0;
    public BlockPos sleepClaim = null;                                // місце для сну, яке вона зайняла цієї ночі
    private int lastMealTick = -100000;                               // коли востаннє їла (для ремигання)
    private final EnumMap<Experience, Integer> lastExperience = new EnumMap<>(Experience.class); // не зберігається
    public int nurseUntil = 0;                      // до якого тіку мати стоїть і годує теля

    private Player defendTarget = null;             // кого б'є, захищаючи теля (не зберігається)
    private int defendUntil = 0;
    private float defendDamage = 0;
    private String lastLabel = null;                // останній напис над коровою (щоб помітити бирку з іменем)

    private boolean charging = false;               // ворожа корова зараз біжить на гравця
    private int chargeStartTick = 0;
    private int nextChargeTick = 0;
    private int lastAttackTick = -1000;
    private int lastPlayerHitTick = -1000;
    private UUID lastHitBy = null;                  // хто востаннє бив (друг, що вдарив, кілька секунд страшний)          // коли гравець востаннє бив цю корову

    private CompoundTag foodCounts = new CompoundTag(); // скільки разів за добу з'їдено кожне
    private long foodDay = -1;                          // номер ігрової доби для лічильників
    private int toxinLeft = 0;                          // скільки секунд ще діє власний урон
    private float toxinDamage = 0;                      // скільки HP за секунду
    private int dyingLeft = 0;                          // скільки секунд ще триває повільна смерть

    public static final double HOARSE_GRIEF = 0.3;       // туга, від якої мукає хрипко
    public static final float RUSTLE_VOLUME = 0.35F;     // шелест трави під ногами
    public static final int MOO_INTERVAL = 320;          // мукає сама по собі в середньому раз на ~18 с (у гри — ~8 с; записи Fij довші)

    /** Свій голос (записи Fij, 25.12) — разом зі звичайними муканнями гри; уві сні й без тями мовчить */
    @Override
    protected net.minecraft.sounds.SoundEvent getAmbientSound() { return sleeping || isUnconsciousVisual() ? null : voice(); }

    /** Голос: хвора або в тузі мукає хрипко — здалеку чутно, що з коровою щось не так */
    public net.minecraft.sounds.SoundEvent voice() {
        return (disease.sick() || infection.ill() || psyche.grief > HOARSE_GRIEF ? ModSounds.SICK_MOO : ModSounds.MOO).get();
    }

    /** Іде крізь траву чи папороть — шелестить (корову в високій траві чутно раніше, ніж видно) */
    @Override
    protected void playStepSound(BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        super.playStepSound(pos, state);
        var in = level().getBlockState(blockPosition());
        if (in.is(net.minecraft.world.level.block.Blocks.GRASS) || in.is(net.minecraft.world.level.block.Blocks.FERN) || in.is(net.minecraft.world.level.block.Blocks.TALL_GRASS) || in.is(net.minecraft.world.level.block.Blocks.LARGE_FERN))
            playSound(ModSounds.RUSTLE.get(), RUSTLE_VOLUME * (isBaby() ? 0.6F : 1), 0.9F + random.nextFloat() * 0.2F);
    }

    @Override
    public int getAmbientSoundInterval() { return MOO_INTERVAL; }

    public HungryCow(EntityType<? extends Cow> type, Level level) {
        super(type, level);
        // частини тіла для кліків і ударів (голова, зад) — номери одразу після корови, як у дракона: у гравця вони мають збігатись
        this.parts = new CowPart[] { new CowPart(this, "head", 0.5F, 0.55F), new CowPart(this, "rear", 0.4F, 0.7F) };
        this.setId(ENTITY_COUNTER.getAndAdd(parts.length + 1) + 1);
        // погляд: коли бик опустив голову перед нападом, гра не повертає голову рівно щотіку
        this.moveControl = new com.gigongibus.hungrycows.nav.CowMoveControl(this);   // бик повертається повільніше, біжить швидше
        this.lookControl = new net.minecraft.world.entity.ai.control.LookControl(this) {
            @Override
            protected boolean resetXRotOnTick() {
                return !headDown;
            }

            // голова вбік не швидше HEAD_TURN_* за тік, хоч би яку швидкість просила ціль (нахил угору-вниз гра щотіку
            // скидає й ставить заново, тож його не обмежуємо — плавність нахилу дає модель у грі гравця)
            @Override
            public void tick() {
                this.yMaxRotSpeed = Math.min(this.yMaxRotSpeed, headTurnSpeed());
                super.tick();
            }
        };
        repro.rollBirthLimit();
        onGenesChanged();
        this.setHealth(this.getMaxHealth());   // нова корова з повним здоров'ям (при завантаженні здоров'я потім читається з NBT)
    }

    // ===================== ГЕНИ =====================

    private double hungerCarry = 0;  // накопичений голод між секундами (не зберігається)
    private double fatigueCarry = 0;
    public boolean resting = false;  // зараз відпочиває (RestGoal, NurseGoal)
    private boolean running = false; // за останню секунду пробігла більше RUN_BLOCKS_PER_SECOND
    private double lastX = Double.NaN;
    private double lastZ = Double.NaN;

    // Чи бігла корова за останню секунду
    private void updateActivity() {
        if (!Double.isNaN(lastX)) {
            double dx = this.getX() - lastX;
            double dz = this.getZ() - lastZ;
            running = Math.sqrt(dx * dx + dz * dz) > RUN_BLOCKS_PER_SECOND;
        }
        lastX = this.getX();
        lastZ = this.getZ();
    }

    public boolean isRunning() {
        return running;
    }

    // Обмін речовин: як швидко корова голодніє (1 = звичайно)
    public double metabolism() {
        double m = 1.0;
        if (repro.isPregnant()) m += PREGNANT_HUNGER;
        if (milk.isLactating()) m += LACTATING_HUNGER;
        if (running) m *= RUN_HUNGER;
        else if (resting) m *= REST_HUNGER;
        return m;
    }

    // 6б: чи тікає корова. Вирішує відчуття страху (адреналін, кортизол, окситоцин); паніка — рефлекс.
    // ===================== МОЗОК + РЕФЛЕКСИ (крок 7) =====================
    // Коли мозок увімкнено, дію вибирає він; рефлекси спрацьовують завжди.

    public boolean shouldSeekFood() {
        if (hunger >= STARVE_AT) return true;   // рефлекс: голодування
        if (hunger >= NIGHT_EAT_AT) return true;   // помітно голодна — встає зі сну й іде їсти
        // удень корова пасеться: помітно голодна — іде їсти; уранці після сну — виходить пастися майже одразу
        if (isDayTime()) {
            if (hunger >= DAY_EAT_AT) return true;
            if (isMorning() && hunger >= MORNING_EAT_AT) return true;
        }
        return CowBrain.enabled ? brain.is(CowBrain.Action.EAT) && hunger >= CowBrain.EAT_MIN_HUNGER : wantsFood();
    }

    // ===================== СПРАГА =====================

    // Чи стоїть на сонці (день, над головою небо, без дощу)
    public boolean inSun() {
        BlockPos p = this.blockPosition();
        return this.level().isDay() && !this.level().isRainingAt(p) && this.level().canSeeSky(p.above());
    }

    private double thirstRate() {
        double r = 1.0;
        if (inSun()) r *= SUN_THIRST;
        if (this.level().getBiome(this.blockPosition()).value().getBaseTemperature() > HOT_BIOME) r *= HOT_THIRST;
        if (isRunning()) r *= RUN_THIRST;
        if (heat.stroke()) r *= CowHeat.STROKE_THIRST;   // тепловий удар — п'є вдвічі частіше
        if (milk.isLactating()) r += LACTATING_THIRST;
        if (this.isBaby()) r *= CALF_THIRST;
        return r;
    }

    public boolean wantsWater() {
        return chem.thirstFelt() >= THIRSTY_AT;
    }

    public boolean shouldSeekWater() {
        if (thirst >= DEHYDRATE_AT) return true;   // рефлекс: зневоднення
        if (thirst >= NIGHT_DRINK_AT) return true;  // помітна спрага — встає зі сну й іде пити
        return CowBrain.enabled ? brain.is(CowBrain.Action.DRINK) && thirst >= CowBrain.EAT_MIN_HUNGER : wantsWater();
    }

    public void drinkWater() {
        episodes.visit(CowEpisodes.Place.WATER, this.blockPosition());   // запам'ятати, де вода
        thirst = Math.max(0, thirst - DRINK_AMOUNT);
        infection.atSharedSpot(true);                       // ящур: спільна вода
        tell(family.name + " попила води (спрага " + thirst + ")");
    }

    // Ніч (лише у світах зі сходом і заходом сонця)
    // Ніч для сну — за часом доби, з сутінків (щоб устигнути дійти); дощ і гроза — не ніч
    // Неспокій біля хліва: росте вдень надворі поруч із будівлею, спадає деінде
    private void updateBarnUnrest() {
        boolean near = isDayTime() && !this.isBaby() && !CowHome.hasRoof(this.level(), this.blockPosition())
                && CowHome.roofDistance(this.level(), this.blockPosition(), NEAR_BARN) <= NEAR_BARN;
        if (near) {
            barnUnrest = Math.min(100, barnUnrest + UNREST_GAIN * (0.5 + character.fraction(Trait.ACTIVITY))
                    + UNREST_CURIOUS * character.fraction(Trait.CURIOSITY));
        } else {
            barnUnrest = Math.max(0, barnUnrest - UNREST_DECAY);
        }
    }

    private int pathStuckTicks = 0;

    // Корова має шлях, але стоїть (чи пливе на місці) на поточній точці у своїй же клітинці й не рухається — перейти до наступної
    private void unstickPath() {
        net.minecraft.world.level.pathfinder.Path p = this.getNavigation().getPath();
        boolean stuck = p != null && !p.isDone() && p.getNextNodeIndex() + 1 < p.getNodeCount() && (this.onGround() || this.isInWater())
                && p.getNextNodePos().equals(this.blockPosition())
                && this.getDeltaMovement().horizontalDistanceSqr() < 1.0E-6;
        if (!stuck) {
            pathStuckTicks = 0;
            return;
        }
        if (++pathStuckTicks >= PATH_STUCK_TICKS) {
            p.advance();
            pathStuckTicks = 0;
        }
    }

    public boolean isDayTime() {
        if (!this.level().dimensionType().hasSkyLight() || this.level().dimensionType().hasFixedTime()) return false;
        return !isNightTime();
    }

    public boolean isMorning() {
        long t = cowTime();
        return t >= MORNING_FROM || t < MORNING_UNTIL;
    }

    public boolean isNightTime() {
        if (!this.level().dimensionType().hasSkyLight() || this.level().dimensionType().hasFixedTime()) return false;
        long t = cowTime();
        return t >= SLEEP_FROM_TIME && t < SLEEP_UNTIL_TIME;
    }

    // ===================== ЖАРКІ БІОМИ (Fij): удень спати, вночі пастися =====================

    @SuppressWarnings("unchecked")
    private static final net.minecraft.resources.ResourceKey<net.minecraft.world.level.biome.Biome>[] HOT_BIOMES = new net.minecraft.resources.ResourceKey[]{
            net.minecraft.world.level.biome.Biomes.DESERT, net.minecraft.world.level.biome.Biomes.SAVANNA,
            net.minecraft.world.level.biome.Biomes.SAVANNA_PLATEAU, net.minecraft.world.level.biome.Biomes.WINDSWEPT_SAVANNA,
            net.minecraft.world.level.biome.Biomes.JUNGLE, net.minecraft.world.level.biome.Biomes.SPARSE_JUNGLE,
            net.minecraft.world.level.biome.Biomes.BAMBOO_JUNGLE, net.minecraft.world.level.biome.Biomes.BADLANDS,
            net.minecraft.world.level.biome.Biomes.WOODED_BADLANDS, net.minecraft.world.level.biome.Biomes.ERODED_BADLANDS,
            net.minecraft.world.level.biome.Biomes.STONY_PEAKS};
    public static final long HOT_SHIFT = 12000;          // у жаркому біомі «день» і «ніч» корови навпаки (спить удень)
    private boolean hotBiome = false;                    // оновлюється раз на секунду

    public boolean inHotBiome() {
        return hotBiome;
    }

    private void updateHotBiome() {
        var biome = this.level().getBiome(this.blockPosition());
        boolean hot = false;
        for (var key : HOT_BIOMES) if (biome.is(key)) { hot = true; break; }
        if (hot != hotBiome) tell(family.name + (hot ? ": жаркий біом — удень спатиме, вночі пастиметься" : ": звичайний біом — удень пастиметься"));
        hotBiome = hot;
    }

    // Час доби для розкладу корови: у жаркому біомі зсунутий на пів доби (удень — «ніч», спить; уночі — «день», пасеться)
    public long cowTime() {
        long t = this.level().getDayTime() % 24000L;
        return hotBiome ? (t + HOT_SHIFT) % 24000L : t;
    }

    // ===================== ДОЩ (Fij): одні корови люблять, інші ховаються =====================
    public static final int RAIN_HATE_BELOW = 40;        // ген «любов до дощу» нижче 40 — не любить: ховається (дім або дерево)
    public static final int RAIN_LOVE_FROM = 60;         // 60+ — любить: виходить і в дощ

    public int rainLiking() {
        return genes.value(CowGenes.Gene.RAIN_LIKING);
    }

    public boolean hatesRain() {
        return rainLiking() < RAIN_HATE_BELOW;
    }

    public String rainAttitude() {
        int v = rainLiking();
        return v < RAIN_HATE_BELOW ? "не любить дощ (ховається)" : v >= RAIN_LOVE_FROM ? "любить дощ (гуляє й під дощем)" : "до дощу байдужа";
    }

    // Дощ просто на неї: дощить, у біомі йде дощ (не сніг, не пустеля) і над нею до 16 блоків нічого немає (ні даху,
    // ні листя). За блоками, а не за світлом неба: воно буває ще не пораховане (тести)
    public boolean rainedOn() {
        return rainReaches(this.level(), this.blockPosition());
    }

    public static boolean rainReaches(net.minecraft.world.level.Level level, BlockPos pos) {
        if (!level.isRaining()) return false;
        for (int i = 2; i <= CowHome.ROOF_HEIGHT; i++) {
            BlockPos p = pos.above(i);
            net.minecraft.world.level.block.state.BlockState st = level.getBlockState(p);
            if (st.is(net.minecraft.tags.BlockTags.LEAVES) || !st.getCollisionShape(level, p).isEmpty()) return false;
        }
        return level.getBiome(pos).value().getPrecipitationAt(pos) == net.minecraft.world.level.biome.Biome.Precipitation.RAIN;
    }

    public boolean shouldRest() {
        if (fatigue >= EXHAUSTED_AT) return true;   // рефлекс: виснаження
        return CowBrain.enabled ? brain.is(CowBrain.Action.REST) : wantsRest();
    }

    public boolean shouldFlee() {
        if (fear >= PANIC_AT) return true;   // рефлекс: паніка
        return CowBrain.enabled ? brain.is(CowBrain.Action.WARY) && chem.fearFelt() >= scaredAt() / 2 : wantsToFlee();
    }

    public boolean keepFleeing() {
        if (fear >= PANIC_AT) return true;
        return CowBrain.enabled ? brain.is(CowBrain.Action.WARY) && chem.fearFelt() >= scaredAt() / 2 : stillAfraid();
    }

    // Чи справді зараз виконується ціль цієї дії мозку (щоб мозок помітив, що дія «не виходить»)
    public boolean isDoing(CowBrain.Action a) {
        return this.goalSelector.getRunningGoals().anyMatch(w -> {
            Object g = w.getGoal();
            return switch (a) {
                case EAT -> g instanceof SeekGrassGoal || g instanceof DrinkMilkGoal || g instanceof BrainTemptGoal;
                case DRINK -> g instanceof DrinkWaterGoal || g instanceof DrinkMilkGoal;
                case REST -> g instanceof RestGoal || g instanceof SeekShadeGoal || g instanceof SleepGoal;
                case HERD -> g instanceof HerdUpGoal || g instanceof HerdCohesionGoal;
                case FRIEND -> g instanceof ApproachPlayerGoal || g instanceof BrainTemptGoal;
                case WANDER -> true;
                case WARY -> g instanceof FearGoal;
                case MATE -> g instanceof MateGoal || g instanceof BullCourtGoal;
                case FAMILY -> g instanceof MotherCalfGoal || g instanceof FollowMotherGoal;
                case RUMINATE -> g instanceof RuminateGoal || g instanceof SeekShadeGoal;
                case CURIOUS -> g instanceof InvestigateGoal || g instanceof BrainTemptGoal;
                case EXPLORE -> g instanceof InvestigateGoal;
                case GROOM -> g instanceof com.gigongibus.hungrycows.ai.GroomGoal;
                case LICK_SALT -> g instanceof com.gigongibus.hungrycows.ai.LickSaltGoal;
                case SEEK_PETTING -> g instanceof ApproachPlayerGoal;
                case SNIFF, LISTEN, MOO, CALL_CALF, SCRATCH, GO_HOME -> g instanceof com.gigongibus.hungrycows.ai.BrainActionGoal;
            };
        });
    }

    // ===================== 3. СТРАХ ПЕРЕДАЄТЬСЯ СТАДУ =====================

    private int lastAlarmTick = -1000;

    // Корова почала тікати: корови поруч теж лякаються (лише на один «крок», без ланцюжка)
    public void spreadAlarm(LivingEntity threat) {
        double r = ALARM_RADIUS;
        for (HungryCow other : this.level().getEntitiesOfClass(HungryCow.class, this.getBoundingBox().inflate(r),
                c -> c != this && c.isAlive() && c.distanceToSqr(this) <= r * r)) {
            other.receiveAlarm(threat, ALARM_FEAR);
        }
    }

    private LivingEntity alarmThreat = null;   // від кого тікають інші (не зберігається)
    private int alarmUntil = 0;

    public void receiveAlarm(LivingEntity threat, int amount) {
        if (this.tickCount - lastAlarmTick < ALARM_COOLDOWN_TICKS) return;
        lastAlarmTick = this.tickCount;
        double k = 0.5 + character.fraction(Trait.STRESS_SENSITIVITY);
        // тривога щодо друга: лише трохи лякається і не тікає від нього
        if (threat instanceof Player p && trustOf(p) >= CowTrust.FRIEND_FROM) {
            fear = (int) Math.min(100, fear + amount * k * FRIEND_ALARM_FACTOR);
            chem.onAlarm();
            return;
        }
        fear = (int) Math.min(100, fear + amount * k);
        if (threat != null) {
            alarmThreat = threat;
            alarmUntil = this.tickCount + ALARM_MEMORY_TICKS;
        }
        chem.onAlarm();
        // вчиться від стада: від цього гравця інша корова втекла — до нього звикає менше
        if (threat instanceof Player p) memory.familiarityHit(p, CowMemory.HABIT_LOSS_ALARM);
    }

    public void onAte() {
        lastMealTick = this.tickCount;
    }

    public boolean recentlyAte(int ticks) {
        return this.tickCount - lastMealTick < ticks;
    }

    public boolean wantsToFlee() {
        return fear >= PANIC_AT || chem.fearFelt() >= scaredAt();
    }

    // Чи вже заспокоїлась настільки, щоб перестати тікати (на половині порогу)
    public boolean stillAfraid() {
        return fear >= PANIC_AT || chem.fearFelt() >= scaredAt() / 2;
    }

    // 6б: чи хоче корова відпочити. Вирішує відчуття втоми; повне виснаження — рефлекс.
    public boolean wantsRest() {
        return fatigue >= EXHAUSTED_AT || chem.fatigueFelt() >= TIRED_AT;
    }
    private int starveTimer = 0;
    private double growthCarry = 0;  // накопичене прискорення/сповільнення росту теляти

    // Розмір тіла: синхронізується з грою гравця, щоб корову було видно більшою чи меншою
    private static final EntityDataAccessor<Float> DATA_SIZE =
            SynchedEntityData.defineId(HungryCow.class, EntityDataSerializers.FLOAT);

    // Свій пошук шляху: тримається далі від стін (інакше б'ється об краї входу й кути будівель)
    @Override
    protected net.minecraft.world.entity.ai.navigation.PathNavigation createNavigation(Level level) {
        return new com.gigongibus.hungrycows.nav.CowNavigation(this, level);
    }

    // Масть і візерунок (за генами): синхронізується, щоб гра гравця вибрала текстуру
    private static final EntityDataAccessor<Integer> DATA_COAT =
            SynchedEntityData.defineId(HungryCow.class, EntityDataSerializers.INT);

    public int coatIndex() {
        return this.entityData.get(DATA_COAT);
    }


    // ВАРІАНТИ ШКУРИ (Fij, 29.11: 8 своїх текстур породи; «при спавні яйцем — більш рандомно, яскраво виражено»).
    // Кожна корова — суміш 8 текстур Fij (`client/CowCoatMix`): частки від генів масті й візерунка (теля — між батьками), а
    // «яскравість» coatBoost підсилює різницю від основної текстури. Гравцю: ген масті | ген візерунка << 7 | яскравість×10 << 14.
    public static final float COAT_BOOST_MIN = 1.5F, COAT_BOOST_MAX = 3.0F;   // корова з яйця / дика: різниця ×1,5…×3 (яскраво)
    public float coatBoost = -1;   // −1 — ще не вибрано (нова корова), вибирається при першому оновленні
    private static final EntityDataAccessor<Integer> DATA_COAT_MIX =
            SynchedEntityData.defineId(HungryCow.class, EntityDataSerializers.INT);

    public int coatMix() {
        return this.entityData.get(DATA_COAT_MIX);
    }

    void updateCoatMix() {
        if (coatBoost < 0) coatBoost = COAT_BOOST_MIN + this.getRandom().nextFloat() * (COAT_BOOST_MAX - COAT_BOOST_MIN);
        int v = genes.value(CowGenes.Gene.COAT_COLOR) | genes.value(CowGenes.Gene.COAT_PATTERN) << 7
                | Math.min(31, Math.round(coatBoost * 10)) << 14;
        if (this.entityData.get(DATA_COAT_MIX) != v) this.entityData.set(DATA_COAT_MIX, v);
    }

    // ===================== МОДЕЛЬ БИКА (GeckoLib, Fij) =====================
    // Що зараз робить бик — для анімації (сервер ставить, гра гравця програє)
    public enum Anim { NONE, CHEW, DRINK, PREPARE, ATTACK, GRAZE }
    public static final int ANIM_HOLD_TICKS = 5;          // дію треба підтверджувати щотіку; 5 тіків без неї — анімація скінчилась
    private static final EntityDataAccessor<Integer> DATA_ANIM =
            SynchedEntityData.defineId(HungryCow.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_BULL =
            SynchedEntityData.defineId(HungryCow.class, EntityDataSerializers.BOOLEAN);
    private int animUntil = 0;
    public int idleAnimNext = 0, idleAnimUntil = 0;   // лише в грі гравця: коли грати «спокій 1»
    public boolean animMoving = false, animRunning = false;   // лише в грі гравця: іде / біжить (з запасом)
    public float animSpeed = 1.0F;
    public int hangTicks;   // скільки тіків центр ваги над порожнечею (`CowEdge`)
    // ================= ЧАСТИНИ ТІЛА (Fij, 28.11, крок 1 «своєї рамки») =================
    // де голова й зад (бл. від середини, до гена розміру; теля — половина): центр уперед/назад, висота низу, ширина, висота
    // Fij (28.11): модель корови Fij (×0,85): морда до 1,5 бл. попереду, голова на висоті 1,1–1,7, зад до 0,9 позаду
    public static final float[] COW_HEAD = { 1.0F, 1.0F, 0.7F, 0.75F }, COW_REAR = { -0.6F, 0.8F, 0.9F, 0.85F };
    public static final float[] BULL_HEAD = { 1.35F, 1.3F, 0.8F, 0.7F }, BULL_REAR = { -0.85F, 0.9F, 0.6F, 1.0F };
    public CowPart[] parts;
    public float bodyYaw;                 // поворот тіла минулого тіку (`CowBody`: поворот у стіну — скасувати)
    public int bodyBlocked, ghostUntil;   // скільки тіків не може ні розвернутися, ні вийти; до якого тіку тіло «м'яке»
    public int frontBlockedTick = -100;   // коли морду/зад востаннє відсунуло від блока

    @Override
    public boolean isMultipartEntity() {
        return true;
    }

    @Override
    public net.minecraftforge.entity.PartEntity<?>[] getParts() {
        return parts;
    }

    @Override
    public void setId(int id) {
        super.setId(id);
        if (parts != null) for (int i = 0; i < parts.length; i++) parts[i].setId(id + i + 1);
    }

    /** Поставити голову й зад за поворотом тіла (щотіку, і на сервері, і в гравця) */
    void placeParts() {
        if (parts == null) return;
        boolean bull = bullModel();
        double k = sizeScale() * ageScale();
        double yaw = Math.toRadians(yBodyRot), fx = -Math.sin(yaw), fz = Math.cos(yaw);
        float[][] at = bull ? new float[][] { BULL_HEAD, BULL_REAR } : new float[][] { COW_HEAD, COW_REAR };
        for (int i = 0; i < parts.length; i++) {
            float[] a = at[i];
            CowPart part = parts[i];
            part.resize((float) (a[2] * k), (float) (a[3] * k));
            double x = getX() + fx * a[0] * k, y = getY() + a[1] * k, z = getZ() + fz * a[0] * k;
            part.xo = part.getX(); part.yo = part.getY(); part.zo = part.getZ();
            part.xOld = part.getX(); part.yOld = part.getY(); part.zOld = part.getZ();
            part.setPos(x, y, z);
        }
    }

    public final com.gigongibus.hungrycows.client.CowIK.State ik = new com.gigongibus.hungrycows.client.CowIK.State();   // лише в грі гравця: ноги до землі
    public boolean calfWasLying = false;                 // лише в грі гравця: теля лежало (встає одразу, без переходу — Fij 09.12)
    public int calfSnapUntil = 0;                         // лише в грі гравця: до якого тіку теля «встає одразу»
    public boolean wasLying = false;                     // лише в грі гравця: бик лежав (щоб програти «встає»)
    public int wakeAnimUntil = 0;                        // лише в грі гравця: до якого тіку бик встає

    /** Лежить чи встає (анімацією) — ноги й погляд веде анімація, не IK (лише в грі гравця) */
    public boolean lyingVisual() {
        return sleepingVisual() || hidingVisual() || this.tickCount < wakeAnimUntil || (newbornVisual() != NB_NONE && newbornVisual() != NB_WOBBLE);
    }

    /** Теля лежить у схованці (лежить, як уві сні, але очі відкриті) */
    public boolean hidingVisual() {
        return face(FACE_HIDE);
    }
    public float headYawNow = 0, headPitchNow = 0; public long headSmoothNanos = 0;       // лише в грі гравця: плавний поворот голови                       // лише в грі гравця: плавна швидкість програвання
    private final software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache geoCache =
            software.bernie.geckolib.util.GeckoLibUtil.createInstanceCache(this);

    // ГОЛОВА ДО ЇЖІ (Fij, 28.11, IK): з'їла траву — ще 1,5 с дивиться на те місце (нахил голови синхронізується гравцям)
    public static final int GRAZE_TICKS = 30;
    public static final float GRAZE_MAX_PITCH = 60F;   // голова донизу до 60° (звичайно гра пускає до 40°)
    private int grazeUntil;
    private net.minecraft.world.phys.Vec3 grazeAt;

    public void graze(net.minecraft.core.BlockPos food) {
        if (food == null) return;
        grazeAt = net.minecraft.world.phys.Vec3.atBottomCenterOf(food).add(0, 0.9, 0);
        grazeUntil = this.tickCount + GRAZE_TICKS;
        // де верх їжі: рослина (без форми зіткнення) — низ її блока, трав'яний блок / сіно — верх блока
        boolean plant = this.level().getBlockState(food).getCollisionShape(this.level(), food).isEmpty();
        reachDown(net.minecraft.world.phys.Vec3.atBottomCenterOf(food).add(0, plant ? 0 : 1, 0), GRAZE_TICKS);
    }

    // НА КОЛІНА (Fij, 28.11: «нагиналась передніми копитами, як справжня корова, якщо вода доволі низько, і так само з травою»;
    // «за простою травою — трохи нагнутись»): їжа чи вода нижче ніг або далеко (під парканом) — стає на передні коліна (зап'ястя),
    // інакше лише трохи нахиляє перед. Вигляд — `client/CowIK` і `BullModel` (біти FACE_KNEEL / FACE_BOW).
    public static final double KNEEL_BELOW = 0.6;    // верх їжі/води нижче ніг на 0,6+ бл. (ямка, вода на блок нижче берега) — на коліна
    // або між мордою й їжею/водою перешкода на рівні голови (паркан, огорожа) — тягнеться під неї, на коліна
    private int kneelUntil, bowUntil;

    /** Тягнеться мордою до точки (верх їжі чи води) — на коліна чи лише нахилитись (на hold тіків) */
    public void reachDown(net.minecraft.world.phys.Vec3 top, int hold) {
        if (getY() - top.y >= KNEEL_BELOW || blockedAbove(top)) kneelUntil = this.tickCount + hold;
        else bowUntil = this.tickCount + hold;
    }

    /** Між коровою й їжею на висоті 0,5–1,2 бл. над їжею щось тверде (паркан) — дістане лише знизу */
    private boolean blockedAbove(net.minecraft.world.phys.Vec3 top) {
        net.minecraft.world.phys.Vec3 me = position();
        for (double t = 0.3; t <= 0.85; t += 0.15) {
            double x = me.x + (top.x - me.x) * t, z = me.z + (top.z - me.z) * t;
            for (double h = 0.5; h <= 1.2; h += 0.35) {
                net.minecraft.core.BlockPos bp = net.minecraft.core.BlockPos.containing(x, top.y + h, z);
                if (bp.getX() == net.minecraft.util.Mth.floor(top.x) && bp.getZ() == net.minecraft.util.Mth.floor(top.z)) continue;
                if (!this.level().getBlockState(bp).getCollisionShape(this.level(), bp).isEmpty()) return true;
            }
        }
        return false;
    }

    /** Голову до точки (вилизує теля): плавно, без «сходинок» від клітинок блоків */
    public void graze(net.minecraft.world.phys.Vec3 at) {
        grazeAt = at;
        grazeUntil = this.tickCount + GRAZE_TICKS;
        reachDown(at.subtract(0, 0.3, 0), GRAZE_TICKS);
    }

    public boolean kneelingVisual() { return face(FACE_KNEEL); }
    public boolean bowingVisual() { return face(FACE_BOW); }

    public boolean grazing() {
        return grazeAt != null && this.tickCount < grazeUntil;
    }

    /** Найбільша швидкість повороту голови вбік, градусів за тік: спокійна повільно, налякана чи в бійці швидше */
    public float headTurnSpeed() {
        Anim a = animNow();
        boolean alert = headDown || a == Anim.PREPARE || a == Anim.ATTACK || stillAfraid();
        return alert ? HEAD_TURN_ALERT : HEAD_TURN_CALM;
    }

    @Override
    public int getMaxHeadXRot() {
        return grazing() || animNow() == Anim.GRAZE ? (int) GRAZE_MAX_PITCH : super.getMaxHeadXRot();
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        if (grazing()) {                                    // після цілей, перед поворотом голови
            this.getLookControl().setLookAt(grazeAt.x, grazeAt.y, grazeAt.z, 30F, GRAZE_MAX_PITCH);
            anim(Anim.GRAZE);
        }
    }

    /** Ціль каже: «зараз я жую / п'ю / готуюсь / атакую» (щотіку, поки триває) */
    public void anim(Anim a) {
        if (this.level().isClientSide) return;
        animUntil = this.tickCount + ANIM_HOLD_TICKS;
        if (this.entityData.get(DATA_ANIM) != a.ordinal()) this.entityData.set(DATA_ANIM, a.ordinal());
    }

    public Anim animNow() {
        int i = this.entityData.get(DATA_ANIM);
        return i >= 0 && i < Anim.values().length ? Anim.values()[i] : Anim.NONE;
    }

    /** Дорослий бик — малюється моделлю бика (на клієнті стать не відома, тому синхронізується) */
    public boolean bullModel() {
        return this.entityData.get(DATA_BULL);
    }

    private void updateAnimState() {
        if (animNow() != Anim.NONE && this.tickCount > animUntil) this.entityData.set(DATA_ANIM, Anim.NONE.ordinal());
        refreshBullModel();
    }

    // Бик чи ні — одразу (Fij: щойно викликаний бик спершу був звичайною коровою, бо перевірялось раз на секунду)
    public void refreshBullModel() {
        if (this.level() == null || this.level().isClientSide || repro == null) return;
        if (this.entityData.get(DATA_BULL) != isBull()) {
            this.entityData.set(DATA_BULL, isBull());
            this.refreshDimensions();   // бик більший — розмір для руху теж (Fij)
        }
    }

    @Override
    public void registerControllers(software.bernie.geckolib.core.animation.AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new software.bernie.geckolib.core.animation.AnimationController<>(this, "main", BullAnimations.TRANSITION_TICKS, BullAnimations::predicate));
    }

    /** Скільки тіків кістки повертаються до спокійної пози, коли анімація скінчилась (GeckoLib: 5).
     *  Теля щойно встало: поза лежання збережена GeckoLib за назвами кісток, а лежить теля в ІНШІЙ моделі (`calf_fall`,
     *  інші шарніри) — 5 тіків звичайна модель «поверталась» з чужої пози й крутилась (відео Fij, 09.12). Тепер — одразу. */
    @Override
    public double getBoneResetTime() {
        return isBaby() && tickCount < calfSnapUntil ? 0.001 : 5.0;
    }

    @Override
    public software.bernie.geckolib.core.animatable.instance.AnimatableInstanceCache getAnimatableInstanceCache() {
        return geoCache;
    }

    // ОБЛИЧЧЯ: стан (біти), звук (лічильник, гучний, кут відносно морди) і куди дивиться
    private static final EntityDataAccessor<Integer> DATA_FACE =
            SynchedEntityData.defineId(HungryCow.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_EAR =
            SynchedEntityData.defineId(HungryCow.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<org.joml.Vector3f> DATA_LOOK =
            SynchedEntityData.defineId(HungryCow.class, EntityDataSerializers.VECTOR3);
    public static final int FACE_SLEEP = 1, FACE_SNIFF = 2, FACE_TIRED = 4, FACE_SICK = 8, FACE_SCARED = 16, FACE_ANGRY = 32, FACE_BLIND = 64, FACE_KNEEL = 128, FACE_BOW = 256;
    public static final int FACE_ENJOY = 2048;    // гладять у найприємніше місце — мружиться (колесо дій, Fij 09.12)
    public int enjoyUntil = 0;
    public boolean calfNear = false;
    public int calfEpochSeen = -1;
    public int noCalfUntil = 0;                    // CowCalfhood.ownCalf: своїх телят поруч немає — до цього тіку не шукати
    public static final int FACE_SUCKLE = 1024;   // теля смокче (хвостик метляє — Fij прийняв ідею)
    public int suckleUntil = 0;
    public boolean tailWagging = false;   // гравцю: хвостик щойно метляв (повернути на місце)
    public static final int FACE_HIDE = 512;   // теля лежить у схованці (очі відкриті; Fij 01.12)
    // ================= ТАБЛИЦЯ ЧИСЕЛ (обличчя, сервер) =================
    public static final int SNIFF_TICKS = 40;          // почула запах — нюхає 2 с
    public static final int TIRED_FROM = 70;           // сонна (шкала сну) чи втома від 70 — очі напівзакриті
    public static final float SCARED_SHARE = 0.5F;     // страх від половини порогу втечі — очі широкі (видно білки), вуха назад

    public boolean face(int bit) { return (this.entityData.get(DATA_FACE) & bit) != 0; }

    // СОН БЕЗ СМИКАННЯ (Fij, 29.11: «то встає, то лягає, різко вигинається назад; корови не повинні рухати тіло, коли сплять»)
    public static final int SLEEP_VISUAL_HOLD = 10;   // гравцю: сон «тримається» ще 0,5 с після того, як біт згас (одна-дві хибні мить не
                                                      // перезапускають анімацію «лягає» з початку)
    private int lastSleepFace = -1000;
    private float sleepYaw = Float.NaN;               // куди повернута, коли заснула (тулуб і голова не крутяться)

    public boolean sleepingVisual() {
        if (face(FACE_SLEEP)) { lastSleepFace = this.tickCount; return true; }
        return this.level().isClientSide && this.tickCount - lastSleepFace < SLEEP_VISUAL_HOLD;
    }

    /** Спить: не повертається, не переступає, голова лежить рівно, не ковзає (сервер, щотіку) */
    private void holdStillAsleep() {
        if (!sleeping) { sleepYaw = Float.NaN; return; }
        if (Float.isNaN(sleepYaw)) sleepYaw = this.yBodyRot;
        this.getNavigation().stop();
        this.setYRot(sleepYaw); this.yBodyRot = sleepYaw; this.yBodyRotO = sleepYaw;
        this.setYHeadRot(sleepYaw); this.yHeadRotO = sleepYaw; this.setXRot(0);
        bodyYaw = sleepYaw;
        if (!Float.isNaN(rearYaw)) { rearYaw = Float.NaN; setBend(0); }
        net.minecraft.world.phys.Vec3 v = this.getDeltaMovement();
        this.setDeltaMovement(0, v.y, 0);
    }

    // спляча корова — не штовхається (сусідки не зсувають її з місця)
    @Override
    public boolean isPushable() {
        return !sleeping && ragdollPhase == 0 && super.isPushable();
    }

    // ===================== ПАДАЄ ТІЛОМ (ragdoll, Fij 29.11) =====================
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final float RAGDOLL_HIT_DAMAGE = 2F;      // вибух / дерево з уроном від 1 серця — збиває з ніг
    public static final double BULL_ON_BULL_FALL = 0.15;     // удар бика збиває корову завжди, іншого бика — 15%
    public static final float RAGDOLL_FALL_FROM = 3F;        // упала з 3+ блоків — приземляється тілом (якщо RAGDOLL_ON_FALL)
    public static final boolean RAGDOLL_ON_FALL = false;     // Fij 08.12: після падіння з висоти тілом НЕ падає
    public static final boolean RAGDOLL_ON_DEATH = false;    // Fij 08.12: загинула — звичайна смерть гри (на бік), не тілом
    public static final double ICE_SLIP_RUN = 0.01, ICE_SLIP_WALK = 0.002;   // шанс посковзнутись на льоду за тік: біжить / іде
    public static final double ICE_RUN_SPEED = 0.2, ICE_WALK_SPEED = 0.06;   // бл./тік
    public static final int LIE_MIN = 20, LIE_MAX = 80;      // жива полежить 1–4 с (сильніший удар — довше) …
    public static final int GETUP_TICKS = 60;                // … і встає 3 с (Fij: «надто швидко встає»): на живіт, передні ноги, задні
    public static final double KNOCK_TURN_DEG = 25;          // напрям удару щоразу трохи інший (±25°)
    public static final double KNOCK_TOP_MIN = 0.6, KNOCK_TOP_MAX = 1.3;   // і сила у верх тулуба ×0,6…1,3
    public static final double KNEEL_FALL_CHANCE = 0.25, SIT_FALL_CHANCE = 0.2;   // падає спершу на коліна / сідає задом
    public static final double BUCKLE_SPEED = 0.12;          // як швидко підкошуються ноги, бл./тік
    public static final int STAGGER_MIN = 6, STAGGER_MAX = 16;   // 0,3–0,8 с ноги ще тримають — хитається, потім падає
    public static final int DEATH_HOLD_TICKS = 40;           // мертва лежить ще 2 с, перш ніж зникне (разом 3 с)
    public static final double TOP_PUSH = 0.9;               // верх тулуба від удару — ще +90% (перекидається на бік)
    public static final double KNOCK_MAX = 0.3, KNOCK_MAX_UP = 0.15;   // поштовх, що збиває, не більше 0,3 бл./тік убік і 0,15 угору
    public static final double KNOCK_BODY = 0.5;             // решта тіла — половина поштовху …
    public static final double KNOCK_HOOF_KEEP = 0.7;        // … а копитам із неї лишається 30% (тримаються землі)

    public com.gigongibus.hungrycows.ragdoll.CowRagdoll ragdoll;   // лише сервер
    public int ragdollPhase = 0;            // 0 — стоїть, 1 — лежить тілом, 2 — встає (сервер; гравцю — DATA_RAGDOLL)
    private int ragdollGetup = 0, ragdollLieUntil = 0, ragdollLie = 40, deathHold = 0;
    private boolean ragdollQueued = false;
    public boolean ragdollPoseTest = false;   // налагодження (`/hungrycows ragdoll pose`): застигла поза, не встає
    private float[] ragdollFrozen;
    private boolean frozenTuck;   // уставати почала з підгнутими ногами
    private boolean keepTuck;     // новонароджене впало посеред вставання — ноги так і лишаються підібганими
    private static final EntityDataAccessor<CompoundTag> DATA_RAGDOLL =
            SynchedEntityData.defineId(HungryCow.class, EntityDataSerializers.COMPOUND_TAG);
    // гравцю: попередня й теперішня поза (між тіками — плавно)
    public float[] rdPrev, rdCur;
    public int rdPhase;
    public float rdProgPrev, rdProg;
    public float rdTuckPrev, rdTuck, rdTuckTarget;   // лежачи підгинає ноги (0…1, плавно)
    public static final float TUCK_SPEED = 0.08F;
    public static final int TUCK_CALM_TICKS = 10;    // тіло ледь ворушиться 0,5 с — можна підгинати    // за тік: підігнути ноги ~0,6 с (ПРОПОЗИЦІЯ)
    private boolean rdFresh;

    // ===================== РАНИ ВІД ВИБУХУ (Fij, 29.11; `wounds/Wounds`) =====================
    private static final EntityDataAccessor<Integer> DATA_MISSING =
            SynchedEntityData.defineId(HungryCow.class, EntityDataSerializers.INT);
    public int bleedTicks = 0;   // скільки ще кровить

    // ===================== МОЛОЗИВО (ген «імунітет телятам з молоком», Fij 29.11) =====================
    public static final double COLOSTRUM_FIRST_DAYS = 2;      // теля, що пило молоко в перші 2 доби життя, отримує захист
    public static final double COLOSTRUM_DAYS = 30;           // захист тримається 30 діб життя теляти
    public static final double COLOSTRUM_PROTECT = 0.5;       // шанс заразитись ×0,5 × (обернений ген годувальниці: ×0,35…×0,65)
    public double colostrum = 1.0;                            // 1 — без захисту; менше — заражається рідше

    /** Теля напилось молока: у перші доби — захист від хвороб (сила — за геном тієї, що годувала) */
    public void drankColostrum(HungryCow nurse) {
        if (aging.ageDays() > COLOSTRUM_FIRST_DAYS) return;
        colostrum = Math.min(colostrum, COLOSTRUM_PROTECT * nurse.genes.inverse(CowGenes.Gene.COLOSTRUM_IMMUNITY));
    }

    /** Множник шансу заразитися: загальний імунітет × молозиво (поки діє) */
    public double infectionFactor() {
        double c = aging.ageDays() <= COLOSTRUM_DAYS ? colostrum : 1.0;
        return genes.inverse(CowGenes.Gene.IMMUNITY) * c;
    }
    private static final EntityDataAccessor<Boolean> DATA_BLEEDING =
            SynchedEntityData.defineId(HungryCow.class, EntityDataSerializers.BOOLEAN);   // гравцю: з ран капає

    public boolean bleeding() {
        return this.entityData.get(DATA_BLEEDING);
    }

    public void setBleeding(boolean b) {
        if (bleeding() != b) this.entityData.set(DATA_BLEEDING, b);
    }
    private static final UUID LEG_SPEED_ID = UUID.fromString("7a8b9c0d-1e2f-4a3b-8c4d-5e6f7a8b9c0d");

    /** Яких частин немає (біти `Wounds.LEG0…EAR_R`) — гравцю теж (модель ховає) */
    public int missing() {
        return this.entityData.get(DATA_MISSING);
    }

    public void setMissing(int m) {
        this.entityData.set(DATA_MISSING, m);
    }

    /** Без ноги — повільніша (`Wounds.LEG_SLOW` за ногу, не більше 80%) */
    public void updateLegSpeed() {
        var inst = this.getAttribute(Attributes.MOVEMENT_SPEED);
        if (inst == null) return;
        inst.removeModifier(LEG_SPEED_ID);
        int legs = com.gigongibus.hungrycows.wounds.Wounds.legsMissing(missing());
        if (legs > 0) inst.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(LEG_SPEED_ID, "Missing leg",
                -Math.min(0.8, com.gigongibus.hungrycows.wounds.Wounds.LEG_SLOW * legs), net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.MULTIPLY_TOTAL));
    }

    public boolean ragdollVisual() {
        return rdPhase != 0;
    }

    /** Масштаб моделі (для відірваних частин) */
    public double modelScalePublic() {
        return modelScale();
    }

    private double modelScale() {
        return (bullModel() ? 0.95 : 0.85) * sizeScale() * ageScale();
    }

    /** Почати падати тілом (або, якщо вже лежить, штовхнути тіло): vel — усьому, top — верху тулуба, hoof — копитам */
    public void startRagdoll(Vec3 vel, Vec3 top, Vec3 hoof, int lie) {
        if (this.level().isClientSide || this.isPassenger() || this.isVehicle()) return;
        if (ragdoll != null && ragdollPhase == 1) {
            ragdoll.settled = false;
            ragdoll.still = 0;
            ragdoll.kick(vel, top);
            ragdollLieUntil = 0;
            ragdollLie = Math.max(ragdollLie, lie);
            return;
        }
        // теля — розміри його власної моделі Fij (з коров'ячими ноги розліталися палицями, Fij 02.12)
        boolean calfModel = this.isBaby() && !bullModel();
        ragdoll = new com.gigongibus.hungrycows.ragdoll.CowRagdoll(bullModel(), calfModel,
                calfModel ? CowCalfhood.MODEL_SCALE * sizeScale() * ageScale() : modelScale(), this.position(), this.yBodyRot,
                vel, top, hoof, new java.util.Random(this.random.nextLong()));
        ragdollPhase = 1;
        ragdollLieUntil = 0;
        ragdollLie = lie;
        ragdollGetup = 0;
        sleeping = false;
        this.getNavigation().stop();
        this.setDeltaMovement(Vec3.ZERO);
    }

    /** Удар у бік: напрям і сила (бл./тік) → збити з ніг */
    public void knockDown(Vec3 push, int lie) {
        // удар — переважно у верх тулуба, копита тримаються землі: корова перекидається на бік, а не їде
        double h = Math.hypot(push.x, push.z);
        if (h > KNOCK_MAX) push = new Vec3(push.x * KNOCK_MAX / h, push.y, push.z * KNOCK_MAX / h);
        push = new Vec3(push.x, Math.min(push.y, KNOCK_MAX_UP), push.z);
        // щоразу трохи інакше (Fij: «заплановано»): напрям ±25°, сила у верх тулуба ×0,6…1,3, інколи підкошуються передні / задні ноги
        double turn = Math.toRadians((this.random.nextDouble() * 2 - 1) * KNOCK_TURN_DEG);
        push = new Vec3(push.x * Math.cos(turn) - push.z * Math.sin(turn), push.y, push.x * Math.sin(turn) + push.z * Math.cos(turn));
        Vec3 side = new Vec3(push.x, 0, push.z);
        double top = TOP_PUSH * (KNOCK_TOP_MIN + this.random.nextDouble() * (KNOCK_TOP_MAX - KNOCK_TOP_MIN));
        startRagdoll(push.scale(KNOCK_BODY), side.scale(top), side.scale(-KNOCK_BODY * KNOCK_HOOF_KEEP), lie);
        if (ragdoll != null && ragdollPhase == 1 && ragdoll.ticks == 0) {
            ragdoll.stagger = STAGGER_MIN + this.random.nextInt(STAGGER_MAX - STAGGER_MIN + 1);
            double r = this.random.nextDouble();
            if (r < KNEEL_FALL_CHANCE) ragdoll.buckle(true, BUCKLE_SPEED);
            else if (r < KNEEL_FALL_CHANCE + SIT_FALL_CHANCE) ragdoll.buckle(false, BUCKLE_SPEED);
        }
    }

    /** Знепритомніла чи загинула — обм'якає (трохи хилиться вбік) */
    private void collapse() {
        double yr = Math.toRadians(this.yBodyRot);
        Vec3 right = new Vec3(-Math.cos(yr), 0, -Math.sin(yr)).scale(this.random.nextBoolean() ? 1 : -1);
        startRagdoll(Vec3.ZERO, right.scale(0.02 + this.random.nextDouble() * 0.05), Vec3.ZERO, LIE_MIN);
        if (ragdoll != null && ragdollPhase == 1 && ragdoll.ticks == 0) {
            // без тями — ще трохи хитається; смерть — майже одразу; часто спершу підкошуються передні (на коліна) або задні ноги
            ragdoll.stagger = this.isAlive() ? STAGGER_MIN + this.random.nextInt(STAGGER_MAX) : this.random.nextInt(STAGGER_MIN);
            double r = this.random.nextDouble();
            if (r < 0.4) ragdoll.buckle(true, BUCKLE_SPEED * 0.7);
            else if (r < 0.7) ragdoll.buckle(false, BUCKLE_SPEED * 0.7);
        }
    }

    private boolean canGetUp() {
        return this.isAlive() && !heat.unconscious;
    }

    private void tickRagdoll() {
        if (ragdoll == null) { ragdollPhase = 0; syncRagdoll(); return; }
        if (ragdollPhase == 1) {
            ragdoll.tone = canGetUp() ? com.gigongibus.hungrycows.ragdoll.CowRagdoll.TONE_ALIVE : com.gigongibus.hungrycows.ragdoll.CowRagdoll.TONE_LIMP;
            if (ragdollPoseTest) { ragdoll.settled = true; ragdollLieUntil = Integer.MAX_VALUE; }
            if (!ragdoll.settled || !canGetUp()) {
                if (!ragdoll.settled) ragdoll.tick(this.level());
            }
            Vec3 c = ragdoll.center();
            this.setPos(c.x, ragdoll.lowestY(), c.z);
            this.setDeltaMovement(Vec3.ZERO);
            this.fallDistance = 0;
            if (canGetUp() && (ragdoll.settled || ragdoll.inWater)) {
                if (ragdollLieUntil == 0) ragdollLieUntil = this.tickCount + (ragdoll.inWater ? 0 : ragdollLie);
                if (this.tickCount >= ragdollLieUntil) beginGetUp();
            }
        } else if (ragdollPhase == 2) {
            ragdollGetup++;
            // новонароджене (Fij, 01.12): підводиться передом, хитається й падає — і так кілька разів
            if (newbornTries > 0 && ragdollGetup >= newbornFailAt) {
                newbornTries--;
                newbornFalls++;
                ragdoll = null; ragdollPhase = 0; ragdollFrozen = null;
                double yr = Math.toRadians(this.yBodyRot);
                Vec3 side = new Vec3(-Math.cos(yr), 0, -Math.sin(yr)).scale(this.random.nextBoolean() ? 0.06 : -0.06);
                keepTuck = true;   // впало на підібгані ноги — не розпрямляти їх «палицями» (Fij 02.12: «ламаються ноги»)
                startRagdoll(Vec3.ZERO, side, Vec3.ZERO, CowCalfhood.NEWBORN_LIE_MIN + this.random.nextInt(CowCalfhood.NEWBORN_LIE_MAX - CowCalfhood.NEWBORN_LIE_MIN + 1));
                if (ragdoll != null) { ragdoll.stagger = 0; ragdoll.buckle(this.random.nextBoolean(), BUCKLE_SPEED); }
                syncRagdoll();
                return;
            }
            if (ragdollGetup >= GETUP_TICKS) { ragdoll = null; ragdollPhase = 0; ragdollFrozen = null; keepTuck = false; }
        }
        syncRagdoll();
    }

    private void beginGetUp() {
        var f = ragdoll.frame();
        Vec3 c = ragdoll.center();
        Vec3 fh = new Vec3(f.F().x, 0, f.F().z);
        if (fh.lengthSqr() < 1e-4) fh = new Vec3(-Math.sin(Math.toRadians(this.yBodyRot)), 0, Math.cos(Math.toRadians(this.yBodyRot)));
        fh = fh.normalize();
        float yaw = (float) Math.toDegrees(Math.atan2(-fh.x, fh.z));
        // де стати: під серединою тулуба на землі (вільне місце — до 1 бл. вище)
        double y = ragdoll.lowestY();
        Vec3 feet = new Vec3(c.x, y, c.z);
        for (int up = 0; up <= 2; up++) {
            Vec3 at = feet.add(0, up * 0.5, 0);
            if (this.level().noCollision(this, this.getDimensions(this.getPose()).makeBoundingBox(at))) { feet = at; break; }
        }
        this.setPos(feet.x, feet.y, feet.z);
        this.setYRot(yaw); this.yBodyRot = yaw; this.yBodyRotO = yaw; this.setYHeadRot(yaw); this.yHeadRotO = yaw;
        bodyYaw = yaw;
        rearYaw = Float.NaN;
        setBend(0);
        // Fij (09.12): «теля хай встає різко, без анімацій — виглядає зламано»: одразу на ногах
        if (this.isBaby()) {
            ragdoll = null; ragdollPhase = 0; ragdollFrozen = null; keepTuck = false; frozenTuck = false;
            syncRagdoll();
            return;
        }
        frozenTuck = this.isAlive() && !heat.unconscious;   // встаючи, спершу підбирає ноги під себе
        ragdollFrozen = ragdoll.pose(this.position());
        ragdollPhase = 2;
        ragdollGetup = 0;
        newbornFailAt = (int) (GETUP_TICKS * (CowCalfhood.FAIL_AT_MIN + this.random.nextDouble() * (CowCalfhood.FAIL_AT_MAX - CowCalfhood.FAIL_AT_MIN)));
    }

    private void syncRagdoll() {
        CompoundTag t = new CompoundTag();
        t.putByte("ph", (byte) ragdollPhase);
        if (ragdollPhase != 0) {
            float[] p = ragdollPhase == 2 ? ragdollFrozen : ragdoll.pose(this.position());
            int[] bits = new int[p.length];
            for (int i = 0; i < p.length; i++) bits[i] = Float.floatToIntBits(p[i]);
            t.putIntArray("p", bits);
            t.putFloat("g", ragdollPhase == 2 ? ragdollGetup / (float) GETUP_TICKS : 0F);
            t.putBoolean("tk", ragdollPhase == 2 ? frozenTuck : ragdollTucks());
        }
        if (!t.equals(this.entityData.get(DATA_RAGDOLL))) this.entityData.set(DATA_RAGDOLL, t);
    }

    /** Fij (02.12: «ноги стирчать палицями»): жива, тіло вляглося — підгинає ноги під себе (мертва / без тями — ні) */
    private boolean ragdollTucks() {
        return ragdoll != null && (keepTuck || ragdoll.settled || ragdoll.calm >= TUCK_CALM_TICKS) && this.isAlive() && !this.isDeadOrDying() && !heat.unconscious;
    }

    private void readRagdollData() {
        CompoundTag t = this.entityData.get(DATA_RAGDOLL);
        int ph = t.getByte("ph");
        if (ph == 0) { rdPhase = 0; rdPrev = rdCur = null; rdTuck = rdTuckPrev = rdTuckTarget = 0; return; }
        int[] bits = t.getIntArray("p");
        float[] p = new float[bits.length];
        for (int i = 0; i < bits.length; i++) p[i] = Float.intBitsToFloat(bits[i]);
        rdPrev = rdPhase == 0 || rdCur == null || rdCur.length != p.length ? p : rdCur;
        rdCur = p;
        rdProgPrev = rdPhase == 0 ? 0 : rdProg;
        rdProg = t.getFloat("g");
        rdTuckTarget = t.getBoolean("tk") ? 1F : 0F;
        if (rdPhase == 0) rdTuck = rdTuckPrev = 0;
        rdPhase = ph;
        rdFresh = true;
    }

    /** Лід, непритомність — щотіку (сервер) */
    private void ragdollTriggers() {
        if (ragdollQueued) {
            ragdollQueued = false;
            Vec3 v = this.getDeltaMovement();
            knockDown(v, (int) net.minecraft.util.Mth.clamp(LIE_MIN + v.length() * 120, LIE_MIN, LIE_MAX));
        }
        if (ragdollPhase == 0 && heat.unconscious) collapse();
        if (ragdollPhase == 0 && this.onGround() && !this.isInWater()) {
            float fr = this.level().getBlockState(this.getBlockPosBelowThatAffectsMyMovement()).getFriction(this.level(), this.getBlockPosBelowThatAffectsMyMovement(), this);
            if (fr >= 0.9F) {
                Vec3 v = this.getDeltaMovement();
                double sp = Math.hypot(v.x, v.z);
                double chance = sp > ICE_RUN_SPEED ? ICE_SLIP_RUN : sp > ICE_WALK_SPEED ? ICE_SLIP_WALK : 0;
                if (chance > 0 && this.random.nextDouble() < chance) {
                    Vec3 h = new Vec3(v.x, 0, v.z);
                    Vec3 side = new Vec3(-h.z, 0, h.x).normalize().scale((this.random.nextBoolean() ? 1 : -1) * 0.08);
                    startRagdoll(h, side, h.scale(2.5), LIE_MIN + 20);   // ноги поїхали, тулуб — убік
                }
            }
        }
    }

    @Override
    public boolean isImmobile() {
        return super.isImmobile() || ragdollPhase != 0 || nbState != NB_NONE
                || (!this.level().isClientSide && CowMilking.milked(this));     // Fij (21.12): доять — стоїть
    }

    @Override
    public void travel(Vec3 input) {
        if (!this.level().isClientSide && ragdollPhase != 0) return;   // рухає фізика тіла
        super.travel(input);
    }

    @Override
    public boolean causeFallDamage(float distance, float mult, DamageSource source) {
        boolean r = super.causeFallDamage(distance, mult, source);
        if (RAGDOLL_ON_FALL && !this.level().isClientSide && distance >= RAGDOLL_FALL_FROM && !this.isInWater()) {
            Vec3 v = this.getDeltaMovement();
            Vec3 side = new Vec3(this.random.nextGaussian(), 0, this.random.nextGaussian()).scale(0.04);
            startRagdoll(new Vec3(v.x, Math.min(v.y, -0.3), v.z), side, Vec3.ZERO, (int) net.minecraft.util.Mth.clamp(LIE_MIN + distance * 8, LIE_MIN, LIE_MAX));
        }
        return r;
    }

    @Override
    protected void tickDeath() {
        if (!this.level().isClientSide && ragdollPhase != 0 && deathHold < DEATH_HOLD_TICKS) {
            deathHold++;
            return;
        }
        super.tickDeath();
    }

    /** Чи цей урон збиває з ніг (з `hurt`; поштовх — наступного тіку, коли вже є відкидання) */
    private void ragdollFromHurt(DamageSource source, float amount) {
        boolean hit = amount >= RAGDOLL_HIT_DAMAGE && (source.is(net.minecraft.tags.DamageTypeTags.IS_EXPLOSION)
                || source.is(net.minecraft.world.damagesource.DamageTypes.FALLING_BLOCK));
        if (source.getEntity() instanceof HungryCow hc && hc != this && hc.isBull() && source.getDirectEntity() == hc)
            hit |= !this.isBull() || this.random.nextDouble() < BULL_ON_BULL_FALL;
        if (hit) ragdollQueued = true;
    }

    /** Лічильник звуків, гучний, кут від морди (−180…180) */
    public int earData() { return this.entityData.get(DATA_EAR); }

    /** Куди дивиться (точка у світі; NaN — нікуди особливо) */
    public org.joml.Vector3f lookData() { return this.entityData.get(DATA_LOOK); }

    /** Почула звук (з `CowHearing`): вухо до звуку (гравцю) */
    public void heardSound(net.minecraft.world.phys.Vec3 at, boolean loud) {
        double dx = at.x - getX(), dz = at.z - getZ();
        float rel = net.minecraft.util.Mth.wrapDegrees((float) (net.minecraft.util.Mth.atan2(dz, dx) * (180F / Math.PI)) - 90F - this.yBodyRot);
        earCount = (earCount + 1) & 0xFF;
        this.entityData.set(DATA_EAR, (earCount << 10) | (loud ? 1 << 9 : 0) | (Math.round(rel) + 180));
    }

    public void sniff() { sniffUntil = this.tickCount + SNIFF_TICKS; }

    /** Щотіку на сервері: стан обличчя для гравця */
    private void updateFace() {
        int f = 0;
        if (sleeping) f |= FACE_SLEEP;
        if (hiding) f |= FACE_HIDE;
        if (this.tickCount < suckleUntil) f |= FACE_SUCKLE;
        if (this.tickCount < enjoyUntil) f |= FACE_ENJOY;
        if (this.tickCount < sniffUntil) f |= FACE_SNIFF;
        if (sleep.sleepiness >= TIRED_FROM || fatigue >= TIRED_FROM) f |= FACE_TIRED;
        if (disease.sick() || infection.ill()) f |= FACE_SICK;
        if (chem.fearFelt() >= scaredAt() * SCARED_SHARE) f |= FACE_SCARED;
        HungryCow.Anim a = animNow();
        if (a == Anim.ATTACK || a == Anim.PREPARE || raging()) f |= FACE_ANGRY;
        if (inbreeding.blind) f |= FACE_BLIND;
        if (this.tickCount < kneelUntil) f |= FACE_KNEEL;
        else if (this.tickCount < bowUntil) f |= FACE_BOW;
        if (this.entityData.get(DATA_FACE) != f) this.entityData.set(DATA_FACE, f);
        if (this.tickCount % 2 == 0) {
            org.joml.Vector3f look;
            if (this.getLookControl().isLookingAtTarget())
                look = new org.joml.Vector3f((float) getLookControl().getWantedX(), (float) getLookControl().getWantedY(), (float) getLookControl().getWantedZ());
            else look = new org.joml.Vector3f(Float.NaN, Float.NaN, Float.NaN);
            org.joml.Vector3f old = this.entityData.get(DATA_LOOK);
            boolean nan = Float.isNaN(look.x), oldNan = Float.isNaN(old.x);
            if (nan != oldNan || (!nan && old.distanceSquared(look) > 0.09F)) this.entityData.set(DATA_LOOK, look);
        }
    }

    // Згин тіла на повороті (CowBody): на скільки градусів перед повернутий відносно заду — гравцю, щоб малювати тулуб посередині
    private static final EntityDataAccessor<Float> DATA_BEND =
            SynchedEntityData.defineId(HungryCow.class, EntityDataSerializers.FLOAT);

    public float bend() { return this.entityData.get(DATA_BEND); }

    public void setBend(float b) { if (this.entityData.get(DATA_BEND) != b) this.entityData.set(DATA_BEND, b); }

    /** Зігнута на повороті — тулуб малюється між передом (куди йде) і задом: повернутий на половину згину */
    @Override
    protected float tickHeadTurn(float yBodyRot, float walked) {
        float r = super.tickHeadTurn(yBodyRot, walked);
        // Fij (28.11: «різкий поворот між стінами все одно є»): ванільно тулуб, коли стоїть, сам повертається за головою — і в грі
        // гравця теж, а сервер (де стіни перевіряє `CowBody`) тулуб гравцеві не передає: у гравця тулуб їхав у стіну й стрибав
        // назад. Тепер тулуб завжди за поворотом корови (yRot, його веде сервер); за головою довертає сервер — `CowBody.idleTurn`
        this.yBodyRot = this.getYRot() - bend() * 0.5F;
        return r;
    }

    // Світіння від зірочника: синхронізується, щоб гра гравця малювала корову яскравою в темряві
    private static final EntityDataAccessor<Integer> DATA_GLOW =
            SynchedEntityData.defineId(HungryCow.class, EntityDataSerializers.INT);

    // Без тями від спеки: синхронізується, щоб гравець бачив корову лежачою на боці
    private static final EntityDataAccessor<Boolean> DATA_UNCONSCIOUS =
            SynchedEntityData.defineId(HungryCow.class, EntityDataSerializers.BOOLEAN);

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DATA_SIZE, 1.0F);
        this.entityData.define(DATA_UNCONSCIOUS, false);
        this.entityData.define(DATA_COAT, 0);
        this.entityData.define(DATA_COAT_MIX, 50 | 50 << 7 | 10 << 14);
        this.entityData.define(DATA_GLOW, 0);
        this.entityData.define(DATA_BEND, 0F);
        this.entityData.define(DATA_FACE, 0);
        this.entityData.define(DATA_EAR, 180);
        this.entityData.define(DATA_LOOK, new org.joml.Vector3f(Float.NaN, Float.NaN, Float.NaN));
        this.entityData.define(DATA_ANIM, 0);
        this.entityData.define(DATA_BULL, false);
        this.entityData.define(DATA_RAGDOLL, new CompoundTag());
        this.entityData.define(DATA_MISSING, 0);
        this.entityData.define(DATA_GROWTH, 0F);
        this.entityData.define(DATA_WET, 0);
        this.entityData.define(DATA_NEWBORN, 0);
        this.entityData.define(DATA_BLEEDING, false);
    }

    public boolean isUnconsciousVisual() {
        return this.entityData.get(DATA_UNCONSCIOUS);
    }

    public void setUnconsciousVisual(boolean v) {
        if (this.entityData.get(DATA_UNCONSCIOUS) != v) this.entityData.set(DATA_UNCONSCIOUS, v);
    }

    public float sizeScale() {
        return this.entityData.get(DATA_SIZE);
    }

    // ===================== НОВОНАРОДЖЕНЕ І ХОВАННЯ (Fij, 01.12; `CowCalfhood`, крок 2) =====================
    private static final EntityDataAccessor<Integer> DATA_WET =
            SynchedEntityData.defineId(HungryCow.class, EntityDataSerializers.INT);   // мокре 0…100 (гравцю: темніше)
    public double wet = 0;                 // сервер: наскільки мокре новонароджене
    public int newbornTries = 0;           // скільки разів ще впаде, поки встане
    private int newbornFailAt = 0;         // на якому тіку вставання впаде (з 60)
    public boolean hiding = false;
    public boolean goingToHide = false;    // іде до схованки (`HideGoal`) — не спотикається         // лежить у схованці (етап «ховається»)
    public int lastDrankTick = -1;         // коли востаннє попило молока (для тестів)
    public double lastDrinkUdder = -1;     // як далеко (по горизонталі) від вимені була морда, коли пило (для тестів)
    public boolean foundUdder = false;     // уже знаходило вим'я (новонароджене спершу шукає)
    public static int newbornFalls = 0;    // для тестів: скільки разів падали новонароджені

    public int wetNow() { return this.entityData.get(DATA_WET); }

    // НОВОНАРОДЖЕНЕ АНІМАЦІЯМИ FIJ (02.12): лежить → встає → хитається → падає (на живіт чи на бік) → лежить → … → встало
    public static final int NB_NONE = 0, NB_LIE = 1, NB_RISE = 2, NB_WOBBLE = 3, NB_FALL = 4, NB_DAZE = 5;   // DAZE — впало й трясе головою
    private static final EntityDataAccessor<Integer> DATA_NEWBORN =
            SynchedEntityData.defineId(HungryCow.class, EntityDataSerializers.INT);
    private int nbState = NB_NONE, nbTimer = 0;
    private boolean nbSide = true;   // лежить / падає на бік (інакше — на живіт, ноги роз'їхались)
    private int nbQuestionAt = -1;   // коли показати «?» (тік), -1 — не треба
    private int nbEyesUntil = -1;    // щойно народилось — очі закриті до цього тіку
    // Крок 3 (Fij, 08.12): гра телят і дитсадок
    public HungryCow playMate;          // з ким грається (запрошення від товариша)
    public int playKind = -1;           // PlayGoal.CHASE / BUTT …; -1 — не запрошене
    public boolean playChaser;          // у наздоганялках: доганяє (true) чи тікає
    public int playUntil;               // до якого тіку гра
    public int playTagAt;               // коли востаннє «догнали» (пауза перед наступним)
    public boolean nanny;               // доросла: зараз нянька дитсадка
    public boolean nannyNear;           // теля дитсадка: біля купки є нянька (мати може відійти далі)
    public net.minecraft.world.phys.Vec3 crecheCenter;   // середина купки телят, яку нянчить / до якої тягнеться
    private int nbLookUntil = -1;    // розплющило очі — роззирається до цього тіку (Fij: 3–5 с)
    private boolean nbFirstLie = false;   // щойно народилось і ще не пробувало встати (розплющивши очі — роззирається)

    /** Купка дрібних «!» і «?» упереміш над головою (видно всім гравцям поруч; Fij 03.12: «малі, багато, змішані») */
    private void calfMarks(int count) {
        if (!(this.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
        double r = Math.toRadians(this.yBodyRot), k = this.ageScale();
        double x = getX() - Math.sin(r) * 0.35 * k, z = getZ() + Math.cos(r) * 0.35 * k;
        for (int i = 0; i < count; i++) {
            boolean surprised = this.random.nextBoolean();
            sl.sendParticles((surprised ? com.gigongibus.hungrycows.wounds.Wounds.CALF_EXCLAMATION : com.gigongibus.hungrycows.wounds.Wounds.CALF_QUESTION).get(),
                    x, getY() + 0.8 * k, z, 1, CowCalfhood.NB_MARK_SPREAD, CowCalfhood.NB_MARK_SPREAD * 0.6, CowCalfhood.NB_MARK_SPREAD, 0);
        }
    }

    /** Новонароджене зараз лежить / встає / хитається / падає (не ходить) — сервер */
    public boolean newbornBusy() { return nbState != NB_NONE; }
    /** Те саме для гравця: стан (NB_*) і чи на бік */
    public int newbornVisual() { return this.entityData.get(DATA_NEWBORN) & 7; }
    public boolean newbornSideVisual() { return (this.entityData.get(DATA_NEWBORN) & 8) != 0; }
    /** Щойно народилось — очі ще закриті (гравцю) */
    public boolean newbornEyesClosedVisual() { return (this.entityData.get(DATA_NEWBORN) & 16) != 0; }
    /** Щойно народилось і вже розплющило очі: роззирається (зіниці перебігають) — гравцю */
    public boolean newbornLookAroundVisual() { return (this.entityData.get(DATA_NEWBORN) & 32) != 0 && !newbornEyesClosedVisual(); }
    /** Лежить на землі (а не стоїть) — для вилизування матері */
    public boolean lyingLow() { return ragdollPhase != 0 || nbState == NB_LIE || nbState == NB_FALL || nbState == NB_DAZE; }


    private void setNewborn(int state, int ticks) {
        nbState = state;
        nbTimer = ticks;
        int v = state | (nbSide ? 8 : 0) | (this.tickCount < nbEyesUntil ? 16 : 0)
                | (nbFirstLie && state == NB_LIE && this.tickCount < nbLookUntil ? 32 : 0);
        if (this.entityData.get(DATA_NEWBORN) != v) this.entityData.set(DATA_NEWBORN, v);
    }

    /** Щотіку (сервер): новонароджене вчиться стояти */
    private void tickNewborn() {
        if (nbState == NB_NONE) { maybeStumble(); return; }
        if (!this.isAlive() || ragdollPhase != 0) { setNewborn(NB_NONE, 0); return; }
        if (nbQuestionAt >= 0 && this.tickCount >= nbQuestionAt) { nbQuestionAt = -1; calfMarks(CowCalfhood.NB_MARKS_LATER); }
        if (this.tickCount == nbEyesUntil) {   // розплющило очі — 3–5 с роззирається
            nbLookUntil = nbEyesUntil + CowCalfhood.NB_LOOK_FOR_MIN + this.random.nextInt(CowCalfhood.NB_LOOK_FOR_MAX - CowCalfhood.NB_LOOK_FOR_MIN + 1);
        }
        setNewborn(nbState, nbTimer);   // очі, роззирання, морда до матері (пишеться гравцю, лише коли змінилось)
        this.getNavigation().stop();
        this.setDeltaMovement(0, this.getDeltaMovement().y, 0);
        if (--nbTimer > 0) return;
        switch (nbState) {
            // Fij (03.12): встає ОДРАЗУ (без анімації вставання) — лише падає анімацією
            case NB_LIE, NB_RISE -> {
                nbFirstLie = false;
                if (newbornTries > 0) setNewborn(NB_WOBBLE, CowCalfhood.NB_WOBBLE_MIN + this.random.nextInt(CowCalfhood.NB_WOBBLE_MAX - CowCalfhood.NB_WOBBLE_MIN + 1));
                else setNewborn(NB_NONE, 0);   // устояло!
            }
            case NB_WOBBLE -> {
                newbornTries--;
                newbornFalls++;
                nbSide = this.random.nextDouble() < CowCalfhood.NB_SIDE_CHANCE;
                setNewborn(NB_FALL, nbSide ? CowCalfhood.NB_FALL_SIDE_TICKS : CowCalfhood.NB_FALL_SPLAY_TICKS);
                this.playSound(net.minecraft.sounds.SoundEvents.WOOL_FALL, 0.6F, 1.3F);   // гупнуло
            }
            case NB_FALL -> {
                if (this.random.nextDouble() < CowCalfhood.NB_MARKS_CHANCE) {   // гуп! — купка «!» і «?», за мить ще (Fij: у половині падінь)
                    calfMarks(CowCalfhood.NB_MARKS_FALL);
                    nbQuestionAt = this.tickCount + CowCalfhood.NB_QUESTION_MIN + this.random.nextInt(CowCalfhood.NB_QUESTION_MAX - CowCalfhood.NB_QUESTION_MIN + 1);
                }
                // Fij (03.12): одразу після падіння 3–5 с трясе головою й крутить очима, як у мультиках
                setNewborn(NB_DAZE, CowCalfhood.NB_DAZE_MIN + this.random.nextInt(CowCalfhood.NB_DAZE_MAX - CowCalfhood.NB_DAZE_MIN + 1));
            }
            case NB_DAZE -> setNewborn(NB_LIE, CowCalfhood.NEWBORN_LIE_MIN + this.random.nextInt(CowCalfhood.NEWBORN_LIE_MAX - CowCalfhood.NEWBORN_LIE_MIN + 1));
            default -> setNewborn(NB_NONE, 0);
        }
    }

    /** Fij (03.12): мале теля, що вже стоїть, ідучи спотикається й падає (анімацією): рахуємо пройдені блоки — щойно стало,
     *  падає через кожні 3–8 бл., з віком (до 3 діб) дедалі рідше */
    private double stumbleWalked = 0, stumbleAt = -1;
    private void maybeStumble() {
        if (!this.isBaby() || !this.onGround() || this.isInWater() || hiding || goingToHide || this.isPassenger() || this.isLeashed()) return;
        double d = CowCalfhood.days(this);
        if (d >= CowCalfhood.STUMBLE_DAYS) return;
        stumbleWalked += Math.hypot(getX() - xo, getZ() - zo);
        if (stumbleAt < 0) stumbleAt = (CowCalfhood.STUMBLE_DIST_MIN + this.random.nextDouble() * (CowCalfhood.STUMBLE_DIST_MAX - CowCalfhood.STUMBLE_DIST_MIN))
                * (1 + CowCalfhood.STUMBLE_DIST_GROW * d / CowCalfhood.STUMBLE_DAYS) * (bond.weakTwin ? CowBond.WEAK_TWIN_STUMBLE : 1.0);
        if (stumbleWalked < stumbleAt) return;
        stumbleWalked = 0;
        stumbleAt = -1;
        newbornTries = 0;   // полежить і встане одразу
        nbSide = this.random.nextDouble() < CowCalfhood.NB_SIDE_CHANCE;
        newbornFalls++;
        setNewborn(NB_FALL, nbSide ? CowCalfhood.NB_FALL_SIDE_TICKS : CowCalfhood.NB_FALL_SPLAY_TICKS);
        this.playSound(net.minecraft.sounds.SoundEvents.WOOL_FALL, 0.6F, 1.3F);
    }

    /** Щойно народилось: мокре, лежить на боці, кілька разів падає, поки встане; голодне — шукатиме вим'я */
    public void startNewborn() {
        if (this.level().isClientSide) return;
        CowCalfhood.calfEpoch++;
        wet = CowCalfhood.WET_MAX;
        newbornTries = CowCalfhood.NEWBORN_TRIES_MIN + this.random.nextInt(CowCalfhood.NEWBORN_TRIES_MAX - CowCalfhood.NEWBORN_TRIES_MIN + 1)
                + (inbreeding.anomaly != CowInbreeding.Anomaly.NONE ? 2 : 0);
        hunger = Math.max(hunger, CowCalfhood.NEWBORN_HUNGER);
        foundUdder = false;
        // народилось — лежить на боці (кінцева поза анімації Fij «падає на бік»), потім пробує встати
        nbSide = true;
        nbQuestionAt = this.tickCount + CowCalfhood.NB_BIRTH_QUESTION;
        nbFirstLie = true;
        nbEyesUntil = this.tickCount + CowCalfhood.NB_EYES_MIN + this.random.nextInt(CowCalfhood.NB_EYES_MAX - CowCalfhood.NB_EYES_MIN + 1);
        // Fij (03.12): лежить «хоча б хвилину, або менше, якщо сильне» — 60 с у слабкого, до 30 с у сильного (ген здоров'я), з вадою ×1,5
        double strong = genes.value(CowGenes.Gene.HEALTH) / 100.0;
        int lie = (int) (CowCalfhood.NEWBORN_FIRST_LIE_MAX - (CowCalfhood.NEWBORN_FIRST_LIE_MAX - CowCalfhood.NEWBORN_FIRST_LIE_MIN) * strong)
                + this.random.nextInt(CowCalfhood.NEWBORN_FIRST_LIE_JITTER + 1);
        if (inbreeding.anomaly != CowInbreeding.Anomaly.NONE) lie = (int) (lie * CowCalfhood.NEWBORN_WEAK_LIE);
        if (bond.weakTwin) lie = (int) (lie * CowBond.WEAK_TWIN_LIE);
        setNewborn(NB_LIE, lie);
    }

    /** Раз на секунду: сохне (мати вилизує — швидше); від мокрого йде пара */
    /** Заховане теля: злі моби, що вже гнались за ним, «гублять» його (лежить у траві — не видно) */
    private void loseHunters() {
        for (net.minecraft.world.entity.Mob m : level().getEntitiesOfClass(net.minecraft.world.entity.Mob.class, getBoundingBox().inflate(32),
                m -> m instanceof net.minecraft.world.entity.monster.Enemy && m.getTarget() == this)) m.setTarget(null);
    }

    private void tickWet() {
        if (wet <= 0) { if (wetNow() != 0) this.entityData.set(DATA_WET, 0); return; }
        wet = Math.max(0, wet - CowCalfhood.WET_DRY_PER_SEC);
        // мокре — з шерсті капає (Fij 02.12: великі хмарки «пари» виглядали погано)
        if (wet > 30 && this.random.nextInt(2) == 0 && this.level() instanceof net.minecraft.server.level.ServerLevel sl)
            sl.sendParticles(net.minecraft.core.particles.ParticleTypes.FALLING_WATER, getX(), getY() + getBbHeight() * 0.5, getZ(), 1, getBbWidth() * 0.3, 0.05, getBbWidth() * 0.3, 0);
        int w = (int) Math.round(wet);
        if (w != wetNow()) this.entityData.set(DATA_WET, w);
    }

    /** Мати вилизує (сервер, щосекунди) */
    public void lickedByMother() {
        wet = Math.max(0, wet - CowCalfhood.WET_LICK_PER_SEC);
    }

    // ===================== РІСТ ТЕЛЯТИ (Fij, 01.12; `CowCalfhood`) =====================
    private static final EntityDataAccessor<Float> DATA_GROWTH =
            SynchedEntityData.defineId(HungryCow.class, EntityDataSerializers.FLOAT);   // 0…1 — скільки виросло (гравцю теж)

    /** 0…1 — скільки теля виросло (доросла — 1) */
    public float growth() {
        return isBaby() ? this.entityData.get(DATA_GROWTH) : 1F;
    }

    /** Розмір за віком: новонароджене 0,4 дорослої → поступово 1,0 (раніше теля завжди половинка) */
    public float ageScale() {
        return isBaby() ? CowCalfhood.scale(growth()) : 1F;
    }

    /** Сервер: оновити ріст (раз на секунду); змінився помітно — нова рамка */
    public void updateGrowth() {
        float g = CowCalfhood.progress(this);
        if (Math.abs(g - this.entityData.get(DATA_GROWTH)) >= 0.01F || (g >= 1F) != (this.entityData.get(DATA_GROWTH) >= 1F)) {
            this.entityData.set(DATA_GROWTH, g);
            this.refreshDimensions();
        }
    }

    // хітбокс (розмір для зіткнень) теж більший чи менший
    @Override
    public float getScale() {
        return ageScale() * sizeScale();   // теля — за віком (`ageScale`), не ванільна половинка
    }

    // Fij (14.11, «великий бик»): дорослий бик для гри 1,4 × 1,95 бл. (як кінь; модель ≈1,2 × 2 × 2,8) — потребує проходів
    // шириною 2 бл., у двері заввишки 2 бл. пролазить; × ген розміру. Корови й телята — як були (0,9 × 1,4)
    public static final float BULL_WIDTH = 1.4F, BULL_HEIGHT = 1.95F;
    public static final double BULL_MOUTH_AHEAD = 1.2;   // морда бика на 1,2 бл. попереду середини (їсть те, що перед мордою)
    public static final double BULL_MOUTH_REACH = 1.0;   // їсть, коли морда ближче 1 бл. до їжі
    private static final net.minecraft.world.entity.EntityDimensions BULL_DIMENSIONS =
            net.minecraft.world.entity.EntityDimensions.scalable(BULL_WIDTH, BULL_HEIGHT);

    @Override
    public net.minecraft.world.entity.EntityDimensions getDimensions(net.minecraft.world.entity.Pose pose) {
        return bullModel() ? BULL_DIMENSIONS.scale(getScale()) : super.getDimensions(pose);
    }

    @Override
    protected float getStandingEyeHeight(net.minecraft.world.entity.Pose pose, net.minecraft.world.entity.EntityDimensions dims) {
        return bullModel() ? dims.height * 0.85F : super.getStandingEyeHeight(pose, dims);
    }

    /** Де морда: у бика далеко попереду (довга модель), у корови — сама корова */
    public net.minecraft.world.phys.Vec3 mouthPos() {
        if (!bullModel()) return this.position();
        double a = Math.toRadians(this.yBodyRot);
        double d = BULL_MOUTH_AHEAD * sizeScale();
        return this.position().add(-Math.sin(a) * d, 0, Math.cos(a) * d);
    }

    /** Чи дістає до їжі в (x, y, z): корова — середина ближче 2 бл. (як було); бик — морда ближче 1 бл. */
    public boolean reachesFood(double x, double y, double z) {
        if (!bullModel()) return this.distanceToSqr(x, y, z) < 4.0;
        net.minecraft.world.phys.Vec3 m = mouthPos();
        double dx = m.x - x, dz = m.z - z;
        return dx * dx + dz * dz < BULL_MOUTH_REACH * BULL_MOUTH_REACH && Math.abs(this.getY() - y) < 2.0
                || this.distanceToSqr(x, y, z) < 1.0;   // стоїть просто на ній — теж дістає
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        if (DATA_SIZE.equals(key) || DATA_BULL.equals(key) || DATA_GROWTH.equals(key)) this.refreshDimensions();
        if (DATA_RAGDOLL.equals(key) && this.level().isClientSide) readRagdollData();
        super.onSyncedDataUpdated(key);
    }

    // Викликається, коли гени стали відомі (нова корова, народження, завантаження): розмір, здоров'я, швидкість
    public void onGenesChanged() {
        if (this.level() == null || this.level().isClientSide) return;
        float size = SIZE_MIN + (SIZE_MAX - SIZE_MIN) * genes.value(CowGenes.Gene.SIZE) / 100.0F;
        this.entityData.set(DATA_SIZE, size);
        this.entityData.set(DATA_COAT, genes.coatColor() * CowGenes.COAT_PATTERNS + genes.coatPattern());
        updateCoatMix();
        refreshBullModel();

        double health = gene(CowGenes.Gene.HEALTH) * (1.0 + (size - 1.0) * SIZE_HEALTH) * inbreeding.healthFactor()
                * (bond.weakTwin ? CowBond.WEAK_TWIN_HEALTH : 1.0);   // слабше теля з двійні
        double speed = gene(CowGenes.Gene.WALK_SPEED) * (1.0 - (size - 1.0) * SIZE_SLOWDOWN) * inbreeding.speedFactor();
        double knockback = Math.max(0.0, KNOCKBACK_RESIST_MAX * (genes.value(CowGenes.Gene.KNOCKBACK_RESIST) - 50) / 50.0);
        setGeneModifier(Attributes.MAX_HEALTH, HEALTH_GENE_ID, "Health gene", health - 1.0, AttributeModifier.Operation.MULTIPLY_BASE);
        setGeneModifier(Attributes.MOVEMENT_SPEED, SPEED_GENE_ID, "Speed gene", speed - 1.0, AttributeModifier.Operation.MULTIPLY_BASE);
        setGeneModifier(Attributes.KNOCKBACK_RESISTANCE, KNOCKBACK_GENE_ID, "Knockback gene", knockback, AttributeModifier.Operation.ADDITION);
        if (this.getHealth() > this.getMaxHealth()) this.setHealth(this.getMaxHealth());
    }

    private void setGeneModifier(net.minecraft.world.entity.ai.attributes.Attribute attribute, UUID id, String name,
                                 double value, AttributeModifier.Operation op) {
        AttributeInstance inst = this.getAttribute(attribute);
        if (inst == null) return;
        inst.removeModifier(id);
        inst.addPermanentModifier(new AttributeModifier(id, name, value, op));
    }

    // швидкість утечі з урахуванням гена (для FearGoal)
    public double fleeSpeed(double base) {
        return base * gene(CowGenes.Gene.FLEE_SPEED);
    }

    public double gene(CowGenes.Gene g) {
        return genes.factor(g);
    }

    // з якого голоду корова шукає їжу: ген «шукає їжу раніше» 100 → з 21, 0 → з 39
    public int hungryAt() {
        double t = HUNGRY_AT * genes.inverse(CowGenes.Gene.HUNGER_THRESHOLD);
        return (int) Math.round(t);
    }

    // 6б: чи хоче корова їсти. Вирішує відчуття голоду (апетит, стрес, біль, тічка),
    // але голодування — рефлекс: голодна понад STARVE_AT іде їсти за будь-якого відчуття.
    public boolean wantsFood() {
        return hunger >= STARVE_AT || chem.hungerFelt() >= hungryAt();
    }

    // Раз на секунду: голод, втома і голодування з урахуванням генів
    private void geneSecondTick() {
        updateActivity();
        // спрага: ген × сонце × спека × біг × молоко
        double sleepK = sleeping || hiding ? SLEEP_NEEDS : 1.0;   // уві сні (і заховане теля лежить) — удвічі повільніше
        thirstCarry += gene(CowGenes.Gene.THIRST_RATE) * thirstRate() * sleepK / THIRST_EVERY_SECONDS;
        while (thirstCarry >= 1.0) {
            thirstCarry -= 1.0;
            thirst += TIME_SPEED;
        }
        if (thirst >= DEHYDRATE_AT) {
            if (++dehydrateTimer >= DEHYDRATE_DAMAGE_SECONDS) {
                dehydrateTimer = 0;
                this.hurt(this.damageSources().dryOut(), 1.0F);
            }
        } else {
            dehydrateTimer = 0;
        }
        // голод: ген × обмін речовин (вагітність, молоко, біг, відпочинок)
        hungerCarry += gene(CowGenes.Gene.HUNGER_RATE) * metabolism() * sleepK / HUNGER_EVERY_SECONDS
                * (bond.weakTwin && this.isBaby() ? CowBond.WEAK_TWIN_HUNGER : 1.0)
                * (this.hasEffect(MobEffects.HUNGER) ? HUNGER_EFFECT_MULTIPLIER : 1.0);   // брудне сіно: ефект «Голод»
        while (hungerCarry >= 1.0) {
            hungerCarry -= 1.0;
            hunger += TIME_SPEED;
        }
        // втома: ген × біг; під час відпочинку не росте (її знімає RestGoal/NurseGoal)
        if (!resting) {
            fatigueCarry += gene(CowGenes.Gene.FATIGUE_RATE) * (running ? RUN_FATIGUE : 1.0) / FATIGUE_EVERY_SECONDS;
            while (fatigueCarry >= 1.0) {
                fatigueCarry -= 1.0;
                fatigue += TIME_SPEED;
            }
        }
        // новонароджене, що ще не знайшло вим'я, від голоду не страждає (Fij 02.12: «коли народжується, отримує урон»)
        boolean newbornGrace = this.isBaby() && !foundUdder && CowCalfhood.stage(this) == CowCalfhood.Stage.NEWBORN;
        if (hunger > STARVE_AT && !newbornGrace) {
            int starveEvery = Math.max(1, (int) Math.round(STARVE_DAMAGE_SECONDS * gene(CowGenes.Gene.STARVE_RESIST)));
            if (++starveTimer >= starveEvery) {
                starveTimer = 0;
                this.hurt(this.damageSources().starve(), 1.0F);
            }
        } else {
            starveTimer = 0;
        }
        // теля росте швидше чи повільніше: ген 100 → на 30% швидше
        if (this.isBaby()) {
            // ген росту й тестовий перемикач часу (CowCycle.TIME_SPEED): додаткові тіки віку за секунду
            growthCarry += 20.0 * (gene(CowGenes.Gene.CALF_GROWTH) * CowCycle.TIME_SPEED - 1.0);
            int whole = (int) growthCarry;
            if (whole != 0) {
                growthCarry -= whole;
                this.setAge(Math.min(-1, this.getAge() + whole));
            }
            updateGrowth();
            tickWet();
            if (hiding) loseHunters();
        }
    }

    // Усі цілі задані тут явно (без super.registerGoals()), кожна зі своїм пріоритетом:
    // менше число = важливіше. Ванільні цілі корови теж тут, але змінені під наш мод.
    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new UnconsciousGoal(this));           // без тями від спеки: лежить, не рухається
        this.goalSelector.addGoal(0, new SwimGoal(this));                  // плисти до берега; утома 70+ — тоне (замість ванільного FloatGoal)
        this.goalSelector.addGoal(1, new LaborGoal(this));
        this.goalSelector.addGoal(1, new com.gigongibus.hungrycows.ai.MushroomRageGoal(this));   // грибна лють: б'є всіх біля місця                 // пологи: стоїть на місці
        this.goalSelector.addGoal(10, new com.gigongibus.hungrycows.ai.RageStayGoal(this));
        this.goalSelector.addGoal(4, new com.gigongibus.hungrycows.ai.AvoidRageGoal(this));   // тікає від корови в грибній люті   // у люті ходить біля місця гриба
        this.goalSelector.addGoal(2, new DefendCalfGoal(this));
        confront = new com.gigongibus.hungrycows.ai.ConfrontGoal(this);
        this.goalSelector.addGoal(2, confront);                                // бодає гравця: біг, теля, кут, ватажок, подруга; бик попереджає            // б'є того, хто вдарив теля
        this.goalSelector.addGoal(3, new FearGoal(this));                  // страх і напади ворожої корови
        this.goalSelector.addGoal(4, new FirePanicGoal(this));             // паніка лише від вогню й морозу
        this.goalSelector.addGoal(5, new NurseGoal(this));                 // мати стоїть, поки теля п'є
        this.goalSelector.addGoal(4, new com.gigongibus.hungrycows.ai.NewbornCareGoal(this));   // мати біля новонародженого: нюхає, вилизує (Fij, 01.12)
        this.goalSelector.addGoal(6, new com.gigongibus.hungrycows.ai.MotherVisitGoal(this));   // мати захованого: пасеться поруч, приходить 1–6 разів на добу
        this.goalSelector.addGoal(7, new com.gigongibus.hungrycows.ai.HideGoal(this));
        this.goalSelector.addGoal(7, new com.gigongibus.hungrycows.ai.NewbornStayGoal(this));   // щойно встало — стоїть біля матері (Fij, 02.12)          // теля ховається в траві й лежить
        this.goalSelector.addGoal(20, new com.gigongibus.hungrycows.ai.MotherGlanceGoal(this)); // мати поглядає на своє теля
        this.goalSelector.addGoal(6, new DrinkMilkGoal(this));             // теля йде пити молоко
        this.goalSelector.addGoal(6, new DrinkWaterGoal(this));            // доросла йде пити воду (ідея 10)
        this.goalSelector.addGoal(7, new SeekGrassGoal(this));             // пошук їжі
        this.goalSelector.addGoal(8, new MateGoal(this));
        this.goalSelector.addGoal(8, new com.gigongibus.hungrycows.ai.BullFightGoal(this));   // бики б'ються (ідея 13)                  // самка в тічці йде до бика (замість ванільного розмноження)
        this.goalSelector.addGoal(9, new BullCourtGoal(this));             // бик іде до самки в тічці
        this.goalSelector.addGoal(9, new SleepGoal(this));                 // вночі додому і спати (ідея 9)
        this.goalSelector.addGoal(8, new com.gigongibus.hungrycows.ai.SearchFoodGoal(this)); // не бачить їжі — іде шукати (зір, Fij)
        this.goalSelector.addGoal(3, new com.gigongibus.hungrycows.ai.StartleGoal(this));        // різкий звук — відбігає (слух)
        this.goalSelector.addGoal(7, new com.gigongibus.hungrycows.ai.ComeToSoundGoal(this));    // приємний звук (дзвін = їжа) / клич теляти — іде туди
        this.goalSelector.addGoal(13, new com.gigongibus.hungrycows.ai.LickSaltGoal(this));   // хоче солі — лиже лизунець (смак)
        this.goalSelector.addGoal(19, new com.gigongibus.hungrycows.ai.GroomGoal(this));        // вилизує подругу / теля / матір (дотик)
        this.goalSelector.addGoal(17, new com.gigongibus.hungrycows.ai.BrainActionGoal(this));  // нюхати, слухати, мукати, чесатися, додому (етап 8)
        this.goalSelector.addGoal(18, new com.gigongibus.hungrycows.ai.PlayGoal(this));         // телята граються (етап 9; 4 ігри — Fij, 08.12)
        this.goalSelector.addGoal(19, new com.gigongibus.hungrycows.ai.CrecheGoal(this));       // теля дитсадка тримається купки (Fij, 08.12)
        this.goalSelector.addGoal(10, new com.gigongibus.hungrycows.ai.NannyGoal(this));        // корова-нянька біля купки телят (Fij, 08.12)
        this.goalSelector.addGoal(9, new SeekShadeGoal(this));
        this.goalSelector.addGoal(9, new com.gigongibus.hungrycows.ai.ShelterFromRainGoal(this)); // не любить дощу — ховається (Fij)             // сонячно — відпочивати в тіні (ідея 9)
        this.goalSelector.addGoal(10, new RestGoal(this));                 // відпочинок
        this.goalSelector.addGoal(11, new RuminateGoal(this));             // ремигання після їжі (лише з мозком)
        this.goalSelector.addGoal(11, new GoOutGoal(this));                // удень з хліва на пасовище (за характером, за ватажком; дощ — рідше)
        this.goalSelector.addGoal(12, new FindFosterGoal(this));           // теля-сирота шукає іншу матір
        this.goalSelector.addGoal(13, new BrainTemptGoal(this));           // йде за ласощами
        this.goalSelector.addGoal(14, new AvoidBluetGoal(this));           // відходить від черемші
        this.goalSelector.addGoal(14, new AvoidBadPlaceGoal(this));        // іде з місця, де її били чи лякали
        this.goalSelector.addGoal(14, new HerdCohesionGoal(this));         // відійшла від ватажка — повертається в стадо (ідея 11)
        this.goalSelector.addGoal(15, new HerdUpGoal(this));               // до стада (з мозком) / проеструс і тічка (без)
        this.goalSelector.addGoal(16, new ApproachPlayerGoal(this));       // підходить до друга
        this.goalSelector.addGoal(17, new InvestigateGoal(this));          // цікавиться незнайомцем (лише з мозком)
        this.goalSelector.addGoal(18, new MotherCalfGoal(this));           // мати йде до теляти (лише з мозком)
        this.goalSelector.addGoal(19, new GrieveGoal(this));               // теля ходить біля місця смерті матері
        this.goalSelector.addGoal(12, new FollowMotherGoal(this));
        this.goalSelector.addGoal(12, new com.gigongibus.hungrycows.ai.LostCalfGoal(this));      // загублене теля: туди, де бачило матір (Fij 08.12)
        this.goalSelector.addGoal(9, new com.gigongibus.hungrycows.ai.SearchCalfGoal(this));     // мати шукає теля, мукає (Fij 08.12)
        this.goalSelector.addGoal(8, new com.gigongibus.hungrycows.ai.FarewellGoal(this));       // мати прощається з мертвим телям
        this.goalSelector.addGoal(9, new com.gigongibus.hungrycows.ai.CalfShelterGoal(this));    // дощ/холод — теля під бік матері
        this.goalSelector.addGoal(9, new com.gigongibus.hungrycows.ai.CalfSleepGoal(this));      // уночі теля спить біля матері         // теля тримається біля матері (важливіше за стадо; Fij)
        this.goalSelector.addGoal(21, new BrainStrollGoal(this));          // гуляти
        this.goalSelector.addGoal(21, new PersonalSpaceGoal(this));        // затісно — слабша трохи відходить
        this.goalSelector.addGoal(22, new WatchGoal(this));                // дивиться на важливих: небезпеку, теля, друга, чужого (замість LookAtPlayerGoal)
        this.goalSelector.addGoal(23, new ScanGoal(this));                 // пильність: оглядається (замість RandomLookAroundGoal)
    }

    // За чим корова йде (замість пшениці, яку вона більше не їсть): ласощі, що дають довіру
    private static final Ingredient TEMPT_ITEMS = Ingredient.of(
            Items.MELON, Items.PUMPKIN, Items.MELON_SLICE, Items.APPLE, Items.CARROT);

    // Прогулянка: з мозком — лише коли він вибрав «гуляти» (і тоді частіше), без мозку — як ванільна
    // ---------- шар простою (life.IdleLife): що можна корові ----------
    // цілі, під час яких корова «нічого термінового не робить» — можна переступати, озиратися, жувати
    private static final java.util.Set<Class<?>> IDLE_GOALS = java.util.Set.of(RestGoal.class, RuminateGoal.class,
            WatchGoal.class, ScanGoal.class, BrainStrollGoal.class, GrieveGoal.class);
    // неспішна хода, яку можна на мить перервати зупинкою
    // (пошук їжі — справа з метою: зупинка ламала йому «чи дійшла», і він починав спочатку)
    private static final java.util.Set<Class<?>> STROLL_GOALS = java.util.Set.of(BrainStrollGoal.class, HerdUpGoal.class, GoOutGoal.class);
    public static final double IDLE_FEAR_SHARE = 0.5;      // страх понад половину порогу — не до дрібниць
    public static final double IDLE_PAIN_MAX = 30;         // болить понад 30 — теж
    public static final double STROLL_PAUSE_MAX_SPEED = 1.05; // зупиняється лише неспішна хода (не біг)

    private boolean calmForLife() {
        return this.onGround() && !this.isInWater() && !sleeping && !heat.unconscious && !this.isPassenger()
                && chem.fearFelt() < scaredAt() * IDLE_FEAR_SHARE && chem.feltPain() < IDLE_PAIN_MAX && !raging();
    }

    private boolean onlyGoals(java.util.Set<Class<?>> allowed, java.util.Set<Class<?>> alsoAllowed) {
        return this.goalSelector.getRunningGoals().allMatch(w -> allowed.contains(w.getGoal().getClass())
                || alsoAllowed.contains(w.getGoal().getClass()));
    }

    private final class LifeHost implements com.gigongibus.hungrycows.life.IdleLife.Host {
        @Override public boolean idleAllowed() {
            // хоч одна ціль спокою справді працює (без жодної цілі — напр. у тестах, де корову веде тест, — нічого не додає)
            return calmForLife() && getNavigation().isDone() && onlyGoals(IDLE_GOALS, java.util.Set.of())
                    && goalSelector.getRunningGoals().anyMatch(w -> IDLE_GOALS.contains(w.getGoal().getClass()));
        }
        @Override public boolean pauseAllowed() {
            return calmForLife() && getMoveControl().getSpeedModifier() <= STROLL_PAUSE_MAX_SPEED
                    && goalSelector.getRunningGoals().anyMatch(w -> STROLL_GOALS.contains(w.getGoal().getClass()))
                    && onlyGoals(IDLE_GOALS, STROLL_GOALS);
        }
        @Override public boolean lookAllowed() {
            return calmForLife() && goalSelector.getRunningGoals().noneMatch(w -> w.getGoal() instanceof WatchGoal);
        }
        @Override public boolean hesitating() {
            return brain.hesitating();
        }
        @Override public boolean canChew() {
            return !isBaby() && recentlyAte(CowBrain.RUMINATE_AFTER_MEAL_TICKS);
        }
        @Override public void chew(int ticks) {
            chewUntil = tickCount + ticks;
        }
        @Override public void onMicro(String kind) {
            microActions++;
        }
    }

    private static class BrainStrollGoal extends WaterAvoidingRandomStrollGoal {
        private static final int BRAIN_INTERVAL = 40;    // з мозком: між прогулянками в середньому ~2 с постоїть (було ~1 с — ходила без упину)
        private static final int NORMAL_INTERVAL = 120;  // без мозку: як ванільна корова
        private static final double STROLL_SPEED = 0.8;  // гуляє неспішно (було 1,0 — як іде по справі)
        private static final float AHEAD_CHANCE = 0.75F; // Fij «жвавість»: 75% — далі приблизно туди, куди вже повернута ...
        private static final float AHEAD_TURN = 60F;     // ... у межах ±60° (раніше щоразу будь-куди — різкі розвороти)
        private static final int AHEAD_DIST = 8;
        private final HungryCow cow;

        BrainStrollGoal(HungryCow cow) {
            super(cow, STROLL_SPEED);
            this.cow = cow;
        }

        @Override
        protected net.minecraft.world.phys.Vec3 getPosition() {
            if (cow.getRandom().nextFloat() < AHEAD_CHANCE) {
                double r = Math.toRadians(cow.yBodyRot + (cow.getRandom().nextFloat() * 2 - 1) * AHEAD_TURN);
                net.minecraft.world.phys.Vec3 ahead = cow.position().add(-Math.sin(r) * AHEAD_DIST, 0, Math.cos(r) * AHEAD_DIST);
                net.minecraft.world.phys.Vec3 p = net.minecraft.world.entity.ai.util.DefaultRandomPos.getPosTowards(cow, AHEAD_DIST, 4, ahead, Math.PI / 4);
                if (p != null) return p;
            }
            return super.getPosition();
        }

        @Override
        public boolean canUse() {
            if (CowBrain.enabled) {
                if (!cow.brain.is(CowBrain.Action.WANDER)) return false;
                setInterval(BRAIN_INTERVAL);
            } else {
                setInterval(NORMAL_INTERVAL);
            }
            return super.canUse();
        }

        @Override
        public boolean canContinueToUse() {
            return super.canContinueToUse() && cow.brain.allows(CowBrain.Action.WANDER);
        }

        @Override
        public boolean requiresUpdateEveryTick() {   // правило мода: кожна ціль щотіку (перевірка 15.12)
            return true;
        }
    }

    // Іти за ласощами в руці гравця: з мозком — коли хоче їсти, цікавиться або йде до друга
    private static class BrainTemptGoal extends TemptGoal {
        private final HungryCow cow;

        BrainTemptGoal(HungryCow cow) {
            super(cow, 1.25, TEMPT_ITEMS, false);
            this.cow = cow;
        }

        @Override
        public boolean canUse() {
            if (CowBrain.enabled && !(cow.brain.is(CowBrain.Action.EAT) || cow.brain.is(CowBrain.Action.CURIOUS)
                    || cow.brain.is(CowBrain.Action.FRIEND))) return false;
            return super.canUse();
        }

        @Override
        public boolean requiresUpdateEveryTick() {   // правило мода: кожна ціль щотіку (перевірка 15.12)
            return true;
        }
    }

    // Ванільна паніка спрацьовує й від ударів, а це вже робить FearGoal.
    // Тут лишається тільки втеча від вогню й замерзання.
    private static class FirePanicGoal extends PanicGoal {
        FirePanicGoal(HungryCow cow) {
            super(cow, 2.0);
        }

        @Override
        protected boolean shouldPanic() {
            return this.mob.isFreezing() || this.mob.isOnFire();
        }

        @Override
        public boolean requiresUpdateEveryTick() {   // правило мода: кожна ціль щотіку (перевірка 15.12)
            return true;
        }
    }

    @Override
    public void aiStep() {
        if (this.level().isClientSide) {   // поза тіла не змінилась за тік — лишається, без смикання між старою й новою
            if (!rdFresh) { rdPrev = rdCur; rdProgPrev = rdProg; }
            rdFresh = false;
            rdTuckPrev = rdTuck;
            rdTuck += net.minecraft.util.Mth.clamp(rdTuckTarget - rdTuck, -TUCK_SPEED, TUCK_SPEED);
        }
        if (!this.level().isClientSide) { vision.tick(); smell.tick(); hearing.tick(); }
        super.aiStep();
        if (!this.level().isClientSide) com.gigongibus.hungrycows.wounds.Wounds.tick(this);   // кровить
        if (!this.level().isClientSide) { ragdollTriggers(); if (ragdollPhase != 0 || ragdoll != null) tickRagdoll(); tickNewborn(); }
        boolean rd = ragdollPhase != 0;   // падає / лежить / встає тілом — рух, мозок і шар простою не діють
        if (!this.level().isClientSide && !rd) brain.tick();
        if (!this.level().isClientSide && !rd) life.tick();       // шар простою: переступає, озирається, коротко зупиняється (Fij «жвавість»)
        if (!this.level().isClientSide && this.tickCount < chewUntil) anim(Anim.CHEW);
        if (!this.level().isClientSide && !rd) unstickPath();
        if (!this.level().isClientSide) updateFace();
        if (!this.level().isClientSide && !rd) holdStillAsleep();    // Fij (29.11): спить — тіло не рухається
        if (!this.level().isClientSide && !rd) CowEdge.tick(this);   // центр ваги над порожнечею — зісковзує з краю (Fij)
        if (!this.level().isClientSide && !sleeping && !rd) CowBody.tick(this);   // довге тіло: морда й зад не заходять у блоки (своя рамка, крок 2)
        placeParts();   // голова й зад для кліків і ударів (і в гравця)
        if (!this.level().isClientSide) updateStarLight();
        if (!this.level().isClientSide) updateAnimState();
        if (!this.level().isClientSide && this.tickCount % 20 == 0) {
            // сіно мода під ногами: корова його брудить (лежить — удвічі швидше)
            CowHayBlock.trample(this.level(), this.getBlockPosBelowThatAffectsMyMovement(), sleeping ? 2 : 1);
            lureMonsters();
            // грибна лють скінчилась — жар зсередини (перегрівання росте, вода охолоджує)
            if (rageCenter != null && !this.hasEffect(ModEffects.MUSHROOM_RAGE.get())) {
                rageCenter = null;
                feverLeft = FEVER_SECONDS;
            }
            if (feverLeft > 0) {
                feverLeft--;
                if (!this.isInWater()) heat.heat = Math.min(100, heat.heat + FEVER_HEAT_PER_SECOND);
            }
            if (toxinLeft > 0) {
                this.hurt(this.damageSources().magic(), toxinDamage);
                toxinLeft--;
            }
            if (dyingLeft > 0) {
                dyingLeft--;
                if (dyingLeft % 5 == 0) {
                    this.hurt(this.damageSources().magic(), 1.0F);
                }
            }
            if (choking) {
                this.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, CHOKE_SLOWNESS));
                if (this.tickCount % 80 == 0) {
                    this.hurt(this.damageSources().generic(), CHOKE_DAMAGE);
                }
            }
            if (!this.isAlive()) return;

            long second = this.tickCount / 20;
            repro.secondTick();
            cycle.secondTick();
            milk.secondTick();
            family.secondTick();
            bond.secondTick();
            giveFriendEffect();
            chem.secondTick();
            memory.secondTick();
            home.secondTick();
            herd.secondTick();
            sleep.secondTick();
            updateHotBiome();
            heat.secondTick();
            taste.secondTick();
            touch.secondTick();
            episodes.secondTick();
            psyche.secondTick();
            updateBullSpeed();
            updatePainSpeed();
            aging.secondTick();
            if (!this.isAlive()) return;
            disease.secondTick();
            if (!this.isAlive()) return;
            infection.secondTick();
            if (!this.isAlive()) return;
            updateBarnUnrest();
            if (second % FIRE_CHECK_SECONDS == 0 && fireNearby()) {
                experience(Experience.FIRE, FIRE_EXPERIENCE_COOLDOWN);
            }
            geneSecondTick();
            // страх щосекунди і росте (від того, що поруч), і спадає (смілива заспокоюється швидше):
            // нерухомий гравець (+2) майже не лякає, ходьба (+10) і біг (+40) — так
            int gain = fearGainNearby();
            fear = Math.max(0, Math.min(100, fear + gain - fearDecay()));

            // діагностика: показники й активні цілі
            String goals = this.goalSelector.getRunningGoals()
                    .map(g -> g.getGoal().getClass().getSimpleName().replace("Goal", ""))
                    .collect(Collectors.joining(","));
            String name = "Голод: " + hunger + " | Втома: " + fatigue + " | Страх: " + fear
                    + (sleep.sleepiness > 0 ? " | Сон: " + Math.round(sleep.sleepiness) : "")
                    + (heat.heat > 0 ? " | Спека: " + Math.round(heat.heat) : "");
            Player nearest = this.level().getNearestPlayer(this, 16.0);
            if (nearest != null) {
                name += " | Довіра: " + trustOf(nearest);
            }
            name += " | " + goals;
            if (choking) {
                name = "ПОДАВИЛАСЬ! | " + name;
            }
            if (heat.unconscious) {
                name = "БЕЗ ТЯМИ (спека)! | " + name;
            }
            if (eatingTicksLeft > 0) {
                name = "ЇСТЬ ще " + (eatingTicksLeft / 20 + 1) + " с | " + name;
            }
            // хтось назвав корову биркою: беремо це ім'я
            Component current = this.getCustomName();
            if (current != null && lastLabel != null && !current.getString().equals(lastLabel)) {
                family.name = current.getString();
                tell("Корову назвали: " + family.name);
            }
            name = repro.decorate(name);
            // етап 11: стан чи дія над головою — «Боїться води», «Тужить за Ромашкою», «Нюхає повітря»…
            String state = stateLabel();
            if (DEBUG_MESSAGES) name = (state.isEmpty() ? "" : "[" + state + "] ") + name;   // службовий напис лишається (Fij)
            else name = family.name + (state.isEmpty() ? "" : " — " + state);
            lastLabel = name;
            this.setCustomName(Component.literal(name));
            // видно, коли гравець ближче 8 бл. (а коли дивиться на корову — гра показує напис сама)
            this.setCustomNameVisible(this.level().getNearestPlayer(this, LABEL_RANGE) != null);
        }
    }

    public void tell(String text) {
        if (!DEBUG_MESSAGES) return;
        // немає гравців (тестовий сервер) — у журнал сервера, щоб тест бачив, що корова «думала»
        if (this.level().players().isEmpty()) {
            com.mojang.logging.LogUtils.getLogger().info("[корова] " + text);
            return;
        }
        Component msg = Component.literal(text);
        this.level().players().forEach(p -> p.sendSystemMessage(msg));
    }

    // ===================== ПОДАВЛЕННЯ =====================

    private void startChoking() {
        if (choking) return;
        choking = true;
        tell("Корова подавилась!");
    }

    public void stopChoking() {
        if (!choking) return;
        choking = false;
        tell("Корову врятовано!");
    }

    // ===================== ДОВІРА =====================

    // Довіра так, як її відчуває корова: гравця у вирізаному гарбузі вона не впізнає (для неї він незнайомець)
    public int trustOf(Player player) {
        if (isDisguised(player)) return 0;
        return trust.get(player.getUUID());
    }

    // Справжня збережена довіра (для книги), навіть якщо гравець зараз у гарбузі
    public int realTrustOf(Player player) {
        return trust.get(player.getUUID());
    }

    // Вирізаний гарбуз на голові: корова не впізнає людину
    public static boolean isDisguised(Player player) {
        return player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).is(Items.CARVED_PUMPKIN);
    }

    // scaled = true: застосувати тестовий множник CowTrust.TEST_MULTIPLIER
    public void addTrust(Player player, int delta, String reason, boolean scaled) {
        int real = scaled ? delta * CowTrust.TEST_MULTIPLIER : delta;
        if (real > 0) {
            // прив'язаність до людей: довіра росте повільніше або швидше
            double k = TRUST_GAIN_MIN + (TRUST_GAIN_MAX - TRUST_GAIN_MIN) * character.fraction(Trait.HUMAN_ATTACHMENT);
            real = Math.max(1, (int) Math.round(real * k));
        }
        int before = trust.get(player.getUUID());
        int after = trust.add(player.getUUID(), real);
        if (real > 0) smell.learn(player, CowSmell.LEARN_TREAT);   // нюх: запах того, хто добрий, стає приємним
        if (after != before) {
            tell("Довіра до " + player.getName().getString() + ": " + before + " -> " + after + " (" + reason + ")");
        }
    }

    // Корова почала тікати від цього гравця
    public void onScaredBy(Player player) {
        if (this.tickCount - lastPlayerHitTick < 60) return;           // страх від удару вже враховано
        if (trustOf(player) < CowTrust.SCARE_MIN_TRUST) return;
        // «налякав» лише якщо справді лякав: друг — лише коли біг поруч
        if (trustOf(player) >= CowTrust.FRIEND_FROM && !player.isSprinting()) return;
        if (trust.tryScare(player.getUUID(), this.tickCount)) {
            addTrust(player, -CowTrust.SCARE_PENALTY, "налякав", false);
        }
    }

    // Нагорода або покарання за годування з руки
    private void rewardPlayer(Player player, Item item, CowFood food) {
        boolean harmful = food.poisonSeconds > 0 || food.toxinSeconds > 0 || food.selfDamage > 0;
        if (harmful) {
            addTrust(player, -CowTrust.POISON_FEED_PENALTY, "отруйна їжа", true);
            return;
        }
        int gain = CowTrust.feedGain(item);
        if (gain <= 0) return;
        long day = this.level().getDayTime() / 24000L;
        if (!CowTrust.ONE_FEED_PER_DAY || trust.tryDailyFeed(player.getUUID(), day)) {
            addTrust(player, gain, "ласощі", true);
            experience(Experience.TREAT, 0);
            chem.onTreat();
        } else {
            tell("Сьогодні вона вже брала ласощі від " + player.getName().getString());
        }
    }

    // Корови, що бачили вбивство, втрачають довіру до вбивці
    private void punishWitnesses(Player killer) {
        if (killer.isSpectator() || killer.hasEffect(MobEffects.INVISIBILITY)) return;
        double r = CowTrust.WITNESS_RADIUS;
        for (HungryCow other : this.level().getEntitiesOfClass(
                HungryCow.class, this.getBoundingBox().inflate(r), c -> c != this && c.isAlive())) {
            if (other.distanceToSqr(killer) <= r * r && other.hasLineOfSight(killer)) {
                other.addTrust(killer, -CowTrust.WITNESS_PENALTY, "бачила вбивство", true);
            }
        }
    }

    // Корови, що бачать цю корову (у радіусі свідків і з прямою видимістю)
    private java.util.List<HungryCow> witnesses() {
        double r = CowTrust.WITNESS_RADIUS;
        return this.level().getEntitiesOfClass(HungryCow.class, this.getBoundingBox().inflate(r),
                c -> c != this && c.isAlive() && c.distanceToSqr(this) <= r * r && c.hasLineOfSight(this));
    }

    // Ця корова — мати тієї (рідна чи прийомна, поки та маленька)
    public boolean isMotherOf(HungryCow calf) {
        return calf.isBaby() && this.getUUID().equals(calf.family.motherIdOrNull());
    }

    // ===================== ХАРАКТЕР =====================

    // Подія досвіду; cooldownTicks — не частіше за стільки тіків (0 = щоразу)
    public void experience(Experience e, int cooldownTicks) {
        Integer last = lastExperience.get(e);
        if (cooldownTicks > 0 && last != null && this.tickCount - last < cooldownTicks) return;
        lastExperience.put(e, this.tickCount);
        String changes = character.apply(e);
        tell(family.name + " (" + e.title + "): " + changes);
    }

    // Поріг страху: полохлива корова тікає раніше
    public int scaredAt() {
        double t = SCARED_AT_CALM - (SCARED_AT_CALM - SCARED_AT_TIMID) * character.fraction(Trait.FEARFULNESS);
        return (int) Math.round(t * chem.fearThresholdFactor() * psyche.fleeThresholdFactor());   // самотня тікає раніше; безпорадна чи задоволена — пізніше
    }

    // Як швидко минає страх: смілива заспокоюється швидше
    private int fearDecay() {
        return (int) Math.round(FEAR_DECAY_MIN + (FEAR_DECAY_MAX - FEAR_DECAY_MIN) * character.fraction(Trait.BRAVERY));
    }

    // Страх від удару: чутлива до болю лякається сильніше
    private int painFear(int base) {
        double k = PAIN_FEAR_MIN + (PAIN_FEAR_MAX - PAIN_FEAR_MIN) * character.fraction(Trait.PAIN_SENSITIVITY);
        return (int) Math.round(base * k);
    }

    // Пауза між нападами ворожої корови: агресивна нападає частіше
    private int chargeInterval(int trust) {
        double k = CHARGE_PAUSE_MAX - (CHARGE_PAUSE_MAX - CHARGE_PAUSE_MIN) * character.fraction(Trait.AGGRESSION);
        return (int) Math.round(CowTrust.attackInterval(trust) * k);
    }

    // Шанс заступитися за чуже теля
    private float defendChance() {
        return (float) (DEFEND_CHANCE_MIN + (DEFEND_CHANCE_MAX - DEFEND_CHANCE_MIN) * character.fraction(Trait.MATERNAL));
    }

    // Чи горить щось поруч (вогонь, вогонь душ)
    private boolean fireNearby() {
        BlockPos o = this.blockPosition();
        for (BlockPos p : BlockPos.betweenClosed(o.offset(-FIRE_RADIUS, -1, -FIRE_RADIUS), o.offset(FIRE_RADIUS, 2, FIRE_RADIUS))) {
            if (this.level().getBlockState(p).is(BlockTags.FIRE)) return true;
        }
        return com.gigongibus.hungrycows.phys.Burning.near(this.level(), o, FIRE_RADIUS) != null;
    }

    // ===================== ВОРОЖА КОРОВА =====================

    public void cancelCharge() {
        charging = false;
    }

    // Викликається з FearGoal щотіку для ворожого гравця.
    // true = корова зайнята атакою (не тікає), false = тікає як зазвичай.
    public boolean hostileBehavior(Player player) {
        int t = trustOf(player);
        if (charging && this.tickCount - chargeStartTick > CowTrust.CHARGE_TIMEOUT_TICKS) {
            charging = false;
            nextChargeTick = this.tickCount + chargeInterval(t);
        }
        if (!charging) {
            boolean ready = t <= CowTrust.MIN || this.tickCount >= nextChargeTick;
            double range = CowTrust.CHARGE_RANGE;
            if (!ready || this.distanceToSqr(player) > range * range || !this.hasLineOfSight(player)) {
                return false;
            }
            charging = true;
            chargeStartTick = this.tickCount;
        }

        if (this.tickCount % 5 == 0 || this.getNavigation().isDone()) {
            this.getNavigation().moveTo(player, 1.5);
        }

        double reach = CowTrust.ATTACK_REACH;
        if (this.distanceToSqr(player) < reach * reach
                && this.tickCount - lastAttackTick >= CowTrust.ATTACK_COOLDOWN_TICKS) {
            attackPlayer(player, CowTrust.ATTACK_DAMAGE);
            lastAttackTick = this.tickCount;
            if (t > CowTrust.MIN) {          // при -100 переслідує далі, інакше відскакує
                charging = false;
                nextChargeTick = this.tickCount + chargeInterval(t);
            }
        }
        return true;
    }

    private void attackPlayer(Player player, float damage) {
        if (hidden(player)) return;   // невидимого не б'є (Fij)
        // у творчому режимі й на «Мирній» складності удар не проходить, тоді й не відкидаємо
        // ген «сила удару»: ±30%; бик — удвічі сильніше
        damage = (float) (damage * gene(CowGenes.Gene.KICK_STRENGTH) * (isBull() ? BULL_DAMAGE : 1.0));
        if (!player.hurt(this.damageSources().mobAttack(this), damage)) return;
        player.knockback(CowTrust.ATTACK_KNOCKBACK * (isBull() ? BULL_KNOCKBACK : 1.0), this.getX() - player.getX(), this.getZ() - player.getZ());
        player.hurtMarked = true;
        this.playSound(SoundEvents.COW_HURT, 1.0F, 0.8F);
        tell("Корова вдарила " + player.getName().getString());
    }

    // ===================== ЗАХИСТ ТЕЛЯТИ =====================

    // Гравець ударив теля: мати (завжди) та інші дорослі поруч (з шансом) б'ють його 7 секунд
    private void callForHelp(Player player) {
        HungryCow mother = family.findMother();
        if (mother != null && mother.distanceToSqr(this) <= CowFamily.MOTHER_RANGE * CowFamily.MOTHER_RANGE) {
            mother.startDefending(player, CowTrust.ATTACK_DAMAGE * MOTHER_DAMAGE_MULTIPLIER,
                    DEFEND_TRUST_MOTHER, "вдарив її теля");
        }
        for (HungryCow other : this.level().getEntitiesOfClass(HungryCow.class,
                this.getBoundingBox().inflate(DEFEND_RADIUS),
                c -> c != this && c != mother && c.isAlive() && !c.isBaby())) {
            if (this.getRandom().nextFloat() < other.defendChance()) {
                other.startDefending(player, CowTrust.ATTACK_DAMAGE, DEFEND_TRUST_OTHERS, "вдарив теля");
            }
        }
    }

    public void startDefending(Player player, float damage, int trustPenalty, String reason) {
        if (player.isSpectator()) return;   // у творчому режимі теж нападають (удар не пройде), щоб було видно в тестах
        boolean already = defendTarget == player && this.tickCount < defendUntil;
        defendTarget = player;
        defendUntil = this.tickCount + DEFEND_TICKS;
        defendDamage = damage;
        if (!already) {
            addTrust(player, -trustPenalty, reason, false);
            experience(Experience.DEFENDED_CALF, 0);
            tell(family.name + " захищає теля від " + player.getName().getString());
        }
    }

    // кого зараз б'є, захищаючи теля (null, якщо нікого)
    public Player defendTarget() {
        if (defendTarget == null || !defendTarget.isAlive() || this.tickCount >= defendUntil || hidden(defendTarget)) return null;
        return defendTarget;
    }

    // викликається з DefendCalfGoal щотіку
    public void defendTick(Player player) {
        if (this.tickCount % 5 == 0 || this.getNavigation().isDone()) {
            this.getNavigation().moveTo(player, 1.5);
        }
        this.getLookControl().setLookAt(player, 30.0F, 30.0F);
        double reach = CowTrust.ATTACK_REACH;
        if (this.distanceToSqr(player) < reach * reach
                && this.tickCount - lastAttackTick >= CowTrust.ATTACK_COOLDOWN_TICKS) {
            attackPlayer(player, defendDamage);
            lastAttackTick = this.tickCount;
        }
    }

    // 7 секунд минуло: корова тікає
    public void stopDefending() {
        defendTarget = null;
        defendUntil = 0;
        fear = Math.max(fear, FEAR_AFTER_DEFEND);
        this.getNavigation().stop();
    }

    // ===================== ДРУГ КОРОВИ =====================

    // Корова з довірою 200 дає гравцям поруч ефект «Друг корови»
    private void giveFriendEffect() {
        if (this.isBaby()) return;
        for (Player p : this.level().players()) {
            if (hidden(p) || this.distanceToSqr(p) > FRIEND_EFFECT_RANGE * FRIEND_EFFECT_RANGE) continue;
            if (trustOf(p) >= CowTrust.BOND_FROM) {
                p.addEffect(new MobEffectInstance(ModEffects.COW_FRIEND.get(), FRIEND_EFFECT_TICKS, 0, false, true, true));
            }
        }
    }

    // ===================== МОЛОКО =====================

    // ПКМ відром: молоко дає лише самка після пологів
    private void tryMilk(Player player, InteractionHand hand, ItemStack stack) {
        if (this.isBaby() || !repro.isFemale()) {
            tell(family.name + " не дає молока: " + (this.isBaby() ? "це теля" : "це бик"));
            return;
        }
        if (!milk.isLactating()) {
            tell(family.name + " ще не має молока: воно з'являється лише після пологів");
            return;
        }
        boolean friend = player.hasEffect(ModEffects.COW_FRIEND.get());
        int cost = friend ? CowMilk.FRIEND_BUCKET_COST : CowMilk.BUCKET_COST;
        if (!milk.take(cost)) {
            tell("У " + family.name + " замало молока: " + milk.amount() + " з " + cost + " потрібних");
            return;
        }
        player.playSound(SoundEvents.COW_MILK, 1.0F, 1.0F);
        ItemStack result = ItemUtils.createFilledResult(stack, player, QualityMilkBucketItem.create(milk.quality()));
        player.setItemInHand(hand, result);
        tell("Подоєно " + family.name + ": якість " + milk.quality().letter + ", лишилось " + milk.amount());
    }

    /** Доїти з анімацією (справжній гравець, корова дійна) — інакше по-старому одразу */
    private boolean milkSlowly(Player player) {
        return player instanceof net.minecraft.server.level.ServerPlayer sp && !(sp instanceof net.minecraftforge.common.util.FakePlayer)
                && sp.connection != null && !this.isBaby() && repro.isFemale() && milk.isLactating();
    }

    // ПКМ порожньою кружкою: молоко тієї ж якості; бере чверть відра (MUG_MILK_COST)
    private void tryMilkMug(Player player, ItemStack stack) {
        if (this.isBaby() || !repro.isFemale() || !milk.isLactating()) return;
        if (!milk.take(CowMilk.MUG_COST)) return;
        player.playSound(SoundEvents.COW_MILK, 1.0F, 1.2F);
        com.gigongibus.hungrycows.carve.MugItem.fillMilk(stack, milk.quality());
    }

    // ПКМ по теляті відром молока: теля наїдається; сирота вважає гравця матір'ю
    private void feedCalfMilk(Player player, InteractionHand hand, ItemStack stack) {
        hunger = Math.max(0, hunger - CALF_BUCKET_FOOD);
        thirst = Math.max(0, thirst - DRINK_AMOUNT);   // молоко — і їжа, і питво
        this.playSound(SoundEvents.GENERIC_DRINK, 1.0F, 1.0F);
        player.setItemInHand(hand, ItemUtils.createFilledResult(stack, player, new ItemStack(Items.BUCKET)));
        if (family.isOrphan()) {
            family.adoptByPlayer(player);
        } else {
            tell(player.getName().getString() + " напоїв(ла) теля " + family.name);
        }
    }

    /** Колесо дій: напоїти водою з відра чи кружки (стільки спраги знімає) */
    public void drinkWaterPortion(int amount) {
        thirst = Math.max(0, thirst - amount);
        this.playSound(SoundEvents.GENERIC_DRINK, 1.0F, 1.0F);
        CowWheel.drinkFx(this, false);
    }

    /** Колесо дій: напоїти теля молоком — частка відра (0…1); сирота вважає гравця матір'ю */
    public void drinkMilkPortion(Player player, double share) {
        hunger = Math.max(0, hunger - (int) Math.round(CALF_BUCKET_FOOD * share));
        thirst = Math.max(0, thirst - (int) Math.round(DRINK_AMOUNT * share));
        this.playSound(SoundEvents.GENERIC_DRINK, 1.0F, 1.0F);
        CowWheel.drinkFx(this, true);
        if (family.isOrphan()) family.adoptByPlayer(player);
    }

    // Гравець стоїть ззаду корови (і близько)
    private int lastAssistHint = -1000;

    private boolean isBehind(Player player) {
        double dx = player.getX() - this.getX();
        double dz = player.getZ() - this.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        if (dist > CowReproduction.ASSIST_REACH || dist < 1.0E-4) return dist < 1.0E-4;
        float yaw = this.yBodyRot * ((float) Math.PI / 180F);
        double fx = -Math.sin(yaw);   // куди дивиться корова
        double fz = Math.cos(yaw);
        double dot = (dx * fx + dz * fz) / dist;
        return dot < CowReproduction.ASSIST_BEHIND_DOT;
    }

    // Теля росте 100 ігрових діб (ванільно 1 доба); тестовий перемикач CowCycle.TIME_SPEED прискорює
    @Override
    public void setBaby(boolean baby) {
        this.setAge(baby ? -CALF_GROW_TICKS : 0);
        if (!this.level().isClientSide) updateGrowth();
    }

    // Теля виросло.
    // Ванільний AgeableMob.setAge() викликає цей метод лише коли вік переходить через межу «теля/доросла»
    // (з від'ємного в ≥ 0 або навпаки), і вже ПІСЛЯ оновлення isBaby(). Пауза після розмноження
    // (вік 6000 → 0) межу не перетинає, тож для дорослих він не спрацьовує.
    @Override
    protected void ageBoundaryReached() {
        super.ageBoundaryReached();
        if (!this.level().isClientSide && !this.isBaby()) {
            family.onGrownUp();
        }
    }

    // ===================== ГОДУВАННЯ =====================

    // Годування з руки (ПКМ предметом із таблиці CowFood)
    @Override
    public InteractionResult mobInteract(Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        Item item = stack.getItem();
        boolean server = !this.level().isClientSide;
        if (server && hand == InteractionHand.MAIN_HAND) infection.touchedBy(player);   // ящур на руках гравця
        if (stack.is(ModItems.AMETHYST_LOUPE.get())) {                                  // лупа: що видно на тій частині тіла
            if (server) CowInspect.useLoupe(this, player);
            return InteractionResult.sidedSuccess(this.level().isClientSide);
        }

        // книга «Корововедення»: ПКМ по корові відкриває сторінки про неї
        // палиця налагодження: що корова зараз вирішила і з якими шансами (над хотбаром)
        if (stack.is(ModItems.BRAIN_STICK.get())) {
            if (server) player.displayClientMessage(Component.literal(brain.debugLine()), true);
            return InteractionResult.sidedSuccess(this.level().isClientSide);
        }
        if (stack.is(ModItems.COW_BOOK.get())) {
            if (player instanceof net.minecraft.server.level.ServerPlayer serverPlayer) CowBook.open(serverPlayer, this);
            return InteractionResult.sidedSuccess(this.level().isClientSide);
        }
        // «Корововед»: ПКМ по тій самій корові — оновити знімок; по іншій — підказка
        if (stack.is(ModItems.COW_READER.get())) {
            if (server) CowReaderItem.refresh(stack, this, player);
            return InteractionResult.sidedSuccess(this.level().isClientSide);
        }
        // голка: уколоти корову — голка з її кров'ю (урону немає; корова лякається, довіра трохи падає)
        if (stack.is(ModItems.NEEDLE.get())) {
            if (server) player.setItemInHand(hand, BloodNeedleItem.prick(this, player));
            return InteractionResult.sidedSuccess(this.level().isClientSide);
        }
        // відро води: охолодити перегріту корову (без тями — приходить до тями); відро стає порожнім
        if (stack.is(Items.WATER_BUCKET) && (heat.heat > 0 || isUnconsciousVisual())) {
            if (server) {
                boolean rescued = heat.pourWater();
                player.setItemInHand(hand, net.minecraft.world.item.ItemUtils.createFilledResult(stack, player, new ItemStack(Items.BUCKET)));
                this.playSound(net.minecraft.sounds.SoundEvents.BUCKET_EMPTY, 1.0F, 1.0F);
                if (this.level() instanceof net.minecraft.server.level.ServerLevel sl) {
                    sl.sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH, getX(), getY() + getBbHeight(), getZ(), 30, 0.4, 0.3, 0.4, 0.1);
                }
                if (rescued) addTrust(player, CowHeat.RESCUE_TRUST, "облив водою від спеки", false);
                tell(family.name + ": облили водою, перегрівання " + Math.round(heat.heat));
            }
            return InteractionResult.sidedSuccess(this.level().isClientSide);
        }
        // пологи: присісти ззаду й тримати ПКМ порожньою рукою = допомогти
        if (repro.inLabor() && player.isShiftKeyDown() && stack.isEmpty()) {
            if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
            if (server) {
                if (isBehind(player)) {
                    repro.assistTick(player);
                } else if (this.tickCount - lastAssistHint > 40) {
                    lastAssistHint = this.tickCount;
                    player.sendSystemMessage(Component.literal("Щоб допомогти з пологами, підійди ззаду"));
                }
            }
            return InteractionResult.sidedSuccess(this.level().isClientSide);
        }
        // дотик (етап 5): присісти + ПКМ порожньою рукою — погладити (не під час пологів — там допомога, вище)
        // Fij (09.12): тепер відкриває КОЛЕСО ДІЙ (де погладити, оглянути) — `CowWheel`
        if (player.isShiftKeyDown() && stack.isEmpty()) {
            if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
            if (server && player instanceof net.minecraft.server.level.ServerPlayer sp) CowWheel.open(this, sp);
            return InteractionResult.sidedSuccess(this.level().isClientSide);
        }
        // доїння: замість ванільного молока для будь-якої корови
        if (stack.is(Items.BUCKET)) {
            // Fij (21.12): доїти — це час (сідає, доїть, встає) — одне відро; несправжній гравець (тести) — одразу, як було
            if (server && milkSlowly(player)) CowMilking.start(this, (net.minecraft.server.level.ServerPlayer) player, CowWheel.bucketCap(player));
            else if (server) tryMilk(player, hand, stack);
            return InteractionResult.sidedSuccess(this.level().isClientSide);
        }
        // доїння в порожню дерев'яну кружку (ремесло, Fij «щоб можна було наливати»): менше молока, ніж на відро
        if (stack.is(com.gigongibus.hungrycows.carve.Carving.MUG.get()) && com.gigongibus.hungrycows.carve.MugItem.drink(stack).isEmpty()) {
            if (server && milkSlowly(player)) CowMilking.start(this, (net.minecraft.server.level.ServerPlayer) player, CowMilk.MUG_COST);
            else if (server) tryMilkMug(player, stack);
            return InteractionResult.sidedSuccess(this.level().isClientSide);
        }
        // теля п'є молоко з відра
        if (this.isBaby() && (stack.is(Items.MILK_BUCKET) || stack.is(ModItems.QUALITY_MILK_BUCKET.get()))) {
            if (server) feedCalfMilk(player, hand, stack);
            return InteractionResult.sidedSuccess(this.level().isClientSide);
        }

        if (CowFood.get(item) == null) {
            return super.mobInteract(player, hand);
        }
        if (server) feedFromHand(player, stack);
        return InteractionResult.sidedSuccess(this.level().isClientSide);
    }

    /** Годувати предметом із руки чи з колеса дій (сервер): та сама логіка, що ПКМ їжею. Стос зменшується на 1, якщо з'їла */
    public boolean feedFromHand(Player player, ItemStack stack) {
        Item item = stack.getItem();
        CowFood food = CowFood.get(item);
        if (food == null) return false;
        // теля, поки мале, п'є лише молоко
        if (this.isBaby()) {
            tell("Теля " + family.name + " п'є лише молоко");
            CowWheel.refuseFx(this, player);
            return false;
        }
        if (choking) return false;                   // подавлена корова нічого не бере
        // після цієї їжі їй уже ставало погано: не бере
        if (memory.avoids(item)) {
            tell(family.name + " відвертається: пам'ятає, що від цього було погано");
            CowWheel.refuseFx(this, player);
            return false;
        }
        // смак: зовсім несмачне не бере, якщо не дуже голодна
        if (taste.refuses(item)) {
            tell(family.name + " нюхає й відвертається: не смакує");
            CowWheel.refuseFx(this, player);
            return false;
        }
        // ласощі (що дають довіру) беруться завжди, іншу безпечну їжу сита здорова корова відкидає
        boolean treat = CowTrust.feedGain(item) > 0;
        boolean refuses = hunger == 0 && food.isSafe() && this.getHealth() >= this.getMaxHealth() && !treat;
        if (!refuses) {
            eatFood(food, item);
            rewardPlayer(player, item, food);
            if (!player.getAbilities().instabuild) stack.shrink(1);
            this.playSound(ModSounds.BITE.get(), 1.0F, 1.0F);
            CowWheel.eatFx(this, new ItemStack(item));
            return true;
        }
        CowWheel.refuseFx(this, player);             // сита: нюхає й відвертається (Fij: «не видно, що сталось»)
        return false;
    }

    // чи діє зараз власний урон від їжі (токсин або повільна смерть)
    public boolean toxinActive() {
        return toxinLeft > 0 || dyingLeft > 0;
    }

    // Тривалість отруєння з урахуванням гена «стійкість до отрути»
    private int poisonTicks(int seconds) {
        return Math.max(20, (int) Math.round(seconds * 20 * genes.inverse(CowGenes.Gene.POISON_RESIST)));
    }

    // Їжа з таблиці CowFood: з руки гравця або з землі
    // Сіно мода: поживність і ефекти за стадією й станом (таблиця Fij у CowHayBlock)
    public void eatHay(net.minecraft.world.level.block.state.BlockState s) {
        infection.atSharedSpot(false);                      // ящур: спільне сіно
        onAte();
        CowHayBlock.Cond c = s.getValue(CowHayBlock.COND);
        hunger = Math.max(0, hunger - (int) Math.round(CowHayBlock.nutrition(s) * gene(CowGenes.Gene.GRASS_DIGEST)));
        milk.recordDiet(Items.HAY_BLOCK);
        chem.onEat();
        memory.rememberMeal(Items.HAY_BLOCK);   // для смаку й відрази це «сіно»
        switch (c) {
            case SLIGHTLY_DIRTY -> addEffect(new MobEffectInstance(MobEffects.HUNGER, CowHayBlock.HUNGER_SLIGHT_SECONDS * 20));
            case VERY_DIRTY -> addEffect(new MobEffectInstance(MobEffects.HUNGER, CowHayBlock.HUNGER_VERY_SECONDS * 20));
            case MOLD -> addEffect(new MobEffectInstance(MobEffects.POISON, CowHayBlock.POISON_MOLD_SECONDS * 20));
            case MOLD_DIRT -> {
                addEffect(new MobEffectInstance(MobEffects.POISON, CowHayBlock.POISON_MOLD_SECONDS * 20));
                addEffect(new MobEffectInstance(MobEffects.HUNGER, CowHayBlock.HUNGER_MOLD_DIRT_SECONDS * 20));
            }
            default -> { }
        }
        if (c.rotten()) addEffect(new MobEffectInstance(MobEffects.WITHER, CowHayBlock.WITHER_ROTTEN_SECONDS * 20));
        if (c == CowHayBlock.Cond.STAR_FUNGUS) {
            chem.onTasty(CowHayBlock.STAR_FUNGUS_TASTY);   // смачно, трохи менше за вогняний гриб (Fij)
            starEaten = Math.min(STAR_MAX, starEaten + 1);
            this.entityData.set(DATA_GLOW, starEaten);
            tell(family.name + " з'їла зірочник: світиться (" + starGlowLevel() + ") і приманює злих мобів");
        }
        if (c == CowHayBlock.Cond.FIRE_FUNGUS) {
            addEffect(new MobEffectInstance(ModEffects.MUSHROOM_RAGE.get(), MUSHROOM_RAGE_SECONDS * 20));
            rageCenter = this.blockPosition();
            chem.onTasty(CowHayBlock.FIRE_FUNGUS_TASTY + FUNGUS_CRAVE_TASTY * fungusEaten);   // смачно (Fij), і чим далі, тим смачніше
            fungusEaten = Math.min(FUNGUS_CRAVE_MAX, fungusEaten + 1);   // тяга росте
            tell(family.name + " з'їла вогняний гриб: грибна лють!");
        }
        tell(family.name + " з'їла сіно (" + CowHayBlock.describe(s.getValue(CowHayBlock.STAGE).id, c.id, null) + ")");
    }

    public void eatFood(CowFood food, Item item) {
        onAte();
        // лічильники скидаються раз на ігрову добу
        long day = this.level().getDayTime() / 24000L;
        if (day != foodDay) {
            foodDay = day;
            foodCounts = new CompoundTag();
        }
        // смак: незнайому гірку лише пробує — маленький шматок (менше насичує, отрута коротша)
        boolean bite = taste.onlyTries(item);
        if (bite) tell(family.name + " обережно пробує незнайоме гірке: " + item.getDescription().getString());
        String key = food.group != null ? food.group : ForgeRegistries.ITEMS.getKey(item).toString();
        int count = foodCounts.getInt(key) + 1;
        foodCounts.putInt(key, count);

        // овочі й фрукти насичують більше чи менше за геном
        String dietGroup = CowMilk.dietGroup(item);
        int foodHunger = ("veg".equals(dietGroup) || "fruit".equals(dietGroup))
                ? (int) Math.round(food.hunger * gene(CowGenes.Gene.PRODUCE_DIGEST)) : food.hunger;
        if (bite) foodHunger = (int) Math.round(foodHunger * CowTaste.BITE);
        hunger = Math.max(0, hunger - foodHunger);
        milk.recordDiet(item);
        chem.onEat();
        memory.rememberMeal(item);
        if (food.heal > 0) {
            this.heal(food.heal);
        }
        if (food.regenSeconds > 0) {
            this.addEffect(new MobEffectInstance(MobEffects.REGENERATION, food.regenSeconds * 20));
        }
        if (food.firstRegenSeconds > 0 && count == 1) {
            this.addEffect(new MobEffectInstance(MobEffects.REGENERATION, food.firstRegenSeconds * 20));
        }
        if (food.poisonSeconds > 0) {
            this.addEffect(new MobEffectInstance(MobEffects.POISON, poisonTicks((int) Math.round(food.poisonSeconds * (bite ? 0.5 : 1)))));
        }
        if (food.limitFrom > 0 && count >= food.limitFrom) {
            this.addEffect(new MobEffectInstance(MobEffects.POISON, poisonTicks(food.limitPoisonSeconds)));
        }
        if (food.slowFrom > 0 && count >= food.slowFrom) {
            this.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, food.slowSeconds * 20));
            memory.blameDirect(item, CowMemory.SLOW_BLAME, "від цього стала важкою");
        }
        if (food.dyingFrom > 0 && count >= food.dyingFrom) {
            dyingLeft = food.dyingSeconds;
            memory.blameDirect(item, CowMemory.DYING_BLAME, "від цього їй дуже погано");
        }
        if (food.selfDamage > 0) {
            this.hurt(this.damageSources().cactus(), food.selfDamage);
            memory.blameDirect(item, CowMemory.THORN_BLAME, "вкололась");
        }
        if (food.toxinSeconds > 0) {
            toxinLeft = Math.max(1, (int) Math.round(food.toxinSeconds * (bite ? 0.5 : 1) * genes.inverse(CowGenes.Gene.POISON_RESIST)));
            toxinDamage = food.toxinDamage;
        }
        if (food.chokeChance > 0) {
            float chance = CHOKE_TEST_CHANCE > 0
                    ? CHOKE_TEST_CHANCE
                    : Math.min(1.0F, food.chokeChance * CHOKE_MULTIPLIER);
            chance = (float) Math.min(1.0, chance * gene(CowGenes.Gene.CHOKE_RISK));
            if (this.getRandom().nextFloat() < chance) {
                startChoking();
                memory.blameDirect(item, CowMemory.CHOKE_BLAME, "подавилась");
            }
        }
    }

    // ===================== РОЗМНОЖЕННЯ =====================

    // Пшениця більше не розмножує: розмножує лише блок кавуна й гарбуз (див. mobInteract)
    @Override
    public boolean isFood(ItemStack stack) {
        return false;
    }

    // Теля теж буде нашою коровою (інакше народжується ванільна)
    @Override
    public Cow getBreedOffspring(ServerLevel level, AgeableMob otherParent) {
        return ModEntities.HUNGRY_COW.get().create(level);
    }

    // Розмножуються лише корови різної статі, і не вагітні
    @Override
    public boolean canMate(Animal other) {
        return other instanceof HungryCow mate && super.canMate(other) && repro.canMateWith(mate);
    }

    // Вагітна корова не може знову увійти в режим розмноження
    @Override
    public boolean canFallInLove() {
        return false;   // ванільного розмноження немає: лише цикл тічки (CowCycle, MateGoal)
    }

    // Замість миттєвого теляти: після 15 секунд разом корова вагітніє (див. CowReproduction)
    @Override
    public void spawnChildFromBreeding(ServerLevel level, Animal partner) {
        if (partner instanceof HungryCow other) {
            repro.onBreeding(other);
        }
    }

    // ===================== СТРАХ =====================

    /**
     * НЕВИДИМИЙ ГРАВЕЦЬ (Fij, 29.11: «хай корови не реагують і не чіпають гравця в невидимості, але чують, коли він біжить»):
     * гравець-глядач або з ефектом невидимості — корова його не бачить, не чує носом, не боїться, не б'є, не звикає й не радіє йому;
     * чує лише кроки, коли він біжить (`CowHearing`, `SleepGoal` — повертає голову / прокидається).
     */
    public static boolean hidden(net.minecraft.world.entity.Entity e) {
        return e instanceof Player p && (p.isSpectator() || p.hasEffect(MobEffects.INVISIBILITY));
    }

    // Хто лякає корову
    public boolean isScary(LivingEntity e) {
        if (e instanceof Player p) {
            if (p.isSpectator() || p.hasEffect(MobEffects.INVISIBILITY)) return false;
            // друг не страшний — хіба що біжить або щойно вдарив (стрибки не рахуються: гравець стрибає постійно)
            if (trustOf(p) >= CowTrust.FRIEND_FROM) {
                boolean justHit = p.getUUID().equals(lastHitBy) && this.tickCount - lastPlayerHitTick < FRIEND_HIT_SCARY_TICKS;
                return p.isSprinting() || justHit;
            }
            return true;
        }
        return e instanceof Zombie
                || e instanceof AbstractSkeleton
                || e instanceof Spider
                || e instanceof Creeper
                || e instanceof EnderMan
                || e instanceof Villager
                || e instanceof HungryCow hc && hc != this && hc.raging();   // корова в грибній люті
    }

    // Хто лякає корову найбільше в радіусі range (або null).
    // Ворожий гравець (довіра < 0) у межах кидка важливіший за будь-кого,
    // інакше зомбі поруч заважав би корові напасти на кривдника.
    public LivingEntity findScary(double range) {
        LivingEntity best = null;
        double bestDist = range * range;
        Player enemy = null;
        double enemyDist = CowTrust.CHARGE_RANGE * CowTrust.CHARGE_RANGE;
        for (LivingEntity e : this.level().getEntitiesOfClass(
                LivingEntity.class, this.getBoundingBox().inflate(range), e -> isScary(e) && (vision.canSee(e)
                        || inbreeding.blind && e == smell.scaryEntity && this.tickCount - smell.scaryTick < 100))) {   // лише те, що бачить (сліпа — що чує носом)
            double d = this.distanceToSqr(e);
            if (d < bestDist) {
                bestDist = d;
                best = e;
            }
            if (e instanceof Player p && d < enemyDist && trustOf(p) < 0) {
                enemyDist = d;
                enemy = p;
            }
        }
        if (enemy != null) return enemy;
        // тривога від стада: пам'ятає, від кого тікали інші, навіть якщо він далі
        if (alarmThreat != null && this.tickCount < alarmUntil && alarmThreat.isAlive() && isScary(alarmThreat)
                && this.distanceToSqr(alarmThreat) < ALARM_MEMORY_RANGE * ALARM_MEMORY_RANGE) {
            return alarmThreat;
        }
        return best;
    }

    // Скільки страху за секунду дають усі, хто поруч (береться найбільше)
    // де був кожен гравець секунду тому (щоб знати, чи він стоїть на місці); не зберігається
    private final java.util.Map<UUID, Vec3> lastPlayerPos = new java.util.HashMap<>();
    private final java.util.Set<UUID> stillPlayers = new java.util.HashSet<>();
    private final java.util.Map<UUID, Double> approachBy = new java.util.HashMap<>(); // на скільки блоків наблизився за секунду

    private void updatePlayerStillness() {
        stillPlayers.clear();
        approachBy.clear();
        java.util.Map<UUID, Vec3> now = new java.util.HashMap<>();
        Vec3 me = this.position();
        for (Player p : this.level().players()) {
            if (this.distanceToSqr(p) > 16 * 16) continue;
            Vec3 pos = p.position();
            Vec3 before = lastPlayerPos.get(p.getUUID());
            if (before != null) {
                if (before.distanceToSqr(pos) < STILL_MOVE * STILL_MOVE) stillPlayers.add(p.getUUID());
                double closer = before.distanceTo(me) - pos.distanceTo(me);
                if (closer > 0) approachBy.put(p.getUUID(), closer);
            }
            now.put(p.getUUID(), pos);
        }
        lastPlayerPos.clear();
        lastPlayerPos.putAll(now);
    }

    private int fearGainNearby() {
        updatePlayerStillness();
        int max = 0;
        for (LivingEntity e : this.level().getEntitiesOfClass(
                LivingEntity.class, this.getBoundingBox().inflate(10.0), e -> isScary(e) && (vision.canSee(e)
                        || inbreeding.blind && e == smell.scaryEntity && this.tickCount - smell.scaryTick < 100))) {   // лише те, що бачить (сліпа — що чує носом)
            // ворожого гравця корова помічає з 10 блоків, решту з 6
            double range = (e instanceof Player p && trustOf(p) < 0) ? 10.0 : 6.0;
            if (this.distanceToSqr(e) < range * range) {
                max = Math.max(max, fearFrom(e));
            }
        }
        return max;
    }

    private int fearFrom(LivingEntity e) {
        if (e instanceof Player player) {
            int f = fearFromPlayer(player);
            // з ефектом «Друг корови» корови бояться вдвічі менше
            return player.hasEffect(ModEffects.COW_FRIEND.get()) ? f / 2 : f;
        }
        if (e instanceof HungryCow) return (int) RAGE_FEAR;   // корова в люті
        return 10;
    }

    // Страх від гравця залежить від того, що він робить і яка довіра
    private int fearFromPlayer(Player player) {
        int t = trustOf(player);
        boolean running = player.isSprinting();
        boolean jumping = !player.onGround() && !player.getAbilities().flying;
        boolean still = stillPlayers.contains(player.getUUID());
        // 0 на краю радіуса, 1 біля самої корови
        double close = Math.max(0.0, Math.min(1.0, (FEAR_RANGE - Math.sqrt(this.distanceToSqr(player))) / FEAR_RANGE));

        double gain;
        if (running) {
            gain = FEAR_RUNNING * close;
        } else if (jumping) {
            gain = FEAR_JUMPING * close;
        } else if (still) {
            gain = FEAR_STILL;
        } else {
            gain = FEAR_WALKING * close;
        }
        // кожен крок до корови: що ближче, то страшніше
        double closer = approachBy.getOrDefault(player.getUUID(), 0.0);
        gain += closer * (FEAR_PER_BLOCK + FEAR_PER_BLOCK_CLOSE * close);
        if (player.isCrouching()) gain *= FEAR_CROUCH_FACTOR;
        if (isDisguised(player)) gain *= FEAR_PUMPKIN_FACTOR;
        else gain *= memory.habituationFactor(player);   // звикла до цього гравця — боїться менше
        if (sleeping) gain *= SLEEP_FEAR;                 // спить — гірше помічає дрібниці
        int base = (int) Math.round(gain);

        if (t < 0) {
            return Math.max(base, CowTrust.HOSTILE_MIN_FEAR);   // ворожа корова завжди насторожена
        }
        if (t == 0) {
            return base;
        }
        // друг: від ходьби й крадіжки не лякається, від бігу й стрибків менше й менше
        if (!running && !jumping) {
            return 0;
        }
        return Math.round(base * CowTrust.fearMultiplier(t));
    }

    // ===================== БИКИ І «БИЙ АБО ТІКАЙ» (ідея 12) =====================

    // Бійка биків (BullFightGoal): з ким б'ється й до якого тіку; переможений тікає від переможця
    public HungryCow fightRival = null;
    public int fightStart = 0;           // тік, коли почалась бійка (спершу бики готуються — анімація)
    public boolean fightDeadly = false;   // серйозна бійка — до смерті (5%)
    public int fightUntil = 0;
    public HungryCow retreatFrom = null;
    public int retreatUntil = 0;

    public boolean retreating() {
        return retreatFrom != null && retreatFrom.isAlive() && this.tickCount < retreatUntil;
    }

    // Дорослий бик
    public boolean isBull() {
        return !repro.isFemale() && !this.isBaby();
    }

    // Шанс напасти на загрозу замість утечі: бик 80%, корова 40%, ± риси; теля, друг, крипер, ендермен — 0
    public double fightChance(LivingEntity threat) {
        if (this.isBaby() || threat == null || hidden(threat)) return 0;
        if (threat instanceof HungryCow) return 0;   // корову в грибній люті лише бояться (Fij), не б'ються з нею
        if (threat instanceof Creeper || threat instanceof EnderMan || threat instanceof net.minecraft.world.entity.npc.Villager) return 0;
        if (threat instanceof Player p && (trustOf(p) >= CowTrust.FRIEND_FROM || p.isCreative() || p.isSpectator())) return 0;
        // на гравця — лише якщо він щойно (10 с) бив цю корову; просто підійшов — тікає, як раніше
        if (threat instanceof Player p && !(p.getUUID().equals(lastHitBy) && this.tickCount - lastPlayerHitTick < FIGHT_PLAYER_HIT_TICKS)) return 0;
        if (this.getHealth() <= this.getMaxHealth() * FIGHT_HEALTH_MIN) return 0;
        double c = isBull() ? FIGHT_CHANCE_BULL : FIGHT_CHANCE_COW;
        c += FIGHT_AGGRESSION * (character.fraction(Trait.AGGRESSION) - 0.5);
        c += FIGHT_BRAVERY * (character.fraction(Trait.BRAVERY) - 0.5);
        c -= FIGHT_FEARFULNESS * (character.fraction(Trait.FEARFULNESS) - 0.5);
        return Math.max(FIGHT_MIN, Math.min(FIGHT_MAX, c));
    }

    // Удар лобом (по зомбі, скелету, павуку, гравцю): сила за геном, бик удвічі сильніше й відкидає далі
    /** Блок під ногами (підлога): сіно, камінь… */
    public BlockPos floorPos() {
        return this.getBlockPosBelowThatAffectsMyMovement();
    }

    public float ramDamage() {
        return (float) (CowTrust.ATTACK_DAMAGE * gene(CowGenes.Gene.KICK_STRENGTH) * (isBull() ? BULL_DAMAGE : 1.0));
    }

    public void ram(LivingEntity target) {
        if (hidden(target)) return;   // невидимого не б'є (Fij)
        float damage = ramDamage();
        this.lookAt(target, 30F, 30F);
        this.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
        if (!target.hurt(this.damageSources().mobAttack(this), damage)) return;
        target.knockback(CowTrust.ATTACK_KNOCKBACK * (isBull() ? BULL_KNOCKBACK : 1.0), this.getX() - target.getX(), this.getZ() - target.getZ());
        if (target instanceof Player) target.hurtMarked = true;
        this.playSound(SoundEvents.COW_HURT, 1.0F, isBull() ? 0.6F : 0.9F);
    }

    // Бик на 15% швидший (міняється, лише коли змінилось, — бик виріс)
    private static final UUID BULL_SPEED_ID = UUID.fromString("3c2b1a09-8f7e-4d6c-9b5a-4f3e2d1c0b9a");
    private static final UUID PAIN_SPEED_ID = UUID.fromString("5d6e7f80-9a1b-4c2d-8e3f-4a5b6c7d8e9f");
    public static final double LIMP_FROM = 30;    // відчутий біль понад 30 — кульгає ...
    public static final double LIMP_MAX = 0.25;   // ... до −25% швидкості при болю 100
    private double painSlow = 0;

    // Етап 7: болить — кульгає (повільніша); ендорфіни приглушують біль, тож під час утечі не кульгає
    private void updatePainSpeed() {
        double felt = chem.feltPain();
        double slow = felt > LIMP_FROM ? LIMP_MAX * (felt - LIMP_FROM) / (100 - LIMP_FROM) : 0;
        if (Math.abs(slow - painSlow) < 0.01) return;
        painSlow = slow;
        var inst = this.getAttribute(Attributes.MOVEMENT_SPEED);
        if (inst == null) return;
        inst.removeModifier(PAIN_SPEED_ID);
        if (slow > 0) inst.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(PAIN_SPEED_ID, "Pain limp", -slow,
                net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.MULTIPLY_TOTAL));
    }

    public boolean limping() {
        return painSlow > 0.03;
    }
    private boolean bullSpeedApplied = false;

    private void updateBullSpeed() {
        boolean bull = isBull();
        if (bull == bullSpeedApplied) return;
        var inst = this.getAttribute(Attributes.MOVEMENT_SPEED);
        if (inst == null) return;
        inst.removeModifier(BULL_SPEED_ID);
        if (bull) inst.addTransientModifier(new AttributeModifier(BULL_SPEED_ID, "Bull speed", BULL_SPEED, AttributeModifier.Operation.MULTIPLY_BASE));
        bullSpeedApplied = bull;
    }

    // ===================== ЗІТКНЕННЯ КОРІВ =====================

    private int lastBumpTick = -1000;

    // Гра штовхає тварин, що торкаються; тут дізнаємося, що ця корова врізалась в іншу
    @Override
    protected void doPush(Entity entity) {
        super.doPush(entity);
        if (!this.level().isClientSide && entity instanceof HungryCow other) bumpInto(other);
    }

    private void bumpInto(HungryCow other) {
        if (this.isBaby() || other.isBaby() || other.sleeping || other.heat.unconscious) return;
        double dx = other.getX() - this.getX(), dz = other.getZ() - this.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-3) return;
        double toward = (this.getDeltaMovement().x * dx + this.getDeltaMovement().z * dz) / len;
        if (toward < BUMP_SPEED) return;                              // не вона йшла на ту
        if (this.tickCount - lastBumpTick < BUMP_COOLDOWN) return;
        lastBumpTick = this.tickCount;
        if (this.getRandom().nextDouble() < KICK_COW_CHANCE) other.kickCow(this);
    }

    // Хвицнути корову, що в неї врізалась
    public void kickCow(HungryCow target) {
        target.touch.addBond(this, -10);   // пам'ять про корів: хвицнула — ворогом трохи більше
        float damage = (float) (KICK_COW_DAMAGE * gene(CowGenes.Gene.KICK_STRENGTH) * (isBull() ? BULL_DAMAGE : 1.0));
        this.lookAt(target, 30F, 30F);
        if (!target.hurt(this.damageSources().mobAttack(this), damage)) return;
        target.knockback(KICK_COW_KNOCKBACK, this.getX() - target.getX(), this.getZ() - target.getZ());
        this.playSound(SoundEvents.COW_HURT, 1.0F, 1.2F);
        tell(family.name + " хвицнула " + target.family.name + ", бо та в неї врізалась");
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        boolean result = super.hurt(source, amount);
        if (result && !this.level().isClientSide) {
            ragdollFromHurt(source, amount);
            com.gigongibus.hungrycows.wounds.Wounds.onHurt(this, source, amount);   // вибух — може відірвати частини (Fij)
            // колючки (троянда, ягідний кущ, кактус) — місце погане, обходитиме
            if (source.is(net.minecraft.world.damagesource.DamageTypes.CACTUS) || source.is(net.minecraft.world.damagesource.DamageTypes.SWEET_BERRY_BUSH)) touch.onThorns();
            chem.onHurt(amount);   // біль і адреналін від будь-якого урону
            // нюх: кров пахне тривогою 1 хв — коли хтось поранив або сильний удар (не голод і не спрага)
            if (source.getEntity() != null || amount >= CowSmell.BLOOD_DAMAGE) CowSmell.addBlood(this.level(), this.position(), this.getUUID());
            if (source.getEntity() != null && !(source.getEntity() instanceof HungryCow)) {
                // спогад: удар від гравця — «вдарили», від моба — «напали»
                episodes.remember(source.getEntity() instanceof Player ? CowEpisodes.Kind.HIT : CowEpisodes.Kind.ATTACK,
                        source.getEntity() instanceof Player pl ? pl.getName().getString() : CowSmell.keyOf(source.getEntity()));
                if (source.getEntity() instanceof Player pl) psyche.onStrongHit(pl, amount);
                smell.learn(source.getEntity(), CowSmell.LEARN_HURT);
                hearing.onBad();   // звуки перед ударом стають неприємними
            }
        }
        Entity attacker = source.getEntity();
        if (result && !this.level().isClientSide && attacker != null) {
            // пам'ять місця: тут ударили (окрім удару, що рятує подавлену корову)
            // (хвицання сусідки — не «погане місце»)
            if (!(attacker instanceof Player && choking) && !(attacker instanceof HungryCow)) memory.addPlace(this.blockPosition(), CowMemory.PLACE_HURT);
            if (attacker instanceof Player player) {
                lastPlayerHitTick = this.tickCount;
                lastHitBy = player.getUUID();
                if (!choking) memory.familiarityHit(player, CowMemory.HABIT_LOSS_HIT);
                if (this.isBaby()) {
                    callForHelp(player);
                }
                if (choking) {
                    // удар гравця рятує подавлену корову: без штрафу довіри, страх невеликий
                    stopChoking();
                    fear = Math.min(100, fear + CURE_FEAR);
                } else {
                    int before = trustOf(player);
                    addTrust(player, -CowTrust.HIT_PENALTY, "удар", true);
                    fear = Math.min(100, fear + painFear(CowTrust.hitFear(before)));
                    experience(Experience.HIT_BY_PLAYER, HIT_EXPERIENCE_COOLDOWN);
                    if (!player.isSpectator() && !player.hasEffect(MobEffects.INVISIBILITY)) {
                        for (HungryCow w : witnesses()) {
                            if (w.hasLineOfSight(player)) {
                                w.experience(Experience.SAW_PLAYER_HIT_COW, SAW_HIT_EXPERIENCE_COOLDOWN);
                                w.receiveAlarm(player, ALARM_HIT_FEAR);   // бачила удар — лякається й тікає
                            }
                        }
                    }
                }
            } else if (attacker instanceof HungryCow) {
                fear = Math.min(100, fear + painFear(KICK_FEAR));   // хвицнула сусідка — злякалась трохи
            } else {
                // страх лише від ударів істот, а не від голоду чи отрути
                fear = Math.min(100, fear + painFear(50));
            }
        }
        return result;
    }

    // діагностика: пише в чат, від чого померла корова; інші корови можуть бачити вбивство
    @Override
    public void die(DamageSource source) {
        if (!this.level().isClientSide) {
            if (RAGDOLL_ON_DEATH) { if (ragdollPhase != 1) collapse(); }   // обм'якає й падає тілом
            else if (ragdoll != null || ragdollPhase != 0) {   // загинула, лежачи тілом (вибух) — далі звичайна смерть
                ragdoll = null; ragdollPhase = 0; ragdollFrozen = null; keepTuck = false;
                syncRagdoll();
            }
            CowSmell.addBlood(this.level(), this.position(), this.getUUID());   // мертва корова пахне тривогою
            Component msg = Component.literal("Корова померла від: " + source.getMsgId()
                    + " | голод " + hunger + " | втома " + fatigue + " | страх " + fear);
            if (DEBUG_MESSAGES) this.level().players().forEach(p -> p.sendSystemMessage(msg));
            Entity killerEntity = source.getEntity();
            if (killerEntity instanceof Player killer) {
                punishWitnesses(killer);
            }
            // хто бачив цю смерть, отримує досвід; телята цієї корови — окремий, сильніший
            for (HungryCow w : witnesses()) {
                if (isMotherOf(w)) {
                    w.experience(killerEntity instanceof Player ? Experience.MOTHER_KILLED_BY_PLAYER : Experience.MOTHER_DIED, 0);
                } else if (killerEntity instanceof Player p && !p.isSpectator() && !p.hasEffect(MobEffects.INVISIBILITY)) {
                    w.experience(Experience.SAW_PLAYER_KILL, 0);
                } else if (killerEntity instanceof Zombie) {
                    w.experience(Experience.SAW_ZOMBIE_KILL, 0);
                }
            }
            // телята цієї корови поруч сумують на місці смерті
            if (!this.isBaby()) {
                double mr = CowFamily.MOTHER_RANGE;
                for (HungryCow calf : this.level().getEntitiesOfClass(HungryCow.class, this.getBoundingBox().inflate(mr),
                        c -> isMotherOf(c) && c.distanceToSqr(this) <= mr * mr)) {
                    calf.family.onMotherDied(this.blockPosition());
                }
            }
            if (this.isBaby()) {
                HungryCow mother = family.findMother();
                if (mother != null) {
                    mother.milk.onCalfDied();
                    mother.bond.onCalfDied(this);   // прощання й «щойно втратила» (чуже теля приймає охочіше)
                    mother.episodes.remember(CowEpisodes.Kind.CALF_DEATH, family.name);   // дуже сильний спогад
                }
            }
            // подруги поруч (дружба 20+) запам'ятовують смерть подруги
            for (HungryCow f : this.level().getEntitiesOfClass(HungryCow.class, this.getBoundingBox().inflate(32),
                    c -> c != this && c.isAlive() && c.touch.bond(this) >= 20 && !isMotherOf(c))) {
                f.episodes.remember(CowEpisodes.Kind.FRIEND_DEATH, family.name);
            }
        }
        super.die(source);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("Missing", missing());
        tag.putInt("Bleed", bleedTicks);
        tag.putDouble("Colostrum", colostrum);
        super.addAdditionalSaveData(tag);
        tag.putInt("Hunger", hunger);
        tag.putInt("Thirst", thirst);
        tag.putInt("Fatigue", fatigue);
        tag.putInt("Fear", fear);
        tag.putBoolean("Choking", choking);
        tag.put("FoodCounts", foodCounts);
        tag.putLong("FoodDay", foodDay);
        tag.putInt("ToxinLeft", toxinLeft);
        if (rageCenter != null) tag.putLong("RageCenter", rageCenter.asLong());
        tag.putInt("FeverLeft", feverLeft);
        tag.putInt("FungusEaten", fungusEaten);
        tag.putInt("StarEaten", starEaten);
        if (lightPos != null) tag.putLong("StarLight", lightPos.asLong());
        tag.putFloat("ToxinDamage", toxinDamage);
        tag.putInt("DyingLeft", dyingLeft);
        tag.put("Trust", trust.save());
        repro.save(tag);
        milk.save(tag);
        family.save(tag);
        bond.save(tag);
        character.save(tag);
        genes.save(tag);
        cycle.save(tag);
        chem.save(tag);
        brain.save(tag);
        memory.save(tag);
        smell.save(tag);
        hearing.save(tag);
        taste.save(tag);
        touch.save(tag);
        episodes.save(tag);
        psyche.save(tag);
        home.save(tag);
        sleep.save(tag);
        heat.save(tag);
        inbreeding.save(tag);
        tag.putFloat("CoatBoost", coatBoost);
        aging.save(tag);
        disease.save(tag);
        infection.save(tag);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        setMissing(tag.getInt("Missing"));
        bleedTicks = tag.getInt("Bleed");
        colostrum = tag.contains("Colostrum") ? tag.getDouble("Colostrum") : 1.0;
        updateGrowth();
        setBleeding(bleedTicks > 0);
        updateLegSpeed();
        hunger = tag.getInt("Hunger");
        thirst = tag.getInt("Thirst");
        fatigue = tag.getInt("Fatigue");
        fear = tag.getInt("Fear");
        choking = tag.getBoolean("Choking");
        foodCounts = tag.getCompound("FoodCounts");
        foodDay = tag.contains("FoodDay") ? tag.getLong("FoodDay") : -1;
        rageCenter = tag.contains("RageCenter") ? BlockPos.of(tag.getLong("RageCenter")) : null;
        feverLeft = tag.getInt("FeverLeft");
        fungusEaten = tag.getInt("FungusEaten");
        starEaten = tag.getInt("StarEaten");
        lightPos = tag.contains("StarLight") ? BlockPos.of(tag.getLong("StarLight")) : null;   // прибере, коли переставлятиме
        this.entityData.set(DATA_GLOW, starEaten);
        toxinLeft = tag.getInt("ToxinLeft");
        toxinDamage = tag.getFloat("ToxinDamage");
        dyingLeft = tag.getInt("DyingLeft");
        trust.load(tag.getList("Trust", Tag.TAG_COMPOUND));
        repro.load(tag);   // спершу стать, від неї залежить ім'я старої корови
        milk.load(tag);
        family.load(tag);
        bond.load(tag);
        genes.load(tag);       // перед character: гени характеру беруться звідси
        cycle.load(tag);
        character.load(tag);
        chem.load(tag);
        brain.load(tag);
        memory.load(tag);
        smell.load(tag);
        hearing.load(tag);
        taste.load(tag);
        touch.load(tag);
        episodes.load(tag);
        psyche.load(tag);
        home.load(tag);
        sleep.load(tag);
        heat.load(tag);
        inbreeding.load(tag);
        coatBoost = tag.contains("CoatBoost") ? tag.getFloat("CoatBoost") : -1;
        aging.load(tag);
        disease.load(tag);
        infection.load(tag);
        setUnconsciousVisual(heat.unconscious);
        onGenesChanged();
        refreshBullModel();
    }
}
