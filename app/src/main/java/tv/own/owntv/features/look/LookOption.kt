package tv.own.owntv.features.look

import tv.own.owntv.ui.look.LookChoice
import tv.own.owntv.ui.look.LookHue
import tv.own.owntv.ui.look.LookMovement
import tv.own.owntv.ui.look.LookPattern
import tv.own.owntv.ui.look.LookStrength

/** One thing to choose about a look. Its values stand in a row, so each has a place, from 0. */
enum class LookOption(val size: Int) {
    PATTERN(LookPattern.entries.size),

    /** The first value is the accent of the app. */
    HUE(LookHue.entries.size + 1),

    /** The first value leaves it to the pattern. */
    SECOND(LookHue.entries.size + 1),
    STRENGTH(LookStrength.entries.size),
    MOVEMENT(LookMovement.entries.size);

    /** The place of the value [look] has. */
    fun placeIn(look: LookChoice): Int = when (this) {
        PATTERN -> look.pattern.ordinal
        HUE -> look.hue?.let { it.ordinal + 1 } ?: 0
        SECOND -> look.second?.let { it.ordinal + 1 } ?: 0
        STRENGTH -> look.strength.ordinal
        MOVEMENT -> look.movement.ordinal
    }

    /** [look] with the value at [place]. */
    fun at(place: Int, look: LookChoice): LookChoice = when (this) {
        PATTERN -> look.copy(pattern = LookPattern.entries[place])
        HUE -> look.copy(hue = LookHue.entries.getOrNull(place - 1))
        SECOND -> look.copy(second = LookHue.entries.getOrNull(place - 1))
        STRENGTH -> look.copy(strength = LookStrength.entries[place])
        MOVEMENT -> look.copy(movement = LookMovement.entries[place])
    }

    /** Without a pattern there is nothing to give a color. */
    fun isOpen(look: LookChoice): Boolean = this == PATTERN || look.pattern != LookPattern.NONE
}
