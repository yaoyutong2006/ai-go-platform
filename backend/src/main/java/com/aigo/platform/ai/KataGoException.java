package com.aigo.platform.ai;

/**
 * KataGo 引擎相关异常（未启用、启动失败、响应超时、协议错误等）。
 */
public class KataGoException extends RuntimeException {

    public KataGoException(String message) {
        super(message);
    }

    public KataGoException(String message, Throwable cause) {
        super(message, cause);
    }
}
