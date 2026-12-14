-- One single-warehouse WMS instance. A fresh snapshot is required every day.
CREATE TABLE IF NOT EXISTS wms_supply_plan (
 material_code VARCHAR(128) NOT NULL, plan_date DATE NOT NULL,
 daily_qty INT NOT NULL CHECK (daily_qty >= 0),
 safety_qty INT NOT NULL CHECK (safety_qty >= 0),
 lead_days INT NOT NULL CHECK (lead_days BETWEEN 1 AND 365),
 PRIMARY KEY (material_code, plan_date)
);
-- Only confirmed outstanding receipts, aggregated per day, not already booked into inventory.
CREATE TABLE IF NOT EXISTS wms_supply_receipt (
 material_code VARCHAR(128) NOT NULL, plan_date DATE NOT NULL,
 arrival_day INT NOT NULL CHECK (arrival_day BETWEEN 1 AND 365),
 quantity INT NOT NULL CHECK (quantity > 0),
 PRIMARY KEY (material_code, plan_date, arrival_day)
);
