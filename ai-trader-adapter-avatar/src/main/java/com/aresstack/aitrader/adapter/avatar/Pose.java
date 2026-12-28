package com.aresstack.aitrader.adapter.avatar;

/**
 * How the figure holds itself at one moment. Angles in radians, weights from 0 (not at all) to 1 (fully).
 *
 * @param turn  head to the figure's left (positive) or right
 * @param nod   head down (positive) or up
 * @param tilt  head towards a shoulder
 * @param blink eyes closed
 * @param jaw   jaw lowered
 * @param mouth weight of every {@link Mouth} shape, in the order of the enum
 */
public record Pose(float turn, float nod, float tilt, float blink, float jaw, float[] mouth) {
    public static final Pose REST = new Pose(0, 0, 0, 0, 0, new float[Mouth.values().length]);

    public float mouth(Mouth shape) {
        return mouth[shape.ordinal()];
    }
}
