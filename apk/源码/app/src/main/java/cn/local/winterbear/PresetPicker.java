package cn.local.winterbear;

import android.content.Context;
import android.content.res.ColorStateList;
import android.util.TypedValue;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.IntConsumer;

/** Shared by the activity settings and the in-game task menu. */
final class PresetPicker extends LinearLayout {
    private final CheckBox[] choices = new CheckBox[PresetOrder.COUNT];
    private final TextView title, hint;
    private int leader;
    private final Button[] shortcuts;
    private final IntConsumer changed;
    private IntConsumer pickingLeader;
    private boolean batching;

    PresetPicker(Context context, int initial, IntConsumer changed) {
        super(context);
        this.changed = changed;
        setOrientation(VERTICAL);
        LinearLayout heading = new LinearLayout(context);
        heading.setGravity(android.view.Gravity.CENTER_VERTICAL);
        addView(heading, new LayoutParams(-1, -2));
        title = Ui.text(context, "使用编队", 16, Ui.TEXT);
        heading.addView(title, new LayoutParams(0, -2, 1));
        Button first = Ui.button(context, heading, "前6", false, () -> select(PresetOrder.firstSixFollowers(leader)));
        Button all = Ui.button(context, heading, "全选", false, () -> select(PresetOrder.ALL));
        Button clear = Ui.button(context, heading, "清空", false, () -> select(0));
        shortcuts = new Button[]{first, all, clear};
        for (Button button : shortcuts) {
            button.setMinWidth(0);
            button.setMinimumWidth(0);
            button.setMinHeight(0);
            button.setMinimumHeight(0);
            button.setPadding(0, 0, 0, 0);
            button.setTextSize(13);
            LayoutParams size = new LayoutParams(Ui.dp(context, 52), Ui.dp(context, 48));
            size.leftMargin = Ui.dp(context, 8);
            button.setLayoutParams(size);
        }
        for (int row = 0; row < (PresetOrder.COUNT + 2) / 3; row++) {
            LinearLayout line = new LinearLayout(context);
            addView(line, new LayoutParams(-1, -2));
            for (int column = 0; column < 3; column++) {
                int preset = row * 3 + column;
                if (preset >= PresetOrder.COUNT) break;
                CheckBox choice = new CheckBox(context);
                choice.setText("第 " + (preset + 1) + " 个");
                choice.setContentDescription("使用第 " + (preset + 1) + " 个预设编队");
                choice.setTextColor(Ui.TEXT);
                choice.setButtonTintList(ColorStateList.valueOf(Ui.ACCENT));
                choice.setSingleLine(true);
                choice.setMinHeight(Ui.dp(context, 48));
                choice.setMinimumHeight(Ui.dp(context, 48));
                choice.setAutoSizeTextTypeUniformWithConfiguration(12, 15, 1, TypedValue.COMPLEX_UNIT_SP);
                choice.setChecked((initial & (1 << preset)) != 0);
                choices[preset] = choice;
                line.addView(choice, new LayoutParams(0, -2, 1));
            }
        }
        hint = Ui.text(context, "按选中的编号顺序循环使用。", 13, Ui.MUTED);
        addView(hint);
        for (int index = 0; index < choices.length; index++) {
            final int team = index + 1;
            choices[index].setOnCheckedChangeListener((button, checked) -> {
                if (batching) return;
                if (pickingLeader == null) {
                    notifySelection();
                    return;
                }
                IntConsumer picked = pickingLeader;
                // A role change is independent of toggling the follow checkbox.
                batching = true;
                button.setChecked(!checked);
                batching = false;
                picked.accept(team);
            });
        }
    }

    int selection() {
        int selection = 0;
        for (int preset = 0; preset < choices.length; preset++) {
            if (choices[preset].isChecked()) selection |= 1 << preset;
        }
        return selection;
    }

    void chooseLeader(IntConsumer callback) {
        pickingLeader = callback;
        for (Button button : shortcuts) button.setEnabled(callback == null);
        showRoles();
        validateSelection();
        if (callback != null) {
            hint.setText("点一个编队，设为主动发起队伍。");
            hint.setTextColor(Ui.ACCENT);
        }
    }

    void showFollowers(int selected, int activeTeam) {
        leader = activeTeam;
        batching = true;
        int followers = PresetOrder.followers(selected, leader);
        for (int i = 0; i < choices.length; i++) choices[i].setChecked((followers & (1 << i)) != 0);
        batching = false;
        showRoles();
        validateSelection();
    }

    private void showRoles() {
        title.setText(pickingLeader != null ? "选择主动队" : leader == 0 ? "使用编队" : "跟车编队");
        for (int i = 0; i < choices.length; i++) {
            boolean reserved = i + 1 == leader && pickingLeader == null;
            CheckBox choice = choices[i];
            choice.setEnabled(!reserved);
            choice.setAlpha(reserved ? .65f : 1f);
            choice.setText(reserved ? (i + 1) + " · 主动" : "第 " + (i + 1) + " 队");
            choice.setContentDescription("第 " + (i + 1) + " 队" +
                    (reserved ? "已用于主动发起，不能跟车" : pickingLeader != null ? "设为主动发起" : "加入集结"));
        }
    }

    private void notifySelection() {
        validateSelection();
        if (changed != null) changed.accept(selection());
    }

    private void select(int selection) {
        selection = PresetOrder.followers(selection, leader);
        batching = true;
        for (int preset = 0; preset < choices.length; preset++) {
            choices[preset].setChecked((selection & (1 << preset)) != 0);
        }
        batching = false;
        notifySelection();
    }

    boolean validateSelection() {
        if (leader != 0) {
            hint.setText(selection() == 0 ? "只用第 " + leader + " 队主动发起" :
                    "第 " + leader + " 队主动发起，勾选的 " + Integer.bitCount(selection()) + " 队跟车");
            hint.setTextColor(Ui.ACCENT);
            return true;
        }
        boolean valid = PresetOrder.valid(selection());
        hint.setText(valid ? "按选中的编号顺序循环使用。" : "请至少选择一个编队");
        hint.setTextColor(valid ? Ui.MUTED : Ui.DANGER);
        return valid;
    }
}
