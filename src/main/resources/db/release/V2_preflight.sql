-- Read only. Both result sets must be empty. Investigate anomalies in the source WMS.
SELECT material_code, total_qty, reserved_qty, frozen_qty FROM wms_inventory
WHERE total_qty IS NULL OR reserved_qty IS NULL OR frozen_qty IS NULL
   OR total_qty < 0 OR reserved_qty < 0 OR frozen_qty < 0
   OR reserved_qty + frozen_qty > total_qty;
SELECT material_code, COUNT(*) AS rows_per_material FROM wms_inventory
GROUP BY material_code HAVING COUNT(*) > 1;
