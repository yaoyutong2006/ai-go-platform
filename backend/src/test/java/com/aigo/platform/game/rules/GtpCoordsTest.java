package com.aigo.platform.game.rules;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GtpCoordsTest {

    @Test
    void toGtpSkipsLetterI() {
        assertEquals("A19", GtpCoords.toGtp(0, 0, 19));
        assertEquals("T1", GtpCoords.toGtp(18, 18, 19));
        assertEquals("J1", GtpCoords.toGtp(8, 8, 9));
        assertEquals("A1", GtpCoords.toGtp(0, 8, 9));
        assertEquals("E5", GtpCoords.toGtp(4, 4, 9));
        assertEquals("Q16", GtpCoords.toGtp(15, 3, 19));
    }

    @Test
    void fromGtpParsesStandardStarPoints() {
        assertEquals(new Point(15, 3), GtpCoords.fromGtp("Q16", 19));
        assertEquals(new Point(3, 15), GtpCoords.fromGtp("d4", 19));
        assertEquals(new Point(4, 4), GtpCoords.fromGtp("E5", 9));
        assertEquals(new Point(2, 2), GtpCoords.fromGtp("C7", 9));
        assertEquals(new Point(8, 0), GtpCoords.fromGtp("J9", 9));
    }

    @Test
    void roundTripAllPoints() {
        for (int size : new int[]{9, 13, 19}) {
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    String gtp = GtpCoords.toGtp(x, y, size);
                    assertEquals(new Point(x, y), GtpCoords.fromGtp(gtp, size), "round trip " + gtp);
                }
            }
        }
    }

    @Test
    void invalidInputsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> GtpCoords.fromGtp("I5", 19));
        assertThrows(IllegalArgumentException.class, () -> GtpCoords.fromGtp("A0", 19));
        assertThrows(IllegalArgumentException.class, () -> GtpCoords.fromGtp("A20", 19));
        assertThrows(IllegalArgumentException.class, () -> GtpCoords.fromGtp("K10", 9));
        assertThrows(IllegalArgumentException.class, () -> GtpCoords.fromGtp("pass", 9));
        assertThrows(IllegalArgumentException.class, () -> GtpCoords.fromGtp(null, 9));
        assertThrows(IllegalArgumentException.class, () -> GtpCoords.toGtp(9, 0, 9));
    }

    @Test
    void sgfCoordsAreTwoLowercaseLetters() {
        assertEquals("aa", GtpCoords.toSgf(0, 0));
        assertEquals("ee", GtpCoords.toSgf(4, 4));
        assertEquals("pd", GtpCoords.toSgf(15, 3));
        assertEquals("ss", GtpCoords.toSgf(18, 18));
    }
}
