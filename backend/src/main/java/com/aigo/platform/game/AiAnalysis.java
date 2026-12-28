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
 * KataGo 对某个局面的分析结果。
 * win_rate / score_lead 统一为黑方视角；candidate_moves 保存完整分析 JSON（含根节点评估与候选点）。
 */
@Entity
@Table(name = "ai_analysis")
public class AiAnalysis {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "game_id", nullable = false)
    private Long gameId;

    /** 被分析局面的手数（该局面下已有多少手棋） */
    @Column(name = "move_number")
    private Integer moveNumber;

    @Column(nullable = false, length = 32)
    private String engine = "KATAGO";

    @Column(name = "win_rate", precision = 6, scale = 3)
    private BigDecimal winRate;

    @Column(name = "score_lead", precision = 8, scale = 3)
    private BigDecimal scoreLead;

    @Column(name = "candidate_moves", columnDefinition = "json")
    private String candidateMoves;

    @Column(columnDefinition = "TEXT")
    private String explanation;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() {
        return id;
    }

    public Long getGameId() {
        return gameId;
    }

    public void setGameId(Long gameId) {
        this.gameId = gameId;
    }

    public Integer getMoveNumber() {
        return moveNumber;
    }

    public void setMoveNumber(Integer moveNumber) {
        this.moveNumber = moveNumber;
    }

    public String getEngine() {
        return engine;
    }

    public void setEngine(String engine) {
        this.engine = engine;
    }

    public BigDecimal getWinRate() {
        return winRate;
    }

    public void setWinRate(BigDecimal winRate) {
        this.winRate = winRate;
    }

    public BigDecimal getScoreLead() {
        return scoreLead;
    }

    public void setScoreLead(BigDecimal scoreLead) {
        this.scoreLead = scoreLead;
    }

    public String getCandidateMoves() {
        return candidateMoves;
    }

    public void setCandidateMoves(String candidateMoves) {
        this.candidateMoves = candidateMoves;
    }

    public String getExplanation() {
        return explanation;
    }

    public void setExplanation(String explanation) {
        this.explanation = explanation;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
