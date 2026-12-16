package de.lordmeep.meepedia.data;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * Erze nach Höhe, gelesen aus den placed features der Weltgenerierung: wie oft pro Chunk ein Vorkommen versucht wird,
 * in welcher Höhe (gleichmäßig, Dreieck/Trapez, nach unten verschoben …), wie groß es ist, in welchen Biomen.
 * Daraus entsteht für jede Höhe eine geschätzte Menge Erz pro Chunk.
 */
public final class OreData {

    /** Ein Vorkommen: ein placed feature, das dieses Erz erzeugt. */
    public record Source(Identifier placed, double perChunk, String shape, int lo, int hi, int size, float airDiscard, boolean scattered,
                         Set<Identifier> biomes, double share, double[] density) {
        /** in (fast) allen Biomen der Dimension */
        public boolean common() {
            return share >= 0.5;
        }
    }

    /** Große Erzadern (Kupfer mit Granit, Eisen mit Tuffstein), aus den Dichtefunktionen der Welt. */
    public record Vein(String ore, int lo, int hi, String filler, String raw) {}

    public static final class Ore {
        public final String key, name, icon, deep;
        public final int color;
        public final boolean blob;
        public final List<Source> sources = new ArrayList<>();
        public Vein vein;

        Ore(String key, String name, String icon, String deep, int color, boolean blob) {
            this.key = key;
            this.name = name;
            this.icon = icon;
            this.deep = deep;
            this.color = color;
            this.blob = blob;
        }

        /** Biome, in denen es zusätzliches Erz gibt (nur in einem Teil der Dimension) */
        public Set<Identifier> extraBiomes() {
            Set<Identifier> s = new java.util.TreeSet<>();
            for (Source x : sources) if (!x.common()) s.addAll(x.biomes);
            return s;
        }

        public boolean onlyExtra() {
            for (Source x : sources) if (x.common()) return false;
            return true;
        }
    }

    public static final class Dim {
        public final Identifier id;
        public final String name;
        public final int minY, maxY, seaLevel;
        public final Set<Identifier> biomes;
        public final List<Ore> ores = new ArrayList<>();

        Dim(Identifier id, String name, int minY, int maxY, int seaLevel, Set<Identifier> biomes) {
            this.id = id;
            this.name = name;
            this.minY = minY;
            this.maxY = maxY;
            this.seaLevel = seaLevel;
            this.biomes = biomes;
        }

        public int height() {
            return maxY - minY + 1;
        }

        public Ore ore(String key) {
            for (Ore o : ores) if (o.key.equals(key)) return o;
            return null;
        }
    }

    public final List<Dim> dims = new ArrayList<>();

    private OreData() {}

    public static OreData of(MeepediaIndex idx) {
        if (idx.oreDataCache() instanceof OreData d) return d;
        OreData d;
        try {
            d = build(idx);
        } catch (Throwable t) {
            System.err.println("[Meepedia] Erz-Daten konnten nicht gelesen werden: " + t);
            t.printStackTrace();
            d = new OreData();
        }
        idx.oreDataCache(d);
        return d;
    }

    public Dim dim(String id) {
        for (Dim d : dims) if (d.id.toString().equals(id)) return d;
        return dims.isEmpty() ? null : dims.get(0);
    }

    /** In welcher Dimension liegt dieses Erz (für Seiten-Verknüpfungen)? */
    public Dim dimOf(String key) {
        for (Dim d : dims) if (d.ore(key) != null) return d;
        return null;
    }

    // ------------------------------------------------------------------ Kurven

    /** Menge pro Höhe (Index 0 = minY). biome == null: das, was man fast überall findet; sonst genau dieses Biom. */
    public static double[] curve(Dim d, Ore o, Identifier biome, boolean withExtras) {
        double[] c = new double[d.height()];
        for (Source s : o.sources) {
            boolean use = biome != null ? s.biomes.isEmpty() || s.biomes.contains(biome) : (s.common() || withExtras);
            if (!use) continue;
            for (int i = 0; i < c.length; i++) c[i] += s.density[i];
        }
        return c;
    }

    public static int peak(double[] c, int minY) {
        int best = 0;
        for (int i = 1; i < c.length; i++) if (c[i] > c[best] + 1e-12) best = i;
        return minY + best;
    }

    /** zusammenhängender Bereich um den Gipfel, in dem es mindestens {@code frac} so viel gibt */
    public static int[] goodRange(double[] c, int minY, double frac) {
        int p = peak(c, minY) - minY;
        double lim = c[p] * frac;
        int a = p, b = p;
        while (a > 0 && c[a - 1] >= lim) a--;
        while (b < c.length - 1 && c[b + 1] >= lim) b++;
        return new int[]{minY + a, minY + b};
    }

    public static double total(double[] c) {
        double t = 0;
        for (double v : c) t += v;
        return t;
    }

    // ------------------------------------------------------------------ Aufbau

    private static OreData build(MeepediaIndex idx) {
        OreData out = new OreData();
        String[][] known = {{"minecraft:overworld", "Overworld"}, {"minecraft:the_nether", "Nether"}, {"minecraft:the_end", "The End"}};
        Map<Identifier, String> names = new LinkedHashMap<>();
        for (String[] k : known) names.put(Identifier.parse(k[0]), k[1]);
        for (Identifier id : idx.biomesIn.keySet()) names.putIfAbsent(id, Names.pretty(id.getPath()));
        Map<Identifier, Dim> byId = new HashMap<>();
        for (Map.Entry<Identifier, String> e : names.entrySet()) {
            Set<Identifier> bio = idx.biomesIn.getOrDefault(e.getKey(), Set.of());
            int[] t = idx.dimTypes.get(e.getKey());
            if (t == null) t = e.getKey().getPath().equals("the_nether") ? new int[]{0, 256, 128} : e.getKey().getPath().equals("overworld") ? new int[]{-64, 384, 384} : new int[]{0, 256, 256};
            int min = t[0], max = t[0] + Math.min(t[1], t[2]) - 1;
            int sea = e.getKey().getPath().equals("overworld") ? 63 : e.getKey().getPath().equals("the_nether") ? 32 : Integer.MIN_VALUE;
            Dim d = new Dim(e.getKey(), e.getValue(), min, max, sea, bio);
            byId.put(e.getKey(), d);
            out.dims.add(d);
        }
        Map<String, Ore> ores = new HashMap<>();
        for (Map.Entry<Identifier, JsonObject> e : idx.placedJson.entrySet()) {
            Identifier placed = e.getKey();
            JsonObject pj = e.getValue();
            Identifier fid = Identifier.tryParse(pj.get("feature").getAsString());
            JsonObject fj = fid == null ? null : idx.featureJson.get(fid);
            if (fj == null) continue;
            String type = str(fj, "type");
            boolean scattered = type.equals("minecraft:scattered_ore");
            if (!type.equals("minecraft:ore") && !scattered) continue;
            JsonObject cfg = fj.has("config") && fj.get("config").isJsonObject() ? fj.getAsJsonObject("config") : fj;
            List<String> targets = new ArrayList<>();
            boolean nether = false;
            if (cfg.has("targets")) for (JsonElement t : cfg.getAsJsonArray("targets")) {
                if (!t.isJsonObject()) continue;
                JsonElement st = t.getAsJsonObject().get("state");
                String block = st == null ? null : st.isJsonPrimitive() ? st.getAsString() : st.isJsonObject() ? str(st.getAsJsonObject(), "Name") : null;
                if (block != null) targets.add(block);
                if (t.getAsJsonObject().toString().contains("nether")) nether = true;
            }
            if (targets.isEmpty()) continue;
            int size = cfg.has("size") ? cfg.get("size").getAsInt() : 8;
            float air = cfg.has("discard_chance_on_air_exposure") ? cfg.get("discard_chance_on_air_exposure").getAsFloat() : 0f;

            // Dimension: über die Biome, sonst über das Gestein, das ersetzt wird
            Set<Identifier> bio = idx.placedBiomes.getOrDefault(placed, Set.of());
            Dim dim = null;
            int bestHits = 0;
            for (Dim d : out.dims) {
                int hits = 0;
                for (Identifier b : bio) if (d.biomes.contains(b)) hits++;
                if (hits > bestHits) {
                    bestHits = hits;
                    dim = d;
                }
            }
            if (dim == null) {
                if (!bio.isEmpty()) continue; // in Biomen ohne bekannte Dimension
                if (!placed.getNamespace().equals("minecraft") || !fid.getNamespace().equals("minecraft")) dim = byId.get(Identifier.parse(nether ? "minecraft:the_nether" : "minecraft:overworld"));
                else continue; // Vanilla-Feature, das in keinem Biom vorkommt (z. B. nur für Befehle)
            }
            if (dim == null) continue;
            Set<Identifier> inDim = new java.util.TreeSet<>();
            for (Identifier b : bio) if (dim.biomes.contains(b)) inDim.add(b);
            double share = bio.isEmpty() || dim.biomes.isEmpty() ? 1 : inDim.size() / (double) dim.biomes.size();

            // Platzierung: Anzahl pro Chunk, Seltenheit, Höhe
            double per = 1;
            JsonObject height = null;
            if (pj.has("placement")) for (JsonElement m : pj.getAsJsonArray("placement")) {
                if (!m.isJsonObject()) continue;
                JsonObject mo = m.getAsJsonObject();
                switch (str(mo, "type")) {
                    case "minecraft:count" -> per *= mean(mo.get("count"));
                    case "minecraft:rarity_filter" -> per *= 1.0 / Math.max(1, mo.get("chance").getAsInt());
                    case "minecraft:height_range" -> height = mo.get("height").isJsonObject() ? mo.getAsJsonObject("height") : null;
                    default -> {
                    }
                }
            }
            double[] dist = new double[dim.height()];
            int[] range = heightDist(height, dim, dist);
            if (range == null) continue;
            String shape = height == null ? "uniform" : str(height, "type").replace("minecraft:", "");
            // Menge: Versuche × Größe; ein wenig über die Höhe verteilt, weil ein Vorkommen selbst mehrere Blöcke hoch ist
            double amount = per * Math.max(1, size);
            double[] dens = blur(dist, Math.max(0.6, size / 6.0));
            for (int i = 0; i < dens.length; i++) dens[i] *= amount;

            String key = targets.get(0);
            Ore o = ores.get(dim.id + "|" + key);
            if (o == null) {
                String deep = targets.size() > 1 ? targets.get(1) : null;
                o = new Ore(key, oreName(key), itemId(key), deep == null ? null : itemId(deep), colorFor(key), !isOre(key));
                ores.put(dim.id + "|" + key, o);
                dim.ores.add(o);
            }
            o.sources.add(new Source(placed, per, shape, range[0], range[1], size, air, scattered, inDim, share, dens));
        }
        // große Erzadern aus den Dichtefunktionen (Name enthält „ore_vein“ und „…_density“)
        Dim over = byId.get(Identifier.parse("minecraft:overworld"));
        if (over != null) for (Map.Entry<Identifier, JsonObject> e : idx.densityFunctions().entrySet()) {
            String p = e.getKey().getPath();
            if (!p.contains("ore_vein/") || !p.endsWith("_density")) continue;
            String metal = p.substring(p.lastIndexOf('/') + 1, p.length() - "_density".length());
            JsonObject j = e.getValue();
            if (!"minecraft:y".equals(str(j, "input")) || !j.has("min_inclusive")) continue;
            int lo = (int) Math.floor(j.get("min_inclusive").getAsDouble()), hi = (int) Math.ceil(j.get("max_exclusive").getAsDouble()) - 1;
            for (Ore o : over.ores) {
                if (o.key.equals("minecraft:" + metal + "_ore")) o.vein = new Vein(metal, lo, hi, metal.equals("copper") ? "minecraft:granite" : metal.equals("iron") ? "minecraft:tuff" : null,
                        "minecraft:raw_" + metal + "_block");
            }
        }
        for (Dim d : out.dims) d.ores.sort((a, b) -> {
            if (a.blob != b.blob) return a.blob ? 1 : -1;
            return Integer.compare(rank(a.key), rank(b.key)) != 0 ? Integer.compare(rank(a.key), rank(b.key)) : a.name.compareTo(b.name);
        });
        out.dims.removeIf(d -> d.ores.isEmpty());
        return out;
    }

    private static final String[] ORDER = {"coal", "copper", "iron", "gold", "redstone", "lapis", "emerald", "diamond", "quartz", "ancient_debris"};

    private static int rank(String key) {
        for (int i = 0; i < ORDER.length; i++) if (key.contains(ORDER[i])) return i;
        return ORDER.length;
    }

    private static boolean isOre(String key) {
        String p = key.substring(key.indexOf(':') + 1);
        return p.contains("_ore") || p.endsWith("ore") || p.equals("ancient_debris") || p.contains("debris");
    }

    private static String itemId(String block) {
        Identifier id = Identifier.tryParse(block);
        if (id == null) return null;
        Item it = BuiltInRegistries.ITEM.getValue(id);
        return it == null || it == Items.AIR ? null : block;
    }

    private static String oreName(String block) {
        Identifier id = Identifier.tryParse(block);
        String n = null;
        if (id != null) {
            Item it = BuiltInRegistries.ITEM.getValue(id);
            if (it != null && it != Items.AIR) n = Names.item(it);
        }
        if (n == null) n = Names.pretty(block.substring(block.indexOf(':') + 1));
        if (n.endsWith(" Ore") && n.length() > 4) n = n.substring(0, n.length() - 4);
        return n;
    }

    private static int colorFor(String key) {
        String[][] pal = {{"nether_gold", "f5b942"}, {"coal", "a3a7ae"}, {"copper", "e8875a"}, {"iron", "e6c3a1"}, {"gold", "fcd34d"}, {"redstone", "f87171"},
                {"lapis", "6c8cf5"}, {"emerald", "4ade80"}, {"diamond", "5eead4"}, {"quartz", "f1ece4"}, {"debris", "c08457"},
                {"granite", "c98b78"}, {"diorite", "d9d9d9"}, {"andesite", "9aa0a6"}, {"tuff", "8b8f86"}, {"dirt", "9a7652"}, {"gravel", "8f8a86"},
                {"clay", "a3aab8"}, {"blackstone", "6b6670"}, {"magma", "e0712f"}, {"soul_sand", "7d6655"}, {"infested", "b0b8a8"}};
        for (String[] p : pal) if (key.contains(p[0])) return Integer.parseInt(p[1], 16);
        // Mod-Erze: feste, gut lesbare Farbe aus dem Namen
        float h = (key.hashCode() & 0xffff) / 65535f;
        return java.awt.Color.HSBtoRGB(h, 0.45f, 0.95f) & 0xffffff;
    }

    // ------------------------------------------------------------------ Höhenverteilungen

    private static int anchor(JsonElement e, Dim d, int def) {
        if (e == null || !e.isJsonObject()) return def;
        JsonObject o = e.getAsJsonObject();
        if (o.has("absolute")) return o.get("absolute").getAsInt();
        int top = d.minY + fullHeight(d) - 1;
        if (o.has("above_bottom")) return d.minY + o.get("above_bottom").getAsInt();
        if (o.has("below_top")) return top - o.get("below_top").getAsInt();
        return def;
    }

    /** volle Bauhöhe (für „below_top“), auch wenn wir im Nether nur bis zum Dach zeichnen */
    private static int fullHeight(Dim d) {
        return d.id.getPath().equals("the_nether") ? 256 : d.height();
    }

    /** Wahrscheinlichkeit je Höhe (in dist, Index 0 = minY). Liefert den ganzen Bereich [lo, hi] der Verteilung. */
    private static int[] heightDist(JsonObject h, Dim d, double[] dist) {
        String type = h == null ? "minecraft:uniform" : str(h, "type");
        int lo = h == null ? d.minY : anchor(h.get("min_inclusive"), d, d.minY);
        int hi = h == null ? d.maxY : anchor(h.get("max_inclusive"), d, d.maxY);
        if (type.equals("minecraft:constant")) {
            lo = hi = anchor(h.get("value"), d, d.minY);
        }
        if (hi < lo) return null;
        int n = hi - lo + 1;
        double[] p = new double[n];
        switch (type) {
            case "minecraft:trapezoid" -> {
                int plateau = h.has("plateau") ? h.get("plateau").getAsInt() : 0;
                int span = hi - lo;
                if (plateau >= span) java.util.Arrays.fill(p, 1);
                else {
                    // Summe zweier gleichverteilter Zufallszahlen: Dreieck, mit Plateau ein Trapez
                    int a = (span - plateau) / 2, b = span - a;
                    for (int k = 0; k <= a; k++) for (int j = 0; j <= b; j++) if (k + j < n) p[k + j] += 1;
                }
            }
            case "minecraft:biased_to_bottom", "minecraft:very_biased_to_bottom" -> {
                int inner = h.has("inner") ? h.get("inner").getAsInt() : 1;
                boolean very = type.contains("very");
                java.util.Random r = new java.util.Random(n * 31L + inner);
                int samples = 200_000;
                for (int s = 0; s < samples; s++) {
                    int v;
                    if (!very) {
                        int k = r.nextInt(Math.max(1, n - inner));
                        v = r.nextInt(Math.max(1, k + inner));
                    } else {
                        int k = between(r, inner, n - 1), l = between(r, 0, k - 1);
                        v = between(r, 0, l - 1 + inner);
                    }
                    if (v >= 0 && v < n) p[v] += 1;
                }
            }
            case "minecraft:constant" -> p[0] = 1;
            default -> java.util.Arrays.fill(p, 1); // uniform und Unbekanntes
        }
        double sum = 0;
        for (double v : p) sum += v;
        if (sum <= 0) return null;
        for (int i = 0; i < n; i++) {
            int y = lo + i;
            if (y >= d.minY && y <= d.maxY) dist[y - d.minY] += p[i] / sum; // was oberhalb der Welt liegt, entsteht nie
        }
        return new int[]{lo, hi};
    }

    private static int between(java.util.Random r, int a, int b) {
        return b <= a ? a : a + r.nextInt(b - a + 1);
    }

    private static double[] blur(double[] a, double sigma) {
        int r = (int) Math.ceil(sigma * 2.5);
        double[] k = new double[r * 2 + 1];
        double ks = 0;
        for (int i = -r; i <= r; i++) ks += k[i + r] = Math.exp(-i * i / (2 * sigma * sigma));
        double[] out = new double[a.length];
        for (int i = 0; i < a.length; i++) {
            if (a[i] == 0) continue;
            for (int j = -r; j <= r; j++) {
                int t = i + j;
                if (t >= 0 && t < a.length) out[t] += a[i] * k[j + r] / ks;
            }
        }
        return out;
    }

    private static double mean(JsonElement e) {
        if (e == null) return 1;
        if (e.isJsonPrimitive()) return e.getAsDouble();
        if (!e.isJsonObject()) return 1;
        JsonObject o = e.getAsJsonObject();
        String t = str(o, "type");
        if (t.equals("minecraft:constant")) return mean(o.get("value"));
        if (o.has("min_inclusive") && o.has("max_inclusive")) return (o.get("min_inclusive").getAsDouble() + o.get("max_inclusive").getAsDouble()) / 2;
        if (t.equals("minecraft:weighted_list") && o.has("distribution")) {
            double s = 0, w = 0;
            for (JsonElement x : o.getAsJsonArray("distribution")) {
                JsonObject xo = x.getAsJsonObject();
                double ww = xo.has("weight") ? xo.get("weight").getAsDouble() : 1;
                s += ww * mean(xo.get("data"));
                w += ww;
            }
            return w > 0 ? s / w : 1;
        }
        if (o.has("source")) return mean(o.get("source"));
        return 1;
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }
}
