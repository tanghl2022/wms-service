INSERT INTO sys_menu(code,section_name,label,permission_code,sort_order) VALUES
 ('history','智能问答','历史会话','inventory:read',75),
 ('bases','知识中心','知识库管理','admin:knowledge',81),
 ('documents','知识中心','文档管理','admin:knowledge',82),
 ('chunks','知识中心','知识切片管理','admin:knowledge',83),
 ('retrieval','知识中心','检索测试','admin:knowledge',84),
 ('versions','知识中心','知识版本管理','admin:knowledge',85),
 ('usage','知识中心','知识使用统计','admin:knowledge',86);
INSERT INTO sys_tenant_menu SELECT t.id,m.code FROM sys_tenant t CROSS JOIN sys_menu m
 WHERE m.code='history' OR m.permission_code='admin:knowledge';
INSERT INTO sys_role_menu SELECT tenant,id,m.code FROM
 (SELECT tenant,id FROM sys_role WHERE id IN ('platform','tenant_admin')) r CROSS JOIN sys_menu m
 WHERE m.permission_code='admin:knowledge';
INSERT INTO sys_role_menu SELECT DISTINCT r.tenant,r.role_id,'history' FROM sys_role_menu r JOIN sys_menu m ON m.code=r.menu_code WHERE m.permission_code='inventory:read';
CREATE TABLE kb_base(tenant VARCHAR(64),warehouse VARCHAR(64),base_id VARCHAR(64),enabled BOOLEAN NOT NULL,
 PRIMARY KEY(tenant,warehouse,base_id), FOREIGN KEY(tenant,warehouse) REFERENCES sys_warehouse(tenant,id));
CREATE TABLE kb_version(tenant VARCHAR(64),warehouse VARCHAR(64),base_id VARCHAR(64),title VARCHAR(100),rev INT,
 state VARCHAR(12) NOT NULL, author VARCHAR(64) NOT NULL, created TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
 body MEDIUMTEXT NOT NULL, PRIMARY KEY(tenant,warehouse,base_id,title,rev),
 FOREIGN KEY(tenant,warehouse,base_id) REFERENCES kb_base(tenant,warehouse,base_id));
CREATE TABLE kb_usage(tenant VARCHAR(64),warehouse VARCHAR(64),kind VARCHAR(12),hits INT,created TIMESTAMP DEFAULT CURRENT_TIMESTAMP);
CREATE INDEX kb_usage_scope ON kb_usage(tenant,warehouse,created);
