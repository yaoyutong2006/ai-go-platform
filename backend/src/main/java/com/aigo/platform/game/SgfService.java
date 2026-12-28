package com.aigo.platform.game;

import com.aigo.platform.game.rules.GoColor;
import com.aigo.platform.game.rules.GtpCoords;
import com.aigo.platform.game.rules.MoveRecord;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 对局 SGF（FF[4]）导出：中国规则、贴目、人类玩家 vs KataGo、结果与每手落子。
 * PASS 记为空方括号（如 ;B[]）；坐标使用 SGF 标准的两字母小写坐标（左上角为 aa）。
 */
@Service
public class SgfService {

    public String build(GoGame game, List<MoveRecord> moves, String username) {
        int size = game.getBoardSize();
        boolean humanIsBlack = "HUMAN".equals(game.getBlackPlayer());
        String human = username == null || username.isBlank() ? "Player" : username;

        StringBuilder sb = new StringBuilder(64 + (moves == null ? 0 : moves.size()) * 6);
        sb.append("(;GM[1]FF[4]CA[UTF-8]AP[AI-Go-Platform:0.2]");
        sb.append("SZ[").append(size).append(']');
        sb.append("KM[").append(komi(game.getKomi())).append(']');
        sb.append("RU[Chinese]");
        sb.append("PB[").append(escape(humanIsBlack ? human : "KataGo")).append(']');
        sb.append("PW[").append(escape(humanIsBlack ? "KataGo" : human)).append(']');
        String difficulty = game.getDifficulty();
        if (difficulty != null && !difficulty.isBlank()) {
            sb.append("EV[").append(escape("AI " + difficulty)).append(']');
        }
        LocalDateTime dt = game.getCreatedAt() != null ? game.getCreatedAt() : LocalDateTime.now();
        sb.append("DT[").append(dt.format(DateTimeFormatter.ISO_LOCAL_DATE)).append(']');
        if ("FINISHED".equals(game.getStatus()) && game.getResult() != null && !game.getResult().isBlank()) {
            sb.append("RE[").append(escape(game.getResult())).append(']');
        }
        if (moves != null) {
            for (MoveRecord m : moves) {
                sb.append(';').append(m.color() == GoColor.BLACK ? 'B' : 'W').append('[');
                if (!m.pass() && m.x() != null && m.y() != null) {
                    sb.append(GtpCoords.toSgf(m.x(), m.y()));
                }
                sb.append(']');
            }
        }
        sb.append(')');
        return sb.toString();
    }

    static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\").replace("]", "\\]");
    }

    private static String komi(BigDecimal komi) {
        if (komi == null) {
            return "7.5";
        }
        return komi.stripTrailingZeros().toPlainString();
    }
}
