/**
 * Filter Core's API: everything a filter mod (Particle Filter, Render Filter) uses of the core. A filter mod's own code
 * imports only this package, which the build checks ({@code gradle/core-api-check.gradle.kts}); the rest of the core
 * may change between versions, this package only with care.
 *
 * <ul>
 * <li>A mod describes what it filters: {@link filtercore.api.FilterKind} (a kind of entries, in the shared
 * {@link filtercore.api.EntryPattern} grammar), how its entries show in the menu ({@link filtercore.api.KindMenu}), and
 * its part of the Scan page ({@link filtercore.api.Scanner}, with {@link filtercore.api.RuleMode}s if its rows may
 * apply rules in more than one way, each its own kind).</li>
 * <li>It adds those, and its keys, tick work, commands, settings switches and guide sections, to
 * {@link filtercore.api.ModuleRegistries}.</li>
 * <li>On its hot path it reads its kind's {@link filtercore.api.Rules} (compiled by the core whenever the saved rules,
 * the world or Active rules change), or {@link filtercore.api.ResolvedRules} looked up ahead from them.</li>
 * <li>{@link filtercore.api.Core} gives the rest: shared names, opening the menu, Everywhere entries, Active rules.</li>
 * </ul>
 */
package filtercore.api;
