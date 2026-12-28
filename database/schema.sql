-- AI Go Platform 数据库结构（MySQL 8.0+）
-- 与后端 JPA 实体保持一致（spring.jpa.hibernate.ddl-auto=update 也会自动补齐缺失的列）。

CREATE DATABASE IF NOT EXISTS ai_go_platform
  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE ai_go_platform;

CREATE TABLE IF NOT EXISTS sys_user (
  id            BIGINT       PRIMARY KEY AUTO_INCREMENT,
  username      VARCHAR(64)  NOT NULL UNIQUE,
  email         VARCHAR(128) NOT NULL UNIQUE,
  password_hash VARCHAR(100) NOT NULL,
  role          VARCHAR(20)  NOT NULL DEFAULT 'USER',
  created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS go_game (
  id           BIGINT       PRIMARY KEY AUTO_INCREMENT,
  user_id      BIGINT       NOT NULL,
  board_size   TINYINT      NOT NULL DEFAULT 19 COMMENT '9/13/19',
  rule_type    VARCHAR(20)  NOT NULL DEFAULT 'CHINESE',
  komi         DECIMAL(4,1) NOT NULL DEFAULT 7.5,
  black_player VARCHAR(32)  NOT NULL DEFAULT 'HUMAN' COMMENT 'HUMAN / AI',
  white_player VARCHAR(32)  NOT NULL DEFAULT 'AI'    COMMENT 'HUMAN / AI',
  difficulty   VARCHAR(16)  NOT NULL DEFAULT 'medium' COMMENT 'easy / medium / hard',
  status       VARCHAR(20)  NOT NULL DEFAULT 'PLAYING' COMMENT 'PLAYING / FINISHED',
  result       VARCHAR(32)  COMMENT '如 B+3.5、W+R、0',
  score_detail JSON         COMMENT '终局数子明细（子、空、贴目、死子）',
  sgf          MEDIUMTEXT,
  created_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  CONSTRAINT fk_game_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
  INDEX idx_game_user_created (user_id, created_at)
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS go_move (
  id          BIGINT      PRIMARY KEY AUTO_INCREMENT,
  game_id     BIGINT      NOT NULL,
  move_number INT         NOT NULL COMMENT '从 1 开始',
  color       VARCHAR(5)  NOT NULL COMMENT 'BLACK / WHITE',
  x_coord     TINYINT     COMMENT '0..board_size-1，PASS 时为 NULL',
  y_coord     TINYINT     COMMENT '0..board_size-1，PASS 时为 NULL',
  is_pass     BOOLEAN     NOT NULL DEFAULT FALSE,
  created_at  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_move_game FOREIGN KEY (game_id) REFERENCES go_game (id) ON DELETE CASCADE,
  UNIQUE KEY uk_game_move (game_id, move_number)
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS ai_analysis (
  id              BIGINT      PRIMARY KEY AUTO_INCREMENT,
  game_id         BIGINT      NOT NULL,
  move_number     INT         COMMENT '被评估局面已有的手数',
  engine          VARCHAR(32) NOT NULL DEFAULT 'KATAGO',
  win_rate        DECIMAL(6,3) COMMENT '黑方胜率 0~1',
  score_lead      DECIMAL(8,3) COMMENT '黑方视角目差（正数黑优）',
  candidate_moves JSON         COMMENT '完整分析 JSON：根节点评估 + 候选点列表（黑方视角）',
  explanation     TEXT         COMMENT '中文解说',
  created_at      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_analysis_game FOREIGN KEY (game_id) REFERENCES go_game (id) ON DELETE CASCADE,
  INDEX idx_analysis_game_move (game_id, move_number)
) ENGINE = InnoDB;

-- 预留：AI 教练对话（第三阶段 DeepSeek 接入使用）
CREATE TABLE IF NOT EXISTS ai_chat_message (
  id         BIGINT      PRIMARY KEY AUTO_INCREMENT,
  user_id    BIGINT      NOT NULL,
  game_id    BIGINT,
  role       VARCHAR(20) NOT NULL,
  content    TEXT        NOT NULL,
  created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  CONSTRAINT fk_chat_user FOREIGN KEY (user_id) REFERENCES sys_user (id),
  CONSTRAINT fk_chat_game FOREIGN KEY (game_id) REFERENCES go_game (id) ON DELETE SET NULL
) ENGINE = InnoDB;

CREATE TABLE IF NOT EXISTS user_statistics (
  id          BIGINT   PRIMARY KEY AUTO_INCREMENT,
  user_id     BIGINT   NOT NULL UNIQUE,
  total_games INT      NOT NULL DEFAULT 0,
  wins        INT      NOT NULL DEFAULT 0,
  losses      INT      NOT NULL DEFAULT 0,
  draws       INT      NOT NULL DEFAULT 0,
  updated_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  CONSTRAINT fk_stats_user FOREIGN KEY (user_id) REFERENCES sys_user (id)
) ENGINE = InnoDB;
