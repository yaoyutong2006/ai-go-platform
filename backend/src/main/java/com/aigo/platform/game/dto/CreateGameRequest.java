package com.aigo.platform.game.dto;

/**
 * 创建对局请求。color 表示人类玩家执子（black / white），AI 执另一方。
 */
public record CreateGameRequest(Integer boardSize, String difficulty, String color) {
}
