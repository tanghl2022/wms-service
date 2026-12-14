-- MySQL 8.0.16+; bootstrap empty schemas only. Compare existing definitions before deployment.
CREATE TABLE IF NOT EXISTS wms_inventory (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, material_code VARCHAR(128) NOT NULL UNIQUE,
 total_qty INT NOT NULL CHECK(total_qty>=0), reserved_qty INT NOT NULL CHECK(reserved_qty>=0),
 frozen_qty INT NOT NULL CHECK(frozen_qty>=0), version INT NOT NULL DEFAULT 0,
 create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP, update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
 CHECK (reserved_qty + frozen_qty <= total_qty)
);
CREATE TABLE IF NOT EXISTS wms_inventory_operation (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, idempotency_key VARCHAR(191) NOT NULL UNIQUE,
 operation_type VARCHAR(64) NOT NULL, material_code VARCHAR(128) NOT NULL,
 quantity INT NOT NULL, status VARCHAR(32) NOT NULL, result_message VARCHAR(1024),
 create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP, update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS wms_inventory_location (
 material_code VARCHAR(128) NOT NULL, location_code VARCHAR(128) NOT NULL,
 quantity INT CHECK(quantity>=0), PRIMARY KEY(material_code,location_code)
);
