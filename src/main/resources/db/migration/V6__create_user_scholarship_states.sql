CREATE TABLE `user_scholarship_states` (
  `user_scholarship_state_id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id` BIGINT UNSIGNED NOT NULL,
  `scholarship_id` BIGINT UNSIGNED NOT NULL,
  `state` VARCHAR(20) NOT NULL,
  `created_at` DATETIME(6) NOT NULL,
  `updated_at` DATETIME(6) NOT NULL,
  PRIMARY KEY (`user_scholarship_state_id`),
  UNIQUE KEY `uk_user_scholarship_states_user_scholarship` (`user_id`, `scholarship_id`),
  KEY `ix_user_scholarship_states_user_state` (`user_id`, `state`, `updated_at`, `scholarship_id`),
  CONSTRAINT `ck_user_scholarship_states_state` CHECK (`state` IN ('BOOKMARKED', 'HIDDEN')),
  CONSTRAINT `fk_user_scholarship_states_user` FOREIGN KEY (`user_id`)
    REFERENCES `users` (`user_id`) ON UPDATE RESTRICT ON DELETE RESTRICT,
  CONSTRAINT `fk_user_scholarship_states_scholarship` FOREIGN KEY (`scholarship_id`)
    REFERENCES `scholarships` (`scholarship_id`) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

