package com.aigo.platform.user;

import com.aigo.platform.game.rules.GoColor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class UserStatisticsService {

    private final UserStatisticsRepository stats;

    public UserStatisticsService(UserStatisticsRepository stats) {
        this.stats = stats;
    }

    /**
     * 一局终了时更新人类玩家战绩（wins/losses/draws 均以人类玩家视角统计）。
     * 加入调用方事务（REQUIRED），与对局状态落库保持原子性。
     *
     * @param winner BLACK / WHITE / DRAW
     */
    @Transactional
    public void recordResult(Long userId, GoColor humanColor, String winner) {
        UserStatistics s = stats.findByUserId(userId).orElseGet(() -> {
            UserStatistics ns = new UserStatistics();
            ns.setUserId(userId);
            return ns;
        });
        s.setTotalGames(s.getTotalGames() + 1);
        if ("DRAW".equals(winner)) {
            s.setDraws(s.getDraws() + 1);
        } else if (winner != null && winner.equals(humanColor.name())) {
            s.setWins(s.getWins() + 1);
        } else {
            s.setLosses(s.getLosses() + 1);
        }
        s.setUpdatedAt(LocalDateTime.now());
        stats.save(s);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getStats(Long userId) {
        UserStatistics s = stats.findByUserId(userId).orElse(null);
        int total = s == null ? 0 : s.getTotalGames();
        int wins = s == null ? 0 : s.getWins();
        int losses = s == null ? 0 : s.getLosses();
        int draws = s == null ? 0 : s.getDraws();
        double winRate = total == 0 ? 0.0 : Math.round(wins * 1000.0 / total) / 10.0;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("totalGames", total);
        m.put("wins", wins);
        m.put("losses", losses);
        m.put("draws", draws);
        m.put("winRate", winRate);
        m.put("updatedAt", s == null || s.getUpdatedAt() == null
                ? null : s.getUpdatedAt().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        return m;
    }
}
