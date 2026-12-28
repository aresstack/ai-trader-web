package com.aresstack.aitrader.adapter.avatar;

/** Decides how a figure holds itself over time. */
public interface Acting {
    /** @param seconds time since the figure appeared */
    Pose pose(double seconds);
}
