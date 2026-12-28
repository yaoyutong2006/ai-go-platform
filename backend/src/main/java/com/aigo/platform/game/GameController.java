package com.aigo.platform.game;

import com.aigo.platform.common.ApiResponse;
import com.aigo.platform.game.dto.CreateGameRequest;
import com.aigo.platform.game.dto.GameStateResponse;
import com.aigo.platform.game.dto.GameSummary;
import com.aigo.platform.game.dto.PlayMoveRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 对局相关接口（全部需要登录，只能访问自己的对局）。
 */
@RestController
@RequestMapping("/api/games")
public class GameController {

    private static final MediaType SGF_MEDIA_TYPE = new MediaType("application", "x-go-sgf", StandardCharsets.UTF_8);

    private final GameService gameService;

    public GameController(GameService gameService) {
        this.gameService = gameService;
    }

    /** 创建人机对局；人类执白时 AI 会立即落下第一手。 */
    @PostMapping
    public ApiResponse<GameStateResponse> create(@RequestBody(required = false) CreateGameRequest req, Authentication auth) {
        return ApiResponse.ok("对局已创建", gameService.createGame(auth.getName(), req));
    }

    /** 我的对局列表（最近 50 局）。 */
    @GetMapping
    public ApiResponse<List<GameSummary>> list(Authentication auth) {
        return ApiResponse.ok(gameService.listGames(auth.getName()));
    }

    /** 对局完整状态（含棋盘、落子记录、终局数子明细与最近一次 KataGo 评估）。 */
    @GetMapping("/{id}")
    public ApiResponse<GameStateResponse> get(@PathVariable Long id, Authentication auth) {
        return ApiResponse.ok(gameService.getGame(auth.getName(), id));
    }

    /** 人类玩家落子，随后 AI 应一手，返回最新状态。 */
    @PostMapping("/{id}/moves")
    public ApiResponse<GameStateResponse> move(@PathVariable Long id,
                                               @RequestBody(required = false) PlayMoveRequest req,
                                               Authentication auth) {
        return ApiResponse.ok(gameService.playMove(auth.getName(), id, req));
    }

    /** 人类玩家停一手；AI 随后应手，连续两次停一手后自动数子终局。 */
    @PostMapping("/{id}/pass")
    public ApiResponse<GameStateResponse> pass(@PathVariable Long id, Authentication auth) {
        return ApiResponse.ok(gameService.pass(auth.getName(), id));
    }

    /** 悔棋：撤销 AI 的上一手应手和人类自己的上一手。 */
    @PostMapping("/{id}/undo")
    public ApiResponse<GameStateResponse> undo(@PathVariable Long id, Authentication auth) {
        return ApiResponse.ok(gameService.undo(auth.getName(), id));
    }

    /** 认输：对局结束，AI 获胜。 */
    @PostMapping("/{id}/resign")
    public ApiResponse<GameStateResponse> resign(@PathVariable Long id, Authentication auth) {
        return ApiResponse.ok(gameService.resign(auth.getName(), id));
    }

    /** 用 KataGo 分析局面（不改动棋盘）；moveNumber 为空表示当前局面，0 表示空盘。 */
    @PostMapping("/{id}/analysis")
    public ApiResponse<GameStateResponse> analyze(@PathVariable Long id,
                                                  @RequestParam(required = false) Integer moveNumber,
                                                  Authentication auth) {
        return ApiResponse.ok(gameService.analyze(auth.getName(), id, moveNumber));
    }

    /** 导出 SGF 棋谱文件。 */
    @GetMapping("/{id}/sgf")
    public ResponseEntity<byte[]> sgf(@PathVariable Long id, Authentication auth) {
        String sgf = gameService.getSgf(auth.getName(), id);
        return ResponseEntity.ok()
                .contentType(SGF_MEDIA_TYPE)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"aigo-game-" + id + ".sgf\"")
                .body(sgf.getBytes(StandardCharsets.UTF_8));
    }
}
