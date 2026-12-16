CREATE TABLE wms_health_report(
 tenant VARCHAR(64),warehouse VARCHAR(64),business_day DATE,version VARCHAR(128) NOT NULL,
 item_count INT NOT NULL,shortages INT NOT NULL,slow_amount DECIMAL(24,2) NOT NULL,
 updated TIMESTAMP DEFAULT CURRENT_TIMESTAMP, PRIMARY KEY(tenant,warehouse,business_day),
 FOREIGN KEY(tenant,warehouse) REFERENCES sys_warehouse(tenant,id));
CREATE TABLE wms_risk_event(
 id BIGINT AUTO_INCREMENT PRIMARY KEY, tenant VARCHAR(64) NOT NULL,warehouse VARCHAR(64) NOT NULL,
 business_day DATE NOT NULL,material_code VARCHAR(64) NOT NULL,priority VARCHAR(2) NOT NULL,gap BIGINT NOT NULL,
 slow_qty INT NOT NULL, state VARCHAR(16) NOT NULL,owner_id VARCHAR(64),note VARCHAR(500),
 updated TIMESTAMP DEFAULT CURRENT_TIMESTAMP, UNIQUE(tenant,warehouse,business_day,material_code),
 FOREIGN KEY(tenant,warehouse) REFERENCES sys_warehouse(tenant,id));
INSERT INTO sys_menu(code,section_name,label,permission_code,sort_order) VALUES
 ('decisions','智能决策','补货与跨仓调拨','inventory:read',51),
 ('inbox','风险预警','预警处理','admin:risk',52),
 ('trends','报表中心','库存日报','admin:reports',53),
 ('aistatus','AI 管理','模型与工具','admin:ai',87);
INSERT INTO sys_tenant_menu SELECT t.id,m.code FROM sys_tenant t CROSS JOIN sys_menu m
 WHERE m.code IN ('decisions','inbox','trends','aistatus');
INSERT INTO sys_role_menu SELECT tenant,id,m.code FROM sys_role r CROSS JOIN sys_menu m
 WHERE r.id IN ('platform','tenant_admin') AND m.code IN ('inbox','trends','aistatus');
INSERT INTO sys_role_menu SELECT DISTINCT r.tenant,r.role_id,'decisions' FROM sys_role_menu r JOIN sys_menu m ON m.code=r.menu_code WHERE m.permission_code='inventory:read';
