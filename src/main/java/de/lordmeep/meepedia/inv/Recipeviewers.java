package de.lordmeep.meepedia.inv;

import java.lang.reflect.Method;
import java.util.Optional;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;

/**
 * JEI / REI erkennen und das Item unter der Maus aus ihren Listen holen – nur über Reflexion, ohne harte Abhängigkeit.
 * Ihre eigenen Klicks und Tasten bleiben unangetastet; Meepedia hängt sich nur an die Taste M.
 */
public final class Recipeviewers {
    private Recipeviewers() {}

    public static final boolean JEI = FabricLoader.getInstance().isModLoaded("jei");
    public static final boolean REI = FabricLoader.getInstance().isModLoaded("roughlyenoughitems");

    /** Ist ein Rezept-Viewer da? Dann zeigt Meepedia keine eigene Itemliste und lässt R/U in Ruhe. */
    public static boolean present() {
        return JEI || REI;
    }

    private static boolean jeiBroken, reiBroken;

    /** Item unter der Maus in der JEI- oder REI-Liste, sonst EMPTY. */
    public static ItemStack hovered(Screen screen, double mouseX, double mouseY) {
        ItemStack s = ItemStack.EMPTY;
        if (JEI && !jeiBroken) {
            try {
                s = jei();
            } catch (Throwable t) {
                jeiBroken = true;
                System.err.println("[Meepedia] JEI-Anbindung geht nicht: " + t);
            }
        }
        if (s.isEmpty() && REI && !reiBroken) {
            try {
                s = rei(screen, mouseX, mouseY);
            } catch (Throwable t) {
                reiBroken = true;
                System.err.println("[Meepedia] REI-Anbindung geht nicht: " + t);
            }
        }
        return s;
    }

    // ---------- JEI: Laufzeit über mezz.jei.common.Internal, dann Itemliste und Lesezeichen

    private static ItemStack jei() throws Exception {
        Class<?> internal = Class.forName("mezz.jei.common.Internal");
        Object rt = null;
        for (String n : new String[]{"getJeiRuntime", "getRuntime"}) {
            try {
                rt = unwrap(internal.getMethod(n).invoke(null));
                if (rt != null) break;
            } catch (NoSuchMethodException ignored) {
            }
        }
        if (rt == null) return ItemStack.EMPTY;
        for (String overlay : new String[]{"getIngredientListOverlay", "getBookmarkOverlay"}) {
            Object ov = call(rt, overlay);
            if (ov == null) continue;
            ItemStack st = toStack(call(ov, "getIngredientUnderMouse"));
            if (!st.isEmpty()) return st;
        }
        return ItemStack.EMPTY;
    }

    // ---------- REI: ScreenRegistry.getFocusedStack(screen, point)

    private static ItemStack rei(Screen screen, double mx, double my) throws Exception {
        Class<?> reg = Class.forName("me.shedaniel.rei.api.client.registry.screen.ScreenRegistry");
        Object inst = reg.getMethod("getInstance").invoke(null);
        Class<?> pointC = Class.forName("me.shedaniel.math.Point");
        Object point;
        try {
            point = pointC.getConstructor(int.class, int.class).newInstance((int) mx, (int) my);
        } catch (NoSuchMethodException e) {
            point = pointC.getConstructor(double.class, double.class).newInstance(mx, my);
        }
        Method m = reg.getMethod("getFocusedStack", Screen.class, pointC);
        Object entry = m.invoke(inst, screen, point);
        if (entry == null) return ItemStack.EMPTY;
        return toStack(call(entry, "getValue"));
    }

    // ---------- Hilfen

    private static Object unwrap(Object o) {
        return o instanceof Optional<?> op ? op.orElse(null) : o;
    }

    /** Öffentliche Methode ohne Parameter aufrufen (auch über Interfaces), sonst null. */
    private static Object call(Object o, String name) {
        if (o == null) return null;
        try {
            Method m = o.getClass().getMethod(name);
            m.setAccessible(true);
            return unwrap(m.invoke(o));
        } catch (Throwable t) {
            return null;
        }
    }

    /** ItemStack aus ITypedIngredient, EntryStack, Optional … */
    private static ItemStack toStack(Object o) {
        o = unwrap(o);
        if (o == null) return ItemStack.EMPTY;
        if (o instanceof ItemStack st) return st;
        for (String n : new String[]{"getItemStack", "getIngredient", "getValue"}) {
            Object v = call(o, n);
            if (v instanceof ItemStack st) return st;
        }
        return ItemStack.EMPTY;
    }
}
