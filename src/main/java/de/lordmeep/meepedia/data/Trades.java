package de.lordmeep.meepedia.data;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.resources.Identifier;

/**
 * Villager-Handel aus den Spieldaten (seit 26.x Daten: trade_set → Tag → villager_trade). Je Beruf die Stufen mit allen
 * möglichen Angeboten und wie viele davon ein Villager bekommt.
 */
public final class Trades {
    /** Ein Item im Handel: Item-ID (bei Tränken mit „#potion“), Anzahl (0 = hängt vom Angebot ab) */
    public record Stack(String item, int count) {}

    /** Ein Angebot: was der Villager will, was er gibt, wie oft, wie viel XP; note = Besonderheit („random enchanted book“) */
    public record Trade(Identifier id, List<Stack> wants, Stack gives, int maxUses, int xp, String note, boolean special, String only, String enchOptions, String doubleTag) {
        /** zufälliges verzaubertes Buch: Liste aller möglichen Bücher mit Preisen */
        public boolean bookList() {
            return enchOptions != null && gives.item().endsWith("enchanted_book");
        }
    }

    /** Eine Stufe (oder beim Wandering Trader eine Gruppe): so viele Angebote zieht der Villager aus der Liste */
    public record Level(String key, int amount, List<Trade> trades) {}

    public static final class Prof {
        public final String id; // „minecraft:librarian“
        public final List<Level> levels = new ArrayList<>();

        Prof(String id) {
            this.id = id;
        }

        public String path() {
            return id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        }
    }

    public final Map<String, Prof> profs = new LinkedHashMap<>();

    // ------------------------------------------------------------------ Lesen

    void build(Map<Identifier, JsonElement> sets, Map<Identifier, JsonArray> tags, Map<Identifier, JsonElement> trades) {
        List<Identifier> ids = new ArrayList<>(sets.keySet());
        ids.sort((a, b) -> a.toString().compareTo(b.toString()));
        for (Identifier sid : ids) {
            String path = sid.getPath();
            int slash = path.indexOf('/');
            if (slash < 0) continue;
            String prof = sid.getNamespace() + ":" + path.substring(0, slash), level = path.substring(slash + 1);
            if (!sets.get(sid).isJsonObject()) continue;
            JsonObject o = sets.get(sid).getAsJsonObject();
            int amount = o.has("amount") && o.get("amount").isJsonPrimitive() ? o.get("amount").getAsInt() : 2;
            List<Trade> list = new ArrayList<>();
            for (Identifier tid : resolve(o.get("trades"), tags, new HashSet<>())) {
                JsonElement t = trades.get(tid);
                if (t != null && t.isJsonObject()) {
                    try {
                        list.add(trade(tid, t.getAsJsonObject()));
                    } catch (Exception ignored) {
                    }
                }
            }
            if (list.isEmpty()) continue;
            profs.computeIfAbsent(prof, Prof::new).levels.add(new Level(level, Math.min(amount, list.size()), list));
        }
        // Stufen in Spiel-Reihenfolge: level_1 … level_5; Wandering Trader: buying, common, uncommon
        for (Prof p : profs.values()) p.levels.sort((a, b) -> order(a.key) - order(b.key));
    }

    private static int order(String k) {
        if (k.startsWith("level_")) {
            try {
                return Integer.parseInt(k.substring(6));
            } catch (NumberFormatException e) {
                return 50;
            }
        }
        return switch (k) {
            case "buying" -> 10;
            case "common" -> 11;
            case "uncommon" -> 12;
            default -> 60;
        };
    }

    private static List<Identifier> resolve(JsonElement e, Map<Identifier, JsonArray> tags, Set<Identifier> seen) {
        List<Identifier> out = new ArrayList<>();
        if (e == null) return out;
        if (e.isJsonArray()) {
            for (JsonElement x : e.getAsJsonArray()) out.addAll(resolve(x, tags, seen));
            return out;
        }
        if (e.isJsonObject() && e.getAsJsonObject().has("id")) return resolve(e.getAsJsonObject().get("id"), tags, seen);
        if (!e.isJsonPrimitive()) return out;
        String s = e.getAsString();
        if (s.startsWith("#")) {
            Identifier t = Identifier.tryParse(s.substring(1));
            if (t == null || !seen.add(t) || !tags.containsKey(t)) return out;
            for (JsonElement x : tags.get(t)) out.addAll(resolve(x, tags, seen));
        } else {
            Identifier i = Identifier.tryParse(s);
            if (i != null && !out.contains(i)) out.add(i);
        }
        return out;
    }

    private static Trade trade(Identifier id, JsonObject o) {
        List<Stack> wants = new ArrayList<>();
        wants.add(stack(o.getAsJsonObject("wants")));
        if (o.has("additional_wants") && o.get("additional_wants").isJsonObject()) wants.add(stack(o.getAsJsonObject("additional_wants")));
        Stack gives = stack(o.getAsJsonObject("gives"));
        int uses = o.has("max_uses") ? o.get("max_uses").getAsInt() : 4;
        int xp = o.has("xp") ? o.get("xp").getAsInt() : 1;
        String note = null, options = null;
        boolean special = false;
        String dbl = o.has("double_trade_price_enchantments") && o.get("double_trade_price_enchantments").isJsonPrimitive() ? o.get("double_trade_price_enchantments").getAsString() : null;
        String giveItem = gives.item();
        List<JsonObject> mods = new ArrayList<>();
        if (o.has("given_item_modifier")) {
            JsonElement m = o.get("given_item_modifier");
            if (m.isJsonArray()) {
                for (JsonElement x : m.getAsJsonArray()) if (x.isJsonObject()) mods.add(x.getAsJsonObject());
            } else if (m.isJsonObject()) mods.add(m.getAsJsonObject());
        }
        for (JsonObject m : mods) {
            String type = m.has("type") ? m.get("type").getAsString().replace("minecraft:", "") : "";
            switch (type) {
                case "enchant_randomly" -> {
                    if (m.has("options") && m.get("options").isJsonPrimitive()) options = m.get("options").getAsString();
                    note = "random enchantment";
                    special = true;
                }
                case "enchant_with_levels" -> {
                    note = "random enchantments";
                    special = true;
                }
                case "exploration_map" -> {
                    String dec = m.has("decoration") ? m.get("decoration").getAsString() : "";
                    note = "to the nearest " + Names.pretty(dec.contains(":") ? dec.substring(dec.indexOf(':') + 1) : dec);
                    special = true;
                }
                case "set_random_dyes" -> note = "random color";
                case "set_potion" -> {
                    if (m.has("id")) gives = new Stack(gives.item() + "#" + m.get("id").getAsString(), gives.count());
                }
                case "set_random_potion" -> {
                    note = "random effect";
                    special = true;
                }
                case "set_stew_effect" -> note = "random effect";
                default -> {
                }
            }
        }
        String only = null;
        if (o.has("merchant_predicate")) {
            // Kartenhändler: manche Karten nur bei Villagern aus bestimmten Dörfern
            List<String> vs = new ArrayList<>();
            collectVariants(o.get("merchant_predicate"), vs);
            if (!vs.isEmpty()) {
                StringBuilder b = new StringBuilder();
                for (int i = 0; i < vs.size(); i++) b.append(i == 0 ? "" : i == vs.size() - 1 ? " or " : ", ").append(Names.pretty(vs.get(i)).toLowerCase(java.util.Locale.ROOT));
                only = b.toString();
            }
        }
        return new Trade(id, wants, gives, uses, xp, note, special, only, options, dbl);
    }

    /** Dorf-Typen aus „minecraft:villager/variant“ irgendwo im Prädikat */
    private static void collectVariants(JsonElement e, List<String> out) {
        if (e == null) return;
        if (e.isJsonObject()) {
            for (var en : e.getAsJsonObject().entrySet()) {
                if (en.getKey().equals("minecraft:villager/variant")) {
                    JsonElement v = en.getValue();
                    if (v.isJsonArray()) {
                        for (JsonElement x : v.getAsJsonArray()) if (x.isJsonPrimitive()) out.add(strip(x.getAsString()));
                    } else if (v.isJsonPrimitive()) out.add(strip(v.getAsString()));
                } else collectVariants(en.getValue(), out);
            }
        } else if (e.isJsonArray()) for (JsonElement x : e.getAsJsonArray()) collectVariants(x, out);
    }

    private static String strip(String s) {
        return s.contains(":") ? s.substring(s.indexOf(':') + 1) : s;
    }

    private static Stack stack(JsonObject o) {
        String id = o.has("id") ? o.get("id").getAsString() : "minecraft:air";
        int count = o.has("count") ? o.get("count").getAsInt() : 1;
        if (o.has("components") && o.getAsJsonObject("components").has("minecraft:potion_contents")) {
            JsonElement pc = o.getAsJsonObject("components").get("minecraft:potion_contents");
            String p = pc.isJsonPrimitive() ? pc.getAsString() : pc.isJsonObject() && pc.getAsJsonObject().has("potion") ? pc.getAsJsonObject().get("potion").getAsString() : null;
            if (p != null) id = id + "#" + (p.contains(":") ? p : "minecraft:" + p);
        }
        if (!id.contains(":")) id = "minecraft:" + id;
        return new Stack(id, count);
    }

    // ------------------------------------------------------------------ Abfragen

    /** Wo man ein Item kaufen kann: Beruf + Stufe + Angebot */
    public record Seller(Prof prof, Level level, Trade trade) {}

    public List<Seller> sellers(String q) {
        List<Seller> out = new ArrayList<>();
        for (Prof p : profs.values())
            for (Level l : p.levels)
                for (Trade t : l.trades) {
                    String base = t.gives().item().contains("#") ? t.gives().item().substring(0, t.gives().item().indexOf('#')) : t.gives().item();
                    if (base.equals("minecraft:emerald")) continue;
                    String name = itemName(t.gives().item()).toLowerCase(java.util.Locale.ROOT);
                    String note = t.note() == null ? "" : t.note().toLowerCase(java.util.Locale.ROOT);
                    if (name.contains(q) || note.contains(q) || base.contains(q.replace(' ', '_'))) out.add(new Seller(p, l, t));
                }
        return out;
    }

    /** Anzeigename eines Handels-Items (Tränke mit ihrem Trank) */
    private static final Map<String, String> NAMES = new java.util.concurrent.ConcurrentHashMap<>();

    public static String itemName(String id) {
        return NAMES.computeIfAbsent(id, Trades::nameOf);
    }

    private static String nameOf(String id) {
        int h = id.indexOf('#');
        Identifier i = Identifier.tryParse(h < 0 ? id : id.substring(0, h));
        if (i == null || !net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(i)) return id;
        var it = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(i);
        if (h >= 0) {
            Identifier p = Identifier.tryParse(id.substring(h + 1));
            if (p != null) return de.lordmeep.meepedia.BrewView.pageTitle(new Brewing.Bottle(it, p));
        }
        return Names.item(it);
    }
}
