package com.aigo.platform.ai;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KataGoAnalysisParserTest {

    private static final int SIZE = 19;

    private static String ownershipValues(int size, double first, double second) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < size * size; i++) {
            sb.append(i % 2 == 0 ? first : second).append(' ');
        }
        return sb.toString().trim();
    }

    private static String moveBlock(String move, int visits, double winrate, double lead, double prior, int order, String pv) {
        return "info move " + move + " visits " + visits + " edgeVisits " + visits
                + " utility 0.1 winrate " + winrate + " scoreMean " + lead + " scoreStdev 8.2"
                + " scoreLead " + lead + " scoreSelfplay 1.4 prior " + prior + " lcb 0.49 utilityLcb 0.09 weight 15.2"
                + " order " + order + " pv " + pv;
    }

    @Test
    void parsesSingleLineReportWithRootInfoOwnershipAndPlay() {
        String info = moveBlock("Q16", 24, 0.5234, 1.6, 0.08, 0, "Q16 D4 pass") + " "
                + moveBlock("D4", 12, 0.501, 0.5, 0.06, 1, "D4 Q16") + " "
                + "rootInfo visits 57 utility 0.12 winrate 0.527 scoreMean 1.7 scoreStdev 8.1 scoreLead 1.7"
                + " scoreSelfplay 1.6 weight 24.3 rawStWrError 0.02 rawStScoreError 1.2 rawVarTimeLeft 0.5"
                + " ownership " + ownershipValues(SIZE, -0.25, 0.75);

        List<String> lines = List.of(
                "info move A1 visits 1 winrate 0.4 scoreLead -1.0 prior 0.01 order 0 pv A1", // 较早的报告，应被忽略
                info,
                "play Q16"
        );

        KataGoAnalysis a = KataGoAnalysisParser.parse(lines, SIZE);
        assertEquals(57, a.visits());
        assertEquals(0.527, a.winrate(), 1e-9);
        assertEquals(1.7, a.scoreLead(), 1e-9);
        assertNotNull(a.ownership());
        assertEquals(SIZE * SIZE, a.ownership().length);
        assertEquals(-0.25, a.ownership()[0], 1e-9);
        assertEquals(0.75, a.ownership()[1], 1e-9);
        assertEquals(-0.25, a.ownership()[SIZE * SIZE - 1], 1e-9); // 最后一项下标为偶数

        assertEquals(2, a.candidates().size());
        KataGoMoveInfo c0 = a.candidates().get(0);
        assertEquals("Q16", c0.move());
        assertEquals(15, c0.x());
        assertEquals(3, c0.y());
        assertFalse(c0.pass());
        assertEquals(24, c0.visits());
        assertEquals(0.5234, c0.winrate(), 1e-9);
        assertEquals(1.6, c0.scoreLead(), 1e-9);
        assertEquals(0.08, c0.prior(), 1e-9);
        assertEquals(0, c0.order());
        assertEquals(List.of("Q16", "D4", "pass"), c0.pv());

        KataGoMoveInfo c1 = a.candidates().get(1);
        assertEquals("D4", c1.move());
        assertEquals(3, c1.x());
        assertEquals(15, c1.y());
        assertEquals(List.of("D4", "Q16"), c1.pv());
        assertEquals(1, c1.order());

        assertEquals("Q16", a.bestMove());
        assertFalse(a.pass());
        assertFalse(a.resign());
    }

    @Test
    void candidatesAreSortedByOrderAndPassIsRecognized() {
        String info = moveBlock("D4", 12, 0.50, 0.5, 0.06, 1, "D4 Q16") + " "
                + moveBlock("pass", 3, 0.45, -0.4, 0.02, 2, "pass") + " "
                + moveBlock("Q16", 24, 0.52, 1.6, 0.08, 0, "Q16")
                + " rootInfo visits 40 utility 0.1 winrate 0.51 scoreLead 1.0";

        KataGoAnalysis a = KataGoAnalysisParser.parse(List.of(info, "play pass"), SIZE);
        assertEquals(3, a.candidates().size());
        assertEquals("Q16", a.candidates().get(0).move());
        assertEquals("D4", a.candidates().get(1).move());
        KataGoMoveInfo pass = a.candidates().get(2);
        assertEquals("pass", pass.move());
        assertTrue(pass.pass());
        assertNull(pass.x());
        assertNull(pass.y());
        assertNull(a.ownership());

        assertEquals("pass", a.bestMove());
        assertTrue(a.pass());
        assertFalse(a.resign());
    }

    @Test
    void fallsBackToTopCandidateWhenRootInfoMissing() {
        String info = moveBlock("E5", 24, 0.52, 1.6, 0.08, 0, "E5") + " "
                + moveBlock("D4", 12, 0.50, 0.5, 0.06, 1, "D4");

        KataGoAnalysis a = KataGoAnalysisParser.parse(List.of(info), SIZE);
        assertEquals(24, a.visits());
        assertEquals(0.52, a.winrate(), 1e-9);
        assertEquals(1.6, a.scoreLead(), 1e-9);
        assertEquals("E5", a.bestMove()); // 没有 play 行时取第一候选
        assertFalse(a.pass());
    }

    @Test
    void recognizesResign() {
        String info = moveBlock("D4", 12, 0.10, -20.0, 0.06, 0, "D4")
                + " rootInfo visits 20 utility -0.8 winrate 0.10 scoreLead -20.0";
        KataGoAnalysis a = KataGoAnalysisParser.parse(List.of(info, "play resign"), SIZE);
        assertEquals("resign", a.bestMove());
        assertTrue(a.resign());
        assertFalse(a.pass());
    }

    @Test
    void ownershipStopsAtNextKeyword() {
        String info = moveBlock("Q16", 24, 0.52, 1.6, 0.08, 0, "Q16")
                + " rootInfo visits 30 utility 0.1 winrate 0.52 scoreLead 1.5"
                + " ownership " + ownershipValues(SIZE, -1.0, 1.0);
        KataGoAnalysis a = KataGoAnalysisParser.parse(List.of(info), SIZE);
        assertEquals(SIZE * SIZE, a.ownership().length);
        assertEquals(-1.0, a.ownership()[0], 1e-9);
    }

    @Test
    void missingInfoLineThrows() {
        assertThrows(KataGoException.class, () -> KataGoAnalysisParser.parse(List.of("play Q16"), SIZE));
        assertThrows(KataGoException.class, () -> KataGoAnalysisParser.parse(new ArrayList<>(), SIZE));
    }

    @Test
    void malformedCandidatesAreSkipped() {
        String info = moveBlock("ZZ99", 5, 0.5, 0.0, 0.01, 0, "ZZ99") + " "
                + moveBlock("D4", 12, 0.50, 0.5, 0.06, 1, "D4");
        KataGoAnalysis a = KataGoAnalysisParser.parse(List.of(info), SIZE);
        assertEquals(1, a.candidates().size());
        assertEquals("D4", a.candidates().get(0).move());
    }
}
