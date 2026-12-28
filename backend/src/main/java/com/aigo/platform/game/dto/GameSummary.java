package com.aigo.platform.game.dto;

/**
 * 棋局列表项。
 */
public record GameSummary(
        Long id,
        int boardSize,
        String difficulty,
        String status,
        String blackPlayer,
        String whitePlayer,
        String humanColor,
        String result,
        String winner,
        int moveCount,
        String createdAt,
        String updatedAt
) {
}
