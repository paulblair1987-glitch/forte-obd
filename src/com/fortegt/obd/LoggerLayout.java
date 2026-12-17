package com.fortegt.obd;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Locale;

import static com.fortegt.obd.NeonLayout.*;

final class LoggerLayout {
    static final int BUTTON_X = 40, BUTTON_STEP = 232, BUTTON_WIDTH = 218;
    static final String[] LIVE = {"Dashboard", "Start", "Channels", "Range", "History", "Storage"};
    static final String[] SAVED = {"History", "Earlier", "Later", "Range", "Summary", "Export", "Delete"};
    private static final int[] COLORS = {CYAN, MAGENTA, AMBER};

    static void render(Draw d, int style, boolean demo, boolean saved, boolean recording,
                       String detail, String telemetry, String localTime, long end, int range, int channels,
                       ArrayDeque<PerformanceLog.Frame> frames) {
        int accent = style == DashboardStyle.HORIZON ? CYAN : RED;
        int background = style == DashboardStyle.HORIZON ? BG : 0xff0c0d11;
        int panel = style == DashboardStyle.HORIZON ? PANEL : 0xff191b21;
        d.rect(0, 0, 1920, 720, 0, background);
        txt(d, saved ? "SESSION REVIEW" : "PERFORMANCE LOGGER", 40, 57, 37, WHITE, true);
        right(d, saved ? "SAVED SESSION" : demo ? "DEMO · SYNTHETIC" : recording ? "● REC" : "GT PERFORMANCE",
                1706, 55, 27, recording ? RED : accent, true);
        center(d, localTime, 960, 57, 33, WHITE, true);
        DashboardButton.HOME.draw(d, "HOME", accent);
        txt(d, detail, 40, 98, 25, MUTED, false);
        txt(d, telemetry, 40, 132, 21, WHITE, false);
        int lane = 0;
        for (int i = 0; i < PerformanceLog.KEYS.length && lane < 3; i++) {
            if ((channels & (1 << i)) != 0) {
                plot(d, frames, i, 151 + lane * 151, end, range, COLORS[lane], panel);
                lane++;
            }
        }
        String[] actions = saved ? SAVED : LIVE;
        for (int i = 0; i < actions.length; i++) {
            if (demo && (i == 1 || i == 4 || i == 5)) continue;
            int x = BUTTON_X + i * BUTTON_STEP;
            d.rect(x, 638, BUTTON_WIDTH, 54, 9, i == 1 && recording ? DIM_PINK : panel);
            d.line(x + 8, 691, x + BUTTON_WIDTH - 8, 691, 2, accent);
            String text = i == 1 && !saved && recording ? "Stop" : i == 3 ? range + " s" : actions[i];
            center(d, text, x + BUTTON_WIDTH / 2f, 674, 24, WHITE, true);
        }
    }

    private static void plot(Draw d, ArrayDeque<PerformanceLog.Frame> frames, int channel, int y,
                             long end, int range, int color, int panel) {
        long start = end - range * 1000L;
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
        final int left = 378, right = 1850, top = y + 13, bottom = y + 101;
        for (PerformanceLog.Frame f : frames) {
            double v = f.values[channel];
            if (f.time < start || unusable(v)) continue;
            min = Math.min(min, v);
            max = Math.max(max, v);
        }
        d.rect(40, y, 1840, 139, 12, panel);
        txt(d, PerformanceLog.LABELS[channel], 61, y + 36, 25, color, true);
        txt(d, PerformanceLog.UNITS[channel], 61, y + 68, 21, MUTED, false);
        d.line(left, top, right, top, 1, LINE);
        d.line(left, bottom, right, bottom, 1, LINE);
        for (int i = 0; i <= 3; i++) {
            int x = left + i * (right - left) / 3;
            d.line(x, top, x, bottom, 1, LINE);
            int seconds = range - i * range / 3;
            center(d, seconds == 0 ? "0 s" : "−" + seconds + " s", x, y + 127, 19, MUTED, false);
        }
        if (unusable(min)) {
            center(d, "No samples in this window", (left + right) / 2f, y + 65, 24, MUTED, false);
            return;
        }
        if (min == max) { min -= 1; max += 1; }
        right(d, number(max), left - 14, top + 14, 18, MUTED, false);
        right(d, number(min), left - 14, bottom, 18, MUTED, false);
        long last = Long.MIN_VALUE;
        float px = 0, py = 0;
        for (PerformanceLog.Frame f : frames) {
            if (f.time < start) continue;
            double v = f.values[channel];
            if (unusable(v)) { last = Long.MIN_VALUE; continue; }
            float x = left + (right - left) * (f.time - start) / (range * 1000f);
            float yy = bottom - (float)((v - min) / (max - min) * (bottom - top));
            if (last != Long.MIN_VALUE && f.time - last <= 650) d.line(px, py, x, yy, 3, color);
            else d.rect(x - 2, yy - 2, 4, 4, 2, color);
            px = x;
            py = yy;
            last = f.time;
        }
    }

    static String number(double v) { return String.format(Locale.US, Math.abs(v) >= 100 ? "%.0f" : "%.1f", v); }
    private static boolean unusable(double v) { return Double.isNaN(v) || Double.isInfinite(v); }

    static ArrayDeque<PerformanceLog.Frame> demo(long end) {
        ArrayDeque<PerformanceLog.Frame> result = new ArrayDeque<>();
        for (int i = 600; i >= 0; i--) {
            double[] values = new double[PerformanceLog.KEYS.length];
            long[] ages = new long[values.length];
            Arrays.fill(values, Double.NaN);
            Arrays.fill(ages, -1);
            if (i < 92 || i > 108) {
                double sweep = (Math.sin(i / 24.0) + 1) / 2;
                values[0] = 1350 + 3850 * sweep;
                values[1] = 25 + 33 * (Math.cos(i / 62.0) + 1) / 2;
                values[4] = -9 + 25 * sweep;
                values[3] = 14.4;
                values[2] = values[3] + values[4];
                values[5] = 189 + 6 * sweep;
                values[6] = 89 + 5 * sweep;
                for (int k = 0; k < 7; k++) ages[k] = 0;
            }
            result.add(new PerformanceLog.Frame(end - i * 200L, values, ages, "Unavailable", ""));
        }
        return result;
    }
}
