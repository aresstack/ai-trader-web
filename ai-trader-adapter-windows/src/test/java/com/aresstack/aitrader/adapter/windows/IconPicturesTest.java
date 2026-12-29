package com.aresstack.aitrader.adapter.windows;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class IconPicturesTest {
    private final IconPictures pictures = new IconPictures(Map.of(16, new byte[] {16}, 32, new byte[] {32}, 256, new byte[] {1}));

    @Test void theExactSizeIsTaken() {
        assertEquals(32, pictures.sizeFor(32));
        assertArrayEquals(new byte[] {32}, pictures.pictureFor(32));
    }

    @Test void aSizeInBetweenTakesTheNextLargerPictureSoNothingIsBlownUp() {
        assertEquals(32, pictures.sizeFor(20));
        assertEquals(256, pictures.sizeFor(48));
    }

    @Test void moreThanThereIsTakesTheLargest() {
        assertEquals(256, pictures.sizeFor(512));
    }

    @Test void withoutPicturesNothingIsOffered() {
        IconPictures none = new IconPictures(Map.of());
        assertTrue(none.isEmpty());
        assertEquals(0, none.sizeFor(32));
        assertEquals(0, none.pictureFor(32).length);
        assertEquals(NativeWindowSupport.IconState.NOTHING, NativeWindowSupport.NONE.applyIcon(1, pictures));
    }
}
