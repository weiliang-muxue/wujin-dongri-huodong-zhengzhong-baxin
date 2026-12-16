package cn.local.winterbear;

import org.junit.Test;
import static org.junit.Assert.*;

public class PresetOrderTest {
    @Test public void sixFollowersAlwaysSkipLeaderAndCustomChoicesArePreserved() {
        for (int old=0; old<=12; old++) for(int next=0; next<=12; next++) {
            int mask=PresetOrder.changeLeader(PresetOrder.firstSixFollowers(old), old, next);
            assertEquals(6,Integer.bitCount(mask));
            assertFalse(PresetOrder.containsTeam(mask,next));
            assertEquals(next>0&&next<=6 ? 127 ^ (1<<(next-1)) : 63, mask);
        }
        assertEquals(126,PresetOrder.changeLeader(63,0,1));
        assertEquals(0,PresetOrder.changeLeader(0,1,2));
        assertEquals(16,PresetOrder.changeLeader(18,0,2));
    }
    @Test public void everyLeaderIsExcludedFromEveryFollowCombination() {
        for (int chosen = 0; chosen <= PresetOrder.ALL; chosen++) {
            assertEquals(chosen, PresetOrder.followers(chosen, 0));
            for (int leader = 1; leader <= PresetOrder.COUNT; leader++) {
                int followers = PresetOrder.followers(chosen, leader);
                assertFalse(PresetOrder.containsTeam(followers, leader));
                assertEquals(chosen, followers | (chosen & (1 << (leader - 1))));
            }
        }
    }

    @Test public void firstSixAreDefaultAndAllTwelveRemainSelectable() {
        for (int team = 1; team <= 12; team++) {
            assertEquals(team <= 6, PresetOrder.containsTeam(PresetOrder.FIRST_SIX, team));
            assertTrue(PresetOrder.containsTeam(PresetOrder.ALL, team));
        }
        assertFalse(PresetOrder.containsTeam(PresetOrder.ALL, 0));
        assertFalse(PresetOrder.containsTeam(PresetOrder.ALL, 13));
        for (HuntFlow.Mode mode : HuntFlow.Mode.values()) {
            assertEquals(63, new HuntFlow.Options(mode,8,1,0).presetSelection);
        }
    }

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
