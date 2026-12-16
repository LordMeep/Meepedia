package de.lordmeep.meepedia.data;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Alle Items, gruppiert wie im Kreativ-Inventar (dieselbe Reihenfolge). Jedes Item nur einmal: in der ersten Gruppe, in
 * der es vorkommt. Was in keiner Gruppe steht (Befehlsblöcke, technische Items), landet unter „Other“.
 */
public final class ItemCatalog {
    private ItemCatalog() {}

    public record Group(String id, String name, List<Item> items) {}

    private static List<Group> cached;
    /** true, wenn eine Gruppe nicht ganz gelesen werden konnte (im Hauptmenü). Dann die gespeicherte Liste nehmen. */
    private static boolean partial;

    private static final Object[][] TABS = {
            {CreativeModeTabs.BUILDING_BLOCKS, "building", "Building blocks"},
            {CreativeModeTabs.COLORED_BLOCKS, "colored", "Colored blocks"},
            {CreativeModeTabs.NATURAL_BLOCKS, "natural", "Natural blocks"},
            {CreativeModeTabs.FUNCTIONAL_BLOCKS, "functional", "Functional blocks"},
            {CreativeModeTabs.REDSTONE_BLOCKS, "redstone", "Redstone"},
            {CreativeModeTabs.TOOLS_AND_UTILITIES, "tools", "Tools & utilities"},
            {CreativeModeTabs.COMBAT, "combat", "Combat"},
            {CreativeModeTabs.FOOD_AND_DRINKS, "food", "Food & drinks"},
            {CreativeModeTabs.INGREDIENTS, "ingredients", "Ingredients"},
            {CreativeModeTabs.SPAWN_EGGS, "eggs", "Spawn eggs"},
            {CreativeModeTabs.OP_BLOCKS, "op", "Operator items"},
    };

    @SuppressWarnings("unchecked")
    public static synchronized List<Group> groups(MeepediaIndex idx) {
        if (cached != null) return cached;
        partial = false;
        Set<Item> seen = new LinkedHashSet<>();
        List<Group> out = new ArrayList<>();
        for (Object[] t : TABS) {
            List<Item> items = new ArrayList<>();
            try {
                CreativeModeTab tab = BuiltInRegistries.CREATIVE_MODE_TAB.getValueOrThrow((ResourceKey<CreativeModeTab>) t[0]);
                if (tab.hasAnyItems()) {
                    // in einer Welt hat das Spiel die Gruppen schon gefüllt
                    for (ItemStack st : tab.getDisplayItems()) if (!st.isEmpty() && seen.add(st.getItem())) items.add(st.getItem());
                } else collect(tab, idx, seen, items);
            } catch (Throwable e) {
                partial = true;
            }
            if (!items.isEmpty()) out.add(new Group((String) t[1], (String) t[2], items));
        }
        // Kreativ-Gruppen von Mods (nach den Vanilla-Gruppen)
        Set<Object> vanillaTabs = new java.util.HashSet<>();
        for (Object[] t : TABS) vanillaTabs.add(t[0]);
        for (var e : BuiltInRegistries.CREATIVE_MODE_TAB.entrySet()) {
            if (vanillaTabs.contains(e.getKey()) || e.getKey().identifier().getNamespace().equals("minecraft")) continue;
            CreativeModeTab tab = e.getValue();
            if (tab.getType() != CreativeModeTab.Type.CATEGORY) continue;
            List<Item> items = new ArrayList<>();
            try {
                if (tab.hasAnyItems()) {
                    for (ItemStack st : tab.getDisplayItems()) if (!st.isEmpty() && seen.add(st.getItem())) items.add(st.getItem());
                } else collect(tab, idx, seen, items);
            } catch (Throwable ex) {
                partial = true;
            }
            String name;
            try {
                name = tab.getDisplayName().getString();
            } catch (Throwable ex) {
                name = Names.pretty(e.getKey().identifier().getPath());
            }
            if (!items.isEmpty()) out.add(new Group(e.getKey().identifier().toString(), name, items));
        }
        List<Item> rest = new ArrayList<>();
        for (Item it : BuiltInRegistries.ITEM) if (it != Items.AIR && !seen.contains(it)) rest.add(it);
        rest.sort(java.util.Comparator.comparing(Names::item));
        if (!rest.isEmpty()) out.add(new Group("other", "Other", rest));
        if (partial) {
            // im Hauptmenü fehlen Teile: die vollständige Liste vom letzten Mal in einer Welt nehmen, falls es sie gibt
            List<Group> saved = load();
            if (saved != null) {
                cached = saved;
                return saved;
            }
        } else save(out);
        // nur behalten, wenn es wirklich Gruppen gab (sonst beim nächsten Mal erneut versuchen)
        if (out.size() > 1) cached = out;
        return out;
    }

    /** Neu einteilen, sobald eine Welt geladen ist (dann ist alles vollständig lesbar). */
    public static synchronized void refreshIfPartial() {
        if (partial) cached = null;
    }

    // ---------- gespeicherte Einteilung (config/meepedia/catalog.json)

    private static java.nio.file.Path file() {
        try {
            return net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("meepedia").resolve("catalog.json");
        } catch (Throwable t) {
            return null;
        }
    }

    private static int itemCount() {
        return BuiltInRegistries.ITEM.size();
    }

    private static void save(List<Group> groups) {
        java.nio.file.Path f = file();
        if (f == null) return;
        try {
            com.google.gson.JsonObject root = new com.google.gson.JsonObject();
            root.addProperty("items", itemCount());
            com.google.gson.JsonArray arr = new com.google.gson.JsonArray();
            for (Group g : groups) {
                com.google.gson.JsonObject o = new com.google.gson.JsonObject();
                o.addProperty("id", g.id());
                o.addProperty("name", g.name());
                com.google.gson.JsonArray ids = new com.google.gson.JsonArray();
                for (Item it : g.items()) ids.add(BuiltInRegistries.ITEM.getKey(it).toString());
                o.add("items", ids);
                arr.add(o);
            }
            root.add("groups", arr);
            java.nio.file.Files.createDirectories(f.getParent());
            java.nio.file.Files.writeString(f, root.toString());
        } catch (Throwable ignored) {
        }
    }

    private static List<Group> load() {
        java.nio.file.Path f = file();
        if (f == null || !java.nio.file.Files.exists(f)) return null;
        try {
            com.google.gson.JsonObject root = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(f)).getAsJsonObject();
            if (root.get("items").getAsInt() != itemCount()) return null; // andere Version oder andere Mods
            List<Group> out = new ArrayList<>();
            Set<Item> seen = new LinkedHashSet<>();
            for (var e : root.getAsJsonArray("groups")) {
                com.google.gson.JsonObject o = e.getAsJsonObject();
                List<Item> items = new ArrayList<>();
                for (var id : o.getAsJsonArray("items")) {
                    var key = net.minecraft.resources.Identifier.tryParse(id.getAsString());
                    if (key == null) continue;
                    BuiltInRegistries.ITEM.getOptional(key).ifPresent(it -> {
                        if (seen.add(it)) items.add(it);
                    });
                }
                if (!items.isEmpty()) out.add(new Group(o.get("id").getAsString(), o.get("name").getAsString(), items));
            }
            return out.size() > 1 ? out : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static java.lang.reflect.Field generatorField;

    /**
     * Im Hauptmenü sind die Item-Komponenten noch nicht gebunden, ItemStacks lassen sich nicht bauen. Darum den
     * Inhalt-Generator der Gruppe selbst aufrufen und nur die Items mitschreiben – ohne die Gruppen des Spiels zu verändern.
     * Varianten mit Komponenten (Tränke, Bücher) scheitern dabei; was bis dahin kam, bleibt.
     */
    private static void collect(CreativeModeTab tab, MeepediaIndex idx, Set<Item> seen, List<Item> items) throws Exception {
        if (idx == null || idx.lookup == null) return;
        if (generatorField == null) {
            generatorField = CreativeModeTab.class.getDeclaredField("displayItemsGenerator");
            generatorField.setAccessible(true);
        }
        CreativeModeTab.DisplayItemsGenerator gen = (CreativeModeTab.DisplayItemsGenerator) generatorField.get(tab);
        CreativeModeTab.Output o = new CreativeModeTab.Output() {
            @Override
            public void accept(ItemStack stack, CreativeModeTab.TabVisibility v) {
                if (!stack.isEmpty() && seen.add(stack.getItem())) items.add(stack.getItem());
            }

            @Override
            public void accept(net.minecraft.world.level.ItemLike item, CreativeModeTab.TabVisibility v) {
                accept(item);
            }

            @Override
            public void accept(net.minecraft.world.level.ItemLike item) {
                Item it = item.asItem();
                if (it != Items.AIR && seen.add(it)) items.add(it);
            }
        };
        try {
            gen.accept(new CreativeModeTab.ItemDisplayParameters(FeatureFlags.DEFAULT_FLAGS, true, idx.lookup), o);
        } catch (Throwable ignored) {
            partial = true;
            // Variante mit Komponenten: Rest dieser Gruppe fehlt, kommt unter „Other“
        }
    }
}
