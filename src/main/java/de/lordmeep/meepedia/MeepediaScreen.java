package de.lordmeep.meepedia;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.mojang.blaze3d.platform.InputConstants;

import de.lordmeep.meep.screen.MeepScreen;
import de.lordmeep.meep.screen.MeepToast;
import de.lordmeep.meep.ui.TextField;
import de.lordmeep.meep.ui.Ui;
import de.lordmeep.meepedia.data.MeepediaIndex;
import de.lordmeep.meepedia.data.Names;
import de.lordmeep.meepedia.page.ArticleView;
import de.lordmeep.meepedia.page.Page;
import de.lordmeep.meepedia.page.PageBuilder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.client.gui.screens.Screen;

/** Meepedia-Fenster. Läuft auf der Oberfläche von MeepOS. */
public class MeepediaScreen extends MeepScreen {

    private final Screen parent;
    private final MeepediaView.Model model = new MeepediaView.Model();
    private final TextField search = new TextField();
    private final TextField filter = new TextField();
    private final TextField bookFilter = new TextField();
    private final ArticleView.State article = new ArticleView.State();
    /** besuchte Seiten als Themen („item:…“, „structure:…“, „feature:…“; null = Startseite) für Zurück */
    private final List<String> history = new ArrayList<>();
    private String current;
    private String pending; // Seite, die geöffnet wird, sobald die Daten bereit sind
    private double scrollTarget;

    public MeepediaScreen(Screen parent) {
        super("Meepedia");
        this.parent = parent;
        search.placeholder = "Search blocks, items, structures…";
        search.maxLength = 64;
        fields.put("f:search", search);
        filter.placeholder = "Filter";
        filter.maxLength = 40;
        fields.put("f:filter", filter);
        model.filter = filter;
        bookFilter.placeholder = "Search books";
        bookFilter.maxLength = 40;
        fields.put("f:books", bookFilter);
        model.trades.bookFilter = bookFilter;
        model.search = search;
        model.article = article;
        MeepediaIndex.load(); // falls es noch nicht läuft
    }

    /** Direkt eine Seite öffnen (z. B. mit M auf einem Block). */
    public static MeepediaScreen forItem(Screen parent, Item item) {
        return forItem(parent, item, null);
    }

    /** section: Kapitel, zu dem gesprungen wird („Obtaining“ für Rezepte, „Usage“ für Verwendungen) */
    public static MeepediaScreen forItem(Screen parent, Item item, String section) {
        MeepediaScreen s = new MeepediaScreen(parent);
        s.pending = "item:" + Names.id(item);
        s.pendingSection = section;
        return s;
    }

    private String pendingSection;

    /**
     * Ziel-Kapitel: „@recipe“ = das erste Rezept-Kapitel unter „Obtaining“ (z. B. Crafting), „@uses“ = „Usage“ mit allen
     * Rezepten, in denen das Item steckt; sonst ein Kapitel mit genau diesem Namen. -1 = nicht vorhanden.
     */
    private static int sectionFor(Page p, String want) {
        String top = null;
        int topIdx = -1, fallback = -1;
        for (int i = 0; i < p.sections.size(); i++) {
            Page.Section s = p.sections.get(i);
            if (s.level == 0) {
                top = s.title;
                topIdx = i;
            }
            boolean hasRecipes = s.blocks.stream().anyMatch(b -> b instanceof Page.Recipes);
            switch (want) {
                case "@recipe" -> {
                    if ("Obtaining".equals(top) && s.level == 0) fallback = i;
                    if ("Obtaining".equals(top) && hasRecipes) return i;
                }
                case "@uses" -> {
                    if ("Usage".equals(s.title) && s.level == 0) return i;
                }
                default -> {
                    if (s.title.equalsIgnoreCase(want)) return i;
                }
            }
        }
        return fallback;
    }
    private boolean directOpen;

    @Override
    protected void init() {
        super.init();
        model.crumb = parent == null ? "Back to game" : parent instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> ? "Back to inventory"
                : minecraft.level == null ? "Main menu" : "Game paused";
        if (minecraft.level != null) de.lordmeep.meepedia.data.ItemCatalog.refreshIfPartial(); // in einer Welt vollständig lesbar
    }

    // ---------- Seiten

    private void open(Item item, boolean remember) {
        if (item != null && item != Items.AIR) open("item:" + Names.id(item), remember);
    }

    /** Öffnet ein Thema: „item:minecraft:coal“, „structure:villages“, „feature:minecraft:amethyst_geode“. */
    private void open(String topic, boolean remember) {
        MeepediaIndex idx = MeepediaIndex.current();
        if (topic.startsWith("cmd:")) {
            // Befehlsseite: keine Wiki-Seite, sondern die Befehlsansicht mit Baukasten
            if (remember && !topic.equals(current)) history.add(current);
            current = topic;
            model.page = null;
            model.section = "commands";
            if (idx != null) model.index = idx;
            model.cmds.open(topic.substring(4));
            if (focusedField != null) focus(null);
            markDirty();
            return;
        }
        if (topic.startsWith("trades:")) {
            // „Librarian“ auf einer Verzauberungsseite: zur Handelsliste dieses Berufs
            if (remember && current != null) history.add(current);
            current = null;
            model.page = null;
            model.section = "trades";
            model.trades.sel = topic.substring(7);
            model.trades.pageScroll = 0;
            if (idx != null) model.index = idx;
            markDirty();
            return;
        }
        if (topic.startsWith("brewing:")) {
            // „Open in Brewing“ auf einer Trank-Seite
            if (remember && current != null) history.add(current);
            current = null;
            model.page = null;
            model.section = "brewing";
            model.brew.sel = topic.substring(8);
            model.brew.pageScroll = 0;
            if (idx != null) model.index = idx;
            markDirty();
            return;
        }
        if (idx == null) {
            pending = topic;
            return;
        }
        Page page;
        try {
            page = build(idx, topic);
        } catch (Throwable t) {
            System.err.println("[Meepedia] Seite " + topic + " konnte nicht gebaut werden: " + t);
            t.printStackTrace();
            page = null;
        }
        if (page == null) {
            MeepToast.show("alert", "Couldn't open that page", topic);
            return;
        }
        if (remember && !topic.equals(current)) history.add(current);
        current = topic;
        model.page = page;
        model.index = idx;
        article.scroll = scrollTarget = 0;
        article.flash = -1;
        article.recipePage.clear();
        if (focusedField == search) focus(null);
        markDirty();
    }

    private static Page build(MeepediaIndex idx, String topic) {
        if (topic.startsWith("item:") && topic.indexOf('#') > 0) {
            // ein bestimmter Trank: „item:minecraft:potion#minecraft:strength“
            String rest = topic.substring(5);
            Identifier i = Identifier.tryParse(rest.substring(0, rest.indexOf('#'))), pid = Identifier.tryParse(rest.substring(rest.indexOf('#') + 1));
            if (i == null || pid == null || !BuiltInRegistries.ITEM.containsKey(i)) return null;
            return de.lordmeep.meepedia.page.PotionPages.build(idx, BuiltInRegistries.ITEM.getValue(i), pid);
        }
        if (topic.startsWith("item:")) {
            Identifier i = Identifier.tryParse(topic.substring(5));
            if (i == null || !BuiltInRegistries.ITEM.containsKey(i)) return null;
            Item it = BuiltInRegistries.ITEM.getValue(i);
            return it == Items.AIR ? null : PageBuilder.build(idx, it);
        }
        if (topic.startsWith("structure:")) return de.lordmeep.meepedia.page.WorldPages.structure(idx, topic.substring(10));
        if (topic.startsWith("enchant:")) {
            Identifier e = Identifier.tryParse(topic.substring(8));
            return e == null ? null : de.lordmeep.meepedia.page.EnchantPages.build(idx, e);
        }
        if (topic.startsWith("biome:")) {
            Identifier b = Identifier.tryParse(topic.substring(6));
            return b == null ? null : de.lordmeep.meepedia.page.BiomePages.build(idx, b);
        }
        if (topic.startsWith("mob:")) return de.lordmeep.meepedia.page.MobPages.build(idx, topic.substring(4));
        if (topic.startsWith("feature:")) {
            Identifier i = Identifier.tryParse(topic.substring(8));
            return i == null ? null : de.lordmeep.meepedia.page.WorldPages.feature(idx, i);
        }
        return null;
    }

    private void goHome() {
        if (current != null) history.add(current);
        current = null;
        model.page = null;
        model.cmds.cmd = null;
        model.section = "home";
        markDirty();
    }

    private void back() {
        if (model.cmds.popup >= 0) {
            model.cmds.popup = -1;
            markDirty();
            return;
        }
        if (history.isEmpty() && directOpen) {
            onClose();
            return;
        }
        if (history.isEmpty()) {
            if (current != null) {
                current = null;
                model.page = null;
                model.cmds.cmd = null;
                markDirty();
            } else onClose();
            return;
        }
        String prev = history.remove(history.size() - 1);
        if (prev == null) {
            current = null;
            model.page = null;
            model.cmds.cmd = null;
            markDirty();
        } else open(prev, false);
    }

    // ---------- Suche: Ergebnisliste beim Tippen

    private void refreshHits() {
        MeepediaIndex idx = MeepediaIndex.current();
        model.hits = search.text.isBlank() ? List.of() : de.lordmeep.meepedia.data.MeepediaSearch.find(idx, search.text, 60);
        model.hitsFor = idx;
        model.sel = 0;
        model.hitScroll = 0;
    }

    private void openHit(int i) {
        if (i < 0 || i >= model.hits.size()) return;
        String topic = model.hits.get(i).topic();
        search.setText("");
        model.hits = List.of();
        if (topic.equals("ores:")) {
            if (focusedField == search) focus(null);
            if (model.page != null) {
                history.add(current);
                current = null;
                model.page = null;
            }
            model.section = "ores";
            markDirty();
            return;
        }
        // in der Items-Liste: nicht öffnen, sondern hinspringen und aufleuchten lassen
        boolean inItems = model.section.equals("items") && topic.startsWith("item:"), inMobs = model.section.equals("mobs") && topic.startsWith("mob:");
        if (model.page == null && (inItems || inMobs)) {
            model.jumpKey = topic.substring(topic.indexOf(':') + 1);
            if (focusedField == search) focus(null);
            markDirty();
            return;
        }
        open(topic, true);
    }

    @Override
    protected void onFieldChanged(TextField tf) {
        if (tf == search) refreshHits();
        model.cmds.resetSuggestion();
        super.onFieldChanged(tf);
    }

    @Override
    protected boolean onFieldEscape(TextField tf) {
        if (tf == model.cmds.popSearch && model.cmds.popup >= 0) {
            model.cmds.popup = -1;
            focus(null);
            markDirty();
            return true;
        }
        // erst die Eingabe leeren, beim zweiten Esc das Feld verlassen
        if (tf == search && !search.text.isEmpty()) {
            search.setText("");
            refreshHits();
            return true;
        }
        return super.onFieldEscape(tf);
    }

    @Override
    protected void onSubmit(TextField tf) {
        if (model.section.equals("commands") && model.index != null) {
            String r = CommandsView.submit(model, tf);
            if (r != null) {
                if (!r.isEmpty()) cmdResult(r);
                return;
            }
        }
        if (tf != search || search.text.isBlank()) return;
        if (MeepediaIndex.current() == null) {
            MeepToast.show("book", "One moment", "Meepedia is still reading your game");
            return;
        }
        if (model.hits.isEmpty()) refreshHits();
        if (model.hits.isEmpty()) MeepToast.show("search", "Nothing found", "No page called \u201c" + search.text.trim() + "\u201d");
        else openHit(Math.min(model.sel, model.hits.size() - 1));
    }

    /** Ergebnis einer Aktion der Befehlsansicht ausführen */
    private void cmdResult(String r) {
        if (r.startsWith("open:")) {
            open("cmd:" + r.substring(5), true);
            return;
        }
        if (r.startsWith("copy:")) {
            minecraft.keyboardHandler.setClipboard(r.substring(5));
            MeepToast.show("copy", "Copied", r.substring(5));
        } else if (r.startsWith("chat:")) {
            String line = r.substring(5);
            if (minecraft.level != null) minecraft.gui.setScreen(new net.minecraft.client.gui.screens.ChatScreen(line, false));
            return;
        } else if (r.equals("focus:pop")) {
            syncCmdFields();
            focus(model.cmds.popSearch);
        } else if (r.startsWith("focus:step:") || r.startsWith("focus:name:")) {
            syncCmdFields();
            String id = (r.startsWith("focus:step:") ? "f:cb:" : "f:cbn:") + r.substring(11);
            if (!fields.containsKey(id) && r.startsWith("focus:step:")) id = "f:cbl:" + r.substring(11);
            if (fields.containsKey(id)) focus(fields.get(id));
        } else if (r.startsWith("focus:ench:")) {
            syncCmdFields();
            TextField t = fields.get("f:cbe:" + r.substring(11));
            if (t != null) focus(t);
        } else if (r.equals("unfocus")) {
            if (focusedField != null) focus(null);
        }
        markDirty();
    }

    /** Eingabefelder der Befehlsansicht beim Screen anmelden (sie entstehen und verschwinden mit dem Baukasten) */
    private void syncCmdFields() {
        var want = CommandsView.fields(model.cmds);
        fields.entrySet().removeIf(e -> (e.getKey().startsWith("f:cb") || e.getKey().equals("f:cmdsearch")) && !want.containsKey(e.getKey()));
        fields.putAll(want);
        if (focusedField != null && !fields.containsValue(focusedField)) focus(null);
    }

    // ---------- Zeichnen

    /**
     * Wechselt die Seite (Bereich, Artikel, Befehl), blendet Meepedia weich vom alten zum neuen Bild über – wie die
     * Tabs in den MeepOS-Einstellungen. Tippen, Scrollen und Aufklappen innerhalb einer Seite blenden nicht.
     */
    @Override
    protected String transitionKey() {
        return model.section + "|" + current + "|" + model.cmds.cmd + "|" + model.cmds.topic;
    }

    @Override
    protected String redrawKey() {
        long cyc = article.hasCycling ? System.currentTimeMillis() / 1200 : 0;
        return model.section + "|" + search.text + "|" + (MeepediaIndex.current() != null) + "|" + current + "|" + Math.round(article.scroll * 2)
                + "|" + article.efficiency + "|" + cyc + "|" + filter.text + "|" + Math.round(model.listScroll) + "|"
                + (article.flashing(System.currentTimeMillis()) ? (System.currentTimeMillis() - article.flashAt) / 16 : -1)
                + "|" + (focusedField == search) + "|" + model.sel + "|" + model.hits.size() + "|" + Math.round(model.hitScroll * 4) + "|" + System.identityHashCode(model.altPopup)
                + "|" + (SoundPlayer.song() == null ? "-" : SoundPlayer.song().event() + SoundPlayer.isPaused() + Math.round(SoundPlayer.elapsed() * 20))
                + "|" + (SoundPlayer.glowing() ? System.currentTimeMillis() / 30 : 0)
                + "|" + (MeepediaView.itemFlashing(model) ? System.currentTimeMillis() / 16 : 0) + "|" + bookFilter.text + "|" + model.listGoal + "|" + model.jumpKey + model.jumpGroup + oresKey() + cmdsKey() + brewKey() + tradesKey() + biomesKey() + "|" + model.enchants.key() + (model.page == null && model.section.equals("enchantments") ? String.valueOf(frame.hover) : "") + "|" + Math.round(model.railP * 400);
    }

    /** Erz-Seite: alles, was das Bild ändert – auch das Fahren über das Diagramm und die eigene Höhe */
    private String oresKey() {
        if (model.page != null || !model.section.equals("ores")) return "";
        String h = frame.hover;
        String hk = h != null && (h.startsWith("orey:") || h.startsWith("ore:sel:") || h.startsWith("ore:vis:")) ? h : "";
        int py = minecraft.player == null ? Integer.MIN_VALUE : minecraft.player.getBlockY();
        return "|ores|" + model.ores.key() + "|" + hk + "|" + py + "|" + Math.round(model.railP * 400);
    }

    /** Biome: Dimension, Auswahl, Scrollen, Fahren über Zeilen und Chips */
    private String biomesKey() {
        if (model.page != null || !model.section.equals("biomes")) return "";
        String h = frame.hover;
        return "|bio|" + model.biomes.key() + "|" + (h != null && (h.startsWith("bio:") || h.startsWith("go:")) ? h : "");
    }

    /** Handel: gewählter Beruf, Scrollen, Fahren über Zeilen und Items */
    private String tradesKey() {
        if (model.page != null || !model.section.equals("trades")) return "";
        String h = frame.hover;
        return "|trades|" + model.trades.key() + "|" + (h != null && (h.startsWith("trade:") || h.startsWith("go:") || h.equals("ore:railclose")) ? h : "");
    }

    /** Brauen: gewählter Trank, Seite gescrollt, Fahren über Karten und Zeilen */
    private String brewKey() {
        if (model.page != null || !model.section.equals("brewing")) return "";
        String h = frame.hover;
        return "|brew|" + model.brew.key() + "|" + (h != null && (h.startsWith("brew:") || h.startsWith("go:item:")) ? h : "");
    }

    /** Befehle: Zustand der Ansicht, Fahren über Knöpfe, Welt (wer was darf) */
    private String cmdsKey() {
        if (model.page != null || !model.section.equals("commands")) return "";
        String h = frame.hover;
        String hk = h != null && (h.startsWith("cmd:") || h.startsWith("cb:")) ? h : "";
        return "|cmds|" + model.cmds.key() + "|" + hk + "|" + (minecraft.getConnection() == null ? 0 : System.identityHashCode(minecraft.getConnection().getCommands()));
    }

    // ---------- Leiste auf der Erz-Seite: beim Darüberfahren auf, sonst zu (rechts klappt das Gegenteil)

    private double mouseVX = -1, mouseVY = -1;
    private boolean railOpen, railWasOres;
    private long railHoverStart = -1, railLeaveStart = -1, railAnimAt;

    private boolean railMoving;

    /** Jedes Bild: Maus merken und die Leiste weiterbewegen (wie MeepOS selbst den Hover bestimmt) */
    @Override
    public void extractRenderState(net.minecraft.client.gui.GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        mouseVX = mouseX * (frame.vw / Math.max(1, width));
        mouseVY = mouseY * (frame.vh / Math.max(1, height));
        float before = model.railP;
        railMoving = stepRail(System.currentTimeMillis());
        if (model.railP != before) markDirty();
        super.extractRenderState(g, mouseX, mouseY, delta);
        itemTooltip(g, mouseX, mouseY);
    }

    /**
     * Über einem Item: kleiner Tooltip mit Namen, Mod und was ein Klick macht – wie in der Item-Liste neben dem Inventar.
     * Nur auf Items ohne eigenen Knopf (oder mit Link zur Item-Seite / wechselnder Zutat).
     */
    private void itemTooltip(net.minecraft.client.gui.GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (mouseVX < 0) return;
        de.lordmeep.meep.ui.Frame.Hit hit = frame.hitAt(mouseVX, mouseVY);
        String hid = hit == null ? null : hit.id();
        boolean link = hid != null && hid.startsWith("go:item:"), alt = hid != null && hid.startsWith("alt:");
        if (hid != null && !link && !alt && !hid.startsWith("passive:")) return;
        de.lordmeep.meep.ui.Frame.ItemIcon over = null;
        for (de.lordmeep.meep.ui.Frame.ItemIcon it : frame.items) {
            if (!frame.itemVisible(it)) continue;
            if (it.clip() != null && !it.clip().contains(mouseVX, mouseVY)) continue;
            // auf Feldern mit Link: das ganze Feld zählt, sonst nur das Icon selbst
            java.awt.geom.Rectangle2D r = new java.awt.geom.Rectangle2D.Double(it.x(), it.y(), it.size(), it.size());
            if ((link || alt) && hit.rect().intersects(r) || r.contains(mouseVX, mouseVY)) over = it;
        }
        if (over == null) return;
        net.minecraft.world.item.ItemStack st = de.lordmeep.meep.screen.MeepScreen.stackFor(over.id());
        if (st.isEmpty()) return;
        java.util.List<net.minecraft.network.chat.Component> lines = new java.util.ArrayList<>();
        try {
            lines.add(net.minecraft.client.gui.screens.Screen.getTooltipFromItem(minecraft, st).get(0));
        } catch (Throwable t) {
            lines.add(st.getHoverName());
        }
        String ns = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(st.getItem()).getNamespace();
        lines.add(net.minecraft.network.chat.Component.literal(de.lordmeep.meepedia.inv.ItemPanel.modName(ns))
                .withStyle(net.minecraft.ChatFormatting.BLUE, net.minecraft.ChatFormatting.ITALIC));
        boolean here = model.page != null && (model.page.key.equals("item:" + over.id()) || link && model.page.key.equals(hid.substring(3)));
        if (alt) lines.add(net.minecraft.network.chat.Component.literal("Click: open its page · Right-click: other items that fit").withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
        else if (link && !here) lines.add(net.minecraft.network.chat.Component.literal("Click: open its page").withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
        g.setComponentTooltipForNextFrame(font, lines, mouseX, mouseY);
    }

    /** true = die Leiste bewegt sich gerade */
    private boolean stepRail(long now) {
        // Erz-Seite und Artikelseiten (Items, Mobs, Strukturen …): Leiste klappt beim Darüberfahren auf
        boolean ores = model.index != null && (model.page != null || model.section.equals("ores") || model.section.equals("trades") || model.section.equals("brewing") || model.section.equals("commands") && model.cmds.cmd != null);
        long dt = railAnimAt == 0 ? 16 : Math.min(50, now - railAnimAt);
        railAnimAt = now;
        if (!ores) {
            // normale Seite: die Leiste ist offen – kommt man von einer Seite mit zugeklappter Leiste, gleitet sie auf
            railWasOres = false;
            if (model.railP >= 1f) return false;
            if (de.lordmeep.meep.ui.Theme.reducedMotion) model.railP = 1f;
            else model.railP = Math.min(1f, model.railP + dt / 260f);
            return model.railP < 1f;
        }
        if (!railWasOres) {
            // gerade den Tab gewählt: die volle Leiste steht noch da und klappt erst zu, wenn die Maus sie verlässt
            railWasOres = true;
            railOpen = true;
            model.railP = 1f;
            railHoverStart = railLeaveStart = -1;
        }
        boolean inside = model.railRight > 0 && mouseVX >= 0 && mouseVX <= model.railRight + 10 && mouseVY >= model.railTop - 10;
        if (inside) {
            railLeaveStart = -1;
            if (railHoverStart < 0) railHoverStart = now;
            if (!railOpen && now - railHoverStart >= 150) railOpen = true;
        } else {
            railHoverStart = -1;
            if (railLeaveStart < 0) railLeaveStart = now;
            if (railOpen && now - railLeaveStart >= 400) railOpen = false;
        }
        float target = railOpen ? 1f : 0f;
        if (de.lordmeep.meep.ui.Theme.reducedMotion) model.railP = target;
        else if (model.railP != target) {
            float step = dt / 260f;
            model.railP = target > model.railP ? Math.min(target, model.railP + step) : Math.max(target, model.railP - step);
        }
        return model.railP != target || railOpen && !inside || !railOpen && inside;
    }

    @Override
    protected boolean extraAnimating(long now) {
        return railMoving || MeepediaIndex.current() == null || Math.abs(scrollTarget - article.scroll) > 0.3 || article.flashing(now) || SoundPlayer.playing() || SoundPlayer.glowing() || !Double.isNaN(model.listGoal) || model.jumpKey != null
                || model.jumpGroup != null || MeepediaView.itemFlashing(model) || now - model.cmds.copiedAt < 1600 || CommandsView.animating(model.cmds) || TradesView.animating(model.trades) || super.extraAnimating(now);
    }

    @Override
    protected void draw(Ui u) {
        MeepediaIndex idx = MeepediaIndex.current();
        if (model.index == null) model.index = idx;
        if (idx != null && pending != null) {
            String p = pending;
            pending = null;
            directOpen = true; // direkt auf einer Seite gestartet (Inventar, M auf Block): „Zurück“ führt wieder hinaus
            open(p, false);
        }
        model.ready = idx != null;
        // Hauptmenü: Item-Daten binden, damit echte Item-Icons gerendert werden können
        if (idx != null && minecraft.level == null && !de.lordmeep.meep.screen.MeepScreen.menuItemsReady()) {
            idx.bindForMenu();
            de.lordmeep.meep.screen.MeepScreen.markMenuItemsBound();
            de.lordmeep.meepedia.data.ItemCatalog.refreshIfPartial();
        }
        SoundPlayer.tick();
        if (!search.text.isBlank() && model.hitsFor != idx) refreshHits(); // Daten erst jetzt fertig
        model.searchOpen = focusedField == search && !search.text.isBlank();
        model.status = idx == null ? "Reading your game's data…"
                : String.format(Locale.ROOT, "Read from your game: %,d recipes · %,d loot tables · %,d structures · %,d world features%s · ready",
                idx.recipeCount, idx.lootTableCount, idx.structureCount, idx.featureCount,
                idx.modPacks > 0 ? " · incl. mod data" : "");
        // weiches Scrollen, und die Leiste darf ziehen
        double max = Math.max(0, article.contentH - article.viewH);
        double ld = u.scrollFor("list", Double.NaN);
        if (!Double.isNaN(ld)) model.listScroll = ld;
        double dragged = u.scrollFor("article", Double.NaN);
        if (!Double.isNaN(dragged)) article.scroll = scrollTarget = dragged;
        scrollTarget = Math.max(0, Math.min(max, scrollTarget));
        article.scroll += (scrollTarget - article.scroll) * 0.35;
        if (Math.abs(scrollTarget - article.scroll) < 0.3) article.scroll = scrollTarget;
        article.cycle = System.currentTimeMillis() / 1200;
        // aus Werkbank/Inventar/Ofen geöffnet: Rezepte bekommen „Fill“
        var tgt = de.lordmeep.meepedia.inv.RecipeFill.target(parent);
        de.lordmeep.meepedia.page.ArticleView.fill = tgt == null || idx == null ? null : new de.lordmeep.meepedia.page.ArticleView.FillContext() {
            public boolean fits(MeepediaIndex.RecipeEntry e) {
                return de.lordmeep.meepedia.inv.RecipeFill.fits(e, tgt);
            }

            public java.util.Set<Integer> missing(MeepediaIndex.RecipeEntry e) {
                return de.lordmeep.meepedia.inv.RecipeFill.missing(idx, e, tgt);
            }

            public String where() {
                return tgt.kind().equals("crafting") ? (tgt.size() == 2 ? "inventory grid" : "crafting table") : "furnace";
            }
        };
        syncCmdFields();
        filter.placeholder = model.section.equals("trades") ? "Who sells \u2026? e.g. glass" : model.section.equals("brewing") ? "Filter potions" : model.section.equals("biomes") ? "Filter biomes" : model.section.equals("structures") ? "Filter structures" : model.section.equals("features") ? "Filter world features" : model.section.equals("enchantments") ? "Filter enchantments" : "Filter";
        MeepediaView.draw(u, model);
        de.lordmeep.meepedia.page.ArticleView.fill = null;
        // aus dem Inventar mit R/U: zum Kapitel springen, sobald die Seite einmal gelayoutet ist
        if (pendingSection != null && model.page != null && article.contentH > 0) {
            int target = sectionFor(model.page, pendingSection);
            for (int i = 0; i < model.page.sections.size(); i++) {
                if (i != target) continue;
                scrollTarget = Math.max(0, model.page.sections.get(i).y - 14);
                article.flash = i;
                article.flashAt = System.currentTimeMillis();
                markDirty();
                break;
            }
            pendingSection = null;
        }
    }

    @Override
    protected boolean onScroll(double vx, double vy, double amount) {
        // Mausrad über der Trefferliste der Suche: nur die Liste scrollen
        double[] hb = model.hitsBox;
        if (hb != null && vx >= hb[0] && vx <= hb[0] + hb[2] && vy >= hb[1] && vy <= hb[1] + hb[3]) {
            // weich, Pixel für Pixel (MeepOS verteilt einen Rad-Schritt auf mehrere Bilder): ein Schritt = eine Zeile
            double max = Math.max(0, model.hits.size() - MeepediaView.RESULT_ROWS) * MeepediaView.RESULT_ROW_H;
            model.hitScroll = Math.max(0, Math.min(max, model.hitScroll - amount * MeepediaView.RESULT_ROW_H));
            markDirty();
            return true;
        }
        if (model.page == null && model.section.equals("commands") && model.index != null && CommandsView.scroll(model, vx, vy, amount)) {
            markDirty();
            return true;
        }
        model.altPopup = null; // die Auswahl hängt an einer Stelle der Seite
        if (model.page == null && model.section.equals("ores") && model.index != null) {
            model.ores.biomeOpen = false;
            if (OresView.scroll(model, vx, vy, amount)) {
                markDirty();
                return true;
            }
        }
        if (model.page == null && model.section.equals("trades") && model.index != null && TradesView.scroll(model, vx, vy, amount)) {
            markDirty();
            return true;
        }
        if (model.page == null && model.section.equals("brewing") && model.index != null && BrewView.scroll(model, vx, vy, amount)) {
            markDirty();
            return true;
        }
        if (model.page == null) {
            model.listGoal = Double.NaN;
            model.listScroll = Math.max(0, Math.min(model.listMax, model.listScroll - amount * 60));
            markDirty();
            return true;
        }
        // nicht über das Ende hinaus zielen: sonst rutscht die Seite kurz zu weit und federt zurück
        double max = Math.max(0, article.contentH - article.viewH);
        scrollTarget = Math.max(0, Math.min(max, scrollTarget - amount * 70));
        markDirty();
        return true;
    }

    // ---------- Eingaben

    @Override
    protected void onAction(String id) {
        if (id.equals("ore:railclose")) {
            // Klick auf die schmale rechte Spalte: Leiste gleich zuklappen, rechts geht wieder auf
            railOpen = false;
            railHoverStart = -1;
            markDirty();
            return;
        }
        if (model.page == null && model.section.equals("ores") && model.index != null && OresView.action(model, id)) {
            markDirty();
            return;
        }
        if (model.page == null && model.section.equals("enchantments") && model.index != null && EnchantsView.action(model, id)) {
            markDirty();
            return;
        }
        if (model.page == null && model.section.equals("biomes") && model.index != null && BiomesView.action(model, id)) {
            markDirty();
            return;
        }
        if (model.page == null && model.section.equals("trades") && model.index != null && TradesView.action(model, id)) {
            // Bücherliste geöffnet: gleich in ihre Suche, geschlossen: Suche leeren
            if (model.trades.books != null && focusedField != bookFilter && id.startsWith("trade:books:") && !id.startsWith("trade:books:close")) {
                bookFilter.setText("");
                focus(bookFilter);
            } else if (model.trades.books == null && focusedField == bookFilter) focus(null);
            markDirty();
            return;
        }
        if (model.page == null && model.section.equals("brewing") && model.index != null && BrewView.action(model, id)) {
            markDirty();
            return;
        }
        if (model.page == null && model.section.equals("commands") && model.index != null) {
            String r = CommandsView.action(model, id);
            if (r != null) {
                cmdResult(r);
                return;
            }
        }
        if (id.startsWith("more:") && de.lordmeep.meepedia.page.ArticleView.toggleMore(id)) {
            markDirty();
            return;
        }
        if (id.startsWith("snd:")) {
            String rest = id.substring(4);
            int at = rest.indexOf('@');
            SoundPlayer.playOnce(rest.substring(at + 1), Float.parseFloat(rest.substring(0, at)), 1f);
            markDirty();
            return;
        }
        if (id.startsWith("song:")) {
            Page.Song sg = pageSong();
            if (sg == null || id.startsWith("song:mini")) sg = SoundPlayer.song();
            switch (id) {
                case "song:toggle", "song:mini:toggle" -> SoundPlayer.toggle(sg);
                case "song:restart" -> SoundPlayer.restart();
                case "song:stop", "song:mini:stop" -> SoundPlayer.stop();
                default -> {
                }
            }
            markDirty();
            return;
        }
        if (model.altPopup != null) {
            model.altPopup = null; // jede Aktion schließt die Auswahl
            markDirty();
        }
        if (id.startsWith("alt:")) {
            int n = Integer.parseInt(id.substring(4));
            if (n >= 0 && n < article.alts.size()) open("item:" + article.alts.get(n).shown(), true);
            return;
        }
        if (id.startsWith("rpage:")) {
            String[] parts = id.split(":");
            article.turn(Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
            markDirty();
            return;
        }
        if (id.startsWith("fill:")) {
            MeepediaIndex idx = MeepediaIndex.current();
            Identifier rid = Identifier.tryParse(id.substring(5));
            MeepediaIndex.RecipeEntry entry = idx == null || rid == null ? null : idx.recipe(rid);
            if (entry == null) return;
            boolean max = minecraft.hasShiftDown();
            Screen back = parent;
            onClose(); // zurück in die Werkbank, dann legen
            String err = de.lordmeep.meepedia.inv.RecipeFill.fill(idx, entry, back, max);
            if (err != null) MeepToast.show("alert", "Couldn't fill the grid", err);
            return;
        }
        if (id.startsWith("grp:")) {
            model.jumpGroup = id.substring(4);
            markDirty();
            return;
        }
        if (id.startsWith("sr:")) {
            openHit(Integer.parseInt(id.substring(3)));
            return;
        }
        if (id.startsWith("go:ores:")) {
            // von einer Item-Seite in die Erz-Höhen, mit diesem Erz ausgewählt
            String key = id.substring(8);
            var od = de.lordmeep.meepedia.data.OreData.of(model.index);
            var d = od.dimOf(key);
            if (model.page != null) {
                history.add(current);
                current = null;
                model.page = null;
            }
            model.section = "ores";
            if (d != null && !d.id.toString().equals(model.ores.dim)) {
                model.ores.dim = d.id.toString();
                model.ores.fresh = true;
                model.ores.biome = null;
            }
            model.ores.sel = key;
            model.ores.hidden.remove(key);
            markDirty();
            return;
        }
        if (id.startsWith("go:")) {
            model.trades.books = null; // aus der Bücherliste heraus: die Liste schließen
            open(id.substring(3), true);
            return;
        }
        if (id.startsWith("toc:") && model.page != null) {
            int i = Integer.parseInt(id.substring(4));
            if (i >= 0 && i < model.page.sections.size()) {
                scrollTarget = Math.max(0, model.page.sections.get(i).y - 14);
                article.flash = i;
                article.flashAt = System.currentTimeMillis();
            }
            markDirty();
            return;
        }
        if (id.startsWith("eff:")) {
            article.efficiency = Integer.parseInt(id.substring(4));
            markDirty();
            return;
        }
        if (id.startsWith("sec:")) {
            if (model.page != null || current != null) {
                history.add(current);
                current = null;
                model.page = null;
            }
            model.cmds.cmd = null;
            model.section = id.substring(4);
            model.listScroll = 0;
            model.listGoal = Double.NaN;
            model.flashKey = null;
            filter.setText("");
            markDirty();
            return;
        }
        if (id.startsWith("tile:")) {
            model.section = id.substring(5);
            model.listScroll = 0;
            model.listGoal = Double.NaN;
            model.flashKey = null;
            filter.setText("");
            markDirty();
            return;
        }
        switch (id) {
            case "back" -> back();
            case "back:crumb" -> {
                if (directOpen && parent instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) onClose();
                else if (model.page != null || model.section.equals("commands") && model.cmds.cmd != null) goHome(); // „Meepedia“ in „Meepedia / …“
                else onClose();
            }
            default -> {
            }
        }
    }

    @Override
    public boolean keyPressed(net.minecraft.client.input.KeyEvent event) {
        // Baukasten: Vorschläge beim Tippen mit ↑ ↓, Tab oder Enter übernehmen
        if (focusedField != null && model.section.equals("commands") && CommandsView.key(model, focusedField, event.key())) {
            markDirty();
            return true;
        }
        if (event.key() == InputConstants.KEY_ESCAPE && model.trades.books != null) {
            model.trades.books = null;
            if (focusedField == bookFilter) focus(null);
            markDirty();
            return true;
        }
        if (event.key() == InputConstants.KEY_ESCAPE && model.altPopup != null) {
            model.altPopup = null;
            markDirty();
            return true;
        }
        // Strg+F in der Strukturliste: in den Filter
        if (event.hasControlDown() && event.key() == InputConstants.KEY_F && model.page == null && (model.section.equals("structures") || model.section.equals("features") || model.section.equals("brewing") || model.section.equals("trades") || model.section.equals("biomes") || model.section.equals("enchantments"))) {
            focus(filter);
            filter.selectAll();
            markDirty();
            return true;
        }
        // Ergebnisliste der Suche mit den Pfeiltasten durchgehen
        if (focusedField == search && !model.hits.isEmpty() && (event.key() == InputConstants.KEY_DOWN || event.key() == InputConstants.KEY_UP)) {
            int n = model.hits.size();
            model.sel = (model.sel + (event.key() == InputConstants.KEY_DOWN ? 1 : n - 1)) % n;
            // Auswahl sichtbar halten
            int vis = MeepediaView.RESULT_ROWS;
            double rh = MeepediaView.RESULT_ROW_H;
            if (model.sel * rh < model.hitScroll) model.hitScroll = model.sel * rh;
            else if ((model.sel + 1) * rh > model.hitScroll + vis * rh) model.hitScroll = (model.sel + 1 - vis) * rh;
            markDirty();
            return true;
        }
        // Alt + ← : vorige Seite
        if (event.key() == InputConstants.KEY_LEFT && event.hasAltDown()) {
            back();
            return true;
        }
        // Esc auf einer Seite: erst zurück zur Startseite? Nein – Esc schließt wie überall in MeepOS.
        return super.keyPressed(event);
    }

    @Override
    protected java.util.Collection<TextField> visibleFields() {
        if (model.page == null && model.section.equals("trades") && model.trades.books != null) return List.of(bookFilter);
        if (model.page == null && (model.section.equals("structures") || model.section.equals("features") || model.section.equals("brewing") || model.section.equals("trades") || model.section.equals("biomes") || model.section.equals("enchantments"))) return List.of(filter);
        if (model.page == null && !model.section.equals("home") && !model.section.equals("items") && !model.section.equals("mobs")) return List.of();
        return List.of(search);
    }

    /** Rechtsklick auf eine wechselnde Zutat: Auswahl aller passenden Items. Klick daneben schließt sie. */
    @Override
    public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        double vx = event.x() * (frame.vw / width), vy = event.y() * (frame.vh / height);
        de.lordmeep.meep.ui.Frame.Hit hit = frame.hitAt(vx, vy);
        if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
            if (hit != null && hit.id().startsWith("alt:")) {
                int n = Integer.parseInt(hit.id().substring(4));
                if (n >= 0 && n < article.alts.size()) {
                    model.altPopup = article.alts.get(n);
                    de.lordmeep.meep.screen.UiSounds.click();
                    markDirty();
                    return true;
                }
            }
            if (model.altPopup != null) {
                model.altPopup = null;
                markDirty();
                return true;
            }
        }
        if (model.ores.biomeOpen && (hit == null || !(hit.id().startsWith("ore:bio") || hit.id().equals("passive:orebio")))) {
            model.ores.biomeOpen = false;
            markDirty();
            if (hit == null || hit.id().startsWith("passive:")) return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && model.altPopup != null && (hit == null || !(hit.id().startsWith("go:item:") || hit.id().equals("passive:altpop")))) {
            model.altPopup = null;
            markDirty();
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    /** Knöpfe, die selbst einen Sound abspielen, ohne Klick-Tropfen davor */
    @Override
    protected boolean clickSound(de.lordmeep.meep.ui.Frame.Hit hit) {
        return !hit.id().startsWith("snd:");
    }

    /** Song-Block der offenen Seite (Musikplatte) oder null */
    private Page.Song pageSong() {
        if (model.page == null) return null;
        for (Page.Section sec : model.page.sections)
            for (Page.Block b : sec.blocks)
                if (b instanceof Page.Song sg) return sg;
        return null;
    }

    @Override
    public void removed() {
        SoundPlayer.stop(); // Meepedia zu: Musik aus
        super.removed();
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return parent != null && parent.isPauseScreen();
    }
}
