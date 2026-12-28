package com.aigo.platform.game;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface AiAnalysisRepository extends JpaRepository<AiAnalysis, Long> {

    Optional<AiAnalysis> findTopByGameIdOrderByIdDesc(Long gameId);

    /** 悔棋后删除“被撤销局面”对应的分析记录（保留 moveNumber == 目标手数 的记录）。 */
    @Modifying
    @Query("delete from AiAnalysis a where a.gameId = :gameId and a.moveNumber > :moveNumber")
    int deleteAfter(@Param("gameId") Long gameId, @Param("moveNumber") int moveNumber);
}
