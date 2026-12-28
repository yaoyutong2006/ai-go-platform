package com.aigo.platform.ai;

import com.aigo.platform.game.rules.GtpCoords;
import com.aigo.platform.game.rules.Point;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 解析 KataGo GTP 扩展指令（kata-genmove_analyze / kata-search_analyze）返回的
 * "kata-analyze" 格式分析行。
 * <p>
 * 输出形如：
 * <pre>
 * info move Q16 visits 24 edgeVisits 24 utility 0.12 winrate 0.47 scoreMean 1.2 scoreStdev 11.0
 *      scoreLead 1.2 scoreSelfplay 1.1 prior 0.08 lcb 0.44 utilityLcb 0.1 weight 12.5 order 0 pv Q16 D4
 * info move D4 ... order 1 pv D4 Q16
 * rootInfo visits 57 utility 0.12 winrate 0.47 scoreMean 1.2 scoreStdev 11.0 scoreLead 1.2 ...
 * ownership -0.12 0.03 ...   （boardSize * boardSize 个数值）
 * play Q16
 * </pre>
 */
public final class KataGoAnalysisParser {

    private static final Set<String> MOVE_KEYS = Set.of(
            "move", "visits", "edgeVisits", "utility", "winrate", "scoreMean", "scoreStdev", "scoreLead",
            "scoreSelfplay", "noResultValue", "prior", "lcb", "utilityLcb", "weight", "isSymmetryOf",
            "order", "pv", "pvVisits", "pvEdgeVisits", "movesOwnership", "movesOwnershipStdev");

    private static final Set<String> ROOT_KEYS = Set.of(
            "visits", "utility", "winrate", "scoreMean", "scoreStdev", "scoreLead", "scoreSelfplay",
            "weight", "rawStWrError", "rawStScoreError", "rawVarTimeLeft", "noResultValue");

    private KataGoAnalysisParser() {
    }

    public static KataGoAnalysis parse(List<String> responseLines, int boardSize) {
        String infoLine = null;
        String best = null;
        for (String raw : responseLines) {
            String line = raw == null ? "" : raw.trim();
            if (line.startsWith("info ")) {
                infoLine = line;
            } else if (line.startsWith("play ")) {
                best = line.substring("play ".length()).trim();
            } else if (line.equalsIgnoreCase("pass") || line.equalsIgnoreCase("resign")) {
                best = line.toLowerCase(Locale.ROOT);
            }
        }
        if (infoLine == null) {
            throw new KataGoException("KataGo 未返回分析数据");
        }

        List<MoveBlock> blocks = new ArrayList<>();
        MoveBlock current = null;
        String section = null; // "move" | "root" | "ownership"
        boolean rootFound = false;
        int rootVisits = 0;
        double rootWinrate = 0.5;
        double rootScoreLead = 0.0;
        List<Double> ownershipValues = new ArrayList<>();

        String[] tokens = infoLine.split("\\s+");
        int i = 0;
        while (i < tokens.length) {
            String t = tokens[i];

            if ("info".equals(t) && i + 2 < tokens.length && "move".equals(tokens[i + 1])) {
                current = new MoveBlock();
                current.move = tokens[i + 2];
                current.order = blocks.size();
                blocks.add(current);
                section = "move";
                i += 3;
                continue;
            }
            if ("rootInfo".equals(t)) {
                section = "root";
                rootFound = true;
                i++;
                continue;
            }
            if ("ownership".equals(t)) {
                section = "ownership";
                i++;
                continue;
            }

            if ("ownership".equals(section)) {
                try {
                    ownershipValues.add(Double.parseDouble(t));
                    i++;
                    continue;
                } catch (NumberFormatException e) {
                    section = null;
                    // 不消耗该 token，交给下一轮按普通关键字处理
                    continue;
                }
            }

            if ("root".equals(section)) {
                if (i + 1 >= tokens.length) {
                    break;
                }
                String v = tokens[i + 1];
                switch (t) {
                    case "visits" -> rootVisits = (int) parseNumber(v, 0);
                    case "winrate" -> rootWinrate = parseNumber(v, 0.5);
                    case "scoreLead" -> rootScoreLead = parseNumber(v, 0.0);
                    default -> {
                    }
                }
                i += 2;
                continue;
            }

            if ("move".equals(section) && current != null) {
                if ("pv".equals(t)) {
                    int j = i + 1;
                    List<String> pv = new ArrayList<>();
                    while (j < tokens.length && !isBoundary(tokens[j])) {
                        pv.add(tokens[j]);
                        j++;
                    }
                    current.pv = pv;
                    i = j;
                    continue;
                }
                if (MOVE_KEYS.contains(t)) {
                    if (i + 1 >= tokens.length) {
                        break;
                    }
                    String v = tokens[i + 1];
                    switch (t) {
                        case "visits" -> current.visits = (int) parseNumber(v, 0);
                        case "winrate" -> current.winrate = parseNumber(v, 0.5);
                        case "scoreLead" -> current.scoreLead = parseNumber(v, 0.0);
                        case "prior" -> current.prior = parseNumber(v, 0.0);
                        case "order" -> current.order = (int) parseNumber(v, current.order);
                        default -> {
                        }
                    }
                    i += 2;
                    continue;
                }
            }
            i++;
        }

        List<MoveBlock> sorted = new ArrayList<>(blocks);
        sorted.sort(Comparator.comparingInt(b -> b.order));

        List<KataGoMoveInfo> candidates = new ArrayList<>();
        for (MoveBlock block : sorted) {
            KataGoMoveInfo info = toMoveInfo(block, boardSize);
            if (info != null) {
                candidates.add(info);
            }
        }

        if (!rootFound && !candidates.isEmpty()) {
            KataGoMoveInfo top = candidates.get(0);
            rootVisits = top.visits();
            rootWinrate = top.winrate();
            rootScoreLead = top.scoreLead();
        }

        double[] ownership = null;
        if (!ownershipValues.isEmpty()) {
            ownership = new double[ownershipValues.size()];
            for (int k = 0; k < ownershipValues.size(); k++) {
                ownership[k] = ownershipValues.get(k);
            }
        }

        String bestMove = best;
        if (bestMove == null && !candidates.isEmpty()) {
            bestMove = candidates.get(0).move();
        }
        boolean pass = bestMove != null && bestMove.equalsIgnoreCase("pass");
        boolean resign = bestMove != null && bestMove.equalsIgnoreCase("resign");
        if (bestMove != null && !pass && !resign) {
            bestMove = bestMove.toUpperCase(Locale.ROOT);
        }

        return new KataGoAnalysis(rootVisits, rootWinrate, rootScoreLead, ownership, candidates, bestMove, pass, resign);
    }

    private static boolean isBoundary(String token) {
        return "info".equals(token)
                || "rootInfo".equals(token)
                || "ownership".equals(token)
                || MOVE_KEYS.contains(token)
                || ROOT_KEYS.contains(token);
    }

    private static KataGoMoveInfo toMoveInfo(MoveBlock block, int size) {
        if (block.move == null) {
            return null;
        }
        String move = block.move;
        boolean pass = move.equalsIgnoreCase("pass");
        Integer x = null;
        Integer y = null;
        if (!pass) {
            if (move.equalsIgnoreCase("resign")) {
                return null;
            }
            try {
                Point p = GtpCoords.fromGtp(move, size);
                x = p.x();
                y = p.y();
                move = GtpCoords.toGtp(x, y, size);
            } catch (RuntimeException e) {
                return null;
            }
        } else {
            move = "pass";
        }
        return new KataGoMoveInfo(
                move, x, y, pass,
                block.visits, block.winrate, block.scoreLead, block.prior,
                block.order, List.copyOf(block.pv)
        );
    }

    private static double parseNumber(String token, double fallback) {
        try {
            return Double.parseDouble(token);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static final class MoveBlock {
        String move;
        int visits;
        double winrate = 0.5;
        double scoreLead = 0.0;
        double prior = 0.0;
        int order = 0;
        List<String> pv = List.of();
    }
}
