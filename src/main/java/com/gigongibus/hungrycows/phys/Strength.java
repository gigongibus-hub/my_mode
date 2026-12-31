package com.gigongibus.hungrycows.phys;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * СПРАВЖНЯ МІЦНІСТЬ МАТЕРІАЛІВ (Fij, 31.12: «перевір, як би це було в реальному світі, з усіма можливими матеріалами»): скільки МПа тримає СТІНА з цього
 * матеріалу — разом зі швами, тож менше, ніж суцільний зразок (граніт ~150 МПа, а мур із нього ~15). Це округлені типові значення з будівництва;
 * чого в житті немає (Незер, Край) — за найближчим схожим. Міцність гри не годиться: у ній дошки, бруківка й цегла однакові.
 */
final class Strength {
    // ================= ТАБЛИЦЯ ЧИСЕЛ, МПа (шукає перший рядок, що є в назві блока; тому точніші назви — вище) =================
    private static final Object[] WALLS = {
        // м'яке
        "wool", 0.05, "carpet", 0.05, "hay", 0.1, "bed", 0.3, "sponge", 0.05, "honeycomb", 0.1, "honey", 0.05, "slime", 0.05, "kelp_block", 0.1, "target", 0.1, "moss_block", 0.05, "moss_carpet", 0.05,
        "froglight", 0.3, "shroomlight", 0.3, "wart_block", 0.3, "melon", 0.2, "pumpkin", 0.2, "jack_o", 0.2, "mushroom_block", 0.3, "mushroom_stem", 0.4, "cactus", 0.3, "coral", 1.0, "sculk", 0.3,
        // земля (глинобитна стіна, дерен, мішки з піском)
        "mud_brick", 1.5, "packed_mud", 1.2, "muddy_mangrove", 0.5, "mud", 0.2, "clay", 0.3, "dirt", 0.3, "grass_block", 0.3, "podzol", 0.3, "mycelium", 0.3, "farmland", 0.3, "soul_s", 0.2, "nylium", 1.5,
        "concrete_powder", 0.2, "gravel", 0.2, "sandstone", 4.0, "sand", 0.2, "snow", 0.2, "blue_ice", 3.0, "packed_ice", 2.0, "ice", 1.0,
        // крихке
        "glass", 0.4, "sea_lantern", 1.0, "lantern", 0.3, "glowstone", 0.8, "redstone_lamp", 0.8, "beacon", 1.0, "amethyst", 2.0,
        // дерево: суцільна колода міцніша за дошки; тверді породи — за м'які
        "bamboo_block", 1.5, "bamboo", 0.7, "spruce", 0.9, "birch", 1.2, "jungle", 1.0, "cherry", 1.1, "acacia", 1.5, "mangrove", 1.5,
        "dark_oak", 1.3, "oak", 1.2, "crimson", 1.2, "warped", 1.2, "bookshel", 0.6, "chest", 0.6, "barrel", 0.8, "crafting", 1.2, "scaffolding", 0.3, "ladder", 0.3,
        // цегла й мур; пристрої — бруківка, порожня всередині
        "furnace", 2.5, "smoker", 1.5, "dispenser", 2.5, "dropper", 2.5, "observer", 2.5, "piston", 2.0, "enchanting", 20.0,
        "deepslate", 22.0, "cracked_nether_brick", 6.0, "nether_brick", 9.0, "quartz_brick", 18.0, "end_stone_brick", 9.0, "end_stone", 6.0, "prismarine_brick", 11.0, "prismarine", 9.0,
        "cracked_stone_brick", 8.0, "mossy_stone_brick", 10.0, "infested", 8.0, "chiseled_stone_brick", 12.0, "stone_brick", 12.0, "brick", 8.0, "terracotta", 6.0, "concrete", 28.0,
        // камінь: бруківка — рваний камінь на слабкому розчині, тесаний — куди міцніший
        "mossy_cobble", 2.5, "cobble", 3.0, "gilded_blackstone", 14.0, "cracked_polished_blackstone", 12.0, "polished_blackstone", 18.0, "blackstone", 15.0, "basalt", 18.0, "granite", 15.0, "diorite", 14.0, "andesite", 15.0,
        "tuff", 4.0, "calcite", 5.0, "dripstone", 4.0, "purpur", 8.0, "chorus", 0.3, "quartz", 16.0, "bone", 8.0, "netherrack", 2.0, "magma", 3.0, "smooth_stone", 14.0, "crying_obsidian", 60.0, "obsidian", 70.0,
        "coal", 5.0, "lapis", 8.0, "redstone_block", 5.0, "emerald", 60.0, "diamond", 150.0, "raw_", 10.0, "ancient_debris", 60.0, "lodestone", 20.0, "respawn_anchor", 60.0, "stone", 13.0,
    };
    static final double LOGS = 2;                    // суцільна колода — у стільки разів міцніша за дошки тієї ж породи
    static final double ORE = 13, ORE_DEEP = 22, ORE_NETHER = 2;   // руда — за каменем навколо неї, а не за тим, що всередині
    static final double THIN_METAL = 40;             // ґрати, залізні двері, казан: гнеться й рветься (суцільний блок металу — ні, НІКОЛИ)
    static final double THIN = 0.5;                  // тонке — займає менше половини блока
    // чужі блоки з незнайомою назвою — за міцністю гри
    static final double OTHER_WOOD = 0.6, OTHER_STONE = 6, OTHER = 0.3;

    private static final Map<Block, Double> KNOWN = new ConcurrentHashMap<>();

    private Strength() {}

    /** МПа; −1 — не ламається (суцільний метал) */
    static double of(BlockState s, BlockGetter level, BlockPos pos) {
        SoundType t = s.getSoundType();
        boolean metal = t == SoundType.METAL || t == SoundType.COPPER || t == SoundType.NETHERITE_BLOCK || t == SoundType.ANVIL;
        String name = BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
        if (name.contains("spawner")) return THIN_METAL;             // клітка, а не брила
        if (metal && !name.contains("lantern") && !hasStone(name)) return s.getBlock() instanceof AnvilBlock || volume(s, level, pos) >= THIN ? -1 : THIN_METAL;
        return KNOWN.computeIfAbsent(s.getBlock(), b -> look(s, name, s.getDestroySpeed(level, pos)));
    }

    /** Гра дає «металевий» звук і коштовному камінню */
    private static boolean hasStone(String name) { return name.contains("diamond") || name.contains("emerald") || name.contains("redstone") || name.contains("beacon"); }

    private static double look(BlockState s, String name, double hard) {
        boolean log = s.is(BlockTags.LOGS);
        if (name.endsWith("_ore")) return name.contains("deepslate") ? ORE_DEEP : name.contains("nether") ? ORE_NETHER : ORE;
        for (int i = 0; i < WALLS.length; i += 2) {
            if (name.contains((String) WALLS[i])) return (Double) WALLS[i + 1] * (log ? LOGS : 1);
        }
        if (log) return OTHER_WOOD * hard * LOGS;
        if (s.is(BlockTags.MINEABLE_WITH_AXE)) return Math.max(0.3, OTHER_WOOD * hard);
        return s.is(BlockTags.MINEABLE_WITH_PICKAXE) ? Math.max(1, OTHER_STONE * hard) : OTHER;
    }

    /** Яку частку блока займає тверде */
    static double volume(BlockState s, BlockGetter level, BlockPos pos) {
        double v = 0;
        for (var b : s.getCollisionShape(level, pos).toAabbs()) v += b.getXsize() * b.getYsize() * b.getZsize();
        return Math.min(1, v);
    }
}
