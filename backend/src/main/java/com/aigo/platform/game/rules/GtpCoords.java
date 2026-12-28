package com.aigo.platform.game.rules;

/**
 * GTP 坐标与内部坐标互转。
 * 内部坐标：x 从左到右 0..size-1，y 从上到下 0..size-1。
 * GTP 坐标：列用 A-T（跳过 I），行从下往上 1..size。
 */
public final class GtpCoords {

    private static final String LETTERS = "ABCDEFGHJKLMNOPQRST";

    private GtpCoords() {
    }

    public static String toGtp(int x, int y, int size) {
        if (x < 0 || x >= size || y < 0 || y >= size) {
            throw new IllegalArgumentException("坐标超出棋盘范围: x=" + x + ", y=" + y + ", size=" + size);
        }
        return LETTERS.charAt(x) + String.valueOf(size - y);
    }

    /**
     * 将 GTP 坐标（如 "Q16"）解析为内部坐标；不处理 pass。
     */
    public static Point fromGtp(String coord, int size) {
        if (coord == null) {
            throw new IllegalArgumentException("坐标不能为空");
        }
        String s = coord.trim().toUpperCase();
        if (s.length() < 2) {
            throw new IllegalArgumentException("无效的 GTP 坐标: " + coord);
        }
        int x = LETTERS.indexOf(s.charAt(0));
        int row;
        try {
            row = Integer.parseInt(s.substring(1));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("无效的 GTP 坐标: " + coord);
        }
        if (x < 0 || x >= size || row < 1 || row > size) {
            throw new IllegalArgumentException("坐标超出棋盘范围: " + coord);
        }
        return new Point(x, size - row);
    }

    /** SGF 坐标：两个小写字母，先列后行（均从左上角开始）。 */
    public static String toSgf(int x, int y) {
        return "" + (char) ('a' + x) + (char) ('a' + y);
    }
}
