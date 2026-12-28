package com.aigo.platform.game.rules;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GoBoardTest {

    @Test
    void captureAtCorner() {
        GoBoard b = new GoBoard(9);
        b.play(5, 5); // B
        b.play(0, 0); // W
        b.play(1, 0); // B
        b.pass();     // W
        int captured = b.play(0, 1); // B，提掉白 (0,0)
        assertEquals(1, captured);
        assertNull(b.cellAt(0, 0));
        assertEquals(GoColor.BLACK, b.cellAt(0, 1));
        assertEquals(1, b.blackCaptures());
        assertEquals(0, b.whiteCaptures());
        assertEquals(5, b.moveCount());
        assertEquals(GoColor.WHITE, b.toPlay());
    }

    @Test
    void suicideIsRejected() {
        GoBoard b = new GoBoard(9);
        b.play(1, 0); // B
        b.pass();     // W
        b.play(0, 1); // B，此时角点 (0,0) 被黑包围
        IllegalMoveException ex = assertThrows(IllegalMoveException.class, () -> b.play(0, 0));
        assertEquals(MoveError.SUICIDE, ex.getError());
        // 棋盘未被修改
        assertNull(b.cellAt(0, 0));
        assertEquals(GoColor.WHITE, b.toPlay());
        assertEquals(3, b.moveCount());
    }

    @Test
    void occupiedAndOutOfBounds() {
        GoBoard b = new GoBoard(9);
        b.play(4, 4);
        b.pass();
        IllegalMoveException occ = assertThrows(IllegalMoveException.class, () -> b.play(4, 4));
        assertEquals(MoveError.OCCUPIED, occ.getError());
        IllegalMoveException oob = assertThrows(IllegalMoveException.class, () -> b.play(9, 0));
        assertEquals(MoveError.OUT_OF_BOUNDS, oob.getError());
        IllegalMoveException neg = assertThrows(IllegalMoveException.class, () -> b.play(-1, 3));
        assertEquals(MoveError.OUT_OF_BOUNDS, neg.getError());
    }

    @Test
    void koForbidsImmediateRecapture() {
        GoBoard b = new GoBoard(9);
        b.play(1, 0); // 1 B
        b.play(2, 0); // 2 W
        b.play(0, 1); // 3 B
        b.play(1, 1); // 4 W
        b.play(1, 2); // 5 B
        b.play(3, 1); // 6 W
        b.pass();     // 7 B pass
        b.play(2, 2); // 8 W

        int captured = b.play(2, 1); // 9 B 提掉白 (1,1)
        assertEquals(1, captured);
        assertNull(b.cellAt(1, 1));
        assertEquals(GoColor.WHITE, b.toPlay());

        // 白立即提回 = 打劫，非法
        IllegalMoveException ko = assertThrows(IllegalMoveException.class, () -> b.play(1, 1));
        assertEquals(MoveError.KO, ko.getError());
        assertNull(b.cellAt(1, 1));

        // 白停一手、黑他处落子后，白可以提回
        b.pass();     // 10 W
        b.play(8, 8); // 11 B
        int recapture = b.play(1, 1); // 12 W 提掉黑 (2,1)
        assertEquals(1, recapture);
        assertNull(b.cellAt(2, 1));
        assertEquals(GoColor.WHITE, b.cellAt(1, 1));
    }

    @Test
    void twoPassesEndTheGame() {
        GoBoard b = new GoBoard(9);
        b.pass();
        assertEquals(1, b.consecutivePasses());
        assertFalse(b.isGameOver());
        b.pass();
        assertEquals(2, b.consecutivePasses());
        assertTrue(b.isGameOver());

        IllegalMoveException ex = assertThrows(IllegalMoveException.class, () -> b.play(4, 4));
        assertEquals(MoveError.GAME_OVER, ex.getError());
        assertThrows(IllegalMoveException.class, b::pass);
    }

    @Test
    void passResetsConsecutivePassesAfterMove() {
        GoBoard b = new GoBoard(9);
        b.pass();        // B pass
        b.play(4, 4);    // W move
        assertEquals(0, b.consecutivePasses());
        assertFalse(b.isGameOver());
    }

    @Test
    void replayReproducesPosition() {
        List<MoveRecord> moves = List.of(
                MoveRecord.play(GoColor.BLACK, 4, 4),
                MoveRecord.pass(GoColor.WHITE),
                MoveRecord.play(GoColor.BLACK, 3, 3)
        );
        GoBoard b = GoBoard.replay(9, moves);
        assertEquals(GoColor.WHITE, b.toPlay());
        assertEquals(GoColor.BLACK, b.cellAt(4, 4));
        assertEquals(GoColor.BLACK, b.cellAt(3, 3));
        assertEquals(3, b.moveCount());
        assertEquals(0, b.consecutivePasses());
    }

    @Test
    void replayRejectsWrongColor() {
        assertThrows(IllegalStateException.class,
                () -> GoBoard.replay(9, List.of(MoveRecord.pass(GoColor.WHITE))));
    }

    @Test
    void replayRejectsIllegalMove() {
        assertThrows(IllegalStateException.class,
                () -> GoBoard.replay(9, List.of(MoveRecord.play(GoColor.BLACK, 4, 4), MoveRecord.play(GoColor.WHITE, 4, 4))));
    }

    @Test
    void unsupportedBoardSize() {
        assertThrows(IllegalArgumentException.class, () -> new GoBoard(5));
        assertThrows(IllegalArgumentException.class, () -> new GoBoard(21));
    }
}
