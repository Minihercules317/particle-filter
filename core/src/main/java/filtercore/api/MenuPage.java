package filtercore.api;

import filtercore.gui.ParticleFilterScreen;
import filtercore.gui.page.Page;

import java.util.function.Function;

/**
 * A page of the menu, listed in the sidebar in the order of {@link ModuleRegistries#PAGES}: [id] names it (in {@code /particles} and
 * when opening the menu on it), [titleKey] is the language key of its sidebar label, and [factory] makes the page for
 * one menu window.
 */
public record MenuPage(String id, String titleKey, Function<ParticleFilterScreen, Page> factory) {}
