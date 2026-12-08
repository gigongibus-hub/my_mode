// «Еволюція-1» — зразкова реалізація для мода HungryCow (Forge 1.20.1, Java 17).
// ЦЕ НЕ КОД МОДА: це приклад, як прочитати файл evolution1-creature/1, запустити мозок і зробити дитину
// за тими самими правилами, що й у симуляторі (sim/brain.js, sim/genome.js). Мод може скопіювати ці методи.
// Використовує лише Gson (він уже є в Minecraft).
//
// Перевірка: javac -encoding UTF-8 -cp gson.jar Evolution1Creature.java && java -cp gson.jar:. Evolution1Creature ../examples/chimp.json
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

public class Evolution1Creature {
    public static final String FORMAT = "evolution1-creature/1";
    public static final String GROUP_FORMAT = "evolution1-group/1";
    public static final String BRAIN_FORMAT = "evolution1-brain/1";
    public static final int NIN = 24, NOUT = 13;

    /** Опис гена: межі й чи змінюється він «у рази» (log). */
    public record Gene(String key, double min, double max, boolean log) {}

    public String speciesName, sex, body;
    public final Map<String, Double> genes = new LinkedHashMap<>();
    public final List<Gene> geneInfo = new ArrayList<>();
    public int hidden;
    public double[] inherited, learned;          // learned == null → ще нічого не вивчила
    public double[] memory = new double[2];
    public JsonObject minecraft, heredity, raw;

    // ---------- Читання ----------
    public static Evolution1Creature fromJson(JsonObject o) {
        if (!FORMAT.equals(o.get("format").getAsString())) throw new IllegalArgumentException("не " + FORMAT);
        Evolution1Creature c = new Evolution1Creature();
        c.raw = o;
        c.speciesName = o.getAsJsonObject("species").get("name").getAsString();
        c.sex = o.get("sex").getAsString();
        JsonObject g = o.getAsJsonObject("genome");
        c.body = g.get("body").getAsString();
        for (JsonElement e : o.getAsJsonArray("genes")) {
            JsonObject d = e.getAsJsonObject();
            Gene gene = new Gene(d.get("key").getAsString(), d.get("min").getAsDouble(), d.get("max").getAsDouble(), d.get("log").getAsBoolean());
            c.geneInfo.add(gene);
            c.genes.put(gene.key(), g.get(gene.key()).getAsDouble());
        }
        c.minecraft = o.getAsJsonObject("minecraft");
        c.heredity = o.getAsJsonObject("heredity");
        if (o.has("brain") && !o.get("brain").isJsonNull()) {
            JsonObject b = o.getAsJsonObject("brain");
            if (!BRAIN_FORMAT.equals(b.get("format").getAsString())) throw new IllegalArgumentException("не " + BRAIN_FORMAT);
            c.hidden = b.get("hidden").getAsInt();
            c.inherited = toArray(b.getAsJsonArray("inherited"));
            c.learned = b.get("learned").isJsonNull() ? null : toArray(b.getAsJsonArray("learned"));
            c.memory = toArray(b.getAsJsonArray("memory"));
            if (c.inherited.length != size(c.hidden)) throw new IllegalArgumentException("неправильна кількість ваг");
        }
        return c;
    }
    static double[] toArray(JsonArray a) { double[] r = new double[a.size()]; for (int i = 0; i < r.length; i++) r[i] = a.get(i).getAsDouble(); return r; }

    // ---------- Мозок ----------
    public static int size(int H) { return H * NIN + NOUT * (H + 1); }
    public static int hiddenOf(double brainGene) { return Math.max(2, (int) Math.round(brainGene)); }

    /** Один «день» роздумів: 24 чуття → 13 рішень (усі від −1 до 1). Порядок чуттів і рішень — як у файлі (brain.inputs / outputs). */
    public double[] think(double[] inputs) { return think(learned != null ? learned : inherited, hidden, inputs); }
    public static double[] think(double[] W, int H, double[] inp) {
        double[] hid = new double[H], out = new double[NOUT];
        int k = 0;
        for (int h = 0; h < H; h++) { double s = 0; for (int i = 0; i < NIN; i++) s += W[k++] * inp[i]; hid[h] = Math.tanh(s); }
        for (int o = 0; o < NOUT; o++) { double s = W[k++]; for (int h = 0; h < H; h++) s += W[k++] * hid[h]; out[o] = Math.tanh(s); }
        return out;
    }

    /** Перевірка, що мозок рахує так само, як у симуляторі. */
    public double selfTestWorstError() {
        double worst = 0;
        for (JsonElement e : raw.getAsJsonObject("brain").getAsJsonArray("selfTest")) {
            JsonObject t = e.getAsJsonObject();
            double[] out = think(toArray(t.getAsJsonArray("inputs")));
            double[] want = toArray(t.getAsJsonArray("outputs"));
            for (int o = 0; o < NOUT; o++) worst = Math.max(worst, Math.abs(out[o] - want[o]));
        }
        return worst;
    }

    // ---------- Спадковість (як у симуляторі) ----------
    static double gauss(Random r) { return r.nextGaussian(); }

    /** Гени дитини: кожен ген від мами (35%), від тата (35%) або посередині (30%), потім мутації. */
    public static Map<String, Double> childGenes(Evolution1Creature mom, Evolution1Creature dad, Random rng, double mutationRate) {
        double size = mom.heredity.get("mutationSize").getAsDouble();
        double cap = mom.heredity.has("logRangeCap") ? mom.heredity.get("logRangeCap").getAsDouble() : Double.POSITIVE_INFINITY;
        Map<String, Double> child = new LinkedHashMap<>();
        for (Gene d : mom.geneInfo) {
            double a = mom.genes.get(d.key()), b = dad.genes.get(d.key()), r = rng.nextDouble(), v;
            if (r < 0.35) v = a; else if (r < 0.7) v = b;
            else { double t = rng.nextDouble(); v = d.log() ? Math.exp(Math.log(a) + (Math.log(b) - Math.log(a)) * t) : a + (b - a) * t; }
            if (rng.nextDouble() < mutationRate) {
                if (d.log()) v *= Math.exp(gauss(rng) * size * Math.min(Math.log(d.max() / d.min()), cap) * 0.5);
                else v += gauss(rng) * size * (d.max() - d.min());
            }
            child.put(d.key(), Math.max(d.min(), Math.min(d.max(), v)));
        }
        if (child.get("tMax") < child.get("tMin") + 5) child.put("tMax", child.get("tMin") + 5);
        return child;
    }

    /** Наскільки різні два геноми (0 — однакові). Паруватися можуть лише близькі: відстань < 0.3 (як у симуляторі). */
    public static double distance(Evolution1Creature a, Evolution1Creature b) {
        if (!a.body.equals(b.body)) return 1;
        double s = 0;
        for (Gene d : a.geneInfo) {
            double x = norm(d, a.genes.get(d.key())) - norm(d, b.genes.get(d.key()));
            s += x * x;
        }
        return Math.sqrt(s);
    }
    static double norm(Gene d, double v) { return d.log() ? Math.log(v / d.min()) / Math.log(d.max() / d.min()) : (v - d.min()) / (d.max() - d.min()); }
    public static final double MATE_DISTANCE = 0.3;

    /** Перебудувати мозок під інше число нейронів (нові — без зв'язків). */
    public static double[] resize(double[] W, int Hf, int Ht) {
        double[] R = new double[size(Ht)];
        int m = Math.min(Hf, Ht);
        for (int h = 0; h < m; h++) System.arraycopy(W, h * NIN, R, h * NIN, NIN);
        int a = Hf * NIN, b = Ht * NIN;
        for (int o = 0; o < NOUT; o++) {
            R[b + o * (Ht + 1)] = W[a + o * (Hf + 1)];
            for (int h = 0; h < m; h++) R[b + o * (Ht + 1) + 1 + h] = W[a + o * (Hf + 1) + 1 + h];
        }
        return R;
    }

    /** Природжений мозок дитини: кожен прихований нейрон з усіма зв'язками — від мами або тата; потім мутації ваг.
     *  Береться ПРИРОДЖЕНЕ (inherited), а не вивчене: вивчене не передається. */
    public static double[] childBrain(Evolution1Creature mom, Evolution1Creature dad, int Hc, Random rng, double mutationRate) {
        double[] A = resize(mom.inherited, mom.hidden, Hc), B = resize(dad.inherited, dad.hidden, Hc), C = new double[size(Hc)];
        int base = Hc * NIN;
        for (int h = 0; h < Hc; h++) {
            double[] src = rng.nextDouble() < 0.5 ? A : B;
            System.arraycopy(src, h * NIN, C, h * NIN, NIN);
            for (int o = 0; o < NOUT; o++) { int j = base + o * (Hc + 1) + 1 + h; C[j] = src[j]; }
        }
        for (int o = 0; o < NOUT; o++) { int j = base + o * (Hc + 1); C[j] = rng.nextDouble() < 0.5 ? A[j] : B[j]; }
        JsonObject hd = mom.heredity;
        double p = mutationRate * hd.get("brainWeightMutationShare").getAsDouble();
        for (int k = 0; k < C.length; k++) {
            if (rng.nextDouble() >= p) continue;
            double r = rng.nextDouble();
            if (C[k] == 0) { if (r < hd.get("brainNewLink").getAsDouble()) C[k] = gauss(rng) * hd.get("brainNewLinkSigma").getAsDouble(); }
            else if (r < hd.get("brainCutLink").getAsDouble()) C[k] = 0;
            else C[k] += gauss(rng) * hd.get("brainChangeSigma").getAsDouble();
        }
        return C;
    }

    // ---------- Перевірка з командного рядка ----------
    public static void main(String[] args) throws Exception {
        List<Evolution1Creature> all = new ArrayList<>();
        for (String f : args) {
            JsonObject o = JsonParser.parseString(Files.readString(Path.of(f))).getAsJsonObject();
            if (GROUP_FORMAT.equals(o.get("format").getAsString())) for (JsonElement e : o.getAsJsonArray("creatures")) all.add(fromJson(e.getAsJsonObject()));
            else all.add(fromJson(o));
        }
        boolean ok = true;
        for (Evolution1Creature c : all) {
            double worst = c.selfTestWorstError();
            ok &= worst < 5e-4;
            System.out.printf("%s %s: тіло %s, %d нейронів, розмір у Minecraft %.2f — selfTest розбіжність %.6f %s%n",
                c.speciesName, c.sex, c.body, c.hidden, c.minecraft.get("scale").getAsDouble(), worst, worst < 5e-4 ? "OK" : "ПОМИЛКА");
        }
        // дитина від першої самки й першого самця
        Evolution1Creature mom = all.stream().filter(c -> c.sex.equals("female")).findFirst().orElse(null);
        Evolution1Creature dad = mom == null ? null : all.stream().filter(c -> c.sex.equals("male") && distance(mom, c) < MATE_DISTANCE).findFirst().orElse(null);
        if (mom != null && dad != null) {
            System.out.printf("Пара: %s + %s, генетична відстань %.3f%n", mom.speciesName, dad.speciesName, distance(mom, dad));
            Random rng = new Random(1);
            double rate = mom.heredity.get("mutationRate").getAsDouble();
            Map<String, Double> g = childGenes(mom, dad, rng, rate);
            int Hc = hiddenOf(g.get("brain"));
            double[] w = childBrain(mom, dad, Hc, rng, rate);
            double[] probe = new double[NIN]; probe[0] = 1; probe[1] = 0.5;
            double[] out = think(w, Hc, probe);
            System.out.printf("Дитина: маса %.2f кг, мозок %d нейронів, %d ваг; рішення effort=%.3f%n", g.get("mass"), Hc, w.length, out[8]);
        }
        if (!ok) System.exit(1);
    }
}
