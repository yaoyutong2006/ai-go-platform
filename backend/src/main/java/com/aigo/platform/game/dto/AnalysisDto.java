package com.aigo.platform.game.dto;

import java.util.List;

/**
 * 某一局面的 KataGo 评估（统一为黑方视角）。
 * moveNumber 表示被评估的局面已经下了多少手棋；source 为 AI_MOVE（AI 落子时的分析）或 ANALYSIS（主动分析）。
 */
public record AnalysisDto(
        Integer moveNumber,
        int visits,
        double blackWinrate,
        double blackScoreLead,
        String bestMove,
        Integer bestX,
        Integer bestY,
        boolean pass,
        List<CandidateDto> candidates,
        String explanation,
        String source
) {
}
