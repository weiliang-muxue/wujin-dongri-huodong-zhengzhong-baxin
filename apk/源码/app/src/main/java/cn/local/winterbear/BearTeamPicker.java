package cn.local.winterbear;

import android.content.Context;
import android.content.res.ColorStateList;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Formation roles shared by the settings page and the task chooser. */
final class BearTeamPicker extends LinearLayout {
    private final Config config;
    private final boolean saveImmediately;
    private final PresetPicker presets;
    private final Button leaderButton;
    private final TextView tip;
    private int leader, preferredLeader;
    private boolean picking;
    private final Runnable onLeaderChanged;

    BearTeamPicker(Context context, Config config, boolean saveImmediately, Runnable onLeaderChanged) {
        super(context);
        this.config = config;
        this.saveImmediately = saveImmediately;
        this.onLeaderChanged = onLeaderChanged;
        setOrientation(VERTICAL);
        int mask = config.presetSelection();
        preferredLeader = config.rallyTeam();
        if (preferredLeader < 1 || preferredLeader > PresetOrder.COUNT) preferredLeader = 1;
        if (config.activeRally() && PresetOrder.containsTeam(mask, config.rallyTeam())) {
            leader = config.rallyTeam();
        }
        CheckBox active = new CheckBox(context);
        active.setText("主动出征");
        active.setTextSize(18);
        active.setTextColor(Ui.TEXT);
        active.setButtonTintList(ColorStateList.valueOf(Ui.ACCENT));
        active.setMinHeight(Ui.dp(context, 48));
        active.setChecked(leader != 0);
        addView(active, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        tip = Ui.text(context, "", 14, Ui.MUTED);
        addView(tip);
        leaderButton = Ui.button(context, this, "", false, () -> setPicking(!picking));
        presets = new PresetPicker(context, mask, selected -> saveRole());
        presets.setPadding(0,Ui.dp(context,10),0,0);
        // Older active-only configurations may still have unused follow boxes checked.
        presets.showFollowers(leader != 0 && !config.rallyParallel() ? 0 : mask, leader);
        addView(presets);
        active.setOnCheckedChangeListener((button, checked) -> choose(checked ? preferredLeader : 0));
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
        if (team != 0) preferredLeader = team;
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
        tip.setText(leader == 0 ? "只跟车。勾选后会自动寻找变异巨熊并发起集结。"
                : "让白熊和脚下围栏出现在野外地图上，停稳后自动识别。点「清空」可只发起集结。");
        leaderButton.setVisibility(leader == 0 ? GONE : VISIBLE);
        if (leader != 0) leaderButton.setText(picking ? "点下方编队指定主动队（点此取消）"
                : "第 " + leader + " 队发起集结 · 更换");
    }

    private void saveRole() {
        if (!saveImmediately) return;
        config.saveTeams(allTeams(), leader, parallel());
    }

    boolean validateForStart() {
        if (picking) {
            leaderButton.setError("请点一个编队，或取消选队");
            return false;
        }
        return presets.validateSelection();
    }
}
