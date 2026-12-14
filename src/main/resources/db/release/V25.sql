CREATE TABLE IF NOT EXISTS wms_freeze_proposal (
 proposal_id VARCHAR(96) PRIMARY KEY, tenant VARCHAR(64) NOT NULL, warehouse VARCHAR(64) NOT NULL,
 requester VARCHAR(64) NOT NULL, material VARCHAR(64) NOT NULL, qty INT NOT NULL CHECK(qty>0),
 stock_version INT NOT NULL, available INT NOT NULL, status VARCHAR(32) NOT NULL,
 expires_at BIGINT NOT NULL, reviewer VARCHAR(64), remark VARCHAR(1000),
 created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, decided_at TIMESTAMP NULL
);
