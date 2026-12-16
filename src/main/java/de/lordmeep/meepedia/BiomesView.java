package de.lordmeep.meepedia;

import static de.lordmeep.meep.ui.Theme.*;
import static de.lordmeep.meep.ui.Ui.c;
import static de.lordmeep.meep.ui.Ui.lighten;

import java.awt.Font;
import java.awt.Shape;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import de.lordmeep.meep.ui.Fonts;
import de.lordmeep.meep.ui.Theme;
import de.lordmeep.meep.ui.Ui;
import de.lordmeep.meepedia.data.Biomes;
import de.lordmeep.meepedia.data.MeepediaIndex;
import de.lordmeep.meepedia.data.Names;

import net.minecraft.resources.Identifier;

/**
 * Biome: eine unterteilte Liste wie bei Strukturen und World features. Jede Zeile führt zur eigenen Meepedia-Seite des
 * Bioms (Klima, Farben, Mobs, Strukturen).
 */
public final class BiomesView {
    private BiomesView() {}

    public static final class State {
        public String dim = "minecraft:overworld";

        public String key() {
            return dim;
        }
    }

    // ------------------------------------------------------------------ Daten je Biom (einmal berechnet)

    /** Mobs je Kategorie (häufigste zuerst), Strukturen (seltene zuerst), „bekannt für“ */
    /** ein Mob mit seinem Spawn-Eintrag in diesem Biom */
    public record Spawn(String id, MeepediaIndex.BiomeSpawn s) {}

    public record Facts(Map<String, List<Spawn>> mobs, List<MeepediaIndex.Family> structures, String knownFor) {}

    private static final Map<Identifier, Facts> FACTS = new HashMap<>();
    private static MeepediaIndex factsFor;

    public static synchronized Facts facts(MeepediaIndex idx, Identifier b) {
        if (factsFor != idx) {
            FACTS.clear();
            factsFor = idx;
        }
        return FACTS.computeIfAbsent(b, k -> build(idx, k));
    }

    private static Facts build(MeepediaIndex idx, Identifier b) {
        // Achtung: Spawn-Einträge verschiedener Mobs können gleich aussehen (Spinne, Skelett, Creeper: alle Gewicht 100,
        // Gruppe 4) – deshalb Mob und Eintrag zusammen speichern, nicht über den Eintrag nachschlagen
        Map<String, List<Spawn>> mobs = new LinkedHashMap<>();
        Map<String, Integer> spread = new HashMap<>();
        for (var e : idx.mobSpawns.entrySet()) {
            Set<Identifier> where = new TreeSet<>();
            for (var s : e.getValue()) where.add(s.biome());
            spread.put(e.getKey(), where.size());
            for (var s : e.getValue()) {
                if (!s.biome().equals(b)) continue;
                mobs.computeIfAbsent(s.category(), x -> new ArrayList<>()).add(new Spawn(e.getKey(), s));
            }
        }
        for (var l : mobs.values()) l.sort((x, y) -> y.s().weight() - x.s().weight());
        List<MeepediaIndex.Family> st = new ArrayList<>();
        for (var f : idx.families.values()) if (f.biomes.contains(b)) st.add(f);
        st.sort((x, y) -> x.biomes.size() - y.biomes.size()); // seltene (typische) Strukturen zuerst
        // bekannt für: typische Strukturen und Tiere, die es nicht fast überall gibt
        List<String> known = new ArrayList<>();
        for (var f : st) if (f.biomes.size() <= 12 && known.size() < 2) known.add(f.title);
        List<String> animals = new ArrayList<>();
        for (String cat : new String[]{"creature", "water_creature", "axolotls", "water_ambient"})
            for (var s : mobs.getOrDefault(cat, List.of())) {
                String id = s.id();
                if (spread.getOrDefault(id, 99) <= 14 && animals.size() < 2 && !animals.contains(id)) animals.add(id);
            }
        for (String id : animals) known.add(Names.entity(id));
        return new Facts(mobs, st, String.join(", ", known));
    }

    // ------------------------------------------------------------------ Liste

    public static void draw(Ui u, MeepediaView.Model m, double cx, double top, double cw, double vh) {
        MeepediaIndex idx = m.index;
        State st = m.biomes;
        Map<String, Set<Identifier>> dims = dims(idx);
        if (!dims.containsKey(st.dim)) st.dim = dims.keySet().iterator().next();
        u.text("Biomes", cx, top + 4, Fonts.display(24), c(TEXT_BRIGHT));
        double fw = Math.min(300, cw * 0.45);
        u.textField("f:filter", cx + cw - fw, top, fw, 40, m.filter, Fonts.inter(Fonts.MEDIUM, 13.5f), null, 0, 38);
        u.drawIcon("search", cx + cw - fw + 13, top + 12, 16, c(MUTED), 2f);
        // Dimensionen
        Theme.Accent a = Theme.accent();
        Font cf = Fonts.inter(Fonts.SEMIBOLD, 12.5f);
        double px = cx, py = top + 56;
        for (var e : dims.entrySet()) {
            String id = "bio:dim:" + e.getKey(), label = dimName(e.getKey()) + " · " + e.getValue().size();
            boolean on = e.getKey().equals(st.dim);
            float hp = u.hp(id);
            double pw = u.width(label, cf) + 26;
            u.rr(px, py, pw, 30, 15, on ? c(a.c1(), 0.20f + 0.06f * hp) : c(0xffffff, 0.04f + 0.06f * hp));
            u.strokeRr(px, py, pw, 30, 15, on ? c(lighten(a.c1()), 0.55f) : c(0xffffff, 0.09f + 0.10f * hp));
            u.textMid(label, px + 13, py + 15, cf, c(on || hp > 0 ? TEXT_BRIGHT : SOFT));
            u.hit(id, px, py, pw, 30, 15);
            px += pw + 8;
        }
        // Liste (wie World features: Gruppen, darunter gleich große Zeilen)
        String q = m.filter == null ? "" : m.filter.text.trim().toLowerCase(Locale.ROOT);
        List<Group> groups = groups(idx, dims.get(st.dim), q);
        double vy = py + 44, viewH = vh - vy - 16, rh = MeepediaView.LIST_ROW_H + 8, gh = 40;
        double contentH = 0;
        for (Group g : groups) contentH += gh + g.ids().size() * rh;
        Rectangle2D view = new Rectangle2D.Double(cx - 4, vy, cw + 8, viewH);
        m.listMax = Math.max(0, contentH - viewH);
        m.listScroll = Math.max(0, Math.min(m.listMax, m.listScroll));
        Shape keep = u.g.getClip();
        u.g.clip(view);
        double y = vy - CommandsView.snap(u, m.listScroll);
        if (groups.isEmpty()) u.text("No biome matches “" + m.filter.text.trim() + "”.", cx, vy + 10, Fonts.inter(Fonts.MEDIUM, 14), c(MUTED));
        for (Group g : groups) {
            if (y + gh >= vy && y <= vy + viewH)
                u.text(g.name().toUpperCase(Locale.ROOT) + "  ·  " + g.ids().size(), cx + 4, y + 16, Fonts.inter(Fonts.SEMIBOLD, 11.5f), c(MUTED));
            y += gh;
            for (Identifier b : g.ids()) {
                if (y + rh >= vy && y <= vy + viewH) {
                    Biomes.Info i = idx.biomes.all.get(b);
                    String known = facts(idx, b).knownFor();
                    String sub = (i == null ? "" : Biomes.climate(i) + " · " + (Biomes.weather(i).equals("None") ? "no rain" : Biomes.weather(i).toLowerCase(Locale.ROOT)))
                            + (known.isEmpty() ? "" : " · " + known);
                    MeepediaView.listRow(u, "go:biome:" + b, cx, y, cw - 14, MeepediaView.LIST_ROW_H, "tree", swatch(idx, b), Names.biome(b), sub, view);
                }
                y += rh;
            }
        }
        u.g.setClip(keep);
        if (m.listMax > 0) u.scrollbar("list", cx + cw - 6, vy, viewH, contentH, m.listScroll, m.listMax, 4, false);
    }

    /** Dimension → Biome (Overworld, Nether, End zuerst) */
    static Map<String, Set<Identifier>> dims(MeepediaIndex idx) {
        Map<String, Set<Identifier>> out = new LinkedHashMap<>();
        for (String d : new String[]{"minecraft:overworld", "minecraft:the_nether", "minecraft:the_end"}) {
            Set<Identifier> b = idx.biomesIn.get(Identifier.parse(d));
            if (b != null && !b.isEmpty()) out.put(d, b);
        }
        for (var e : idx.biomesIn.entrySet()) if (!out.containsKey(e.getKey().toString()) && !e.getValue().isEmpty()) out.put(e.getKey().toString(), e.getValue());
        if (out.isEmpty()) out.put("minecraft:overworld", idx.allBiomes);
        return out;
    }

    public static String dimName(String d) {
        return switch (d) {
            case "minecraft:overworld" -> "Overworld";
            case "minecraft:the_nether" -> "Nether";
            case "minecraft:the_end" -> "The End";
            default -> Names.pretty(d.substring(d.indexOf(':') + 1));
        };
    }

    /** In welcher Dimension ein Biom liegt */
    public static String dimOf(MeepediaIndex idx, Identifier b) {
        for (var e : dims(idx).entrySet()) if (e.getValue().contains(b)) return e.getKey();
        return "minecraft:overworld";
    }

    private record Group(String name, List<Identifier> ids) {}

    private static final String[] ORDER = {"Temperate", "Cold", "Snowy", "Warm & dry", "Water & coast", "Underground", "All"};

    private static List<Group> groups(MeepediaIndex idx, Set<Identifier> biomes, String q) {
        Map<String, List<Identifier>> g = new LinkedHashMap<>();
        for (String o : ORDER) g.put(o, new ArrayList<>());
        boolean overworld = false;
        for (Identifier b : biomes) if (isOverworld(idx, b)) overworld = true;
        for (Identifier b : biomes) {
            String name = Names.biome(b);
            if (!q.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(q) && !b.getPath().contains(q.replace(' ', '_'))) continue;
            g.get(overworld ? group(idx, b) : "All").add(b);
        }
        List<Group> out = new ArrayList<>();
        for (var e : g.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            e.getValue().sort((a, b) -> Names.biome(a).compareToIgnoreCase(Names.biome(b)));
            out.add(new Group(e.getKey(), e.getValue()));
        }
        return out;
    }

    static boolean isOverworld(MeepediaIndex idx, Identifier b) {
        return idx.biomeTags.getOrDefault(Identifier.parse("minecraft:is_overworld"), Set.of()).contains(b);
    }

    public static String group(MeepediaIndex idx, Identifier b) {
        for (String t : new String[]{"is_ocean", "is_deep_ocean", "is_river", "is_beach"})
            if (idx.biomeTags.getOrDefault(Identifier.parse("minecraft:" + t), Set.of()).contains(b)) return "Water & coast";
        String p = b.getPath();
        if (p.contains("caves") || p.equals("deep_dark")) return "Underground";
        Biomes.Info i = idx.biomes.all.get(b);
        if (i == null) return "Temperate";
        return switch (Biomes.climate(i)) {
            case "Freezing" -> "Snowy";
            case "Cold" -> "Cold";
            case "Warm", "Hot" -> "Warm & dry";
            default -> "Temperate";
        };
    }

    /** Farbe eines Bioms: Grasfarbe; Ozeane Wasserfarbe; Nether/End die Nebelfarbe */
    public static int swatch(MeepediaIndex idx, Identifier b) {
        Biomes.Info i = idx.biomes.all.get(b);
        if (i == null) return 0x91bd59;
        if (!isOverworld(idx, b)) return i.fog() != null ? lighten(i.fog()) : 0xd8d2a4;
        return group(idx, b).equals("Water & coast") && !b.getPath().contains("beach") ? i.water() : i.grass();
    }

    // ------------------------------------------------------------------ Klicks

    public static boolean action(MeepediaView.Model m, String id) {
        if (!id.startsWith("bio:dim:")) return false;
        if (!id.substring(8).equals(m.biomes.dim)) {
            m.biomes.dim = id.substring(8);
            m.listScroll = 0;
        }
        return true;
    }
}
