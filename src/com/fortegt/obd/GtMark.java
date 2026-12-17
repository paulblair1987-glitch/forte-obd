package com.fortegt.obd;

/** Shared vector for the connected grille emblem. Width includes the pink rim. */
final class GtMark {
    private GtMark() {}
    static final float WIDTH=1248, HEIGHT=208;
    interface Outline {
        void move(float x,float y);
        void line(float x,float y);
        void curve(float a,float b,float c,float d,float x,float y);
        void close();
    }

    // The upper bar belongs to both letters. The cutouts are open to the background.
    static void trace(Outline p) {
        p.move(161,13);
        p.line(1216,13);
        p.curve(1249,13,1241,43,1199,43);
        p.line(937,43);
        p.curve(931,43,928,44,924,51);
        p.line(898,92);
        p.curve(882,117,860,129,824,129);
        p.line(700,129);
        p.curve(683,129,678,123,686,108);
        p.line(717,46);
        p.line(248,46);
        p.curve(205,46,182,96,222,96);
        p.line(604,96);
        p.curve(627,96,632,112,610,121);
        p.line(438,190);
        p.curve(419,197,400,196,351,196);
        p.curve(345,196,343,192,346,186);
        p.line(360,156);
        p.curve(366,142,360,134,346,134);
        p.line(108,134);
        p.curve(45,134,13,124,13,88);
        p.curve(13,47,68,13,161,13);
        p.close();
    }

    // Face and rim share the same light direction across mobile, radio and launcher.
    static final float[] LIGHT={0,.18f,.32f,.48f,.54f,.73f,1};
    static final int[] FACE={0xff141518,0xff28292b,0xff38393b,0xff27282a,0xff1e1e20,0xff19191b,0xff242426};
    static final int[] RED={0xffa52159,0xfff34489,0xffc62665,0xffff4d92,0xffbe2059,0xffed337a,0xff821339};
    static final int[] SHINE={0x55ff88b4,0xaaffbdd5,0x33ff9fb1,0x9affc0cc,0x44ff83a2,0xaaffc4d0,0x44ff74a8};
    static final int[] INK={0xff510f2b,0xff08090c,0,0,0x66ff78ae};
    static final float[] STROKE={23,22,16,4,3};
    static final float[] OFFSET={1.4f,2.8f,0,-3.5f,5.1f};
}
