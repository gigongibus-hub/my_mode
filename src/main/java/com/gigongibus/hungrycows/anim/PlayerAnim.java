package com.gigongibus.hungrycows.anim;

/**
 * АНІМАЦІЇ ГРАВЦЯ (Fij, 21.12: свої анімації з Blockbench — доїння й рубання). Що зараз робить гравець; сервер і гра гравця
 * знають ті самі назви. Самі рухи — у `assets/hungrycows/player_animations/*.json` (файли Fij без змін), малює `client/PlayerAnims`.
 */
public enum PlayerAnim {
    NONE,
    MILK_SIT,          // сідає навпочіпки біля вимені (milk_sit, 2,5 с)
    MILK,              // доїть — руки по черзі (milk, по колу)
    MILK_STAND,        // встає (milk_stand, 3 с)
    CHOP_LOG_CHARGE,   // замах над колодою, поки наповнюється шкала (chop_log, 0…0,5 с)
    CHOP_LOG_STRIKE,   // удар униз (chop_log, 0,5…1 с)
    CHOP_TREE_CHARGE,  // замах збоку на стовбур (chop_tree, 0…0,5 с)
    CHOP_TREE_STRIKE,  // удар збоку (chop_tree, 0,5…1 с)
    SAND,              // шліфує держак пемзою (sand, туди й назад; файл Fij, 26.12)
    SAND_SIT,          // те саме, але держак лежав на землі: сів, держак воткнутий у землю (`SandPose`)
    MILK_CANCEL;       // лише гравець → сервер: «досить, встаю»

    public boolean milking() {
        return this == MILK_SIT || this == MILK || this == MILK_STAND;
    }

    public boolean sand() {
        return this == SAND || this == SAND_SIT;
    }

    public boolean chop() {
        return this == CHOP_LOG_CHARGE || this == CHOP_LOG_STRIKE || this == CHOP_TREE_CHARGE || this == CHOP_TREE_STRIKE;
    }
}
