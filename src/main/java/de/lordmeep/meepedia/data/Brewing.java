package de.lordmeep.meepedia.data;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;

/**
 * Brauen aus den Rezepten des Spiels (seit 26.3 sind Braurezepte normale Daten): welche Flasche mit welcher Zutat zu
 * welcher wird. Daraus der kürzeste Weg von der Wasserflasche zu jedem Trank, und was man danach noch daraus machen kann.
 */
public final class Brewing {
    /** Eine Braustufe: Flasche (Item + einer der Tränke) + Zutat → neue Flasche */
    public record Mix(Item in, Set<Identifier> inPotions, List<Item> reagents, Item out, Identifier outPotion) {
        public boolean takes(Bottle s) {
            return in == s.item() && inPotions.contains(s.potion());
        }
    }

    /** eine Flasche: Potion, Splash oder Lingering, mit Trank */
    public record Bottle(Item item, Identifier potion) {
        /** Kennung für das Item-Icon: „minecraft:potion#minecraft:strength“ */
        public String icon() {
            return BuiltInRegistries.ITEM.getKey(item) + "#" + potion;
        }
    }

    public record Step(Bottle from, Mix mix, Bottle to) {}

    /** Alle Tränke gleichen Namens (Strength, Long Strength, Strength II) */
    public static final class Family {
        public final String name;
        public Identifier root;
        /** "Helpful", "Harmful", "Base" */
        public String group;
        public List<Step> path = List.of();

        Family(String name) {
            this.name = name;
        }

        public Bottle state() {
            return new Bottle(Items.POTION, root);
        }
    }

    public static final Identifier WATER = Identifier.withDefaultNamespace("water");
    public static final String[] GROUPS = {"Base", "Helpful", "Harmful"};

    public final List<Mix> mixes = new ArrayList<>();
    public final List<Item> fuels = new ArrayList<>();
    public final Map<String, Family> families = new LinkedHashMap<>();
    private final Map<Bottle, Integer> dist = new HashMap<>();
    private final Map<Bottle, Step> prev = new HashMap<>();

    // ------------------------------------------------------------------ Lesen

    void add(JsonObject o, Function<Identifier, Set<Item>> itemTag, Function<Identifier, Set<Identifier>> potionTag) {
        if (!o.has("input") || !o.has("output") || !o.has("reagent")) return;
        JsonObject in = o.getAsJsonObject("input"), out = o.getAsJsonObject("output");
        List<Item> inItems = items(in.has("item") ? in.get("item") : in.get("items"), itemTag);
        List<Item> reagents = items(o.getAsJsonObject("reagent").has("item") ? o.getAsJsonObject("reagent").get("item") : o.getAsJsonObject("reagent").get("items"), itemTag);
        Set<Identifier> inPotions = new LinkedHashSet<>();
        if (in.has("potion_contents") && in.get("potion_contents").isJsonObject()) {
            JsonElement p = in.getAsJsonObject("potion_contents").get("potions");
            if (p == null) p = in.getAsJsonObject("potion_contents").get("potion");
            inPotions.addAll(ids(p, potionTag));
        }
        Item outItem = item(out.has("id") ? out.get("id").getAsString() : out.has("item") ? out.get("item").getAsString() : "");
        Identifier outPotion = null;
        if (out.has("components") && out.getAsJsonObject("components").has("minecraft:potion_contents")) {
            JsonElement pc = out.getAsJsonObject("components").get("minecraft:potion_contents");
            if (pc.isJsonPrimitive()) outPotion = Identifier.tryParse(pc.getAsString());
            else if (pc.isJsonObject() && pc.getAsJsonObject().has("potion")) outPotion = Identifier.tryParse(pc.getAsJsonObject().get("potion").getAsString());
        }
        if (outItem == null || outPotion == null || inPotions.isEmpty() || reagents.isEmpty()) return;
        for (Item i : inItems) mixes.add(new Mix(i, inPotions, reagents, outItem, outPotion));
    }

    private static List<Item> items(JsonElement e, Function<Identifier, Set<Item>> tag) {
        List<Item> l = new ArrayList<>();
        if (e == null) return l;
        if (e.isJsonArray()) {
            for (JsonElement x : e.getAsJsonArray()) l.addAll(items(x, tag));
        } else if (e.isJsonPrimitive()) {
            String s = e.getAsString();
            if (s.startsWith("#")) {
                Identifier t = Identifier.tryParse(s.substring(1));
                if (t != null) l.addAll(tag.apply(t));
            } else {
                Item i = item(s);
                if (i != null) l.add(i);
            }
        }
        return l;
    }

    private static List<Identifier> ids(JsonElement e, Function<Identifier, Set<Identifier>> tag) {
        List<Identifier> l = new ArrayList<>();
        if (e == null) return l;
        if (e.isJsonArray()) {
            for (JsonElement x : e.getAsJsonArray()) l.addAll(ids(x, tag));
        } else if (e.isJsonPrimitive()) {
            String s = e.getAsString();
            Identifier id = Identifier.tryParse(s.startsWith("#") ? s.substring(1) : s);
            if (id == null) return l;
            if (s.startsWith("#")) l.addAll(tag.apply(id));
            else l.add(id);
        }
        return l;
    }

    private static Item item(String id) {
        Identifier i = Identifier.tryParse(id);
        return i != null && BuiltInRegistries.ITEM.containsKey(i) ? BuiltInRegistries.ITEM.getValue(i) : null;
    }

    // ------------------------------------------------------------------ Auswerten

    void finish(MeepediaIndex idx) {
        for (Item i : BuiltInRegistries.ITEM) {
            try {
                if (idx.components(i).has(DataComponents.BREWING_FUEL)) fuels.add(i);
            } catch (Throwable ignored) {
            }
        }
        // Breitensuche ab der Wasserflasche: so wenig Schritte wie möglich
        Bottle start = new Bottle(Items.POTION, WATER);
        dist.put(start, 0);
        ArrayDeque<Bottle> q = new ArrayDeque<>();
        q.add(start);
        while (!q.isEmpty()) {
            Bottle s = q.poll();
            for (Mix m : mixes) {
                if (!m.takes(s)) continue;
                Bottle t = new Bottle(m.out(), m.outPotion());
                if (dist.containsKey(t)) continue;
                dist.put(t, dist.get(s) + 1);
                prev.put(t, new Step(s, m, t));
                q.add(t);
            }
        }
        // Familien: alle trinkbaren Tränke gleichen Namens; Anfang = der am schnellsten erreichbare
        List<Bottle> reached = new ArrayList<>(dist.keySet());
        reached.sort((a, b) -> dist.get(a) - dist.get(b));
        for (Bottle s : reached) {
            if (s.item() != Items.POTION || s.potion().equals(WATER)) continue;
            Potion p = potion(s.potion());
            if (p == null) continue;
            Family f = families.computeIfAbsent(p.name(), Family::new);
            boolean better = f.root == null || dist.get(s).equals(dist.get(new Bottle(Items.POTION, f.root))) && s.potion().getPath().equals(p.name());
            if (better) {
                f.root = s.potion();
                f.path = pathTo(s);
                f.group = group(p);
            }
        }
    }

    /** Kürzester Weg von der Wasserflasche zu dieser Flasche (leer, wenn man sie nicht brauen kann) */
    public List<Step> path(Bottle s) {
        return pathTo(s);
    }

    private List<Step> pathTo(Bottle s) {
        List<Step> l = new ArrayList<>();
        for (Step st = prev.get(s); st != null; st = prev.get(st.from())) l.add(0, st);
        return l;
    }

    private static String group(Potion p) {
        if (p.getEffects().isEmpty()) return "Base";
        for (MobEffectInstance e : p.getEffects()) if (e.getEffect().value().getCategory() == MobEffectCategory.BENEFICIAL) return "Helpful";
        return "Harmful";
    }

    /** Was man aus einer Flasche weiter brauen kann */
    public List<Mix> from(Bottle s) {
        List<Mix> l = new ArrayList<>();
        for (Mix m : mixes) if (m.takes(s)) l.add(m);
        return l;
    }

    public static Potion potion(Identifier id) {
        return id != null && BuiltInRegistries.POTION.containsKey(id) ? BuiltInRegistries.POTION.getValue(id) : null;
    }

    public boolean reachable(Bottle s) {
        return dist.containsKey(s);
    }
}
