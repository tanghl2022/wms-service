CREATE TABLE sys_tenant(id VARCHAR(64) PRIMARY KEY,label VARCHAR(128) NOT NULL,enabled BOOLEAN NOT NULL DEFAULT TRUE);
CREATE TABLE sys_warehouse(tenant VARCHAR(64), id VARCHAR(64), label VARCHAR(128) NOT NULL,enabled BOOLEAN NOT NULL DEFAULT TRUE, PRIMARY KEY(tenant,id), FOREIGN KEY(tenant) REFERENCES sys_tenant(id));
CREATE TABLE sys_user(tenant VARCHAR(64), id VARCHAR(64), label VARCHAR(128) NOT NULL,enabled BOOLEAN NOT NULL DEFAULT TRUE, PRIMARY KEY(tenant,id), FOREIGN KEY(tenant) REFERENCES sys_tenant(id));
CREATE TABLE sys_role(tenant VARCHAR(64), id VARCHAR(64), label VARCHAR(128) NOT NULL,enabled BOOLEAN NOT NULL DEFAULT TRUE, PRIMARY KEY(tenant,id), FOREIGN KEY(tenant) REFERENCES sys_tenant(id));
CREATE TABLE sys_menu(code VARCHAR(64) PRIMARY KEY, section_name VARCHAR(64) NOT NULL,label VARCHAR(64) NOT NULL,permission_code VARCHAR(64) NOT NULL,sort_order INT NOT NULL,enabled BOOLEAN NOT NULL DEFAULT TRUE);
CREATE TABLE sys_user_role(tenant VARCHAR(64),warehouse VARCHAR(64),user_id VARCHAR(64),role_id VARCHAR(64),
 PRIMARY KEY(tenant,warehouse,user_id,role_id), FOREIGN KEY(tenant,warehouse) REFERENCES sys_warehouse(tenant,id),
 FOREIGN KEY(tenant,user_id) REFERENCES sys_user(tenant,id), FOREIGN KEY(tenant,role_id) REFERENCES sys_role(tenant,id));
CREATE TABLE sys_tenant_menu(tenant VARCHAR(64),menu_code VARCHAR(64),PRIMARY KEY(tenant,menu_code),
 FOREIGN KEY(tenant) REFERENCES sys_tenant(id), FOREIGN KEY(menu_code) REFERENCES sys_menu(code));
CREATE TABLE sys_role_menu(tenant VARCHAR(64),role_id VARCHAR(64),menu_code VARCHAR(64),PRIMARY KEY(tenant,role_id,menu_code),
 FOREIGN KEY(tenant,role_id) REFERENCES sys_role(tenant,id), FOREIGN KEY(tenant,menu_code) REFERENCES sys_tenant_menu(tenant,menu_code));
INSERT INTO sys_menu(code,section_name,label,permission_code,sort_order) VALUES
 ('home','业务处理','首页','inventory:read',10),
 ('alerts','业务处理','库存预警','inventory:read',20),
 ('slow','业务处理','呆滞库存','inventory:read',30),
 ('supply','业务处理','采购在途','inventory:read',40),
 ('report','业务处理','库存健康报告','inventory:read',50),
 ('approval','业务处理','冻结审批','freeze:approve',60),
 ('request','业务处理','冻结申请','freeze:request',65),
 ('chat','智能问答','智能助手','inventory:read',70),
 ('knowledge','智能问答','制度查询','inventory:read',80),
 ('monitor','系统运维','运维监控','monitor:read',90),
 ('access','系统运维','我的权限','profile:read',100);

CREATE TABLE wms_inventory (
 tenant VARCHAR(64) NOT NULL, warehouse VARCHAR(64) NOT NULL,
 id BIGINT AUTO_INCREMENT PRIMARY KEY, material_code VARCHAR(128) NOT NULL,
 total_qty INT NOT NULL CHECK(total_qty>=0), reserved_qty INT NOT NULL CHECK(reserved_qty>=0),
 frozen_qty INT NOT NULL CHECK(frozen_qty>=0), version INT NOT NULL DEFAULT 0,
 create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP, update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
 UNIQUE(tenant,warehouse,material_code), CHECK (reserved_qty + frozen_qty <= total_qty),
 FOREIGN KEY(tenant,warehouse) REFERENCES sys_warehouse(tenant,id)
);
CREATE TABLE wms_inventory_operation (
 tenant VARCHAR(64) NOT NULL, warehouse VARCHAR(64) NOT NULL,
 id BIGINT AUTO_INCREMENT PRIMARY KEY, idempotency_key VARCHAR(191) NOT NULL,
 UNIQUE(tenant,warehouse,idempotency_key), operation_type VARCHAR(64) NOT NULL, material_code VARCHAR(128) NOT NULL,
 quantity INT NOT NULL, status VARCHAR(32) NOT NULL, result_message VARCHAR(1024),
 create_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP, update_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
 FOREIGN KEY(tenant,warehouse) REFERENCES sys_warehouse(tenant,id)
);
CREATE TABLE wms_inventory_location (
 tenant VARCHAR(64) NOT NULL, warehouse VARCHAR(64) NOT NULL,
 material_code VARCHAR(128) NOT NULL, location_code VARCHAR(128) NOT NULL,
 quantity INT CHECK(quantity>=0), PRIMARY KEY(tenant,warehouse,material_code,location_code),
 FOREIGN KEY(tenant,warehouse) REFERENCES sys_warehouse(tenant,id)
);

CREATE TABLE wms_sop (
 tenant VARCHAR(64) NOT NULL, warehouse VARCHAR(64) NOT NULL,
 topic VARCHAR(64) NOT NULL, revision INT NOT NULL CHECK(revision>0),
 title VARCHAR(200) NOT NULL, content VARCHAR(4000) NOT NULL,
 published BOOLEAN NOT NULL DEFAULT FALSE, PRIMARY KEY(tenant,warehouse,topic, revision),
 FOREIGN KEY(tenant,warehouse) REFERENCES sys_warehouse(tenant,id)
);

CREATE TABLE wms_supply_plan (
 tenant VARCHAR(64) NOT NULL, warehouse VARCHAR(64) NOT NULL,
 material_code VARCHAR(128) NOT NULL, plan_date DATE NOT NULL,
 daily_qty INT NOT NULL CHECK (daily_qty >= 0),
 safety_qty INT NOT NULL CHECK (safety_qty >= 0),
 lead_days INT NOT NULL CHECK (lead_days BETWEEN 1 AND 365),
 PRIMARY KEY (tenant,warehouse,material_code, plan_date),
 FOREIGN KEY(tenant,warehouse) REFERENCES sys_warehouse(tenant,id)
);
CREATE TABLE wms_supply_receipt (
 tenant VARCHAR(64) NOT NULL, warehouse VARCHAR(64) NOT NULL,
 material_code VARCHAR(128) NOT NULL, plan_date DATE NOT NULL,
 arrival_day INT NOT NULL CHECK (arrival_day BETWEEN 1 AND 365),
 quantity INT NOT NULL CHECK (quantity > 0),
 PRIMARY KEY (tenant,warehouse,material_code, plan_date, arrival_day),
 FOREIGN KEY(tenant,warehouse) REFERENCES sys_warehouse(tenant,id)
);

CREATE TABLE wms_freeze_proposal (
 proposal_id VARCHAR(96) NOT NULL, tenant VARCHAR(64) NOT NULL, warehouse VARCHAR(64) NOT NULL,
 PRIMARY KEY(tenant,warehouse,proposal_id), requester VARCHAR(64) NOT NULL, material VARCHAR(64) NOT NULL, qty INT NOT NULL CHECK(qty>0),
 stock_version INT NOT NULL, available INT NOT NULL, status VARCHAR(32) NOT NULL,
 expires_at BIGINT NOT NULL, reviewer VARCHAR(64), remark VARCHAR(1000),
 created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, decided_at TIMESTAMP NULL,
 FOREIGN KEY(tenant,warehouse) REFERENCES sys_warehouse(tenant,id)
);
