package de.lordmeep.meepedia.data;

import java.util.Locale;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;

/** Anzeigenamen: Items über das Spiel (Sprachdatei), Strukturen/Loot-Tabellen lesbar gemacht. */
public final class Names {
    private Names() {}

    public static String item(Item i) {
        try {
            MeepediaIndex idx = MeepediaIndex.current();
            Component c = idx != null ? idx.components(i).get(DataComponents.ITEM_NAME) : null;
            if (c == null) c = Component.translatable(i.getDescriptionId());
            String s = c.getString();
            if (!s.isBlank() && !s.startsWith("item.") && !s.startsWith("block.")) return withSong(idx, i, s);
        } catch (Throwable ignored) {
        }
        return pretty(BuiltInRegistries.ITEM.getKey(i).getPath());
    }

    /** Musikplatten heißen alle „Music Disc“ – mit Songtitel werden sie unterscheidbar. */
    private static String withSong(MeepediaIndex idx, Item i, String name) {
        if (idx == null) return name;
        var jp = idx.components(i).get(DataComponents.JUKEBOX_PLAYABLE);
        if (jp == null) return name;
        try {
            return name + " (" + de.lordmeep.meepedia.page.SoundInfo.titleArtist(jp.song().value())[0] + ")";
        } catch (Throwable t) {
            return name;
        }
    }

    public static String id(Item i) {
        return BuiltInRegistries.ITEM.getKey(i).toString();
    }

    /** trail_ruins → Trail Ruins */
    public static String pretty(String path) {
        String p = path.contains("/") ? path.substring(path.lastIndexOf('/') + 1) : path;
        StringBuilder b = new StringBuilder();
        for (String w : p.split("_")) {
            if (w.isEmpty()) continue;
            if (b.length() > 0) b.append(' ');
            b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return b.toString();
    }

    /** ore_diamond_buried → Diamond ore (buried); sonst lesbar gemacht */
    public static String feature(Identifier f) {
        String p = f.getPath();
        if (p.startsWith("ore_")) {
            String[] parts = p.substring(4).split("_");
            // längster Anfang, der ein Block ist: „ancient_debris“, „diamond“ (→ diamond_ore), „andesite“
            for (int k = parts.length; k >= 1; k--) {
                String cand = String.join("_", java.util.Arrays.copyOfRange(parts, 0, k));
                String rest = String.join(" ", java.util.Arrays.copyOfRange(parts, k, parts.length));
                String base = null;
                if (net.minecraft.core.registries.BuiltInRegistries.BLOCK.containsKey(Identifier.withDefaultNamespace(cand + "_ore"))) base = pretty(cand) + " ore";
                else if (net.minecraft.core.registries.BuiltInRegistries.BLOCK.containsKey(Identifier.withDefaultNamespace(cand))) base = pretty(cand);
                if (base != null) return base + (rest.isEmpty() ? "" : " (" + rest + ")");
            }
            return pretty(p.substring(4)) + " ore";
        }
        return pretty(p);
    }

    /** minecraft:badlands → Badlands (über die Übersetzung des Spiels, sonst lesbar gemacht) */
    public static String biome(Identifier b) {
        try {
            String key = "biome." + b.getNamespace() + "." + b.getPath().replace('/', '.');
            String s = Component.translatable(key).getString();
            if (!s.isBlank() && !s.equals(key)) return s;
        } catch (Throwable ignored) {
        }
        return pretty(b.getPath());
    }

    /** minecraft:wither_skeleton → Wither Skeleton */
    public static String entity(String id) {
        Identifier i = Identifier.tryParse(id);
        try {
            if (i != null && BuiltInRegistries.ENTITY_TYPE.containsKey(i)) {
                String s = Component.translatable(BuiltInRegistries.ENTITY_TYPE.getValue(i).getDescriptionId()).getString();
                if (!s.isBlank() && !s.startsWith("entity.")) return s;
            }
        } catch (Throwable ignored) {
        }
        return pretty(i == null ? id : i.getPath());
    }

    /** Quelle einer Loot-Tabelle in Worten. */
    public static String lootSource(Identifier table) {
        String p = table.getPath();
        String cat = p.contains("/") ? p.substring(0, p.indexOf('/')) : p;
        String rest = p.contains("/") ? p.substring(p.indexOf('/') + 1) : p;
        String nice = dedupe(pretty(rest.replace('/', '_')));
        return switch (cat) {
            case "chests" -> nice.toLowerCase(java.util.Locale.ROOT).endsWith("chest") ? nice : nice + " chest";
            case "archaeology" -> nice + " (brushing)";
            case "entities" -> nice;
            case "blocks" -> "Breaking " + nice;
            case "gameplay" -> nice;
            case "shearing" -> "Shearing " + nice;
            case "spawners" -> "Trial spawner · " + nice;
            case "pots" -> "Decorated pot · " + nice;
            case "dispensers" -> "Dispenser · " + nice;
            case "barrels" -> nice.toLowerCase(java.util.Locale.ROOT).endsWith("barrel") ? nice : nice + " barrel";
            case "equipment" -> "Mob equipment · " + nice;
            default -> pretty(cat) + " · " + nice;
        };
    }

    /** „Village Village Armorer“ → „Village Armorer“ */
    static String dedupe(String s) {
        StringBuilder b = new StringBuilder();
        String last = null;
        for (String w : s.split(" ")) {
            if (w.equalsIgnoreCase(last)) continue;
            if (b.length() > 0) b.append(' ');
            b.append(w);
            last = w;
        }
        return b.toString();
    }

    public static String lower(String s) {
        return s.toLowerCase(Locale.ROOT);
    }
}
