package de.lordmeep.meepedia.data;

import java.io.InputStream;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.display.FurnaceRecipeDisplay;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.world.item.crafting.display.SmithingRecipeDisplay;
import net.minecraft.world.item.crafting.display.StonecutterRecipeDisplay;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * Das Datenverzeichnis von Meepedia. Liest die Vanilla-Daten aus der Spieldatei – mit den Lese-Routinen
 * (Codecs) von Minecraft selbst – und verknüpft sie: was wird woraus hergestellt, wofür gebraucht, wo
 * gedroppt und wo in der Welt generiert. Wird einmal im Hintergrund gebaut (≈ 1–2 s) und dann behalten.
 */
public final class MeepediaIndex {

    // ------------------------------------------------------------------ Einträge

    /** Ein Rezept, wie es das Spiel zum Anzeigen beschreibt (Raster, Ofen, Schmiedetisch …). */
    public record RecipeEntry(Identifier id, String kind, RecipeDisplay display, Set<Item> results, Set<Item> inputs) {}

    /** Ein Item in einer Loot-Tabelle. chance = Anteil pro Ziehung im Pool (ohne Bedingungen, 0..1). */
    public record LootSource(Identifier table, String category, int min, int max, double chance, boolean conditional) {}

    // ------------------------------------------------------------------ Daten

    public final Map<Item, List<RecipeEntry>> producedBy = new HashMap<>();
    public final Map<Item, List<RecipeEntry>> usedIn = new HashMap<>();
    public final Map<Item, List<LootSource>> loot = new HashMap<>();
    /** Block → Struktur-Familien (z. B. „trail_ruins“, „villages“), in deren Bauplänen er vorkommt. */
    public final Map<Block, Set<String>> structures = new HashMap<>();

    /** Ein Bauplan (.nbt): Blöcke mit Anzahl, Jigsaw-Verweise auf weitere Pools, Truhen-Loot. */
    public static final class Template {
        public final Map<Block, Integer> blocks = new HashMap<>();
        public final Set<Identifier> pools = new HashSet<>();
        public final Set<Identifier> loot = new HashSet<>();
        /** Mobs, die im Bauplan stehen (z. B. Dorfbewohner) */
        public final Set<String> entities = new HashSet<>();
    }

    /** Ein Eintrag in der Spawnliste eines Bioms. share = Gewicht / Summe der Gewichte dieser Kategorie im Biom. */
    public record BiomeSpawn(Identifier biome, String category, int weight, int min, int max, double share) {}

    /** Mob-ID → Biome, in denen er natürlich spawnt */
    public final Map<String, List<BiomeSpawn>> mobSpawns = new HashMap<>();
    /** Mob-ID → Strukturen (Familien-IDs), in deren Bauplänen er steht oder die ihn eigens spawnen lassen */
    public final Map<String, Set<String>> mobStructures = new HashMap<>();
    /** Mob-ID → Trial-Spawner-Konfigurationen */
    public final Map<String, Set<Identifier>> mobTrialSpawners = new HashMap<>();
    /** Roh-JSON der Mob-Loot-Tabellen (entities/…) */
    public final Map<Identifier, JsonObject> entityLoot = new HashMap<>();

    /** Eine Struktur-Art im Wiki, z. B. „Villages“ (fasst Varianten wie village_plains/desert zusammen). */
    public static final class Family {
        public String id, title, type = "";
        public final List<Identifier> structures = new ArrayList<>();
        public JsonObject placement;
        public final Set<Identifier> biomes = new java.util.TreeSet<>();
        public final Set<String> templates = new java.util.TreeSet<>();
        public final Map<Block, Integer> blocks = new HashMap<>();
        public final Set<Identifier> loot = new java.util.TreeSet<>();
        /** Kategorie (monster, creature …) → Mob-IDs */
        public final Map<String, Set<String>> spawns = new java.util.TreeMap<>();
        public boolean codeBuilt;
    }

    public final Map<String, Template> templates = new HashMap<>();
    public final Map<String, Family> families = new java.util.TreeMap<>();
    public final Map<Identifier, String> structureFamily = new HashMap<>();
    /** Loot-Tabelle → was darin ist */
    public final Map<Identifier, List<Map.Entry<Item, LootSource>>> tableItems = new HashMap<>();
    /** Roh-JSON der Block-Loot-Tabellen (blocks/…), für die genaue Drop-Auswertung. */
    public final Map<Identifier, JsonObject> blockLoot = new HashMap<>();
    /** Registries der Vanilla-Daten (Jukebox-Songs, Instrumente, …) */
    public HolderLookup.Provider lookup;
    public final Map<Identifier, Set<Identifier>> biomeTags = new HashMap<>();
    /** Feature → seine Platzierungen (placed features, mit Anzahl/Höhe/Seltenheit) */
    public final Map<Identifier, List<Identifier>> placedOf = new HashMap<>();
    public final Map<Identifier, JsonObject> placedJson = new HashMap<>();
    public final Map<Identifier, String> featureType = new HashMap<>();
    /** Feature → alle Blöcke, die es (auch über verschachtelte Features) setzt */
    public final Map<Identifier, Set<Block>> featureBlocks = new HashMap<>();
    /** Block → Weltgenerierungs-Features (z. B. „minecraft:ore_coal“), die ihn platzieren. */
    public final Map<Block, Set<Identifier>> features = new HashMap<>();
    /** Feature → Biome, in denen es vorkommt. */
    public final Map<Identifier, Set<Identifier>> featureBiomes = new HashMap<>();
    /** Erz-Diagramm: Feature-JSON, placed feature → Biome, Dimensionstypen (min_y, height, logical_height) */
    public final Map<Identifier, JsonObject> featureJson = new HashMap<>();
    public final Map<Identifier, Set<Identifier>> placedBiomes = new HashMap<>();
    public final Map<Identifier, Set<Identifier>> biomesIn = new HashMap<>(); // Dimension → Biome
    public final Map<Identifier, int[]> dimTypes = new HashMap<>();
    public final Set<Identifier> allBiomes = new java.util.TreeSet<>();
    private volatile Object oreData;
    private final Map<Identifier, JsonObject> densityFunctions = new HashMap<>();

    /** nur die für Erzadern (ore_vein) */
    public Map<Identifier, JsonObject> densityFunctions() {
        return densityFunctions;
    }

    public Object oreDataCache() {
        return oreData;
    }

    public void oreDataCache(Object o) {
        oreData = o;
    }
    public final Map<Identifier, Set<Item>> itemTags = new HashMap<>();
    /** Standard-Komponenten jedes Items (Stapelgröße, Haltbarkeit, Brennstoff …) – auch im Hauptmenü, wo das Spiel sie noch nicht gebunden hat. */
    public final Map<Item, net.minecraft.core.component.DataComponentMap> components = new HashMap<>();
    public final Map<Identifier, Set<Block>> blockTags = new HashMap<>();

    /** Zahlen-Formeln aus den Daten (26.3: z. B. Brennzeiten): id → JSON. */
    public final Map<Identifier, JsonElement> intProviders = new HashMap<>();

    /** Villager-Handel je Beruf und Stufe */
    public final Trades trades = new Trades();

    /** Klima und Farben der Biome */
    public final Biomes biomes = new Biomes();

    /** Verzauberungen (höchste Stufe, Tags) */
    public final Enchants enchants = new Enchants();

    private void loadEnchants(ResourceManager rm) {
        Map<Identifier, JsonElement> raw = new HashMap<>();
        Map<Identifier, JsonArray> tags = new HashMap<>();
        readJson(rm, FileToIdConverter.json("enchantment"), raw::put);
        readJson(rm, FileToIdConverter.json("tags/enchantment"), (id, j) -> tags.put(id, values(j)));
        enchants.build(raw, tags);
    }

    private void loadTrades(ResourceManager rm) {
        Map<Identifier, JsonElement> sets = new HashMap<>(), trades = new HashMap<>();
        Map<Identifier, JsonArray> tags = new HashMap<>();
        readJson(rm, FileToIdConverter.json("trade_set"), sets::put);
        readJson(rm, FileToIdConverter.json("villager_trade"), trades::put);
        readJson(rm, FileToIdConverter.json("tags/villager_trade"), (id, j) -> tags.put(id, values(j)));
        this.trades.build(sets, tags, trades);
    }

    /** Braurezepte, kürzeste Wege zu jedem Trank */
    public final Brewing brewing = new Brewing();
    private final Map<Identifier, Set<Identifier>> potionTags = new HashMap<>();
    public int skippedRecipes;
    public int recipeCount, lootTableCount, structureCount, featureCount, biomeCount;
    public long buildMillis;
    public final List<String> problems = new ArrayList<>();

    // ------------------------------------------------------------------ Laden

    private static volatile MeepediaIndex current;
    private static CompletableFuture<MeepediaIndex> loading;

    /** Das fertige Verzeichnis, oder null, solange es noch gebaut wird. */
    public static MeepediaIndex current() {
        return current;
    }

    /** Startet das Bauen (einmal) und liefert die Zukunft dazu. */
    public static synchronized CompletableFuture<MeepediaIndex> load() {
        if (loading == null) {
            loading = CompletableFuture.supplyAsync(() -> {
                MeepediaIndex idx = build();
                current = idx;
                // Befehlsbaum schon jetzt im Hintergrund bauen: sonst hakt der erste Klick auf „Commands“ kurz
                try {
                    CommandIndex.infos();
                    CommandIndex.local(idx);
                } catch (Throwable t) {
                    System.err.println("[Meepedia] Befehle vorbereiten: " + t);
                }
                return idx;
            });
            loading.exceptionally(t -> {
                System.err.println("[Meepedia] Datenverzeichnis konnte nicht gebaut werden: " + t);
                return null;
            });
        }
        return loading;
    }

    public static MeepediaIndex build() {
        long t0 = System.currentTimeMillis();
        MeepediaIndex idx = new MeepediaIndex();
        HolderLookup.Provider lookup = VanillaRegistries.createWorldLookup();
        idx.lookup = lookup;
        List<PackResources> packs = dataPacks(idx);
        try (MultiPackResourceManager rm = new MultiPackResourceManager(PackType.SERVER_DATA, packs)) {
            idx.loadComponents(lookup);
            idx.loadTags(rm);
            idx.readJson(rm, FileToIdConverter.json("context_int_provider"), idx.intProviders::put);
            idx.loadRecipes(rm, lookup);
            try {
                idx.brewing.finish(idx);
            } catch (Throwable t) {
                idx.problems.add("brewing: " + t);
            }
            try {
                idx.loadEnchants(rm);
            } catch (Throwable t) {
                idx.problems.add("enchantments: " + t);
            }
            try {
                idx.loadTrades(rm);
            } catch (Throwable t) {
                idx.problems.add("trades: " + t);
            }
            idx.loadLoot(rm);
            idx.loadStructures(rm);
            idx.loadWorldgen(rm);
            idx.loadMobSpawns(rm);
        }
        idx.buildMillis = System.currentTimeMillis() - t0;
        return idx;
    }

    /** Wie viele Datenpakete außer Vanilla gelesen wurden (Mods) */
    public int modPacks;

    /**
     * Vanilla-Daten plus die Daten aller installierten Mods: Fabric hängt die Datenpakete der Mods an jedes
     * Pack-Verzeichnis, das die eingebauten Pakete enthält. Experimentelle Feature-Pakete bleiben außen vor.
     * Klappt das nicht, nur Vanilla.
     */
    private static List<PackResources> dataPacks(MeepediaIndex idx) {
        try {
            net.minecraft.server.packs.repository.PackRepository repo = ServerPacksSource.createVanillaTrustedRepository();
            repo.reload();
            List<String> pick = new ArrayList<>();
            for (var p : repo.getAvailablePacks()) {
                if (p.getPackSource() == net.minecraft.server.packs.repository.PackSource.FEATURE) continue; // Experimente
                pick.add(p.getId());
            }
            repo.setSelected(pick);
            List<PackResources> l = repo.openAllSelected();
            if (!l.isEmpty()) {
                idx.modPacks = Math.max(0, l.size() - 1);
                return l;
            }
        } catch (Throwable t) {
            idx.problems.add("mod data packs: " + t);
        }
        return List.of(ServerPacksSource.createVanillaPackSource().fullResources());
    }

    // ------------------------------------------------------------------ Komponenten

    @SuppressWarnings("unchecked")
    private void loadComponents(HolderLookup.Provider lookup) {
        try {
            for (var pending : BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(lookup)) {
                pending.forEach((ref, map) -> {
                    if (ref.value() instanceof Item it) {
                        components.put(it, map);
                        itemRefs.add(Map.entry((net.minecraft.core.Holder.Reference<Item>) (Object) ref, map));
                    }
                });
            }
        } catch (Throwable t) {
            problems.add("components: " + t);
        }
    }

    private final List<Map.Entry<net.minecraft.core.Holder.Reference<Item>, net.minecraft.core.component.DataComponentMap>> itemRefs = new ArrayList<>();

    /**
     * Hauptmenü: Die Item-Daten des Spiels sind ohne Welt nicht gebunden, Items lassen sich dann nicht rendern. Mit den
     * Vanilla-Daten binden (nur auf dem Render-Thread, nur ohne Welt). Beim Betreten einer Welt bindet das Spiel sie neu.
     */
    public void bindForMenu() {
        for (var e : itemRefs) {
            try {
                e.getKey().bindComponents(e.getValue());
            } catch (Throwable ignored) {
            }
        }
    }

    private Map<Identifier, RecipeEntry> byId;

    public synchronized RecipeEntry recipe(Identifier id) {
        if (byId == null) {
            byId = new HashMap<>();
            for (List<RecipeEntry> l : producedBy.values()) for (RecipeEntry e : l) byId.put(e.id(), e);
            for (List<RecipeEntry> l : usedIn.values()) for (RecipeEntry e : l) byId.put(e.id(), e);
        }
        return byId.get(id);
    }

    /** Komponenten eines Items: im Spiel die gebundenen, sonst die selbst berechneten. */
    public net.minecraft.core.component.DataComponentMap components(Item i) {
        try {
            if (i.builtInRegistryHolder().areComponentsBound()) return i.components();
        } catch (Throwable ignored) {
        }
        return components.getOrDefault(i, net.minecraft.core.component.DataComponentMap.EMPTY);
    }

    // ------------------------------------------------------------------ Brennstoff

    /** Brennzeit in Ticks. fast = Schmelzofen/Räucherofen (brennen doppelt so schnell). 0 = kein Brennstoff. */
    public int fuelTicks(Item i, boolean fast) {
        var cf = components(i).get(net.minecraft.core.component.DataComponents.COOKING_FUEL);
        if (cf == null) return 0;
        try {
            JsonElement j = net.minecraft.world.level.storage.loot.providers.number.ints.ResolvableInt.CODEC
                    .encodeStart(JsonOps.INSTANCE, cf.burnTime()).result().orElse(null);
            double v = evalInt(j, fast, 0);
            return Double.isNaN(v) ? -1 : (int) v;
        } catch (Throwable t) {
            return -1;
        }
    }

    private double evalInt(JsonElement j, boolean fast, int depth) {
        if (j == null || depth > 20) return Double.NaN;
        if (j.isJsonPrimitive()) {
            if (j.getAsJsonPrimitive().isNumber()) return j.getAsDouble();
            return evalInt(intProviders.get(Identifier.parse(j.getAsString())), fast, depth + 1);
        }
        if (!j.isJsonObject()) return Double.NaN;
        JsonObject o = j.getAsJsonObject();
        String type = str(o, "type");
        if (type.endsWith(":constant")) return o.get("value").getAsDouble();
        if (type.endsWith(":div")) return Math.floor(evalInt(o.get("left"), fast, depth + 1) / evalInt(o.get("right"), fast, depth + 1));
        if (type.endsWith(":conditional")) {
            boolean c = str(o, "condition").endsWith("fast_cooking") && fast;
            return evalInt(o.get(c ? "on_true" : "on_false"), fast, depth + 1);
        }
        return Double.NaN;
    }

    // ------------------------------------------------------------------ Tags

    private void loadTags(ResourceManager rm) {
        Map<Identifier, JsonArray> raw = new HashMap<>();
        Map<Identifier, JsonArray> rawBlocks = new HashMap<>();
        readJson(rm, FileToIdConverter.json("tags/item"), (id, j) -> raw.put(id, values(j)));
        readJson(rm, FileToIdConverter.json("tags/block"), (id, j) -> rawBlocks.put(id, values(j)));
        for (Identifier id : raw.keySet()) resolveTag(id, raw, itemTags, new HashSet<>(), s -> item(s));
        for (Identifier id : rawBlocks.keySet()) resolveTag(id, rawBlocks, blockTags, new HashSet<>(), s -> block(s));
        Map<Identifier, JsonArray> rawBiomes = new HashMap<>();
        readJson(rm, FileToIdConverter.json("tags/worldgen/biome"), (id, j) -> rawBiomes.put(id, values(j)));
        for (Identifier id : rawBiomes.keySet()) resolveTag(id, rawBiomes, biomeTags, new HashSet<>(), Identifier::tryParse);
        Map<Identifier, JsonArray> rawPotions = new HashMap<>();
        readJson(rm, FileToIdConverter.json("tags/potion"), (id, j) -> rawPotions.put(id, values(j)));
        for (Identifier id : rawPotions.keySet()) resolveTag(id, rawPotions, potionTags, new HashSet<>(), Identifier::tryParse);
    }

    private static JsonArray values(JsonElement j) {
        return j.isJsonObject() && j.getAsJsonObject().has("values") ? j.getAsJsonObject().getAsJsonArray("values") : new JsonArray();
    }

    private <T> Set<T> resolveTag(Identifier id, Map<Identifier, JsonArray> raw, Map<Identifier, Set<T>> out, Set<Identifier> seen,
                                  java.util.function.Function<String, T> lookup) {
        Set<T> done = out.get(id);
        if (done != null) return done;
        Set<T> set = new LinkedHashSet<>();
        if (!seen.add(id) || !raw.containsKey(id)) return set;
        for (JsonElement e : raw.get(id)) {
            String s = e.isJsonObject() ? e.getAsJsonObject().get("id").getAsString() : e.getAsString();
            if (s.startsWith("#")) set.addAll(resolveTag(Identifier.parse(s.substring(1)), raw, out, seen, lookup));
            else {
                T v = lookup.apply(s);
                if (v != null) set.add(v);
            }
        }
        out.put(id, set);
        return set;
    }

    // ------------------------------------------------------------------ Rezepte

    private void loadRecipes(ResourceManager rm, HolderLookup.Provider lookup) {
        RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, lookup);
        readJson(rm, FileToIdConverter.json("recipe"), (id, json) -> {
            if (json.isJsonObject() && "minecraft:brewing".equals(str(json.getAsJsonObject(), "type"))) {
                try {
                    brewing.add(json.getAsJsonObject(), t -> itemTags.getOrDefault(t, Set.of()), t -> potionTags.getOrDefault(t, Set.of()));
                } catch (Exception e) {
                    problems.add("brewing " + id + ": " + e);
                }
            }
            var parsed = Recipe.DIRECT_CODEC.parse(ops, json);
            if (parsed.isError()) {
                problems.add("recipe " + id + ": " + parsed.error().map(e -> e.message()).orElse("?"));
                return;
            }
            List<RecipeDisplay> displays;
            try {
                displays = parsed.getOrThrow().display();
            } catch (UnsupportedOperationException e) {
                skippedRecipes++; // Sonderrezepte (z. B. Karten kopieren) brauchen fertige Tags – zeigen wir ohnehin nicht als Raster
                return;
            }
            recipeCount++;
            for (RecipeDisplay d : displays) {
                Set<Item> res = new LinkedHashSet<>(), in = new LinkedHashSet<>();
                collect(d.result(), res);
                for (SlotDisplay s : inputsOf(d)) collect(s, in);
                RecipeEntry entry = new RecipeEntry(id, kindOf(d), d, res, in);
                for (Item i : res) producedBy.computeIfAbsent(i, k -> new ArrayList<>()).add(entry);
                for (Item i : in) usedIn.computeIfAbsent(i, k -> new ArrayList<>()).add(entry);
            }
        });
    }

    public static String kindOf(RecipeDisplay d) {
        if (d instanceof ShapedCraftingRecipeDisplay || d instanceof ShapelessCraftingRecipeDisplay) return "crafting";
        if (d instanceof FurnaceRecipeDisplay f) {
            Set<Item> st = new HashSet<>();
            collectStatic(f.craftingStation(), st);
            if (st.contains(Items.BLAST_FURNACE)) return "blasting";
            if (st.contains(Items.SMOKER)) return "smoking";
            if (st.contains(Items.CAMPFIRE)) return "campfire";
            return "smelting";
        }
        if (d instanceof SmithingRecipeDisplay) return "smithing";
        if (d instanceof StonecutterRecipeDisplay) return "stonecutting";
        return "other";
    }

    public static List<SlotDisplay> inputsOf(RecipeDisplay d) {
        if (d instanceof ShapedCraftingRecipeDisplay s) return s.ingredients();
        if (d instanceof ShapelessCraftingRecipeDisplay s) return s.ingredients();
        if (d instanceof FurnaceRecipeDisplay f) return List.of(f.ingredient());
        if (d instanceof SmithingRecipeDisplay s) return List.of(s.template(), s.base(), s.addition());
        if (d instanceof StonecutterRecipeDisplay s) return List.of(s.input());
        return List.of();
    }

    /** Alle Items, die in einem Slot stehen können (Tags aufgelöst). */
    public void collect(SlotDisplay s, Set<Item> out) {
        switch (s) {
            case SlotDisplay.ItemSlotDisplay i -> out.add(i.item().value());
            case SlotDisplay.ItemStackSlotDisplay i -> out.add(i.stack().item().value());
            case SlotDisplay.TagSlotDisplay t -> {
                if (t.tag().unwrapKey().isPresent()) out.addAll(itemTags.getOrDefault(t.tag().unwrapKey().get().location(), Set.of()));
                else t.tag().stream().forEach(h -> out.add(h.value()));
            }
            case SlotDisplay.Composite c -> c.contents().forEach(x -> collect(x, out));
            case SlotDisplay.WithRemainder w -> collect(w.input(), out);
            case SlotDisplay.SmithingTrimDemoSlotDisplay d -> collect(d.base(), out);
            case SlotDisplay.OnlyWithComponent o -> collect(o.source(), out);
            case SlotDisplay.WithAnyPotion p -> collect(p.display(), out);
            case SlotDisplay.DyedSlotDemo d -> collect(d.target(), out);
            default -> {
            }
        }
    }

    private static void collectStatic(SlotDisplay s, Set<Item> out) {
        if (s instanceof SlotDisplay.ItemSlotDisplay i) out.add(i.item().value());
        else if (s instanceof SlotDisplay.Composite c) c.contents().forEach(x -> collectStatic(x, out));
    }

    // ------------------------------------------------------------------ Loot

    private void loadLoot(ResourceManager rm) {
        readJson(rm, FileToIdConverter.json("loot_table"), (id, json) -> {
            lootTableCount++;
            String cat = id.getPath().contains("/") ? id.getPath().substring(0, id.getPath().indexOf('/')) : id.getPath();
            if (!json.isJsonObject() || !json.getAsJsonObject().has("pools")) return;
            if (cat.equals("blocks")) blockLoot.put(id, json.getAsJsonObject());
            if (cat.equals("entities")) entityLoot.put(id, json.getAsJsonObject());
            for (JsonElement pe : json.getAsJsonObject().getAsJsonArray("pools")) {
                JsonObject pool = pe.getAsJsonObject();
                boolean poolCond = pool.has("condition") || pool.has("conditions");
                List<JsonObject> entries = new ArrayList<>();
                flattenEntries(pool.getAsJsonArray("entries"), entries);
                double total = 0;
                for (JsonObject e : entries) total += weight(e);
                for (JsonObject e : entries) {
                    String type = str(e, "type");
                    boolean cond = poolCond || e.has("condition") || e.has("conditions");
                    int[] range = countRange(e);
                    double chance = total > 0 ? weight(e) / total : 0;
                    if (type.endsWith(":item")) {
                        Item it = item(str(e, "name"));
                        if (it != null) addLoot(it, new LootSource(id, cat, range[0], range[1], chance, cond));
                    } else if (type.endsWith(":tag")) {
                        String tag = e.has("items") ? str(e, "items") : str(e, "name");
                        if (tag.startsWith("#")) tag = tag.substring(1);
                        for (Item it : itemTags.getOrDefault(Identifier.parse(tag), Set.of()))
                            addLoot(it, new LootSource(id, cat, range[0], range[1], chance, cond));
                    }
                }
            }
        });
    }

    private void addLoot(Item it, LootSource s) {
        List<LootSource> l = loot.computeIfAbsent(it, k -> new ArrayList<>());
        for (LootSource o : l) if (o.table().equals(s.table())) return; // ein Eintrag pro Tabelle
        l.add(s);
        tableItems.computeIfAbsent(s.table(), k -> new ArrayList<>()).add(Map.entry(it, s));
    }

    /** Alternativen/Gruppen auflösen: am Ende stehen nur Item- und Tag-Einträge. */
    private static void flattenEntries(JsonArray arr, List<JsonObject> out) {
        if (arr == null) return;
        for (JsonElement el : arr) {
            JsonObject e = el.getAsJsonObject();
            if (e.has("children")) flattenEntries(e.getAsJsonArray("children"), out);
            else out.add(e);
        }
    }

    private static double weight(JsonObject e) {
        return e.has("weight") ? e.get("weight").getAsDouble() : 1;
    }

    /** Menge aus set_count (26.3: „modifier“, früher „functions“). */
    private static int[] countRange(JsonObject e) {
        int[] r = {1, 1};
        for (String key : new String[]{"modifier", "functions"}) {
            if (!e.has(key)) continue;
            JsonElement m = e.get(key);
            JsonArray list = m.isJsonArray() ? m.getAsJsonArray() : new JsonArray();
            if (m.isJsonObject()) list.add(m);
            for (JsonElement fe : list) {
                JsonObject f = fe.getAsJsonObject();
                if (!str(f, "type").endsWith("set_count") || !f.has("count")) continue;
                JsonElement c = f.get("count");
                if (c.isJsonPrimitive()) r[0] = r[1] = (int) c.getAsDouble();
                else {
                    JsonObject co = c.getAsJsonObject();
                    if (co.has("min") && co.has("max") && co.get("min").isJsonPrimitive() && co.get("max").isJsonPrimitive()) {
                        r[0] = (int) Math.floor(co.get("min").getAsDouble());
                        r[1] = (int) Math.ceil(co.get("max").getAsDouble());
                    } else if (co.has("n") && co.get("n").isJsonPrimitive()) {
                        r[0] = 0;
                        r[1] = co.get("n").getAsInt();
                    } else if (co.has("value") && co.get("value").isJsonPrimitive()) r[0] = r[1] = co.get("value").getAsInt();
                }
            }
        }
        return r;
    }

    // ------------------------------------------------------------------ Strukturen

    private void loadStructures(ResourceManager rm) {
        FileToIdConverter conv = new FileToIdConverter("structure", ".nbt");
        for (Map.Entry<Identifier, Resource> e : conv.listMatchingResources(rm).entrySet()) {
            Identifier id = conv.fileToId(e.getKey());
            String group = id.getPath().contains("/") ? id.getPath().substring(0, id.getPath().indexOf('/')) : id.getPath();
            try (InputStream in = e.getValue().open()) {
                CompoundTag nbt = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
                structureCount++;
                ListTag palette = nbt.getListOrEmpty("palette");
                if (palette.isEmpty()) for (Tag p : nbt.getListOrEmpty("palettes")) if (p instanceof ListTag lt) {
                    palette = lt;
                    break;
                }
                List<Block> pal = new ArrayList<>();
                for (Tag t : palette) {
                    Block b = null;
                    if (t instanceof CompoundTag c) b = block(c.getStringOr("Name", c.getStringOr("id", "")));
                    pal.add(b);
                }
                Template tp = new Template();
                for (Tag bt : nbt.getListOrEmpty("blocks")) {
                    if (!(bt instanceof CompoundTag bc)) continue;
                    int st = bc.getIntOr("state", -1);
                    Block b = st >= 0 && st < pal.size() ? pal.get(st) : null;
                    if (b != null && b != Blocks.AIR && b != Blocks.STRUCTURE_VOID && b != Blocks.JIGSAW && b != Blocks.STRUCTURE_BLOCK)
                        tp.blocks.merge(b, 1, Integer::sum);
                    CompoundTag be = bc.getCompoundOrEmpty("nbt");
                    String lt = be.getStringOr("LootTable", "");
                    if (!lt.isEmpty() && Identifier.tryParse(lt) instanceof Identifier li) tp.loot.add(li);
                    String pool = be.getStringOr("pool", "");
                    if (!pool.isEmpty() && Identifier.tryParse(pool) instanceof Identifier pi) tp.pools.add(pi);
                }
                for (Tag et : nbt.getListOrEmpty("entities")) {
                    if (!(et instanceof CompoundTag ec)) continue;
                    String eid = ec.getCompoundOrEmpty("nbt").getStringOr("id", "");
                    if (!eid.isEmpty()) tp.entities.add(eid);
                }
                templates.put(id.toString(), tp);
            } catch (Exception ex) {
                problems.add("structure " + id + ": " + ex);
            }
        }
    }

    private void paletteBlocks(ListTag palette, Set<Block> out) {
        for (Tag t : palette) {
            if (!(t instanceof CompoundTag c)) continue;
            String name = c.getStringOr("Name", c.getStringOr("id", ""));
            Block b = block(name);
            if (b != null && b != Blocks.AIR && b != Blocks.STRUCTURE_VOID && b != Blocks.JIGSAW) out.add(b);
        }
    }

    // ------------------------------------------------------------------ Mobs

    /** Natürliche Spawns stehen in 26.3 als Umgebungs-Attribut im Biom („gameplay/natural_mob_spawns“). */
    private void loadMobSpawns(ResourceManager rm) {
        try {
            readJson(rm, FileToIdConverter.json("worldgen/biome"), (biome, json) -> {
                if (!json.isJsonObject()) return;
                JsonObject attrs = json.getAsJsonObject().getAsJsonObject("attributes");
                if (attrs == null || !attrs.has("minecraft:gameplay/natural_mob_spawns")) return;
                JsonElement v = attrs.get("minecraft:gameplay/natural_mob_spawns");
                JsonObject arg = v.isJsonObject() && v.getAsJsonObject().has("argument") ? v.getAsJsonObject().getAsJsonObject("argument") : v.isJsonObject() ? v.getAsJsonObject() : null;
                if (arg == null || !arg.has("spawns_by_category")) return;
                for (Map.Entry<String, JsonElement> cat : arg.getAsJsonObject("spawns_by_category").entrySet()) {
                    if (!cat.getValue().isJsonArray()) continue;
                    int total = 0;
                    for (JsonElement e : cat.getValue().getAsJsonArray()) total += e.getAsJsonObject().has("weight") ? e.getAsJsonObject().get("weight").getAsInt() : 1;
                    for (JsonElement e : cat.getValue().getAsJsonArray()) {
                        JsonObject o = e.getAsJsonObject();
                        String type = str(o, "type");
                        int w = o.has("weight") ? o.get("weight").getAsInt() : 1;
                        int min = 1, max = 1;
                        JsonElement c = o.get("count");
                        if (c != null && c.isJsonPrimitive()) min = max = c.getAsInt();
                        else if (c != null && c.isJsonObject()) {
                            JsonObject co = c.getAsJsonObject();
                            min = co.has("min_inclusive") ? co.get("min_inclusive").getAsInt() : 1;
                            max = co.has("max_inclusive") ? co.get("max_inclusive").getAsInt() : min;
                        }
                        mobSpawns.computeIfAbsent(type, k -> new ArrayList<>()).add(new BiomeSpawn(biome, cat.getKey(), w, min, max, total > 0 ? w / (double) total : 0));
                    }
                }
            });
            readJson(rm, FileToIdConverter.json("trial_spawner"), (cfg, json) -> {
                Set<Identifier> ids = new HashSet<>();
                findStrings(json, "id", ids);
                for (Identifier e : ids) if (BuiltInRegistries.ENTITY_TYPE.containsKey(e)) mobTrialSpawners.computeIfAbsent(e.toString(), k -> new java.util.TreeSet<>()).add(cfg);
            });
        } catch (Throwable t) {
            problems.add("mob spawns: " + t);
        }
    }

    // ------------------------------------------------------------------ Weltgenerierung

    private void loadWorldgen(ResourceManager rm) {
        Map<Identifier, Set<Block>> direct = new HashMap<>();
        Map<Identifier, Set<Identifier>> refs = new HashMap<>(); // Feature → weitere Features (über placed oder direkt)
        Map<Identifier, Identifier> placedToFeature = new HashMap<>();
        readJson(rm, FileToIdConverter.json("worldgen/feature"), (id, json) -> {
            featureCount++;
            Set<Block> bl = new HashSet<>();
            Set<Identifier> r = new HashSet<>();
            scanFeature(json, bl, r, false);
            direct.put(id, bl);
            refs.put(id, r);
            if (json.isJsonObject()) {
                featureType.put(id, str(json.getAsJsonObject(), "type"));
                featureJson.put(id, json.getAsJsonObject());
            }
        });
        readJson(rm, FileToIdConverter.json("worldgen/placed_feature"), (id, json) -> {
            if (json.isJsonObject() && json.getAsJsonObject().get("feature") instanceof JsonElement f && f.isJsonPrimitive()) {
                Identifier fid = Identifier.parse(f.getAsString());
                placedToFeature.put(id, fid);
                placedJson.put(id, json.getAsJsonObject());
                placedOf.computeIfAbsent(fid, k -> new ArrayList<>()).add(id);
            }
        });
        // Feature-Verweise auf placed features in Features umrechnen
        for (Set<Identifier> r : refs.values()) {
            Set<Identifier> conv = new HashSet<>();
            for (Identifier x : r) conv.add(placedToFeature.getOrDefault(x, x));
            r.clear();
            r.addAll(conv);
        }
        // Biome → placed → feature (rekursiv mit allen verschachtelten Features)
        readJson(rm, FileToIdConverter.json("worldgen/biome"), (biome, json) -> {
            biomeCount++;
            allBiomes.add(biome);
            try {
                biomes.add(biome, json);
            } catch (Exception e) {
                problems.add("biome " + biome + ": " + e);
            }
            if (!json.isJsonObject() || !json.getAsJsonObject().has("features")) return;
            for (JsonElement step : json.getAsJsonObject().getAsJsonArray("features")) {
                if (!step.isJsonArray()) continue;
                for (JsonElement pf : step.getAsJsonArray()) {
                    if (!pf.isJsonPrimitive() || pf.getAsString().startsWith("#")) continue;
                    placedBiomes.computeIfAbsent(Identifier.parse(pf.getAsString()), k -> new java.util.TreeSet<>()).add(biome);
                    Identifier f = placedToFeature.get(Identifier.parse(pf.getAsString()));
                    if (f != null) featureBiomes.computeIfAbsent(f, k -> new java.util.TreeSet<>()).add(biome);
                }
            }
        });
        // Block → oberstes Feature (das in Biomen platziert wird)
        for (Identifier top : direct.keySet()) {
            Set<Block> all = new HashSet<>();
            gatherBlocks(top, direct, refs, all, new HashSet<>());
            featureBlocks.put(top, all);
            for (Block b : all) features.computeIfAbsent(b, k -> new java.util.TreeSet<>()).add(top);
        }
        loadFamilies(rm);
        loadDimensions(rm);
    }

    /** Höhe der Dimensionen und welche Biome darin vorkommen (über die Biomquelle der Dimension). */
    private void loadDimensions(ResourceManager rm) {
        readJson(rm, FileToIdConverter.json("worldgen/density_function"), (id, json) -> {
            if (id.getPath().contains("ore_vein") && json.isJsonObject()) densityFunctions.put(id, json.getAsJsonObject());
        });
        readJson(rm, FileToIdConverter.json("dimension_type"), (id, json) -> {
            if (!json.isJsonObject()) return;
            JsonObject o = json.getAsJsonObject();
            int min = o.has("min_y") ? o.get("min_y").getAsInt() : 0, h = o.has("height") ? o.get("height").getAsInt() : 256;
            int lh = o.has("logical_height") ? o.get("logical_height").getAsInt() : h;
            dimTypes.put(id, new int[]{min, h, lh});
        });
        // Zuordnung über die Tags des Spiels – Mod-Biome tragen diese Tags in aller Regel ebenfalls
        String[][] dims = {{"minecraft:overworld", "minecraft:is_overworld"}, {"minecraft:the_nether", "minecraft:is_nether"}, {"minecraft:the_end", "minecraft:is_end"}};
        for (String[] d : dims) {
            Set<Identifier> b = biomeTags.get(Identifier.parse(d[1]));
            if (b != null) biomesIn.put(Identifier.parse(d[0]), new java.util.TreeSet<>(b));
        }
        // Dimensionen aus Datenpaketen (auch von Mods) mit fester Biomliste
        readJson(rm, FileToIdConverter.json("dimension"), (id, json) -> {
            if (!json.isJsonObject() || biomesIn.containsKey(id)) return;
            Set<Identifier> b = new java.util.TreeSet<>();
            collectBiomes(json, b);
            if (!b.isEmpty()) biomesIn.put(id, b);
        });
    }

    private static void collectBiomes(JsonElement e, Set<Identifier> out) {
        if (e.isJsonObject()) {
            for (Map.Entry<String, JsonElement> en : e.getAsJsonObject().entrySet()) {
                if (en.getKey().equals("biome") && en.getValue().isJsonPrimitive()) {
                    Identifier b = Identifier.tryParse(en.getValue().getAsString());
                    if (b != null) out.add(b);
                } else collectBiomes(en.getValue(), out);
            }
        } else if (e.isJsonArray()) for (JsonElement x : e.getAsJsonArray()) collectBiomes(x, out);
    }

    // ------------------------------------------------------------------ Strukturen als Wiki-Themen

    private static final Map<String, String> TITLES = Map.ofEntries(Map.entry("mansion", "Woodland Mansion"), Map.entry("fortress", "Nether Fortress"),
            Map.entry("monument", "Ocean Monument"), Map.entry("jungle_pyramid", "Jungle Temple"), Map.entry("swamp_hut", "Witch Hut"),
            Map.entry("bastion_remnant", "Bastion Remnant"), Map.entry("end_city", "End City"), Map.entry("villages", "Villages"),
            Map.entry("ruined_portals", "Ruined Portals"), Map.entry("ocean_ruins", "Ocean Ruins"), Map.entry("shipwrecks", "Shipwrecks"),
            Map.entry("mineshafts", "Mineshafts"), Map.entry("abandoned_camp", "Abandoned Camps"), Map.entry("nether_fossils", "Nether Fossils"),
            Map.entry("trail_ruins", "Trail Ruins"), Map.entry("trial_chambers", "Trial Chambers"), Map.entry("ancient_cities", "Ancient Cities"),
            Map.entry("ancient_city", "Ancient City"), Map.entry("igloos", "Igloos"), Map.entry("desert_pyramids", "Desert Pyramids"),
            Map.entry("strongholds", "Strongholds"), Map.entry("buried_treasures", "Buried Treasure"), Map.entry("pillager_outposts", "Pillager Outposts"),
            Map.entry("end_cities", "End Cities"), Map.entry("jungle_temples", "Jungle Temples"), Map.entry("woodland_mansions", "Woodland Mansions"),
            Map.entry("swamp_huts", "Witch Huts"), Map.entry("ocean_monuments", "Ocean Monuments"));

    /** Strukturen ohne Jigsaw: in welchem Ordner ihre Baupläne liegen (die übrigen baut das Spiel im Code). */
    private static final Map<String, String> FOLDERS = Map.of("igloo", "igloo", "ocean_ruin", "underwater_ruin", "shipwreck", "shipwreck",
            "woodland_mansion", "woodland_mansion", "ruined_portal", "ruined_portal", "nether_fossil", "nether_fossils", "end_city", "end_city");

    /** Zusätzliche Namen, unter denen ihre Truhen-Tabellen heißen. */
    private static final Map<String, List<String>> LOOT_HINTS = Map.of("jungle_pyramid", List.of("jungle_temple"), "fortress", List.of("nether_bridge"),
            "mineshaft", List.of("abandoned_mineshaft"), "mineshaft_mesa", List.of("abandoned_mineshaft"), "igloo", List.of("igloo_chest"),
            "end_city", List.of("end_city_treasure"), "mansion", List.of("woodland_mansion"), "ocean_ruin_cold", List.of("underwater_ruin", "ocean_ruin_cold"),
            "ocean_ruin_warm", List.of("underwater_ruin", "ocean_ruin_warm"), "bastion_remnant", List.of("bastion"));

    public static String familyTitle(String id) {
        String t = TITLES.get(id);
        return t != null ? t : Names.pretty(id);
    }

    private void loadFamilies(ResourceManager rm) {
        Map<Identifier, JsonObject> defs = new HashMap<>();
        readJson(rm, FileToIdConverter.json("worldgen/structure"), (id, j) -> {
            if (j.isJsonObject()) defs.put(id, j.getAsJsonObject());
        });
        // Pools: Elemente (Baupläne) und ihre Prozessoren
        Map<Identifier, List<String[]>> pools = new HashMap<>();
        readJson(rm, FileToIdConverter.json("worldgen/template_pool"), (id, j) -> {
            List<String[]> els = new ArrayList<>();
            collectPoolElements(j, els);
            pools.put(id, els);
            if (j.isJsonObject() && j.getAsJsonObject().get("fallback") instanceof JsonElement fb && fb.isJsonPrimitive())
                els.add(new String[]{"#pool", fb.getAsString()});
        });
        Map<Identifier, Set<Identifier>> processorLoot = new HashMap<>();
        readJson(rm, FileToIdConverter.json("worldgen/processor_list"), (id, j) -> {
            Set<Identifier> lt = new HashSet<>();
            findStrings(j, "loot_table", lt);
            processorLoot.put(id, lt);
        });
        // Strukturen nach Sets gruppieren: gleicher Anfang (village_*, ruined_portal*) = eine Familie
        readJson(rm, FileToIdConverter.json("worldgen/structure_set"), (setId, j) -> {
            if (!j.isJsonObject()) return;
            JsonObject o = j.getAsJsonObject();
            List<Identifier> members = new ArrayList<>();
            for (JsonElement e : o.getAsJsonArray("structures"))
                members.add(Identifier.parse(e.getAsJsonObject().get("structure").getAsString()));
            boolean together = members.size() > 1 && sharedPrefix(members);
            for (Identifier m : members) {
                String famId = together ? setId.getPath() : m.getPath();
                Family f = families.computeIfAbsent(famId, k -> {
                    Family nf = new Family();
                    nf.id = k;
                    nf.title = familyTitle(k);
                    return nf;
                });
                f.structures.add(m);
                f.placement = o.getAsJsonObject("placement");
                structureFamily.put(m, famId);
                JsonObject def = defs.get(m);
                if (def == null) continue;
                f.type = str(def, "type");
                // Biome
                String bio = str(def, "biomes");
                if (bio.startsWith("#")) f.biomes.addAll(biomeTags.getOrDefault(Identifier.parse(bio.substring(1)), Set.of()));
                else if (!bio.isEmpty()) f.biomes.add(Identifier.parse(bio));
                // Mobs
                if (def.get("spawn_overrides") instanceof JsonObject so)
                    for (var cat : so.entrySet()) {
                        if (!(cat.getValue() instanceof JsonObject co) || !co.has("spawns")) continue;
                        for (JsonElement sp : co.getAsJsonArray("spawns"))
                            f.spawns.computeIfAbsent(cat.getKey(), k -> new java.util.TreeSet<>()).add(str(sp.getAsJsonObject(), "type"));
                    }
                // Baupläne
                String start = str(def, "start_pool");
                if (!start.isEmpty()) walkPools(Identifier.parse(start), pools, processorLoot, f, new HashSet<>());
                else {
                    String folder = FOLDERS.get(f.type.replace("minecraft:", ""));
                    if (folder != null) {
                        for (var t : templates.entrySet())
                            if (Identifier.parse(t.getKey()).getPath().startsWith(folder + "/")) addTemplate(f, t.getKey(), t.getValue());
                    } else f.codeBuilt = true;
                }
            }
        });
        // Truhen nach Namen (für Strukturen, deren Truhen das Spiel im Code füllt)
        for (Family f : families.values()) {
            List<String> hints = new ArrayList<>();
            hints.add(f.id);
            for (Identifier s : f.structures) {
                hints.add(s.getPath());
                hints.addAll(LOOT_HINTS.getOrDefault(s.getPath(), List.of()));
            }
            for (Identifier table : tableItems.keySet()) {
                String p = table.getPath();
                if (!p.startsWith("chests/") && !p.startsWith("archaeology/")) continue;
                String rest = p.substring(p.indexOf('/') + 1);
                for (String h : hints) {
                    String hs = h.endsWith("s") && !h.endsWith("ss") ? h.substring(0, h.length() - 1) : h;
                    if (rest.equals(h) || rest.startsWith(h + "/") || rest.startsWith(h + "_") || rest.startsWith(hs + "/") || rest.startsWith(hs + "_") || rest.equals(hs)) {
                        f.loot.add(table);
                        break;
                    }
                }
            }
            for (Block b : f.blocks.keySet()) structures.computeIfAbsent(b, k -> new java.util.TreeSet<>()).add(f.id);
            for (String tid : f.templates) {
                Template tp = templates.get(tid);
                if (tp != null) for (String e : tp.entities) mobStructures.computeIfAbsent(e, k -> new java.util.TreeSet<>()).add(f.id);
            }
            for (Set<String> ids : f.spawns.values()) for (String e : ids) mobStructures.computeIfAbsent(e, k -> new java.util.TreeSet<>()).add(f.id);
        }
    }

    private static boolean sharedPrefix(List<Identifier> ids) {
        String first = ids.get(0).getPath();
        String head = first.contains("_") ? first.substring(0, first.indexOf('_')) : first;
        for (Identifier i : ids) if (!i.getPath().startsWith(head)) return false;
        return true;
    }

    private void walkPools(Identifier pool, Map<Identifier, List<String[]>> pools, Map<Identifier, Set<Identifier>> procLoot, Family f, Set<Identifier> seen) {
        if (!seen.add(pool)) return;
        for (String[] el : pools.getOrDefault(pool, List.of())) {
            if (el[0].equals("#pool")) {
                walkPools(Identifier.parse(el[1]), pools, procLoot, f, seen);
                continue;
            }
            Template t = templates.get(Identifier.parse(el[0]).toString());
            if (el[1] != null && Identifier.tryParse(el[1]) instanceof Identifier pr) f.loot.addAll(procLoot.getOrDefault(pr, Set.of()));
            if (t == null) continue;
            addTemplate(f, Identifier.parse(el[0]).toString(), t);
            for (Identifier next : t.pools) if (!next.getPath().equals("empty")) walkPools(next, pools, procLoot, f, seen);
        }
    }

    private void addTemplate(Family f, String key, Template t) {
        if (!f.templates.add(key)) return;
        t.blocks.forEach((b, c) -> f.blocks.merge(b, c, Integer::sum));
        f.loot.addAll(t.loot);
    }

    /** Elemente eines Pools: {Bauplan, Prozessor-Liste oder null}; verschachtelte Listen werden aufgelöst. */
    private static void collectPoolElements(JsonElement j, List<String[]> out) {
        if (j.isJsonArray()) for (JsonElement e : j.getAsJsonArray()) collectPoolElements(e, out);
        else if (j.isJsonObject()) {
            JsonObject o = j.getAsJsonObject();
            if (o.has("location") && o.get("location").isJsonPrimitive()) {
                String proc = o.has("processors") && o.get("processors").isJsonPrimitive() ? o.get("processors").getAsString() : null;
                out.add(new String[]{o.get("location").getAsString(), proc});
                return;
            }
            for (var e : o.entrySet()) collectPoolElements(e.getValue(), out);
        }
    }

    private static void findStrings(JsonElement j, String key, Set<Identifier> out) {
        if (j.isJsonArray()) for (JsonElement e : j.getAsJsonArray()) findStrings(e, key, out);
        else if (j.isJsonObject())
            for (var e : j.getAsJsonObject().entrySet()) {
                if (e.getKey().equals(key) && e.getValue().isJsonPrimitive() && Identifier.tryParse(e.getValue().getAsString()) instanceof Identifier i) out.add(i);
                else findStrings(e.getValue(), key, out);
            }
    }

    private static void gatherBlocks(Identifier f, Map<Identifier, Set<Block>> direct, Map<Identifier, Set<Identifier>> refs,
                                     Set<Block> out, Set<Identifier> seen) {
        if (!seen.add(f)) return;
        out.addAll(direct.getOrDefault(f, Set.of()));
        for (Identifier r : refs.getOrDefault(f, Set.of())) gatherBlocks(r, direct, refs, out, seen);
    }

    private static final Set<String> EXCLUDED = Set.of("target", "targets_predicate", "predicate", "can_place_on", "can_replace",
            "cannot_replace", "invalid_blocks", "replaceable", "block_predicate", "allowed_placement");

    /** Blöcke, die ein Feature platziert (nur „state“/„Name“/„data“, keine Ersetzungs-Regeln), und Verweise auf andere Features. */
    private void scanFeature(JsonElement j, Set<Block> blocks, Set<Identifier> refs, boolean inPredicate) {
        if (j.isJsonArray()) {
            for (JsonElement e : j.getAsJsonArray()) scanFeature(e, blocks, refs, inPredicate);
        } else if (j.isJsonObject()) {
            JsonObject o = j.getAsJsonObject();
            boolean pred = inPredicate || o.has("predicate_type");
            for (Map.Entry<String, JsonElement> e : o.entrySet()) {
                String k = e.getKey();
                JsonElement v = e.getValue();
                if (EXCLUDED.contains(k)) continue;
                if (v.isJsonArray() && !pred && k.contains("placements")) {
                    for (JsonElement x : v.getAsJsonArray())
                        if (x.isJsonPrimitive() && block(x.getAsString()) instanceof Block b && b != Blocks.AIR) blocks.add(b);
                    continue;
                }
                if (v.isJsonPrimitive() && v.getAsJsonPrimitive().isString()) {
                    String s = v.getAsString();
                    // 26.3: Zustände als {"id": "minecraft:…", "properties": …}
                    if (!pred && (k.equals("state") || k.equals("Name") || k.equals("data") || (k.equals("id") && o.has("properties") || k.equals("id") && o.size() == 1))) {
                        Block b = block(s);
                        if (b != null && b != Blocks.AIR) blocks.add(b);
                    } else if (k.equals("feature") && !s.startsWith("#")) refs.add(Identifier.parse(s));
                } else scanFeature(v, blocks, refs, pred);
            }
        }
    }

    // ------------------------------------------------------------------ Hilfen

    private void readJson(ResourceManager rm, FileToIdConverter conv, java.util.function.BiConsumer<Identifier, JsonElement> fn) {
        for (Map.Entry<Identifier, Resource> e : conv.listMatchingResources(rm).entrySet()) {
            Identifier id = conv.fileToId(e.getKey());
            try (Reader r = e.getValue().openAsReader()) {
                fn.accept(id, JsonParser.parseReader(r));
            } catch (Exception ex) {
                problems.add(conv.prefix() + " " + id + ": " + ex);
            }
        }
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    private static Item item(String id) {
        if (id == null || id.isEmpty()) return null;
        Identifier i = Identifier.tryParse(id);
        return i != null && BuiltInRegistries.ITEM.containsKey(i) ? BuiltInRegistries.ITEM.getValue(i) : null;
    }

    private static Block block(String id) {
        if (id == null || id.isEmpty()) return null;
        Identifier i = Identifier.tryParse(id);
        return i != null && BuiltInRegistries.BLOCK.containsKey(i) ? BuiltInRegistries.BLOCK.getValue(i) : null;
    }

    public List<RecipeEntry> producedBy(Item i) {
        return producedBy.getOrDefault(i, List.of());
    }

    public List<RecipeEntry> usedIn(Item i) {
        return usedIn.getOrDefault(i, List.of());
    }

    public List<LootSource> loot(Item i) {
        return loot.getOrDefault(i, List.of());
    }

    public Set<String> structures(Block b) {
        return structures.getOrDefault(b, Set.of());
    }

    public Set<Identifier> features(Block b) {
        return features.getOrDefault(b, Set.of());
    }

    public String summary() {
        return recipeCount + " recipes (" + skippedRecipes + " special skipped), " + lootTableCount + " loot tables, " + structureCount + " structure files, " + featureCount
                + " features, " + biomeCount + " biomes, " + itemTags.size() + " item tags · " + buildMillis + " ms"
                + (problems.isEmpty() ? "" : " · " + problems.size() + " problems");
    }
}
