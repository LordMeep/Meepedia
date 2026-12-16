package de.lordmeep.meepedia.page;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import de.lordmeep.meepedia.data.MeepediaIndex;
import de.lordmeep.meepedia.data.Names;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;

/** Seiten für Strukturen (Villages, Trail Ruins …) und Weltgenerierungs-Features (Geoden, Erzadern, Bäume …). */
public final class WorldPages {
    private WorldPages() {}

    // ------------------------------------------------------------------ Strukturen

    public static Page structure(MeepediaIndex idx, String famId) {
        MeepediaIndex.Family f = idx.families.get(famId);
        if (f == null) return null;
        Page p = new Page(null);
        p.key = "structure:" + famId;
        p.icon = "home";
        p.category = "Structures";
        p.title = f.title;
        String dim = dimension(idx, f.biomes);
        String lead = PageBuilder.aboutText(p.key);
        p.lead = lead != null ? lead : f.title + (f.structures.size() > 1 ? " are structures" : " is a structure") + " that generate" + (f.structures.size() > 1 ? "" : "s")
                + " in " + (dim.equals("The End") ? "the End" : "the " + dim.replace("The End", "End")) + ".";
        p.chips.add("Structure");
        p.chips.add(dim);

        int n = 0;
        // ---------- 1 Generation
        Page.Section gen = new Page.Section(Integer.toString(++n), "Generation", 0);
        List<Page.Section> gs = new ArrayList<>();
        Page.Section where = new Page.Section("", "Where", 1);
        if (f.biomes.isEmpty()) where.blocks.add(new Page.Para("No biome list in the game data."));
        else biomeBlocks(idx, f.biomes, dim, where);
        gs.add(where);
        Page.Section often = new Page.Section("", "How common", 1);
        often.blocks.add(new Page.Para(rarity(f.placement)));
        gs.add(often);
        if (f.structures.size() > 1) {
            Page.Section v = new Page.Section("", "Variants", 1);
            v.blocks.add(new Page.Para("Comes in " + f.structures.size() + " variants, each in its own biomes:"));
            List<String[]> chips = new ArrayList<>();
            for (Identifier s : f.structures) chips.add(new String[]{variantName(f, s), null});
            v.blocks.add(new Page.Chips(chips));
            gs.add(v);
        }
        p.sections.add(gen);
        number(gen, gs);
        p.sections.addAll(gs);

        // ---------- 2 Loot
        if (!f.loot.isEmpty()) {
            Page.Section loot = new Page.Section(Integer.toString(++n), "Loot", 0);
            List<Page.Section> ls = new ArrayList<>();
            for (Identifier table : f.loot) {
                var items = idx.tableItems.getOrDefault(table, List.of());
                if (items.isEmpty()) continue;
                Page.Section s = new Page.Section("", Names.lootSource(table), 1);
                s.blocks.add(lootRows(items, 10));
                ls.add(s);
            }
            if (!ls.isEmpty()) {
                p.sections.add(loot);
                number(loot, ls);
                p.sections.addAll(ls);
            }
        }

        // ---------- 3 Mobs
        if (!f.spawns.isEmpty()) {
            Page.Section mobs = new Page.Section(Integer.toString(++n), "Mobs", 0);
            mobs.blocks.add(new Page.Para("These mobs spawn inside it, instead of the usual ones:"));
            List<String[]> chips = new ArrayList<>();
            for (Set<String> ids : f.spawns.values()) for (String id : ids) chips.add(new String[]{Names.entity(id), null});
            mobs.blocks.add(new Page.Chips(chips));
            p.sections.add(mobs);
        }

        // ---------- 4 Built from
        if (!f.blocks.isEmpty()) {
            Page.Section built = new Page.Section(Integer.toString(++n), "Built from", 0);
            built.blocks.add(new Page.Para("The blocks it's made of, most common first:"));
            built.blocks.add(blockChips(f.blocks, 24));
            p.sections.add(built);
        } else if (f.codeBuilt) {
            Page.Section built = new Page.Section(Integer.toString(++n), "Built from", 0);
            built.blocks.add(new Page.Para("The game builds this one piece by piece in code, so there's no block list in its data."));
            p.sections.add(built);
        }

        // ---------- Infobox
        p.props.add(new String[]{"Dimension", dim});
        p.props.add(new String[]{"Biomes", Integer.toString(f.biomes.size())});
        if (f.placement != null && str(f.placement, "type").endsWith("random_spread")) {
            int sp = f.placement.get("spacing").getAsInt(), sep = f.placement.get("separation").getAsInt();
            p.props.add(new String[]{"Spacing", sp + (sp == 1 ? " chunk" : " chunks")});
            if (sep > 0) p.props.add(new String[]{"Separation", sep + (sep == 1 ? " chunk" : " chunks")});
            if (f.placement.has("frequency"))
                p.props.add(new String[]{"Chance per try", PageBuilder.fmt(f.placement.get("frequency").getAsDouble() * 100) + "%"});
        }
        if (f.structures.size() > 1) p.props.add(new String[]{"Variants", Integer.toString(f.structures.size())});
        p.props.add(new String[]{"Building pieces", f.codeBuilt ? "Built in code" : Integer.toString(f.templates.size())});
        if (!f.loot.isEmpty()) p.props.add(new String[]{"Loot tables", Integer.toString(f.loot.size())});
        p.props.add(new String[]{"ID", famId});
        return p;
    }

    private static String variantName(MeepediaIndex.Family f, Identifier s) {
        String path = s.getPath();
        String head = f.structures.get(0).getPath();
        head = head.contains("_") ? head.substring(0, head.indexOf('_')) : head;
        String rest = path.startsWith(head + "_") ? path.substring(head.length() + 1) : path;
        if (rest.startsWith("camp_")) rest = rest.substring(5);
        return rest.equals(path) && f.structures.size() > 1 ? "Standard" : Names.pretty(rest);
    }

    static String rarity(JsonObject placement) {
        if (placement == null) return "No placement rule in the game data.";
        String type = str(placement, "type");
        if (type.endsWith("random_spread")) {
            int sp = placement.get("spacing").getAsInt(), sep = placement.get("separation").getAsInt();
            double freq = placement.has("frequency") ? placement.get("frequency").getAsDouble() : 1;
            if (sp <= 1) return "Every chunk gets a try, and each try succeeds with a chance of " + PageBuilder.fmt(freq * 100)
                    + "%. It only appears where the biome fits.";
            if (freq < 1) return "The world is split into squares of " + sp + " × " + sp + " chunks (" + (sp * 16) + " blocks). Each square gets one try, which succeeds "
                    + PageBuilder.fmt(freq * 100) + "% of the time. It only appears where the biome fits.";
            return "The world is split into squares of " + sp + " × " + sp + " chunks (" + (sp * 16) + " blocks). Each square gets one try, placed at least "
                    + sep + " chunks from the next. It only appears where the biome fits, so many tries come up empty.";
        }
        if (type.endsWith("concentric_rings")) {
            int count = placement.has("count") ? placement.get("count").getAsInt() : 0;
            return "Every world has " + count + " of them, placed in rings around the world's center. The first ring starts about "
                    + (placement.has("distance") ? placement.get("distance").getAsInt() * 2 * 16 + " blocks" : "a few thousand blocks") + " out.";
        }
        return "Placed by its own rule (" + Names.pretty(type.replace("minecraft:", "")) + ").";
    }

    public static String dimensionOf(MeepediaIndex idx, MeepediaIndex.Family f) {
        return dimension(idx, f.biomes);
    }

    static String dimension(MeepediaIndex idx, Set<Identifier> biomes) {
        Set<Identifier> nether = idx.biomeTags.getOrDefault(Identifier.withDefaultNamespace("is_nether"), Set.of());
        Set<Identifier> end = idx.biomeTags.getOrDefault(Identifier.withDefaultNamespace("is_end"), Set.of());
        boolean o = false, n = false, e = false;
        for (Identifier b : biomes) {
            if (nether.contains(b)) n = true;
            else if (end.contains(b)) e = true;
            else o = true;
        }
        List<String> d = new ArrayList<>();
        if (o || biomes.isEmpty()) d.add("Overworld");
        if (n) d.add("Nether");
        if (e) d.add("The End");
        return String.join(" & ", d);
    }

    // ------------------------------------------------------------------ Features

    public static Page feature(MeepediaIndex idx, Identifier id) {
        if (!idx.featureType.containsKey(id)) return null;
        Page p = new Page(null);
        p.key = "feature:" + id;
        p.category = "World features";
        p.title = Names.feature(id);
        String type = idx.featureType.getOrDefault(id, "").replace("minecraft:", "");
        p.icon = type.contains("ore") ? "pickaxe" : type.equals("geode") ? "star" : type.contains("tree") || type.contains("vegetation") || type.contains("patch") ? "tree" : "layers";
        Set<Identifier> biomes = idx.featureBiomes.getOrDefault(id, Set.of());
        String dim = dimension(idx, biomes);
        String lead = PageBuilder.aboutText(p.key);
        p.lead = lead != null ? lead : p.title + " is a world feature: the game places it while it generates the terrain.";
        p.chips.add("World feature");
        p.chips.add(Names.pretty(type));

        int n = 0;
        Set<Block> blocks = idx.featureBlocks.getOrDefault(id, Set.of());
        if (!blocks.isEmpty()) {
            Page.Section s = new Page.Section(Integer.toString(++n), "What it places", 0);
            s.blocks.add(new Page.Para(blocks.size() == 1 ? "Places one kind of block:" : "Places these blocks:"));
            Map<Block, Integer> m = new java.util.HashMap<>();
            for (Block b : blocks) m.put(b, 1);
            s.blocks.add(blockChips(m, 30));
            p.sections.add(s);
        }
        Page.Section where = new Page.Section(Integer.toString(++n), "Where", 0);
        List<Page.Section> ws = new ArrayList<>();
        Page.Section bio = new Page.Section("", "Biomes", 1);
        if (biomes.isEmpty()) bio.blocks.add(new Page.Para("It isn't placed in any biome directly – another feature or structure uses it."));
        else biomeBlocks(idx, biomes, dim, bio);
        ws.add(bio);
        List<Identifier> placed = idx.placedOf.getOrDefault(id, List.of());
        if (!placed.isEmpty()) {
            Page.Section pl = new Page.Section("", "Height and frequency", 1);
            for (Identifier pid : placed) {
                String line = placement(idx.placedJson.get(pid), dim);
                if (placed.size() > 1) line = "**" + Names.feature(pid) + "**: " + line;
                pl.blocks.add(new Page.Para(line));
            }
            ws.add(pl);
        }
        p.sections.add(where);
        number(where, ws);
        p.sections.addAll(ws);

        p.props.add(new String[]{"Type", Names.pretty(type)});
        p.props.add(new String[]{"Dimension", dim});
        p.props.add(new String[]{"Biomes", Integer.toString(biomes.size())});
        if (!blocks.isEmpty()) p.props.add(new String[]{"Blocks", Integer.toString(blocks.size())});
        p.props.add(new String[]{"ID", id.getPath()});
        return p;
    }

    /** Platzierung in Worten: Anzahl, Seltenheit, Höhe. */
    static String placement(JsonObject placed, String dim) {
        if (placed == null || !placed.has("placement")) return "Placed once where it fits.";
        String count = null, rarity = null, height = null;
        boolean surface = false;
        for (JsonElement e : placed.getAsJsonArray("placement")) {
            if (!e.isJsonObject()) continue;
            JsonObject o = e.getAsJsonObject();
            String t = str(o, "type").replace("minecraft:", "");
            switch (t) {
                case "count" -> count = intText(o.get("count"));
                case "rarity_filter" -> rarity = "in about 1 of every " + o.get("chance").getAsInt() + " chunks";
                case "height_range" -> height = heightText(o.getAsJsonObject("height"), dim);
                case "heightmap" -> surface = true;
                default -> {
                }
            }
        }
        StringBuilder b = new StringBuilder();
        if (count != null) b.append(count).append(count.equals("1") ? " time per chunk" : " times per chunk");
        else if (rarity == null) b.append("Once per chunk");
        if (rarity != null) b.append(b.length() > 0 ? ", " : "Once, ").append(rarity);
        if (height != null) b.append(", ").append(height);
        else if (surface) b.append(", on the surface");
        b.append('.');
        String s = b.toString();
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String intText(JsonElement c) {
        if (c == null) return "1";
        if (c.isJsonPrimitive()) return Integer.toString(c.getAsInt());
        if (c.isJsonObject()) {
            JsonObject o = c.getAsJsonObject();
            if (o.has("min_inclusive") && o.has("max_inclusive") && o.get("min_inclusive").isJsonPrimitive() && o.get("max_inclusive").isJsonPrimitive())
                return o.get("min_inclusive").getAsInt() + "–" + o.get("max_inclusive").getAsInt();
            if (o.has("value") && o.get("value").isJsonPrimitive()) return Integer.toString(o.get("value").getAsInt());
        }
        return "a few";
    }

    private static String heightText(JsonObject h, String dim) {
        if (h == null) return null;
        String type = str(h, "type").replace("minecraft:", "");
        Integer lo = anchor(h.get("min_inclusive"), dim), hi = anchor(h.get("max_inclusive"), dim);
        if (h.has("absolute")) return "at Y " + h.get("absolute").getAsInt();
        if (lo == null || hi == null) return null;
        // Bereiche dürfen über die Welt hinausragen (so formt das Spiel die Verteilung) – angezeigt wird nur der Teil in der Welt
        int bottom = dim.equals("Overworld") ? -64 : 0, top = dim.equals("Overworld") ? 319 : 255;
        int mid = (lo + hi) / 2;
        int clo = Math.max(lo, bottom), chi = Math.min(hi, top);
        String range = "between Y " + clo + " and " + chi;
        if (type.equals("trapezoid")) {
            int plateau = h.has("plateau") ? h.get("plateau").getAsInt() : 0;
            if (plateau > 0) return range + ", most between Y " + Math.max(bottom, mid - plateau / 2) + " and " + Math.min(top, mid + plateau / 2);
            if (mid <= bottom) return range + ", more the deeper you go";
            if (mid >= top) return range + ", more the higher you go";
            return range + ", most around Y " + mid;
        }
        if (type.contains("biased_to_bottom")) return range + ", mostly near the bottom";
        return range + ", evenly spread";
    }

    private static Integer anchor(JsonElement a, String dim) {
        if (a == null || !a.isJsonObject()) return null;
        JsonObject o = a.getAsJsonObject();
        int bottom = dim.equals("Overworld") ? -64 : 0, top = dim.equals("Overworld") ? 319 : dim.equals("Nether") ? 255 : 255;
        if (o.has("absolute")) return o.get("absolute").getAsInt();
        if (o.has("above_bottom")) return bottom + o.get("above_bottom").getAsInt();
        if (o.has("below_top")) return top - o.get("below_top").getAsInt();
        return null;
    }

    // ------------------------------------------------------------------ Bausteine

    /** „In 6 biomes: …“ – oder, wenn es fast überall ist: „Every Overworld biome except: …“ */
    static void biomeBlocks(MeepediaIndex idx, Set<Identifier> biomes, String dim, Page.Section s) {
        String tag = dim.equals("Nether") ? "is_nether" : dim.equals("The End") ? "is_end" : "is_overworld";
        Set<Identifier> all = idx.biomeTags.getOrDefault(Identifier.withDefaultNamespace(tag), Set.of());
        Set<Identifier> missing = new java.util.TreeSet<>(all);
        missing.removeAll(biomes);
        if (!all.isEmpty() && biomes.size() > 12 && missing.size() <= 10) {
            if (missing.isEmpty()) s.blocks.add(new Page.Para("Generates in every " + dim + " biome."));
            else {
                s.blocks.add(new Page.Para("Generates in every " + dim + " biome except:"));
                s.blocks.add(biomeChips(missing, 20));
            }
            return;
        }
        s.blocks.add(new Page.Para("Generates in " + biomes.size() + (biomes.size() == 1 ? " biome:" : " biomes:")));
        s.blocks.add(biomeChips(biomes, 30));
    }

    static Page.Chips biomeChips(Set<Identifier> biomes, int max) {
        List<String[]> chips = new ArrayList<>();
        int i = 0;
        for (Identifier b : biomes) {
            if (i++ >= max) {
                chips.add(new String[]{"+ " + (biomes.size() - max) + " more", null});
                break;
            }
            chips.add(new String[]{Names.pretty(b.getPath()), null});
        }
        return new Page.Chips(chips);
    }

    static Page.ItemChips blockChips(Map<Block, Integer> blocks, int max) {
        List<Map.Entry<Block, Integer>> list = new ArrayList<>(blocks.entrySet());
        list.sort(Map.Entry.<Block, Integer>comparingByValue().reversed().thenComparing(e -> BuiltInRegistries.BLOCK.getKey(e.getKey()).getPath()));
        List<String[]> out = new ArrayList<>();
        int more = 0;
        for (var e : list) {
            Item it = e.getKey().asItem();
            if (it == Items.AIR) continue;
            if (out.size() >= max) more++; // „and N more“: aufklappbar, darum trotzdem mitnehmen
            out.add(new String[]{Names.id(it), Names.item(it)});
        }
        return new Page.ItemChips(out, more);
    }

    static Page.LootRows lootRows(List<Map.Entry<Item, MeepediaIndex.LootSource>> items, int max) {
        List<Map.Entry<Item, MeepediaIndex.LootSource>> l = new ArrayList<>(items);
        l.sort(Comparator.comparingDouble((Map.Entry<Item, MeepediaIndex.LootSource> e) -> -e.getValue().chance()).thenComparing(e -> Names.item(e.getKey())));
        List<String[]> rows = new ArrayList<>();
        for (var e : l) {
            var s = e.getValue();
            String amount = s.min() == s.max() ? Integer.toString(s.max()) : s.min() + "–" + s.max();
            String chance = s.chance() >= 0.999 ? "always" : String.format(Locale.ROOT, "%.1f%% per roll", s.chance() * 100);
            rows.add(new String[]{Names.id(e.getKey()), Names.item(e.getKey()), amount, chance, "item:" + Names.id(e.getKey())});
        }
        return new Page.LootRows(rows, "ITEM", Math.max(0, l.size() - max));
    }

    private static void number(Page.Section parent, List<Page.Section> subs) {
        int i = 0;
        for (Page.Section s : subs) s.num = parent.num + "." + (++i);
    }

    private static String str(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }
}
