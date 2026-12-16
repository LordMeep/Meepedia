package de.lordmeep.meepedia.page;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import de.lordmeep.meepedia.data.MeepediaIndex;
import de.lordmeep.meepedia.data.Names;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Baut eine Seite für ein Item oder einen Block – fast alles aus dem Datenverzeichnis, nur der Einleitungssatz ist geschrieben. */
public final class PageBuilder {
    private PageBuilder() {}

    private static Map<String, String> about;

    /** Handgeschriebene Einleitungen (assets/meepedia/about/en_us.json), id → Text mit [[Links]]. */
    private static synchronized Map<String, String> about() {
        if (about == null) {
            about = new HashMap<>();
            try (var in = PageBuilder.class.getResourceAsStream("/assets/meepedia/about/en_us.json")) {
                if (in != null) {
                    JsonObject o = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                    for (var e : o.entrySet()) about.put(e.getKey(), e.getValue().getAsString());
                }
            } catch (Exception e) {
                System.err.println("[Meepedia] about texts: " + e);
            }
        }
        return about;
    }

    public static String aboutText(String key) {
        return about().get(key);
    }

    /** Werkzeug-Stufen in Wiki-Reihenfolge, mit Farbe für die Tabelle. */
    public static final String[][] TIERS = {
            {"wooden", "Wooden", "a47a45"}, {"stone", "Stone", "8b8f94"}, {"copper", "Copper", "c2703d"}, {"iron", "Iron", "d6d3d1"},
            {"diamond", "Diamond", "5ee7df"}, {"netherite", "Netherite", "6b5f66"}, {"golden", "Golden", "fcd34d"}};
    public static final String[] TOOL_TYPES = {"pickaxe", "axe", "shovel", "hoe"};

    public static Page build(MeepediaIndex idx, Item item) {
        Page p = new Page(item);
        p.id = Names.id(item);
        p.key = "item:" + p.id;
        p.title = Names.item(item);
        Block block = item instanceof BlockItem bi ? bi.getBlock() : null;
        var comps = idx.components(item);

        // ---------- Einleitung
        String lead = about().get(p.id);
        p.lead = lead != null ? lead : p.title + (block != null ? " is a block." : " is an item.");
        // Spawn-Ei: zum Mob verlinken
        String path = BuiltInRegistries.ITEM.getKey(item).getPath();
        if (lead == null && path.endsWith("_spawn_egg")) {
            String mob = BuiltInRegistries.ITEM.getKey(item).getNamespace() + ":" + path.substring(0, path.length() - 10);
            if (de.lordmeep.meepedia.data.Mobs.type(mob) != null) p.lead = "Spawns a [[mob:" + mob + "|" + Names.entity(mob) + "]] where you use it. You can only get it in Creative mode or with commands.";
        }
        p.chips.add(block != null ? "Block" : comps.has(DataComponents.TOOL) ? "Tool" : comps.has(DataComponents.FOOD) ? "Food" : "Item");

        int n = 0;
        // ---------- Musikplatte: der Song zuerst
        Page.Song song = SoundInfo.song(idx, item);
        if (song != null) {
            p.lead = "A music disc with \u201c" + song.title() + "\u201d" + (song.artist().isEmpty() ? "" : " by " + song.artist())
                    + ". Put it in a [[minecraft:jukebox|jukebox]] to play it, or listen right here.";
            Page.Section s = new Page.Section(Integer.toString(++n), "Song", 0);
            s.blocks.add(song);
            p.sections.add(s);
        }
        // ---------- 1 Obtaining
        Page.Section obtaining = new Page.Section(Integer.toString(++n), "Obtaining", 0);
        List<Page.Section> obt = new ArrayList<>();
        if (block != null) {
            Page.Section br = breaking(idx, item, block);
            if (br != null) obt.add(br);
            obt.add(generation(idx, block));
        } else {
            // Erz-Ausbeute (Diamant, Rohes Eisen …): wo man das Erz findet
            Page.Section mine = mining(idx, item);
            if (mine != null) obt.add(mine);
        }
        Map<String, List<MeepediaIndex.RecipeEntry>> byKind = group(idx.producedBy(item));
        for (var e : byKind.entrySet()) {
            Page.Section s = new Page.Section("", kindTitle(e.getKey()), 1);
            s.blocks.add(new Page.Para(kindSentence(e.getKey(), p.title, e.getValue().size())));
            s.blocks.add(recipes(e.getValue(), 6));
            obt.add(s);
        }
        Page.Section lootS = loot(idx, item, block);
        if (lootS != null) obt.add(lootS);
        if (!obt.isEmpty()) {
            p.sections.add(obtaining);
            number(obtaining, obt);
            p.sections.addAll(obt);
        }

        // ---------- 2 Usage
        List<Page.Section> use = new ArrayList<>();
        Map<String, List<MeepediaIndex.RecipeEntry>> usedBy = group(idx.usedIn(item));
        for (var e : usedBy.entrySet()) {
            String k = e.getKey();
            Page.Section s = new Page.Section("", k.equals("crafting") ? "Crafting ingredient" : kindTitle(k) + " ingredient", 1);
            int cnt = e.getValue().size();
            s.blocks.add(new Page.Para(cnt == 1 ? "Used in one recipe:" : "Used in " + cnt + " recipes:"));
            s.blocks.add(recipes(e.getValue(), 6));
            use.add(s);
        }
        int fuel = idx.fuelTicks(item, false);
        if (fuel > 0) {
            Page.Section s = new Page.Section("", "Fuel", 1);
            double secs = fuel / 20.0, items = fuel / 200.0;
            s.blocks.add(new Page.Para("Burns for " + fmt(secs) + " seconds in a [[minecraft:furnace|furnace]] and smelts " + fmt(items)
                    + (items == 1 ? " item." : " items.") + " Blast furnaces and smokers burn it twice as fast, but also cook twice as fast."));
            s.blocks.add(new Page.Pills(List.of(fmt(secs) + " s", fmt(items) + " items", "Furnace · Smoker · Blast furnace")));
            use.add(s);
        }
        if (!use.isEmpty()) {
            Page.Section usage = new Page.Section(Integer.toString(++n), "Usage", 0);
            p.sections.add(usage);
            number(usage, use);
            p.sections.addAll(use);
        }

        // ---------- Verzauberungen, die auf dieses Item passen
        if (item != net.minecraft.world.item.Items.BOOK && item != net.minecraft.world.item.Items.ENCHANTED_BOOK) {
            List<String[]> ench = new ArrayList<>(), curses = new ArrayList<>();
            for (var e : idx.enchants.all.values()) {
                if (!idx.enchants.items(idx, e, "supported_items").contains(item)) continue;
                String label = de.lordmeep.meepedia.data.Enchants.name(e.id()) + (e.maxLevel() > 1 ? " " + de.lordmeep.meepedia.data.Enchants.roman(e.maxLevel()) : "");
                (idx.enchants.in(e.id(), "curse") ? curses : ench).add(new String[]{label, "enchant:" + e.id()});
            }
            if (!ench.isEmpty() || !curses.isEmpty()) {
                Page.Section s = new Page.Section(Integer.toString(++n), "Enchantments", 0);
                ench.sort((a, b) -> a[0].compareToIgnoreCase(b[0]));
                if (!ench.isEmpty()) {
                    s.blocks.add(new Page.Para(ench.size() == 1 ? "One enchantment fits on it:" : ench.size() + " enchantments fit on it:"));
                    s.blocks.add(new Page.Chips(ench));
                }
                if (!curses.isEmpty()) {
                    s.blocks.add(new Page.Para("Curses it can get:"));
                    s.blocks.add(new Page.Chips(curses));
                }
                p.sections.add(s);
            }
        }

        // ---------- Sounds
        List<Page.SoundBtn> sounds = SoundInfo.buttons(idx, item, block);
        if (!sounds.isEmpty()) {
            Page.Section s = new Page.Section(Integer.toString(++n), "Sounds", 0);
            boolean horn = comps.has(DataComponents.INSTRUMENT);
            s.blocks.add(new Page.Para(horn ? "Goat horns come in eight variants, each with its own call. Click one to hear it."
                    : block != null ? "What it sounds like in the world. Click to listen." : "Click to listen."));
            s.blocks.add(new Page.Sounds(sounds));
            p.sections.add(s);
        }

        // ---------- Infobox
        Integer stack = comps.get(DataComponents.MAX_STACK_SIZE);
        p.props.add(new String[]{"Stackable", stack == null || stack <= 1 ? "No" : "Yes (" + stack + ")"});
        Integer dmg = comps.get(DataComponents.MAX_DAMAGE);
        if (dmg != null) p.props.add(new String[]{"Durability", String.format(Locale.ROOT, "%,d", dmg)});
        if (block != null) {
            BlockState st = block.defaultBlockState();
            String tool = toolType(idx, block);
            p.props.add(new String[]{"Tool", tool == null ? "Any" : Names.pretty(tool)});
            float h = hardness(st);
            p.props.add(new String[]{"Hardness", h < 0 ? "Unbreakable" : fmt(h)});
            p.props.add(new String[]{"Blast resistance", fmt(block.getExplosionResistance())});
            p.props.add(new String[]{"Luminous", st.getLightEmission() > 0 ? "Yes (" + st.getLightEmission() + ")" : "No"});
            p.props.add(new String[]{"Transparent", st.canOcclude() ? "No" : "Yes"});
            p.props.add(new String[]{"Catches fire from lava", st.ignitedByLava() ? "Yes" : "No"});
        }
        if (fuel > 0) p.props.add(new String[]{"Fuel", fmt(fuel / 200.0) + " items"});
        if (song != null) {
            p.props.add(new String[]{"Length", SoundInfo.time(song.seconds())});
            p.props.add(new String[]{"Comparator signal", Integer.toString(song.comparator())});
        }
        p.props.add(new String[]{"ID", BuiltInRegistries.ITEM.getKey(item).getPath()});
        return p;
    }

    private static void number(Page.Section parent, List<Page.Section> subs) {
        int i = 0;
        for (Page.Section s : subs) s.num = parent.num + "." + (++i);
    }

    // ---------- Abbau

    public static float hardness(BlockState st) {
        try {
            return st.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        } catch (Throwable t) {
            return 0;
        }
    }

    /** pickaxe/axe/shovel/hoe aus den Block-Tags „mineable/…“, sonst null. */
    public static String toolType(MeepediaIndex idx, Block b) {
        for (String t : TOOL_TYPES)
            if (idx.blockTags.getOrDefault(Identifier.withDefaultNamespace("mineable/" + t), Set.of()).contains(b)) return t;
        return null;
    }

    private static Page.Section breaking(MeepediaIndex idx, Item item, Block block) {
        BlockState st = block.defaultBlockState();
        float h = hardness(st);
        Page.Section s = new Page.Section("", "Breaking", 1);
        if (h < 0) {
            s.blocks.add(new Page.Para("It can't be broken in Survival."));
            return s;
        }
        String tool = toolType(idx, block);
        boolean needs = st.requiresCorrectToolForDrops();
        Drops.Result drops = Drops.of(idx, block);
        String what = Drops.sentence(drops, item);
        String silkNote = drops.extraNote(item);
        String text;
        if (tool == null) text = "Breaks with any tool or by hand and " + what + "." + silkNote;
        else if (needs) {
            // niedrigste Stufe, die reicht
            String lowest = null;
            for (String[] t : TIERS) {
                if (!idx.blockTags.getOrDefault(Identifier.withDefaultNamespace("incorrect_for_" + t[0] + "_tool"), Set.of()).contains(block)) {
                    lowest = t[1];
                    break;
                }
            }
            text = "Mine it with " + (lowest == null || lowest.equals("Wooden") ? "any " + tool : (lowest.equals("Iron") ? "an " : "a ") + Names.lower(lowest) + " " + tool + " or better")
                    + ". Then it " + what + "." + silkNote + " Without the right tool it breaks slowly and drops nothing.";
        } else text = "Breaks fastest with " + (tool.equals("axe") ? "an " : "a ") + tool + ", but any tool works. It " + what + "." + silkNote;
        s.blocks.add(new Page.Para(text));
        List<String[]> tools = new ArrayList<>();
        if (tool != null) {
            for (String[] t : TIERS) {
                Identifier tid = Identifier.withDefaultNamespace(t[0] + "_" + tool);
                if (BuiltInRegistries.ITEM.containsKey(tid)) tools.add(new String[]{tid.toString(), t[1], t[2]});
            }
        }
        s.blocks.add(new Page.BreakTable(h, needs, tool, tools, Drops.shortText(drops, item)));
        return s;
    }

    /**
     * Abbauzeit in Sekunden wie im Spiel: Schaden pro Tick = Tempo / Härte / (passendes Werkzeug ? 30 : 100),
     * Efficiency addiert Stufe² + 1 zum Tempo (nur wenn das Werkzeug überhaupt schneller ist).
     */
    public static double breakSeconds(MeepediaIndex idx, Block block, Item tool, int efficiency) {
        BlockState st = block.defaultBlockState();
        float h = hardness(st);
        if (h < 0) return -1;
        if (h == 0) return 0;
        float speed = 1f;
        boolean correct = !st.requiresCorrectToolForDrops();
        if (tool != null) {
            var t = idx.components(tool).get(DataComponents.TOOL);
            if (t != null) {
                speed = t.defaultMiningSpeed();
                for (var r : t.rules()) {
                    if (!contains(idx, r.blocks(), block)) continue;
                    if (r.speed().isPresent()) {
                        speed = r.speed().get();
                        break;
                    }
                }
                for (var r : t.rules()) {
                    if (!contains(idx, r.blocks(), block) || r.correctForDrops().isEmpty()) continue;
                    if (st.requiresCorrectToolForDrops()) correct = r.correctForDrops().get();
                    break;
                }
            }
        }
        if (speed > 1 && efficiency > 0) speed += efficiency * efficiency + 1;
        double perTick = speed / h / (correct ? 30.0 : 100.0);
        if (perTick >= 1) return 0;
        return Math.ceil(1 / perTick) / 20.0;
    }

    /** Ob das Werkzeug den Block richtig abbaut (sonst kein Drop). */
    public static boolean correctTool(MeepediaIndex idx, Block block, Item tool) {
        BlockState st = block.defaultBlockState();
        if (!st.requiresCorrectToolForDrops()) return true;
        if (tool == null) return false;
        var t = idx.components(tool).get(DataComponents.TOOL);
        if (t == null) return false;
        for (var r : t.rules())
            if (contains(idx, r.blocks(), block) && r.correctForDrops().isPresent()) return r.correctForDrops().get();
        return false;
    }

    private static boolean contains(MeepediaIndex idx, net.minecraft.core.HolderSet<Block> set, Block b) {
        if (set.unwrapKey().isPresent()) return idx.blockTags.getOrDefault(set.unwrapKey().get().location(), Set.of()).contains(b);
        try {
            return set.stream().anyMatch(h -> h.value() == b);
        } catch (Throwable t) {
            return false;
        }
    }

    // ---------- Vorkommen in der Welt

    private static Page.Section generation(MeepediaIndex idx, Block block) {
        Page.Section s = new Page.Section("", "Natural generation", 1);
        Set<String> str = idx.structures(block);
        Set<Identifier> feats = idx.features(block);
        if (str.isEmpty() && feats.isEmpty()) {
            s.blocks.add(new Page.Para("Doesn't generate naturally."));
            return s;
        }
        if (!feats.isEmpty()) {
            java.util.Set<Identifier> biomes = new java.util.TreeSet<>();
            for (Identifier f : feats) biomes.addAll(idx.featureBiomes.getOrDefault(f, Set.of()));
            s.blocks.add(new Page.Para(biomes.isEmpty() ? "Generates as part of the world." :
                    "Generates naturally in " + biomes.size() + (biomes.size() == 1 ? " biome." : " biomes.")));
            List<String[]> chips = new ArrayList<>();
            for (Identifier f : feats) chips.add(new String[]{Names.feature(f), "feature:" + f});
            s.blocks.add(new Page.Chips(chips));
            // Erz: Höhendiagramm
            String bid = BuiltInRegistries.BLOCK.getKey(block).toString();
            de.lordmeep.meepedia.data.OreData od = de.lordmeep.meepedia.data.OreData.of(idx);
            outer:
            for (var d : od.dims) for (var o : d.ores) if (o.key.equals(bid) || bid.equals(o.deep)) {
                s.blocks.add(new Page.OreChart(o.key, d.id.toString()));
                break outer;
            }
        }
        if (!str.isEmpty()) {
            List<String> names = new ArrayList<>();
            for (String g : str) names.add("[[structure:" + g + "|" + MeepediaIndex.familyTitle(g) + "]]");
            s.blocks.add(new Page.Para("Can generate in " + join(names) + "."));
        }
        return s;
    }

    /** Item, das aus einem Erz fällt: kleines Höhendiagramm des Erzes */
    private static Page.Section mining(MeepediaIndex idx, Item item) {
        de.lordmeep.meepedia.data.OreData od = de.lordmeep.meepedia.data.OreData.of(idx);
        for (MeepediaIndex.LootSource l : idx.loot(item)) {
            if (!l.table().getPath().startsWith("blocks/")) continue;
            String block = l.table().getNamespace() + ":" + l.table().getPath().substring(7);
            for (var d : od.dims) for (var o : d.ores) {
                if (o.blob || !(o.key.equals(block) || block.equals(o.deep))) continue;
                Page.Section s = new Page.Section("", "Where to mine", 1);
                s.blocks.add(new Page.Para("Drops from [[item:" + o.key + "|" + Names.item(BuiltInRegistries.ITEM.getValue(Identifier.parse(o.key))) + "]]"
                        + (o.deep != null ? " and its deepslate variant" : "") + "."));
                s.blocks.add(new Page.OreChart(o.key, d.id.toString()));
                return s;
            }
        }
        return null;
    }

    // ---------- Loot

    private static Page.Section loot(MeepediaIndex idx, Item item, Block block) {
        List<String[]> rows = new ArrayList<>();
        String ownTable = block != null ? "blocks/" + BuiltInRegistries.BLOCK.getKey(block).getPath() : "";
        for (MeepediaIndex.LootSource l : idx.loot(item)) {
            if (l.table().getPath().equals(ownTable)) continue;
            String amount = l.min() == l.max() ? Integer.toString(l.max()) : l.min() + "–" + l.max();
            String chance = l.chance() >= 0.999 ? (l.conditional() ? "sometimes" : "always") : Math.round(l.chance() * 1000) / 10.0 + "% per roll";
            String path = l.table().getPath();
            if (path.startsWith("entities/")) {
                // Mob: Spawn-Ei als Bild, Link zur Mob-Seite
                String mob = l.table().getNamespace() + ":" + path.substring(9).split("/")[0];
                var t = de.lordmeep.meepedia.data.Mobs.type(mob);
                var egg = t == null ? null : de.lordmeep.meepedia.data.Mobs.egg(t);
                if (egg != null) {
                    rows.add(new String[]{Names.id(egg), Names.lootSource(l.table()), amount, chance, "mob:" + mob});
                    continue;
                }
            }
            rows.add(new String[]{"", Names.lootSource(l.table()), amount, chance});
        }
        if (rows.isEmpty()) return null;
        Page.Section s = new Page.Section("", "Loot", 1);
        s.blocks.add(new Page.Para("Can be found or dropped here:"));
        s.blocks.add(new Page.LootRows(rows));
        return s;
    }

    // ---------- Rezepte

    private static Map<String, List<MeepediaIndex.RecipeEntry>> group(List<MeepediaIndex.RecipeEntry> list) {
        Map<String, List<MeepediaIndex.RecipeEntry>> m = new LinkedHashMap<>();
        String[] order = {"crafting", "smelting", "blasting", "smoking", "campfire", "smithing", "stonecutting", "other"};
        for (String o : order) for (var r : list) if (r.kind().equals(o)) m.computeIfAbsent(o, k -> new ArrayList<>()).add(r);
        return m;
    }

    private static Page.Recipes recipes(List<MeepediaIndex.RecipeEntry> list, int max) {
        return new Page.Recipes(list, max); // alle Rezepte; mehr als max werden durchgeblättert
    }

    private static String kindTitle(String k) {
        return switch (k) {
            case "crafting" -> "Crafting";
            case "smelting" -> "Smelting";
            case "blasting" -> "Blasting";
            case "smoking" -> "Smoking";
            case "campfire" -> "Campfire cooking";
            case "smithing" -> "Smithing";
            case "stonecutting" -> "Stonecutting";
            default -> "Other recipes";
        };
    }

    private static String kindSentence(String k, String name, int count) {
        String more = count > 1 ? " (" + count + " ways)" : "";
        return switch (k) {
            case "crafting" -> "Made in a [[minecraft:crafting_table|crafting table]]" + more + ":";
            case "smelting" -> "Made by smelting in a [[minecraft:furnace|furnace]]" + more + ":";
            case "blasting" -> "Faster in a [[minecraft:blast_furnace|blast furnace]]:";
            case "smoking" -> "Faster in a [[minecraft:smoker|smoker]]:";
            case "campfire" -> "Can be cooked on a [[minecraft:campfire|campfire]]:";
            case "smithing" -> "Made on a [[minecraft:smithing_table|smithing table]]:";
            case "stonecutting" -> "Made in a [[minecraft:stonecutter|stonecutter]]" + more + ":";
            default -> "Other ways to make it:";
        };
    }

    // ---------- Hilfen

    public static String fmt(double v) {
        if (Math.abs(v - Math.round(v)) < 1e-6) return Long.toString(Math.round(v));
        return String.format(Locale.ROOT, "%.2f", v).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    private static String join(List<String> l) {
        if (l.size() <= 1) return l.isEmpty() ? "" : l.get(0);
        return String.join(", ", l.subList(0, l.size() - 1)) + " and " + l.get(l.size() - 1);
    }
}
