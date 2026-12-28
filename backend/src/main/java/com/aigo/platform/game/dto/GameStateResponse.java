package com.aigo.platform.game.dto;

import java.util.List;

/**
 * 对局完整状态（所有对局接口的统一返回体）。
 * board 为行优先的一维数组（长度 boardSize*boardSize，index = y*size + x），元素为 "B" / "W" / null。
 */
public record GameStateResponse(
        Long id,
        int boardSize,
        double komi,
        String ruleType,
        String difficulty,
        String status,
        String result,
        String winner,
        String humanColor,
        String blackPlayer,
        String whitePlayer,
        String currentTurn,
        boolean gameOver,
        int moveCount,
        int blackCaptures,
        int whiteCaptures,
        int consecutivePasses,
        List<String> board,
        List<MoveDto> moves,
        ScoreDetail scoreDetail,
        AnalysisDto analysis,
        String createdAt,
        String updatedAt
) {
}
