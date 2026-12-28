package com.aigo.platform.game.rules;

/**
 * 非法落子异常，message 为可直接展示给用户的中文原因。
 */
public class IllegalMoveException extends RuntimeException {

    private final MoveError error;

    public IllegalMoveException(MoveError error, String message) {
        super(message);
        this.error = error;
    }

    public MoveError getError() {
        return error;
    }
}
