package cn.local.winterbear;

import android.content.Context;
import android.widget.Button;
import android.widget.LinearLayout;

/** Formation roles shared by the settings page and the task chooser. */
final class BearTeamPicker extends LinearLayout {
    private final Config config;
    private final boolean saveImmediately;
    private final PresetPicker presets;
    private final Button leaderButton, followOnly;
    private int leader;
    private boolean picking;
    private final Runnable onLeaderChanged;

    BearTeamPicker(Context context, Config config, boolean saveImmediately, Runnable onLeaderChanged) {
        super(context);
        this.config = config;
        this.saveImmediately = saveImmediately;
        this.onLeaderChanged = onLeaderChanged;
        setOrientation(VERTICAL);
        int mask = config.presetSelection();
        if (config.activeRally() && PresetOrder.containsTeam(mask, config.rallyTeam())) {
            leader = config.rallyTeam();
        }
        leaderButton = Ui.button(context, this, "", false, () -> setPicking(!picking));
        presets = new PresetPicker(context, mask, selected -> saveRole());
        // Older active-only configurations may still have unused follow boxes checked.
        presets.showFollowers(leader != 0 && !config.rallyParallel() ? 0 : mask, leader);
        addView(presets);
        followOnly = Ui.button(context, this, "取消主动发起，只跟车", false, () -> choose(0));
        update();
    }

    private void setPicking(boolean on) {
        picking = on;
        if (leaderButton.getError() != null) leaderButton.setError(null);
        presets.chooseLeader(on ? this::choose : null);
        update();
    }

    private void choose(int team) {
        int selected = PresetOrder.changeLeader(presets.selection(), leader, team);
        leader = team;
        presets.showFollowers(selected, leader);
        setPicking(false);
        saveRole();
        if (onLeaderChanged != null) onLeaderChanged.run();
    }

    int leader() { return leader; }

    int allTeams() {
        return presets.selection() | (leader == 0 ? 0 : 1 << (leader - 1));
    }

    boolean parallel() {
        return leader != 0 && presets.selection() != 0;
    }

    private void update() {
        leaderButton.setText(picking ? "点下方编队指定主动队（点此取消）"
                : leader == 0 ? "主动发起：选编队（当前只跟车）" : "主动发起：第 " + leader + " 队（点此更换）");
        followOnly.setVisibility(leader == 0 ? GONE : VISIBLE);
    }

    private void saveRole() {
        if (!saveImmediately) return;
        config.saveTeams(allTeams(), leader, parallel(), config.rallyTargetX(), config.rallyTargetY());
    }

    boolean validateForStart() {
        if (picking) {
            leaderButton.setError("请点一个编队，或取消选队");
            return false;
        }
        return presets.validateSelection();
    }
}
