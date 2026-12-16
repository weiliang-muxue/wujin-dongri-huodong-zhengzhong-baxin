package cn.local.winterbear;

/** The saved game formations, selected independently of the march limit. */
final class PresetOrder {
    static final int COUNT = 12;
    static final int ALL = (1 << COUNT) - 1;
    static final int FIRST_SIX = (1 << 6) - 1;
    static final int SEVENTH_SLOT = 6; // zero based

    static int firstSixFollowers(int leader) {
        int following = followers(FIRST_SIX, leader);
        return following == FIRST_SIX ? following : following | (1 << SEVENTH_SLOT);
    }

    static int changeLeader(int following, int previous, int leader) {
        if (following == firstSixFollowers(previous)) return firstSixFollowers(leader);
        if (leader == 0 && previous != 0) return following | (1 << (previous - 1));
        return followers(following, leader);
    }

    static boolean containsTeam(int mask, int team) {
        return team >= 1 && team <= COUNT && (mask & (1 << (team - 1))) != 0;
    }

    /** A leader uses one formation exclusively, even while it is waiting at home. */
    static int followers(int selection, int leader) {
        if (leader == 0) return selection;
        if (leader < 1 || leader > COUNT) throw new IllegalArgumentException("主动编队编号超出范围");
        return selection & ~(1 << (leader - 1));
    }

    static boolean valid(int selection) {
        return selection > 0 && (selection & ~ALL) == 0;
    }

    static int next(int selection, int start) {
        for (int offset = 0; offset < COUNT; offset++) {
            int preset = Math.floorMod(start + offset, COUNT);
            if ((selection & (1 << preset)) != 0) return preset;
        }
        return -1;
    }
}
