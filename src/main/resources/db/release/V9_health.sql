CREATE TABLE wms_health_day (
 tenant VARCHAR(64), warehouse VARCHAR(64), business_day DATE, material_code VARCHAR(128),
 outbound_qty INT NOT NULL CHECK(outbound_qty>=0), outbound_cost DECIMAL(20,4) NOT NULL CHECK(outbound_cost>=0),
 stock_value DECIMAL(20,4) NOT NULL CHECK(stock_value>=0), demand_qty INT NOT NULL CHECK(demand_qty>=0),
 PRIMARY KEY(tenant,warehouse,material_code,business_day),
 FOREIGN KEY(tenant,warehouse) REFERENCES sys_warehouse(tenant,id));
CREATE TABLE wms_health_lot (
 tenant VARCHAR(64), warehouse VARCHAR(64), business_day DATE, material_code VARCHAR(128), lot_no VARCHAR(128),
 received_on DATE NOT NULL, qty INT NOT NULL CHECK(qty>0), unit_cost DECIMAL(20,4) NOT NULL CHECK(unit_cost>=0),
 PRIMARY KEY(tenant,warehouse,business_day,material_code,lot_no),
 FOREIGN KEY(tenant,warehouse) REFERENCES sys_warehouse(tenant,id));
CREATE TABLE wms_health_order (
 tenant VARCHAR(64), warehouse VARCHAR(64), business_day DATE, material_code VARCHAR(128), order_no VARCHAR(64),
 due_on DATE, remaining_qty INT NOT NULL CHECK(remaining_qty>0), confirmed BOOLEAN NOT NULL,
 PRIMARY KEY(tenant,warehouse,business_day,material_code,order_no,due_on),
 FOREIGN KEY(tenant,warehouse) REFERENCES sys_warehouse(tenant,id));
CREATE TABLE wms_health_release (
 tenant VARCHAR(64), warehouse VARCHAR(64), business_day DATE, batch_id VARCHAR(64) NOT NULL,
 material_count INT NOT NULL CHECK(material_count>0), order_count INT NOT NULL CHECK(order_count>=0),
 PRIMARY KEY(tenant,warehouse,business_day),
 FOREIGN KEY(tenant,warehouse) REFERENCES sys_warehouse(tenant,id));
