CREATE TABLE kb_reader (
 tenant VARCHAR(64), warehouse VARCHAR(64), base_id VARCHAR(64), role_id VARCHAR(64),
 PRIMARY KEY(tenant,warehouse,base_id,role_id),
 FOREIGN KEY(tenant,warehouse,base_id) REFERENCES kb_base(tenant,warehouse,base_id),
 FOREIGN KEY(tenant,role_id) REFERENCES sys_role(tenant,id));
