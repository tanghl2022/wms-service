-- Apply once after V6_fresh.sql.
CREATE TABLE sys_password (
 tenant VARCHAR(64), user_id VARCHAR(64), salt VARCHAR(64) NOT NULL, verifier VARCHAR(128) NOT NULL,
 failures INT NOT NULL DEFAULT 0, locked_until BIGINT NOT NULL DEFAULT 0,
 PRIMARY KEY(tenant,user_id), FOREIGN KEY(tenant,user_id) REFERENCES sys_user(tenant,id)
);
CREATE TABLE sys_session (
 digest CHAR(64) PRIMARY KEY, tenant VARCHAR(64) NOT NULL, warehouse VARCHAR(64) NOT NULL,
 user_id VARCHAR(64) NOT NULL, role_id VARCHAR(64) NOT NULL, expires_at BIGINT NOT NULL,
 FOREIGN KEY(tenant,warehouse,user_id,role_id) REFERENCES sys_user_role(tenant,warehouse,user_id,role_id) ON DELETE CASCADE
);
CREATE TABLE sys_dictionary (
 tenant VARCHAR(64), category VARCHAR(64), id VARCHAR(64), label VARCHAR(128) NOT NULL,
 enabled BOOLEAN NOT NULL, PRIMARY KEY(tenant,category,id), FOREIGN KEY(tenant) REFERENCES sys_tenant(id)
);
CREATE TABLE sys_event (
 id BIGINT AUTO_INCREMENT PRIMARY KEY, tenant VARCHAR(64) NOT NULL, warehouse VARCHAR(64) NOT NULL,
 actor VARCHAR(64) NOT NULL, kind VARCHAR(16) NOT NULL, event_name VARCHAR(64) NOT NULL,
 target VARCHAR(255) NOT NULL, succeeded BOOLEAN NOT NULL, occurred_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX sys_event_lookup ON sys_event(tenant,kind,id);
INSERT INTO sys_menu(code,section_name,label,permission_code,sort_order) VALUES
 ('tenants','系统管理','租户管理','platform:tenants',110),
 ('warehouses','系统管理','仓库管理','admin:warehouses',120),
 ('users','系统管理','用户管理','admin:users',130),
 ('roles','系统管理','角色与权限','admin:roles',140),
 ('menus','系统管理','菜单管理','platform:menus',150),
 ('dictionary','系统管理','数据字典','admin:dictionary',160),
 ('operations','系统审计','操作日志','admin:operations',170),
 ('logins','系统审计','登录日志','admin:logins',180);
