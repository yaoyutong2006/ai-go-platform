package com.aigo.platform.game;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GoGameRepository extends JpaRepository<GoGame, Long> {

    List<GoGame> findByUserIdOrderByIdDesc(Long userId, Pageable pageable);
}
