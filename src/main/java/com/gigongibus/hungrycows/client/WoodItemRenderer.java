package com.gigongibus.hungrycows.client;

import com.gigongibus.hungrycows.chop.Vessel;
import com.gigongibus.hungrycows.chop.WoodBundleItem;
import com.gigongibus.hungrycows.chop.WoodPiece;
import com.gigongibus.hungrycows.chop.WoodPieceItem;
import com.gigongibus.hungrycows.chop.WoodPileBlockEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;

import java.util.List;

/**
 * Відрубки й в'язанка дров — об'ємні в руці, інвентарі й на землі (Fij, 23.12): той самий брусок, що лежить у купі, —
 * свого розміру, з корою, розколом і торцями. Положення й розмір — `display` у models/item/wood_piece.json, wood_bundle.json.
 */
public class WoodItemRenderer extends BlockEntityWithoutLevelRenderer {
    public static final float GUI_GAP = 0.4F;     // щілина між шматками в'язанки в інвентарі (пікс. з кожного боку)

    public static final float HANDLE_ICON = 2F;   // держак в інвентарі — у стільки разів товщий, ніж насправді

    private static WoodItemRenderer instance;

    /** Для `Item.initializeClient` (лише гра гравця) */
    public static final IClientItemExtensions EXTENSION = new IClientItemExtensions() {
        @Override
        public BlockEntityWithoutLevelRenderer getCustomRenderer() {
            if (instance == null) instance = new WoodItemRenderer();
            return instance;
        }
    };

    private WoodItemRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext ctx, PoseStack pose, MultiBufferSource buf, int light, int overlay) {
        boolean bundle = stack.getItem() instanceof WoodBundleItem;
        List<WoodPiece> all = bundle ? WoodBundleItem.pieces(stack) : List.of(WoodPieceItem.piece(stack));
        var liquid = Vessel.liquid(stack);
        boolean vessel = !bundle && (liquid != null || Vessel.product(all.get(0)));
        if (vessel) all = List.of(Vessel.upright(all.get(0)));      // посудину тримаєш отвором догори, і видно, що в ній
        float[] mn = { 16, 16, 16 }, mx = { 0, 0, 0 };
        for (WoodPiece w : all) {
            int[] a = { w.x, w.y, w.z }, s = { w.sx, w.sy, w.sz };
            for (int k = 0; k < 3; k++) { mn[k] = Math.min(mn[k], a[k]); mx[k] = Math.max(mx[k], a[k] + s[k]); }
        }
        pose.pushPose();                                    // середина шматка — середина предмета
        pose.translate(0.5 - (mn[0] + mx[0]) / 32, 0.5 - (mn[1] + mx[1]) / 32, 0.5 - (mn[2] + mx[2]) / 32);
        // без «запеченого» затінення: світло на предметах гра рахує сама; чорні лінії — лише на в'язанці й не в інвентарі:
        // лінія завжди тієї ж товщини на екрані, тож маленький значок від них був майже чорний
        boolean gui = ctx == ItemDisplayContext.GUI;
        float rise = bundle ? 0 : GardenRenderer.rise(all.get(0));
        if (gui && rise > 0) {                              // з квіткою вищий — значок менший, щоб влізло все
            float k = Math.min(1, 18 / (all.get(0).sy + rise)), cx = (mn[0] + mx[0]) / 32, cy = (mn[1] + mx[1]) / 32, cz = (mn[2] + mx[2]) / 32;
            pose.translate(cx, cy, cz);
            pose.scale(k, k, k);
            pose.translate(-cx, -cy - rise / 32, -cz);
        }
        if (gui && !bundle && com.gigongibus.hungrycows.axe.HandAxe.isHandle(all.get(0))) {   // держак в 1 піксель у клітинці ледь видно — товщий
            pose.translate((mn[0] + mx[0]) / 32, (mn[1] + mx[1]) / 32, (mn[2] + mx[2]) / 32);
            pose.scale(HANDLE_ICON, 1, HANDLE_ICON);
            pose.translate(-(mn[0] + mx[0]) / 32, -(mn[1] + mx[1]) / 32, -(mn[2] + mx[2]) / 32);
        }
        if (bundle && gui) {                                // в інвентарі в'язанки шматки видно за щілинами
            var vc = buf.getBuffer(net.minecraft.client.renderer.RenderType.entityCutoutNoCull(net.minecraft.world.inventory.InventoryMenu.BLOCK_ATLAS));
            for (WoodPiece w : all) {
                float cx = (w.x + w.sx / 2F) / 16, cy = (w.y + w.sy / 2F) / 16, cz = (w.z + w.sz / 2F) / 16;
                pose.pushPose();
                pose.translate(cx, cy, cz);
                pose.scale(1 - 2 * GUI_GAP / w.sx, 1 - 2 * GUI_GAP / w.sy, 1 - 2 * GUI_GAP / w.sz);
                pose.translate(-cx, -cy, -cz);
                WoodPileRenderer.drawPiece(w, vc, pose.last(), light, false);
                pose.popPose();
            }
            WoodPileRenderer.drawStrings(all, WoodPileBlockEntity.STRINGS_TO_TIE, pose, buf, light);
        } else WoodPileRenderer.drawPile(all, bundle ? WoodPileBlockEntity.STRINGS_TO_TIE : 0, pose, buf, light, false, bundle);
        if (!bundle) GardenRenderer.draw(all.get(0), pose, buf, light, null, null);
        if (liquid != null) VesselRenderer.draw(Vessel.inside(all.get(0), liquid), pose, buf, light, null, null);
        pose.popPose();
    }
}
