package filtercore.api;

import filtercore.gui.ParticleFilterScreen;
import filtercore.gui.page.Page;

import java.util.function.Function;

/**
 * A page of the menu, listed in the sidebar in the order of {@link ModuleRegistries#PAGES}: [id] names it (in {@code /filter} and
 * when opening the menu on it), [titleKey] is the language key of its sidebar label, and [factory] makes the page for
 * one menu window.
 *
 * Only the core adds pages so far: a page is drawn with the core's own screen classes, which aren't part of the API. A
 * module's own page needs those made into API first.
 */
public record MenuPage(String id, String titleKey, Function<ParticleFilterScreen, Page> factory) {}
