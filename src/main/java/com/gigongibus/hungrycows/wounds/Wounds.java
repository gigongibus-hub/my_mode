package com.gigongibus.hungrycows.wounds;

import com.gigongibus.hungrycows.CowSmell;
import com.gigongibus.hungrycows.HungryCow;
import com.gigongibus.hungrycows.HungryCowsMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.RegistryObject;
import org.joml.Vector3f;

/**
 * РАНИ ВІД ВИБУХУ (Fij, 29.11: «від динаміту хай відриває частини тіла і звідти хай їде кров»; відповіді: ноги, голова, хвіст і вуха;
 * жива може лишитись на 3 ногах; кров — бризки, плями на землі, частини лежать на землі, корови лякаються).
 * Вибух (урон від 4) кожну частину відриває з шансом за силою удару; відірване зникає з моделі (`HungryCow.missing`, бит на частину)
 * і летить предметом від вибуху: нога — сира (як яловичина, смажиться), голова → 3 кістки, хвіст → шкіра, 4 вуха → шкіра.
 * Кров: бризки з рани, плями (`BloodStainBlock`) довкола й під раною, запах крові (корови поруч лякаються, `CowSmell.addBlood`).
 * Без голови — гине. Без ноги — кровить хвилину (−½ серця раз на 15 с; дуже поранена може загинути), потім живе на 3 ногах (повільно).
 */
public final class Wounds {
    // ================= ТАБЛИЦЯ ЧИСЕЛ =================
    public static final float MIN_BLAST = 4F;           // вибух з уроном від 4 (2 серця) може відірвати частину
    public static final double LEG_PER_DAMAGE = 0.03, LEG_MAX = 0.5;     // нога: 3% за одиницю урону, не більше 50% (кожна)
    public static final double HEAD_PER_DAMAGE = 0.02, HEAD_MAX = 0.4;   // голова: 2% за одиницю, до 40% — лише від урону 12+
    public static final float HEAD_FROM = 12F;
    public static final double TAIL_PER_DAMAGE = 0.04, TAIL_MAX = 0.6;   // хвіст
    public static final double EAR_PER_DAMAGE = 0.03, EAR_MAX = 0.5;     // кожне вухо
    public static final int BLEED_TICKS = 1200;          // кровить 1 хв після того, як відірвало ногу / хвіст
    public static final int BLEED_HURT_EVERY = 300;      // жива — −½ серця раз на 15 с, поки кровить (разом 2 серця: дуже поранена
    public static final float BLEED_DAMAGE = 1F;         // може не вижити, легше поранена — живе далі на 3 ногах)
    public static final int STAIN_EVERY = 30;            // поки кровить — пляма під раною раз на 1,5 с
    public static final int SPLATS_ON_BLAST = 5;         // від вибуху — до 5 плям довкола
    public static final double LEG_SLOW = 0.55;          // без ноги — на 55% повільніша (дві — 80%)
    public static final double PART_FLY = 0.45, PART_UP = 0.35;   // відірване летить від вибуху, бл./тік
    public static final Vector3f BLOOD = new Vector3f(0.45F, 0.02F, 0.02F);

    // частини: біти в `HungryCow.missing`
    public static final int LEG0 = 1, HEAD = 1 << 4, TAIL = 1 << 5, EAR_L = 1 << 6, EAR_R = 1 << 7;

    private Wounds() {}

    // ---------------------------------------------------------------- реєстрація
    public static final RegistryObject<Block> BLOOD_STAIN = HungryCowsMod.BLOCKS.register("blood_stain", () ->
            new BloodStainBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_RED).noCollission().instabreak().noOcclusion()
                    .sound(SoundType.SLIME_BLOCK).replaceable().pushReaction(PushReaction.DESTROY)));
    public static final RegistryObject<Item> BLOOD_STAIN_ITEM = HungryCowsMod.ITEMS.register("blood_stain", () ->
            new BlockItem(BLOOD_STAIN.get(), new Item.Properties()));
    public static final RegistryObject<Item> COW_LEG = HungryCowsMod.ITEMS.register("cow_leg", () ->
            new Item(new Item.Properties().food(new FoodProperties.Builder().nutrition(3).saturationMod(0.3F).meat().build())));
    public static final RegistryObject<Item> COW_HEAD = HungryCowsMod.ITEMS.register("cow_head", () -> new Item(new Item.Properties().stacksTo(16)));
    public static final RegistryObject<Item> COW_TAIL = HungryCowsMod.ITEMS.register("cow_tail", () -> new Item(new Item.Properties()));
    public static final RegistryObject<Item> COW_EAR = HungryCowsMod.ITEMS.register("cow_ear", () -> new Item(new Item.Properties()));

    public static final RegistryObject<net.minecraft.world.entity.EntityType<SeveredPartEntity>> SEVERED_PART =
            com.gigongibus.hungrycows.ModEntities.ENTITIES.register("severed_part", () ->
                    net.minecraft.world.entity.EntityType.Builder.<SeveredPartEntity>of(SeveredPartEntity::new, net.minecraft.world.entity.MobCategory.MISC)
                            .sized(0.35F, 0.3F).clientTrackingRange(8).updateInterval(1).build("severed_part"));

    /** Крапля крові з рани (гравцю; `client/BloodDripParticle`) */
    public static final RegistryObject<net.minecraft.core.particles.SimpleParticleType> BLOOD_DRIP =
            com.gigongibus.hungrycows.glue.Glue.PARTICLES.register("blood_drip", () -> new net.minecraft.core.particles.SimpleParticleType(false));

    public static void init() {
    }

    // ---------------------------------------------------------------- вибух

    /** З `HungryCow.hurt` (після урону): вибух — може відірвати частини */
    public static void onHurt(HungryCow cow, DamageSource source, float amount) {
        if (!source.is(DamageTypeTags.IS_EXPLOSION) || amount < MIN_BLAST || !(cow.level() instanceof ServerLevel level)) return;
        Vec3 from = source.getSourcePosition() != null ? source.getSourcePosition() : cow.position().add(0, -1, 0);
        var r = cow.getRandom();
        int lost = 0;
        for (int i = 0; i < 4; i++)
            if ((cow.missing() & (LEG0 << i)) == 0 && r.nextDouble() < Math.min(LEG_MAX, LEG_PER_DAMAGE * amount)) lost |= LEG0 << i;
        if (amount >= HEAD_FROM && (cow.missing() & HEAD) == 0 && r.nextDouble() < Math.min(HEAD_MAX, HEAD_PER_DAMAGE * amount)) lost |= HEAD;
        if ((cow.missing() & TAIL) == 0 && r.nextDouble() < Math.min(TAIL_MAX, TAIL_PER_DAMAGE * amount)) lost |= TAIL;
        if ((cow.missing() & EAR_L) == 0 && r.nextDouble() < Math.min(EAR_MAX, EAR_PER_DAMAGE * amount)) lost |= EAR_L;
        if ((cow.missing() & EAR_R) == 0 && r.nextDouble() < Math.min(EAR_MAX, EAR_PER_DAMAGE * amount)) lost |= EAR_R;
        if (lost == 0) return;
        sever(cow, lost, from);
    }

    /** Відірвати частини (біти lost): зникають з моделі, летять предметами, кров */
    public static void sever(HungryCow cow, int lost, Vec3 from) {
        if (!(cow.level() instanceof ServerLevel level)) return;
        lost &= ~cow.missing();
        if (lost == 0) return;
        cow.setMissing(cow.missing() | lost);
        var r = cow.getRandom();
        for (int bit = 0; bit < 8; bit++) {
            if ((lost & (1 << bit)) == 0) continue;
            Vec3 at = partPos(cow, 1 << bit);
            Vec3 away = at.subtract(from);
            away = new Vec3(away.x, 0, away.z);
            away = (away.lengthSqr() < 1e-4 ? new Vec3(r.nextGaussian(), 0, r.nextGaussian()) : away).normalize();
            Vec3 v = away.scale(PART_FLY * (0.6 + r.nextDouble() * 0.8)).add(0, PART_UP * (0.6 + r.nextDouble() * 0.8), 0);
            // справжній шматок моделі (Fij: «3D, і пропадає не разом з тілом»), а не значок предмета
            SeveredPartEntity e = SeveredPartEntity.of(level, 1 << bit, cow.bullModel(), cow.coatMix(), (float) cow.modelScalePublic(),
                    cow.missing() & ~lost, cow.yBodyRot, at, v);
            // наступного тіку: той самий вибух знищив би щойно викинуту частину (з 18 відірваних лишалось 2)
            level.getServer().tell(new net.minecraft.server.TickTask(level.getServer().getTickCount() + 1, () -> level.addFreshEntity(e)));
            burst(level, at, 25);
        }
        if ((lost & (HEAD | TAIL | 0xF)) != 0) { cow.bleedTicks = Math.max(cow.bleedTicks, BLEED_TICKS); cow.setBleeding(true); }
        for (int i = 0; i < SPLATS_ON_BLAST; i++)
            BloodStainBlock.splat(level, BlockPos.containing(cow.position().add(r.nextGaussian() * 1.2, 0.2, r.nextGaussian() * 1.2)), r);
        for (int i = 0; i < 3; i++) CowSmell.addBlood(level, cow.position(), cow.getUUID());   // запах крові — корови поруч лякаються
        level.playSound(null, cow.getX(), cow.getY(), cow.getZ(), SoundEvents.SLIME_SQUISH, SoundSource.NEUTRAL, 1.0F, 0.6F);
        if ((lost & HEAD) != 0 && cow.isAlive()) cow.hurt(cow.damageSources().genericKill(), Float.MAX_VALUE);   // без голови не живуть
        cow.updateLegSpeed();
    }

    /** Де частина на тілі зараз (приблизно, за поворотом корови) */
    public static Vec3 partPos(HungryCow cow, int part) {
        double s = cow.sizeScale() * (cow.bullModel() ? 1.1 : 1.0) * (cow.isBaby() ? 0.5 : 1);
        double yr = Math.toRadians(cow.yBodyRot);
        Vec3 f = new Vec3(-Math.sin(yr), 0, Math.cos(yr)), right = new Vec3(-f.z, 0, f.x);
        Vec3 c = cow.position();
        if (part == HEAD) return c.add(f.scale(1.1 * s)).add(0, 1.1 * s, 0);
        if (part == TAIL) return c.add(f.scale(-0.9 * s)).add(0, 1.2 * s, 0);
        if (part == EAR_L || part == EAR_R) return c.add(f.scale(1.0 * s)).add(right.scale((part == EAR_R ? 0.3 : -0.3) * s)).add(0, 1.4 * s, 0);
        int i = Integer.numberOfTrailingZeros(part);
        return c.add(f.scale((i < 2 ? 0.8 : -0.7) * s)).add(right.scale((i % 2 == 0 ? 0.35 : -0.35) * s)).add(0, 0.3 * s, 0);
    }

    private static void burst(ServerLevel level, Vec3 at, int n) {
        level.sendParticles(new DustParticleOptions(BLOOD, 1.4F), at.x, at.y, at.z, n, 0.25, 0.25, 0.25, 0.05);
    }

    /** Щотіку (сервер): поки кровить — краплі з ран, плями, запах; жива слабне */
    public static void tick(HungryCow cow) {
        if (cow.bleedTicks <= 0 || !(cow.level() instanceof ServerLevel level)) return;
        cow.bleedTicks--;
        cow.setBleeding(cow.bleedTicks > 0);
        int m = cow.missing();
        // краплі з самої рани малює гра гравця (`client/WoundLayer` — точно з того місця на моделі, і коли лежить тілом)
        if (cow.tickCount % STAIN_EVERY == 0) {
            BloodStainBlock.splat(level, cow.blockPosition(), cow.getRandom());
            CowSmell.addBlood(level, cow.position(), cow.getUUID());
        }
        if (cow.isAlive() && cow.bleedTicks % BLEED_HURT_EVERY == 0) cow.hurt(cow.damageSources().generic(), BLEED_DAMAGE);
    }

    /** Скільки ніг немає */
    public static int legsMissing(int missing) {
        return Integer.bitCount(missing & 0xF);
    }
}
