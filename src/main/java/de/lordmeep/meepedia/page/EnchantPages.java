package de.lordmeep.meepedia.page;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import de.lordmeep.meepedia.data.Enchants;
import de.lordmeep.meepedia.data.MeepediaIndex;
import de.lordmeep.meepedia.data.Names;

import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;

/** Eine Meepedia-Seite je Verzauberung: Stufen, passende Items, Konflikte, wie man sie bekommt, Amboss. */
public final class EnchantPages {
    private EnchantPages() {}

    public static Page build(MeepediaIndex idx, Identifier id) {
        Enchants en = idx.enchants;
        Enchants.Ench e = en.all.get(id);
        if (e == null) return null;
        Page p = new Page(null);
        p.key = "enchant:" + id;
        p.id = id.toString();
        p.category = "Enchantments";
        boolean curse = en.in(id, "curse"), treasure = en.in(id, "treasure"), table = en.in(id, "in_enchanting_table"), trade = en.in(id, "tradeable");
        boolean dbl = en.in(id, "double_trade_price");
        p.icon = "star";
        p.iconId = "minecraft:enchanted_book";
        p.iconColor = curse ? 0xf87171 : treasure ? 0xfcd34d : 0xc4b5fd;
        p.title = Enchants.name(id);
        Set<Item> items = en.items(idx, e, "supported_items"), primary = en.items(idx, e, "primary_items");
        p.chips.add(group(idx, e));
        if (curse) p.chips.add("Curse");
        else if (treasure) p.chips.add("Treasure");
        if (table) p.chips.add("Enchanting table");
        if (trade) p.chips.add("Librarian");

        // ---------- Einleitung
        String what = effect(id, e.maxLevel());
        String fits = items.isEmpty() ? "" : " Goes on " + Enchants.itemKinds(items, 6).toLowerCase(Locale.ROOT) + ".";
        String tableNote = table && !primary.isEmpty() && !primary.equals(items)
                ? " The enchanting table only offers it for " + Enchants.itemKinds(primary, 6).toLowerCase(Locale.ROOT) + "; the rest need a book and an anvil." : "";
        p.lead = (what == null ? p.title + " is an enchantment." : capital(what) + (e.maxLevel() > 1 ? " at level " + Enchants.roman(e.maxLevel()) : "") + ".") + fits + tableNote;

        // ---------- Infobox
        int w = Enchants.weight(e);
        p.props.add(new String[]{"Max level", Enchants.roman(e.maxLevel())});
        p.props.add(new String[]{"Rarity", Enchants.rarity(w) + " (" + w + ")"});
        p.props.add(new String[]{"Anvil cost", "×" + Enchants.anvilCost(e) + " per level"});
        p.props.add(new String[]{"Treasure", treasure ? "Yes" : "No"});
        String slots = slots(e);
        if (!slots.isEmpty()) p.props.add(new String[]{"Works in", slots});
        p.props.add(new String[]{"ID", id.getPath()});

        int n = 0;
        // ---------- Stufen
        Page.Section lv = new Page.Section(Integer.toString(++n), "Levels", 0);
        List<String[]> rows = new ArrayList<>();
        for (int l = 1; l <= e.maxLevel(); l++) {
            String eff = effect(id, l);
            int[] c = Enchants.cost(e, l);
            int[] pr = Enchants.bookPrice(l, dbl);
            rows.add(new String[]{"", Enchants.roman(l) + (eff == null ? "" : "  ·  " + eff), table ? c[0] + "–" + c[1] : "–",
                    trade ? pr[0] + "–" + pr[1] + " emeralds" : "–", null});
        }
        lv.blocks.add(new Page.LootRows(rows, "LEVEL", 0, "TABLE LEVELS", "LIBRARIAN"));
        p.sections.add(lv);
        // ---------- passende Items
        if (!items.isEmpty()) {
            Page.Section s = new Page.Section(Integer.toString(++n), "Fits on", 0);
            List<String[]> ch = new ArrayList<>();
            for (Item it : items) ch.add(new String[]{Names.id(it), Names.item(it)});
            s.blocks.add(new Page.ItemChips(ch, Math.max(0, ch.size() - 12)));
            p.sections.add(s);
        }
        // ---------- Konflikte
        List<Identifier> conf = en.conflicts(e);
        if (!conf.isEmpty()) {
            Page.Section s = new Page.Section(Integer.toString(++n), "Doesn't go with", 0);
            s.blocks.add(new Page.Para("An item can't have " + p.title + " together with these:"));
            List<String[]> ch = new ArrayList<>();
            for (Identifier c : conf) ch.add(new String[]{Enchants.name(c), "enchant:" + c});
            s.blocks.add(new Page.Chips(ch));
            p.sections.add(s);
        }
        // ---------- Herkunft
        Page.Section get = new Page.Section(Integer.toString(++n), "How to get it", 0);
        StringBuilder g = new StringBuilder();
        if (table) g.append("Enchanting table: shows up for ").append(primary.isEmpty() ? "the items above" : Enchants.itemKinds(primary, 6).toLowerCase(Locale.ROOT))
                .append(", the stronger levels need more bookshelves. ");
        else g.append("Never from the enchanting table. ");
        if (trade) g.append("[[trades:minecraft:librarian|Librarian]] villagers can sell it as a book").append(dbl ? " for double the price" : "").append(". ");
        if (treasure) g.append("You also find it in loot chests and while fishing. ");
        get.blocks.add(new Page.Para(g.toString().trim()));
        p.sections.add(get);
        // ---------- Amboss
        Page.Section an = new Page.Section(Integer.toString(++n), "Anvil", 0);
        int ac = Enchants.anvilCost(e), book = Math.max(1, ac / 2);
        an.blocks.add(new Page.Para("Adding it with an anvil costs " + ac + (ac == 1 ? " level" : " levels") + " per enchantment level from another item, or "
                + book + (book == 1 ? " level" : " levels") + " per level from a book (plus the item's repair cost)."));
        p.sections.add(an);
        return p;
    }

    /** Gruppe, wie in der Liste: Armor, Weapons, Tools, Bows, Trident, Mace, Fishing, Any item, Curses */
    public static String group(MeepediaIndex idx, Enchants.Ench e) {
        if (idx.enchants.in(e.id(), "curse")) return "Curses";
        String s = e.json().has("supported_items") && e.json().get("supported_items").isJsonPrimitive() ? e.json().get("supported_items").getAsString() : "";
        s = s.replace("#minecraft:enchantable/", "");
        return switch (s) {
            case "armor", "head_armor", "chest_armor", "leg_armor", "foot_armor", "equippable" -> "Armor";
            case "sharp_weapon", "weapon", "melee_weapon", "fire_aspect", "sweeping", "lunge" -> "Weapons";
            case "mining", "mining_loot" -> "Tools";
            case "bow", "crossbow" -> "Bows";
            case "trident" -> "Trident";
            case "mace" -> "Mace";
            case "fishing" -> "Fishing";
            default -> "Any item";
        };
    }

    private static String slots(Enchants.Ench e) {
        if (!e.json().has("slots") || !e.json().get("slots").isJsonArray()) return "";
        List<String> l = new ArrayList<>();
        for (var x : e.json().getAsJsonArray("slots")) {
            String s = x.getAsString();
            l.add(switch (s) {
                case "mainhand" -> "Main hand";
                case "offhand" -> "Off hand";
                case "hand" -> "Hand";
                case "armor" -> "Armor";
                case "head" -> "Head";
                case "chest" -> "Chest";
                case "legs" -> "Legs";
                case "feet" -> "Feet";
                case "any" -> "Anywhere";
                default -> Names.pretty(s);
            });
        }
        return String.join(", ", l);
    }

    private static String capital(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String num(double d) {
        return d == Math.floor(d) ? Integer.toString((int) d) : String.format(Locale.ROOT, "%.1f", d);
    }

    /** Was eine Stufe bewirkt, kurz (Vanilla-Verzauberungen; sonst null) */
    public static String effect(Identifier id, int l) {
        if (!id.getNamespace().equals("minecraft")) return null;
        return switch (id.getPath()) {
            case "protection" -> 4 * l + "% less damage from most things";
            case "fire_protection" -> 8 * l + "% less fire damage, shorter burning";
            case "feather_falling" -> 12 * l + "% less fall damage";
            case "blast_protection" -> 8 * l + "% less explosion damage and knockback";
            case "projectile_protection" -> 8 * l + "% less damage from projectiles";
            case "respiration" -> "+" + 15 * l + " s of breath underwater";
            case "aqua_affinity" -> "mine at normal speed underwater";
            case "thorns" -> 15 * l + "% chance to hurt attackers";
            case "depth_strider" -> "move " + Math.round(100 * l / 3.0) + "% faster in water";
            case "frost_walker" -> "freezes water around you (radius " + (2 + l) + ")";
            case "binding_curse" -> "can't be taken off";
            case "soul_speed" -> "walk faster on soul sand and soul soil";
            case "swift_sneak" -> "sneak " + 15 * l + "% faster";
            case "sharpness" -> "+" + num(0.5 * l + 0.5) + " damage per hit";
            case "smite" -> "+" + num(2.5 * l) + " damage to undead mobs";
            case "bane_of_arthropods" -> "+" + num(2.5 * l) + " damage to spiders, bees and silverfish";
            case "knockback" -> "knocks mobs back further";
            case "fire_aspect" -> "sets the target on fire for " + 4 * l + " s";
            case "looting" -> "up to +" + l + " more drops from mobs";
            case "sweeping_edge" -> "sweep attacks deal " + Math.round(100.0 * l / (l + 1)) + "% damage";
            case "efficiency" -> "mines faster (+" + (l * l + 1) + " speed)";
            case "silk_touch" -> "blocks drop themselves";
            case "unbreaking" -> "lasts about " + (l + 1) + "× as long";
            case "fortune" -> "more drops from ores (up to +" + l + ")";
            case "power" -> "+" + 25 * (l + 1) + "% arrow damage";
            case "punch" -> "arrows knock mobs back further";
            case "flame" -> "arrows set the target on fire";
            case "infinity" -> "shoots without using up arrows (you need one)";
            case "luck_of_the_sea" -> "better fishing loot";
            case "lure" -> "fish bite " + 5 * l + " s sooner";
            case "loyalty" -> "the trident flies back to you";
            case "impaling" -> "+" + num(2.5 * l) + " damage to water mobs";
            case "riptide" -> "throws you forward in water or rain";
            case "channeling" -> "calls lightning on mobs during a thunderstorm";
            case "multishot" -> "shoots 3 arrows at once";
            case "quick_charge" -> "loads " + num(0.25 * l) + " s faster";
            case "piercing" -> "arrows go through " + l + (l == 1 ? " extra mob" : " extra mobs");
            case "mending" -> "XP you pick up repairs the item";
            case "vanishing_curse" -> "the item disappears when you die";
            case "density" -> "+" + num(0.5 * l) + " smash damage per block fallen";
            case "breach" -> "ignores " + 15 * l + "% of armor";
            case "wind_burst" -> "a smash attack bounces you up again";
            default -> null;
        };
    }
}
