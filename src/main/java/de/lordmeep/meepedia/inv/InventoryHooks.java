package de.lordmeep.meepedia.inv;

import java.lang.reflect.Field;

import com.mojang.blaze3d.platform.InputConstants;

import de.lordmeep.meep.MeepOS;
import de.lordmeep.meepedia.MeepediaScreen;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Meepedia in Inventaren: M (Seite), R (wie bekommt man es), U (wofür benutzt man es) über einem Item – in Slots,
 * in der Meepedia-Itemliste und in den Listen von JEI/REI. Mit JEI/REI gilt nur M; R und U gehören dort ihnen.
 */
public final class InventoryHooks {
    private InventoryHooks() {}

    private static KeyMapping RECIPES, USES;

    public static void register() {
        RECIPES = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.meepedia.recipes", InputConstants.Type.KEYBOARD,
                InputConstants.KEY_R, MeepOS.MEEP_CATEGORY));
        USES = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.meepedia.uses", InputConstants.Type.KEYBOARD,
                InputConstants.KEY_U, MeepOS.MEEP_CATEGORY));

        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
            boolean container = screen instanceof AbstractContainerScreen<?>;
            // Rezeptbildschirme von JEI/REI sind keine Inventare – dort soll M auf deren Items trotzdem gehen
            if (!container && !Recipeviewers.present()) return;
            ScreenKeyboardEvents.allowKeyPress(screen).register((s, e) -> !key(s, e));
            if (!container) return;
            AbstractContainerScreen<?> cs = (AbstractContainerScreen<?>) screen;
            ScreenKeyboardEvents.allowCharType(screen).register((s, e) -> !(ItemPanel.focused() && ItemPanel.character(e)));
            ScreenMouseEvents.allowMouseClick(screen).register((s, e) -> !ItemPanel.click(cs, e.x(), e.y(), e.button()));
            ScreenMouseEvents.allowMouseScroll(screen).register((s, mx, my, hx, vy) -> !ItemPanel.scroll(cs, mx, my, vy));
            ScreenMouseEvents.allowMouseDrag(screen).register((s, e, dx, dy) -> !ItemPanel.drag(cs, e.x(), e.y()));
            ScreenMouseEvents.allowMouseRelease(screen).register((s, e) -> !ItemPanel.release());
            ScreenEvents.afterExtract(screen).register((s, g, mx, my, d) -> {
                try {
                    ItemPanel.render(cs, g, mx, my, d);
                } catch (Throwable t) {
                    System.err.println("[Meepedia] Itemliste: " + t);
                }
            });
            ScreenEvents.remove(screen).register(s -> ItemPanel.lostScreen());
        });
    }

    /** @return true = Taste verbraucht */
    private static boolean key(Screen s, KeyEvent e) {
        if (s instanceof AbstractContainerScreen<?> && ItemPanel.focused()) return ItemPanel.key(s, e);
        // jemand tippt gerade in ein Textfeld des Spiels (Kreativ-Suche, Amboss): Finger weg
        if (s.getFocused() instanceof net.minecraft.client.gui.components.EditBox eb && eb.isFocused()) return false;
        boolean page = matches(de.lordmeep.meepedia.Meepedia.openKey(), e);
        boolean rec = !Recipeviewers.present() && matches(RECIPES, e);
        boolean use = !Recipeviewers.present() && matches(USES, e);
        if (!page && !rec && !use) return false;
        Minecraft mc = Minecraft.getInstance();
        double mx = mc.mouseHandler.getScaledXPos(mc.getWindow()), my = mc.mouseHandler.getScaledYPos(mc.getWindow());
        Item it = null;
        if (s instanceof AbstractContainerScreen<?> cs) {
            it = ItemPanel.hovered(mx, my);
            if (it == null) {
                Slot slot = hoveredSlot(cs);
                if (slot != null && slot.hasItem()) it = slot.getItem().getItem();
            }
        }
        if (it == null && Recipeviewers.present()) {
            ItemStack st = Recipeviewers.hovered(s, mx, my);
            if (!st.isEmpty()) it = st.getItem();
        }
        if (it == null || it == Items.AIR) return false; // nichts unter der Maus: Taste normal weitergeben
        openPage(s, it, rec ? "@recipe" : use ? "@uses" : null);
        return true;
    }

    private static boolean matches(KeyMapping k, KeyEvent e) {
        try {
            return k != null && k.matches(e);
        } catch (Throwable t) {
            return false;
        }
    }

    public static void openPage(Screen parent, Item item, String section) {
        ItemPanel.lostScreen();
        Minecraft.getInstance().gui.setScreen(MeepediaScreen.forItem(parent, item, section));
    }

    // ---------- geschützte Felder von AbstractContainerScreen (offizielle Namen, das Spiel ist nicht verschleiert)

    private static Field fLeft, fWidth, fHovered;

    private static Field field(String name) throws NoSuchFieldException {
        Field f = AbstractContainerScreen.class.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    public static int leftPos(AbstractContainerScreen<?> s) {
        try {
            if (fLeft == null) fLeft = field("leftPos");
            return fLeft.getInt(s);
        } catch (Throwable t) {
            return (s.width + 176) / 2 - 176;
        }
    }

    public static int imageWidth(AbstractContainerScreen<?> s) {
        try {
            if (fWidth == null) fWidth = field("imageWidth");
            return fWidth.getInt(s);
        } catch (Throwable t) {
            return 176;
        }
    }

    public static Slot hoveredSlot(AbstractContainerScreen<?> s) {
        try {
            if (fHovered == null) fHovered = field("hoveredSlot");
            return (Slot) fHovered.get(s);
        } catch (Throwable t) {
            return null;
        }
    }
}
