package de.lordmeep.meepedia.page;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import de.lordmeep.meepedia.BiomesView;
import de.lordmeep.meepedia.data.Biomes;
import de.lordmeep.meepedia.data.MeepediaIndex;
import de.lordmeep.meepedia.data.Mobs;
import de.lordmeep.meepedia.data.Names;

import net.minecraft.resources.Identifier;

/** Eine Meepedia-Seite je Biom: Klima und Farben, welche Mobs dort spawnen, welche Strukturen es gibt, wie man es findet. */
public final class BiomePages {
    private BiomePages() {}

    public static Page build(MeepediaIndex idx, Identifier b) {
        if (!idx.allBiomes.contains(b)) return null;
        Biomes.Info i = idx.biomes.all.get(b);
        var facts = BiomesView.facts(idx, b);
        Page p = new Page(null);
        p.key = "biome:" + b;
        p.id = b.toString();
        p.category = "Biomes";
        p.icon = "tree";
        p.iconColor = BiomesView.swatch(idx, b);
        p.title = Names.biome(b);
        String dim = BiomesView.dimOf(idx, b);
        boolean overworld = dim.equals("minecraft:overworld");
        p.chips.add(BiomesView.dimName(dim));
        if (overworld) p.chips.add(BiomesView.group(idx, b));

        // ---------- Einleitung
        StringBuilder lead = new StringBuilder();
        if (i != null) {
            lead.append(article(Biomes.climate(i))).append(' ').append(Biomes.climate(i).toLowerCase(Locale.ROOT)).append(" biome in the ").append(BiomesView.dimName(dim))
                    .append(". ");
            lead.append(switch (Biomes.weather(i)) {
                case "Snow" -> "It snows here instead of raining.";
                case "Rain" -> "It rains here.";
                default -> "It never rains here.";
            });
        }
        if (!facts.knownFor().isEmpty()) lead.append(" Known for ").append(facts.knownFor().replaceFirst(", ([^,]*)$", " and $1")).append('.');
        p.lead = lead.toString();

        // ---------- Infobox
        if (i != null) {
            p.props.add(new String[]{"Climate", Biomes.climate(i)});
            p.props.add(new String[]{"Temperature", fmt(i.temp())});
            p.props.add(new String[]{"Downfall", fmt(i.downfall())});
            p.props.add(new String[]{"Weather", Biomes.weather(i).equals("None") ? "No rain" : Biomes.weather(i)});
            if (overworld) {
                p.props.add(new String[]{"Grass", hex(i.grass())});
                p.props.add(new String[]{"Leaves", hex(i.foliage())});
                p.props.add(new String[]{"Water", hex(i.water())});
            }
            if (i.sky() != null) p.props.add(new String[]{"Sky", hex(i.sky())});
            if (i.fog() != null) p.props.add(new String[]{"Fog", hex(i.fog())});
        }
        p.props.add(new String[]{"ID", b.getPath()});

        int n = 0;
        // ---------- Mobs
        List<Page.Section> mobs = new ArrayList<>();
        String[][] cats = {{"creature", "Animals"}, {"water_creature", "In the water"}, {"water_ambient", "Fish"}, {"axolotls", "Axolotls"},
                {"underground_water_creature", "In underground water"}, {"monster", "Monsters"}, {"ambient", "Ambient"}};
        for (String[] cat : cats) {
            var list = facts.mobs().get(cat[0]);
            if (list == null || list.isEmpty()) continue;
            int total = 0;
            for (var s : list) total += s.s().weight();
            List<String[]> rows = new ArrayList<>();
            for (var sp : list) {
                String id = sp.id();
                var s = sp.s();
                var t = Mobs.type(id);
                var egg = t == null ? null : Mobs.egg(t);
                String size = s.min() == s.max() ? Integer.toString(s.min()) : s.min() + "–" + s.max();
                double pct = total > 0 ? 100.0 * s.weight() / total : 0;
                // sehr kleine Chancen nicht als „0%“ zeigen – das sähe aus wie „nie“
                String chance = total <= 0 ? "" : pct > 0 && pct < 0.5 ? "<1%" : String.format(Locale.ROOT, "%.0f%%", pct);
                rows.add(new String[]{egg == null ? "" : Names.id(egg), Names.entity(id), size, chance, "mob:" + id});
            }
            Page.Section s = new Page.Section("", cat[1], 1);
            s.blocks.add(new Page.LootRows(rows, "MOB", 0, "GROUP", "CHANCE"));
            mobs.add(s);
        }
        if (!mobs.isEmpty()) {
            Page.Section top = new Page.Section(Integer.toString(++n), "Mobs", 0);
            top.blocks.add(new Page.Para("Which mobs spawn here on their own. The chance is how often a spawn in that group is this mob."));
            p.sections.add(top);
            int k = 0;
            for (Page.Section s : mobs) s.num = n + "." + (++k);
            p.sections.addAll(mobs);
        }
        // ---------- Strukturen
        if (!facts.structures().isEmpty()) {
            Page.Section s = new Page.Section(Integer.toString(++n), "Structures", 0);
            s.blocks.add(new Page.Para("These structures can generate in " + p.title + ":"));
            List<String[]> ch = new ArrayList<>();
            for (var f : facts.structures()) ch.add(new String[]{f.title, "structure:" + f.id});
            s.blocks.add(new Page.Chips(ch));
            p.sections.add(s);
        }
        // ---------- Finden
        Page.Section f = new Page.Section(Integer.toString(++n), "Finding it", 0);
        f.blocks.add(new Page.Para("With commands on, [[cmd:locate|/locate]] shows the way: /locate biome " + b + ". Click the coordinates in chat to teleport there."));
        p.sections.add(f);
        return p;
    }

    private static String article(String word) {
        return "AEIOU".indexOf(Character.toUpperCase(word.charAt(0))) >= 0 ? "An" : "A";
    }

    private static String hex(int c) {
        return String.format(Locale.ROOT, "#%06X", c & 0xffffff);
    }

    private static String fmt(float v) {
        String s = String.format(Locale.ROOT, "%.2f", v);
        return s.endsWith("0") ? s.substring(0, s.length() - 1) : s;
    }
}
