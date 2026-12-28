package com.aigo.platform.game.rules;

import java.util.Locale;

/**
 * 棋子颜色。
 */
public enum GoColor {
    BLACK, WHITE;

    public GoColor opposite() {
        return this == BLACK ? WHITE : BLACK;
    }

    /** 单字母代号：B / W */
    public String code() {
        return this == BLACK ? "B" : "W";
    }

    /** GTP 协议中的颜色参数 */
    public String gtp() {
        return this == BLACK ? "b" : "w";
    }

    public String label() {
        return this == BLACK ? "黑方" : "白方";
    }

    /**
     * 解析颜色字符串，接受 black/white/b/w（大小写不敏感）。
     */
    public static GoColor parse(String value) {
        if (value == null) {
            throw new IllegalArgumentException("颜色不能为空");
        }
        String v = value.trim().toLowerCase(Locale.ROOT);
        return switch (v) {
            case "black", "b" -> BLACK;
            case "white", "w" -> WHITE;
            default -> throw new IllegalArgumentException("无效的颜色: " + value);
        };
    }
}
