package cn.local.winterbear;

import android.content.Context;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shared by the settings page and the in-game task chooser. */
final class BearPresetPicker extends LinearLayout {
    private final BearTeamPicker teams;
    private final TextView tip;

    BearPresetPicker(Context context, Config config, boolean saveImmediately) {
        super(context);
        setOrientation(VERTICAL);
        teams = new BearTeamPicker(context, config, saveImmediately, this::showTip);
        addView(teams);
        tip = Ui.text(context, "让白熊和脚下围栏出现在野外地图上，停稳后自动识别。", 14, Ui.MUTED);
        addView(tip);
        showTip();
    }

    private void showTip() {
        tip.setVisibility(teams.leader() == 0 ? GONE : VISIBLE);
    }

    boolean validateForStart() { return teams.validateForStart(); }

    void startInGame(BearService service) {
        service.startBearInGame(teams.allTeams(), teams.leader(), teams.parallel());
    }
}
