package particlefilter.config;

/** A whole-number setting's range and default; values read from the file are put back in range. */
public record IntSetting(int min, int max, int defaultValue) {

    public IntSetting {
        if (min > max || defaultValue < min || defaultValue > max) {
            throw new IllegalArgumentException("Default " + defaultValue + " outside " + min + ".." + max);
        }
    }

    public int clamp(int value) {
        return Math.max(min, Math.min(max, value));
    }

    /** [value] put in range, or the default when it is missing. */
    public int read(Integer value) {
        return value == null ? defaultValue : clamp(value);
    }
}
