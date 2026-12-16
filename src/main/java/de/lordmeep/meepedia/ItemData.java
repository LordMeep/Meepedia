package de.lordmeep.meepedia;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;

/**
 * Weitere Item-Daten (Komponenten) für /give und /item im Befehls-Baukasten: was es gibt, wofür es passt,
 * ein sinnvoller Startwert und ein Hinweis zum Ändern. Gespeichert als „schlüssel=wert, …“ – wie im Befehl selbst.
 */
final class ItemData {
    private ItemData() {}

    /** {Schlüssel, Name, Beschreibung} – nur die, die zu diesem Item passen */
    static List<String[]> options(String itemId) {
        String path = path(itemId);
        int maxDamage = maxDamage(itemId);
        List<String[]> out = new ArrayList<>();
        if (maxDamage > 0) out.add(new String[]{"damage", "Durability", "How worn it is – 0 is brand new, " + maxDamage + " is about to break"});
        out.add(new String[]{"unbreakable", "Unbreakable", "Never loses durability"});
        out.add(new String[]{"lore", "Lore", "Extra lines of text under the name"});
        out.add(new String[]{"enchantment_glint_override", "Glint", "Shimmers like an enchanted item (or turn it off)"});
        out.add(new String[]{"max_stack_size", "Stack size", "How many fit in one slot, 1 to 99"});
        out.add(new String[]{"rarity", "Rarity", "Name color: common, uncommon, rare or epic"});
        if (dyeable(path)) out.add(new String[]{"dyed_color", "Color", "Dye color as a number, e.g. 16711680 is red"});
        if (path.equals("potion") || path.equals("splash_potion") || path.equals("lingering_potion") || path.equals("tipped_arrow"))
            out.add(new String[]{"potion_contents", "Potion", "Which potion it is, or your own effects"});
        if (trimmable(path)) out.add(new String[]{"trim", "Armor trim", "Pattern and material of an armor trim"});
        out.add(new String[]{"attribute_modifiers", "Attack damage", "More damage when held (or other attributes)"});
        out.add(new String[]{"can_break", "Can break (Adventure)", "Blocks it may break in Adventure mode"});
        out.add(new String[]{"can_place_on", "Can place on (Adventure)", "Blocks it may be placed on in Adventure mode"});
        out.add(new String[]{"damage_resistant", "Fireproof", "Survives fire and lava like netherite"});
        out.add(new String[]{"item_model", "Looks like", "Shows the model of another item"});
        out.add(new String[]{"glider", "Glider", "Lets you glide like an elytra when worn"});
        out.add(new String[]{"tooltip_display", "Hide tooltip", "No tooltip at all when you hover it"});
        out.add(new String[]{"repair_cost", "Repair cost", "Extra levels the anvil adds – 0 keeps repairs cheap"});
        out.add(new String[]{"custom_data", "Custom data", "Your own data, e.g. for data packs"});
        return out;
    }

    /** Startwert für den Befehl */
    static String snippet(String key, String itemId) {
        int maxDamage = maxDamage(itemId);
        return switch (key) {
            case "damage" -> "damage=" + Math.max(0, maxDamage / 2);
            case "unbreakable" -> "unbreakable={}";
            case "lore" -> "lore=[\"A line of lore\"]";
            case "enchantment_glint_override" -> "enchantment_glint_override=true";
            case "max_stack_size" -> "max_stack_size=16";
            case "rarity" -> "rarity=\"epic\"";
            case "dyed_color" -> "dyed_color=16711680";
            case "potion_contents" -> "potion_contents={potion:\"minecraft:strong_swiftness\"}";
            case "trim" -> "trim={material:\"minecraft:gold\",pattern:\"minecraft:sentry\"}";
            case "attribute_modifiers" -> "attribute_modifiers=[{type:\"minecraft:attack_damage\",amount:10,id:\"meepedia:damage\",operation:\"add_value\",slot:\"mainhand\"}]";
            case "can_break" -> "can_break={blocks:\"minecraft:stone\"}";
            case "can_place_on" -> "can_place_on={blocks:\"minecraft:stone\"}";
            case "damage_resistant" -> "damage_resistant={types:\"#minecraft:is_fire\"}";
            case "item_model" -> "item_model=\"minecraft:diamond\"";
            case "glider" -> "glider={}";
            case "tooltip_display" -> "tooltip_display={hide_tooltip:true}";
            case "repair_cost" -> "repair_cost=0";
            case "custom_data" -> "custom_data={my_tag:1b}";
            default -> key + "={}";
        };
    }

    /** kurzer Name für den Chip */
    static String label(String key) {
        for (String[] o : ALL) if (o[0].equals(key)) return o[1];
        return key.replace('_', ' ');
    }

    /** Hinweis unter dem Feld, damit man weiß, was man ändern kann */
    static String hint(String key, String itemId) {
        return switch (key) {
            case "damage" -> {
                int m = maxDamage(itemId);
                yield m > 0 ? "Durability: damage is how much is used up. This item has " + m + " in total, so damage=" + m / 2 + " means half worn." : null;
            }
            case "max_stack_size" -> "Stack size: 1 to 99.";
            case "rarity" -> "Rarity: common, uncommon, rare or epic.";
            case "dyed_color" -> "Color: red × 65536 + green × 256 + blue. 16711680 = red, 65280 = green, 255 = blue.";
            case "potion_contents" -> "Potion: any potion ID, e.g. minecraft:long_night_vision – or custom_effects:[{id:\"minecraft:speed\",amplifier:1,duration:600}].";
            case "attribute_modifiers" -> "Attributes: change type (e.g. minecraft:movement_speed, minecraft:max_health) and amount; each needs its own id.";
            case "enchantment_glint_override" -> "Glint: true shows it, false hides it even on enchanted items.";
            default -> null;
        };
    }

    private static final String[][] ALL = {
            {"damage", "Durability"}, {"unbreakable", "Unbreakable"}, {"lore", "Lore"}, {"enchantment_glint_override", "Glint"},
            {"max_stack_size", "Stack size"}, {"rarity", "Rarity"}, {"dyed_color", "Color"}, {"potion_contents", "Potion"},
            {"trim", "Armor trim"}, {"attribute_modifiers", "Attributes"}, {"can_break", "Can break"}, {"can_place_on", "Can place on"},
            {"damage_resistant", "Fireproof"}, {"item_model", "Looks like"}, {"glider", "Glider"}, {"tooltip_display", "Hide tooltip"},
            {"repair_cost", "Repair cost"}, {"custom_data", "Custom data"}};

    // ------------------------------------------------------------------ Text „a=1, b={…}, c=[…]“

    /** in Einträge zerlegen (Kommas in { } [ ] und "…" zählen nicht) */
    static List<String> split(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        int depth = 0, start = 0;
        boolean str = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (str) {
                if (ch == '\\') i++;
                else if (ch == '"') str = false;
                continue;
            }
            if (ch == '"') str = true;
            else if (ch == '{' || ch == '[') depth++;
            else if (ch == '}' || ch == ']') depth--;
            else if (ch == ',' && depth == 0) {
                String part = text.substring(start, i).trim();
                if (!part.isEmpty()) out.add(part);
                start = i + 1;
            }
        }
        String part = text.substring(start).trim();
        if (!part.isEmpty()) out.add(part);
        return out;
    }

    static String key(String entry) {
        int e = entry.indexOf('=');
        String k = (e < 0 ? entry : entry.substring(0, e)).trim();
        return k.startsWith("minecraft:") ? k.substring(10) : k;
    }

    static String add(String text, String snippet) {
        List<String> l = split(text);
        String k = key(snippet);
        l.removeIf(x -> key(x).equals(k));
        l.add(snippet);
        return String.join(", ", l);
    }

    static String remove(String text, String key) {
        List<String> l = split(text);
        l.removeIf(x -> key(x).equals(key));
        return String.join(", ", l);
    }

    // ------------------------------------------------------------------ Item-Infos

    private static String path(String itemId) {
        String id = itemId == null ? "" : itemId.trim();
        int b = id.indexOf('[');
        if (b >= 0) id = id.substring(0, b);
        return id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
    }

    private static Item item(String itemId) {
        String p = path(itemId);
        String id = itemId == null ? "" : itemId.trim();
        String ns = id.contains(":") ? id.substring(0, id.indexOf(':')) : "minecraft";
        Identifier key = Identifier.tryParse(ns + ":" + p);
        if (key == null || !BuiltInRegistries.ITEM.containsKey(key)) return null;
        return BuiltInRegistries.ITEM.getValue(key);
    }

    static int maxDamage(String itemId) {
        try {
            Item it = item(itemId);
            if (it == null) return 0;
            Integer m = it.components().get(DataComponents.MAX_DAMAGE);
            return m == null ? 0 : m;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static boolean dyeable(String path) {
        return path.startsWith("leather_") || path.equals("wolf_armor");
    }

    private static boolean trimmable(String path) {
        return path.endsWith("_helmet") || path.endsWith("_chestplate") || path.endsWith("_leggings") || path.endsWith("_boots");
    }
}
