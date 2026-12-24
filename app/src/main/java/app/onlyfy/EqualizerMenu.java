package app.onlyfy;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Build;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/** Settings > Equalizer: on or off, a preset, and bass and treble on top of it. */
final class EqualizerMenu {
    private EqualizerMenu() {}

    static AlertDialog show(Activity activity, Equalizer equalizer) {
        SettingsList list = new SettingsList(activity);
        list.group(null);
        Switch power = list.toggle(R.drawable.ic_settings_equalizer, "Equalizer", null, "onlyfy-equalizer-on", equalizer.on());
        TextView refused = text(activity, Texts.t("This phone does not let OnlyFy change its sound."), 14);
        refused.setTextColor(0xffff9d9d);
        refused.setVisibility(View.GONE);
        power.setOnCheckedChangeListener((button, checked) -> {
            if (equalizer.turn(checked)) return;
            refused.setVisibility(View.VISIBLE);
            button.setChecked(false);
        });
        list.add(refused);

        Button[] presets = new Button[Equalizer.PRESETS.length];
        LinearLayout row = null;
        for (int i = 0; i < presets.length; i++) {
            if (i % 2 == 0) {
                row = new LinearLayout(activity);
                list.add(row);
            }
            int chosen = i;
            Button preset = presets[i] = new Button(activity);
            preset.setTag("onlyfy-equalizer-preset-" + i);
            preset.setText(Texts.t(Equalizer.PRESETS[i]));
            preset.setSingleLine(true);
            preset.setEllipsize(android.text.TextUtils.TruncateAt.END);
            preset.setOnClickListener(v -> {
                equalizer.choose(chosen);
                mark(presets, chosen);
                if (!equalizer.on()) power.setChecked(true);
            });
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(0, -2, 1);
            if (i % 2 == 1) place.setMarginStart(OnlyFyDialog.dp(activity, 8));
            row.addView(preset, place);
        }
        mark(presets, equalizer.preset());

        slider(activity, list, "Bass: %s", "onlyfy-equalizer-bass", equalizer.bass(), level -> {
            equalizer.setBass(level);
            if (!equalizer.on()) power.setChecked(true);
        });
        slider(activity, list, "Treble: %s", "onlyfy-equalizer-treble", equalizer.treble(), level -> {
            equalizer.setTreble(level);
            if (!equalizer.on()) power.setChecked(true);
        });
        TextView help = text(activity, Texts.t("While OnlyFy plays, this changes all sound on the phone, also from other apps. If music sounds rough, use less bass."), 13);
        help.setTextColor(0xffaeb9c4);
        list.add(help);
        return new OnlyFyDialog.Builder(activity).setTitle("Equalizer").setView(list.view()).setPositiveButton("Close", null).show();
    }

    private static void mark(Button[] presets, int chosen) {
        for (int i = 0; i < presets.length; i++) {
            OnlyFyDialog.button(presets[i], i == chosen);
            presets[i].setSelected(i == chosen);
        }
    }

    private static TextView text(Activity activity, CharSequence words, int size) {
        TextView view = new TextView(activity);
        view.setText(words);
        view.setTextColor(Color.WHITE);
        view.setTextSize(size);
        view.setPadding(OnlyFyDialog.dp(activity, 6), 0, OnlyFyDialog.dp(activity, 6), 0);
        return view;
    }

    private static String amount(int level) { return (level > 0 ? "+" : "") + level + " dB"; }

    private static void slider(Activity activity, SettingsList list, String name, String tag, int level, java.util.function.IntConsumer changed) {
        TextView label = text(activity, Texts.t(name, amount(level)), 16);
        label.setTag(tag + "-text");
        list.add(label);
        SeekBar bar = new SeekBar(activity);
        bar.setTag(tag);
        bar.setMax(2 * Equalizer.MOST);
        bar.setProgress(level + Equalizer.MOST);
        bar.setContentDescription(label.getText());
        bar.setMinimumHeight(OnlyFyDialog.dp(activity, 44));
        bar.setProgressTintList(ColorStateList.valueOf(Theme.accent));
        bar.setThumbTintList(ColorStateList.valueOf(Theme.accent));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seek, int position, boolean fromUser) {
                int now = position - Equalizer.MOST;
                label.setText(Texts.t(name, amount(now)));
                if (Build.VERSION.SDK_INT >= 30) seek.setStateDescription(amount(now));
                changed.accept(now);
            }
            @Override public void onStartTrackingTouch(SeekBar seek) {}
            @Override public void onStopTrackingTouch(SeekBar seek) {}
        });
        list.add(bar);
    }
}
