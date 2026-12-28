package com.aigo.platform.game;

import com.aigo.platform.ai.KataGoAnalysis;
import com.aigo.platform.ai.KataGoException;
import com.aigo.platform.ai.KataGoMoveInfo;
import com.aigo.platform.ai.KataGoProperties;
import com.aigo.platform.ai.KataGoService;
import com.aigo.platform.common.ApiException;
import com.aigo.platform.game.dto.AnalysisDto;
import com.aigo.platform.game.dto.CandidateDto;
import com.aigo.platform.game.dto.CreateGameRequest;
import com.aigo.platform.game.dto.GameStateResponse;
import com.aigo.platform.game.dto.GameSummary;
import com.aigo.platform.game.dto.MoveDto;
import com.aigo.platform.game.dto.PlayMoveRequest;
import com.aigo.platform.game.dto.ScoreDetail;
import com.aigo.platform.game.rules.GoBoard;
import com.aigo.platform.game.rules.GoColor;
import com.aigo.platform.game.rules.GoScorer;
import com.aigo.platform.game.rules.GtpCoords;
import com.aigo.platform.game.rules.IllegalMoveException;
import com.aigo.platform.game.rules.MoveRecord;
import com.aigo.platform.game.rules.Point;
import com.aigo.platform.game.rules.ScoreResult;
import com.aigo.platform.user.SysUser;
import com.aigo.platform.user.UserRepository;
import com.aigo.platform.user.UserStatisticsService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * 对局核心服务：创建对局、人机落子、停一手、悔棋、认输、终局数子、形势分析、SGF 与战绩。
 * <p>
 * 一致性策略：
 * - 同一对局的所有写操作在一把按 gameId 分配的可重入锁内串行执行；
 * - 局面永远由 go_move 重放得到（GoBoard.replay），不单独持久化棋盘；
 * - 调用 KataGo 的耗时搜索不放在数据库事务里，只有落库阶段才开启短事务（TransactionTemplate）。
 */
@Service
public class GameService {

    private static final Logger log = LoggerFactory.getLogger(GameService.class);

    public static final String STATUS_PLAYING = "PLAYING";
    public static final String STATUS_FINISHED = "FINISHED";
    private static final String PLAYER_HUMAN = "HUMAN";
    private static final String PLAYER_AI = "AI";
    private static final Set<Integer> SUPPORTED_SIZES = Set.of(9, 13, 19);
    /** ownership 绝对值超过该阈值才判定为死子 */
    private static final double OWNERSHIP_DEAD_THRESHOLD = 0.5;
    private static final int MAX_LISTED_GAMES = 50;

    private final GoGameRepository games;
    private final GoMoveRepository moves;
    private final AiAnalysisRepository analyses;
    private final UserRepository users;
    private final UserStatisticsService userStats;
    private final KataGoService kataGo;
    private final KataGoProperties kataGoProps;
    private final SgfService sgfService;
    private final TransactionTemplate tx;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<Long, ReentrantLock> locks = new ConcurrentHashMap<>();

    public GameService(GoGameRepository games,
                       GoMoveRepository moves,
                       AiAnalysisRepository analyses,
                       UserRepository users,
                       UserStatisticsService userStats,
                       KataGoService kataGo,
                       KataGoProperties kataGoProps,
                       SgfService sgfService,
                       TransactionTemplate tx,
                       ObjectMapper objectMapper) {
        this.games = games;
        this.moves = moves;
        this.analyses = analyses;
        this.users = users;
        this.userStats = userStats;
        this.kataGo = kataGo;
        this.kataGoProps = kataGoProps;
        this.sgfService = sgfService;
        this.tx = tx;
        this.objectMapper = objectMapper;
    }

    // ------------------------------------------------------------------ 创建对局

    public GameStateResponse createGame(String username, CreateGameRequest req) {
        SysUser user = resolveUser(username);
        if (req == null) {
            throw ApiException.badRequest("请求体不能为空");
        }
        if (req.boardSize() == null || !SUPPORTED_SIZES.contains(req.boardSize())) {
            throw ApiException.badRequest("棋盘大小仅支持 9、13 或 19 路");
        }
        int size = req.boardSize();
        String difficulty = normalizeDifficulty(req.difficulty());
        GoColor humanColor;
        if (req.color() == null || req.color().isBlank()) {
            humanColor = GoColor.BLACK;
        } else {
            try {
                humanColor = GoColor.parse(req.color());
            } catch (IllegalArgumentException e) {
                throw ApiException.badRequest("无效的执子颜色，可选 black 或 white");
            }
        }

        LocalDateTime now = LocalDateTime.now();
        GoGame game = new GoGame();
        game.setUserId(user.getId());
        game.setBoardSize(size);
        game.setRuleType("CHINESE");
        game.setKomi(BigDecimal.valueOf(GoBoard.DEFAULT_KOMI));
        game.setBlackPlayer(humanColor == GoColor.BLACK ? PLAYER_HUMAN : PLAYER_AI);
        game.setWhitePlayer(humanColor == GoColor.WHITE ? PLAYER_HUMAN : PLAYER_AI);
        game.setDifficulty(difficulty);
        game.setStatus(STATUS_PLAYING);
        game.setCreatedAt(now);
        game.setUpdatedAt(now);

        List<MoveRecord> records = new ArrayList<>();
        AnalysisDto openingAnalysis = null;
        if (humanColor == GoColor.WHITE) {
            // 人类执白：AI 执黑先行。先让引擎给出第一手（失败则 503，不产生任何落库数据）
            KataGoService.AiMove aiMove = requestAiMove(size, GoBoard.DEFAULT_KOMI, List.of(), GoColor.BLACK, difficulty);
            records.add(recordOf(GoColor.BLACK, aiMove));
            openingAnalysis = analysisAfterAiMove(aiMove, GoColor.BLACK, 1, difficulty);
        }
        game.setSgf(sgfService.build(game, records, user.getUsername()));

        final List<MoveRecord> finalRecords = records;
        final AnalysisDto finalOpening = openingAnalysis;
        GoGame saved = tx.execute(status -> {
            GoGame g = games.save(game);
            if (!finalRecords.isEmpty()) {
                moves.save(toEntity(g.getId(), 1, finalRecords.get(0)));
            }
            if (finalOpening != null) {
                saveAnalysis(g.getId(), finalOpening);
            }
            return g;
        });
        return buildState(saved, finalRecords, finalOpening);
    }

    // ------------------------------------------------------------------ 落子 / 停一手

    public GameStateResponse playMove(String username, Long gameId, PlayMoveRequest req) {
        SysUser user = resolveUser(username);
        if (req == null || req.x() == null || req.y() == null) {
            throw ApiException.badRequest("缺少落子坐标 x、y");
        }
        return withLock(gameId, () -> {
            GoGame game = loadOwnedGame(gameId, user.getId());
            requirePlaying(game);
            List<MoveRecord> records = loadRecords(gameId);
            int size = game.getBoardSize();
            GoColor humanColor = humanColor(game);
            GoBoard board = GoBoard.replay(size, records);
            if (board.toPlay() != humanColor) {
                throw ApiException.conflict("当前不是你的回合，请稍候");
            }
            try {
                board.play(req.x(), req.y());
            } catch (IllegalMoveException e) {
                throw ApiException.badRequest(e.getMessage());
            }
            List<MoveRecord> afterHuman = new ArrayList<>(records);
            afterHuman.add(MoveRecord.play(humanColor, req.x(), req.y()));
            return applyAiReplyAndPersist(game, board, afterHuman, humanColor, user);
        });
    }

    public GameStateResponse pass(String username, Long gameId) {
        SysUser user = resolveUser(username);
        return withLock(gameId, () -> {
            GoGame game = loadOwnedGame(gameId, user.getId());
            requirePlaying(game);
            List<MoveRecord> records = loadRecords(gameId);
            int size = game.getBoardSize();
            GoColor humanColor = humanColor(game);
            GoBoard board = GoBoard.replay(size, records);
            if (board.toPlay() != humanColor) {
                throw ApiException.conflict("当前不是你的回合，请稍候");
            }
            board.pass();
            List<MoveRecord> afterHuman = new ArrayList<>(records);
            MoveRecord humanPass = MoveRecord.pass(humanColor);
            afterHuman.add(humanPass);
            if (board.isGameOver()) {
                // 连续两次停一手（AI 上一手已停一手）：直接进入终局数子
                return persistAndBuild(game, afterHuman, List.of(humanPass), board, null, user);
            }
            return applyAiReplyAndPersist(game, board, afterHuman, humanColor, user);
        });
    }

    /**
     * 人类落子 / 停一手后轮到 AI：请求 KataGo 走一步，然后统一落库。
     *
     * @param board            已经应用了人类这手棋的局面
     * @param recordsAfterHuman 含人类这手棋的完整记录
     */
    private GameStateResponse applyAiReplyAndPersist(GoGame game, GoBoard board, List<MoveRecord> recordsAfterHuman,
                                                    GoColor humanColor, SysUser user) {
        int size = game.getBoardSize();
        double komi = game.getKomi().doubleValue();
        GoColor aiColor = humanColor.opposite();
        String difficulty = game.getDifficulty();

        // 耗时搜索：不占用数据库事务
        KataGoService.AiMove aiMove = requestAiMove(size, komi, recordsAfterHuman, aiColor, difficulty);

        MoveRecord aiRecord = recordOf(aiColor, aiMove);
        try {
            if (aiMove.pass()) {
                board.pass();
            } else {
                board.play(aiMove.x(), aiMove.y());
            }
        } catch (IllegalMoveException e) {
            log.warn("AI 返回非法落子: game={}, move={}, reason={}", game.getId(), aiMove.gtp(), e.getMessage());
            throw ApiException.serviceUnavailable("AI 引擎返回了不合法的落子（" + e.getMessage() + "），本手棋未保存，请重试");
        }

        List<MoveRecord> all = new ArrayList<>(recordsAfterHuman);
        all.add(aiRecord);
        AnalysisDto analysis = analysisAfterAiMove(aiMove, aiColor, all.size(), difficulty);
        List<MoveRecord> newRecords = List.of(recordsAfterHuman.get(recordsAfterHuman.size() - 1), aiRecord);
        return persistAndBuild(game, all, newRecords, board, analysis, user);
    }

    // ------------------------------------------------------------------ 悔棋 / 认输

    public GameStateResponse undo(String username, Long gameId) {
        SysUser user = resolveUser(username);
        return withLock(gameId, () -> {
            GoGame game = loadOwnedGame(gameId, user.getId());
            requirePlaying(game);
            List<MoveRecord> records = loadRecords(gameId);
            GoColor humanColor = humanColor(game);
            if (records.size() < 2) {
                throw ApiException.conflict("还没有可以悔的棋");
            }
            // 撤掉末尾的 AI 应手，再撤掉人类自己的上一手
            int target = records.size();
            while (target > 0 && records.get(target - 1).color() != humanColor) {
                target--;
            }
            if (target > 0) {
                target--;
            }
            if (target >= records.size()) {
                throw ApiException.conflict("还没有可以悔的棋");
            }
            List<MoveRecord> remaining = new ArrayList<>(records.subList(0, target));
            GoBoard board = GoBoard.replay(game.getBoardSize(), remaining);
            if (board.isGameOver()) {
                throw ApiException.conflict("悔棋后的局面已经结束");
            }
            game.setUpdatedAt(LocalDateTime.now());
            game.setSgf(sgfService.build(game, remaining, user.getUsername()));
            final int keep = target;
            tx.executeWithoutResult(status -> {
                if (keep == 0) {
                    moves.deleteByGameId(gameId);
                } else {
                    moves.deleteAfter(gameId, keep);
                }
                analyses.deleteAfter(gameId, keep);
                games.save(game);
            });
            return buildState(game, remaining, loadLatestAnalysis(gameId));
        });
    }

    public GameStateResponse resign(String username, Long gameId) {
        SysUser user = resolveUser(username);
        return withLock(gameId, () -> {
            GoGame game = loadOwnedGame(gameId, user.getId());
            requirePlaying(game);
            List<MoveRecord> records = loadRecords(gameId);
            GoColor humanColor = humanColor(game);
            GoColor winner = humanColor.opposite();
            game.setStatus(STATUS_FINISHED);
            game.setResult((winner == GoColor.BLACK ? "B" : "W") + "+R");
            game.setScoreDetail(null);
            game.setUpdatedAt(LocalDateTime.now());
            game.setSgf(sgfService.build(game, records, user.getUsername()));
            tx.executeWithoutResult(status -> {
                games.save(game);
                userStats.recordResult(game.getUserId(), humanColor, winner.name());
            });
            return buildState(game, records, loadLatestAnalysis(gameId));
        });
    }

    // ------------------------------------------------------------------ 形势分析

    /**
     * 用 KataGo 分析局面（kata-search_analyze，不改动棋盘）。
     *
     * @param moveNumber 要分析的局面对应手数（0 表示空盘，null 表示当前局面）
     */
    public GameStateResponse analyze(String username, Long gameId, Integer moveNumber) {
        SysUser user = resolveUser(username);
        return withLock(gameId, () -> {
            GoGame game = loadOwnedGame(gameId, user.getId());
            List<MoveRecord> records = loadRecords(gameId);
            int size = game.getBoardSize();
            double komi = game.getKomi().doubleValue();
            int target = moveNumber == null ? records.size() : moveNumber;
            if (target < 0 || target > records.size()) {
                throw ApiException.badRequest("moveNumber 超出范围（0 ~ " + records.size() + "）");
            }
            List<MoveRecord> prefix = List.copyOf(records.subList(0, target));
            GoBoard board = GoBoard.replay(size, prefix);
            GoColor side = board.toPlay();

            KataGoAnalysis raw;
            try {
                raw = kataGo.analyzePosition(size, komi, prefix, side);
            } catch (KataGoException e) {
                throw ApiException.serviceUnavailable("AI 引擎暂不可用：" + e.getMessage());
            }
            AnalysisDto analysis = analysisFromRaw(raw, side, target, "ANALYSIS", explainPosition(raw, side));
            if (target == records.size()) {
                tx.executeWithoutResult(status -> saveAnalysis(game.getId(), analysis));
            }
            return buildState(game, records, analysis);
        });
    }

    // ------------------------------------------------------------------ 查询

    public GameStateResponse getGame(String username, Long gameId) {
        SysUser user = resolveUser(username);
        return withLock(gameId, () -> {
            GoGame game = loadOwnedGame(gameId, user.getId());
            List<MoveRecord> records = loadRecords(gameId);
            return buildState(game, records, loadLatestAnalysis(gameId));
        });
    }

    public String getSgf(String username, Long gameId) {
        SysUser user = resolveUser(username);
        return withLock(gameId, () -> {
            GoGame game = loadOwnedGame(gameId, user.getId());
            String sgf = game.getSgf();
            if (sgf == null || sgf.isBlank()) {
                sgf = sgfService.build(game, loadRecords(gameId), user.getUsername());
            }
            return sgf;
        });
    }

    public List<GameSummary> listGames(String username) {
        SysUser user = resolveUser(username);
        List<GoGame> list = games.findByUserIdOrderByIdDesc(user.getId(), PageRequest.of(0, MAX_LISTED_GAMES));
        if (list.isEmpty()) {
            return List.of();
        }
        List<Long> ids = list.stream().map(GoGame::getId).toList();
        Map<Long, Long> counts = new HashMap<>();
        for (GoMoveRepository.GameMoveCount c : moves.countByGameIds(ids)) {
            counts.put(c.getGameId(), c.getTotal());
        }
        List<GameSummary> out = new ArrayList<>(list.size());
        for (GoGame g : list) {
            out.add(new GameSummary(
                    g.getId(), g.getBoardSize(), g.getDifficulty(), g.getStatus(),
                    g.getBlackPlayer(), g.getWhitePlayer(), humanColor(g).name(),
                    g.getResult(), winnerOf(g.getResult()),
                    counts.getOrDefault(g.getId(), 0L).intValue(),
                    iso(g.getCreatedAt()), iso(g.getUpdatedAt())
            ));
        }
        return out;
    }

    // ------------------------------------------------------------------ 落库 + 终局

    /**
     * 把新增的落子、分析、对局状态与（若已终局）数子结果 / 战绩在同一个短事务中落库，并返回最新状态。
     */
    private GameStateResponse persistAndBuild(GoGame game, List<MoveRecord> all, List<MoveRecord> newRecords,
                                              GoBoard board, AnalysisDto newAnalysis, SysUser user) {
        boolean finishedNow = false;
        String finalWinner = null;
        if (board.isGameOver() && !STATUS_FINISHED.equals(game.getStatus())) {
            finalWinner = finalizeByScoring(game, all, board);
            finishedNow = true;
        }
        game.setUpdatedAt(LocalDateTime.now());
        game.setSgf(sgfService.build(game, all, user.getUsername()));
        final boolean recordStats = finishedNow;
        final String winner = finalWinner;
        final int startNumber = all.size() - newRecords.size() + 1;

        tx.executeWithoutResult(status -> {
            List<GoMove> entities = new ArrayList<>(newRecords.size());
            for (int i = 0; i < newRecords.size(); i++) {
                entities.add(toEntity(game.getId(), startNumber + i, newRecords.get(i)));
            }
            moves.saveAll(entities);
            if (newAnalysis != null) {
                saveAnalysis(game.getId(), newAnalysis);
            }
            games.save(game);
            if (recordStats) {
                userStats.recordResult(game.getUserId(), humanColor(game), winner);
            }
        });
        return buildState(game, all, newAnalysis != null ? newAnalysis : loadLatestAnalysis(game.getId()));
    }

    /**
     * 终局数子：先用 KataGo ownership 识别双方死子（|ownership| > 0.5），再按中国规则数子。
     * 引擎不可用时退化为“不判死子”的直接数子。返回胜方（BLACK / WHITE / DRAW）。
     */
    private String finalizeByScoring(GoGame game, List<MoveRecord> all, GoBoard board) {
        int size = game.getBoardSize();
        double komi = game.getKomi().doubleValue();
        GoColor[][] cells = board.snapshot();
        boolean ownershipUsed = false;
        Set<Point> dead = new HashSet<>();
        try {
            double[] ownership = kataGo.ownershipBlack(size, komi, all, board.toPlay());
            if (ownership != null) {
                ownershipUsed = true;
                for (int y = 0; y < size; y++) {
                    for (int x = 0; x < size; x++) {
                        GoColor c = cells[y][x];
                        double own = ownership[y * size + x];
                        if (c == GoColor.BLACK && own < -OWNERSHIP_DEAD_THRESHOLD) {
                            dead.add(new Point(x, y));
                        } else if (c == GoColor.WHITE && own > OWNERSHIP_DEAD_THRESHOLD) {
                            dead.add(new Point(x, y));
                        }
                    }
                }
            }
        } catch (KataGoException e) {
            log.warn("终局死子判断失败，按无死子直接数子：game={}, reason={}", game.getId(), e.getMessage());
        }
        ScoreResult sr = GoScorer.score(size, cells, komi, dead);
        ScoreDetail detail = ScoreDetail.from(sr, size, ownershipUsed);
        game.setStatus(STATUS_FINISHED);
        game.setResult(sr.resultString());
        game.setScoreDetail(toJson(detail));
        return sr.winner();
    }

    // ------------------------------------------------------------------ 构建返回体

    private GameStateResponse buildState(GoGame game, List<MoveRecord> records, AnalysisDto analysis) {
        int size = game.getBoardSize();
        GoBoard board = new GoBoard(size);
        List<MoveDto> moveDtos = new ArrayList<>(records.size());
        for (int i = 0; i < records.size(); i++) {
            MoveRecord r = records.get(i);
            int captured = 0;
            if (r.pass()) {
                board.pass();
            } else {
                try {
                    captured = board.play(r.x(), r.y());
                } catch (IllegalMoveException e) {
                    throw new IllegalStateException("对局记录异常：第 " + (i + 1) + " 手非法（" + e.getMessage() + "）", e);
                }
            }
            String gtp = r.pass() ? "pass" : GtpCoords.toGtp(r.x(), r.y(), size);
            moveDtos.add(new MoveDto(i + 1, r.color().name(), r.x(), r.y(), r.pass(), gtp, captured));
        }

        List<String> boardList = new ArrayList<>(size * size);
        GoColor[][] cells = board.snapshot();
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                boardList.add(cells[y][x] == null ? null : cells[y][x].code());
            }
        }

        ScoreDetail scoreDetail = null;
        if (game.getScoreDetail() != null && !game.getScoreDetail().isBlank()) {
            try {
                scoreDetail = objectMapper.readValue(game.getScoreDetail(), ScoreDetail.class);
            } catch (Exception e) {
                log.warn("解析终局数子明细失败：game={}, reason={}", game.getId(), e.getMessage());
            }
        }

        boolean over = board.isGameOver() || STATUS_FINISHED.equals(game.getStatus());
        return new GameStateResponse(
                game.getId(), size, game.getKomi().doubleValue(), game.getRuleType(), game.getDifficulty(),
                game.getStatus(), game.getResult(), winnerOf(game.getResult()), humanColor(game).name(),
                game.getBlackPlayer(), game.getWhitePlayer(),
                over ? null : board.toPlay().name(), over,
                records.size(), board.blackCaptures(), board.whiteCaptures(), board.consecutivePasses(),
                boardList, moveDtos, scoreDetail, analysis,
                iso(game.getCreatedAt()), iso(game.getUpdatedAt())
        );
    }

    // ------------------------------------------------------------------ KataGo 结果 → AnalysisDto

    private KataGoService.AiMove requestAiMove(int size, double komi, List<MoveRecord> records, GoColor aiColor, String difficulty) {
        try {
            return kataGo.genMove(size, komi, records, aiColor, difficulty);
        } catch (KataGoException e) {
            log.warn("KataGo 落子失败：{}", e.getMessage());
            throw ApiException.serviceUnavailable("AI 引擎暂不可用：" + e.getMessage());
        }
    }

    /**
     * AI 落子后的评估：以 AI 所选候选点的子节点评估作为落子后的局面评估（黑方视角），
     * 候选点列表保持 AI 落子前看到的顺序。
     */
    private AnalysisDto analysisAfterAiMove(KataGoService.AiMove aiMove, GoColor aiColor, int moveNumber, String difficulty) {
        KataGoAnalysis raw = aiMove.analysis();
        List<CandidateDto> candidates = toCandidates(raw, aiColor);
        boolean pass = aiMove.pass();
        String bestMove = pass ? "pass" : aiMove.gtp();

        CandidateDto chosen = null;
        for (CandidateDto c : candidates) {
            if (pass && c.pass()) {
                chosen = c;
                break;
            }
            if (!pass && !c.pass() && bestMove.equals(c.move())) {
                chosen = c;
                break;
            }
        }
        double wr;
        double lead;
        if (chosen != null) {
            wr = chosen.winrate();
            lead = chosen.scoreLead();
        } else {
            wr = round4(clamp01(KataGoService.toBlackWinrate(raw.winrate(), aiColor)));
            lead = round3(KataGoService.toBlackScoreLead(raw.scoreLead(), aiColor));
        }
        String explanation = explainAiMove(bestMove, pass, wr, lead, difficulty);
        return new AnalysisDto(moveNumber, raw.visits(), wr, lead, bestMove,
                aiMove.x(), aiMove.y(), pass, candidates, explanation, "AI_MOVE");
    }

    private AnalysisDto analysisFromRaw(KataGoAnalysis raw, GoColor side, int moveNumber, String source, String explanation) {
        List<CandidateDto> candidates = toCandidates(raw, side);
        double wr = round4(clamp01(KataGoService.toBlackWinrate(raw.winrate(), side)));
        double lead = round3(KataGoService.toBlackScoreLead(raw.scoreLead(), side));
        boolean pass = raw.pass();
        String bestMove;
        Integer bx = null;
        Integer by = null;
        if (pass) {
            bestMove = "pass";
        } else if (!candidates.isEmpty() && !raw.resign()) {
            CandidateDto top = candidates.get(0);
            bestMove = top.move();
            bx = top.x();
            by = top.y();
            pass = top.pass();
        } else if (raw.bestMove() != null && !raw.resign()) {
            bestMove = raw.bestMove();
        } else {
            bestMove = null;
        }
        return new AnalysisDto(moveNumber, raw.visits(), wr, lead, bestMove, bx, by, pass, candidates, explanation, source);
    }

    private List<CandidateDto> toCandidates(KataGoAnalysis raw, GoColor side) {
        List<CandidateDto> out = new ArrayList<>();
        if (raw.candidates() == null) {
            return out;
        }
        int max = Math.max(1, kataGoProps.getMaxCandidates());
        for (KataGoMoveInfo c : raw.candidates()) {
            if (out.size() >= max) {
                break;
            }
            out.add(new CandidateDto(
                    c.pass() ? "pass" : c.move(),
                    c.x(), c.y(), c.pass(),
                    c.visits(),
                    round4(clamp01(KataGoService.toBlackWinrate(c.winrate(), side))),
                    round3(KataGoService.toBlackScoreLead(c.scoreLead(), side)),
                    round4(c.prior()),
                    c.pv() == null ? List.of() : c.pv()
            ));
        }
        return out;
    }

    // ------------------------------------------------------------------ 文案

    private static String explainAiMove(String bestMove, boolean pass, double blackWinrate, double blackScoreLead, String difficulty) {
        String diff = difficultyLabel(difficulty);
        String wr = percent(blackWinrate);
        String lead = leadText(blackScoreLead);
        if (pass) {
            return String.format(Locale.ROOT, "AI（%s）选择停一手（pass）。当前%s（黑方胜率 %s）。", diff, lead, wr);
        }
        return String.format(Locale.ROOT, "AI（%s）选择 %s。落子后%s（黑方胜率 %s）。", diff, bestMove, lead, wr);
    }

    private static String explainPosition(KataGoAnalysis raw, GoColor side) {
        double wr = clamp01(KataGoService.toBlackWinrate(raw.winrate(), side));
        double lead = KataGoService.toBlackScoreLead(raw.scoreLead(), side);
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT, "轮到%s行棋。当前%s（黑方胜率 %s）。", side.label(), leadText(lead), percent(wr)));
        List<KataGoMoveInfo> cands = raw.candidates();
        if (cands != null && !cands.isEmpty()) {
            KataGoMoveInfo top = cands.get(0);
            sb.append("KataGo 推荐 ").append(top.pass() ? "停一手（pass）" : top.move()).append("。");
            int n = Math.min(3, cands.size());
            if (n > 1) {
                List<String> others = new ArrayList<>();
                for (int i = 1; i < n; i++) {
                    KataGoMoveInfo c = cands.get(i);
                    double cwr = clamp01(KataGoService.toBlackWinrate(c.winrate(), side));
                    double clead = KataGoService.toBlackScoreLead(c.scoreLead(), side);
                    others.add(String.format(Locale.ROOT, "%s（%s，黑方胜率 %s）",
                            c.pass() ? "pass" : c.move(), leadText(clead), percent(cwr)));
                }
                sb.append("次选：").append(String.join("；", others)).append("。");
            }
        } else if (raw.bestMove() != null) {
            sb.append("KataGo 推荐 ").append(raw.pass() ? "停一手（pass）" : raw.bestMove()).append("。");
        }
        return sb.toString();
    }

    private static String percent(double v) {
        return String.format(Locale.ROOT, "%.1f%%", v * 100.0);
    }

    private static String leadText(double blackLead) {
        if (Math.abs(blackLead) < 0.05) {
            return "双方形势接近";
        }
        return blackLead > 0
                ? String.format(Locale.ROOT, "黑方领先 %.1f 目", blackLead)
                : String.format(Locale.ROOT, "白方领先 %.1f 目", -blackLead);
    }

    private static String difficultyLabel(String difficulty) {
        if (difficulty == null) {
            return "中等";
        }
        return switch (difficulty.toLowerCase(Locale.ROOT)) {
            case "easy" -> "简单";
            case "hard" -> "困难";
            default -> "中等";
        };
    }

    // ------------------------------------------------------------------ 数据映射

    private SysUser resolveUser(String username) {
        return users.findByUsername(username).orElseThrow(() -> ApiException.notFound("用户不存在"));
    }

    private GoGame loadOwnedGame(Long gameId, Long userId) {
        GoGame g = games.findById(gameId).orElseThrow(() -> ApiException.notFound("对局不存在"));
        if (!g.getUserId().equals(userId)) {
            throw ApiException.notFound("对局不存在");
        }
        return g;
    }

    private void requirePlaying(GoGame game) {
        if (!STATUS_PLAYING.equals(game.getStatus())) {
            throw ApiException.conflict("对局已结束");
        }
    }

    private List<MoveRecord> loadRecords(Long gameId) {
        return toRecords(moves.findByGameIdOrderByMoveNumberAsc(gameId));
    }

    private List<MoveRecord> toRecords(List<GoMove> entities) {
        List<MoveRecord> out = new ArrayList<>(entities.size());
        for (GoMove e : entities) {
            GoColor color = GoColor.valueOf(e.getColor());
            if (e.isPass()) {
                out.add(MoveRecord.pass(color));
            } else {
                out.add(MoveRecord.play(color, e.getXCoord(), e.getYCoord()));
            }
        }
        return out;
    }

    private GoMove toEntity(Long gameId, int moveNumber, MoveRecord r) {
        GoMove m = new GoMove();
        m.setGameId(gameId);
        m.setMoveNumber(moveNumber);
        m.setColor(r.color().name());
        m.setXCoord(r.pass() ? null : r.x());
        m.setYCoord(r.pass() ? null : r.y());
        m.setPass(r.pass());
        m.setCreatedAt(LocalDateTime.now());
        return m;
    }

    private static MoveRecord recordOf(GoColor color, KataGoService.AiMove aiMove) {
        return aiMove.pass() ? MoveRecord.pass(color) : MoveRecord.play(color, aiMove.x(), aiMove.y());
    }

    private static GoColor humanColor(GoGame game) {
        return PLAYER_HUMAN.equals(game.getBlackPlayer()) ? GoColor.BLACK : GoColor.WHITE;
    }

    private static String winnerOf(String result) {
        if (result == null || result.isBlank()) {
            return null;
        }
        if (result.startsWith("B")) {
            return "BLACK";
        }
        if (result.startsWith("W")) {
            return "WHITE";
        }
        return "DRAW";
    }

    private void saveAnalysis(Long gameId, AnalysisDto dto) {
        AiAnalysis a = new AiAnalysis();
        a.setGameId(gameId);
        a.setMoveNumber(dto.moveNumber());
        a.setEngine("KATAGO");
        a.setWinRate(BigDecimal.valueOf(dto.blackWinrate()).setScale(3, RoundingMode.HALF_UP));
        a.setScoreLead(BigDecimal.valueOf(dto.blackScoreLead()).setScale(3, RoundingMode.HALF_UP));
        a.setCandidateMoves(toJson(dto));
        a.setExplanation(dto.explanation());
        a.setCreatedAt(LocalDateTime.now());
        analyses.save(a);
    }

    private AnalysisDto loadLatestAnalysis(Long gameId) {
        AiAnalysis latest = analyses.findTopByGameIdOrderByIdDesc(gameId).orElse(null);
        if (latest == null || latest.getCandidateMoves() == null || latest.getCandidateMoves().isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(latest.getCandidateMoves(), AnalysisDto.class);
        } catch (Exception e) {
            log.warn("解析已存分析记录失败：game={}, reason={}", gameId, e.getMessage());
            return null;
        }
    }

    private String normalizeDifficulty(String difficulty) {
        Set<String> allowed = new LinkedHashSet<>(kataGoProps.getDifficulties().keySet());
        if (difficulty == null || difficulty.isBlank()) {
            return allowed.contains("medium") ? "medium" : allowed.iterator().next();
        }
        String d = difficulty.trim().toLowerCase(Locale.ROOT);
        if (!allowed.contains(d)) {
            throw ApiException.badRequest("不支持的难度：" + difficulty + "（可选：" + String.join("、", allowed) + "）");
        }
        return d;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("JSON 序列化失败: " + e.getMessage(), e);
        }
    }

    private static String iso(LocalDateTime t) {
        return t == null ? null : t.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
    }

    private static double clamp01(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }

    private static double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    private static double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    private <T> T withLock(Long gameId, Supplier<T> action) {
        ReentrantLock lock = locks.computeIfAbsent(gameId, k -> new ReentrantLock(true));
        lock.lock();
        try {
            return action.get();
        } finally {
            lock.unlock();
        }
    }
}
