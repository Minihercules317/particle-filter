package particlefilter.api;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * An on/off setting on the settings screen opened with Config in the mod list. [key] is the language key of its name;
 * [key].description explains it.
 */
public record SettingSwitch(String key, BooleanSupplier value, Consumer<Boolean> set) {}
