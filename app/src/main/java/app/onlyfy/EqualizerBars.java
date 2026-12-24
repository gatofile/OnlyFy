package app.onlyfy;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.SeekBar;

/** The ten bars of the equalizer, from deep to high tones. */
final class EqualizerBars extends LinearLayout {
    interface Changed { void to(int bar, int decibels); }
    private final Bar[] bars = new Bar[EqualizerCurve.TONES.length];

    EqualizerBars(Activity activity, Changed changed) {
        super(activity);
        // Deep tones are on the left in every language.
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        for (int i = 0; i < bars.length; i++) {
            int at = i;
            bars[i] = new Bar(activity, EqualizerCurve.TONES[i], level -> changed.to(at, level));
            bars[i].setTag("onlyfy-equalizer-bar-" + i);
            addView(bars[i], new LayoutParams(0, OnlyFyDialog.dp(activity, 220), 1));
        }
    }

    void show(int[] levels) { for (int i = 0; i < bars.length; i++) bars[i].show(levels[i]); }

    static final class Bar extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final java.util.function.IntConsumer changed;
        private final String name;
        private final float dp;
        private int level;

        Bar(Activity activity, int tone, java.util.function.IntConsumer changed) {
            super(activity);
            this.changed = changed;
            dp = getResources().getDisplayMetrics().density;
            name = tone < 1000 ? String.valueOf(tone) : tone / 1000 + "k";
            setContentDescription(tone < 1000 ? tone + " Hz" : tone / 1000 + " kHz");
            setFocusable(true);
            paint.setTextAlign(Paint.Align.CENTER);
        }

        private float top() { return 30 * dp; }
        private float bottom() { return getHeight() - 32 * dp; }
        private float place(int decibels) {
            return top() + (bottom() - top()) * (Equalizer.MOST - decibels) / (2f * Equalizer.MOST);
        }

        void show(int decibels) {
            level = Math.max(-Equalizer.MOST, Math.min(Equalizer.MOST, decibels));
            if (android.os.Build.VERSION.SDK_INT >= 30) setStateDescription(amount());
            invalidate();
        }

        private String amount() { return (level > 0 ? "+" : "") + level + " dB"; }

        private boolean set(int decibels) {
            int before = level;
            show(decibels);
            if (level == before) return false;
            changed.accept(level);
            return true;
        }

        @Override protected void onDraw(Canvas canvas) {
            float middle = getWidth() / 2f, zero = place(0), now = place(level);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(5 * dp);
            paint.setColor(isFocused() ? 0xff5a6673 : 0xff39424d);
            canvas.drawLine(middle, top(), middle, bottom(), paint);
            paint.setStrokeWidth(dp);
            paint.setColor(0xff7d8894);
            canvas.drawLine(middle - 7 * dp, zero, middle + 7 * dp, zero, paint);
            paint.setColor(Theme.accent);
            paint.setStrokeWidth(5 * dp);
            if (level != 0) canvas.drawLine(middle, zero, middle, now, paint);
            canvas.drawCircle(middle, now, 9 * dp, paint);
            // A narrow bar has no room for large text; a screen reader says the same.
            paint.setTextSize(Math.min(12 * dp, getWidth() * .44f));
            paint.setColor(Color.WHITE);
            canvas.drawText(level > 0 ? "+" + level : String.valueOf(level), middle, 14 * dp, paint);
            paint.setColor(0xffaeb9c4);
            canvas.drawText(name, middle, getHeight() - 6 * dp, paint);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    // Dragging a bar must not scroll the menu.
                    getParent().requestDisallowInterceptTouchEvent(true);
                    // fall through
                case MotionEvent.ACTION_MOVE:
                    float share = (event.getY() - top()) / (bottom() - top());
                    if (set(Math.round(Equalizer.MOST - share * 2 * Equalizer.MOST)) && level == 0)
                        performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    getParent().requestDisallowInterceptTouchEvent(false);
                    return true;
                default:
                    return super.onTouchEvent(event);
            }
        }

        @Override protected void onFocusChanged(boolean gained, int direction, android.graphics.Rect previous) {
            super.onFocusChanged(gained, direction, previous);
            invalidate();
        }

        @Override public boolean onKeyDown(int key, KeyEvent event) {
            if (key == KeyEvent.KEYCODE_PLUS || key == KeyEvent.KEYCODE_EQUALS || key == KeyEvent.KEYCODE_MINUS) {
                set(level + (key == KeyEvent.KEYCODE_MINUS ? -1 : 1));
                return true;
            }
            // Up and down move the bar until its end, and then the focus.
            if (key == KeyEvent.KEYCODE_DPAD_UP && set(level + 1) || key == KeyEvent.KEYCODE_DPAD_DOWN && set(level - 1)) return true;
            return super.onKeyDown(key, event);
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName(SeekBar.class.getName());
            info.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, -Equalizer.MOST, Equalizer.MOST, level));
            if (level < Equalizer.MOST) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
            if (level > -Equalizer.MOST) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
        }

        @Override public boolean performAccessibilityAction(int action, Bundle arguments) {
            if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) return set(level + 1);
            if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) return set(level - 1);
            return super.performAccessibilityAction(action, arguments);
        }
    }
}
