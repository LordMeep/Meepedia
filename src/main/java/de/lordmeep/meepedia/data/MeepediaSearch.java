package de.lordmeep.meepedia.data;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** Suche über alle Seiten: Items/Blöcke, Strukturen, World Features. */
public final class MeepediaSearch {
    private MeepediaSearch() {}

    /**
     * Ein Treffer. itemId = Icon als echtes Item (oder null), icon = Symbolname sonst.
     * kind: „Block“, „Item“, „Structure“, „Feature“.
     */
    public record Hit(String topic, String title, String kind, String sub, String itemId, String icon, int score) {}

    /** Kleiner = besser. */
    public static final int NONE = 1_000_000;

    public static int score(String name, String path, String q) {
        if (q.isEmpty()) return NONE;
        String qp = q.replace(' ', '_');
        if (name.equals(q) || path.equals(qp) || name.equals(q + "s") || (q.endsWith("s") && name.equals(q.substring(0, q.length() - 1)))) return 0;
        if (name.startsWith(q)) return 10 + name.length();
        if (name.contains(" " + q)) return 200 + name.length();
        if (name.contains(q) || path.contains(qp)) return 400 + name.length();
        // alle Wörter kommen vor, Reihenfolge egal („lava lake“ → „Lake Lava“)
        String[] words = q.split("\\s+");
        if (words.length > 1) {
            for (String w : words) if (!name.contains(w) && !path.contains(w)) return NONE;
            return 600 + name.length();
        }
        return NONE;
    }

    public static List<Hit> find(MeepediaIndex idx, String query, int limit) {
        String q = query.trim().toLowerCase(Locale.ROOT);
        List<Hit> out = new ArrayList<>();
        if (q.isEmpty()) return out;
        for (Item it : BuiltInRegistries.ITEM) {
            if (it == Items.AIR) continue;
            if (de.lordmeep.meepedia.page.PotionPages.holdsPotions(it)) {
                // jeder Trank einzeln: „strength“ findet Potion of Strength, Splash …, Arrow of Strength
                for (Identifier pid : de.lordmeep.meepedia.page.PotionPages.potions(it)) {
                    var b = new Brewing.Bottle(it, pid);
                    String name = de.lordmeep.meepedia.BrewView.pageTitle(b);
                    int sc = score(name.toLowerCase(Locale.ROOT), pid.getPath(), q);
                    if (sc >= NONE) continue;
                    out.add(new Hit("item:" + b.icon(), name, "Item", Names.id(it), b.icon(), null, sc + (it == Items.POTION ? 0 : 3)));
                }
                continue;
            }
            String name = Names.item(it);
            Identifier key = BuiltInRegistries.ITEM.getKey(it);
            int sc = score(name.toLowerCase(Locale.ROOT), key.getPath(), q);
            if (sc >= NONE) continue;
            boolean block = it instanceof BlockItem;
            out.add(new Hit("item:" + key, name, block ? "Block" : "Item", key.toString(), key.toString(), null, sc));
        }
        for (var g : Mobs.groups()) {
            for (var t : g.mobs()) {
                String id = Mobs.id(t);
                String name = Names.entity(id);
                int sc = score(name.toLowerCase(Locale.ROOT), Identifier.parse(id).getPath(), q);
                if (sc >= NONE) continue;
                var egg = Mobs.egg(t);
                // vor dem gleichnamigen Spawn-Ei
                out.add(new Hit("mob:" + id, name, "Mob", Mobs.categoryName(t.getCategory()), egg == null ? null : Names.id(egg), "skull", sc - 2));
            }
        }
        if (idx != null) {
            for (MeepediaIndex.Family f : idx.families.values()) {
                int sc = score(f.title.toLowerCase(Locale.ROOT), f.id, q);
                if (sc >= NONE) continue;
                String dim = de.lordmeep.meepedia.page.WorldPages.dimensionOf(idx, f);
                String sub = dim + " · " + f.biomes.size() + (f.biomes.size() == 1 ? " biome" : " biomes");
                out.add(new Hit("structure:" + f.id, f.title, "Structure", sub, null, "home", sc - 1)); // bei Gleichstand vor dem Item
            }
            for (Identifier e : idx.enchants.all.keySet()) {
                String name = Enchants.name(e);
                int sc = score(name.toLowerCase(Locale.ROOT), e.getPath(), q);
                if (sc >= NONE) continue;
                out.add(new Hit("enchant:" + e, name, "Enchantment", "max " + Enchants.roman(idx.enchants.all.get(e).maxLevel()), "minecraft:enchanted_book", "star", sc - 1));
            }
            for (Identifier b : idx.allBiomes) {
                String name = Names.biome(b);
                int sc = score(name.toLowerCase(Locale.ROOT), b.getPath(), q);
                if (sc >= NONE) continue;
                out.add(new Hit("biome:" + b, name, "Biome", de.lordmeep.meepedia.BiomesView.dimName(de.lordmeep.meepedia.BiomesView.dimOf(idx, b)), null, "tree", sc - 1));
            }
            for (Identifier fid : idx.featureType.keySet()) {
                String name = Names.feature(fid);
                int sc = score(name.toLowerCase(Locale.ROOT), fid.getPath(), q);
                if (sc >= NONE) continue;
                String type = idx.featureType.get(fid);
                int nb = idx.featureBiomes.getOrDefault(fid, java.util.Set.of()).size();
                String sub = Names.pretty(type == null ? "" : type.replace("minecraft:", "")) + " · " + nb + (nb == 1 ? " biome" : " biomes");
                out.add(new Hit("feature:" + fid, name, "Feature", sub, null, "layers", sc + 5));
            }
        }
        // Befehle: nach Name und nach Aufgabe („make it day“ → /time)
        if (idx != null) {
            int n = 0;
            for (var f : CommandIndex.search(idx, q)) {
                if (n++ >= 6) break;
                String desc = f.cmd().desc();
                out.add(new Hit("cmd:" + f.cmd().name(), "/" + f.cmd().name(), "Command", f.why() != null ? "\u201c" + f.why() + "\u201d · " + desc : desc, null, "code", f.score() + 4));
            }
        }
        // Erz-Höhen: „ores“, „ore height“, „y level“, „best height“, „mining“
        int os = NONE;
        for (String alias : new String[]{"ore heights", "ores", "ore height", "y level", "y levels", "best height", "mining", "where to mine", "strip mining"})
            os = Math.min(os, score(alias, alias.replace(' ', '_'), q));
        if (os < NONE) out.add(new Hit("ores:", "Ore heights", "Page", "Best height for every ore", null, "pickaxe", Math.max(0, os - 5)));
        out.sort(Comparator.comparingInt(Hit::score).thenComparing(Hit::title));
        return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
    }
}
