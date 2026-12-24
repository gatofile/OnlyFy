package app.onlyfy;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/** Settings > Equalizer: on or off, a preset, or ten bars of your own. */
final class EqualizerMenu {
    private EqualizerMenu() {}

    static AlertDialog show(Activity activity, Equalizer equalizer) {
        SettingsList list = new SettingsList(activity);
        list.group(null);
        Switch power = list.toggle(R.drawable.ic_settings_equalizer, "Equalizer", null, "onlyfy-equalizer-on", equalizer.on());
        TextView refused = text(activity, Texts.t("This phone does not let OnlyFy change its sound."), 14);
        refused.setTextColor(0xffff9d9d);
        refused.setVisibility(View.GONE);
        TextView late = text(activity, Texts.t("To finish turning it on, close OnlyFy and open it again."), 14);
        late.setTag("onlyfy-equalizer-late");
        late.setVisibility(equalizer.late() ? View.VISIBLE : View.GONE);
        power.setOnCheckedChangeListener((button, checked) -> {
            boolean allowed = equalizer.turn(checked);
            late.setVisibility(equalizer.late() ? View.VISIBLE : View.GONE);
            if (allowed) return;
            refused.setVisibility(View.VISIBLE);
            button.setChecked(false);
        });
        list.add(refused);
        list.add(late);

        Button[] presets = new Button[Equalizer.PRESETS.length];
        // For any music, and below it the kinds of music.
        HorizontalScrollView[] choices = {new HorizontalScrollView(activity), new HorizontalScrollView(activity)};
        // The chosen one may be past the edge.
        Runnable reveal = () -> {
            Button chosen = presets[equalizer.preset()];
            ((HorizontalScrollView)chosen.getParent().getParent()).smoothScrollTo(Math.max(0, chosen.getLeft() - OnlyFyDialog.dp(activity, 40)), 0);
        };
        EqualizerBars bars = new EqualizerBars(activity, (bar, level) -> {
            boolean own = equalizer.preset() == Equalizer.CUSTOM;
            equalizer.setBar(bar, level);
            if (!own) {
                mark(presets, Equalizer.CUSTOM);
                reveal.run();
            }
            if (!equalizer.on()) power.setChecked(true);
        });
        LinearLayout[] rows = {new LinearLayout(activity), new LinearLayout(activity)};
        for (int i = 0; i < presets.length; i++) {
            int chosen = i;
            Button preset = presets[i] = new Button(activity);
            preset.setTag("onlyfy-equalizer-preset-" + i);
            preset.setText(Texts.t(Equalizer.PRESETS[i]));
            preset.setSingleLine(true);
            preset.setOnClickListener(v -> {
                equalizer.choose(chosen);
                mark(presets, chosen);
                bars.show(equalizer.bars());
                if (!equalizer.on()) power.setChecked(true);
            });
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-2, -2);
            place.setMarginEnd(OnlyFyDialog.dp(activity, 8));
            // The person's own comes right after Normal.
            if (i == Equalizer.CUSTOM) rows[0].addView(preset, 1, place);
            else rows[i < Equalizer.KINDS ? 0 : 1].addView(preset, place);
        }
        mark(presets, equalizer.preset());
        for (int i = 0; i < rows.length; i++) {
            choices[i].setHorizontalScrollBarEnabled(false);
            choices[i].addView(rows[i]);
            list.add(choices[i]);
        }
        choices[0].post(reveal);
        bars.show(equalizer.bars());
        list.add(bars);

        TextView help = text(activity, Texts.t("This changes only the sound of OnlyFy. If music sounds rough, use less bass."), 13);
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
}
