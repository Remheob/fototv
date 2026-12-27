package de.fototv;

import android.content.SharedPreferences;

/** Einstellungen der Diashow. Jede Einstellung ist eine Liste fester Stufen. */
final class Settings {
    static final int SECONDS = 0, EFFECT = 1, EFFECT_TIME = 2, ORDER = 3, SIZE = 4, REPEAT = 5, CAPTION = 6, SOUND = 7, FRAME = 8;

    static final int EFFECT_NONE = 0, EFFECT_FADE = 1, EFFECT_SLIDE = 2, EFFECT_BLACK = 3;
    static final int ORDER_OLD = 0, ORDER_NEW = 1, ORDER_NAME = 2, ORDER_RANDOM = 3;
    static final int CAPTION_ALL = 0, CAPTION_OFF = 2;
    static final int FRAME_STORED = 0, FRAME_STICK = 1, FRAME_OFF = 2;

    static final String[] TITLES = {
        "Anzeigedauer", "Übergang", "Dauer des Übergangs", "Reihenfolge", "Bildgröße", "Wiederholen",
        "Datum und Ort", "Ton bei Videos", "Bilderrahmen"};
    static final String[][] LABELS = {
        {"3 Sekunden", "5 Sekunden", "8 Sekunden", "10 Sekunden", "15 Sekunden", "30 Sekunden", "1 Minute", "5 Minuten"},
        {"Keiner", "Überblenden", "Schieben", "Über Schwarz"},
        {"0,5 Sekunden", "1 Sekunde", "2 Sekunden", "3 Sekunden", "5 Sekunden"},
        {"Datum, älteste zuerst", "Datum, neueste zuerst", "Dateiname", "Zufällig"},
        {"Ganzes Foto", "Bildschirm füllen"},
        {"An", "Aus"},
        {"An", "Nur Datum", "Aus"},
        {"An", "Aus"},
        {"Fotos auf dem Fernseher", "Auch vom USB-Stick", "Aus"}};
    private static final String[] KEYS = {"seconds", "effect", "effectTime", "order", "size", "repeat", "caption", "sound", "frame"};
    private static final int[] DEFAULTS = {2, 1, 1, 0, 0, 0, 0, 0, 0};
    private static final int[] SLIDE_MS = {3000, 5000, 8000, 10000, 15000, 30000, 60000, 300000};
    private static final int[] EFFECT_MS = {500, 1000, 2000, 3000, 5000};

    private final SharedPreferences prefs;

    Settings(SharedPreferences prefs) { this.prefs = prefs; }

    int get(int what) {
        int v = prefs.getInt(KEYS[what], DEFAULTS[what]);
        return v >= 0 && v < LABELS[what].length ? v : DEFAULTS[what];
    }

    String label(int what) { return LABELS[what][get(what)]; }

    void change(int what, int by) {
        int n = LABELS[what].length;
        prefs.edit().putInt(KEYS[what], (get(what) + by + n) % n).apply();
    }

    int slideMs() { return SLIDE_MS[get(SECONDS)]; }
    int effectMs() { return get(EFFECT) == EFFECT_NONE ? 0 : EFFECT_MS[get(EFFECT_TIME)]; }
    boolean fill() { return get(SIZE) == 1; }
    boolean sound() { return get(SOUND) == 0; }
    boolean repeat() { return get(REPEAT) == 0; }
}
