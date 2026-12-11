-- Group 1 members
-- 2026248015 Lin Xiaoyi
-- 2026248027 Ren Zongxuan
-- 2026248068 Tang Chuanyue
--
-- Patrol roster for the full-capacity simulation.
-- Run after parking_layout_12000.sql.

USE spmss_server;

INSERT INTO patrol_officers (airport_id, officer_code, display_name)
WITH RECURSIVE officer_numbers (officer_number) AS (
    SELECT 1
    UNION ALL
    SELECT officer_number + 1
    FROM officer_numbers
    WHERE officer_number < 20
)
SELECT
    (SELECT airport_id FROM airports WHERE airport_code = 'SIM-AIRPORT-01'),
    CONCAT('P', LPAD(officer_number, 2, '0')),
    CONCAT('Patrol officer ', officer_number)
FROM officer_numbers
ON DUPLICATE KEY UPDATE display_name = VALUES(display_name);

SELECT COUNT(*) AS imported_patrol_officers
FROM patrol_officers AS officer
JOIN airports AS airport ON airport.airport_id = officer.airport_id
WHERE airport.airport_code = 'SIM-AIRPORT-01'
  AND officer.officer_code REGEXP '^P(0[1-9]|1[0-9]|20)$';
