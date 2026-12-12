/*
 * Group 1 members
 * 2026248015 Lin Xiaoyi
 * 2026248027 Ren Zongxuan
 * 2026248068 Tang Chuanyue
 */

package tiei.ajp.project.repository;

import java.util.List;
import java.util.Map;

import tiei.ajp.project.utils.Insert;
import tiei.ajp.project.utils.Select;
import tiei.ajp.project.utils.Update;
import tiei.ajp.project.utils.Param;
import tiei.ajp.project.utils.Jdbc.Key;
import tiei.ajp.project.utils.Jdbc.RowMapper;

/**
 * SQL statements used by the airport and parking repositories.
 */
public interface ParkingSql {
    @Update("""
            UPDATE simulation_events SET event_status='COMPLETED', completed_at=UTC_TIMESTAMP(6)
            WHERE run_id=:run AND event_sequence IN (
                SELECT done.sequence_no FROM JSON_TABLE(:events, '$[*]' COLUMNS (sequence_no BIGINT PATH '$')) AS done
            )
            """)
    int completeEvents(@Param("run") long run, @Param("events") String events);

    @Insert("""
            INSERT INTO simulation_events (run_id, event_sequence, event_type, scheduled_at, event_status, event_payload)
            SELECT :run, plan.sequence_no, plan.kind, plan.event_at, 'PENDING', plan.payload
            FROM JSON_TABLE(:events, '$[*]' COLUMNS (
                sequence_no BIGINT PATH '$.sequence',
                kind VARCHAR(40) PATH '$.type',
                event_at DATETIME(6) PATH '$.at',
                payload JSON PATH '$.payload'
            )) AS plan
            """)
    int initialEvents(@Param("run") long run, @Param("events") String events);

    @Insert("""
            INSERT INTO parking_space_state (run_id, space_id, manually_disabled, enabled, changed_at)
            SELECT :run, seed.space_id, :disabled, NOT :disabled, :at
            FROM JSON_TABLE(:spaces, '$[*]' COLUMNS (space_id BIGINT PATH '$')) AS seed
            ON DUPLICATE KEY UPDATE manually_disabled=VALUES(manually_disabled),
                enabled=NOT (VALUES(manually_disabled) OR camera_failed OR sensor_failed), changed_at=VALUES(changed_at)
            """)
    int bulkSpaceState(@Param("run") long run, @Param("at") java.time.Instant at,
                       @Param("disabled") boolean disabled, @Param("spaces") String spaces);


    @Select("""
            SELECT * FROM simulation_runs WHERE airport_id=:airport AND run_status IN ('RUNNING','PAUSED')
                            ORDER BY run_id DESC LIMIT 1
            """)
    <T> List<T> latestRun(@Param("airport") long airport, RowMapper<T> mapper);

    @Update("""
            UPDATE simulation_runs SET run_status='CANCELLED', finished_at=UTC_TIMESTAMP(6)
            WHERE run_id=:run AND airport_id=:airport AND run_status IN ('RUNNING','PAUSED')
            """)
    int cancelRun(@Param("run") long run, @Param("airport") long airport);

    @Select("""
            SELECT event_sequence, event_type, scheduled_at, event_payload FROM simulation_events
                            WHERE run_id=:run AND event_status='PENDING' ORDER BY scheduled_at,event_sequence
            """)
    <T> List<T> pendingEvents(@Param("run") long run, RowMapper<T> mapper);

    @Select("""
            SELECT e.*, g.gate_code, h.hall_code, u.display_name, s.session_id
                        FROM entry_requests e JOIN parking_gates g ON g.gate_id=e.gate_id
                        LEFT JOIN halls h ON h.hall_id=e.requested_hall_id LEFT JOIN parking_users u ON u.user_id=e.user_id
                        LEFT JOIN parking_sessions s ON s.entry_request_id=e.entry_request_id
                        WHERE e.run_id=:run AND e.request_status IN ('WAITING','ASSIGNED','ENTERED') ORDER BY e.entry_request_id
            """)
    <T> List<T> runRequests(@Param("run") long run, RowMapper<T> mapper);

    @Select("""
            SELECT scan_data FROM entry_requests WHERE run_id=:run AND request_status IN ('WAITING','ASSIGNED')
                AND scan_data IS NOT NULL ORDER BY entry_request_id
            """)
    <T> List<T> waitingPlans(@Param("run") long run, RowMapper<T> mapper);

    @Update("UPDATE entry_requests SET scan_data=:payload WHERE entry_request_id=:id")
    int setWaitingPlan(@Param("id") Object id, @Param("payload") String payload);

    @Update("""
            UPDATE simulation_runs SET random_state_json=:state, simulation_time=:at,
                generated_vehicle_count=:generated WHERE run_id=:run
            """)
    int saveProgress(Map<String, Object> values);

    @Select("""
            SELECT s.*, g.gate_code AS exit_code FROM parking_sessions s
                        LEFT JOIN parking_gates g ON g.gate_id=s.exit_gate_id WHERE s.run_id=:run ORDER BY s.session_id
            """)
    <T> List<T> runVisits(@Param("run") long run, RowMapper<T> mapper);

    @Select("""
            SELECT * FROM space_occupancies WHERE run_id=:run ORDER BY session_id,occupancy_sequence
            """)
    <T> List<T> runOccupancies(@Param("run") long run, RowMapper<T> mapper);

    @Select("""
            SELECT * FROM parking_charges WHERE run_id=:run
            """)
    <T> List<T> runCharges(@Param("run") long run, RowMapper<T> mapper);

    @Select("""
            SELECT * FROM parking_penalties WHERE run_id=:run AND penalty_status IN ('ASSESSED','SETTLED')
            """)
    <T> List<T> runPenalties(@Param("run") long run, RowMapper<T> mapper);

    @Select("""
            SELECT * FROM security_incidents WHERE run_id=:run AND incident_type='WRONG_PARKING' ORDER BY incident_id
            """)
    <T> List<T> runIncidents(@Param("run") long run, RowMapper<T> mapper);

    @Select("""
            SELECT * FROM patrol_messages WHERE run_id=:run ORDER BY sent_at,patrol_message_id
            """)
    <T> List<T> runPatrol(@Param("run") long run, RowMapper<T> mapper);

    @Select("""
            SELECT * FROM parking_alerts WHERE run_id=:run ORDER BY parking_alert_id
            """)
    <T> List<T> runAlerts(@Param("run") long run, RowMapper<T> mapper);

    @Select("""
            SELECT COUNT(*) FROM information_schema.tables
            WHERE table_schema = DATABASE() AND table_name = 'alert_patrol_reports'
            """)
    List<Integer> patrolReportTable(RowMapper<Integer> mapper);

    @Update("""
            CREATE TABLE IF NOT EXISTS alert_patrol_reports (
                parking_alert_id BIGINT UNSIGNED NOT NULL COMMENT 'Operational alert addressed by the report / 巡逻报告对应的运行告警',
                officer_id BIGINT UNSIGNED NOT NULL COMMENT 'Patrol officer submitting the report / 提交报告的巡逻员',
                reported_at DATETIME(6) NOT NULL COMMENT 'Report time in simulated UTC / 报告时间（仿真 UTC）',
                notes VARCHAR(1000) NOT NULL COMMENT 'Patrol observations or action taken / 巡逻观察结果或采取的措施',
                PRIMARY KEY (parking_alert_id),
                CONSTRAINT fk_alert_patrol_report_alert FOREIGN KEY (parking_alert_id) REFERENCES parking_alerts (parking_alert_id),
                CONSTRAINT fk_alert_patrol_report_officer FOREIGN KEY (officer_id) REFERENCES patrol_officers (patrol_officer_id)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Patrol responses to operational alerts / 运行告警的巡逻处置报告'
            """)
    int createPatrolReportTable();

    @Select("""
            SELECT a.*, p.officer_id, p.reported_at, p.notes
            FROM parking_alerts a LEFT JOIN alert_patrol_reports p USING (parking_alert_id)
            WHERE a.run_id = :run AND (a.alert_type IN ('ENTRY_TRAVEL_TIMEOUT', 'EXIT_TRAVEL_TIMEOUT', 'PARKING_OVERSTAY')
                OR (a.alert_type = 'ZONE_OCCUPANCY' AND a.threshold_percent = 80))
            ORDER BY a.parking_alert_id
            """)
    <T> List<T> runPatrolAlerts(@Param("run") long run, RowMapper<T> mapper);

    @Insert("""
            INSERT INTO alert_patrol_reports (parking_alert_id, officer_id, reported_at, notes)
            VALUES (:alert, :officer, :at, :notes)
            """)
    int insertPatrolAlertReport(@Param("alert") Object alert, @Param("officer") long officer,
                                @Param("at") java.time.Instant at, @Param("notes") String notes);

    @Select("""
            SELECT * FROM parking_space_state WHERE run_id=:run
            """)
    <T> List<T> runSpaces(@Param("run") long run, RowMapper<T> mapper);

    @Select("""
            SELECT * FROM employee_monthly_bills WHERE run_id=:run AND debited_at IS NOT NULL
            """)
    <T> List<T> runBills(@Param("run") long run, RowMapper<T> mapper);

    @Select("""
            SELECT * FROM transport_pass_payments WHERE run_id=:run AND payment_status='PAID'
            """)
    <T> List<T> runPasses(@Param("run") long run, RowMapper<T> mapper);

    @Select("""
            SELECT run_id FROM simulation_runs WHERE airport_id=:airport AND run_status='COMPLETED' ORDER BY run_id DESC LIMIT 1
            """)
    <T> List<T> latestHistoryRun(@Param("airport") long airport, RowMapper<T> mapper);

    @Select("""
            SELECT r.run_id, r.run_name, r.simulation_time,
                JSON_UNQUOTE(JSON_EXTRACT(r.scenario_config, '$.start')) AS scenario_start,
                (SELECT MIN(e.requested_at) FROM entry_requests e WHERE e.run_id=r.run_id) AS first_request
            FROM simulation_runs r
            WHERE r.airport_id=:airport AND r.run_status IN ('COMPLETED','RUNNING','PAUSED','CANCELLED')
            ORDER BY r.run_id DESC
            """)
    <T> List<T> reportRuns(@Param("airport") long airport, RowMapper<T> mapper);

    @Select("""
            SELECT p.payment_transaction_id, p.transaction_type, p.payment_method,
                p.amount, p.currency_code, p.completed_at, COALESCE(s.license_plate, m.license_plate) AS plate
            FROM payment_transactions p
            LEFT JOIN parking_sessions s ON s.session_id=p.session_id
            LEFT JOIN transport_pass_payments m ON m.transport_pass_payment_id=p.transport_pass_payment_id
            WHERE p.run_id=:run AND p.transaction_status='APPROVED'
                AND p.completed_at>=:from AND p.completed_at<:until
                AND (:type IS NULL OR p.transaction_type=:type)
            ORDER BY p.completed_at DESC, p.payment_transaction_id DESC
            """)
    <T> List<T> reportPayments(@Param("run") long run, @Param("from") java.time.Instant from,
                               @Param("until") java.time.Instant until, @Param("type") String type, RowMapper<T> mapper);

    @Select("""
            SELECT currency_code, SUM(total_amount) AS amount
            FROM employee_monthly_bills
            WHERE run_id=:run AND bill_status IN ('OPEN','READY','FAILED','REVERSED')
            GROUP BY currency_code ORDER BY currency_code
            """)
    <T> List<T> unpaidMonthlyTotals(@Param("run") long run, RowMapper<T> mapper);

    @Select("""
            SELECT license_plate FROM parking_sessions
            WHERE run_id=:run AND entered_at IS NOT NULL
            GROUP BY license_plate HAVING COUNT(*) > 1
            ORDER BY license_plate
            """)
    List<String> repeatVisitPlates(@Param("run") long run, RowMapper<String> mapper);

    @Select("""
            SELECT s.session_id, s.user_id, s.user_type_snapshot, s.entered_at, s.exited_at,
                   c.parking_amount, c.currency_code, c.monthly_bill_id
            FROM parking_sessions s
            LEFT JOIN parking_charges c ON c.session_id=s.session_id
            WHERE s.run_id=:run AND s.license_plate=:plate AND s.entered_at IS NOT NULL
            ORDER BY s.entered_at, s.session_id
            """)
    <T> List<T> reportVehicleVisits(@Param("run") long run, @Param("plate") String plate, RowMapper<T> mapper);

    @Select("""
            SELECT b.monthly_bill_id AS record_id, 'EMPLOYEE_MONTHLY_DEBIT' AS payment_type,
                   b.billing_month, b.total_amount AS amount, b.currency_code, b.debited_at AS paid_at
            FROM employee_monthly_bills b
            WHERE b.run_id=:run AND EXISTS (
                SELECT 1 FROM parking_charges c JOIN parking_sessions s ON s.session_id=c.session_id
                WHERE c.monthly_bill_id=b.monthly_bill_id AND s.run_id=:run AND s.license_plate=:plate
            )
            UNION ALL
            SELECT p.transport_pass_payment_id, 'TRANSPORT_PASS_PURCHASE',
                   p.billing_month, p.amount, p.currency_code, p.paid_at
            FROM transport_pass_payments p
            WHERE p.run_id=:run AND p.license_plate=:plate
            ORDER BY billing_month, payment_type, record_id
            """)
    <T> List<T> reportVehicleMonthlyPayments(@Param("run") long run, @Param("plate") String plate, RowMapper<T> mapper);

    @Select("""
            SELECT simulation_time FROM simulation_runs WHERE airport_id=:airport
                AND run_status='COMPLETED' ORDER BY run_id DESC LIMIT 1
            """)
    <T> List<T> latestHistoryTime(@Param("airport") long airport, RowMapper<T> mapper);

    @Update("""
            UPDATE simulation_runs SET simulation_time=:at,
                expected_vehicle_count=expected_vehicle_count+1, generated_vehicle_count=generated_vehicle_count+1
            WHERE run_id=:run
            """)
    int manualArrival(@Param("run") long run, @Param("at") java.time.Instant at);

    @Update("UPDATE simulation_runs SET simulation_time=:at WHERE run_id=:run")
    int manualProgress(@Param("run") long run, @Param("at") java.time.Instant at);

    @Update("""
            UPDATE parking_alerts SET alert_status='RESOLVED', resolved_at=:at
            WHERE run_id=:run AND session_id=:session AND alert_type='PARKING_OVERSTAY' AND alert_status='ACTIVE'
            """)
    int resolveOverstay(@Param("run") long run, @Param("session") Object session, @Param("at") java.time.Instant at);

    @Update("UPDATE simulation_runs SET run_status='COMPLETED', finished_at=UTC_TIMESTAMP(6) WHERE run_id=:run")
    int finishManualRun(@Param("run") long run);

    @Select("SELECT GET_LOCK(:name, 0)")
    <T> List<T> lockAirport(@Param("name") String name, RowMapper<T> mapper);

    @Select("""
            SELECT COALESCE(MAX(event_sequence),-1) AS seq FROM simulation_events WHERE run_id=:run
            """)
    <T> List<T> maxEvent(@Param("run") long run, RowMapper<T> mapper);

    @Update("""
            UPDATE registered_vehicles SET user_id=:user_id, vehicle_type=:vehicle_type, length_m=:length_m,
                width_m=:width_m, height_m=:height_m, accessible_permit_verified=:accessible_permit_verified
            WHERE vehicle_id=:id
            """)
    int updateRegistration(Map<String, Object> values);

    @Insert(value = """
            INSERT INTO simulation_runs (
            airport_id, run_name, run_status, scenario_name, scenario_config, pricing_config, random_seed,
            generator_version, time_scale, started_at, simulation_time, expected_vehicle_count, layout_fingerprint
            ) VALUES (
            :airport_id, :run_name, :run_status, :scenario_name, :scenario_config, :pricing_config, :random_seed,
            :generator_version, :time_scale, :started_at, :simulation_time, :expected_vehicle_count,
            :layout_fingerprint
            )
            """, generatedKey = true)
    long simulationRuns(Map<String, Object> values);

    @Insert(value = """
            INSERT INTO entry_requests (
            run_id, gate_id, request_status, license_plate, user_id, user_type_snapshot, vehicle_id, vehicle_type,
            vehicle_length_m, vehicle_width_m, vehicle_height_m, credential_code_snapshot,
            departing_flight_number_input, arriving_flight_number_input, airline_code_input,
            destination_hall_code_input, departing_flight_id, arriving_flight_id, airline_id, requested_hall_id,
            intended_stay_seconds, needs_charging, needs_accessible_space, accessible_permit_verified,
            departing_flight_at, is_arrival_flight_trip, requested_at, assigned_at
            ) VALUES (
            :run_id, :gate_id, :request_status, :license_plate, :user_id, :user_type_snapshot, :vehicle_id,
            :vehicle_type, :vehicle_length_m, :vehicle_width_m, :vehicle_height_m, :credential_code_snapshot,
            :departing_flight_number_input, :arriving_flight_number_input, :airline_code_input,
            :destination_hall_code_input, :departing_flight_id, :arriving_flight_id, :airline_id,
            :requested_hall_id, :intended_stay_seconds, :needs_charging, :needs_accessible_space,
            :accessible_permit_verified, :departing_flight_at, :is_arrival_flight_trip, :requested_at, :assigned_at
            )
            """, generatedKey = true)
    Key entryRequests(Map<String, Object> values);

    @Insert(value = """
            INSERT INTO parking_sessions (
            run_id, entry_request_id, vehicle_id, user_id, license_plate, user_type_snapshot,
            vehicle_type_snapshot, assigned_space_id, resolved_hall_id, departing_flight_id, arriving_flight_id,
            airline_id, intended_stay_seconds, needs_charging, needs_accessible_space, accessible_permit_verified,
            session_status, reserved_at, assigned_at, entry_gate_id
            ) VALUES (
            :run_id, :entry_request_id, :vehicle_id, :user_id, :license_plate, :user_type_snapshot,
            :vehicle_type_snapshot, :assigned_space_id, :resolved_hall_id, :departing_flight_id,
            :arriving_flight_id, :airline_id, :intended_stay_seconds, :needs_charging, :needs_accessible_space,
            :accessible_permit_verified, :session_status, :reserved_at, :assigned_at, :entry_gate_id
            )
            """, generatedKey = true)
    Key parkingSessions(Map<String, Object> values);

    @Insert("""
            INSERT INTO space_occupancies (
            run_id, session_id, space_id, occupancy_sequence, correctly_parked, parked_at, left_at
            ) VALUES (
            :run_id, :session_id, :space_id, :occupancy_sequence, :correctly_parked, :parked_at, :left_at
            )
            ON DUPLICATE KEY UPDATE
            left_at=VALUES(left_at)
            """)
    int spaceOccupancies(Map<String, Object> values);

    @Insert(value = """
            INSERT INTO parking_users (
            airport_id, user_code, display_name, user_type, airline_id, credential_code, credential_type
            ) VALUES (
            :airport_id, :user_code, :display_name, :user_type, :airline_id, :credential_code, :credential_type
            ) ON DUPLICATE KEY UPDATE user_id=LAST_INSERT_ID(user_id)
            """, generatedKey = true)
    Key parkingUsers(Map<String, Object> values);

    @Insert(value = """
            INSERT INTO registered_vehicles (
            user_id, license_plate, vehicle_type, length_m, width_m, height_m, accessible_permit_verified
            ) VALUES (
            :user_id, :license_plate, :vehicle_type, :length_m, :width_m, :height_m, :accessible_permit_verified
            )
            ON DUPLICATE KEY UPDATE
            vehicle_id=LAST_INSERT_ID(vehicle_id), user_id=VALUES(user_id), vehicle_type=VALUES(vehicle_type), length_m=VALUES(length_m),
            width_m=VALUES(width_m), height_m=VALUES(height_m),
            accessible_permit_verified=VALUES(accessible_permit_verified)
            """, generatedKey = true)
    Key registeredVehicles(Map<String, Object> values);

    @Insert(value = """
            INSERT INTO security_incidents (
            run_id, session_id, incident_type, assigned_space_id, last_observed_space_id, incident_status,
            detected_at
            ) VALUES (
            :run_id, :session_id, :incident_type, :assigned_space_id, :last_observed_space_id, :incident_status,
            :detected_at
            )
            """, generatedKey = true)
    Key securityIncidents(Map<String, Object> values);

    @Insert("""
            INSERT INTO patrol_messages (
            run_id, incident_id, officer_id, message_type, message_text, sent_at
            ) VALUES (
            :run_id, :incident_id, :officer_id, :message_type, :message_text, :sent_at
            )
            ON DUPLICATE KEY UPDATE
            message_text=VALUES(message_text), sent_at=VALUES(sent_at)
            """)
    int patrolMessages(Map<String, Object> values);

    @Insert("""
            INSERT INTO parking_penalties (
            run_id, session_id, incident_id, occupancy_id, space_id, officer_id, penalty_type, fine_reason,
            amount, currency_code, issued_at
            ) VALUES (
            :run_id, :session_id, :incident_id, :occupancy_id, :space_id, :officer_id, :penalty_type,
            :fine_reason, :amount, :currency_code, :issued_at
            )
            ON DUPLICATE KEY UPDATE
            amount=VALUES(amount)
            """)
    int parkingPenalties(Map<String, Object> values);

    @Insert(value = """
            INSERT INTO parking_alerts (
            run_id, alert_type, zone_id, space_id, session_id, incident_id, device_component, threshold_percent,
            occupied_spaces, zone_capacity, detected_at, alert_message
            ) VALUES (
            :run_id, :alert_type, :zone_id, :space_id, :session_id, :incident_id, :device_component,
            :threshold_percent, :occupied_spaces, :zone_capacity, :detected_at, :alert_message
            )
            """, generatedKey = true)
    Key parkingAlerts(Map<String, Object> values);

    @Insert("""
            INSERT INTO parking_space_state (
            run_id, space_id, manually_disabled, camera_failed, sensor_failed, enabled, changed_at
            ) VALUES (
            :run_id, :space_id, :manually_disabled, :camera_failed, :sensor_failed, :enabled, :changed_at
            )
            ON DUPLICATE KEY UPDATE
            manually_disabled=VALUES(manually_disabled), camera_failed=VALUES(camera_failed),
            sensor_failed=VALUES(sensor_failed), enabled=VALUES(enabled), changed_at=VALUES(changed_at)
            """)
    int parkingSpaceState(Map<String, Object> values);

    @Insert("""
            INSERT INTO parking_charges (
            run_id, session_id, currency_code, billable_duration_seconds, base_parking_amount, discount_percent,
            parking_amount, penalty_amount, electronic_due_amount, automatic_debit_amount, monthly_bill_amount,
            settlement_type, tariff_snapshot, calculated_at
            ) VALUES (
            :run_id, :session_id, :currency_code, :billable_duration_seconds, :base_parking_amount,
            :discount_percent, :parking_amount, :penalty_amount, :electronic_due_amount, :automatic_debit_amount,
            :monthly_bill_amount, :settlement_type, :tariff_snapshot, :calculated_at
            )
            ON DUPLICATE KEY UPDATE
            session_id=VALUES(session_id)
            """)
    int parkingCharges(Map<String, Object> values);

    @Insert("""
            INSERT INTO payment_transactions (
            run_id, session_id, monthly_bill_id, transport_pass_payment_id, transaction_type, payment_method,
            transaction_status, amount, currency_code, idempotency_key, initiated_at, completed_at
            ) VALUES (
            :run_id, :session_id, :monthly_bill_id, :transport_pass_payment_id, :transaction_type,
            :payment_method, :transaction_status, :amount, :currency_code,
            CASE :transaction_type
                WHEN 'EXIT_PAYMENT' THEN CONCAT('exit:', :session_id)
                WHEN 'SUBSCRIPTION_DEBIT' THEN CONCAT('subscription:', :session_id)
                WHEN 'EMPLOYEE_MONTHLY_DEBIT' THEN CONCAT('monthly:', :monthly_bill_id)
                WHEN 'TRANSPORT_PASS_PURCHASE' THEN CONCAT('pass:', :transport_pass_payment_id)
            END, :initiated_at, :completed_at
            )
            ON DUPLICATE KEY UPDATE
            idempotency_key=VALUES(idempotency_key)
            """)
    int paymentTransactions(Map<String, Object> values);

    @Insert("""
            INSERT INTO employee_monthly_bills (
            run_id, user_id, billing_month, currency_code, total_amount, bill_status, debit_due_at, debited_at
            ) VALUES (
            :run_id, :user_id, :billing_month, :currency_code, :total_amount, :bill_status, :debit_due_at,
            :debited_at
            )
            ON DUPLICATE KEY UPDATE
            total_amount=VALUES(total_amount), bill_status=VALUES(bill_status), debit_due_at=VALUES(debit_due_at),
            debited_at=VALUES(debited_at)
            """)
    int employeeMonthlyBills(Map<String, Object> values);

    @Insert("""
            INSERT INTO transport_pass_payments (
            run_id, user_id, vehicle_id, license_plate, billing_month, currency_code, amount, payment_status,
            paid_at
            ) VALUES (
            :run_id, :user_id, :vehicle_id, :license_plate, :billing_month, :currency_code, :amount,
            :payment_status, :paid_at
            )
            ON DUPLICATE KEY UPDATE
            license_plate=VALUES(license_plate)
            """)
    int transportPassPayments(Map<String, Object> values);

    @Insert("""
            INSERT INTO simulation_checkpoints (
            run_id, checkpoint_sequence, last_completed_event_sequence, simulation_time, state_schema_version,
            state_payload, payload_sha256
            ) VALUES (
            :run_id, :checkpoint_sequence, :last_completed_event_sequence, :simulation_time,
            :state_schema_version, :state_payload, :payload_sha256
            )
            """)
    int simulationCheckpoints(Map<String, Object> values);

    @Insert("""
            INSERT INTO simulation_events (
            run_id, event_sequence, event_type, scheduled_at, event_status, event_payload
            ) VALUES (
            :run_id, :event_sequence, :event_type, :scheduled_at, :event_status, :event_payload
            )
            ON DUPLICATE KEY UPDATE
            event_status=VALUES(event_status)
            """)
    int simulationEvents(Map<String, Object> values);

    @Insert("""
            INSERT INTO simulation_events (run_id, event_sequence, event_type, scheduled_at, event_status, event_payload)
            VALUES (:run, :sequence, 'PATROL_RESPONSE', :at, 'PENDING',
                JSON_OBJECT('incident', CAST(:incident AS UNSIGNED)))
            """)
    int patrolResponse(Map<String, Object> values);

    @Update("""
            UPDATE entry_requests SET request_status='ASSIGNED', assigned_at=:assigned_at WHERE entry_request_id=:id
            """)
    int requestAssigned(Map<String, Object> values);

    @Update("""
            UPDATE entry_requests SET request_status='ENTERED', entered_at=:entered_at WHERE entry_request_id=:id
            """)
    int requestEntered(Map<String, Object> values);

    @Update("""
            UPDATE parking_sessions SET session_status=:status, assigned_space_released=:released,
                entered_at=:entered_at, arrived_at_exit=:arrived_at_exit, exit_gate_id=:exit_gate_id,
                paid_at=:paid_at, payment_method=:payment_method, exited_at=:exited_at WHERE session_id=:id
            """)
    int sessionState(Map<String, Object> values);

    @Update("""
            UPDATE security_incidents SET last_observed_space_id=:space, incident_status=:status,
                assigned_officer_id=:officer, officer_assigned_at=:assigned, patrol_completed_at=:completed,
                move_deadline=:deadline, driver_notified_at=:notified, closed_at=:closed,
                corrected=:corrected, review_required=:review, reviewed=:reviewed WHERE incident_id=:id
            """)
    int incidentState(Map<String, Object> values);

    @Update("""
            UPDATE parking_penalties SET penalty_status='WAIVED'
                WHERE incident_id=:id AND penalty_status='ASSESSED'
            """)
    int waiveIncidentFine(Map<String, Object> values);

    @Update("""
            UPDATE parking_penalties SET penalty_status='SETTLED' WHERE session_id=:id AND penalty_status='ASSESSED'
            """)
    int visitPaid(Map<String, Object> values);

    @Update("""
            UPDATE parking_alerts SET alert_status='RESOLVED', resolved_at=:resolved_at WHERE parking_alert_id=:id
            """)
    int resolveAlert(Map<String, Object> values);

    @Update("""
            UPDATE parking_charges SET monthly_bill_id=:bill WHERE session_id=:session
            """)
    int linkBill(Map<String, Object> values);

    @Update("""
            UPDATE simulation_runs SET run_status=:status, simulation_time=:at, finished_at=:finished,
                generated_vehicle_count=:generated_vehicle_count WHERE run_id=:id
            """)
    int runState(Map<String, Object> values);


    @Select("""
            SELECT airport_id, time_zone, layout_config FROM airports WHERE airport_code=:airport
            """)
    <T> List<T> airport(@Param("airport") Object airport, RowMapper<T> mapper);

    @Select("""
            SELECT patrol_officer_id, officer_code, display_name FROM patrol_officers
                WHERE airport_id=:airport AND is_active=1 ORDER BY officer_code
            """)
    <T> List<T> officers(@Param("airport") Object airport, RowMapper<T> mapper);

    @Select("""
            SELECT f.flight_id, f.flight_number, f.flight_direction, f.service_date, f.scheduled_at, h.hall_code,
                   a.airline_code FROM flights f JOIN halls h ON f.hall_id=h.hall_id
                JOIN airlines a ON a.airline_id=f.airline_id WHERE f.airport_id=:airport
                AND f.flight_status NOT IN ('CANCELLED','DIVERTED') ORDER BY f.scheduled_at, f.flight_id
            """)
    <T> List<T> flights(@Param("airport") Object airport, RowMapper<T> mapper);

    @Select("""
            SELECT hall_code AS code, hall_id AS id FROM halls WHERE airport_id=:airport
            """)
    <T> List<T> halls(@Param("airport") Object airport, RowMapper<T> mapper);

    @Select("""
            SELECT zone_code AS code, zone_id AS id FROM parking_zones WHERE airport_id=:airport
            """)
    <T> List<T> zones(@Param("airport") Object airport, RowMapper<T> mapper);

    @Select("""
            SELECT gate_code AS code, gate_id AS id FROM parking_gates WHERE airport_id=:airport
            """)
    <T> List<T> gates(@Param("airport") Object airport, RowMapper<T> mapper);

    @Select("""
            SELECT airline_code AS code, airline_id AS id FROM airlines WHERE airport_id=:airport
            """)
    <T> List<T> airlines(@Param("airport") Object airport, RowMapper<T> mapper);

    @Select("""
            SELECT s.space_code AS code, s.space_id AS id, s.space_category, s.vehicle_type,
                   s.has_charger, s.is_accessible, s.is_operational FROM parking_spaces s
                JOIN parking_blocks b ON b.block_id=s.block_id JOIN parking_zones z ON z.zone_id=b.zone_id
                WHERE z.airport_id=:airport
            """)
    <T> List<T> spaces(@Param("airport") Object airport, RowMapper<T> mapper);

    @Select("""
            SELECT user_id FROM parking_users WHERE airport_id=:airport AND user_code=:code
            """)
    <T> List<T> account(@Param("airport") Object airport, @Param("code") Object code, RowMapper<T> mapper);

    @Select("""
            SELECT vehicle_id FROM registered_vehicles WHERE license_plate=:plate
            """)
    <T> List<T> vehicle(@Param("plate") Object plate, RowMapper<T> mapper);

    @Select("""
            SELECT occupancy_id FROM space_occupancies WHERE session_id=:session AND occupancy_sequence=:sequence
            """)
    Key occupancy(@Param("session") Object session, @Param("sequence") Object sequence);

    @Select("""
            SELECT monthly_bill_id FROM employee_monthly_bills WHERE run_id=:run AND user_id=:user AND billing_month=:month
            """)
    Key bill(@Param("run") Object run, @Param("user") Object user, @Param("month") Object month);

    @Select("""
            SELECT transport_pass_payment_id FROM transport_pass_payments WHERE run_id=:run AND license_plate=:plate AND billing_month=:month
            """)
    Key pass(@Param("run") Object run, @Param("plate") Object plate, @Param("month") Object month);
}
