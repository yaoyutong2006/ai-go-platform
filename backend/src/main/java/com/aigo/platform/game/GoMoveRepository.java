package com.aigo.platform.game;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface GoMoveRepository extends JpaRepository<GoMove, Long> {

    List<GoMove> findByGameIdOrderByMoveNumberAsc(Long gameId);

    long countByGameId(Long gameId);

    @Query("select m.gameId as gameId, count(m) as total from GoMove m where m.gameId in :gameIds group by m.gameId")
    List<GameMoveCount> countByGameIds(@Param("gameIds") Collection<Long> gameIds);

    @Modifying
    @Query("delete from GoMove m where m.gameId = :gameId and m.moveNumber > :moveNumber")
    int deleteAfter(@Param("gameId") Long gameId, @Param("moveNumber") int moveNumber);

    @Modifying
    @Query("delete from GoMove m where m.gameId = :gameId")
    int deleteByGameId(@Param("gameId") Long gameId);

    interface GameMoveCount {
        Long getGameId();

        long getTotal();
    }
}
