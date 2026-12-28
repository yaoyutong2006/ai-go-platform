package com.aigo.platform.game.dto;

/**
 * 一步棋的展示数据。captured 为本手提掉的对方棋子数；PASS 时 x/y 为 null、gtp 为 "pass"。
 */
public record MoveDto(
        int number,
        String color,
        Integer x,
        Integer y,
        boolean pass,
        String gtp,
        int captured
) {
}
