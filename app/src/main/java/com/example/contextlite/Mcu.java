/*
 * Copyright 2021-2023 Google LLC (original material-color-utilities)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * MODIFIED: this file is a condensed Java port of
 * https://github.com/material-foundation/material-color-utilities
 * merged into a single class, limited to the TonalSpot and Neutral schemes, with simplified
 * gamut mapping (chroma is reduced until the color fits sRGB). See THIRD_PARTY_NOTICES.md.
 */
package com.example.contextlite;

import java.util.Arrays;

/**
 * Compact Java port of Google's material-color-utilities: the CAM16 / HCT color space, tonal
 * palettes, the TonalSpot and Neutral schemes, and the dynamic-color tone solver with contrast
 * levels (0.0 = standard, 1.0 = high contrast).
 */
public final class Mcu {
    private Mcu() {}

    public static final int STYLE_TONAL_SPOT = 0;
    public static final int STYLE_NEUTRAL = 1;

    // Role ids = indexes into the array returned by scheme().
    public static final int PRIMARY = 0;
    public static final int ON_PRIMARY = 1;
    public static final int PRIMARY_CONTAINER = 2;
    public static final int ON_PRIMARY_CONTAINER = 3;
    public static final int INVERSE_PRIMARY = 4;
    public static final int SECONDARY = 5;
    public static final int ON_SECONDARY = 6;
    public static final int SECONDARY_CONTAINER = 7;
    public static final int ON_SECONDARY_CONTAINER = 8;
    public static final int TERTIARY = 9;
    public static final int ON_TERTIARY = 10;
    public static final int TERTIARY_CONTAINER = 11;
    public static final int ON_TERTIARY_CONTAINER = 12;
    public static final int BACKGROUND = 13;
    public static final int ON_BACKGROUND = 14;
    public static final int SURFACE = 15;
    public static final int ON_SURFACE = 16;
    public static final int SURFACE_VARIANT = 17;
    public static final int ON_SURFACE_VARIANT = 18;
    public static final int INVERSE_SURFACE = 19;
    public static final int INVERSE_ON_SURFACE = 20;
    public static final int OUTLINE = 21;
    public static final int OUTLINE_VARIANT = 22;
    public static final int SCRIM = 23;
    public static final int SURFACE_DIM = 24;
    public static final int SURFACE_BRIGHT = 25;
    public static final int SURFACE_CONTAINER_LOWEST = 26;
    public static final int SURFACE_CONTAINER_LOW = 27;
    public static final int SURFACE_CONTAINER = 28;
    public static final int SURFACE_CONTAINER_HIGH = 29;
    public static final int SURFACE_CONTAINER_HIGHEST = 30;
    public static final int ERROR = 31;
    public static final int ON_ERROR = 32;
    public static final int ERROR_CONTAINER = 33;
    public static final int ON_ERROR_CONTAINER = 34;
    public static final int ROLE_COUNT = 35;

    // ------------------------------------------------------------------------------------
    // Color math
    // ------------------------------------------------------------------------------------

    private static final double[][] SRGB_TO_XYZ = {
        {0.41233895, 0.35762064, 0.18051042},
        {0.2126, 0.7152, 0.0722},
        {0.01932141, 0.11916382, 0.95034478},
    };
    private static final double[][] XYZ_TO_CAM16RGB = {
        {0.401288, 0.650173, -0.051461},
        {-0.250268, 1.204414, 0.045854},
        {-0.002079, 0.048952, 0.953127},
    };
    private static final double[][] XYZ_TO_SRGB = invert(SRGB_TO_XYZ);
    private static final double[][] CAM16RGB_TO_XYZ = invert(XYZ_TO_CAM16RGB);

    private static double[][] invert(double[][] m) {
        double a = m[0][0], b = m[0][1], c = m[0][2];
        double d = m[1][0], e = m[1][1], f = m[1][2];
        double g = m[2][0], h = m[2][1], i = m[2][2];
        double det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g);
        return new double[][] {
            {(e * i - f * h) / det, (c * h - b * i) / det, (b * f - c * e) / det},
            {(f * g - d * i) / det, (a * i - c * g) / det, (c * d - a * f) / det},
            {(d * h - e * g) / det, (b * g - a * h) / det, (a * e - b * d) / det},
        };
    }

    private static double[] mul(double[][] m, double x, double y, double z) {
        return new double[] {
            m[0][0] * x + m[0][1] * y + m[0][2] * z,
            m[1][0] * x + m[1][1] * y + m[1][2] * z,
            m[2][0] * x + m[2][1] * y + m[2][2] * z,
        };
    }

    private static double labF(double t) {
        double e = 216.0 / 24389.0;
        double kappa = 24389.0 / 27.0;
        return t > e ? Math.cbrt(t) : (kappa * t + 16.0) / 116.0;
    }

    private static double labInvf(double ft) {
        double e = 216.0 / 24389.0;
        double kappa = 24389.0 / 27.0;
        double ft3 = ft * ft * ft;
        return ft3 > e ? ft3 : (116.0 * ft - 16.0) / kappa;
    }

    private static double yFromLstar(double lstar) {
        return 100.0 * labInvf((lstar + 16.0) / 116.0);
    }

    private static double lstarFromY(double y) {
        return labF(y / 100.0) * 116.0 - 16.0;
    }

    private static double linearized(int component) {
        double n = component / 255.0;
        return n <= 0.040449936 ? n / 12.92 * 100.0 : Math.pow((n + 0.055) / 1.055, 2.4) * 100.0;
    }

    private static int delinearized(double component) {
        double n = component / 100.0;
        double d = n <= 0.0031308 ? n * 12.92 : 1.055 * Math.pow(n, 1.0 / 2.4) - 0.055;
        long v = Math.round(d * 255.0);
        return (int) Math.max(0, Math.min(255, v));
    }

    private static int argbFromLinrgb(double[] lin) {
        int r = delinearized(lin[0]);
        int g = delinearized(lin[1]);
        int b = delinearized(lin[2]);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static int argbFromLstar(double lstar) {
        int c = delinearized(yFromLstar(lstar));
        return 0xFF000000 | (c << 16) | (c << 8) | c;
    }

    private static double sanitizeDegrees(double d) {
        double r = d % 360.0;
        return r < 0 ? r + 360.0 : r;
    }

    private static double lerp(double a, double b, double t) {
        return (1.0 - t) * a + t * b;
    }

    // ------------------------------------------------------------------------------------
    // CAM16 viewing conditions (the library's default)
    // ------------------------------------------------------------------------------------

    private static final class VC {
        static final double N;
        static final double AW;
        static final double NBB;
        static final double NCB;
        static final double C;
        static final double NC;
        static final double FL;
        static final double Z;
        static final double[] RGB_D = new double[3];

        static {
            double[] white = {95.047, 100.0, 108.883};
            double adaptingLuminance = 200.0 / Math.PI * yFromLstar(50.0) / 100.0;
            double backgroundLstar = 50.0;
            double surround = 2.0;
            double[] rgbW = mul(XYZ_TO_CAM16RGB, white[0], white[1], white[2]);
            double f = 0.8 + (surround / 10.0);
            double c = f >= 0.9 ? lerp(0.59, 0.69, (f - 0.9) * 10.0) : lerp(0.525, 0.59, (f - 0.8) * 10.0);
            double d = f * (1.0 - ((1.0 / 3.6) * Math.exp((-adaptingLuminance - 42.0) / 92.0)));
            d = d > 1.0 ? 1.0 : (d < 0.0 ? 0.0 : d);
            double nc = f;
            for (int i = 0; i < 3; i++) {
                RGB_D[i] = d * (100.0 / rgbW[i]) + 1.0 - d;
            }
            double k = 1.0 / (5.0 * adaptingLuminance + 1.0);
            double k4 = k * k * k * k;
            double k4F = 1.0 - k4;
            double fl = (k4 * adaptingLuminance) + (0.1 * k4F * k4F * Math.cbrt(5.0 * adaptingLuminance));
            double n = yFromLstar(backgroundLstar) / white[1];
            double z = 1.48 + Math.sqrt(n);
            double nbb = 0.725 / Math.pow(n, 0.2);
            double[] rgbA = new double[3];
            for (int i = 0; i < 3; i++) {
                double factor = Math.pow(fl * RGB_D[i] * rgbW[i] / 100.0, 0.42);
                rgbA[i] = (400.0 * factor) / (factor + 27.13);
            }
            double aw = ((40.0 * rgbA[0]) + (20.0 * rgbA[1]) + rgbA[2]) / 20.0 * nbb;
            N = n;
            AW = aw;
            NBB = nbb;
            NCB = nbb;
            C = c;
            NC = nc;
            FL = fl;
            Z = z;
        }
    }

    /** CAM16 hue (degrees) of an ARGB color. */
    static double hueOf(int argb) {
        double rL = linearized((argb >> 16) & 0xFF);
        double gL = linearized((argb >> 8) & 0xFF);
        double bL = linearized(argb & 0xFF);
        double[] xyz = mul(SRGB_TO_XYZ, rL, gL, bL);
        double[] cone = mul(XYZ_TO_CAM16RGB, xyz[0], xyz[1], xyz[2]);
        double[] a = new double[3];
        for (int i = 0; i < 3; i++) {
            double disc = VC.RGB_D[i] * cone[i];
            double af = Math.pow(VC.FL * Math.abs(disc) / 100.0, 0.42);
            a[i] = Math.signum(disc) * 400.0 * af / (af + 27.13);
        }
        double redGreen = (11.0 * a[0] + -12.0 * a[1] + a[2]) / 11.0;
        double yellowBlue = (a[0] + a[1] - 2.0 * a[2]) / 9.0;
        double deg = Math.toDegrees(Math.atan2(yellowBlue, redGreen));
        return deg < 0 ? deg + 360.0 : (deg >= 360.0 ? deg - 360.0 : deg);
    }

    private static double inverseAdapt(double adapted) {
        double abs = Math.abs(adapted);
        double base = Math.max(0.0, (27.13 * abs) / (400.0 - abs));
        return Math.signum(adapted) * (100.0 / VC.FL) * Math.pow(base, 1.0 / 0.42);
    }

    /** Solves (hue, chroma, tone) to sRGB; returns 0 when that color is outside the sRGB gamut. */
    private static int solveExact(double hueRad, double chroma, double y) {
        double j = Math.sqrt(y) * 11.0;
        double tInner = 1.0 / Math.pow(1.64 - Math.pow(0.29, VC.N), 0.73);
        double eHue = 0.25 * (Math.cos(hueRad + 2.0) + 3.8);
        double p1 = eHue * (50000.0 / 13.0) * VC.NC * VC.NCB;
        double hSin = Math.sin(hueRad);
        double hCos = Math.cos(hueRad);
        for (int round = 0; round < 5; round++) {
            double jn = j / 100.0;
            double alpha = (chroma == 0.0 || j == 0.0) ? 0.0 : chroma / Math.sqrt(jn);
            double t = Math.pow(alpha * tInner, 1.0 / 0.9);
            double ac = VC.AW * Math.pow(jn, 1.0 / VC.C / VC.Z);
            double p2 = ac / VC.NBB;
            double gamma = 23.0 * (p2 + 0.305) * t / (23.0 * p1 + 11.0 * t * hCos + 108.0 * t * hSin);
            double a = gamma * hCos;
            double b = gamma * hSin;
            double rA = (460.0 * p2 + 451.0 * a + 288.0 * b) / 1403.0;
            double gA = (460.0 * p2 - 891.0 * a - 261.0 * b) / 1403.0;
            double bA = (460.0 * p2 - 220.0 * a - 6300.0 * b) / 1403.0;
            double rF = inverseAdapt(rA) / VC.RGB_D[0];
            double gF = inverseAdapt(gA) / VC.RGB_D[1];
            double bF = inverseAdapt(bA) / VC.RGB_D[2];
            double[] xyz = mul(CAM16RGB_TO_XYZ, rF, gF, bF);
            double[] lin = mul(XYZ_TO_SRGB, xyz[0], xyz[1], xyz[2]);
            if (lin[0] < 0 || lin[1] < 0 || lin[2] < 0) return 0;
            double fnj = 0.2126 * lin[0] + 0.7152 * lin[1] + 0.0722 * lin[2];
            if (fnj <= 0) return 0;
            if (round == 4 || Math.abs(fnj - y) < 0.002) {
                if (lin[0] > 100.01 || lin[1] > 100.01 || lin[2] > 100.01) return 0;
                return argbFromLinrgb(lin);
            }
            j = j - (fnj - y) * j / (2 * fnj);
        }
        return 0;
    }

    /** HCT (hue, chroma, tone) to ARGB. Out-of-gamut requests keep hue and tone and lose chroma. */
    static int hctToArgb(double hue, double chroma, double tone) {
        if (chroma < 0.0001 || tone < 0.0001 || tone > 99.9999) return argbFromLstar(tone);
        double hueRad = Math.toRadians(sanitizeDegrees(hue));
        double y = yFromLstar(tone);
        int exact = solveExact(hueRad, chroma, y);
        if (exact != 0) return exact;
        double lo = 0.0;
        double hi = chroma;
        int best = 0;
        for (int i = 0; i < 28; i++) {
            double mid = (lo + hi) / 2.0;
            int r = solveExact(hueRad, mid, y);
            if (r != 0) {
                best = r;
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return best != 0 ? best : argbFromLstar(tone);
    }

    // ------------------------------------------------------------------------------------
    // Contrast
    // ------------------------------------------------------------------------------------

    private static double ratioOfYs(double y1, double y2) {
        double lighter = Math.max(y1, y2);
        double darker = Math.min(y1, y2);
        return (lighter + 5.0) / (darker + 5.0);
    }

    private static double ratioOfTones(double t1, double t2) {
        return ratioOfYs(yFromLstar(t1), yFromLstar(t2));
    }

    private static double lighter(double tone, double ratio) {
        if (tone < 0.0 || tone > 100.0) return -1.0;
        double darkY = yFromLstar(tone);
        double lightY = ratio * (darkY + 5.0) - 5.0;
        if (lightY < 0.0 || lightY > 100.0) return -1.0;
        double real = ratioOfYs(lightY, darkY);
        double delta = Math.abs(real - ratio);
        if (real < ratio && delta > 0.04) return -1.0;
        double v = lstarFromY(lightY) + 0.4;
        if (v < 0 || v > 100) return -1.0;
        return v;
    }

    private static double darker(double tone, double ratio) {
        if (tone < 0.0 || tone > 100.0) return -1.0;
        double lightY = yFromLstar(tone);
        double darkY = ((lightY + 5.0) / ratio) - 5.0;
        if (darkY < 0.0 || darkY > 100.0) return -1.0;
        double real = ratioOfYs(lightY, darkY);
        double delta = Math.abs(real - ratio);
        if (real < ratio && delta > 0.04) return -1.0;
        double v = lstarFromY(darkY) - 0.4;
        if (v < 0 || v > 100) return -1.0;
        return v;
    }

    private static double lighterUnsafe(double tone, double ratio) {
        double v = lighter(tone, ratio);
        return v < 0.0 ? 100.0 : v;
    }

    private static double darkerUnsafe(double tone, double ratio) {
        double v = darker(tone, ratio);
        return v < 0.0 ? 0.0 : v;
    }

    private static double foregroundTone(double bgTone, double ratio) {
        double lighterTone = lighterUnsafe(bgTone, ratio);
        double darkerTone = darkerUnsafe(bgTone, ratio);
        double lighterRatio = ratioOfTones(lighterTone, bgTone);
        double darkerRatio = ratioOfTones(darkerTone, bgTone);
        boolean preferLighter = Math.round(bgTone) < 60.0;
        if (preferLighter) {
            boolean negligible = Math.abs(lighterRatio - darkerRatio) < 0.1
                && lighterRatio < ratio && darkerRatio < ratio;
            return (lighterRatio >= ratio || lighterRatio >= darkerRatio || negligible) ? lighterTone : darkerTone;
        } else {
            return (darkerRatio >= ratio || darkerRatio >= lighterRatio) ? darkerTone : lighterTone;
        }
    }

    /** Contrast curve {low, normal, medium, high} sampled at a contrast level in [-1, 1]. */
    private static double curveGet(double[] c, double level) {
        if (level <= -1.0) return c[0];
        if (level < 0.0) return lerp(c[0], c[1], (level + 1.0) / 1.0);
        if (level < 0.5) return lerp(c[1], c[2], level / 0.5);
        if (level < 1.0) return lerp(c[2], c[3], (level - 0.5) / 0.5);
        return c[3];
    }

    // ------------------------------------------------------------------------------------
    // Role table (which palette, what it must contrast against, tone pairs)
    // ------------------------------------------------------------------------------------

    private static final int BG_HIGHEST = -2; // the brightest/dimmest surface, depending on mode
    private static final int[] PALETTE = new int[ROLE_COUNT]; // 0 primary 1 secondary 2 tertiary 3 neutral 4 neutralVariant 5 error
    private static final int[] BG = new int[ROLE_COUNT];
    private static final int[] PAIR = new int[ROLE_COUNT];
    private static final boolean[] IS_BG = new boolean[ROLE_COUNT];
    private static final double[][] CURVE = new double[ROLE_COUNT][];

    private static void def(int id, int palette, int bg, double[] curve, int pair, boolean isBackground) {
        PALETTE[id] = palette;
        BG[id] = bg;
        CURVE[id] = curve;
        PAIR[id] = pair;
        IS_BG[id] = isBackground;
    }

    static {
        Arrays.fill(BG, -1);
        Arrays.fill(PAIR, -1);
        double[] accent = {3, 4.5, 7, 7};
        double[] onAccent = {4.5, 7, 11, 21};
        double[] container = {1, 1, 3, 4.5};
        double[] onContainer = {3, 4.5, 7, 11};
        int[][] accents = {
            {PRIMARY, ON_PRIMARY, PRIMARY_CONTAINER, ON_PRIMARY_CONTAINER, 0},
            {SECONDARY, ON_SECONDARY, SECONDARY_CONTAINER, ON_SECONDARY_CONTAINER, 1},
            {TERTIARY, ON_TERTIARY, TERTIARY_CONTAINER, ON_TERTIARY_CONTAINER, 2},
            {ERROR, ON_ERROR, ERROR_CONTAINER, ON_ERROR_CONTAINER, 5},
        };
        for (int[] a : accents) {
            def(a[0], a[4], BG_HIGHEST, accent, a[2], true);
            def(a[1], a[4], a[0], onAccent, -1, false);
            def(a[2], a[4], BG_HIGHEST, container, a[0], true);
            def(a[3], a[4], a[2], onContainer, -1, false);
        }
        def(INVERSE_PRIMARY, 0, INVERSE_SURFACE, accent, -1, false);
        def(BACKGROUND, 3, -1, null, -1, true);
        def(ON_BACKGROUND, 3, BACKGROUND, new double[] {3, 3, 4.5, 7}, -1, false);
        def(SURFACE, 3, -1, null, -1, true);
        def(ON_SURFACE, 3, BG_HIGHEST, new double[] {4.5, 7, 11, 21}, -1, false);
        def(SURFACE_VARIANT, 4, -1, null, -1, true);
        def(ON_SURFACE_VARIANT, 4, BG_HIGHEST, new double[] {3, 4.5, 7, 11}, -1, false);
        def(INVERSE_SURFACE, 3, -1, null, -1, false);
        def(INVERSE_ON_SURFACE, 3, INVERSE_SURFACE, onAccent, -1, false);
        def(OUTLINE, 4, BG_HIGHEST, new double[] {1.5, 3, 4.5, 7}, -1, false);
        def(OUTLINE_VARIANT, 4, BG_HIGHEST, new double[] {1, 1, 3, 4.5}, -1, false);
        def(SCRIM, 3, -1, null, -1, false);
        int[] surfaces = {
            SURFACE_DIM, SURFACE_BRIGHT, SURFACE_CONTAINER_LOWEST, SURFACE_CONTAINER_LOW,
            SURFACE_CONTAINER, SURFACE_CONTAINER_HIGH, SURFACE_CONTAINER_HIGHEST,
        };
        for (int s : surfaces) def(s, 3, -1, null, -1, true);
    }

    private static boolean isContainer(int id) {
        return id == PRIMARY_CONTAINER || id == SECONDARY_CONTAINER
            || id == TERTIARY_CONTAINER || id == ERROR_CONTAINER;
    }

    // ------------------------------------------------------------------------------------
    // Scheme generation
    // ------------------------------------------------------------------------------------

    private static final class Ctx {
        final boolean dark;
        final double level;
        final double[][] pal; // {hue, chroma} per palette
        final double[] tones = new double[ROLE_COUNT];

        Ctx(double hue, int style, boolean dark, double level) {
            this.dark = dark;
            this.level = level;
            Arrays.fill(tones, Double.NaN);
            if (style == STYLE_NEUTRAL) {
                pal = new double[][] {
                    {hue, 12.0}, {hue, 8.0}, {hue, 16.0}, {hue, 2.0}, {hue, 2.0}, {25.0, 84.0},
                };
            } else {
                pal = new double[][] {
                    {hue, 36.0}, {hue, 16.0}, {sanitizeDegrees(hue + 60.0), 24.0},
                    {hue, 6.0}, {hue, 8.0}, {25.0, 84.0},
                };
            }
        }

        int argb(int id) {
            double[] p = pal[PALETTE[id]];
            double tone = Math.max(0.0, Math.min(100.0, tone(id)));
            return hctToArgb(p[0], p[1], tone);
        }

        private int resolveBg(int bg) {
            return bg == BG_HIGHEST ? (dark ? SURFACE_BRIGHT : SURFACE_DIM) : bg;
        }

        private double base(int id) {
            switch (id) {
                case PRIMARY: case SECONDARY: case TERTIARY: case ERROR:
                    return dark ? 80 : 40;
                case ON_PRIMARY: case ON_SECONDARY: case ON_TERTIARY: case ON_ERROR:
                    return dark ? 20 : 100;
                case PRIMARY_CONTAINER: case SECONDARY_CONTAINER: case TERTIARY_CONTAINER: case ERROR_CONTAINER:
                    return dark ? 30 : 90;
                case ON_PRIMARY_CONTAINER: case ON_SECONDARY_CONTAINER:
                case ON_TERTIARY_CONTAINER: case ON_ERROR_CONTAINER:
                    return dark ? 90 : 30;
                case INVERSE_PRIMARY: return dark ? 40 : 80;
                case BACKGROUND: case SURFACE: return dark ? 6 : 98;
                case ON_BACKGROUND: case ON_SURFACE: return dark ? 90 : 10;
                case SURFACE_VARIANT: return dark ? 30 : 90;
                case ON_SURFACE_VARIANT: return dark ? 80 : 30;
                case INVERSE_SURFACE: return dark ? 90 : 20;
                case INVERSE_ON_SURFACE: return dark ? 20 : 95;
                case OUTLINE: return dark ? 60 : 50;
                case OUTLINE_VARIANT: return dark ? 30 : 80;
                case SCRIM: return 0;
                case SURFACE_DIM:
                    return dark ? 6 : curveGet(new double[] {87, 87, 80, 75}, level);
                case SURFACE_BRIGHT:
                    return dark ? curveGet(new double[] {24, 24, 29, 34}, level) : 98;
                case SURFACE_CONTAINER_LOWEST:
                    return dark ? curveGet(new double[] {4, 4, 2, 0}, level) : 100;
                case SURFACE_CONTAINER_LOW:
                    return dark ? curveGet(new double[] {10, 10, 11, 12}, level)
                        : curveGet(new double[] {96, 96, 96, 95}, level);
                case SURFACE_CONTAINER:
                    return dark ? curveGet(new double[] {12, 12, 16, 20}, level)
                        : curveGet(new double[] {94, 94, 92, 90}, level);
                case SURFACE_CONTAINER_HIGH:
                    return dark ? curveGet(new double[] {17, 17, 21, 25}, level)
                        : curveGet(new double[] {92, 92, 88, 85}, level);
                case SURFACE_CONTAINER_HIGHEST:
                    return dark ? curveGet(new double[] {22, 22, 26, 30}, level)
                        : curveGet(new double[] {90, 90, 84, 80}, level);
                default:
                    return 50;
            }
        }

        double tone(int id) {
            if (Double.isNaN(tones[id])) tones[id] = solve(id);
            return tones[id];
        }

        private double solve(int id) {
            boolean decreasing = level < 0;

            if (PAIR[id] >= 0) {
                int nearer = isContainer(id) ? id : PAIR[id];
                int farther = nearer == id ? PAIR[id] : id;
                boolean amNearer = id == nearer;
                double delta = 10.0;
                double expansionDir = dark ? 1 : -1;
                double bgTone = tone(resolveBg(BG[id]));

                double nContrast = curveGet(CURVE[nearer], level);
                double fContrast = curveGet(CURVE[farther], level);

                double nInitial = base(nearer);
                double nTone = ratioOfTones(bgTone, nInitial) >= nContrast
                    ? nInitial : foregroundTone(bgTone, nContrast);
                double fInitial = base(farther);
                double fTone = ratioOfTones(bgTone, fInitial) >= fContrast
                    ? fInitial : foregroundTone(bgTone, fContrast);

                if (decreasing) {
                    nTone = foregroundTone(bgTone, nContrast);
                    fTone = foregroundTone(bgTone, fContrast);
                }

                if ((fTone - nTone) * expansionDir >= delta) {
                    // already far enough apart
                } else {
                    fTone = Math.max(0.0, Math.min(100.0, nTone + delta * expansionDir));
                    if ((fTone - nTone) * expansionDir >= delta) {
                        // fixed by moving the farther one
                    } else {
                        nTone = Math.max(0.0, Math.min(100.0, fTone - delta * expansionDir));
                    }
                }

                // Avoid the awkward 50-59 tone zone.
                if (50 <= nTone && nTone < 60) {
                    if (expansionDir > 0) {
                        nTone = 60;
                        fTone = Math.max(fTone, nTone + delta * expansionDir);
                    } else {
                        nTone = 49;
                        fTone = Math.min(fTone, nTone + delta * expansionDir);
                    }
                } else if (50 <= fTone && fTone < 60) {
                    fTone = expansionDir > 0 ? 60 : 49;
                }
                return amNearer ? nTone : fTone;
            }

            double answer = base(id);
            if (BG[id] == -1 || CURVE[id] == null) return answer;
            double bgTone = tone(resolveBg(BG[id]));
            double desired = curveGet(CURVE[id], level);
            if (ratioOfTones(bgTone, answer) < desired) {
                answer = foregroundTone(bgTone, desired);
            }
            if (decreasing) answer = foregroundTone(bgTone, desired);
            if (IS_BG[id] && 50 <= answer && answer < 60) {
                answer = ratioOfTones(49, bgTone) >= desired ? 49 : 60;
            }
            return answer;
        }
    }

    // ------------------------------------------------------------------------------------
    // Public API
    // ------------------------------------------------------------------------------------

    /** All color roles (see the role ids above) as ARGB ints. contrast: 0.0 standard, 1.0 high. */
    public static int[] scheme(int seedArgb, int style, boolean dark, double contrast) {
        Ctx ctx = new Ctx(hueOf(seedArgb), style, dark, contrast);
        int[] out = new int[ROLE_COUNT];
        for (int id = 0; id < ROLE_COUNT; id++) out[id] = ctx.argb(id);
        return out;
    }

    /** The primary color of a palette as shown in a picker (tone 80 in dark, 40 in light). */
    public static int swatch(int seedArgb, int style, boolean dark) {
        double hue = hueOf(seedArgb);
        double chroma = style == STYLE_NEUTRAL ? 12.0 : 36.0;
        return hctToArgb(hue, chroma, dark ? 80.0 : 40.0);
    }
}
