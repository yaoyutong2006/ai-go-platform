package com.aigo.platform.game.rules;

import java.util.List;
import java.util.Locale;

/**
 * 中国规则数子法结果。
 * blackTotal = 黑子数 + 黑空；whiteTotal = 白子数 + 白空 + 贴目。
 * margin 为胜方领先的目数，winner 为 "BLACK" / "WHITE" / "DRAW"。
 */
public record ScoreResult(
        int blackStones,
        int whiteStones,
        int blackTerritory,
        int whiteTerritory,
        int neutralPoints,
        double komi,
        double blackTotal,
        double whiteTotal,
        String winner,
        double margin,
        List<Point> deadBlack,
        List<Point> deadWhite
) {

    /**
     * 生成如 "B+3.5"、"W+0.5"、"0" 的结果字符串。
     */
    public String resultString() {
        if ("DRAW".equals(winner)) {
            return "0";
        }
        return ("BLACK".equals(winner) ? "B+" : "W+") + String.format(Locale.ROOT, "%.1f", margin);
    }
}
