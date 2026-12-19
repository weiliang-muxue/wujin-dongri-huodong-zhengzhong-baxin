package cn.local.winterbear;

import android.content.Context;
import android.widget.LinearLayout;

/** Shared by the settings page and the in-game task chooser. */
final class BearPresetPicker extends LinearLayout {
    private final BearTeamPicker teams;
    private Runnable onChange;

    BearPresetPicker(Context context, Config config, boolean saveImmediately) {
        super(context);
        setOrientation(VERTICAL);
        teams = new BearTeamPicker(context, config, saveImmediately, () -> {
            if (onChange != null) onChange.run();
        });
        addView(teams);
    }

    void onRoleChanged(Runnable callback) { onChange = callback; }

    boolean validateForStart() { return teams.validateForStart(); }

    void startInGame(BearService service) {
        service.startBearInGame(teams.allTeams(), teams.leader(), teams.parallel());
    }
}
