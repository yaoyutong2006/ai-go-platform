package com.aigo.platform.game;

import com.aigo.platform.game.rules.GoColor;
import com.aigo.platform.game.rules.MoveRecord;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SgfServiceTest {

    private final SgfService sgfService = new SgfService();

    private GoGame newGame() {
        GoGame g = new GoGame();
        g.setBoardSize(9);
        g.setKomi(new BigDecimal("7.5"));
        g.setBlackPlayer("HUMAN");
        g.setWhitePlayer("AI");
        g.setDifficulty("medium");
        g.setStatus("PLAYING");
        g.setCreatedAt(LocalDateTime.of(2026, 12, 27, 10, 0));
        return g;
    }

    @Test
    void buildsSgfForOngoingGame() {
        GoGame g = newGame();
        List<MoveRecord> moves = List.of(
                MoveRecord.play(GoColor.BLACK, 4, 4),
                MoveRecord.pass(GoColor.WHITE),
                MoveRecord.play(GoColor.BLACK, 2, 6)
        );
        String sgf = sgfService.build(g, moves, "alice");
        assertTrue(sgf.startsWith("(;GM[1]FF[4]CA[UTF-8]AP[AI-Go-Platform:0.2]SZ[9]KM[7.5]RU[Chinese]"
                + "PB[alice]PW[KataGo]EV[AI medium]DT[2026-12-27]"), sgf);
        assertTrue(sgf.endsWith(";B[ee];W[];B[cg])"), sgf);
        assertFalse(sgf.contains("RE["), sgf);
    }

    @Test
    void buildsFinishedSgfForHumanPlayingWhite() {
        GoGame g = newGame();
        g.setBlackPlayer("AI");
        g.setWhitePlayer("HUMAN");
        g.setStatus("FINISHED");
        g.setResult("W+R");
        List<MoveRecord> moves = List.of(
                MoveRecord.play(GoColor.BLACK, 4, 4),
                MoveRecord.play(GoColor.WHITE, 4, 2)
        );
        String sgf = sgfService.build(g, moves, "bob");
        assertTrue(sgf.contains("PB[KataGo]PW[bob]"), sgf);
        assertTrue(sgf.contains("RE[W+R]"), sgf);
        assertTrue(sgf.endsWith(";B[ee];W[ec])"), sgf);
    }

    @Test
    void escapesPropertyValues() {
        GoGame g = newGame();
        String sgf = sgfService.build(g, List.of(), "a]b\\c");
        assertTrue(sgf.contains("PB[a\\]b\\\\c]"), sgf);
    }
}
