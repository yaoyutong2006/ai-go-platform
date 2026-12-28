package com.aigo.platform.game.rules;

/**
 * 一步棋的抽象记录（不含提子数等派生信息）。
 * 落子时 x/y 为 0 起始坐标（x 从左到右，y 从上到下）；PASS 时 x/y 为 null。
 */
public record MoveRecord(GoColor color, Integer x, Integer y, boolean pass) {

    public static MoveRecord play(GoColor color, int x, int y) {
        return new MoveRecord(color, x, y, false);
    }

    public static MoveRecord pass(GoColor color) {
        return new MoveRecord(color, null, null, true);
    }
}
