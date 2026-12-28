package com.aigo.platform.game.dto;

import com.aigo.platform.game.rules.GtpCoords;
import com.aigo.platform.game.rules.Point;
import com.aigo.platform.game.rules.ScoreResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 终局数子明细（中国规则：子 + 空，白方加贴目）。
 */
public record ScoreDetail(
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
        int deadBlackCount,
        int deadWhiteCount,
        boolean ownershipUsed,
        List<String> deadBlack,
        List<String> deadWhite
) {

    public static ScoreDetail from(ScoreResult sr, int size, boolean ownershipUsed) {
        return new ScoreDetail(
                sr.blackStones(), sr.whiteStones(),
                sr.blackTerritory(), sr.whiteTerritory(), sr.neutralPoints(),
                sr.komi(), round1(sr.blackTotal()), round1(sr.whiteTotal()),
                sr.winner(), round1(sr.margin()),
                sr.deadBlack().size(), sr.deadWhite().size(),
                ownershipUsed,
                toGtp(sr.deadBlack(), size), toGtp(sr.deadWhite(), size)
        );
    }

    private static List<String> toGtp(List<Point> points, int size) {
        List<String> out = new ArrayList<>(points.size());
        for (Point p : points) {
            out.add(GtpCoords.toGtp(p.x(), p.y(), size));
        }
        return out;
    }

    private static double round1(double v) {
        return Double.parseDouble(String.format(Locale.ROOT, "%.1f", v));
    }
}
