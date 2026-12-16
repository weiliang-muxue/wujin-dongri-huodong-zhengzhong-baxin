package cn.local.winterbear;

import android.content.Context;
import android.widget.EditText;
import android.widget.LinearLayout;

/** Create the coordinate editors only when a leader is actually in use. */
final class BearPresetPicker extends LinearLayout {
    private final Config config;
    private final boolean saveImmediately;
    private final BearTeamPicker teams;
    private LinearLayout details;
    private EditText x, y;

    BearPresetPicker(Context context, Config config, boolean saveImmediately) {
        super(context);
        this.config = config;
        this.saveImmediately = saveImmediately;
        setOrientation(VERTICAL);
        teams = new BearTeamPicker(context, config, saveImmediately, this::showTarget);
        addView(teams);
        showTarget();
    }

    private void showTarget() {
        if (details != null) {
            details.setVisibility(teams.leader() == 0 ? GONE : VISIBLE);
            return;
        }
        if (teams.leader() == 0) return;
        Context context = getContext();
        details = Ui.column(context);
        addView(details);
        details.addView(Ui.text(context, "填入狩猎陷阱的地图坐标，回野外地图点开始。", 14, Ui.MUTED));
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(HORIZONTAL);
        details.addView(row);
        x = coordinate(context, row, "地图 X", config.rallyTargetX());
        y = coordinate(context, row, "地图 Y", config.rallyTargetY());
    }

    private EditText coordinate(Context context, LinearLayout row, String label, int value) {
        LinearLayout column = Ui.column(context);
        row.addView(column, new LayoutParams(0, -2, 1));
        EditText field=TaskChooser.number(context, column, label, value);
        if(value<0)field.setText("");
        return field;
    }

    void saveCoordinates() {
        if (!saveImmediately || teams.leader() == 0) return;
        Integer tx = TaskChooser.valueInRange(x, 0, 9999), ty = TaskChooser.valueInRange(y, 0, 9999);
        config.saveTeams(teams.allTeams(), teams.leader(), teams.parallel(), tx==null?-1:tx, ty==null?-1:ty);
    }

    boolean validateForStart() {
        if (!teams.validateForStart()) return false;
        if (teams.leader() == 0) return true;
        if (TaskChooser.read(x, 0, 9999) == null || TaskChooser.read(y, 0, 9999) == null) return false;
        saveCoordinates();
        return true;
    }

    void startInGame(BearService service) {
        if (teams.leader() == 0) service.startBearInGame(teams.allTeams());
        else service.startBearInGame(teams.allTeams(), true, Integer.parseInt(x.getText().toString().trim()),
                Integer.parseInt(y.getText().toString().trim()), teams.leader(), teams.parallel());
    }
}
