package com.aigo.platform.game;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 对局元数据。棋盘局面由 go_move 中的落子记录重放得到，这里只保存不可推导的状态。
 */
@Entity
@Table(name = "go_game")
public class GoGame {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "board_size", nullable = false)
    private Integer boardSize = 19;

    @Column(name = "rule_type", nullable = false, length = 20)
    private String ruleType = "CHINESE";

    @Column(nullable = false, precision = 4, scale = 1)
    private BigDecimal komi = new BigDecimal("7.5");

    /** HUMAN / AI */
    @Column(name = "black_player", nullable = false, length = 32)
    private String blackPlayer;

    /** HUMAN / AI */
    @Column(name = "white_player", nullable = false, length = 32)
    private String whitePlayer;

    /** easy / medium / hard */
    @Column(length = 16)
    private String difficulty = "medium";

    /** PLAYING / FINISHED */
    @Column(nullable = false, length = 20)
    private String status = "PLAYING";

    /** 例：B+3.5、W+Resign、0 */
    @Column(length = 32)
    private String result;

    /** 终局数子明细（JSON），未结束时为 null */
    @Column(name = "score_detail", columnDefinition = "json")
    private String scoreDetail;

    @Column(columnDefinition = "MEDIUMTEXT")
    private String sgf;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Integer getBoardSize() {
        return boardSize;
    }

    public void setBoardSize(Integer boardSize) {
        this.boardSize = boardSize;
    }

    public String getRuleType() {
        return ruleType;
    }

    public void setRuleType(String ruleType) {
        this.ruleType = ruleType;
    }

    public BigDecimal getKomi() {
        return komi;
    }

    public void setKomi(BigDecimal komi) {
        this.komi = komi;
    }

    public String getBlackPlayer() {
        return blackPlayer;
    }

    public void setBlackPlayer(String blackPlayer) {
        this.blackPlayer = blackPlayer;
    }

    public String getWhitePlayer() {
        return whitePlayer;
    }

    public void setWhitePlayer(String whitePlayer) {
        this.whitePlayer = whitePlayer;
    }

    public String getDifficulty() {
        return difficulty;
    }

    public void setDifficulty(String difficulty) {
        this.difficulty = difficulty;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getResult() {
        return result;
    }

    public void setResult(String result) {
        this.result = result;
    }

    public String getScoreDetail() {
        return scoreDetail;
    }

    public void setScoreDetail(String scoreDetail) {
        this.scoreDetail = scoreDetail;
    }

    public String getSgf() {
        return sgf;
    }

    public void setSgf(String sgf) {
        this.sgf = sgf;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
