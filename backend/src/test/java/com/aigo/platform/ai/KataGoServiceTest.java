package com.aigo.platform.ai;

import com.aigo.platform.game.rules.GoColor;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class KataGoServiceTest {

    @Test
    void winrateConvertedToBlackPerspective() {
        assertEquals(0.3, KataGoService.toBlackWinrate(0.3, GoColor.BLACK), 1e-12);
        assertEquals(0.7, KataGoService.toBlackWinrate(0.3, GoColor.WHITE), 1e-12);
        assertEquals(0.0, KataGoService.toBlackWinrate(1.0, GoColor.WHITE), 1e-12);
    }

    @Test
    void scoreLeadConvertedToBlackPerspective() {
        assertEquals(5.0, KataGoService.toBlackScoreLead(5.0, GoColor.BLACK), 1e-12);
        assertEquals(-5.0, KataGoService.toBlackScoreLead(5.0, GoColor.WHITE), 1e-12);
    }

    @Test
    void ownershipConvertedToBlackPerspective() {
        double[] side = {0.5, -0.5, 0.25, -0.25, 0.0, 1.0, -1.0, 0.75, -0.75};
        assertArrayEquals(side, KataGoService.toBlackOwnership(side, GoColor.BLACK, 3), 1e-12);
        assertArrayEquals(new double[]{-0.5, 0.5, -0.25, 0.25, 0.0, -1.0, 1.0, -0.75, 0.75},
                KataGoService.toBlackOwnership(side, GoColor.WHITE, 3), 1e-12);
        assertNull(KataGoService.toBlackOwnership(null, GoColor.BLACK, 3));
        assertNull(KataGoService.toBlackOwnership(new double[]{0.1, 0.2}, GoColor.BLACK, 3));
    }
}
