package com.gigongibus.hungrycows.client;

import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import org.joml.Quaternionf;

/** Світло й тіні однієї грані, точка за точкою: у фізичного тіла (`BodyLight`) чи в блока, що стоїть у світі (`BlockLight`) */
abstract class FaceLight {
    /** Що вийшло: яскравість кольору й світло для гри */
    float bright;
    int light;

    /** Грань d, повернута у світі на turn */
    abstract void face(Level level, Direction d, Quaternionf turn);

    /** Поверхня всередині зарубки: нахил уже враховано у формі, тіней у кутках немає */
    abstract void carved(Level level, Direction d, Quaternionf turn);

    /** Точка грані, координати 0–1 у клітинці */
    abstract void at(float x, float y, float z);
}
