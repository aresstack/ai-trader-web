package com.aresstack.aitrader.analysis.sound.orchestra;

import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.sound.Tonality;

/** Which way something points; NONE where it points nowhere or cannot be told. */
public enum Direction {
    UP, DOWN, NONE;

    public static Direction of(PatternDirection direction) {
        return direction == PatternDirection.BULLISH ? UP : direction == PatternDirection.BEARISH ? DOWN : NONE;
    }

    public static Direction of(Tonality tonality) {
        return tonality == Tonality.MAJOR ? UP : tonality == Tonality.MINOR ? DOWN : NONE;
    }

    /** By a figure with a dead zone around zero. */
    public static Direction of(double value, double deadZone) {
        return value > deadZone ? UP : value < -deadZone ? DOWN : NONE;
    }

    /** The scale that goes with it: up major, down minor, else the scale without a third. */
    public Tonality tonality() {
        return this == UP ? Tonality.MAJOR : this == DOWN ? Tonality.MINOR : Tonality.NEUTRAL;
    }

    public boolean against(Direction other) {
        return this != NONE && other != NONE && this != other;
    }

    /** +1, -1 or 0. */
    public int sign() {
        return this == UP ? 1 : this == DOWN ? -1 : 0;
    }
}
