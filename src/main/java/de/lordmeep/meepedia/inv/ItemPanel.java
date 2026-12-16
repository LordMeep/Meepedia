package de.lordmeep.meepedia.inv;

import static de.lordmeep.meep.ui.Theme.*;
import static de.lordmeep.meep.ui.Ui.c;
import static de.lordmeep.meep.ui.Ui.lighten;

import java.awt.Font;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.mojang.blaze3d.platform.InputConstants;

import de.lordmeep.meep.screen.MeepToast;
import de.lordmeep.meep.screen.OverlayCanvas;
import de.lordmeep.meep.screen.UiSounds;
import de.lordmeep.meep.ui.Fonts;
import de.lordmeep.meep.ui.Theme;
import de.lordmeep.meep.ui.Ui;
import de.lordmeep.meepedia.data.ItemCatalog;
import de.lordmeep.meepedia.data.MeepediaIndex;
import de.lordmeep.meepedia.data.Names;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Itemliste rechts neben Inventaren (wie JEI/REI, aber im MeepOS-Stil). Standardmäßig eingeklappt: ein kleiner Griff
 * am rechten Rand. Wird nicht angezeigt, wenn JEI oder REI da ist.
 *
 * Bedienung: Klick = Meepedia-Seite, Rechtsklick = Verwendung, Strg+Klick = Zutaten in Werkbank/Ofen legen (mit Shift
 * so viele wie möglich), Mittelklick oder Alt+Klick = anheften. Suche mit @mod, #tag und -ausschließen.
 *
 * Koordinaten: alles hier in GUI-Pixeln; die Fläche zeichnet ein {@link OverlayCanvas} (virtuelle Höhe 720), die Items
 * zeichnet das Spiel selbst darüber.
 */
public final class ItemPanel {
    private ItemPanel() {}

    private static final OverlayCanvas CANVAS = new OverlayCanvas("meepedia_items");
    private static final int CELL = 18;

    private static boolean open = loadOpen();
    private static final StringBuilder query = new StringBuilder();
    private static boolean focused;
    private static Screen focusScreen;
    private static int scrollRow;
    private static String filter = "all"; // all | pinned | craftable
    private static final Set<String> pins = loadPins();
    private static List<Item> all, shown;
    private static String shownFor = null;
    private static Item lastHover;

    private record Box(int x, int y, int w, int h, int gridX, int gridY, int cols, int rows, int searchY, int chipsY) {}

    private static Box box;
    /** Lage der Liste, auch wenn sie gerade zu ist (für das Ein- und Ausfahren) */
    private static Box geo;
    /** 0 = zu, 1 = offen; fährt weich dazwischen */
    private static float slide = -1;
    private static long slideAt;
    private static final float SLIDE_MS = 200f;
    /** Scrollleiste wird gezogen */
    private static boolean dragBar;
    private static int lastRowsTotal;
    private static int tabX, tabY, tabW = 12, tabH = 34;
    private static boolean tabVisible;
    /** Filter-Chips (GUI-Pixel): id, x, w */
    private static final List<Object[]> chips = new ArrayList<>();

    // ---------- Daten

    private static List<Item> base() {
        if (all == null || all.isEmpty()) {
            List<Item> l = new ArrayList<>();
            for (var g : ItemCatalog.groups(MeepediaIndex.current())) l.addAll(g.items());
            all = l;
        }
        return all;
    }

    private static long craftableAt;
    private static int craftableStock;
    private static Set<Item> craftable = Set.of();

    /** Was sich mit dem jetzigen Inventar in einer Werkbank herstellen lässt (höchstens einmal pro Sekunde neu). */
    private static Set<Item> craftable() {
        MeepediaIndex idx = MeepediaIndex.current();
        if (idx == null) return Set.of();
        var stock = RecipeFill.stock();
        long now = System.currentTimeMillis();
        if (stock.hashCode() == craftableStock && now - craftableAt < 5000) return craftable;
        if (now - craftableAt < 1000) return craftable;
        RecipeFill.Target t = new RecipeFill.Target(null, new int[9], 3, "crafting");
        Set<Item> out = new LinkedHashSet<>();
        for (var en : idx.producedBy.entrySet()) {
            for (var r : en.getValue()) {
                if (!RecipeFill.fits(r, t)) continue;
                if (RecipeFill.missing(idx, r, t).isEmpty()) {
                    out.add(en.getKey());
                    break;
                }
            }
        }
        craftable = out;
        craftableStock = stock.hashCode();
        craftableAt = now;
        return out;
    }

    private static List<Item> items() {
        String q = query.toString().trim().toLowerCase(Locale.ROOT);
        Set<Item> craft = filter.equals("craftable") ? craftable() : null;
        String key = q + "|" + filter + "|" + pins.size() + "|" + (craft == null ? 0 : craft.hashCode());
        if (shown != null && key.equals(shownFor)) return shown;
        List<Item> src = new ArrayList<>();
        // angeheftete zuerst
        for (Item it : base()) if (pins.contains(Names.id(it))) src.add(it);
        if (!filter.equals("pinned")) for (Item it : base()) if (!pins.contains(Names.id(it))) src.add(it);
        List<Item> out = new ArrayList<>();
        String[] words = q.isEmpty() ? new String[0] : q.split("\\s+");
        for (Item it : src) {
            if (craft != null && !craft.contains(it)) continue;
            if (matches(it, words)) out.add(it);
        }
        if (!key.split("\\|")[0].equals(shownFor == null ? "" : shownFor.split("\\|", -1)[0])) scrollRow = 0;
        shown = out;
        shownFor = key;
        return out;
    }

    /** Suchwörter: Name/ID enthält; @mod; #tag; -wort schließt aus */
    private static boolean matches(Item it, String[] words) {
        if (words.length == 0) return true;
        String name = Names.item(it).toLowerCase(Locale.ROOT);
        Identifier id = BuiltInRegistries.ITEM.getKey(it);
        for (String w : words) {
            boolean neg = w.startsWith("-") && w.length() > 1;
            String t = neg ? w.substring(1) : w;
            boolean hit;
            if (t.startsWith("@")) hit = id.getNamespace().contains(t.substring(1)) || modName(id.getNamespace()).toLowerCase(Locale.ROOT).contains(t.substring(1));
            else if (t.startsWith("#")) hit = inTag(it, t.substring(1));
            else hit = name.contains(t) || id.getPath().contains(t);
            if (hit == neg) return false;
        }
        return true;
    }

    private static String tagsFor;
    private static List<Identifier> tagsHit = List.of();

    /**
     * Item-Tags aus den Spieldaten (inkl. Mods), die zu „#text“ passen: genau so heißende zuerst, sonst die mit diesem
     * Anfang, sonst die, in deren Namen der Text vorkommt. „#minecraft:logs“ geht auch.
     */
    static List<Identifier> tags(String q) {
        if (q.equals(tagsFor)) return tagsHit;
        MeepediaIndex idx = MeepediaIndex.current();
        List<Identifier> exact = new ArrayList<>(), prefix = new ArrayList<>(), contains = new ArrayList<>();
        if (idx != null && !q.isEmpty()) {
            for (Identifier id : idx.itemTags.keySet()) {
                String full = id.toString(), path = id.getPath();
                if (path.equals(q) || full.equals(q)) exact.add(id);
                else if (path.startsWith(q) || full.startsWith(q)) prefix.add(id);
                else if (path.contains(q)) contains.add(id);
            }
        }
        List<Identifier> out = !exact.isEmpty() ? exact : !prefix.isEmpty() ? prefix : contains;
        out.sort(java.util.Comparator.comparing(Identifier::getPath));
        tagsFor = q;
        tagsHit = out;
        return out;
    }

    private static boolean inTag(Item it, String tag) {
        MeepediaIndex idx = MeepediaIndex.current();
        if (idx == null || tag.isEmpty()) return false;
        for (Identifier t : tags(tag)) if (idx.itemTags.getOrDefault(t, Set.of()).contains(it)) return true;
        return false;
    }

    /** Welche Tags die Suche gerade meint (für den Hinweis über dem Suchfeld), sonst null */
    private static String tagHint() {
        for (String w : query.toString().trim().toLowerCase(Locale.ROOT).split("\\s+")) {
            String t = w.startsWith("-") ? w.substring(1) : w;
            if (!t.startsWith("#") || t.length() < 2) continue;
            List<Identifier> l = tags(t.substring(1));
            if (l.isEmpty()) return "No tag matches \u201c" + t + "\u201d";
            StringBuilder sb = new StringBuilder("Tag" + (l.size() > 1 ? "s: " : ": "));
            for (int i = 0; i < Math.min(3, l.size()); i++) sb.append(i > 0 ? ", " : "").append("#").append(l.get(i).getNamespace().equals("minecraft") ? l.get(i).getPath() : l.get(i).toString());
            if (l.size() > 3) sb.append(" +").append(l.size() - 3);
            return sb.toString();
        }
        return null;
    }

    public static String modName(String ns) {
        if (ns.equals("minecraft")) return "Minecraft";
        return FabricLoader.getInstance().getModContainer(ns).map(m -> m.getMetadata().getName()).orElse(ns);
    }

    // ---------- Layout

    private static void layout(AbstractContainerScreen<?> s) {
        int left = InventoryHooks.leftPos(s) + InventoryHooks.imageWidth(s) + 8, right = s.width - 6;
        int top = 6, bottom = s.height - 6;
        int w = right - left;
        tabVisible = w >= CELL * 3 + 14;
        tabX = s.width - tabW - 2;
        tabY = s.height / 2 - tabH / 2;
        if (!tabVisible) {
            box = geo = null;
            return;
        }
        int pad = 5, head = 18, chipRow = 14, search = 18;
        int cols = Math.max(1, (w - pad * 2) / CELL);
        int gridW = cols * CELL;
        int gridX = left + (w - gridW) / 2;
        int chipsY = top + head;
        int gridY = chipsY + chipRow + 4;
        int rows = Math.max(1, (bottom - search - pad - 4 - gridY) / CELL);
        geo = new Box(left, top, w, bottom - top, gridX, gridY, cols, rows, bottom - search - pad, chipsY);
        box = open ? geo : null;
    }

    private static boolean inBox(double mx, double my) {
        return box != null && mx >= box.x && mx < box.x + box.w && my >= box.y && my < box.y + box.h;
    }

    /** Item unter der Maus in der Liste (oder null). */
    public static Item hovered(double mx, double my) {
        if (box == null || Recipeviewers.present() || slide < 1f) return null;
        int c = (int) Math.floor((mx - box.gridX) / CELL), r = (int) Math.floor((my - box.gridY) / CELL);
        if (mx < box.gridX || my < box.gridY || c < 0 || c >= box.cols || r < 0 || r >= box.rows) return null;
        List<Item> l = items();
        int i = (scrollRow + r) * box.cols + c;
        return i >= 0 && i < l.size() ? l.get(i) : null;
    }

    // ---------- Zeichnen

    public static void render(AbstractContainerScreen<?> s, GuiGraphicsExtractor g, int mx, int my, float delta) {
        if (Recipeviewers.present()) return;
        layout(s);
        if (!tabVisible) return;
        Minecraft mc = Minecraft.getInstance();
        double k = 720.0 / s.height; // GUI → virtuell
        // Ein- und Ausfahren
        long now = System.currentTimeMillis();
        float goal = open ? 1f : 0f;
        if (slide < 0 || Theme.reducedMotion) slide = goal;
        else if (slide != goal) {
            float step = Math.min(50, now - slideAt) / SLIDE_MS;
            slide = goal > slide ? Math.min(goal, slide + step) : Math.max(goal, slide - step);
        }
        slideAt = now;
        boolean moving = slide > 0f && slide < 1f;
        Box keepBox = box;
        if (moving && geo != null) box = geo; // während der Fahrt die Liste zeichnen, auch beim Zuklappen
        float e = slide * slide * (3 - 2 * slide);
        int dx = box == null ? 0 : (int) Math.round((1 - e) * (box.w + 10));
        List<Item> l = box == null ? List.of() : items();
        int rowsTotal = box == null ? 0 : (int) Math.ceil(l.size() / (double) box.cols);
        if (box != null) scrollRow = Math.max(0, Math.min(scrollRow, Math.max(0, rowsTotal - box.rows)));
        Item hov = hovered(mx, my);
        if (hov != null && hov != lastHover) UiSounds.hover();
        lastHover = hov;
        boolean tabHover = box == null && slide <= 0f && mx >= tabX && mx < tabX + tabW && my >= tabY && my < tabY + tabH;
        boolean closeHover = box != null && !moving && mx >= box.x + box.w - 15 && my < box.y + 16 && my >= box.y;
        String chipHover = chipAt(mx, my);
        boolean blink = focused && (System.currentTimeMillis() / 500) % 2 == 0;
        String key = open + "|" + s.width + "x" + s.height + "|" + (box == null ? "" : box.x + "," + box.w) + "|" + query + "|" + focused + blink
                + "|" + scrollRow + "|" + (hov == null ? "" : Names.id(hov)) + "|" + tabHover + closeHover + chipHover + "|" + l.size() + "|" + filter
                + "|" + pins.size() + "|" + Theme.accent().c1() + "|" + dx + dragBar;
        final Item hovF = hov;
        final int rowsF = rowsTotal;
        lastRowsTotal = rowsTotal;
        final double dxv = dx * k;
        final boolean hideTab = box == null && slide > 0f;
        g.nextStratum(); // über allem, was der Screen schon gezeichnet hat
        CANVAS.render(mc, g, s.width, s.height, mx * k, my * k, u -> {
            if (hideTab) return;
            u.g.translate(dxv, 0);
            paint(u, k, hovF, tabHover, closeHover, chipHover, blink, rowsF);
        }, key, 0xffffffff);
        if (box != null) {
            int start = scrollRow * box.cols;
            for (int r = 0; r < box.rows; r++)
                for (int c = 0; c < box.cols; c++) {
                    int i = start + r * box.cols + c;
                    if (i >= l.size()) break;
                    try {
                        int ix = box.gridX + c * CELL + 1 + dx;
                        if (ix < s.width) g.item(new ItemStack(l.get(i)), ix, box.gridY + r * CELL + 1);
                    } catch (Throwable ignored) {
                    }
                }
        }
        box = keepBox;
        // Tooltips neu setzen und sofort zeichnen: der Screen hat seine schon gezeichnet, unsere Fläche läge sonst darüber
        g.nextStratum();
        boolean tip = false;
        if (hov != null) {
            g.setComponentTooltipForNextFrame(mc.font, tooltip(s, hov), mx, my);
            tip = true;
        } else if (box != null && !inBox(mx, my) && s.getMenu().getCarried().isEmpty()) {
            Slot slot = InventoryHooks.hoveredSlot(s);
            if (slot != null && slot.hasItem()) {
                g.setTooltipForNextFrame(mc.font, slot.getItem(), mx, my);
                tip = true;
            }
        }
        if (tip) g.extractDeferredElements(mx, my, delta);
    }

    /** Tooltip: wie im Spiel, plus Mod-Name und was ein Klick macht */
    private static List<Component> tooltip(Screen s, Item it) {
        Minecraft mc = Minecraft.getInstance();
        ItemStack st = new ItemStack(it);
        List<Component> lines = new ArrayList<>(Screen.getTooltipFromItem(mc, st));
        if (!mc.options.advancedItemTooltips) {
            String extra = it instanceof BlockItem ? "Block" : "Item";
            if (st.getMaxStackSize() > 1) extra += " · stacks to " + st.getMaxStackSize();
            else extra += " · doesn't stack";
            lines.add(Component.literal(extra).withStyle(ChatFormatting.GRAY));
        }
        lines.add(Component.literal(modName(BuiltInRegistries.ITEM.getKey(it).getNamespace())).withStyle(ChatFormatting.BLUE, ChatFormatting.ITALIC));
        lines.add(Component.literal("Click: recipe · Right-click: what it's used in").withStyle(ChatFormatting.DARK_GRAY));
        if (RecipeFill.target(s) != null) lines.add(Component.literal("Ctrl+click: fill the grid (Shift: max)").withStyle(ChatFormatting.DARK_GRAY));
        lines.add(Component.literal(pins.contains(Names.id(it)) ? "Middle-click: unpin" : "Middle-click: pin to the top").withStyle(ChatFormatting.DARK_GRAY));
        return lines;
    }

    private static String chipAt(double mx, double my) {
        if (box == null || my < box.chipsY || my >= box.chipsY + 13) return null;
        for (Object[] ch : chips) {
            int x = (int) ch[1], w = (int) ch[2];
            if (mx >= x && mx < x + w) return (String) ch[0];
        }
        return null;
    }

    private static void paint(Ui u, double k, Item hov, boolean tabHover, boolean closeHover, String chipHover, boolean blink, int rowsTotal) {
        Theme.Accent a = Theme.accent();
        if (box == null) {
            // eingeklappt: kleiner Griff mit Pfeil am rechten Rand
            double x = tabX * k, y = tabY * k, w = tabW * k + 6, h = tabH * k;
            u.rr(x, y, w, h, 10, c(0x0f141b, tabHover ? 0.92f : 0.72f));
            u.strokeRr(x, y, w, h, 10, c(tabHover ? lighten(a.c1()) : 0xffffff, tabHover ? 0.6f : 0.14f));
            chevron(u, x + tabW * k / 2, y + h / 2, 5, true, tabHover ? TEXT_BRIGHT : SOFT);
            return;
        }
        double x = box.x * k, y = box.y * k, w = box.w * k, h = box.h * k;
        for (int i = 0; i < 2; i++) u.rr(x, y, w, h, 14, c(0x0f141b, 0.9f));
        u.strokeRr(x, y, w, h, 14, c(0xffffff, 0.10f));
        // Kopf
        Font hf = Fonts.inter(Fonts.SEMIBOLD, 13f);
        u.text("Items", x + 14, y + 10, hf, c(TEXT_BRIGHT));
        double nw = u.width("Items", hf);
        u.text(String.format(Locale.ROOT, "%,d", shown == null ? 0 : shown.size()), x + 14 + nw + 8, y + 12, Fonts.inter(Fonts.MEDIUM, 11.5f), c(DIM));
        // Zuklappen
        double cd = 20, cx = x + w - 10 - cd, cy = y + 8;
        u.rr(cx, cy, cd, cd, cd / 2, c(0xffffff, closeHover ? 0.14f : 0.06f));
        chevron(u, cx + cd / 2, cy + cd / 2, 4.5, false, closeHover ? TEXT_BRIGHT : SOFT);
        // Filter-Chips
        chips.clear();
        Font cf = Fonts.inter(Fonts.SEMIBOLD, 11.5f);
        double chx = x + 12, chy = box.chipsY * k;
        for (String[] ch : new String[][]{{"all", "All"}, {"pinned", "Pinned"}, {"craftable", "Craftable"}}) {
            double cw = u.width(ch[1], cf) + 18;
            boolean on = filter.equals(ch[0]), hv = ch[0].equals(chipHover);
            u.rr(chx, chy, cw, 13 * k, 13 * k / 2, on ? c(a.c1(), 0.30f) : c(0xffffff, hv ? 0.10f : 0.05f));
            if (on) u.strokeRr(chx, chy, cw, 13 * k, 13 * k / 2, c(lighten(a.c1()), 0.6f));
            u.textMid(ch[1], chx + 9, chy + 13 * k / 2, cf, c(on || hv ? TEXT_BRIGHT : SOFT));
            chips.add(new Object[]{ch[0], (int) Math.floor(chx / k), (int) Math.ceil(cw / k)});
            chx += cw + 6;
        }
        // angeheftete markieren, Hover-Zelle
        List<Item> l = items();
        int start = scrollRow * box.cols;
        for (int i = start; i < Math.min(l.size(), start + box.rows * box.cols); i++) {
            if (!pins.contains(Names.id(l.get(i)))) continue;
            int j = i - start;
            double px = (box.gridX + (j % box.cols) * CELL) * k, py = (box.gridY + (j / box.cols) * CELL) * k;
            u.rr(px, py, CELL * k, CELL * k, 6, c(0xe3b341, 0.12f));
            u.rr(px + CELL * k - 7, py + 3, 4, 4, 2, c(0xe3b341, 0.9f));
        }
        if (hov != null) {
            int i = l.indexOf(hov) - start;
            if (i >= 0) {
                double hx = (box.gridX + (i % box.cols) * CELL) * k, hy = (box.gridY + (i / box.cols) * CELL) * k;
                u.rr(hx, hy, CELL * k, CELL * k, 6, c(a.c1(), 0.30f));
                u.strokeRr(hx, hy, CELL * k, CELL * k, 6, c(lighten(a.c1()), 0.7f));
            }
        }
        if (l.isEmpty()) {
            String msg = filter.equals("pinned") && query.length() == 0 ? "Middle-click items to pin them" : filter.equals("craftable") && query.length() == 0
                    ? "Nothing craftable right now" : "No items found";
            Font ef = Fonts.inter(Fonts.MEDIUM, 12.5f);
            u.textMid(msg, x + w / 2 - u.width(msg, ef) / 2, box.gridY * k + 30, ef, c(DIM));
        }
        // Scrollleiste
        if (rowsTotal > box.rows) {
            double th = box.rows * CELL * k, bar = Math.max(18, th * box.rows / rowsTotal);
            double by = box.gridY * k + (th - bar) * scrollRow / Math.max(1, rowsTotal - box.rows);
            u.rr(x + w - 6, box.gridY * k, 3, th, 1.5, c(0xffffff, 0.05f));
            u.rr(x + w - (dragBar ? 7 : 6), by, dragBar ? 5 : 3, bar, 2, c(0xffffff, dragBar ? 0.5f : 0.25f));
        }
        // Suchfeld unten (darüber, welche Tags „#…“ gerade meint)
        double sx = x + 8, sy = box.searchY * k, sw = w - 16, sh = 18 * k + 2;
        String th = tagHint();
        if (th != null) {
            Font tf = Fonts.inter(Fonts.MEDIUM, 11.5f);
            u.text(u.fit(th, tf, sw - 8), sx + 6, sy - 20, tf, c(MUTED));
        }
        u.rr(sx, sy, sw, sh, sh / 2, c(0xffffff, focused ? 0.09f : 0.05f));
        u.strokeRr(sx, sy, sw, sh, sh / 2, focused ? c(lighten(a.c1()), 0.7f) : c(0xffffff, 0.10f));
        Font sf = Fonts.inter(Fonts.MEDIUM, 12.5f);
        u.drawIcon("search", sx + 9, sy + sh / 2 - 7, 14, c(MUTED), 1.8f);
        String q = query.toString();
        double tx = sx + 30;
        if (q.isEmpty() && !focused) u.textMid("Search  ·  @mod  #tag  -not", tx, sy + sh / 2, sf, c(DIM));
        else {
            String shownQ = u.fit(q, sf, sw - 44);
            double tw = u.width(shownQ, sf);
            u.textMid(shownQ, tx, sy + sh / 2, sf, c(TEXT_BRIGHT));
            if (blink) u.rr(tx + tw + 1, sy + sh / 2 - 8, 1.5, 16, 0, c(TEXT_BRIGHT));
        }
    }

    /** Kleiner Pfeil, mittig um (cx, cy): left = „‹“ (aufklappen), sonst „›“ */
    private static void chevron(Ui u, double cx, double cy, double s, boolean left, int col) {
        java.awt.Graphics2D g = u.g;
        java.awt.Stroke old = g.getStroke();
        g.setStroke(new java.awt.BasicStroke(2f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
        g.setColor(c(col));
        java.awt.geom.Path2D p = new java.awt.geom.Path2D.Double();
        double d = left ? 1 : -1;
        p.moveTo(cx + s * 0.5 * d, cy - s);
        p.lineTo(cx - s * 0.5 * d, cy);
        p.lineTo(cx + s * 0.5 * d, cy + s);
        g.draw(p);
        g.setStroke(old);
    }

    // ---------- Eingaben (true = verbraucht)

    public static boolean click(AbstractContainerScreen<?> s, double mx, double my, int button) {
        if (Recipeviewers.present()) return false;
        layout(s);
        if (box == null) {
            if (tabVisible && mx >= tabX && mx < tabX + tabW && my >= tabY && my < tabY + tabH) {
                UiSounds.click();
                setOpen(true);
                return true;
            }
            return false;
        }
        if (!inBox(mx, my)) {
            setFocus(s, false);
            return false;
        }
        if (slide < 1f) return true;
        // Scrollleiste rechts: greifen und ziehen
        if (barAt(mx, my)) {
            dragBar = true;
            dragTo(my);
            return true;
        }
        if (mx >= box.x + box.w - 15 && my < box.y + 16) {
            UiSounds.click();
            setOpen(false);
            setFocus(s, false);
            return true;
        }
        String chip = chipAt(mx, my);
        if (chip != null) {
            UiSounds.click();
            filter = chip;
            scrollRow = 0;
            return true;
        }
        if (my >= box.searchY) {
            UiSounds.click();
            setFocus(s, true);
            if (button == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT) query.setLength(0); // Rechtsklick leert, wie bei JEI
            return true;
        }
        setFocus(s, false);
        Item it = hovered(mx, my);
        if (it == null) return true;
        Minecraft mc = Minecraft.getInstance();
        if (button == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_MIDDLE || (button == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT && mc.hasAltDown())) {
            UiSounds.click();
            togglePin(it);
            return true;
        }
        if (button == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT && mc.hasControlDown() && RecipeFill.target(s) != null) {
            UiSounds.click();
            fillFor(s, it, mc.hasShiftDown());
            return true;
        }
        UiSounds.click();
        InventoryHooks.openPage(s, it, button == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT ? "@uses" : "@recipe");
        return true;
    }

    /** Strg+Klick: das erste passende Rezept, für das alles da ist, in Werkbank/Ofen legen */
    private static void fillFor(Screen s, Item it, boolean max) {
        MeepediaIndex idx = MeepediaIndex.current();
        RecipeFill.Target t = RecipeFill.target(s);
        if (idx == null || t == null) return;
        MeepediaIndex.RecipeEntry fit = null;
        for (var r : idx.producedBy.getOrDefault(it, List.of())) {
            if (!RecipeFill.fits(r, t)) continue;
            if (fit == null) fit = r;
            if (RecipeFill.missing(idx, r, t).isEmpty()) {
                fit = r;
                break;
            }
        }
        if (fit == null) {
            MeepToast.show("alert", "No recipe for this here", Names.item(it));
            return;
        }
        if (!RecipeFill.missing(idx, fit, t).isEmpty()) {
            MeepToast.show("alert", "Missing ingredients", "Open the page with a click to see what's missing");
            return;
        }
        String err = RecipeFill.fill(idx, fit, s, max);
        if (err != null) MeepToast.show("alert", "Couldn't fill the grid", err);
    }

    /** über der Scrollleiste (etwas breiter als sie aussieht, damit man sie trifft)? */
    private static boolean barAt(double mx, double my) {
        if (box == null || lastRowsTotal <= box.rows) return false;
        return mx >= box.x + box.w - 7 && mx < box.x + box.w && my >= box.gridY && my < box.gridY + box.rows * CELL;
    }

    private static void dragTo(double my) {
        if (box == null) return;
        int max = Math.max(0, lastRowsTotal - box.rows);
        double th = box.rows * CELL, bar = Math.max(8, th * box.rows / Math.max(1, lastRowsTotal));
        double t = (my - box.gridY - bar / 2) / Math.max(1, th - bar);
        scrollRow = (int) Math.round(Math.max(0, Math.min(1, t)) * max);
    }

    public static boolean drag(AbstractContainerScreen<?> s, double mx, double my) {
        if (!dragBar) return false;
        dragTo(my);
        return true;
    }

    public static boolean release() {
        if (!dragBar) return false;
        dragBar = false;
        return true;
    }

    public static boolean scroll(AbstractContainerScreen<?> s, double mx, double my, double amount) {
        if (Recipeviewers.present() || !inBox(mx, my)) return false;
        scrollRow = Math.max(0, scrollRow - (int) Math.signum(amount) * Math.max(1, box.rows / 3));
        return true;
    }

    public static boolean focused() {
        return focused && open && !Recipeviewers.present();
    }

    /** Suchfeld an/aus – das Spiel muss Texteingabe ausdrücklich erlauben, sonst kommen keine Zeichen an */
    private static void setFocus(Screen s, boolean on) {
        if (focused == on) return;
        focused = on;
        Minecraft mc = Minecraft.getInstance();
        try {
            if (on) {
                focusScreen = s;
                mc.onTextInputFocusChange(s, true);
            } else if (focusScreen != null) {
                mc.onTextInputFocusChange(focusScreen, false);
                focusScreen = null;
            }
        } catch (Throwable ignored) {
        }
    }

    /** Tasten, während das Suchfeld aktiv ist: alles abfangen (sonst schließt z. B. „E“ das Inventar). */
    public static boolean key(Screen s, KeyEvent e) {
        int k = e.key();
        if (k == InputConstants.KEY_ESCAPE || k == InputConstants.KEY_RETURN || k == InputConstants.KEY_NUMPADENTER) setFocus(s, false);
        else if (k == InputConstants.KEY_BACKSPACE && query.length() > 0) {
            if (e.hasControlDown()) query.setLength(0);
            else query.setLength(query.length() - 1);
        } else if (e.isPaste()) {
            String clip = Minecraft.getInstance().keyboardHandler.getClipboard();
            for (int cp : clip.codePoints().toArray()) if (cp >= 32 && query.length() < 40) query.appendCodePoint(cp);
        } else if (e.isSelectAll()) query.setLength(0);
        return true;
    }

    public static boolean character(CharacterEvent e) {
        int cp = e.codepoint();
        if (cp >= 32 && query.length() < 40) query.appendCodePoint(cp);
        return true;
    }

    public static void lostScreen() {
        if (focusScreen != null) setFocus(focusScreen, false);
        focused = false;
        dragBar = false;
    }

    // ---------- gemerkte Sachen: offen/zu, angeheftete Items

    private static Path dir() {
        return FabricLoader.getInstance().getConfigDir().resolve("meepedia");
    }

    private static boolean loadOpen() {
        try {
            Path f = dir().resolve("item_panel.txt");
            return Files.exists(f) && Files.readString(f).trim().equals("open");
        } catch (Throwable t) {
            return false;
        }
    }

    private static void setOpen(boolean o) {
        open = o;
        try {
            Files.createDirectories(dir());
            Files.writeString(dir().resolve("item_panel.txt"), o ? "open" : "closed");
        } catch (Throwable ignored) {
        }
    }

    private static Set<String> loadPins() {
        Set<String> s = new LinkedHashSet<>();
        try {
            Path f = dir().resolve("pinned_items.txt");
            if (Files.exists(f)) for (String l : Files.readAllLines(f)) if (!l.isBlank()) s.add(l.trim());
        } catch (Throwable ignored) {
        }
        return s;
    }

    private static void togglePin(Item it) {
        String id = Names.id(it);
        if (!pins.remove(id)) pins.add(id);
        shownFor = null;
        try {
            Files.createDirectories(dir());
            Files.write(dir().resolve("pinned_items.txt"), pins);
        } catch (Throwable ignored) {
        }
    }
}
