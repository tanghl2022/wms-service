CREATE TABLE wms_activity (
 tenant VARCHAR(64), warehouse VARCHAR(64), kind VARCHAR(16), order_no VARCHAR(64), material VARCHAR(64),
 business_day DATE NOT NULL, due_day DATE NOT NULL, completed_day DATE,
 expected INT NOT NULL CHECK(expected>=0), actual INT NOT NULL CHECK(actual>=0),
 PRIMARY KEY(tenant,warehouse,kind,order_no,material),
 CHECK(kind IN ('inbound','outbound','purchase','counting')),
 FOREIGN KEY(tenant,warehouse) REFERENCES sys_warehouse(tenant,id));
CREATE INDEX idx_activity_day ON wms_activity(tenant,warehouse,business_day);
CREATE TABLE wms_transfer_request (
 id BIGINT AUTO_INCREMENT PRIMARY KEY,tenant VARCHAR(64) NOT NULL,warehouse VARCHAR(64) NOT NULL,
 source_id VARCHAR(64) NOT NULL, material VARCHAR(64) NOT NULL,qty INT NOT NULL CHECK(qty>0),
 requester VARCHAR(64) NOT NULL, reviewer VARCHAR(64),status VARCHAR(16) NOT NULL,
 business_day DATE NOT NULL,created TIMESTAMP DEFAULT CURRENT_TIMESTAMP,decided TIMESTAMP NULL,
 remark VARCHAR(500),request_key VARCHAR(64) NOT NULL,
 UNIQUE(tenant,warehouse,requester,request_key),
 FOREIGN KEY(tenant,warehouse) REFERENCES sys_warehouse(tenant,id),
 FOREIGN KEY(tenant,source_id) REFERENCES sys_warehouse(tenant,id));
CREATE TABLE wms_transfer_order (
 request_id BIGINT PRIMARY KEY, status VARCHAR(20) NOT NULL,created TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
 FOREIGN KEY(request_id) REFERENCES wms_transfer_request(id));
INSERT INTO sys_menu(code,section_name,label,permission_code,sort_order) VALUES
 ('activity','仓储运营','作业分析','inventory:read',54),
 ('classification','智能决策','ABC 与安全库存','inventory:read',55),
 ('transfers','审批中心','调拨申请','transfer:request',56),
 ('reviews','审批中心','调拨审批','transfer:approve',57);
INSERT INTO sys_tenant_menu SELECT t.id,m.code FROM sys_tenant t CROSS JOIN sys_menu m
 WHERE m.code IN ('activity','classification','transfers','reviews');
INSERT INTO sys_role_menu SELECT DISTINCT r.tenant,r.role_id,x.code FROM sys_role_menu r
 JOIN sys_menu m ON m.code=r.menu_code CROSS JOIN sys_menu x
 WHERE m.permission_code='inventory:read' AND x.code IN ('activity','classification');
INSERT INTO sys_role_menu SELECT r.tenant,r.id,m.code FROM sys_role r CROSS JOIN sys_menu m
 WHERE r.id IN ('platform','tenant_admin') AND m.code IN ('transfers','reviews');
