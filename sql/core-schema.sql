-- 讯桥 · 分布式即时通信平台
-- MySQL 8.0 core schema for a new local test database; not a migration.
-- No DROP, credentials or seed data. Existing tables are not altered by this script.
CREATE DATABASE IF NOT EXISTS `infinitechat`
    CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE `infinitechat`;

CREATE TABLE IF NOT EXISTS `user` (
    `user_id` BIGINT NOT NULL,
    `phone` CHAR(11) DEFAULT NULL,
    `email` VARCHAR(254) NOT NULL,
    `password` VARCHAR(256) NOT NULL,
    `nickname` VARCHAR(128) DEFAULT NULL,
    `avatar` VARCHAR(1024) DEFAULT NULL,
    `gender` TINYINT NOT NULL DEFAULT 2,
    `description` VARCHAR(1024) DEFAULT NULL,
    `state` TINYINT NOT NULL DEFAULT 0,
    `role` TINYINT NOT NULL DEFAULT 0,
    `created_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    `is_delete` TINYINT NOT NULL DEFAULT 0,
    PRIMARY KEY (`user_id`),
    UNIQUE KEY `uk_user_email` (`email`),
    UNIQUE KEY `uk_user_phone` (`phone`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `user_balance` (
    `user_id` BIGINT NOT NULL,
    `balance` BIGINT NOT NULL DEFAULT 0,
    `created_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `session` (
    `session_id` BIGINT NOT NULL,
    `name` VARCHAR(255) DEFAULT NULL,
    `type` TINYINT NOT NULL,
    `status` TINYINT NOT NULL DEFAULT 0,
    `created_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    `avatar` VARCHAR(1024) DEFAULT NULL,
    PRIMARY KEY (`session_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `user_session` (
    `user_id` BIGINT NOT NULL,
    `session_id` BIGINT NOT NULL,
    `role` TINYINT NOT NULL DEFAULT 2,
    `status` TINYINT NOT NULL DEFAULT 0,
    `created_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`user_id`, `session_id`),
    KEY `idx_members_by_session` (`session_id`, `status`, `user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `friend` (
    `user_id` BIGINT NOT NULL,
    `friend_id` BIGINT NOT NULL,
    `status` TINYINT NOT NULL DEFAULT 0,
    `created_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`user_id`, `friend_id`),
    KEY `idx_friends_by_status` (`user_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `apply_friend` (
    `apply_friend_id` BIGINT NOT NULL,
    `sender_id` BIGINT NOT NULL,
    `receiver_id` BIGINT NOT NULL,
    `message` VARCHAR(1024) DEFAULT NULL,
    `status` TINYINT NOT NULL DEFAULT 0,
    `created_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`apply_friend_id`),
    KEY `idx_friend_request_inbox` (`receiver_id`, `status`, `created_time`),
    KEY `idx_friend_request_pair` (`sender_id`, `receiver_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `message` (
    `message_id` BIGINT NOT NULL,
    `sender_id` BIGINT NOT NULL,
    `session_id` BIGINT NOT NULL,
    `type` TINYINT NOT NULL,
    `content` LONGTEXT NOT NULL,
    `reply_id` BIGINT DEFAULT NULL,
    `session_type` TINYINT NOT NULL,
    `created_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    `updated_time` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (`message_id`),
    KEY `idx_messages_by_session_time` (`session_id`, `created_time`, `message_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
