package com.aigo.platform.game.dto;

/**
 * 人类玩家落子请求（内部坐标：x 从左到右、y 从上到下，均从 0 开始）。
 */
public record PlayMoveRequest(Integer x, Integer y) {
}
