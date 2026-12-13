CREATE UNIQUE INDEX uq_service_counter_name_lower
ON service_counter (LOWER(name));
