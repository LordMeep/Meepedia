package de.lordmeep.meepedia.page;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import de.lordmeep.meepedia.data.MeepediaIndex;
import de.lordmeep.meepedia.data.Mobs;
import de.lordmeep.meepedia.data.Names;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;

/** Mob-Seiten: Werte, Spawns, Drops, Futter, Sounds – alles aus den Spieldaten. */
public final class MobPages {
    private MobPages() {}

    public static Page build(MeepediaIndex idx, String id) {
        EntityType<?> t = Mobs.type(id);
        if (t == null) return null;
        Item egg = Mobs.egg(t);
        Page p = new Page(egg);
        p.id = id;
        p.key = "mob:" + id;
        p.icon = "skull";
        p.category = "Mobs";
        p.title = Names.entity(id);
        p.chips.add(Mobs.categoryName(t.getCategory()));
        p.lead = p.title + " is a mob." + (egg != null ? " You can spawn it with a [[" + Names.id(egg) + "|spawn egg]]." : "");

        int n = 0;
        // ---------- Spawnen
        List<Page.Section> spawn = new ArrayList<>();
        List<MeepediaIndex.BiomeSpawn> bs = new ArrayList<>(idx.mobSpawns.getOrDefault(id, List.of()));
        if (!bs.isEmpty()) {
            Page.Section s = new Page.Section("", "Natural spawning", 1);
            bs.sort(Comparator.comparingDouble(MeepediaIndex.BiomeSpawn::share).reversed().thenComparing(b -> b.biome().getPath()));
            String cat = bs.get(0).category();
            s.blocks.add(new Page.Para("Spawns on its own in " + bs.size() + (bs.size() == 1 ? " biome" : " biomes")
                    + ". The share says how often it's picked among the biome's " + catWord(cat) + " spawns."));
            // gleiche Werte zusammenfassen, sonst wird die Tabelle bei 50 Biomen endlos
            java.util.Map<String, List<MeepediaIndex.BiomeSpawn>> same = new java.util.LinkedHashMap<>();
            for (MeepediaIndex.BiomeSpawn b : bs) same.computeIfAbsent(b.min() + "-" + b.max() + "|" + pct(b.share()), k -> new ArrayList<>()).add(b);
            List<String[]> rows = new ArrayList<>();
            for (List<MeepediaIndex.BiomeSpawn> l : same.values()) {
                MeepediaIndex.BiomeSpawn b = l.get(0);
                String group = b.min() == b.max() ? Integer.toString(b.max()) : b.min() + "\u2013" + b.max();
                List<String> names = new ArrayList<>();
                for (MeepediaIndex.BiomeSpawn x : l) names.add(Names.pretty(x.biome().getPath()));
                String text = l.size() == 1 ? names.get(0) : l.size() + " biomes: " + String.join(", ", names);
                rows.add(new String[]{"", text, group, pct(b.share())});
            }
            s.blocks.add(new Page.LootRows(rows, "BIOME", 0, "GROUP", "SHARE"));
            if (bs.size() > 1 && rows.size() < bs.size()) {
                List<String[]> chips = new ArrayList<>();
                List<String> all = new ArrayList<>();
                for (MeepediaIndex.BiomeSpawn b : bs) all.add(Names.pretty(b.biome().getPath()));
                all.sort(null);
                for (String a : all) chips.add(new String[]{a, null});
                s.blocks.add(new Page.Para("All biomes:"));
                s.blocks.add(new Page.Chips(chips));
            }
            spawn.add(s);
        }
        Set<String> fams = idx.mobStructures.getOrDefault(id, Set.of());
        Set<Identifier> trial = idx.mobTrialSpawners.getOrDefault(id, Set.of());
        if (!fams.isEmpty() || !trial.isEmpty()) {
            Page.Section s = new Page.Section("", "In structures", 1);
            List<String[]> chips = new ArrayList<>();
            for (String f : fams) {
                var fam = idx.families.get(f);
                chips.add(new String[]{fam != null ? fam.title : Names.pretty(f), "structure:" + f});
            }
            boolean trialChips = !trial.isEmpty() && !fams.contains("trial_chambers");
            if (trialChips) chips.add(new String[]{"Trial Chambers", idx.families.containsKey("trial_chambers") ? "structure:trial_chambers" : null});
            s.blocks.add(new Page.Para("Placed by these structures, or spawned there by them:"));
            s.blocks.add(new Page.Chips(chips));
            if (!trial.isEmpty()) s.blocks.add(new Page.Para(trial.stream().anyMatch(c -> c.getPath().contains("ominous"))
                    ? "Trial spawners can spawn it too, normal and ominous ones." : "Trial spawners can spawn it too."));
            spawn.add(s);
        }
        if (spawn.isEmpty()) {
            Page.Section s = new Page.Section("", "Spawning", 1);
            s.blocks.add(new Page.Para("It isn't on any biome's natural spawn list and no structure file places it. It can still appear in other ways, "
                    + "like spawners, raids, breeding, curing or special events."));
            spawn.add(s);
        }
        Page.Section sp = new Page.Section(Integer.toString(++n), "Spawning", 0);
        p.sections.add(sp);
        number(sp, spawn);
        p.sections.addAll(spawn);

        // ---------- Drops
        Identifier table = Identifier.fromNamespaceAndPath(Identifier.parse(id).getNamespace(), "entities/" + Identifier.parse(id).getPath());
        JsonObject lt = idx.entityLoot.get(table);
        List<String[]> drops = lt == null ? List.of() : drops(idx, lt);
        if (lt != null) {
            Page.Section s = new Page.Section(Integer.toString(++n), "Drops", 0);
            if (drops.isEmpty()) s.blocks.add(new Page.Para("Drops no items when killed."));
            else {
                s.blocks.add(new Page.Para("What it drops when killed. Looting raises most amounts and chances."));
                s.blocks.add(new Page.LootRows(drops, "ITEM", 0));
            }
            p.sections.add(s);
        }

        // ---------- Futter
        Identifier food = Identifier.fromNamespaceAndPath(Identifier.parse(id).getNamespace(), Identifier.parse(id).getPath() + "_food");
        var foods = idx.itemTags.getOrDefault(food, Set.of());
        if (!foods.isEmpty()) {
            Page.Section s = new Page.Section(Integer.toString(++n), "Food", 0);
            s.blocks.add(new Page.Para("The game lists these as its food. Depending on the mob, they're used to breed it, tame it or lure it."));
            List<String[]> items = new ArrayList<>();
            List<Item> sorted = new ArrayList<>(foods);
            sorted.sort(Comparator.comparing(Names::item));
            for (Item it : sorted) items.add(new String[]{Names.id(it), Names.item(it)});
            s.blocks.add(new Page.ItemChips(items, Math.max(0, sorted.size() - 20)));
            p.sections.add(s);
        }

        // ---------- Sounds
        List<Page.SoundBtn> sounds = sounds(id);
        if (!sounds.isEmpty()) {
            Page.Section s = new Page.Section(Integer.toString(++n), "Sounds", 0);
            s.blocks.add(new Page.Para("Click to listen."));
            s.blocks.add(new Page.Sounds(sounds));
            p.sections.add(s);
        }

        // ---------- Infobox
        AttributeSupplier a = Mobs.attributes(t);
        if (a != null) {
            double hp = a.getValue(Attributes.MAX_HEALTH);
            p.props.add(new String[]{"Health", PageBuilder.fmt(hp) + " (" + PageBuilder.fmt(hp / 2) + " ♥)"});
            double armor = a.getValue(Attributes.ARMOR);
            if (armor > 0) p.props.add(new String[]{"Armor", PageBuilder.fmt(armor)});
            if (a.hasAttribute(Attributes.ATTACK_DAMAGE)) p.props.add(new String[]{"Attack damage", PageBuilder.fmt(a.getValue(Attributes.ATTACK_DAMAGE))});
            p.props.add(new String[]{"Speed", String.format(Locale.ROOT, "%.2f", a.getValue(Attributes.MOVEMENT_SPEED))});
        }
        p.props.add(new String[]{"Size", PageBuilder.fmt(t.getWidth()) + " × " + PageBuilder.fmt(t.getHeight()) + " blocks"});
        p.props.add(new String[]{"Spawn category", Mobs.categoryName(t.getCategory())});
        p.props.add(new String[]{"Fire immune", t.fireImmune() ? "Yes" : "No"});
        p.props.add(new String[]{"ID", Identifier.parse(id).getPath()});
        return p;
    }

    private static void number(Page.Section parent, List<Page.Section> subs) {
        int i = 0;
        for (Page.Section s : subs) s.num = parent.num + "." + ++i;
    }

    private static String catWord(String cat) {
        return switch (cat) {
            case "monster" -> "monster";
            case "creature" -> "animal";
            case "ambient" -> "ambient";
            default -> cat.replace('_', ' ');
        };
    }

    static String pct(double v) {
        double p = v * 100;
        if (p >= 99.95) return "100%";
        if (p >= 10) return Math.round(p) + "%";
        if (p >= 1) return String.format(Locale.ROOT, "%.1f%%", p);
        return String.format(Locale.ROOT, "%.2f%%", p);
    }

    // ---------- Sounds: alle Sound-Events „entity.<id>.…“

    private static final List<String> SOUND_ORDER = List.of("ambient", "hurt", "death", "step", "attack", "angry", "eat", "shoot", "jump", "swim");

    public static List<Page.SoundBtn> sounds(String id) {
        Identifier i = Identifier.parse(id);
        String prefix = "entity." + i.getPath() + ".";
        List<Page.SoundBtn> out = new ArrayList<>();
        for (Identifier k : BuiltInRegistries.SOUND_EVENT.keySet()) {
            if (!k.getNamespace().equals(i.getNamespace()) || !k.getPath().startsWith(prefix)) continue;
            String rest = k.getPath().substring(prefix.length());
            out.add(new Page.SoundBtn(Names.pretty(rest.replace('.', '_')), k.toString(), 1f, 1f));
        }
        out.sort(Comparator.comparingInt((Page.SoundBtn b) -> {
            String l = b.label().toLowerCase(Locale.ROOT);
            for (int j = 0; j < SOUND_ORDER.size(); j++) if (l.startsWith(SOUND_ORDER.get(j))) return j;
            return SOUND_ORDER.size();
        }).thenComparing(Page.SoundBtn::label));
        return out.size() > 16 ? new ArrayList<>(out.subList(0, 16)) : out;
    }

    // ---------- Drops aus der Loot-Tabelle

    /** Zeilen: {Item-ID, Name (+ Hinweis), Menge, Chance, Link} */
    static List<String[]> drops(MeepediaIndex idx, JsonObject table) {
        List<String[]> rows = new ArrayList<>();
        if (!table.has("pools")) return rows;
        for (JsonElement pe : table.getAsJsonArray("pools")) {
            JsonObject pool = pe.getAsJsonObject();
            Cond pc = new Cond();
            conds(pool, pc);
            List<JsonObject> entries = new ArrayList<>();
            flatten(pool.getAsJsonArray("entries"), entries);
            double total = 0;
            for (JsonObject e : entries) total += e.has("weight") ? e.get("weight").getAsDouble() : 1;
            refs(idx, entries, pc, rows);
            for (JsonObject e : entries) {
                Cond c = pc.copy();
                conds(e, c);
                double share = entries.size() > 1 && total > 0 ? (e.has("weight") ? e.get("weight").getAsDouble() : 1) / total : 1;
                List<Item> items = new ArrayList<>();
                String type = str(e, "type");
                if (type.endsWith(":loot_table")) continue; // unten zusammengefasst
                if (type.endsWith(":item")) {
                    Identifier iid = Identifier.tryParse(str(e, "name"));
                    if (iid != null) BuiltInRegistries.ITEM.getOptional(iid).ifPresent(items::add);
                } else if (type.endsWith(":tag")) {
                    String tag = e.has("items") ? str(e, "items") : str(e, "name");
                    if (tag.startsWith("#")) tag = tag.substring(1);
                    Identifier ti = Identifier.tryParse(tag);
                    if (ti != null) items.addAll(idx.itemTags.getOrDefault(ti, Set.of()));
                    if (items.size() > 2) {
                        // viele Items aus einem Tag (z. B. 12 Musikplatten): eine Zeile „… (one of 12)“
                        items.sort(Comparator.comparing(Names::item));
                        int[] n = count(e, c);
                        String ch = pc.chance * share >= 0.999 && !c.special ? "each kill" : c.special ? "sometimes" : pct(c.chance * share);
                        String base = commonStart(items);
                        String text = (base.isEmpty() ? Names.pretty(ti.getPath()) : base) + " (one of " + items.size() + ")"
                                + (c.notes.isEmpty() ? "" : "  \u00b7  " + String.join(", ", c.notes));
                        rows.add(new String[]{Names.id(items.get(0)), text, n[0] == n[1] ? Integer.toString(n[1]) : n[0] + "\u2013" + n[1], ch, Names.id(items.get(0))});
                        continue;
                    }
                    if (items.size() > 1) share /= items.size(); // „expand“: eines davon
                }
                if (items.isEmpty()) continue;
                int[] n = count(e, c);
                double chance = c.chance * share;
                for (Item it : items) {
                    String name = Names.item(it);
                    List<String> notes = new ArrayList<>(c.notes);
                    String amount = n[0] == n[1] ? Integer.toString(n[1]) : n[0] + "–" + n[1];
                    String ch = chance >= 0.999 ? (c.special ? "sometimes" : "each kill") : pct(chance);
                    if (c.special) notes.add("special cases");
                    String text = name + (notes.isEmpty() ? "" : "  ·  " + String.join(", ", notes));
                    rows.add(new String[]{Names.id(it), text, amount, ch, Names.id(it)});
                }
            }
        }
        return rows;
    }

    /**
     * Verweise auf andere Loot-Tabellen (Schaf → Wolle je nach Farbe). Viele Verweise: eine Zeile mit dem gemeinsamen
     * Namen („Wool“) statt 16; wenige: deren Drops einzeln.
     */
    private static void refs(MeepediaIndex idx, List<JsonObject> entries, Cond pc, List<String[]> rows) {
        List<List<String[]>> sub = new ArrayList<>();
        for (JsonObject e : entries) {
            if (!str(e, "type").endsWith(":loot_table") || !e.has("value") || !e.get("value").isJsonPrimitive()) continue;
            Identifier ref = Identifier.tryParse(e.get("value").getAsString());
            JsonObject t = ref == null ? null : idx.entityLoot.get(ref);
            if (t != null) sub.add(drops(idx, t));
        }
        if (sub.isEmpty()) return;
        if (sub.size() <= 2) {
            for (List<String[]> l : sub) for (String[] r : l) rows.add(new String[]{r[0], r[1], r[2], "sometimes", r[4]});
            return;
        }
        // gemeinsames Ende der Namen: „White Wool“, „Orange Wool“ → „Wool“
        List<String> names = new ArrayList<>();
        String[] first = null;
        for (List<String[]> l : sub) if (!l.isEmpty()) {
            if (first == null) first = l.get(0);
            names.add(l.get(0)[1].split("  \u00b7  ")[0]);
        }
        if (first == null) return;
        String common = names.get(0);
        for (String n : names) while (!common.isEmpty() && !n.endsWith(common)) common = common.contains(" ") ? common.substring(common.indexOf(' ') + 1) : "";
        String label = (common.isBlank() ? names.get(0) : common.trim()) + "  \u00b7  depends on its variant";
        rows.add(new String[]{first[0], label, first[2], "sometimes", first[4]});
    }

    /** Bedingungen in Worte: Chance, Hinweise, „Sonderfall“. */
    private static final class Cond {
        double chance = 1;
        List<String> notes = new ArrayList<>();
        boolean special;
        boolean cookedIfBurning;

        Cond copy() {
            Cond c = new Cond();
            c.chance = chance;
            c.notes = new ArrayList<>(notes);
            c.special = special;
            c.cookedIfBurning = cookedIfBurning;
            return c;
        }
    }

    private static void conds(JsonObject o, Cond c) {
        for (String k : new String[]{"condition", "conditions"}) {
            if (!o.has(k)) continue;
            JsonElement v = o.get(k);
            if (v.isJsonArray()) for (JsonElement x : v.getAsJsonArray()) cond(x, c);
            else cond(v, c);
        }
    }

    private static void cond(JsonElement el, Cond c) {
        if (!el.isJsonObject()) {
            c.special = true;
            return;
        }
        JsonObject o = el.getAsJsonObject();
        String type = str(o, "type");
        if (type.isEmpty()) type = str(o, "condition");
        type = type.replace("minecraft:", "");
        switch (type) {
            case "all_of" -> {
                for (JsonElement t : o.getAsJsonArray("terms")) cond(t, c);
            }
            case "killed_by_player" -> c.notes.add("player kill");
            case "random_chance" -> {
                JsonElement ch = o.get("chance");
                if (ch != null && ch.isJsonPrimitive()) c.chance *= ch.getAsDouble();
                else c.special = true;
            }
            case "random_chance_with_enchanted_bonus" -> {
                JsonElement ch = o.get("unenchanted_chance");
                if (ch != null && ch.isJsonPrimitive()) c.chance *= ch.getAsDouble();
                else c.special = true;
            }
            case "entity_properties" -> {
                String who = str(o, "entity");
                JsonObject pred = o.getAsJsonObject("predicate");
                String et = pred != null && pred.has("minecraft:entity_type") && pred.get("minecraft:entity_type").isJsonPrimitive() ? pred.get("minecraft:entity_type").getAsString() : null;
                String self = who.equals("this") ? describeSelf(pred) : null;
                if (self != null) {
                    c.notes.add(self);
                } else if (pred != null && pred.size() == 1 && et != null && (who.equals("attacker") || who.equals("killer") || who.equals("direct_attacker"))) {
                    String n = et.startsWith("#") ? Names.pretty(Identifier.parse(et.substring(1)).getPath()) : Names.entity(et);
                    c.notes.add(et.startsWith("#") ? "killed by any of the " + n : "killed by a " + n);
                } else c.special = true;
            }
            default -> c.special = true;
        }
    }

    /** Gemeinsamer Anfang der Namen, wortweise: „Music Disc (13)“, „Music Disc (Cat)“ → „Music Disc“ */
    private static String commonStart(List<Item> items) {
        String[] first = Names.item(items.get(0)).split(" ");
        int k = first.length;
        for (Item it : items) {
            String[] w = Names.item(it).split(" ");
            int j = 0;
            while (j < Math.min(k, w.length) && w[j].equals(first[j])) j++;
            k = j;
        }
        return String.join(" ", java.util.Arrays.copyOf(first, k)).trim();
    }

    /** „as a baby riding a Chicken“ – nur für Prädikate, die sich sicher in Worte fassen lassen, sonst null. */
    private static String describeSelf(JsonObject pred) {
        if (pred == null) return null;
        List<String> parts = new ArrayList<>();
        for (var e : pred.entrySet()) {
            switch (e.getKey()) {
                case "minecraft:flags" -> {
                    if (!e.getValue().isJsonObject()) return null;
                    for (var f : e.getValue().getAsJsonObject().entrySet()) {
                        boolean on = f.getValue().isJsonPrimitive() && f.getValue().getAsBoolean();
                        switch (f.getKey()) {
                            case "is_baby" -> parts.add(0, on ? "as a baby" : "as an adult");
                            case "is_on_fire" -> parts.add(on ? "while burning" : "while not burning");
                            default -> {
                                return null;
                            }
                        }
                    }
                }
                case "minecraft:vehicle" -> {
                    JsonElement ve = e.getValue().isJsonObject() ? e.getValue().getAsJsonObject().get("minecraft:entity_type") : null;
                    if (ve == null || !ve.isJsonPrimitive() || ve.getAsString().startsWith("#") || e.getValue().getAsJsonObject().size() != 1) return null;
                    parts.add("riding a " + Names.entity(ve.getAsString()));
                }
                default -> {
                    return null;
                }
            }
        }
        return parts.isEmpty() ? null : String.join(" ", parts);
    }

    private static int[] count(JsonObject e, Cond c) {
        int[] r = {1, 1};
        for (String key : new String[]{"modifier", "functions"}) {
            if (!e.has(key)) continue;
            JsonElement m = e.get(key);
            JsonArray list = new JsonArray();
            if (m.isJsonArray()) list = m.getAsJsonArray();
            else if (m.isJsonObject()) list.add(m);
            for (JsonElement fe : list) {
                if (!fe.isJsonObject()) continue;
                JsonObject f = fe.getAsJsonObject();
                String t = str(f, "type").replace("minecraft:", "");
                if (t.equals("set_count") && f.has("count") && !f.has("condition") && !f.has("conditions")) {
                    JsonElement cn = f.get("count");
                    if (cn.isJsonPrimitive()) r[0] = r[1] = (int) cn.getAsDouble();
                    else {
                        JsonObject co = cn.getAsJsonObject();
                        if (co.has("min") && co.has("max") && co.get("min").isJsonPrimitive() && co.get("max").isJsonPrimitive()) {
                            r[0] = Math.max(0, (int) Math.floor(co.get("min").getAsDouble()));
                            r[1] = (int) Math.ceil(co.get("max").getAsDouble());
                        } else if (co.has("value") && co.get("value").isJsonPrimitive()) r[0] = r[1] = co.get("value").getAsInt();
                    }
                } else if (t.equals("furnace_smelt")) {
                    if (!c.notes.contains("cooked if it was burning")) c.notes.add("cooked if it was burning");
                }
            }
        }
        return r;
    }

    private static void flatten(JsonArray arr, List<JsonObject> out) {
        if (arr == null) return;
        for (JsonElement el : arr) {
            JsonObject e = el.getAsJsonObject();
            if (e.has("children")) flatten(e.getAsJsonArray("children"), out);
            else out.add(e);
        }
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }
}
