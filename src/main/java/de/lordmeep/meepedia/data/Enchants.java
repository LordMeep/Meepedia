package de.lordmeep.meepedia.data;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Verzauberungen aus den Spieldaten: höchste Stufe, Tags (tradeable, treasure, double_trade_price …). */
public final class Enchants {
    public record Ench(Identifier id, int maxLevel, JsonObject json) {}

    public final Map<Identifier, Ench> all = new LinkedHashMap<>();
    public final Map<Identifier, Set<Identifier>> tags = new LinkedHashMap<>();

    void build(Map<Identifier, JsonElement> raw, Map<Identifier, JsonArray> rawTags) {
        List<Identifier> ids = new ArrayList<>(raw.keySet());
        ids.sort((a, b) -> a.toString().compareTo(b.toString()));
        for (Identifier id : ids) {
            JsonElement e = raw.get(id);
            if (!e.isJsonObject()) continue;
            JsonObject o = e.getAsJsonObject();
            int max = o.has("max_level") ? o.get("max_level").getAsInt() : 1;
            all.put(id, new Ench(id, max, o));
        }
        for (Identifier t : rawTags.keySet()) tags.put(t, resolve(t, rawTags, new HashSet<>()));
    }

    private static Set<Identifier> resolve(Identifier tag, Map<Identifier, JsonArray> raw, Set<Identifier> seen) {
        Set<Identifier> out = new LinkedHashSet<>();
        if (!seen.add(tag) || !raw.containsKey(tag)) return out;
        for (JsonElement v : raw.get(tag)) {
            String s = v.isJsonObject() && v.getAsJsonObject().has("id") ? v.getAsJsonObject().get("id").getAsString() : v.isJsonPrimitive() ? v.getAsString() : null;
            if (s == null) continue;
            if (s.startsWith("#")) {
                Identifier t = Identifier.tryParse(s.substring(1));
                if (t != null) out.addAll(resolve(t, raw, seen));
            } else {
                Identifier i = Identifier.tryParse(s);
                if (i != null) out.add(i);
            }
        }
        return out;
    }

    /** „#minecraft:tradeable“ oder eine einzelne Verzauberung → Liste */
    public Set<Identifier> set(String ref) {
        if (ref == null) return Set.of();
        if (ref.startsWith("#")) {
            Identifier t = Identifier.tryParse(ref.substring(1));
            return t == null ? Set.of() : tags.getOrDefault(t, Set.of());
        }
        Identifier i = Identifier.tryParse(ref);
        return i == null ? Set.of() : Set.of(i);
    }

    private static final Map<Identifier, String> NAMES = new java.util.concurrent.ConcurrentHashMap<>();

    public static String name(Identifier id) {
        return NAMES.computeIfAbsent(id, Enchants::nameOf);
    }

    private static String nameOf(Identifier id) {
        String key = "enchantment." + id.getNamespace() + "." + id.getPath();
        try {
            String s = Component.translatable(key).getString();
            if (!s.equals(key) && !s.isBlank()) return s;
        } catch (Throwable ignored) {
        }
        return Names.pretty(id.getPath());
    }

    // ------------------------------------------------------------------ Auswertung

    /** Items aus „supported_items“ / „primary_items“ (Tag, Item oder Liste) */
    public Set<net.minecraft.world.item.Item> items(MeepediaIndex idx, Ench e, String key) {
        Set<net.minecraft.world.item.Item> out = new LinkedHashSet<>();
        collectItems(idx, e.json().get(key), out);
        return out;
    }

    private static void collectItems(MeepediaIndex idx, JsonElement el, Set<net.minecraft.world.item.Item> out) {
        if (el == null) return;
        if (el.isJsonArray()) {
            for (JsonElement x : el.getAsJsonArray()) collectItems(idx, x, out);
            return;
        }
        if (!el.isJsonPrimitive()) return;
        String s = el.getAsString();
        if (s.startsWith("#")) {
            Identifier t = Identifier.tryParse(s.substring(1));
            if (t != null) out.addAll(idx.itemTags.getOrDefault(t, Set.of()));
        } else {
            Identifier i = Identifier.tryParse(s);
            if (i != null && net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(i)) out.add(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(i));
        }
    }

    /** Verzauberungen, die sich mit dieser nicht vertragen (ohne sie selbst) */
    public List<Identifier> conflicts(Ench e) {
        List<Identifier> out = new ArrayList<>();
        JsonElement ex = e.json().get("exclusive_set");
        if (ex == null) return out;
        List<String> refs = new ArrayList<>();
        if (ex.isJsonArray()) for (JsonElement x : ex.getAsJsonArray()) refs.add(x.getAsString());
        else if (ex.isJsonPrimitive()) refs.add(ex.getAsString());
        for (String r : refs) for (Identifier i : set(r)) if (!i.equals(e.id()) && !out.contains(i)) out.add(i);
        // auch umgekehrt: wer diese ausschließt
        for (Ench o : all.values()) {
            if (o == e || out.contains(o.id())) continue;
            JsonElement ox = o.json().get("exclusive_set");
            if (ox == null) continue;
            List<String> or = new ArrayList<>();
            if (ox.isJsonArray()) for (JsonElement x : ox.getAsJsonArray()) or.add(x.getAsString());
            else if (ox.isJsonPrimitive()) or.add(ox.getAsString());
            for (String r : or) if (set(r).contains(e.id())) out.add(o.id());
        }
        return out;
    }

    public boolean in(Identifier e, String tag) {
        return set("#minecraft:" + tag).contains(e);
    }

    /** Zaubertisch-Level einer Stufe: {min, max} aus min_cost/max_cost */
    public static int[] cost(Ench e, int level) {
        return new int[]{lin(e.json().get("min_cost"), level), lin(e.json().get("max_cost"), level)};
    }

    private static int lin(JsonElement el, int level) {
        if (el == null || !el.isJsonObject()) return 0;
        JsonObject o = el.getAsJsonObject();
        int base = o.has("base") ? o.get("base").getAsInt() : 0, per = o.has("per_level_above_first") ? o.get("per_level_above_first").getAsInt() : 0;
        return base + per * (level - 1);
    }

    public static int weight(Ench e) {
        return e.json().has("weight") ? e.json().get("weight").getAsInt() : 1;
    }

    public static int anvilCost(Ench e) {
        return e.json().has("anvil_cost") ? e.json().get("anvil_cost").getAsInt() : 1;
    }

    public static String rarity(int w) {
        return w >= 10 ? "Common" : w >= 5 ? "Uncommon" : w >= 2 ? "Rare" : "Very rare";
    }

    /** Preis beim Librarian (Emeralds) für eine Stufe: {min, max} wie im Spielcode */
    public static int[] bookPrice(int level, boolean doubled) {
        int lo = 2 + 3 * level, hi = 6 + 13 * level;
        if (doubled) {
            lo *= 2;
            hi *= 2;
        }
        return new int[]{Math.min(64, lo), Math.min(64, hi)};
    }

    /** „Swords, axes“ aus den Items einer Verzauberung */
    public static String itemKinds(Set<net.minecraft.world.item.Item> items, int max) {
        Map<String, Integer> kinds = new LinkedHashMap<>();
        for (var it : items) {
            String p = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(it).getPath();
            String k = p.contains("_") ? p.substring(p.lastIndexOf('_') + 1) : p;
            if (p.equals("fishing_rod")) k = "fishing rod";
            if (p.equals("carrot_on_a_stick") || p.equals("warped_fungus_on_a_stick")) k = "stick";
            kinds.merge(k, 1, Integer::sum);
        }
        if (kinds.size() > max) return "Many items (" + items.size() + ")";
        List<String> l = new ArrayList<>();
        for (var e : kinds.entrySet()) {
            String k = e.getKey();
            String pl = e.getValue() > 1 ? plural(k) : k;
            l.add(l.isEmpty() ? Character.toUpperCase(pl.charAt(0)) + pl.substring(1) : pl);
        }
        return String.join(", ", l);
    }

    private static String plural(String k) {
        if (k.endsWith("s")) return k;
        if (k.equals("axe")) return "axes";
        return k + "s";
    }

    public static String roman(int n) {
        return switch (n) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            default -> String.valueOf(n);
        };
    }
}
