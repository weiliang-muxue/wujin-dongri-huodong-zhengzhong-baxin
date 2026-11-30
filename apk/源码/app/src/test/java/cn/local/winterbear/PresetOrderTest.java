package cn.local.winterbear;

import org.junit.Test;
import static org.junit.Assert.*;

public class PresetOrderTest {
    @Test public void acceptsExactlyTheNonemptyPresetSelections() {
        for (int selection = 1; selection <= PresetOrder.ALL; selection++) assertTrue(PresetOrder.valid(selection));
        int outside = 1 << PresetOrder.COUNT;
        for (int selection : new int[]{0, -1, outside, outside + 1, outside * 2 - 1}) assertFalse(PresetOrder.valid(selection));
    }

    @Test public void everySelectionCyclesInAscendingOrderFromEveryStart() {
        for (int selection = 1; selection <= PresetOrder.ALL; selection++) {
            for (int start = -PresetOrder.COUNT; start <= PresetOrder.COUNT * 2; start++) {
                int expected = Math.floorMod(start, PresetOrder.COUNT);
                while ((selection & (1 << expected)) == 0) expected = (expected + 1) % PresetOrder.COUNT;
                assertEquals(expected, PresetOrder.next(selection, start));
            }
        }
    }

    @Test public void singleSelectionAlwaysUsesThatPreset() {
        for (int preset = 0; preset < PresetOrder.COUNT; preset++) {
            for (int start = 0; start <= PresetOrder.COUNT; start++) assertEquals(preset, PresetOrder.next(1 << preset, start));
        }
    }

    @Test public void emptySelectionHasNoFallback() {
        assertEquals(-1, PresetOrder.next(0, 0));
    }
}
