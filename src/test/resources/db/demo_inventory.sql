-- MySQL 8. Test database only, after V1.sql. No overwrites.
-- Run in a fresh session. Stop and ROLLBACK on any error.
START TRANSACTION;
INSERT INTO wms_inventory (material_code,total_qty,reserved_qty,frozen_qty,version,create_time,update_time)
VALUES ('MAT001',130,20,10,0,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP),
       ('MAT002',100,80,15,0,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP),
       ('MAT003',0,0,0,0,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP);
INSERT INTO wms_inventory_location (material_code,location_code,quantity)
VALUES ('MAT001','A-01',80),('MAT001','A-02',50),('MAT002','B-01',100);
COMMIT;
SELECT material_code,total_qty,reserved_qty,frozen_qty FROM wms_inventory
WHERE material_code IN ('MAT001','MAT002','MAT003');
