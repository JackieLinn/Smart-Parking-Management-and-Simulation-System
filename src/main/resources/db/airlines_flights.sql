/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

USE spmss_server;

SET @airport_code = 'SIM-AIRPORT-01';
SET @flight_start_date = DATE('2027-01-28');

START TRANSACTION;

INSERT INTO airlines (airport_id, airline_code, airline_name)
SELECT a.airport_id, airline.airline_code, airline.airline_name
FROM airports a
CROSS JOIN (
    SELECT 'AX' AS airline_code, 'Airport Express' AS airline_name
    UNION ALL SELECT 'BX', 'Blue Horizon'
    UNION ALL SELECT 'CX', 'Cloudway'
    UNION ALL SELECT 'DX', 'DeltaLink'
    UNION ALL SELECT 'EX', 'Eagle Air'
    UNION ALL SELECT 'FX', 'FlyNext'
    UNION ALL SELECT 'GX', 'Global Wings'
    UNION ALL SELECT 'HX', 'Horizon Air'
    UNION ALL SELECT 'IX', 'International Xpress'
    UNION ALL SELECT 'JX', 'Jetway'
    UNION ALL SELECT 'KX', 'Keystone Air'
    UNION ALL SELECT 'LX', 'LinkAir'
) airline
WHERE a.airport_code = @airport_code
ON DUPLICATE KEY UPDATE airline_name = VALUES(airline_name);

INSERT INTO flights (
    airport_id,
    airline_id,
    hall_id,
    flight_number,
    flight_direction,
    service_date,
    scheduled_at,
    flight_status
)
WITH RECURSIVE day_offsets (day_offset) AS (
    SELECT 0
    UNION ALL
    SELECT day_offset + 1 FROM day_offsets WHERE day_offset < 6
),
flight_slots (slot_number) AS (
    SELECT 0
    UNION ALL
    SELECT slot_number + 1 FROM flight_slots WHERE slot_number < 359
),
airline_codes AS (
    SELECT airline_code,
           ROW_NUMBER() OVER (ORDER BY airline_code) - 1 AS airline_index
    FROM airlines
    WHERE airport_id = (SELECT airport_id FROM airports WHERE airport_code = @airport_code)
      AND airline_code IN ('AX', 'BX', 'CX', 'DX', 'EX', 'FX', 'GX', 'HX', 'IX', 'JX', 'KX', 'LX')
),
schedule_slots AS (
    SELECT DATE_ADD(@flight_start_date, INTERVAL d.day_offset DAY) AS service_date,
           s.slot_number,
           FLOOR(s.slot_number / 2) AS direction_slot,
           CASE WHEN MOD(s.slot_number, 2) = 0 THEN 'DEPARTURE' ELSE 'ARRIVAL' END AS flight_direction,
           MOD(FLOOR(s.slot_number / 2), 12) AS airline_index,
           MOD(FLOOR(FLOOR(s.slot_number / 2) / 12)
               + MOD(FLOOR(s.slot_number / 2), 12), 6) + 1 AS hall_number,
           s.slot_number * 4 AS local_minute
    FROM day_offsets d
    CROSS JOIN flight_slots s
)
SELECT a.airport_id,
       al.airline_id,
       h.hall_id,
       CONCAT(al.airline_code,
              LPAD(CASE WHEN s.flight_direction = 'DEPARTURE'
                        THEN 101 + FLOOR(s.direction_slot / 12)
                        ELSE 116 + FLOOR(s.direction_slot / 12)
                   END, 3, '0')) AS flight_number,
       s.flight_direction,
       s.service_date,
       TIMESTAMPADD(MINUTE, s.local_minute,
                    TIMESTAMPADD(HOUR, -8, CAST(s.service_date AS DATETIME))) AS scheduled_at,
       'SCHEDULED'
FROM schedule_slots s
JOIN airports a ON a.airport_code = @airport_code
JOIN airline_codes ac ON ac.airline_index = s.airline_index
JOIN airlines al ON al.airport_id = a.airport_id AND al.airline_code = ac.airline_code
JOIN halls h ON h.airport_id = a.airport_id AND h.hall_code = CONCAT('H', s.hall_number)
ON DUPLICATE KEY UPDATE
    hall_id = VALUES(hall_id),
    scheduled_at = VALUES(scheduled_at),
    flight_status = 'SCHEDULED';

COMMIT;
