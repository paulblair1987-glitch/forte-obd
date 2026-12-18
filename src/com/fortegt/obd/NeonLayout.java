package com.fortegt.obd;

import java.util.Locale;

/** Original Forte OBD cockpit renderer for shared Android/Desktop previews. */
final class NeonLayout {
    static final int BG = 0xff08091a, PANEL = 0xff100f27, LINE = 0xff343155, WHITE = 0xfff4f7ff,
            MUTED = 0xffb0b2d0, CYAN = 0xff61f4ff, MAGENTA = 0xffff529d, AMBER = 0xffffc578,
            PURPLE = 0xff5e3a81, DIM_CYAN = 0xff173e55, DIM_PINK = 0xff602543,
            RED = 0xffe64949, GREEN = 0xff6effb9;

    interface Draw {
        void badge(float x,float y,float width);
        void rect(float x, float y, float w, float h, float radius, int color);
        void line(float x, float y, float xx, float yy, float width, int color);
        void text(String s, float x, float y, float size, int color, boolean bold, int align);
    }

    static void render(Draw d, Telemetry t, long now, String status, boolean demo, int style, String localTime) {
        render(d,t,now,status,demo,style,localTime,
                quickLabel(demo, false, status.startsWith("LIVE"), false));
    }

    static String quickLabel(boolean demo,boolean recording,boolean live,boolean busy) {
        return demo ? "EXIT DEMO" : recording ? "STOP REC" : live ? "RECORD" : busy ? "WAIT" : "RELAY";
    }

    static void render(Draw d, Telemetry t, long now, String status, boolean demo, int style, String localTime, String quick) {
        switch (DashboardStyle.clamp(style)) {
            case DashboardStyle.TRACK:
                renderTrack(d, t, now, status, demo, localTime);
                break;
            case DashboardStyle.OBSIDIAN:
                renderObsidian(d, t, now, status, demo, localTime);
                break;
            default:
                renderHorizon(d, t, now, status, demo, localTime);
                break;
        }
        DashboardButton.QUICK.draw(d,quick,demo ? AMBER : "STOP REC".equals(quick) ? RED : GREEN);
    }

    private static void absolutePressures(Draw d, Telemetry t, long now, float x, float y) {
        String map = fmt(t.get(Telemetry.MAP, now), "%.1f");
        String baro = fmt(t.get(Telemetry.BARO, now), "%.1f");
        center(d, "MAP  " + map + "     BARO  " + baro + "     PSI ABS", x, y, 20, WHITE, true);
    }

    static void txt(Draw d, String s, float x, float y, float size, int c, boolean b) { d.text(s, x, y, size, c, b, 0); }
    static void center(Draw d, String s, float x, float y, float size, int c, boolean b) { d.text(s, x, y, size, c, b, 1); }
    static void right(Draw d, String s, float x, float y, float size, int c, boolean b) { d.text(s, x, y, size, c, b, 2); }
    static String fmt(Double v, String format) { return v == null ? "\u2014" : String.format(Locale.US, format, v); }
    static int blend(int a, int b, float f) { int r = Math.round(((a >> 16) & 255) * (1 - f) + ((b >> 16) & 255) * f), g = Math.round(((a >> 8) & 255) * (1 - f) + ((b >> 8) & 255) * f), bl = Math.round((a & 255) * (1 - f) + (b & 255) * f); return 0xff000000 | (r << 16) | (g << 8) | bl; }
    static void path(Draw d, int color, float width, float... xy) { for (int i = 2; i < xy.length; i += 2) d.line(xy[i - 2], xy[i - 1], xy[i], xy[i + 1], width, color); }
    static void arc(Draw d, float cx, float cy, float rad, double from, double to, float width, int c) { int n = Math.max(1, (int) Math.ceil(Math.abs(to - from) / 3)); for (int i = 0; i < n; i++) { double a = Math.toRadians(from + (to - from) * i / n), b = Math.toRadians(from + (to - from) * (i + 1) / n); d.line(cx + (float) Math.cos(a) * rad, cy + (float) Math.sin(a) * rad, cx + (float) Math.cos(b) * rad, cy + (float) Math.sin(b) * rad, width, c); } }
    static void tick(Draw d, float cx, float cy, float r1, float r2, double a, float width, int color) { double rad = Math.toRadians(a); float c = (float) Math.cos(rad), s = (float) Math.sin(rad); d.line(cx + c * r1, cy + s * r1, cx + c * r2, cy + s * r2, width, color); }

    static void gridBackground(Draw d, int top, int glow, int lineA, int lineB) {
        for (int i = 0; i < 36; i++) {
            float f = i / 35f;
            int c = blend(top, glow, Math.max(0, 1 - Math.abs(f - .67f) * 2.4f) * .65f);
            d.rect(0, i * 20, 1920, 20, 0, c);
        }
        path(d, lineA, 2, 0, 505, 106, 462, 196, 498, 305, 452, 412, 503, 515, 478, 641, 510, 739, 495, 840, 521, 960, 512, 1080, 521, 1192, 495, 1290, 512, 1392, 471, 1505, 503, 1614, 452, 1730, 490, 1834, 462, 1920, 505);
        path(d, lineB, 2, 0, 531, 155, 490, 251, 520, 394, 491, 540, 528, 661, 507, 805, 539, 960, 524, 1115, 539, 1259, 507, 1380, 528, 1526, 491, 1669, 520, 1765, 490, 1920, 531);
        d.line(0, 543, 1920, 543, 1, blend(lineB, WHITE, .15f));
        for (int i = -8; i <= 8; i++) d.line(960 + i * 39, 543, 960 + i * 170, 715, 1, lineA);
        for (int y : new int[]{553, 570, 597, 635, 687}) d.line(0, y, 1920, y, 1, lineA);
    }

    enum DashboardButton {
        LOGGER(1280, 144), QUICK(1432, 144), SETUP(1584, 138), HOME(1730, 150);

        final int x, width;
        DashboardButton(int x, int width) { this.x = x; this.width = width; }

        boolean contains(float tapX, float tapY) {
            return tapY >= 20 && tapY <= 91 && tapX >= x && tapX < x + width;
        }

        static DashboardButton at(float x, float y) {
            for (DashboardButton button : values()) if (button.contains(x, y)) return button;
            return null;
        }

        void draw(Draw d, String label, int color) { topButton(d, x, width, label, color); }
    }

    static void topButton(Draw d, float x, float w, String s, int color) {
        d.rect(x, 27, w, 53, 0, PANEL);
        path(d, color, 2, x, 80, x, 40, x + 13, 27, x + w, 27);
        path(d, LINE, 2, x + w, 35, x + w, 67, x + w - 13, 80, x + 12, 80);
        center(d, s, x + w / 2, 61, 23, WHITE, true);
    }

    static String stateText(String status, boolean demo) {
        String st = demo ? "DEMO  /  SIMULATED TELEMETRY" : status.startsWith("LIVE")?"CONNECTED"+status.substring(4):status;
        return st.length() > 35 ? st.substring(0, 32) + "..." : st;
    }

    static int stateColor(String status, boolean demo) {
        return demo ? AMBER : status.startsWith("LIVE") ? CYAN : status.startsWith("OFFLINE") ? RED : AMBER;
    }

    static int[] segmentMask(char ch) {
        switch (ch) {
            case '0': return new int[]{1,1,1,1,1,1,0};
            case '1': return new int[]{0,1,1,0,0,0,0};
            case '2': return new int[]{1,1,0,1,1,0,1};
            case '3': return new int[]{1,1,1,1,0,0,1};
            case '4': return new int[]{0,1,1,0,0,1,1};
            case '5': return new int[]{1,0,1,1,0,1,1};
            case '6': return new int[]{1,0,1,1,1,1,1};
            case '7': return new int[]{1,1,1,0,0,0,0};
            case '8': return new int[]{1,1,1,1,1,1,1};
            case '9': return new int[]{1,1,1,1,0,1,1};
            case '-': return new int[]{0,0,0,0,0,0,1};
            default: return new int[]{0,0,0,0,0,0,0};
        }
    }

    static float segCharWidth(char ch, float scale) {
        if (ch == '.') return 16 * scale;
        if (ch == '+') return 34 * scale;
        return 74 * scale;
    }

    static float segTextWidth(String s, float scale, float gap) {
        float total = 0;
        for (int i = 0; i < s.length(); i++) total += segCharWidth(s.charAt(i), scale) + (i + 1 < s.length() ? gap : 0);
        return total;
    }

    static void drawSegmentGlyph(Draw d, char ch, float x, float y, float scale, int color, int dim) {
        if (ch == '.') { d.rect(x, y + 92 * scale, 12 * scale, 12 * scale, 2 * scale, color); return; }
        if (ch == '+') {
            d.rect(x + 12 * scale, y + 42 * scale, 10 * scale, 46 * scale, 3 * scale, color);
            d.rect(x, y + 60 * scale, 34 * scale, 10 * scale, 3 * scale, color);
            return;
        }
        int[] m = segmentMask(ch);
        float w = 56 * scale, h = 100 * scale, t = 9 * scale;
        int a = m[0] == 1 ? color : dim, b = m[1] == 1 ? color : dim, c = m[2] == 1 ? color : dim,
            d1 = m[3] == 1 ? color : dim, e = m[4] == 1 ? color : dim, f = m[5] == 1 ? color : dim,
            g = m[6] == 1 ? color : dim;
        d.rect(x + t, y, w - 2 * t, t, 2 * scale, a);
        d.rect(x + w - t, y + t, t, h / 2 - 1.5f * t, 2 * scale, b);
        d.rect(x + w - t, y + h / 2 + .5f * t, t, h / 2 - 1.5f * t, 2 * scale, c);
        d.rect(x + t, y + h - t, w - 2 * t, t, 2 * scale, d1);
        d.rect(x, y + h / 2 + .5f * t, t, h / 2 - 1.5f * t, 2 * scale, e);
        d.rect(x, y + t, t, h / 2 - 1.5f * t, 2 * scale, f);
        d.rect(x + t, y + h / 2 - t / 2, w - 2 * t, t, 2 * scale, g);
    }

    static void segText(Draw d, String s, float cx, float y, float scale, int color, int dim) {
        float gap = 7 * scale, total = segTextWidth(s, scale, gap), x = cx - total / 2;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            drawSegmentGlyph(d, ch, x, y, scale, color, dim);
            x += segCharWidth(ch, scale) + (i + 1 < s.length() ? gap : 0);
        }
    }

    private static boolean limitedPower(Telemetry t,long now){
        return Profiles.fueling(t.profile)&&!t.dctState.isEmpty()&&t.engineHp(now)==null;
    }
    static void labelValueRail(Draw d, float x, float w, String label, Double value, String unit, int accent) {
        txt(d, label, x + 22, 594, 18, MUTED, true);
        txt(d, fmt(value, "%.0f"), x + 22, 655, 51, WHITE, true);
        right(d, unit, x + w - 18, 653, 22, accent, true);
    }

    static void renderTopChrome(Draw d, String status, boolean demo, int leftAccent, int rightAccent, String localTime) {
        d.badge(46,24,316);
        center(d, localTime, 910, 42, 33, WHITE, true);
        center(d, stateText(status, demo), 898, 75, 19, stateColor(status, demo), true);
        DashboardButton.LOGGER.draw(d, "LOGGER", CYAN);

        DashboardButton.SETUP.draw(d, "SETUP", CYAN);
        DashboardButton.HOME.draw(d, "HOME", CYAN);
        d.line(40, 103, 1880, 103, 2, LINE);
        d.line(40, 103, 439, 103, 3, leftAccent);
        d.line(1481, 103, 1880, 103, 3, rightAccent);
    }

    static void renderSpeedBlock(Draw d, Telemetry t, long now, float cx, float y, int accent, int dim) {
        center(d, "VEHICLE SPEED", cx, y, 22, MUTED, true);
        String speed = fmt(t.get(Telemetry.SPEED, now), "%.0f");
        if ("—".equals(speed)) speed = "-";
        segText(d, speed, cx, y + 34, 1.28f, WHITE, dim);
        center(d, "MPH", cx - 104, y + 196, 25, accent, true);
        drawRange(d, t, Telemetry.SPEED, cx + 58, y + 196);
    }

    private static void drawRange(Draw d, Telemetry data, int pid, float x, float y) {
        center(d, Profiles.labelledRange(data, pid), x, y, 18, MUTED, true);
    }

    static void renderGearBadge(Draw d, Telemetry t, long now, float cx, float y, int accent, int dim) {
        path(d, accent, 2, cx - 150, y + 32, cx - 122, y, cx + 122, y, cx + 150, y + 32, cx + 122, y + 68, cx - 122, y + 68, cx - 150, y + 32);
        txt(d, "GEAR", cx - 110, y + 26, 17, MUTED, true);
        Dct.Sample s=t.transmission(now);
        if(s!=null){
            center(d,Dct.gear(s.current),cx,y+52,s.current==0?42:54,WHITE,true);
            right(d,"TCM",cx+108,y+26,17,accent,true);
            return;
        }
        Integer gear = t.gear(now);
        String glyph = gear == null ? "-" : gear.toString();
        segText(d, glyph, cx - 14, y + 10, .47f, WHITE, dim);
        right(d, gear == null ? "Unavailable" : t.gearLabel().replace("ECU ratio matched", "ECU ratio"), cx + 120, y + 26, 17, MUTED, false);
    }

    static void renderHorizon(Draw d, Telemetry t, long now, String status, boolean demo, String localTime) {
        synchronized (t) {
            gridBackground(d, BG, 0xff20122e, 0xff211a35, 0xff352343);
            renderTopChrome(d, status, demo, MAGENTA, CYAN, localTime);

            path(d, LINE, 2, 40, 300, 40, 155, 72, 123, 601, 123, 665, 187, 665, 431, 604, 492);
            path(d, DIM_CYAN, 3, 40, 258, 40, 155, 72, 123, 235, 123); path(d, CYAN, 3, 40, 200, 40, 155, 72, 123, 149, 123);
            path(d, LINE, 2, 1880, 300, 1880, 155, 1848, 123, 1319, 123, 1255, 187, 1255, 431, 1316, 492);
            path(d, DIM_PINK, 3, 1880, 258, 1880, 155, 1848, 123, 1685, 123); path(d, MAGENTA, 3, 1880, 200, 1880, 155, 1848, 123, 1771, 123);
            path(d, LINE, 2, 703, 216, 749, 170, 1171, 170, 1217, 216); path(d, LINE, 2, 703, 419, 748, 464, 790, 464); path(d, LINE, 2, 1130, 464, 1172, 464, 1217, 419);
            d.line(795, 170, 1125, 170, 2, 0xff66355d);

            txt(d, "01  /  ENGINE SPEED", 76, 160, 21, MUTED, true);
            Double rpm = t.get(Telemetry.RPM, now); float cx = 356, cy = 346, rad = 174;
            arc(d, cx, cy, 195, 146, 394, 2, LINE); arc(d, cx, cy, 195, 347.5, 394, 3, DIM_PINK);
            for (int i = 0; i < 40; i++) { double a = 146 + i * 6.2; boolean active = rpm != null && rpm > i * 200; boolean red = i >= 33; int c = active ? (red ? MAGENTA : blend(CYAN, 0xffaf75ff, i / 39f * .32f)) : (red ? DIM_PINK : DIM_CYAN); if (active) tick(d, cx, cy, rad - 8, rad + 8, a + 3.1, 15, red ? 0xff421d40 : 0xff17394b); tick(d, cx, cy, rad - 8, rad + 8, a + 3.1, 9, c); }
            for (int i = 0; i <= 8; i++) { double a = 146 + i * 31; tick(d, cx, cy, 148, 158, a, 2, i >= 7 ? MAGENTA : MUTED); double q = Math.toRadians(a); center(d, Integer.toString(i), cx + (float) Math.cos(q) * 127, cy + (float) Math.sin(q) * 127 + 7, 21, WHITE, true); if (i < 8) tick(d, cx, cy, 152, 158, a + 15.5, 1, LINE); }
            String rpmTxt = fmt(rpm, "%.0f"); if ("—".equals(rpmTxt)) rpmTxt = "-"; segText(d, rpmTxt, cx, 310, .70f, WHITE, 0xff1d2330); center(d, "RPM", cx, 415, 23, CYAN, true); center(d, "× 1000", cx, 476, 17, MUTED, true);

            drawRange(d, t, Telemetry.RPM, cx, 522);
            renderSpeedBlock(d, t, now, 960, 212, CYAN, 0xff21263f);
            renderGearBadge(d, t, now, 960, 441, PURPLE, 0xff1c2231);

            txt(d, "02  /  ECU MANIFOLD PRESSURE", 1280, 160, 21, MUTED, true); Double boost = t.boost(now);
            String boostTxt = fmt(boost, "%+.1f"); if ("—".equals(boostTxt)) boostTxt = "-"; segText(d, boostTxt, 1561, 255, .82f, WHITE, 0xff252235); center(d, "PSI  /  RELATIVE", 1561, 360, 23, boost == null ? MUTED : boost >= 0 ? MAGENTA : CYAN, true);
            float bx = 1300, bw = 522, zero = bx + bw / 3, segment = bw / 30;
            for (int i = 0; i < 30; i++) { float x = bx + i * segment; float lo = -15 + i * 1.5f, hi = lo + 1.5f; boolean neg = i < 10; boolean lit = boost != null && (neg ? boost < hi : boost > lo); int c = neg ? CYAN : MAGENTA; d.rect(x, 392, segment - 4, 28, 0, neg ? DIM_CYAN : DIM_PINK); if (lit) { float frac = (float) Math.min(1, Math.max(0, neg ? (hi - boost) / 1.5 : (boost - lo) / 1.5)); float w = (segment - 4) * frac; d.rect(neg ? x + segment - 4 - w : x, 392, w, 28, 0, c); } }
            d.line(zero, 379, zero, 434, 3, WHITE); if (boost != null) { float end = bx + bw * (float) (Math.max(-15, Math.min(30, boost)) + 15) / 45; d.line(end, 384, end, 427, 3, WHITE); }
            for (int i = -15; i <= 30; i += 15) { float x = bx + bw * (i + 15) / 45; center(d, Integer.toString(i), x, 454, 20, MUTED, true); } txt(d, "VACUUM", 1300, 489, 18, CYAN, true); right(d, "BOOST", 1822, 489, 18, MAGENTA, true);

            drawRange(d, t, 0, 1561, 486);
            absolutePressures(d, t, now, 1561, 531);
            d.rect(40, 558, 1840, 124, 0, 0xff101023); path(d, LINE, 2, 40, 682, 40, 575, 57, 558, 1863, 558, 1880, 575, 1880, 682, 40, 682); d.line(57, 558, 594, 558, 3, CYAN); d.line(1326, 558, 1863, 558, 3, MAGENTA);
            float w = 1840 / 6f; int[] p = {Telemetry.COOL, Telemetry.IAT, Telemetry.THROTTLE, Telemetry.TIMING}; String[] labels = {"COOLANT", "INTAKE AIR", "THROTTLE", "IGN TIMING"}, units = {"°F", "°F", "%", "°"};
            for (int i = 0; i < 6; i++) { float x = 40 + i * w; if (i > 0) path(d, LINE, 2, x + 7, 571, x - 7, 668); if (i < 4) labelValueRail(d, x, w, labels[i], t.get(p[i], now), units[i], CYAN); else labelValueRail(d, x, w, i == 4 ? (limitedPower(t,now)?"ENGINE HP / LIMITED":"ENGINE HP / ECU EST.") : "WHEEL HP / ACCEL EST.", i == 4 ? t.engineHp(now) : t.wheelHp(now), "HP", MAGENTA); }
            txt(d, demo ? "SIMULATED  •  NOT VEHICLE DATA" : "READ ONLY  /  OBD", 40, 706, 16, demo ? AMBER : MUTED, true); right(d, "FRESH DATA ONLY  •  DASH = UNAVAILABLE", 1880, 706, 16, MUTED, false);
        }
    }

    static void renderTrack(Draw d, Telemetry t, long now, String status, boolean demo, String localTime) {
        synchronized (t) {
            for (int i = 0; i < 36; i++) d.rect(0, i * 20, 1920, 20, 0, blend(0xff060709, 0xff14161d, i / 35f));
            d.line(0, 98, 1920, 98, 2, 0xff2d2f38);
            d.line(0, 615, 1920, 615, 2, 0xff2d2f38);
            d.line(140, 126, 1780, 126, 2, 0xff23252d);
            d.line(140, 595, 1780, 595, 2, 0xff23252d);
            renderTopChrome(d, status, demo, RED, RED, localTime);

            txt(d, "RPM × 1000", 82, 160, 18, MUTED, true); txt(d, "REDLINE ZONE", 1640, 160, 18, MUTED, true);
            float x0 = 100, x1 = 1820, y = 185; Double rpm = t.get(Telemetry.RPM, now);
            for (int i = 0; i < 40; i++) {
                float x = x0 + i * (x1 - x0) / 40f, ww = (x1 - x0) / 40f - 8; boolean active = rpm != null && rpm > i * 200; boolean red = i >= 33;
                d.rect(x, y, ww, 38, 4, active ? (red ? RED : blend(CYAN, WHITE, .08f)) : (red ? 0xff3d1b20 : 0xff152331));
                if (i % 5 == 0) center(d, Integer.toString(i / 5), x + ww / 2, y + 66, 18, MUTED, true);
            }
            center(d, "8", x1 - 8, y + 66, 18, MUTED, true);
            String rpmTxt = fmt(rpm, "%.0f"); if ("—".equals(rpmTxt)) rpmTxt = "-";
            segText(d, rpmTxt, 260, 270, .65f, WHITE, 0xff1d1f26); txt(d, "RPM", 344, 366, 24, RED, true);
            drawRange(d, t, Telemetry.RPM, 260, 408);
            renderSpeedBlock(d, t, now, 965, 280, RED, 0xff26292e);
            renderGearBadge(d, t, now, 965, 491, RED, 0xff28262a);

            txt(d, "BOOST / VAC", 1538, 274, 18, MUTED, true); Double boost = t.boost(now);
            String boostTxt = fmt(boost, "%+.1f"); if ("—".equals(boostTxt)) boostTxt = "-"; segText(d, boostTxt, 1558, 305, .58f, WHITE, 0xff222428); center(d, "PSI", 1558, 390, 22, boost == null ? MUTED : boost >= 0 ? RED : CYAN, true);
            float by = 425; d.line(1385, by, 1735, by, 6, 0xff22252d); d.line(1502, by - 25, 1502, by + 23, 3, WHITE);
            for (int i = -15; i <= 30; i += 5) { float px = 1385 + (i + 15) / 45f * 350; d.line(px, by - 12, px, by + 12, 2, i == 0 ? WHITE : 0xff51555e); center(d, Integer.toString(i), px, by + 44, 18, MUTED, false); }
            if (boost != null) { float px = 1385 + (float) ((Math.max(-15, Math.min(30, boost)) + 15) / 45f * 350); int c = boost >= 0 ? RED : CYAN; if (boost != 0) d.line(1385 + 350f / 3, by, px, by, 8, c); d.line(px, by - 27, px, by + 23, 5, c); }

            drawRange(d, t, 0, 1558, 495);
            absolutePressures(d, t, now, 1558, 524);
            d.rect(70, 632, 1780, 56, 0, 0xff111317); path(d, 0xff35383f, 2, 70, 688, 70, 648, 86, 632, 1834, 632, 1850, 648, 1850, 688, 70, 688);
            String[] labels = {"COOL", "IAT", "THR", "IGN", limitedPower(t,now)?"EHP LIMITED":"EHP EST.", "WHP EST."}; Double[] vals = {t.get(Telemetry.COOL, now), t.get(Telemetry.IAT, now), t.get(Telemetry.THROTTLE, now), t.get(Telemetry.TIMING, now), t.engineHp(now), t.wheelHp(now)}; String[] units = {"°F", "°F", "%", "°", "HP", "HP"};
            for (int i = 0; i < 6; i++) { float xx = 88 + i * 292; txt(d, labels[i], xx, 662, 16, MUTED, true); center(d, fmt(vals[i], "%.0f"), xx + 110, 679, 28, WHITE, true); right(d, units[i], xx + 220, 679, 15, i < 4 ? CYAN : RED, true); }
            txt(d, demo ? "SIMULATED DATA" : "READ ONLY OBD", 76, 711, 15, demo ? AMBER : MUTED, true); right(d, "TRACK VIEW", 1840, 711, 15, RED, true);
        }
    }

    static void renderObsidian(Draw d, Telemetry t, long now, String status, boolean demo, String localTime) {
        synchronized (t) {
            for (int i = 0; i < 36; i++) d.rect(0, i * 20, 1920, 20, 0, blend(0xff050505, 0xff161616, i / 35f));
            d.rect(52, 124, 1816, 530, 0, 0xff0d0d0f);
            path(d, 0xff2d2d2f, 2, 52, 654, 52, 138, 66, 124, 1854, 124, 1868, 138, 1868, 654, 52, 654);
            renderTopChrome(d, status, demo, RED, RED, localTime);

            float lcx = 360, lcy = 385; txt(d, "ENGINE SPEED", 160, 174, 20, MUTED, true); arc(d, lcx, lcy, 176, 148, 392, 4, 0xff252528);
            Double rpm = t.get(Telemetry.RPM, now);
            for (int i = 0; i < 32; i++) { double a = 148 + i * 7.6; boolean active = rpm != null && rpm > i * 250; boolean red = i >= 26; tick(d, lcx, lcy, 150, 176, a, 10, active ? (red ? RED : 0xffd9dde2) : (red ? 0xff321719 : 0xff242528)); }
            for (int i = 0; i <= 8; i++) { double a = 148 + i * 30.5; tick(d, lcx, lcy, 138, 176, a, 2, i >= 7 ? RED : 0xff7d8086); double q = Math.toRadians(a); center(d, Integer.toString(i), lcx + (float) Math.cos(q) * 112, lcy + (float) Math.sin(q) * 112 + 6, 19, WHITE, true); }
            String rpmTxt = fmt(rpm, "%.0f"); if ("—".equals(rpmTxt)) rpmTxt = "-"; segText(d, rpmTxt, lcx, 347, .63f, WHITE, 0xff202022); center(d, "RPM", lcx, 430, 22, RED, true);

            drawRange(d, t, Telemetry.RPM, lcx, 469);
            renderSpeedBlock(d, t, now, 960, 200, WHITE, 0xff262628);
            renderGearBadge(d, t, now, 960, 434, RED, 0xff262628);
            center(d, (limitedPower(t,now)?"ENGINE HP / LIMITED   ":"ENGINE HP / ECU EST.   ") + fmt(t.engineHp(now), "%.0f"), 960, 537, 22, WHITE, true);

            float rcx = 1560, rcy = 385; txt(d, "BOOST / VACUUM", 1338, 174, 20, MUTED, true); arc(d, rcx, rcy, 176, 148, 392, 4, 0xff252528);
            Double boost = t.boost(now);
            for (int i = 0; i < 24; i++) { double a = 148 + i * 10.17; float lo = -15 + i * (45f / 24f); boolean negative = i < 8; boolean lit = boost != null && (negative ? boost < lo + 45f / 24f : boost > lo); int c = negative ? CYAN : RED; tick(d, rcx, rcy, 148, 176, a, 10, lit ? c : (negative ? 0xff16242c : 0xff29191a)); }
            for (int i = -15; i <= 30; i += 15) { double a = 148 + (i + 15) / 45.0 * 244; tick(d, rcx, rcy, 138, 176, a, 2, 0xff7d8086); double q = Math.toRadians(a); center(d, Integer.toString(i), rcx + (float) Math.cos(q) * 114, rcy + (float) Math.sin(q) * 114 + 6, 18, WHITE, true); }
            String boostTxt = fmt(boost, "%+.1f"); if ("—".equals(boostTxt)) boostTxt = "-"; segText(d, boostTxt, rcx, 347, .63f, WHITE, 0xff202022); center(d, "PSI", rcx, 430, 22, boost == null ? MUTED : boost >= 0 ? RED : CYAN, true);

            drawRange(d, t, 0, rcx, 469);
            absolutePressures(d, t, now, 1560, 506);
            d.line(140, 555, 1780, 555, 2, 0xff2d2d30);
            String[] labels = {"COOLANT", "INTAKE AIR", "THROTTLE", "IGNITION", "WHEEL HP / ACCEL EST."}; Double[] vals = {t.get(Telemetry.COOL, now), t.get(Telemetry.IAT, now), t.get(Telemetry.THROTTLE, now), t.get(Telemetry.TIMING, now), t.wheelHp(now)}; String[] units = {"°F", "°F", "%", "°", "HP"};
            for (int i = 0; i < 5; i++) { float x = 170 + i * 330; txt(d, labels[i], x, 585, 17, MUTED, true); txt(d, fmt(vals[i], "%.0f"), x, 636, 38, WHITE, true); right(d, units[i], x + 230, 636, 18, i < 4 ? GREEN : RED, true); }
            txt(d, demo ? "SIMULATED DATA" : "READ ONLY / OBD", 74, 711, 15, demo ? AMBER : MUTED, true); right(d, "DASH = UNAVAILABLE", 1844, 711, 15, RED, true);
        }
    }
}
