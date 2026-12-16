CREATE TABLE sys_chat_turn(
 id BIGINT AUTO_INCREMENT PRIMARY KEY,tenant VARCHAR(64) NOT NULL, warehouse VARCHAR(64) NOT NULL,
 user_id VARCHAR(64) NOT NULL,role_id VARCHAR(64) NOT NULL, thread_id VARCHAR(96) NOT NULL,
 turn_id VARCHAR(64) NOT NULL, question TEXT NOT NULL, answer MEDIUMTEXT NOT NULL,
 created TIMESTAMP DEFAULT CURRENT_TIMESTAMP, UNIQUE(tenant,warehouse,user_id,role_id,thread_id,turn_id),
 FOREIGN KEY(tenant,warehouse) REFERENCES sys_warehouse(tenant,id));
