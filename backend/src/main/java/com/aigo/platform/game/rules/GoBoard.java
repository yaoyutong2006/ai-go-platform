package com.aigo.platform.game.rules;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Random;

/**
 * 围棋棋盘与规则引擎：中国规则（数子法、贴目 7.5、禁止自杀、简单劫、PASS、连续两次 PASS 终局）。
 * <p>
 * 坐标：x 从左到右 0..size-1，y 从上到下 0..size-1。
 * 引擎只负责规则与局面，不依赖 Spring，可独立单元测试。
 */
public class GoBoard {

    public static final int MIN_SIZE = 9;
    public static final int MAX_SIZE = 19;
    public static final double DEFAULT_KOMI = 7.5;

    private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /** Zobrist 随机数表：位置 * 2 + 颜色，最后一个槽位表示轮到白方行棋。 */
    private static final long[] ZOBRIST = new long[MAX_SIZE * MAX_SIZE * 2 + 1];

    static {
        Random random = new Random(20261227L);
        for (int i = 0; i < ZOBRIST.length; i++) {
            ZOBRIST[i] = random.nextLong();
        }
    }

    private final int size;
    private GoColor[][] cells;
    private GoColor toPlay = GoColor.BLACK;
    private int blackCaptures = 0;
    private int whiteCaptures = 0;
    private int consecutivePasses = 0;
    private boolean gameOver = false;
    /** positionHistory.get(i) 为第 i 手结束后的局面哈希（含行棋方）。 */
    private final List<Long> positionHistory = new ArrayList<>();

    public GoBoard(int size) {
        if (size < MIN_SIZE || size > MAX_SIZE) {
            throw new IllegalArgumentException("不支持的棋盘大小: " + size);
        }
        this.size = size;
        this.cells = new GoColor[size][size];
        this.positionHistory.add(positionHash(cells, toPlay));
    }

    /**
     * 从落子记录重放出一盘棋的当前局面。
     */
    public static GoBoard replay(int size, List<MoveRecord> moves) {
        GoBoard board = new GoBoard(size);
        for (int i = 0; i < moves.size(); i++) {
            MoveRecord move = moves.get(i);
            if (move.color() != board.toPlay) {
                throw new IllegalStateException("对局记录异常：第 " + (i + 1) + " 手行棋方与轮次不一致");
            }
            try {
                apply(board, move);
            } catch (IllegalMoveException e) {
                throw new IllegalStateException("对局记录异常：第 " + (i + 1) + " 手非法（" + e.getMessage() + "）", e);
            }
        }
        return board;
    }

    /**
     * 把一条记录应用到棋盘上（PASS 或落子）。
     */
    public static void apply(GoBoard board, MoveRecord move) {
        if (move.pass()) {
            board.pass();
        } else {
            board.play(move.x(), move.y());
        }
    }

    public int size() {
        return size;
    }

    public GoColor toPlay() {
        return toPlay;
    }

    /** 返回指定位置棋子颜色，空点为 null。 */
    public GoColor cellAt(int x, int y) {
        return cells[y][x];
    }

    /** 返回棋盘深拷贝。 */
    public GoColor[][] snapshot() {
        return copyCells(cells);
    }

    public int blackCaptures() {
        return blackCaptures;
    }

    public int whiteCaptures() {
        return whiteCaptures;
    }

    public int consecutivePasses() {
        return consecutivePasses;
    }

    public boolean isGameOver() {
        return gameOver;
    }

    /** 已经进行的总手数（含 PASS）。 */
    public int moveCount() {
        return positionHistory.size() - 1;
    }

    /**
     * 在当前行棋方落子。
     *
     * @return 本手提掉的对方棋子数量
     * @throws IllegalMoveException 落子非法时抛出，message 为中文原因
     */
    public int play(int x, int y) {
        if (gameOver) {
            throw new IllegalMoveException(MoveError.GAME_OVER, "对局已结束");
        }
        if (x < 0 || x >= size || y < 0 || y >= size) {
            throw new IllegalMoveException(MoveError.OUT_OF_BOUNDS, "落子位置超出棋盘范围");
        }
        if (cells[y][x] != null) {
            throw new IllegalMoveException(MoveError.OCCUPIED, "该位置已有棋子");
        }

        GoColor me = toPlay;
        GoColor opponent = toPlay.opposite();
        GoColor[][] next = copyCells(cells);
        next[y][x] = me;

        int captured = 0;
        for (int[] dir : DIRS) {
            int nx = x + dir[0];
            int ny = y + dir[1];
            if (!inBounds(nx, ny) || next[ny][nx] != opponent) {
                continue;
            }
            Group group = group(next, nx, ny);
            if (group.liberties == 0) {
                for (int[] stone : group.stones) {
                    next[stone[1]][stone[0]] = null;
                }
                captured += group.stones.size();
            }
        }

        // 提子之后己方棋块仍无气 => 禁入点（禁止自杀）
        if (group(next, x, y).liberties == 0) {
            throw new IllegalMoveException(MoveError.SUICIDE, "禁入点：落子后该棋块无气");
        }

        // 简单劫：禁止立即恢复到对手落子前的局面
        long newHash = positionHash(next, opponent);
        if (positionHistory.size() >= 2 && newHash == positionHistory.get(positionHistory.size() - 2)) {
            throw new IllegalMoveException(MoveError.KO, "打劫：不能立即提回");
        }

        // 提交
        cells = next;
        if (me == GoColor.BLACK) {
            blackCaptures += captured;
        } else {
            whiteCaptures += captured;
        }
        toPlay = opponent;
        consecutivePasses = 0;
        positionHistory.add(newHash);
        return captured;
    }

    /**
     * 当前行棋方停一手。连续两次 PASS 后对局结束。
     */
    public void pass() {
        if (gameOver) {
            throw new IllegalMoveException(MoveError.GAME_OVER, "对局已结束");
        }
        consecutivePasses++;
        toPlay = toPlay.opposite();
        positionHistory.add(positionHash(cells, toPlay));
        if (consecutivePasses >= 2) {
            gameOver = true;
        }
    }

    private boolean inBounds(int x, int y) {
        return x >= 0 && x < size && y >= 0 && y < size;
    }

    private GoColor[][] copyCells(GoColor[][] source) {
        GoColor[][] copy = new GoColor[size][];
        for (int y = 0; y < size; y++) {
            copy[y] = source[y].clone();
        }
        return copy;
    }

    private record Group(List<int[]> stones, int liberties) {
    }

    private Group group(GoColor[][] board, int startX, int startY) {
        GoColor color = board[startY][startX];
        boolean[][] visited = new boolean[size][size];
        boolean[][] libertyCounted = new boolean[size][size];
        List<int[]> stones = new ArrayList<>();
        int liberties = 0;
        Deque<int[]> stack = new ArrayDeque<>();
        stack.push(new int[]{startX, startY});
        visited[startY][startX] = true;
        while (!stack.isEmpty()) {
            int[] point = stack.pop();
            stones.add(point);
            for (int[] dir : DIRS) {
                int nx = point[0] + dir[0];
                int ny = point[1] + dir[1];
                if (!inBounds(nx, ny)) {
                    continue;
                }
                if (board[ny][nx] == null) {
                    if (!libertyCounted[ny][nx]) {
                        libertyCounted[ny][nx] = true;
                        liberties++;
                    }
                } else if (board[ny][nx] == color && !visited[ny][nx]) {
                    visited[ny][nx] = true;
                    stack.push(new int[]{nx, ny});
                }
            }
        }
        return new Group(stones, liberties);
    }

    private long positionHash(GoColor[][] board, GoColor turn) {
        long hash = 0L;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                GoColor color = board[y][x];
                if (color != null) {
                    hash ^= ZOBRIST[(y * size + x) * 2 + color.ordinal()];
                }
            }
        }
        if (turn == GoColor.WHITE) {
            hash ^= ZOBRIST[ZOBRIST.length - 1];
        }
        return hash;
    }
}
