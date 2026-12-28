package com.aigo.platform.game.rules;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GoScorerTest {

    @Test
    void emptyBoardIsAllNeutral() {
        GoColor[][] board = new GoColor[9][9];
        ScoreResult r = GoScorer.score(9, board, 7.5, Set.of());
        assertEquals(0, r.blackStones());
        assertEquals(0, r.whiteStones());
        assertEquals(0, r.blackTerritory());
        assertEquals(0, r.whiteTerritory());
        assertEquals(81, r.neutralPoints());
        assertEquals("WHITE", r.winner());
        assertEquals(7.5, r.margin(), 1e-9);
        assertEquals("W+7.5", r.resultString());
    }

    @Test
    void deadStonesAreRemovedBeforeCounting() {
        GoColor[][] board = new GoColor[9][9];
        board[4][4] = GoColor.BLACK;
        board[0][0] = GoColor.WHITE; // 角落里的白死子

        ScoreResult r = GoScorer.score(9, board, 7.5, Set.of(new Point(0, 0)));
        assertEquals(1, r.blackStones());
        assertEquals(0, r.whiteStones());
        assertEquals(80, r.blackTerritory());
        assertEquals(0, r.whiteTerritory());
        assertEquals(0, r.neutralPoints());
        assertEquals(81.0, r.blackTotal(), 1e-9);
        assertEquals(7.5, r.whiteTotal(), 1e-9);
        assertEquals("BLACK", r.winner());
        assertEquals(73.5, r.margin(), 1e-9);
        assertEquals("B+73.5", r.resultString());
        assertEquals(1, r.deadWhite().size());
        assertEquals(new Point(0, 0), r.deadWhite().get(0));
        assertEquals(0, r.deadBlack().size());

        // 不拿掉死子时，白子仍是活子，空区同时接触黑白双方 -> 全部中立
        ScoreResult alive = GoScorer.score(9, board, 7.5, Set.of());
        assertEquals(1, alive.blackStones());
        assertEquals(1, alive.whiteStones());
        assertEquals(0, alive.blackTerritory());
        assertEquals(0, alive.whiteTerritory());
        assertEquals(79, alive.neutralPoints());
        assertEquals(1.0, alive.blackTotal(), 1e-9);
        assertEquals(8.5, alive.whiteTotal(), 1e-9);
    }

    @Test
    void sharedEmptyRegionIsNeutral() {
        GoColor[][] board = new GoColor[9][9];
        board[0][0] = GoColor.BLACK;
        board[8][8] = GoColor.WHITE;
        ScoreResult r = GoScorer.score(9, board, 7.5, null);
        assertEquals(79, r.neutralPoints());
        assertEquals(0, r.blackTerritory());
        assertEquals(0, r.whiteTerritory());
        assertEquals(1.0, r.blackTotal(), 1e-9);
        assertEquals(8.5, r.whiteTotal(), 1e-9);
        assertEquals("WHITE", r.winner());
        assertEquals(7.5, r.margin(), 1e-9);
    }

    @Test
    void equalTotalsWithZeroKomiIsDraw() {
        GoColor[][] board = new GoColor[9][9];
        board[0][0] = GoColor.BLACK;
        board[8][8] = GoColor.WHITE;
        ScoreResult r = GoScorer.score(9, board, 0.0, Set.of());
        assertEquals("DRAW", r.winner());
        assertEquals(0.0, r.margin(), 1e-9);
        assertEquals("0", r.resultString());
    }

    @Test
    void territoriesAreSeparatedByWalls() {
        // 第 4 列（x=3）黑墙、第 6 列（x=5）白墙，两墙之间的第 5 列同时接触黑白双方 -> 中立
        GoColor[][] board = new GoColor[9][9];
        for (int y = 0; y < 9; y++) {
            board[y][3] = GoColor.BLACK;
            board[y][5] = GoColor.WHITE;
        }
        ScoreResult r = GoScorer.score(9, board, 7.5, Set.of());
        assertEquals(27, r.blackTerritory());   // 左侧 3 列只接触黑棋
        assertEquals(27, r.whiteTerritory());   // 右侧 3 列只接触白棋
        assertEquals(9, r.neutralPoints());     // 中间一列是公气
        assertEquals(9, r.blackStones());
        assertEquals(9, r.whiteStones());
        assertEquals(36.0, r.blackTotal(), 1e-9);
        assertEquals(9 + 27 + 7.5, r.whiteTotal(), 1e-9);
        assertEquals("WHITE", r.winner());
        assertEquals(7.5, r.margin(), 1e-9);
        assertEquals("W+7.5", r.resultString());
    }
}
