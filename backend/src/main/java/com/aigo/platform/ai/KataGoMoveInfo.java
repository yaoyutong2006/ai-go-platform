package com.aigo.platform.ai;

import java.util.List;

/**
 * KataGo 候选着点信息（行棋方视角的原始数值）。
 */
public record KataGoMoveInfo(
        String move,
        Integer x,
        Integer y,
        boolean pass,
        int visits,
        double winrate,
        double scoreLead,
        double prior,
        int order,
        List<String> pv
) {
}
