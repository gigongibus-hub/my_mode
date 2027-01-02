package com.gigongibus.hungrycows.anim;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/**
 * Одна анімація гравця з файлу Blockbench (формат bedrock): кістка → обертання, зсув, розмір (ключі за часом, між ними — рівно).
 * Без коду гри гравця — щоб і тести могли перевіряти позу (`PlayerRig`).
 */
public final class AnimClip {
    public final double length;
    final Map<String, Channel[]> bones = new HashMap<>();

    public AnimClip(double length) { this.length = length; }

    /** Значення каналу ch (0 обертання, 1 зсув, 2 розмір) кістки в час t; немає — null */
    public float[] sample(String bone, int ch, double t) {
        Channel[] c = bones.get(bone);
        return c == null || c[ch] == null ? null : c[ch].at(t);
    }

    static final class Channel {
        final double[] t;
        final float[][] v;
        Channel(double[] t, float[][] v) { this.t = t; this.v = v; }

        float[] at(double time) {
            if (time <= t[0]) return v[0];
            int n = t.length;
            if (time >= t[n - 1]) return v[n - 1];
            int i = 1;
            while (t[i] < time) i++;
            double k = (time - t[i - 1]) / (t[i] - t[i - 1]);
            float[] a = v[i - 1], b = v[i];
            return new float[]{ (float) (a[0] + (b[0] - a[0]) * k), (float) (a[1] + (b[1] - a[1]) * k), (float) (a[2] + (b[2] - a[2]) * k) };
        }
    }

    /** Прочитати перший кліп з файлу */
    public static AnimClip parse(Reader r) {
        JsonObject anims = JsonParser.parseReader(r).getAsJsonObject().getAsJsonObject("animations");
        JsonObject a = anims.entrySet().iterator().next().getValue().getAsJsonObject();
        AnimClip c = new AnimClip(a.has("animation_length") ? a.get("animation_length").getAsDouble() : 1);
        if (a.has("bones")) for (var be : a.getAsJsonObject("bones").entrySet()) {
            JsonObject b = be.getValue().getAsJsonObject();
            Channel[] ch = new Channel[3];
            String[] keys = { "rotation", "position", "scale" };
            for (int i = 0; i < 3; i++) if (b.has(keys[i])) ch[i] = channel(b.get(keys[i]));
            c.bones.put(be.getKey(), ch);
        }
        return c;
    }

    private static Channel channel(JsonElement e) {
        if (!e.isJsonObject()) return new Channel(new double[]{ 0 }, new float[][]{ vec(e) });
        var entries = new ArrayList<>(e.getAsJsonObject().entrySet());
        entries.sort((x, y) -> Double.compare(Double.parseDouble(x.getKey()), Double.parseDouble(y.getKey())));
        double[] t = new double[entries.size()];
        float[][] v = new float[entries.size()][];
        for (int i = 0; i < t.length; i++) {
            t[i] = Double.parseDouble(entries.get(i).getKey());
            JsonElement val = entries.get(i).getValue();
            if (val.isJsonObject()) val = val.getAsJsonObject().has("post") ? val.getAsJsonObject().get("post") : val.getAsJsonObject().get("pre");
            v[i] = vec(val);
        }
        return new Channel(t, v);
    }

    private static float[] vec(JsonElement e) {
        if (e.isJsonArray()) {
            JsonArray a = e.getAsJsonArray();
            return new float[]{ num(a.get(0)), num(a.get(1)), num(a.get(2)) };
        }
        float f = num(e);
        return new float[]{ f, f, f };
    }

    private static float num(JsonElement e) {
        try { return e.getAsFloat(); } catch (Exception x) { return 0; }   // вирази molang — 0
    }
}
