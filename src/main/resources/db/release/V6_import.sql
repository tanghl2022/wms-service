-- Run in an empty V6 target AFTER provisioning the verified tenant and warehouse.
-- Replace legacy_wms with the source schema. Set @tenant and @warehouse in this session.
-- Quiesce writes, verify V2 and counts, use strict mode, rollback on any error.
START TRANSACTION;
INSERT INTO wms_inventory SELECT @tenant,@warehouse,i.* FROM legacy_wms.wms_inventory i;
INSERT INTO wms_inventory_location SELECT @tenant,@warehouse,l.* FROM legacy_wms.wms_inventory_location l;
INSERT INTO wms_inventory_operation SELECT @tenant,@warehouse,o.* FROM legacy_wms.wms_inventory_operation o;
INSERT INTO wms_supply_plan SELECT @tenant,@warehouse,p.* FROM legacy_wms.wms_supply_plan p;
INSERT INTO wms_supply_receipt SELECT @tenant,@warehouse,r.* FROM legacy_wms.wms_supply_receipt r;
INSERT INTO wms_sop SELECT @tenant,@warehouse,s.* FROM legacy_wms.wms_sop s;
INSERT INTO wms_freeze_proposal SELECT * FROM legacy_wms.wms_freeze_proposal
 WHERE tenant=@tenant AND warehouse=@warehouse;
-- Compare every table count and check proposal ownership before explicit COMMIT or ROLLBACK.
