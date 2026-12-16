package de.lordmeep.meepedia.inv;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.lordmeep.meepedia.data.MeepediaIndex;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.display.FurnaceRecipeDisplay;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.display.RecipeDisplayEntry;
import net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;

/**
 * Zutaten eines Rezepts in Werkbank, Inventar-Raster oder Ofen legen (wie JEI).
 *
 * 1. Steht das Rezept im Rezeptbuch des Spielers, macht es der Server selbst (genau wie ein Klick im Rezeptbuch,
 *    mit Shift so viele wie möglich).
 * 2. Sonst legt Meepedia die Items mit normalen Inventar-Klicks hinein. „So viele wie möglich“ verteilt dabei ganze
 *    Stapel gleichmäßig auf die Felder (wie Ziehen mit der Maus).
 */
public final class RecipeFill {
    private RecipeFill() {}

    /** Wohin gelegt wird: Raster-Slots (Zeile für Zeile), Rastergröße, Art. */
    public record Target(AbstractContainerMenu menu, int[] grid, int size, String kind) {}

    public static Target target(Screen s) {
        if (!(s instanceof AbstractContainerScreen<?> cs)) return null;
        AbstractContainerMenu m = cs.getMenu();
        if (m instanceof CraftingMenu) return new Target(m, range(1, 9), 3, "crafting");
        if (m instanceof InventoryMenu) return new Target(m, range(1, 4), 2, "crafting");
        if (m instanceof AbstractFurnaceMenu) {
            String n = m.getClass().getSimpleName();
            String kind = n.contains("Blast") ? "blasting" : n.contains("Smoker") ? "smoking" : "smelting";
            return new Target(m, new int[]{0}, 1, kind);
        }
        return null;
    }

    private static int[] range(int from, int n) {
        int[] r = new int[n];
        for (int i = 0; i < n; i++) r[i] = from + i;
        return r;
    }

    /** Passt das Rezept in dieses Menü? */
    public static boolean fits(MeepediaIndex.RecipeEntry e, Target t) {
        if (t == null || e == null || !e.kind().equals(t.kind())) return false;
        RecipeDisplay d = e.display();
        if (d instanceof ShapedCraftingRecipeDisplay s) return s.width() <= t.size() && s.height() <= t.size();
        if (d instanceof ShapelessCraftingRecipeDisplay s) return s.ingredients().size() <= t.size() * t.size();
        return d instanceof FurnaceRecipeDisplay;
    }

    // ---------- Plan: welche Zutat in welches Feld, und mit welchem Item

    /** Für jedes Raster-Feld (Index in target.grid) die Zutat, oder null */
    private static SlotDisplay[] layout(MeepediaIndex.RecipeEntry e, Target t) {
        SlotDisplay[] out = new SlotDisplay[t.grid().length];
        RecipeDisplay d = e.display();
        if (d instanceof ShapedCraftingRecipeDisplay s) {
            for (int r = 0; r < s.height(); r++)
                for (int c = 0; c < s.width(); c++) out[r * t.size() + c] = s.ingredients().get(r * s.width() + c);
        } else if (d instanceof ShapelessCraftingRecipeDisplay s) {
            for (int i = 0; i < s.ingredients().size(); i++) out[i] = s.ingredients().get(i);
        } else if (d instanceof FurnaceRecipeDisplay f) out[0] = f.ingredient();
        for (int i = 0; i < out.length; i++) if (out[i] instanceof SlotDisplay.Empty) out[i] = null;
        return out;
    }

    /** Wie viele von jedem Item der Spieler hat (Inventar, ohne Rüstung). */
    public static Map<Item, Integer> stock() {
        Map<Item, Integer> m = new HashMap<>();
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return m;
        Inventory inv = p.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty()) m.merge(st.getItem(), st.getCount(), Integer::sum);
        }
        return m;
    }

    /** Für jede Zutat das Item, das der Spieler am meisten hat (gleiche Zutat → gleiches Item). */
    private static Map<SlotDisplay, Item> choose(MeepediaIndex idx, SlotDisplay[] lay, Map<Item, Integer> stock) {
        Map<SlotDisplay, Item> pick = new IdentityHashMap<>();
        Map<SlotDisplay, Integer> uses = new IdentityHashMap<>();
        for (SlotDisplay sd : lay) if (sd != null) uses.merge(sd, 1, Integer::sum);
        for (SlotDisplay sd : uses.keySet()) {
            Set<Item> cand = new LinkedHashSet<>();
            idx.collect(sd, cand);
            Item best = null;
            int bestN = -1;
            for (Item it : cand) {
                int n = stock.getOrDefault(it, 0);
                if (n > bestN) {
                    best = it;
                    bestN = n;
                }
            }
            if (best != null) pick.put(sd, best);
        }
        return pick;
    }

    /** Zutaten (Index in der Zutatenliste des Rezepts), die für einen Durchgang fehlen. */
    public static Set<Integer> missing(MeepediaIndex idx, MeepediaIndex.RecipeEntry e, Target t) {
        Set<Integer> miss = new java.util.TreeSet<>();
        if (!fits(e, t)) return miss;
        List<SlotDisplay> ins = MeepediaIndex.inputsOf(e.display());
        SlotDisplay[] lay = layout(e, t);
        Map<Item, Integer> stock = stock();
        Map<SlotDisplay, Item> pick = choose(idx, lay, stock);
        Map<Item, Integer> left = new HashMap<>(stock);
        for (int j = 0; j < ins.size(); j++) {
            SlotDisplay sd = ins.get(j);
            if (sd == null || sd instanceof SlotDisplay.Empty) continue;
            Item it = pick.get(sd);
            int n = it == null ? 0 : left.getOrDefault(it, 0);
            if (n <= 0) miss.add(j);
            else left.put(it, n - 1);
        }
        return miss;
    }

    // ---------- Ausführen

    /** @return Meldung bei Problemen, sonst null */
    public static String fill(MeepediaIndex idx, MeepediaIndex.RecipeEntry e, Screen screen, boolean max) {
        Target t = target(screen);
        if (!fits(e, t)) return "This recipe doesn't fit here";
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || mc.gameMode == null || p.containerMenu != t.menu()) return "The menu was closed";
        if (!t.menu().getCarried().isEmpty()) return "Put down the item on your cursor first";
        // 1. Rezeptbuch: der Server legt die Zutaten selbst
        RecipeDisplayEntry book = fromRecipeBook(e);
        if (book != null) {
            mc.gameMode.handlePlaceRecipe(t.menu().containerId, book.id(), max);
            return null;
        }
        // 2. von Hand
        return manual(idx, e, t, max);
    }

    private static RecipeDisplayEntry fromRecipeBook(MeepediaIndex.RecipeEntry e) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return null;
        try {
            ContextMap ctx = SlotDisplayContext.fromLevel(mc.level);
            for (var coll : mc.player.getRecipeBook().getCollections()) {
                for (RecipeDisplayEntry be : coll.getRecipes()) {
                    RecipeDisplay bd = be.display();
                    if (bd.getClass() != e.display().getClass()) continue;
                    if (bd instanceof ShapedCraftingRecipeDisplay a && e.display() instanceof ShapedCraftingRecipeDisplay b
                            && (a.width() != b.width() || a.height() != b.height())) continue;
                    if (!sameResult(be, e, ctx) || !sameInputs(bd, e.display(), ctx)) continue;
                    return be;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static boolean sameResult(RecipeDisplayEntry be, MeepediaIndex.RecipeEntry e, ContextMap ctx) {
        for (ItemStack st : be.resultItems(ctx)) if (e.results().contains(st.getItem())) return true;
        return false;
    }

    private static boolean sameInputs(RecipeDisplay a, RecipeDisplay b, ContextMap ctx) {
        List<SlotDisplay> la = MeepediaIndex.inputsOf(a), lb = MeepediaIndex.inputsOf(b);
        if (la.size() != lb.size()) return false;
        MeepediaIndex idx = MeepediaIndex.current();
        for (int i = 0; i < la.size(); i++) {
            Set<Item> ia = new java.util.HashSet<>();
            for (ItemStack st : la.get(i).resolveForStacks(ctx)) ia.add(st.getItem());
            Set<Item> ib = new java.util.HashSet<>();
            if (idx != null) idx.collect(lb.get(i), ib);
            if (ia.isEmpty() != ib.isEmpty()) return false;
            if (!ia.isEmpty() && java.util.Collections.disjoint(ia, ib)) return false;
        }
        return true;
    }

    private static String manual(MeepediaIndex idx, MeepediaIndex.RecipeEntry e, Target t, boolean max) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        AbstractContainerMenu m = t.menu();
        int id = m.containerId;
        // Raster leeren
        for (int g : t.grid()) if (m.getSlot(g).hasItem()) mc.gameMode.handleContainerInput(id, g, 0, ContainerInput.QUICK_MOVE, p);
        SlotDisplay[] lay = layout(e, t);
        Map<Item, Integer> stock = stock();
        Map<SlotDisplay, Item> pick = choose(idx, lay, stock);
        // Felder nach Item gruppieren
        Map<Item, List<Integer>> groups = new LinkedHashMap<>();
        for (int i = 0; i < lay.length; i++) {
            if (lay[i] == null) continue;
            Item it = pick.get(lay[i]);
            if (it == null || stock.getOrDefault(it, 0) <= 0) return "Missing ingredients";
            groups.computeIfAbsent(it, k -> new ArrayList<>()).add(t.grid()[i]);
        }
        for (var g : groups.entrySet()) if (stock.getOrDefault(g.getKey(), 0) < g.getValue().size()) return "Missing ingredients";
        for (var g : groups.entrySet()) {
            Item it = g.getKey();
            List<Integer> targets = g.getValue();
            if (!max) {
                // ein Durchgang: je ein Item pro Feld (Rechtsklick legt eins ab)
                int src = source(m, p, it);
                if (src < 0) return "Missing ingredients";
                mc.gameMode.handleContainerInput(id, src, 0, ContainerInput.PICKUP, p);
                for (int tg : targets) {
                    if (m.getCarried().isEmpty()) {
                        src = source(m, p, it);
                        if (src < 0) break;
                        mc.gameMode.handleContainerInput(id, src, 0, ContainerInput.PICKUP, p);
                    }
                    mc.gameMode.handleContainerInput(id, tg, 1, ContainerInput.PICKUP, p);
                }
                putBack(mc, m, p);
            } else {
                // so viele wie möglich: ganze Stapel gleichmäßig verteilen (wie Ziehen mit gedrückter linker Maustaste)
                int guard = 0;
                while (guard++ < 40) {
                    int src = source(m, p, it);
                    if (src < 0) break;
                    int count = m.getSlot(src).getItem().getCount();
                    if (count < targets.size()) break;
                    boolean room = false;
                    for (int tg : targets) if (m.getSlot(tg).getItem().getCount() < m.getSlot(tg).getMaxStackSize(m.getSlot(src).getItem())) room = true;
                    if (!room) break;
                    mc.gameMode.handleContainerInput(id, src, 0, ContainerInput.PICKUP, p);
                    if (targets.size() == 1) mc.gameMode.handleContainerInput(id, targets.get(0), 0, ContainerInput.PICKUP, p);
                    else {
                        mc.gameMode.handleContainerInput(id, -999, AbstractContainerMenu.getQuickcraftMask(0, 0), ContainerInput.QUICK_CRAFT, p);
                        for (int tg : targets) mc.gameMode.handleContainerInput(id, tg, AbstractContainerMenu.getQuickcraftMask(1, 0), ContainerInput.QUICK_CRAFT, p);
                        mc.gameMode.handleContainerInput(id, -999, AbstractContainerMenu.getQuickcraftMask(2, 0), ContainerInput.QUICK_CRAFT, p);
                    }
                    putBack(mc, m, p);
                }
            }
        }
        return null;
    }

    /** Inventar-Slot (im Menü) mit diesem Item, kleinster Stapel zuerst bei „einmal“, sonst egal */
    private static int source(AbstractContainerMenu m, LocalPlayer p, Item it) {
        int best = -1, bestN = Integer.MAX_VALUE;
        for (int i = 0; i < m.slots.size(); i++) {
            Slot s = m.slots.get(i);
            if (s.container != p.getInventory() || !s.hasItem() || s.getItem().getItem() != it) continue;
            if (s.getContainerSlot() >= 36) continue; // keine Rüstung/zweite Hand
            if (s.getItem().getCount() < bestN) {
                best = i;
                bestN = s.getItem().getCount();
            }
        }
        return best;
    }

    /** Rest vom Cursor zurück ins Inventar legen. */
    private static void putBack(Minecraft mc, AbstractContainerMenu m, LocalPlayer p) {
        if (m.getCarried().isEmpty()) return;
        Item it = m.getCarried().getItem();
        // zuerst ein Stapel desselben Items, sonst ein freier Platz
        for (int pass = 0; pass < 2 && !m.getCarried().isEmpty(); pass++) {
            for (int i = 0; i < m.slots.size() && !m.getCarried().isEmpty(); i++) {
                Slot s = m.slots.get(i);
                if (s.container != p.getInventory() || s.getContainerSlot() >= 36) continue;
                boolean ok = pass == 0 ? s.hasItem() && s.getItem().getItem() == it && s.getItem().getCount() < s.getItem().getMaxStackSize() : !s.hasItem();
                if (ok) mc.gameMode.handleContainerInput(m.containerId, i, 0, ContainerInput.PICKUP, p);
            }
        }
    }
}
