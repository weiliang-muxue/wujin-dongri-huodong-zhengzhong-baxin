package cn.local.winterbear;

import android.content.Context;
import android.widget.EditText;
import android.widget.LinearLayout;
import java.util.function.Consumer;

/** Create the coordinate editors only when a leader is actually in use. */
final class BearPresetPicker extends LinearLayout {
    private final Config config;
    private final boolean saveImmediately;
    private final BearTeamPicker teams;
    private final Consumer<String> calibrate;
    private LinearLayout details;
    private EditText x, y;

    BearPresetPicker(Context context, Config config, boolean saveImmediately) {
        this(context,config,saveImmediately,null);
    }

    BearPresetPicker(Context context, Config config, boolean saveImmediately, Consumer<String> calibrate) {
        super(context);
        this.config = config;
        this.saveImmediately = saveImmediately;
        setOrientation(VERTICAL);
        this.calibrate = calibrate;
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
        x = TaskChooser.number(context, details, "目标 X 坐标", config.rallyTargetX());
        y = TaskChooser.number(context, details, "目标 Y 坐标", config.rallyTargetY());
        if (!config.activeRallyReady()) {
            if (calibrate == null || !config.mapVerified()) {
                details.addView(Ui.text(context, "首次使用请在助手里连接野外地图，再到「打熊 → 主动发起」补录目标和按钮。", 13, Ui.MUTED));
            } else {
                details.addView(Ui.text(context, "首次使用只需补录下方缺少的项目。回到游戏打开对应画面，再点悬浮窗取样。", 13, Ui.MUTED));
                if (!config.rallyIdentityReady()) Ui.button(context,details,"录入目标坐标区域",false,()->calibrate.accept("rally_coord"));
                if (!config.has("rally_target_button")) Ui.button(context,details,"录入目标卡片的「集结」",false,()->calibrate.accept("rally_target_button"));
                if (!config.has("rally_start")) Ui.button(context,details,"录入「发起集结」按钮",false,()->calibrate.accept("rally_start"));
            }
        }
    }

    void saveCoordinates() {
        if (!saveImmediately || teams.leader() == 0) return;
        Integer tx = TaskChooser.valueInRange(x, 0, 9999), ty = TaskChooser.valueInRange(y, 0, 9999);
        if (tx != null && ty != null) config.saveTeams(teams.allTeams(), teams.leader(), teams.parallel(), tx, ty);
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
