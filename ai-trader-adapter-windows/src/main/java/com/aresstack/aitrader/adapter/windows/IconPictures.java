package com.aresstack.aitrader.adapter.windows;

import java.util.Map;
import java.util.TreeMap;

/**
 * The program icon as PNG pictures by edge length, and the rule which one serves a size the
 * system asks for: the smallest picture that is at least that large, so nothing is blown up;
 * the largest one when the system wants more than there is.
 */
public final class IconPictures {
    private final TreeMap<Integer, byte[]> bySize = new TreeMap<>();

    public IconPictures(Map<Integer, byte[]> pngBySize) {
        if (pngBySize != null) {
            pngBySize.forEach((size, png) -> {
                if (size != null && size > 0 && png != null && png.length > 0) bySize.put(size, png.clone());
            });
        }
    }

    public boolean isEmpty() {
        return bySize.isEmpty();
    }

    /** Edge length of the picture that serves this size, 0 when there is no picture at all. */
    public int sizeFor(int wanted) {
        if (bySize.isEmpty()) return 0;
        Integer fitting = bySize.ceilingKey(wanted);
        return fitting != null ? fitting : bySize.lastKey();
    }

    /** The PNG that serves this size, empty when there is no picture at all. */
    public byte[] pictureFor(int wanted) {
        int size = sizeFor(wanted);
        return size == 0 ? new byte[0] : bySize.get(size).clone();
    }
}
