package com.aigo.platform.game.rules;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;

/**
 * 中国规则数子法（面积计分）：活子 + 围住的空点，黑方减白方并计入贴目。
 * 终局时先把双方公认的死子从棋盘上拿掉再数子。
 */
public final class GoScorer {

    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private GoScorer() {
    }

    /**
     * @param size       棋盘大小
     * @param board      终局棋盘（不会被修改）
     * @param komi       贴目（白方所得）
     * @param deadStones 死子坐标集合（可空）
     */
    public static ScoreResult score(int size, GoColor[][] board, double komi, Set<Point> deadStones) {
        GoColor[][] cells = new GoColor[size][];
        for (int y = 0; y < size; y++) {
            cells[y] = board[y].clone();
        }

        List<Point> deadBlack = new ArrayList<>();
        List<Point> deadWhite = new ArrayList<>();
        if (deadStones != null) {
            for (Point p : deadStones) {
                if (p.x() < 0 || p.x() >= size || p.y() < 0 || p.y() >= size) {
                    continue;
                }
                GoColor color = cells[p.y()][p.x()];
                if (color == null) {
                    continue;
                }
                if (color == GoColor.BLACK) {
                    deadBlack.add(p);
                } else {
                    deadWhite.add(p);
                }
                cells[p.y()][p.x()] = null;
            }
        }

        int blackStones = 0;
        int whiteStones = 0;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (cells[y][x] == GoColor.BLACK) {
                    blackStones++;
                } else if (cells[y][x] == GoColor.WHITE) {
                    whiteStones++;
                }
            }
        }

        int blackTerritory = 0;
        int whiteTerritory = 0;
        int neutralPoints = 0;
        boolean[][] visited = new boolean[size][size];
        for (int sy = 0; sy < size; sy++) {
            for (int sx = 0; sx < size; sx++) {
                if (cells[sy][sx] != null || visited[sy][sx]) {
                    continue;
                }
                int regionSize = 0;
                boolean touchesBlack = false;
                boolean touchesWhite = false;
                Deque<int[]> queue = new ArrayDeque<>();
                queue.add(new int[]{sx, sy});
                visited[sy][sx] = true;
                while (!queue.isEmpty()) {
                    int[] p = queue.poll();
                    regionSize++;
                    for (int[] dir : DIRS) {
                        int nx = p[0] + dir[0];
                        int ny = p[1] + dir[1];
                        if (nx < 0 || nx >= size || ny < 0 || ny >= size) {
                            continue;
                        }
                        GoColor c = cells[ny][nx];
                        if (c == null) {
                            if (!visited[ny][nx]) {
                                visited[ny][nx] = true;
                                queue.add(new int[]{nx, ny});
                            }
                        } else if (c == GoColor.BLACK) {
                            touchesBlack = true;
                        } else {
                            touchesWhite = true;
                        }
                    }
                }
                if (touchesBlack && !touchesWhite) {
                    blackTerritory += regionSize;
                } else if (touchesWhite && !touchesBlack) {
                    whiteTerritory += regionSize;
                } else {
                    neutralPoints += regionSize;
                }
            }
        }

        double blackTotal = blackStones + blackTerritory;
        double whiteTotal = whiteStones + whiteTerritory + komi;
        String winner;
        double margin;
        if (Math.abs(blackTotal - whiteTotal) < 1e-9) {
            winner = "DRAW";
            margin = 0;
        } else if (blackTotal > whiteTotal) {
            winner = "BLACK";
            margin = blackTotal - whiteTotal;
        } else {
            winner = "WHITE";
            margin = whiteTotal - blackTotal;
        }

        return new ScoreResult(
                blackStones, whiteStones,
                blackTerritory, whiteTerritory, neutralPoints,
                komi, blackTotal, whiteTotal,
                winner, margin, deadBlack, deadWhite
        );
    }
}
