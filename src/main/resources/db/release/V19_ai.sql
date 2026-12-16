CREATE TABLE kb_assistant_policy(
 id BIGINT AUTO_INCREMENT PRIMARY KEY,tenant VARCHAR(64) NOT NULL,warehouse VARCHAR(64) NOT NULL,
 model_id VARCHAR(128) NOT NULL,guidance VARCHAR(800) NOT NULL,author VARCHAR(64) NOT NULL,
 created TIMESTAMP DEFAULT CURRENT_TIMESTAMP, FOREIGN KEY(tenant,warehouse) REFERENCES sys_warehouse(tenant,id));
CREATE INDEX idx_policy_scope ON kb_assistant_policy(tenant,warehouse,id);
CREATE TABLE kb_vector_index(
 tenant VARCHAR(64),warehouse VARCHAR(64),base_id VARCHAR(64),title VARCHAR(100),rev INT,encoder_id VARCHAR(64),
 vectors MEDIUMTEXT NOT NULL, PRIMARY KEY(tenant,warehouse,base_id,title,rev,encoder_id),
 FOREIGN KEY(tenant,warehouse,base_id,title,rev) REFERENCES kb_version(tenant,warehouse,base_id,title,rev));
CREATE TABLE kb_evaluation(
 id BIGINT AUTO_INCREMENT PRIMARY KEY,tenant VARCHAR(64) NOT NULL,warehouse VARCHAR(64) NOT NULL,
 created TIMESTAMP DEFAULT CURRENT_TIMESTAMP,author VARCHAR(64) NOT NULL,case_count INT NOT NULL,matched INT NOT NULL,
 FOREIGN KEY(tenant,warehouse) REFERENCES sys_warehouse(tenant,id));
