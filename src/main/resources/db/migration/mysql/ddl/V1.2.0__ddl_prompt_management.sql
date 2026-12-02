CREATE TABLE `iac_prompt` (
  `id` varchar(64) NOT NULL,
  `name` varchar(128) NOT NULL,
  `code` varchar(64) NOT NULL,
  `description` varchar(500) DEFAULT NULL,
  `content` text NOT NULL,
  `status` varchar(32) NOT NULL,
  `version_no` int NOT NULL DEFAULT '1',
  `created_by` varchar(128) DEFAULT NULL,
  `created_time` datetime DEFAULT NULL,
  `updated_by` varchar(128) DEFAULT NULL,
  `updated_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_iac_prompt_code` (`code`),
  KEY `idx_iac_prompt_status_created` (`status`,`created_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE `iac_prompt_version` (
  `id` varchar(64) NOT NULL,
  `prompt_id` varchar(64) NOT NULL,
  `version_no` int NOT NULL,
  `name` varchar(128) NOT NULL,
  `code` varchar(64) NOT NULL,
  `description` varchar(500) DEFAULT NULL,
  `content` text NOT NULL,
  `status` varchar(32) NOT NULL,
  `created_by` varchar(128) DEFAULT NULL,
  `created_time` datetime DEFAULT NULL,
  `updated_by` varchar(128) DEFAULT NULL,
  `updated_time` datetime DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_iac_prompt_version` (`prompt_id`,`version_no`),
  KEY `idx_iac_prompt_version_status` (`prompt_id`,`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
