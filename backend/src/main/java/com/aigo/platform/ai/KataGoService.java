package com.aigo.platform.ai;

import com.aigo.platform.game.rules.GoColor;
import com.aigo.platform.game.rules.GtpCoords;
import com.aigo.platform.game.rules.MoveRecord;
import com.aigo.platform.game.rules.Point;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * KataGo 业务封装：棋盘同步、AI 落子（带分析信息）、形势分析、ownership 输出与视角换算。
 * <p>
 * 约定：KataGo 输出统一为「当前行棋方视角」（cfg: reportAnalysisWinratesAs = SIDETOMOVE），
 * 本类负责换算为「黑方视角」，对外返回的所有胜率 / 目差 / ownership 均为黑方视角。
 */
@Service
public class KataGoService {

    private static final Logger log = LoggerFactory.getLogger(KataGoService.class);

    private final KataGoEngine engine;
    private final KataGoProperties props;

    public KataGoService(KataGoEngine engine, KataGoProperties props) {
        this.engine = engine;
        this.props = props;
    }

    /** AI 一步棋及其对应的分析信息（KataGoAnalysis 为原始「行棋方视角」数据）。 */
    public record AiMove(KataGoAnalysis analysis, Integer x, Integer y, boolean pass, String gtp) {
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        if (!props.isWarmupOnStartup() || !engine.isEnabled() || !engine.isConfigured()) {
            return;
        }
        Thread t = new Thread(this::warmup, "katago-warmup");
        t.setDaemon(true);
        t.start();
    }

    /** 后台预热：提前拉起进程并加载模型，做一次极小的搜索后清空棋盘。 */
    public void warmup() {
        long start = System.currentTimeMillis();
        try {
            engine.withSession(s -> {
                s.command("boardsize 9");
                s.command("clear_board");
                s.command("komi 7.5");
                s.command("kata-set-param maxVisits 2");
                s.command("kata-set-param maxTime 5.0");
                s.lines("kata-genmove_analyze b 1000 maxmoves 1 rootInfo true", props.getRequestTimeoutMs());
                s.command("clear_board");
                return null;
            });
            log.info("KataGo 预热完成，耗时 {} ms", System.currentTimeMillis() - start);
        } catch (Exception e) {
            log.warn("KataGo 预热失败：{}", e.getMessage());
        }
    }

    // ------------------------------------------------------------------ 对外能力

    /**
     * 让 KataGo 在当前局面下为 sideToMove 生成一步棋（kata-genmove_analyze）。
     *
     * @param difficulty easy / medium / hard（未知难度回退为 medium）
     */
    public AiMove genMove(int boardSize, double komi, List<MoveRecord> moves, GoColor sideToMove, String difficulty) {
        KataGoProperties.Limit limit = props.limitFor(difficulty);
        int maxMoves = Math.max(1, props.getMaxCandidates());
        return engine.withSession(s -> {
            syncBoard(s, boardSize, komi, moves);
            setParams(s, limit.getMaxVisits(), limit.getMaxTimeSeconds());
            String cmd = "kata-genmove_analyze " + sideToMove.gtp() + " 1000 maxmoves " + maxMoves + " rootInfo true";
            List<String> lines = s.lines(cmd, props.getRequestTimeoutMs());
            KataGoAnalysis analysis = KataGoAnalysisParser.parse(lines, boardSize);

            boolean pass = analysis.pass();
            boolean resign = analysis.resign();
            Integer x = null;
            Integer y = null;
            String gtp = null;
            if (resign) {
                // 引擎禁止认输时不会走到这里；若返回 resign 则按停一手处理，由规则引擎判定终局
                log.warn("KataGo 返回 resign，按 pass 处理");
                pass = true;
            }
            if (!pass && analysis.bestMove() != null) {
                Point p = GtpCoords.fromGtp(analysis.bestMove(), boardSize);
                x = p.x();
                y = p.y();
                gtp = GtpCoords.toGtp(x, y, boardSize);
            }
            if (!pass && gtp == null) {
                throw new KataGoException("KataGo 未返回有效落子");
            }
            return new AiMove(analysis, x, y, pass, pass ? "pass" : gtp);
        });
    }

    /** 只分析、不改动棋盘（kata-search_analyze），使用“分析当前局面”的默认预算，并带 ownership。 */
    public KataGoAnalysis analyzePosition(int boardSize, double komi, List<MoveRecord> moves, GoColor sideToMove) {
        KataGoProperties.Limit l = props.getAnalysis();
        return analyze(boardSize, komi, moves, sideToMove, l.getMaxVisits(), l.getMaxTimeSeconds(), true);
    }

    public KataGoAnalysis analyze(int boardSize, double komi, List<MoveRecord> moves, GoColor sideToMove,
                                  int maxVisits, double maxTimeSeconds, boolean includeOwnership) {
        int maxMoves = Math.max(1, props.getMaxCandidates());
        return engine.withSession(s -> {
            syncBoard(s, boardSize, komi, moves);
            setParams(s, maxVisits, maxTimeSeconds);
            String cmd = "kata-search_analyze " + sideToMove.gtp() + " 1000 maxmoves " + maxMoves
                    + " rootInfo true" + (includeOwnership ? " ownership true" : "");
            List<String> lines = s.lines(cmd, props.getRequestTimeoutMs());
            return KataGoAnalysisParser.parse(lines, boardSize);
        });
    }

    /**
     * 用 scoring 预算做一次形势分析，返回「黑方视角」的 ownership 数组（长度 boardSize*boardSize，
     * 行优先，index = y*size + x，y=0 为最上一行；正数表示黑方拥有 / 黑空，负数表示白方拥有）。
     * 引擎不可用或结果长度不符时返回 null（调用方需有降级方案）。
     */
    public double[] ownershipBlack(int boardSize, double komi, List<MoveRecord> moves, GoColor sideToMove) {
        KataGoProperties.Limit l = props.getScoring();
        KataGoAnalysis analysis = analyze(boardSize, komi, moves, sideToMove,
                l.getMaxVisits(), l.getMaxTimeSeconds(), true);
        return toBlackOwnership(analysis.ownership(), sideToMove, boardSize);
    }

    // ------------------------------------------------------------------ 视角换算（静态、可测试）

    /** 行棋方视角胜率 → 黑方视角胜率。 */
    public static double toBlackWinrate(double sideWinrate, GoColor side) {
        return side == GoColor.BLACK ? sideWinrate : 1.0 - sideWinrate;
    }

    /** 行棋方视角目差 → 黑方视角目差（正数表示黑方领先）。 */
    public static double toBlackScoreLead(double sideLead, GoColor side) {
        return side == GoColor.BLACK ? sideLead : -sideLead;
    }

    /** 行棋方视角 ownership → 黑方视角 ownership；长度不符返回 null。 */
    public static double[] toBlackOwnership(double[] ownership, GoColor side, int boardSize) {
        if (ownership == null || ownership.length != boardSize * boardSize) {
            return null;
        }
        if (side == GoColor.BLACK) {
            return ownership.clone();
        }
        double[] out = new double[ownership.length];
        for (int i = 0; i < ownership.length; i++) {
            out[i] = -ownership[i];
        }
        return out;
    }

    // ------------------------------------------------------------------ 状态

    public Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("enabled", engine.isEnabled());
        m.put("configured", engine.isConfigured());
        m.put("state", engine.getState());
        m.put("available", engine.isRunning());
        m.put("version", engine.getVersion());
        m.put("model", engine.getModelName());
        m.put("executable", engine.getExecutable());
        m.put("lastError", engine.getLastError());
        m.put("maxCandidates", props.getMaxCandidates());
        Map<String, Object> limits = new LinkedHashMap<>();
        limits.put("analysis", limitMap(props.getAnalysis()));
        limits.put("scoring", limitMap(props.getScoring()));
        Map<String, Object> diffs = new LinkedHashMap<>();
        props.getDifficulties().forEach((k, v) -> diffs.put(k, limitMap(v)));
        limits.put("difficulties", diffs);
        m.put("limits", limits);
        return m;
    }

    private static Map<String, Object> limitMap(KataGoProperties.Limit l) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("maxVisits", l.getMaxVisits());
        m.put("maxTimeSeconds", l.getMaxTimeSeconds());
        return m;
    }

    /** 支持的难度列表（按配置顺序）。 */
    public List<String> difficulties() {
        return new ArrayList<>(props.getDifficulties().keySet());
    }

    // ------------------------------------------------------------------ 内部工具

    private void syncBoard(KataGoEngine.GtpSession s, int boardSize, double komi, List<MoveRecord> moves) {
        s.command("boardsize " + boardSize);
        s.command("clear_board");
        s.command("komi " + formatKomi(komi));
        if (moves != null) {
            for (MoveRecord m : moves) {
                if (m.pass()) {
                    s.command("play " + m.color().gtp() + " pass");
                } else {
                    s.command("play " + m.color().gtp() + " " + GtpCoords.toGtp(m.x(), m.y(), boardSize));
                }
            }
        }
    }

    private void setParams(KataGoEngine.GtpSession s, int maxVisits, double maxTimeSeconds) {
        s.command("kata-set-param maxVisits " + Math.max(1, maxVisits));
        s.command("kata-set-param maxTime " + formatKomi(Math.max(0.1, maxTimeSeconds)));
    }

    private static String formatKomi(double v) {
        String s = String.format(Locale.ROOT, "%.4f", v);
        // 去掉多余的尾随 0，但保留至少一位小数
        s = s.replaceAll("0+$", "");
        if (s.endsWith(".")) {
            s = s + "0";
        }
        return s;
    }
}
