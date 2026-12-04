package com.gigongibus.hungrycows;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.entity.PartEntity;

/**
 * ЧАСТИНА ТІЛА КОРОВИ ДЛЯ КЛІКІВ І УДАРІВ (Fij, 28.11, крок 1 «своєї рамки»). Рамка корови — квадрат посередині, а голова й зад
 * виступають за нього; раніше клік чи удар у морду проходив крізь корову. Тепер голова й зад — невидимі коробки, що повертаються
 * разом із тілом (як частини дракона). Клік (годувати, повідець, лупа, гладити) і удар у них — те саме, що в саму корову.
 * Пересування, зіткнення з блоками й пошук шляху — як були (квадрат).
 */
public class CowPart extends PartEntity<HungryCow> {
    public final String name;
    private EntityDimensions size;

    public CowPart(HungryCow cow, String name, float width, float height) {
        super(cow);
        this.name = name;
        this.size = EntityDimensions.scalable(width, height);
        this.refreshDimensions();
    }

    /** Змінити розмір (ген розміру, теля виросло, корова → бик) */
    void resize(float width, float height) {
        if (size.width == width && size.height == height) return;
        size = EntityDimensions.scalable(width, height);
        refreshDimensions();
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        return size == null ? super.getDimensions(pose) : size;
    }

    @Override
    public boolean isPickable() {
        return getParent().isPickable();
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return !this.isInvulnerableTo(source) && getParent().hurt(source, amount);
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        return getParent().interact(player, hand);
    }

    @Override
    public boolean is(Entity entity) {
        return this == entity || getParent() == entity;
    }

    @Override
    public ItemStack getPickResult() {
        return getParent().getPickResult();
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    protected void defineSynchedData() {}

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {}

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {}
}
