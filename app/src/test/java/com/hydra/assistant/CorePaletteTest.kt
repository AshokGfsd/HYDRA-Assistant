package com.hydra.assistant
import org.junit.Assert.*
import org.junit.Test
class CorePaletteTest{
    @Test fun cyclesEveryColor(){var c=CorePalette.TEAL;val seen=mutableSetOf<CorePalette>();repeat(CorePalette.entries.size){seen.add(c);c=c.next()};assertEquals(CorePalette.entries.size,seen.size);assertEquals(CorePalette.TEAL,c)}
    @Test fun savedValue(){assertEquals(CorePalette.GOLD,CorePalette.fromSaved("GOLD"));assertEquals(CorePalette.BLUE,CorePalette.fromSaved("unknown",CorePalette.BLUE))}
    @Test fun opaqueColor(){assertEquals(0xFF55F5DC.toInt(),CorePalette.TEAL.argb)}
    @Test fun tapDoesNotReplaceDefault(){val original=StudioPreferences(initialColor=CorePalette.VIOLET);val tapped=original.copy(coreColor=original.coreColor.next());assertEquals(CorePalette.VIOLET,tapped.initialColor);assertEquals(CorePalette.ROSE,tapped.coreColor)}
}
