-- 讯桥 · 分布式即时通信平台
-- MySQL 8.0，先在全新测试库执行 core-schema.sql。金额单位均为分。
USE `infinitechat`;

CREATE TABLE IF NOT EXISTS `red_packet` (
    `red_packet_id` BIGINT NOT NULL,
    `sender_id` BIGINT NOT NULL,
    `session_id` BIGINT NOT NULL,
    `session_type` TINYINT NOT NULL,
    `red_packet_wrapper_text` VARCHAR(1024) DEFAULT NULL,
    `red_packet_type` TINYINT NOT NULL,
    `total_amount` BIGINT NOT NULL,
    `total_count` INT NOT NULL,
    `status` TINYINT NOT NULL DEFAULT 0,
    `created_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`red_packet_id`),
    KEY `idx_packet_sender_time` (`sender_id`, `created_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `red_packet_receive` (
    `red_packet_receive_id` BIGINT NOT NULL,
    `red_packet_id` BIGINT NOT NULL,
    `receiver_id` BIGINT NOT NULL,
    `amount` BIGINT NOT NULL,
    `received_at` DATETIME(3) NOT NULL,
    `created_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`red_packet_receive_id`),
    UNIQUE KEY `uk_packet_receiver` (`red_packet_id`, `receiver_id`),
    KEY `idx_packet_receipts` (`red_packet_id`, `received_at` DESC, `receiver_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `user_balance` (
    `user_id` BIGINT NOT NULL,
    `balance` BIGINT NOT NULL DEFAULT 0,
    `created_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `balance_log` (
    `balance_log_id` BIGINT NOT NULL,
    `user_id` BIGINT NOT NULL,
    `amount` BIGINT NOT NULL COMMENT '发送为负，领取和退回为正',
    `type` TINYINT NOT NULL COMMENT '0 发送，1 领取，2 退回',
    `related_id` BIGINT NOT NULL,
    `created_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`balance_log_id`),
    UNIQUE KEY `uk_log_packet_user_type` (`related_id`, `user_id`, `type`),
    KEY `idx_balance_user_time` (`user_id`, `created_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
