package dev.jdtech.jellyfin.domain.catalog.model

/**
 * CE (#1240): how large the posters on Home and in the library grids are. [SMALL] fits more titles
 * on the screen; [MEDIUM] is the size the app always had.
 *
 * [storedValue] is what the setting keeps.
 */
enum class PosterSize(val storedValue: String) {
    SMALL("small"),
    MEDIUM("medium");

    companion object {
        /** The size [value] stands for, or [MEDIUM] when nothing or something unknown is stored. */
        fun fromStored(value: String?): PosterSize =
            entries.firstOrNull { it.storedValue == value } ?: MEDIUM
    }
}
