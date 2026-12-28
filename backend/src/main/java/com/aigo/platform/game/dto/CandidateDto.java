package com.aigo.platform.game.dto;

import java.util.List;

/**
 * KataGo 候选点。winrate / scoreLead 均为「黑方视角」。
 */
public record CandidateDto(
        String move,
        Integer x,
        Integer y,
        boolean pass,
        int visits,
        double winrate,
        double scoreLead,
        double prior,
        List<String> pv
) {
}
