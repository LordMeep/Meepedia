package de.lordmeep.meepedia.page;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import de.lordmeep.meepedia.data.MeepediaIndex;
import de.lordmeep.meepedia.data.Names;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

/**
 * Wertet die Block-Loot-Tabelle so aus, wie sie beim normalen Abbauen (ohne Silk Touch, ohne Schere)
 * und mit Silk Touch greift. Zufällige Bedingungen (Fortune-Chance, Block-Zustand) zählen als „kann“.
 */
public final class Drops {
    private Drops() {}

    /** Ein mögliches Drop-Item mit Menge; maybe = nur mit Glück oder in bestimmtem Zustand. */
    public record Drop(Item item, int min, int max, boolean maybe) {}

    public record Result(List<Drop> normal, List<Drop> silk, List<Drop> shears, boolean known) {
        public boolean normalIsSelf(Item self) {
            return normal.size() == 1 && normal.get(0).item() == self;
        }

        public boolean silkGivesSelf(Item self) {
            return gives(silk, self) && !gives(normal, self);
        }

        public boolean shearsGiveSelf(Item self) {
            return gives(shears, self) && !gives(normal, self);
        }

        private static boolean gives(List<Drop> l, Item self) {
            return l.stream().anyMatch(d -> d.item() == self);
        }

        /** „ With Silk Touch it drops itself.“ o. Ä., sonst leer. */
        public String extraNote(Item self) {
            if (!known) return "";
            boolean si = silkGivesSelf(self), sh = shearsGiveSelf(self);
            if (si && sh) return " With Silk Touch or shears it drops itself.";
            if (si) return " With Silk Touch it drops itself.";
            if (sh) return " With shears it drops itself.";
            return "";
        }
    }

    private enum T { YES, NO, MAYBE }

    private enum M { NORMAL, SILK, SHEARS }

    public static Result of(MeepediaIndex idx, Block block) {
        Identifier key = BuiltInRegistries.BLOCK.getKey(block);
        JsonObject table = idx.blockLoot.get(Identifier.fromNamespaceAndPath(key.getNamespace(), "blocks/" + key.getPath()));
        if (table == null) return new Result(List.of(), List.of(), List.of(), false);
        return new Result(eval(table, M.NORMAL), eval(table, M.SILK), eval(table, M.SHEARS), true);
    }

    private static List<Drop> eval(JsonObject table, M silk) {
        Map<Item, Drop> out = new LinkedHashMap<>();
        if (!table.has("pools")) return List.of();
        for (JsonElement pe : table.getAsJsonArray("pools")) {
            JsonObject pool = pe.getAsJsonObject();
            T pc = conds(pool, silk);
            if (pc == T.NO) continue;
            entries(pool.getAsJsonArray("entries"), silk, pc == T.MAYBE, out);
        }
        return new ArrayList<>(out.values());
    }

    private static void entries(JsonArray arr, M silk, boolean maybe, Map<Item, Drop> out) {
        if (arr == null) return;
        for (JsonElement el : arr) entry(el.getAsJsonObject(), silk, maybe, out);
    }

    /** @return ob dieser Eintrag sicher gegriffen hat (wichtig für „alternatives“). */
    private static T entry(JsonObject e, M silk, boolean maybe, Map<Item, Drop> out) {
        T c = conds(e, silk);
        if (c == T.NO) return T.NO;
        boolean m = maybe || c == T.MAYBE;
        String type = str(e, "type");
        if (type.endsWith(":alternatives")) {
            T result = T.NO;
            for (JsonElement ch : e.getAsJsonArray("children")) {
                T r = entry(ch.getAsJsonObject(), silk, m, out);
                if (r == T.YES) return c;
                if (r == T.MAYBE) result = T.MAYBE;
            }
            return result;
        }
        if (e.has("children")) {
            for (JsonElement ch : e.getAsJsonArray("children")) entry(ch.getAsJsonObject(), silk, m, out);
            return c;
        }
        if (type.endsWith(":item")) {
            Identifier id = Identifier.tryParse(str(e, "name"));
            Item it = id == null ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
            if (it == null) return c;
            int[] n = count(e);
            boolean mm = m || n[0] == 0;
            Drop old = out.get(it);
            if (old == null) out.put(it, new Drop(it, Math.max(1, n[0]), Math.max(1, n[1]), mm));
            else out.put(it, new Drop(it, Math.min(old.min(), Math.max(1, n[0])), Math.max(old.max(), n[1]), old.maybe() && mm));
            return c;
        }
        return c;
    }

    private static T conds(JsonObject o, M silk) {
        T r = T.YES;
        for (String k : new String[]{"condition", "conditions"}) {
            if (!o.has(k)) continue;
            JsonElement v = o.get(k);
            if (v.isJsonArray()) for (JsonElement x : v.getAsJsonArray()) r = and(r, cond(x, silk));
            else r = and(r, cond(v, silk));
        }
        return r;
    }

    private static T and(T a, T b) {
        if (a == T.NO || b == T.NO) return T.NO;
        if (a == T.MAYBE || b == T.MAYBE) return T.MAYBE;
        return T.YES;
    }

    private static T cond(JsonElement c, M silk) {
        if (c.isJsonPrimitive()) {
            String s = c.getAsString();
            if (s.endsWith("can_silk_touch")) return silk == M.SILK ? T.YES : T.NO;
            if (s.endsWith("can_shear")) return silk == M.SHEARS ? T.YES : T.NO;
            if (s.endsWith("survives_explosion")) return T.YES;
            return T.MAYBE;
        }
        if (!c.isJsonObject()) return T.MAYBE;
        JsonObject o = c.getAsJsonObject();
        String type = str(o, "condition");
        if (type.isEmpty()) type = str(o, "type");
        if (type.endsWith("inverted")) {
            T t = o.has("term") ? cond(o.get("term"), silk) : T.MAYBE;
            return t == T.YES ? T.NO : t == T.NO ? T.YES : T.MAYBE;
        }
        if (type.endsWith("any_of") || type.endsWith("all_of")) {
            boolean any = type.endsWith("any_of");
            T r = any ? T.NO : T.YES;
            JsonArray terms = o.has("terms") ? o.getAsJsonArray("terms") : new JsonArray();
            for (JsonElement t : terms) {
                T x = cond(t, silk);
                if (any) r = x == T.YES || r == T.YES ? T.YES : (x == T.MAYBE || r == T.MAYBE ? T.MAYBE : T.NO);
                else r = and(r, x);
            }
            return r;
        }
        if (type.endsWith("survives_explosion")) return T.YES;
        if (type.endsWith("match_tool")) {
            String p = o.toString().toLowerCase(Locale.ROOT);
            if (p.contains("silk_touch")) return silk == M.SILK ? T.YES : T.NO;
            if (p.contains("shears")) return silk == M.SHEARS ? T.YES : T.NO;
            return T.MAYBE;
        }
        return T.MAYBE; // table_bonus, random_chance, match_block, …
    }

    /** Grundmenge aus set_count ohne eigene Bedingung (Doppel-Slabs usw. bleiben außen vor). */
    private static int[] count(JsonObject e) {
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
                if (!str(f, "type").endsWith("set_count") || !f.has("count") || f.has("condition") || f.has("conditions")) continue;
                if (f.has("add") && f.get("add").getAsBoolean()) continue;
                JsonElement c = f.get("count");
                if (c.isJsonPrimitive()) r[0] = r[1] = (int) c.getAsDouble();
                else {
                    JsonObject co = c.getAsJsonObject();
                    if (co.has("min") && co.has("max") && co.get("min").isJsonPrimitive() && co.get("max").isJsonPrimitive()) {
                        r[0] = (int) Math.floor(co.get("min").getAsDouble());
                        r[1] = (int) Math.ceil(co.get("max").getAsDouble());
                    } else if (co.has("value") && co.get("value").isJsonPrimitive()) r[0] = r[1] = co.get("value").getAsInt();
                }
            }
        }
        return r;
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    // ---------- Text

    /** Kurz für die Tabelle: „drops the block“, „drops 4–9 Lapis Lazuli“, „can drop Flint“. */
    public static String shortText(Result r, Item self) {
        if (!r.known() || r.normal().isEmpty()) return "drops nothing";
        if (r.normalIsSelf(self)) return "drops the block";
        boolean allMaybe = r.normal().stream().allMatch(Drop::maybe);
        List<String> names = new ArrayList<>();
        List<Drop> order = new ArrayList<>(r.normal());
        order.sort((a, b) -> Boolean.compare(a.item() != self, b.item() != self));
        for (Drop d : order) {
            if (names.size() == 2) {
                names.add("\u2026");
                break;
            }
            names.add(d.item() == self ? "the block" : amount(d) + name(d));
        }
        return (allMaybe ? "can drop " : "drops ") + String.join(names.size() > 2 ? ", " : " or ", names);
    }

    /** Ganzer Satzteil für den Fließtext (ohne Punkt). */
    public static String sentence(Result r, Item self) {
        if (!r.known() || r.normal().isEmpty()) return "drops nothing";
        if (r.normalIsSelf(self)) return "drops itself";
        // Kies & Co.: meist sich selbst, manchmal etwas anderes
        Drop selfDrop = r.normal().stream().filter(d -> d.item() == self && !d.maybe()).findFirst().orElse(null);
        if (selfDrop != null && r.normal().stream().allMatch(d -> d.item() == self || d.maybe())) {
            List<String> other = new ArrayList<>();
            for (Drop d : r.normal()) if (d.item() != self) other.add(amount(d) + link(d));
            return "drops itself, or sometimes " + String.join(" or ", other) + " instead";
        }
        List<String> parts = new ArrayList<>();
        for (Drop d : r.normal()) {
            String n = d.item() == self ? "itself" : amount(d) + link(d);
            parts.add(d.maybe() ? n + " (sometimes)" : n);
        }
        String list = parts.size() == 1 ? parts.get(0) : String.join(", ", parts.subList(0, parts.size() - 1)) + " and " + parts.get(parts.size() - 1);
        return "drops " + list;
    }

    private static String link(Drop d) {
        return "[[" + Names.id(d.item()) + "|" + name(d) + "]]";
    }

    /** Name, bei mehreren Stück im Plural („3 Books“, aber „4 Redstone Dust“). */
    private static String name(Drop d) {
        String n = Names.item(d.item());
        if (d.max() <= 1) return n;
        String l = n.toLowerCase(Locale.ROOT);
        for (String no : new String[]{"s", "dust", "lazuli", "copper", "iron", "gold", "wheat", "netherite scrap", "glass", "wool", "debris"})
            if (l.endsWith(no)) return n;
        return n + "s";
    }

    private static String amount(Drop d) {
        if (d.min() == 1 && d.max() == 1) return "";
        return d.min() == d.max() ? d.min() + " " : d.min() + "–" + d.max() + " ";
    }
}
