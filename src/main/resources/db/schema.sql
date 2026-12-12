-- Group 1 members
-- 2026248015 Lin Xiaoyi
-- 2026248027 Ren Zongxuan
-- 2026248068 Tang Chuanyue
--
-- Smart Parking Management and Simulation System database schema.
-- All DATETIME values are stored as UTC by the application.

CREATE DATABASE IF NOT EXISTS spmss_server
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_0900_ai_ci;

USE spmss_server;

CREATE TABLE IF NOT EXISTS airports (
    airport_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Airport primary key / 机场主键',
    airport_code VARCHAR(32) NOT NULL COMMENT 'Unique airport code / 唯一机场代码',
    airport_name VARCHAR(160) NOT NULL COMMENT 'Airport display name / 机场名称',
    time_zone VARCHAR(64) NOT NULL COMMENT 'IANA time zone used for local schedules and billing / 航班与账单使用的 IANA 时区',
    layout_config JSON NOT NULL COMMENT 'Source layout geometry and allocation configuration / 布局几何及车位配置源数据',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT 'Record creation time in UTC / 记录创建时间（UTC）',
    PRIMARY KEY (airport_id),
    UNIQUE KEY uk_airports_code (airport_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Airport facilities / 机场设施';

CREATE TABLE IF NOT EXISTS halls (
    hall_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Hall primary key / 航站楼主键',
    airport_id BIGINT UNSIGNED NOT NULL COMMENT 'Airport containing this hall / 所属机场',
    hall_code VARCHAR(32) NOT NULL COMMENT 'Airport-local hall code / 机场内航站楼代码',
    display_order INT UNSIGNED NOT NULL COMMENT 'Display order in maps and reports / 地图与报表显示顺序',
    hall_name VARCHAR(120) NULL COMMENT 'Optional hall display name / 可选航站楼名称',
    PRIMARY KEY (hall_id),
    UNIQUE KEY uk_halls_airport_code (airport_id, hall_code),
    UNIQUE KEY uk_halls_airport_order (airport_id, display_order),
    CONSTRAINT fk_halls_airport FOREIGN KEY (airport_id) REFERENCES airports (airport_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Airport terminals and halls / 航站楼与大厅';

CREATE TABLE IF NOT EXISTS parking_zones (
    zone_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Parking zone primary key / 停车区域主键',
    airport_id BIGINT UNSIGNED NOT NULL COMMENT 'Airport containing this zone / 所属机场',
    zone_code VARCHAR(32) NOT NULL COMMENT 'Airport-local parking zone code / 机场内停车区域代码',
    display_order INT UNSIGNED NOT NULL COMMENT 'Display order on the airport map / 机场地图显示顺序',
    PRIMARY KEY (zone_id),
    UNIQUE KEY uk_zones_airport_code (airport_id, zone_code),
    UNIQUE KEY uk_zones_airport_order (airport_id, display_order),
    CONSTRAINT fk_zones_airport FOREIGN KEY (airport_id) REFERENCES airports (airport_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Parking zones and their physical capacities / 停车区域及其物理容量';

CREATE TABLE IF NOT EXISTS zone_halls (
    zone_id BIGINT UNSIGNED NOT NULL COMMENT 'Parking zone serving the hall / 服务该航站楼的停车区域',
    hall_id BIGINT UNSIGNED NOT NULL COMMENT 'Hall served by the zone / 停车区域服务的航站楼',
    PRIMARY KEY (zone_id, hall_id),
    KEY ix_zone_halls_hall (hall_id),
    CONSTRAINT fk_zone_halls_zone FOREIGN KEY (zone_id) REFERENCES parking_zones (zone_id),
    CONSTRAINT fk_zone_halls_hall FOREIGN KEY (hall_id) REFERENCES halls (hall_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Many-to-many zone and hall access / 停车区域与航站楼可达关系';

CREATE TABLE IF NOT EXISTS parking_blocks (
    block_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Parking block primary key / 停车区块主键',
    zone_id BIGINT UNSIGNED NOT NULL COMMENT 'Zone containing the block / 所属停车区域',
    block_code VARCHAR(32) NOT NULL COMMENT 'Zone-local parking block code / 区域内区块代码',
    block_row INT UNSIGNED NOT NULL COMMENT 'Block row in the configured zone grid / 区块所在行',
    block_column INT UNSIGNED NOT NULL COMMENT 'Block column in the configured zone grid / 区块所在列',
    PRIMARY KEY (block_id),
    UNIQUE KEY uk_blocks_zone_code (zone_id, block_code),
    UNIQUE KEY uk_blocks_zone_position (zone_id, block_row, block_column),
    CONSTRAINT fk_blocks_zone FOREIGN KEY (zone_id) REFERENCES parking_zones (zone_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Physical parking blocks / 停车场物理区块';

CREATE TABLE IF NOT EXISTS parking_aisles (
    aisle_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Parking aisle primary key / 停车通道主键',
    zone_id BIGINT UNSIGNED NOT NULL COMMENT 'Zone containing the aisle / 所属停车区域',
    aisle_code VARCHAR(32) NOT NULL COMMENT 'Zone-local aisle code / 区域内通道代码',
    aisle_order INT UNSIGNED NOT NULL COMMENT 'Aisle order within its zone / 通道在区域内的顺序',
    orientation ENUM('NORTH_SOUTH', 'EAST_WEST') NOT NULL COMMENT 'Physical aisle orientation / 通道方向',
    PRIMARY KEY (aisle_id),
    UNIQUE KEY uk_aisles_zone_code (zone_id, aisle_code),
    CONSTRAINT fk_aisles_zone FOREIGN KEY (zone_id) REFERENCES parking_zones (zone_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Parking aisles / 停车通道';

CREATE TABLE IF NOT EXISTS parking_spaces (
    space_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Parking space primary key / 车位主键',
    block_id BIGINT UNSIGNED NOT NULL COMMENT 'Block containing the space / 所属区块',
    aisle_id BIGINT UNSIGNED NULL COMMENT 'Access aisle, null for a standalone space / 所属通道，独立车位可为空',
    space_code VARCHAR(48) NOT NULL COMMENT 'Stable airport-wide space code / 机场内唯一车位代码',
    space_row_number INT UNSIGNED NOT NULL COMMENT 'Space row within its block / 车位在区块内的行号',
    column_number INT UNSIGNED NOT NULL COMMENT 'Space column within its block / 车位在区块内的列号',
    space_category ENUM('GENERAL_USE', 'AIRPORT_EMPLOYEE', 'AIRLINE_STAFF', 'COMMERCIAL', 'LONG_TERM') NOT NULL COMMENT 'Allocation category / 车位分配类别',
    vehicle_type ENUM('MOTORCYCLE', 'CAR', 'LARGE_VEHICLE') NOT NULL COMMENT 'Vehicle type accepted by this space / 车位适用车型',
    has_charger BOOLEAN NOT NULL DEFAULT FALSE COMMENT 'Whether an electric vehicle charger is installed / 是否配备充电桩',
    is_accessible BOOLEAN NOT NULL DEFAULT FALSE COMMENT 'Whether the space is designated accessible parking / 是否为无障碍车位',
    is_operational BOOLEAN NOT NULL DEFAULT TRUE COMMENT 'Whether the configured space belongs to the active inventory / 车位是否属于有效停车场库存',
    PRIMARY KEY (space_id),
    UNIQUE KEY uk_spaces_code (space_code),
    UNIQUE KEY uk_spaces_block_position (block_id, space_row_number, column_number),
    KEY ix_spaces_aisle (aisle_id),
    CONSTRAINT fk_spaces_block FOREIGN KEY (block_id) REFERENCES parking_blocks (block_id),
    CONSTRAINT fk_spaces_aisle FOREIGN KEY (aisle_id) REFERENCES parking_aisles (aisle_id),
    CONSTRAINT ck_spaces_commercial_vehicle CHECK (space_category <> 'COMMERCIAL' OR vehicle_type = 'LARGE_VEHICLE'),
    CONSTRAINT ck_spaces_general_vehicle CHECK (space_category <> 'GENERAL_USE' OR vehicle_type <> 'LARGE_VEHICLE'),
    CONSTRAINT ck_spaces_accessible_category CHECK (is_accessible = FALSE OR space_category IN ('GENERAL_USE', 'AIRPORT_EMPLOYEE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Parking space inventory and allocation features / 车位库存与分配属性';

CREATE TABLE IF NOT EXISTS parking_gates (
    gate_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Gate primary key / 闸口主键',
    airport_id BIGINT UNSIGNED NOT NULL COMMENT 'Airport containing the gate / 所属机场',
    gate_code VARCHAR(32) NOT NULL COMMENT 'Airport-local gate code / 机场内闸口代码',
    gate_side VARCHAR(32) NOT NULL COMMENT 'Map side or relative gate position / 地图方位或相对位置',
    near_zone_id BIGINT UNSIGNED NOT NULL COMMENT 'Nearest parking zone / 邻近停车区域',
    junction_distance_m DECIMAL(10,2) NOT NULL COMMENT 'Driving distance to the main-road junction in metres / 到主路路口的行车距离（米）',
    supports_entry BOOLEAN NOT NULL DEFAULT TRUE COMMENT 'Whether the gate accepts vehicle entry / 是否支持车辆入场',
    supports_exit BOOLEAN NOT NULL DEFAULT TRUE COMMENT 'Whether the gate accepts vehicle exit / 是否支持车辆出场',
    PRIMARY KEY (gate_id),
    UNIQUE KEY uk_gates_airport_code (airport_id, gate_code),
    CONSTRAINT fk_gates_airport FOREIGN KEY (airport_id) REFERENCES airports (airport_id),
    CONSTRAINT fk_gates_zone FOREIGN KEY (near_zone_id) REFERENCES parking_zones (zone_id),
    CONSTRAINT ck_gates_direction CHECK (supports_entry = TRUE OR supports_exit = TRUE),
    CONSTRAINT ck_gates_distance CHECK (junction_distance_m >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Entry and exit gates / 车辆入口与出口闸口';

CREATE TABLE IF NOT EXISTS space_hall_distances (
    space_id BIGINT UNSIGNED NOT NULL COMMENT 'Parking space at the start of the walking route / 步行路线起点车位',
    hall_id BIGINT UNSIGNED NOT NULL COMMENT 'Destination hall / 目的航站楼',
    walking_distance_m DECIMAL(10,2) NOT NULL COMMENT 'Walking route distance to the hall in metres / 到航站楼的步行距离（米）',
    PRIMARY KEY (space_id, hall_id),
    KEY ix_space_hall_distances_hall (hall_id),
    CONSTRAINT fk_space_hall_distances_space FOREIGN KEY (space_id) REFERENCES parking_spaces (space_id),
    CONSTRAINT fk_space_hall_distances_hall FOREIGN KEY (hall_id) REFERENCES halls (hall_id),
    CONSTRAINT ck_space_hall_distances_nonnegative CHECK (walking_distance_m >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Walking distance from each space to each hall / 各车位至各航站楼步行距离';

CREATE TABLE IF NOT EXISTS airlines (
    airline_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Airline primary key / 航空公司主键',
    airport_id BIGINT UNSIGNED NOT NULL COMMENT 'Airport served by the airline record / 关联机场',
    airline_code VARCHAR(16) NOT NULL COMMENT 'Airline code / 航空公司代码',
    airline_name VARCHAR(120) NOT NULL COMMENT 'Airline display name / 航空公司名称',
    PRIMARY KEY (airline_id),
    UNIQUE KEY uk_airlines_airport_code (airport_id, airline_code),
    CONSTRAINT fk_airlines_airport FOREIGN KEY (airport_id) REFERENCES airports (airport_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Airlines / 航空公司';

CREATE TABLE IF NOT EXISTS parking_users (
    user_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Parking user primary key / 停车用户主键',
    airport_id BIGINT UNSIGNED NOT NULL COMMENT 'Airport where the account is valid / 账户所属机场',
    user_code VARCHAR(64) NOT NULL COMMENT 'Airport-local account or badge code / 机场内账户或工牌编号',
    display_name VARCHAR(160) NOT NULL COMMENT 'Name displayed to authorized staff / 授权人员可见的用户名称',
    user_type ENUM('OCCASIONAL', 'SUBSCRIBER', 'AIRPORT_EMPLOYEE', 'AIRLINE_STAFF', 'TRANSPORT_OPERATOR') NOT NULL COMMENT 'Account category used for eligibility and pricing / 用于准入和计费的用户类别',
    airline_id BIGINT UNSIGNED NULL COMMENT 'Airline employer for airline staff / 航司员工所属航空公司',
    credential_code VARCHAR(96) NULL COMMENT 'Scannable badge or subscription credential / 可扫描的工牌或订阅凭证',
    credential_type ENUM('BADGE', 'SUBSCRIPTION_CARD', 'TRANSPORT_PASS') NULL COMMENT 'Credential type / 凭证类型',
    credential_valid_from DATETIME(6) NULL COMMENT 'Credential validity start in UTC / 凭证生效时间（UTC）',
    credential_valid_until DATETIME(6) NULL COMMENT 'Credential validity end in UTC / 凭证失效时间（UTC）',
    payment_token_reference VARCHAR(160) NULL COMMENT 'Non-sensitive payment token reference / 非敏感支付令牌引用',
    account_status ENUM('ACTIVE', 'SUSPENDED', 'EXPIRED') NOT NULL DEFAULT 'ACTIVE' COMMENT 'Account eligibility status / 账户资格状态',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT 'Record creation time in UTC / 记录创建时间（UTC）',
    PRIMARY KEY (user_id),
    UNIQUE KEY uk_users_airport_code (airport_id, user_code),
    UNIQUE KEY uk_users_credential (credential_code),
    KEY ix_users_airline (airline_id),
    CONSTRAINT fk_users_airport FOREIGN KEY (airport_id) REFERENCES airports (airport_id),
    CONSTRAINT fk_users_airline FOREIGN KEY (airline_id) REFERENCES airlines (airline_id),
    CONSTRAINT ck_users_credential_dates CHECK (credential_valid_until IS NULL OR credential_valid_from IS NULL OR credential_valid_until >= credential_valid_from)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Subscribers, employees and transport operators / 订阅用户、员工与运输运营商';

CREATE TABLE IF NOT EXISTS registered_vehicles (
    vehicle_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Registered vehicle primary key / 登记车辆主键',
    user_id BIGINT UNSIGNED NOT NULL COMMENT 'Registered owner or transport operator / 登记车主或运输运营商',
    license_plate VARCHAR(24) NOT NULL COMMENT 'Normalized vehicle registration plate / 标准化车辆牌照',
    vehicle_type ENUM('MOTORCYCLE', 'CAR', 'LARGE_VEHICLE') NOT NULL COMMENT 'Registered vehicle type / 登记车型',
    length_m DECIMAL(7,3) NOT NULL COMMENT 'Vehicle length in metres / 车辆长度（米）',
    width_m DECIMAL(7,3) NOT NULL COMMENT 'Vehicle width in metres / 车辆宽度（米）',
    height_m DECIMAL(7,3) NOT NULL COMMENT 'Vehicle height in metres / 车辆高度（米）',
    accessible_permit_verified BOOLEAN NOT NULL DEFAULT FALSE COMMENT 'Whether an accessible parking permit was verified / 是否已核验无障碍停车许可',
    is_active BOOLEAN NOT NULL DEFAULT TRUE COMMENT 'Whether the vehicle registration is active / 车辆登记是否有效',
    PRIMARY KEY (vehicle_id),
    UNIQUE KEY uk_registered_vehicles_plate (license_plate),
    KEY ix_registered_vehicles_user (user_id),
    CONSTRAINT fk_registered_vehicles_user FOREIGN KEY (user_id) REFERENCES parking_users (user_id),
    CONSTRAINT ck_registered_vehicles_dimensions CHECK (length_m > 0 AND width_m > 0 AND height_m > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Vehicles registered to subscribed users and operators / 订阅用户与运营商登记车辆';

CREATE TABLE IF NOT EXISTS flights (
    flight_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Scheduled flight primary key / 航班主键',
    airport_id BIGINT UNSIGNED NOT NULL COMMENT 'Airport served by this flight / 航班所属机场',
    airline_id BIGINT UNSIGNED NOT NULL COMMENT 'Operating airline / 执飞航空公司',
    hall_id BIGINT UNSIGNED NOT NULL COMMENT 'Hall assigned to this flight at the recorded schedule revision / 当前记录的航班航站楼',
    flight_number VARCHAR(24) NOT NULL COMMENT 'Airline flight number / 航班号',
    flight_direction ENUM('ARRIVAL', 'DEPARTURE') NOT NULL COMMENT 'Whether the flight arrives at or departs from the airport / 到达或出发方向',
    service_date DATE NOT NULL COMMENT 'Flight service date in the airport local time zone / 机场当地航班服务日期',
    scheduled_at DATETIME(6) NOT NULL COMMENT 'Scheduled arrival or departure time stored in UTC / 计划到达或出发时间（UTC）',
    flight_status ENUM('SCHEDULED', 'BOARDING', 'DEPARTED', 'ARRIVED', 'CANCELLED', 'DIVERTED') NOT NULL DEFAULT 'SCHEDULED' COMMENT 'Operational flight status / 航班运行状态',
    last_updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT 'Last schedule update time in UTC / 航班记录更新时间（UTC）',
    PRIMARY KEY (flight_id),
    UNIQUE KEY uk_flights_schedule (airport_id, airline_id, flight_number, flight_direction, service_date),
    KEY ix_flights_hall_time (hall_id, scheduled_at),
    KEY ix_flights_lookup (airport_id, flight_direction, service_date, flight_number),
    CONSTRAINT fk_flights_airport FOREIGN KEY (airport_id) REFERENCES airports (airport_id),
    CONSTRAINT fk_flights_airline FOREIGN KEY (airline_id) REFERENCES airlines (airline_id),
    CONSTRAINT fk_flights_hall FOREIGN KEY (hall_id) REFERENCES halls (hall_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Dated arrivals and departures used for destination allocation / 用于目的地分配的日期航班';

CREATE TABLE IF NOT EXISTS simulation_runs (
    run_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Simulation run primary key / 仿真轮次主键',
    airport_id BIGINT UNSIGNED NOT NULL COMMENT 'Airport layout used by this run / 本轮仿真使用的机场',
    run_name VARCHAR(120) NOT NULL COMMENT 'Operator-facing run name / 操作人员可见的仿真名称',
    run_status ENUM('CREATED', 'RUNNING', 'PAUSED', 'RECOVERING', 'COMPLETED', 'FAILED', 'CANCELLED') NOT NULL DEFAULT 'CREATED' COMMENT 'Lifecycle status of the run / 仿真轮次生命周期状态',
    scenario_name VARCHAR(160) NOT NULL COMMENT 'Selected traffic scenario / 选用的车流场景',
    scenario_config JSON NOT NULL COMMENT 'Immutable traffic profile and run settings snapshot / 不可变车流配置与运行参数快照',
    pricing_config JSON NOT NULL COMMENT 'Immutable pricing policy snapshot for this run / 本轮不可变收费策略快照',
    random_seed BIGINT NOT NULL COMMENT 'Seed used to reproduce generated traffic / 用于重现生成车流的随机种子',
    random_state_json JSON NULL COMMENT 'Persisted random generator state or next deterministic generator state / 已保存的随机数生成器状态',
    generator_version VARCHAR(48) NOT NULL COMMENT 'Traffic generator algorithm version / 车流生成算法版本',
    time_scale INT UNSIGNED NOT NULL COMMENT 'Simulated seconds per real second / 每现实秒对应的仿真秒数',
    started_at DATETIME(6) NULL COMMENT 'Real UTC time when the run started / 仿真开始的现实 UTC 时间',
    finished_at DATETIME(6) NULL COMMENT 'Real UTC time when the run finished / 仿真完成的现实 UTC 时间',
    simulation_time DATETIME(6) NOT NULL COMMENT 'Current simulated UTC time / 当前仿真 UTC 时间',
    next_event_sequence BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT 'Sequence number to assign to the next scheduled event / 下一个待调度事件的序号',
    next_vehicle_number BIGINT UNSIGNED NOT NULL DEFAULT 1 COMMENT 'Next generated vehicle number / 下一个生成车辆的编号',
    generated_vehicle_count INT UNSIGNED NOT NULL DEFAULT 0 COMMENT 'Number of vehicles generated so far / 已生成车辆数量',
    expected_vehicle_count INT UNSIGNED NOT NULL COMMENT 'Total number of vehicles planned for the run / 本轮计划生成车辆总数',
    layout_fingerprint CHAR(64) NOT NULL COMMENT 'SHA-256 fingerprint of the imported layout / 已导入停车布局的 SHA-256 指纹',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT 'Run creation time in UTC / 仿真轮次创建时间（UTC）',
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT 'Last run state update time in UTC / 仿真轮次状态更新时间（UTC）',
    PRIMARY KEY (run_id),
    KEY ix_simulation_runs_airport_status (airport_id, run_status, created_at),
    CONSTRAINT fk_simulation_runs_airport FOREIGN KEY (airport_id) REFERENCES airports (airport_id),
    CONSTRAINT ck_simulation_runs_scale CHECK (time_scale > 0),
    CONSTRAINT ck_simulation_runs_counts CHECK (generated_vehicle_count <= expected_vehicle_count)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Independent simulation runs and their immutable configuration / 独立仿真轮次及其配置快照';

CREATE TABLE IF NOT EXISTS simulation_checkpoints (
    checkpoint_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Checkpoint primary key / 检查点主键',
    run_id BIGINT UNSIGNED NOT NULL COMMENT 'Simulation run being checkpointed / 所属仿真轮次',
    checkpoint_sequence BIGINT UNSIGNED NOT NULL COMMENT 'Monotonically increasing checkpoint sequence / 单调递增的检查点序号',
    last_completed_event_sequence BIGINT UNSIGNED NOT NULL COMMENT 'Highest fully committed event sequence in the checkpoint / 检查点覆盖的最高已提交事件序号',
    simulation_time DATETIME(6) NOT NULL COMMENT 'Simulated UTC time represented by the checkpoint / 检查点记录的仿真 UTC 时间',
    state_schema_version INT UNSIGNED NOT NULL COMMENT 'Version of the checkpoint payload format / 检查点数据格式版本',
    state_payload JSON NOT NULL COMMENT 'Restorable counters, queue state and device state snapshot / 可恢复的计数器、排队状态与设备状态快照',
    payload_sha256 CHAR(64) NOT NULL COMMENT 'SHA-256 digest of the canonical checkpoint payload / 检查点规范化载荷的 SHA-256 摘要',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT 'Checkpoint creation time in UTC / 检查点创建时间（UTC）',
    PRIMARY KEY (checkpoint_id),
    UNIQUE KEY uk_checkpoints_run_sequence (run_id, checkpoint_sequence),
    KEY ix_checkpoints_latest (run_id, last_completed_event_sequence),
    CONSTRAINT fk_checkpoints_run FOREIGN KEY (run_id) REFERENCES simulation_runs (run_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Periodic recovery snapshots for simulation runs / 仿真轮次的周期性恢复快照';

CREATE TABLE IF NOT EXISTS entry_requests (
    entry_request_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Entrance request primary key and queue order / 入场请求主键及排队顺序',
    run_id BIGINT UNSIGNED NOT NULL COMMENT 'Simulation run receiving the request / 接收请求的仿真轮次',
    gate_id BIGINT UNSIGNED NOT NULL COMMENT 'Entry gate that scanned the vehicle / 扫描车辆的入口闸口',
    request_status ENUM('WAITING', 'ASSIGNED', 'ENTERED', 'REJECTED', 'CANCELLED') NOT NULL DEFAULT 'WAITING' COMMENT 'Request queue and admission status / 请求排队与准入状态',
    license_plate VARCHAR(24) NOT NULL COMMENT 'Normalized vehicle registration plate / 标准化车辆牌照',
    user_id BIGINT UNSIGNED NULL COMMENT 'Identified account, null for an occasional user / 已识别账户，临时用户为空',
    user_type_snapshot ENUM('OCCASIONAL', 'SUBSCRIBER', 'AIRPORT_EMPLOYEE', 'AIRLINE_STAFF', 'TRANSPORT_OPERATOR') NOT NULL COMMENT 'User category verified at entry / 入场时核验的用户类别',
    vehicle_id BIGINT UNSIGNED NULL COMMENT 'Registered vehicle when the plate is recognized / 识别到登记车辆时的车辆编号',
    vehicle_type ENUM('MOTORCYCLE', 'CAR', 'LARGE_VEHICLE') NOT NULL COMMENT 'Vehicle type measured at the gate / 闸口测得的车型',
    vehicle_length_m DECIMAL(7,3) NOT NULL COMMENT 'Measured vehicle length in metres / 测得的车辆长度（米）',
    vehicle_width_m DECIMAL(7,3) NOT NULL COMMENT 'Measured vehicle width in metres / 测得的车辆宽度（米）',
    vehicle_height_m DECIMAL(7,3) NOT NULL COMMENT 'Measured vehicle height in metres / 测得的车辆高度（米）',
    credential_code_snapshot VARCHAR(96) NULL COMMENT 'Credential scanned at the entrance / 入场扫描的凭证编号',
    departing_flight_number_input VARCHAR(24) NULL COMMENT 'Departure flight number supplied by the driver / 驾驶人提供的出发航班号',
    arriving_flight_number_input VARCHAR(24) NULL COMMENT 'Arrival flight number supplied by the driver / 驾驶人提供的到达航班号',
    airline_code_input VARCHAR(16) NULL COMMENT 'Airline code supplied by the driver / 驾驶人提供的航空公司代码',
    destination_hall_code_input VARCHAR(32) NULL COMMENT 'Hall code supplied directly by the driver / 驾驶人直接提供的航站楼代码',
    departing_flight_id BIGINT UNSIGNED NULL COMMENT 'Resolved departure flight when supplied / 已匹配的出发航班',
    arriving_flight_id BIGINT UNSIGNED NULL COMMENT 'Resolved arrival flight when supplied / 已匹配的到达航班',
    airline_id BIGINT UNSIGNED NULL COMMENT 'Resolved airline when supplied / 已匹配的航空公司',
    requested_hall_id BIGINT UNSIGNED NULL COMMENT 'Hall resolved from the supplied destination / 从用户目的地解析出的航站楼',
    intended_stay_seconds BIGINT UNSIGNED NOT NULL COMMENT 'Expected parking stay in seconds / 预计停车时长（秒）',
    needs_charging BOOLEAN NOT NULL DEFAULT FALSE COMMENT 'Whether a charger was requested / 是否需要充电车位',
    needs_accessible_space BOOLEAN NOT NULL DEFAULT FALSE COMMENT 'Whether accessible parking was requested / 是否需要无障碍车位',
    accessible_permit_verified BOOLEAN NOT NULL DEFAULT FALSE COMMENT 'Whether the accessible permit was verified / 是否已核验无障碍许可',
    departing_flight_at DATETIME(6) NULL COMMENT 'Resolved scheduled departure time used for allocation / 分配车位时采用的出发时间',
    is_arrival_flight_trip BOOLEAN NOT NULL DEFAULT FALSE COMMENT 'Whether the destination came from an arriving flight / 目的地是否来自到达航班',
    scan_data JSON NULL COMMENT 'Additional device and terminal input captured at entry / 入场时采集的其他设备与终端数据',
    requested_at DATETIME(6) NOT NULL COMMENT 'Gate scan time in simulated UTC / 闸口扫描仿真时间（UTC）',
    assigned_at DATETIME(6) NULL COMMENT 'Time a compatible space was assigned / 分配到合适车位的时间',
    entered_at DATETIME(6) NULL COMMENT 'Time the vehicle crossed the entrance barrier / 车辆通过入口闸机的时间',
    rejection_reason VARCHAR(500) NULL COMMENT 'Reason the request could not be admitted / 请求未能准入的原因',
    active_queue_plate VARCHAR(24) GENERATED ALWAYS AS (CASE WHEN request_status IN ('WAITING', 'ASSIGNED') THEN license_plate ELSE NULL END) STORED COMMENT 'Generated plate key for an active entrance queue request / 活动入场排队请求的生成牌照字段',
    PRIMARY KEY (entry_request_id),
    UNIQUE KEY uk_entry_requests_active_plate (run_id, active_queue_plate),
    KEY ix_entry_queue_order (run_id, request_status, requested_at, entry_request_id),
    KEY ix_entry_requests_plate (run_id, license_plate, requested_at),
    KEY ix_entry_requests_flight_departure (departing_flight_id),
    KEY ix_entry_requests_flight_arrival (arriving_flight_id),
    CONSTRAINT fk_entry_requests_run FOREIGN KEY (run_id) REFERENCES simulation_runs (run_id),
    CONSTRAINT fk_entry_requests_gate FOREIGN KEY (gate_id) REFERENCES parking_gates (gate_id),
    CONSTRAINT fk_entry_requests_user FOREIGN KEY (user_id) REFERENCES parking_users (user_id),
    CONSTRAINT fk_entry_requests_vehicle FOREIGN KEY (vehicle_id) REFERENCES registered_vehicles (vehicle_id),
    CONSTRAINT fk_entry_requests_departure FOREIGN KEY (departing_flight_id) REFERENCES flights (flight_id),
    CONSTRAINT fk_entry_requests_arrival FOREIGN KEY (arriving_flight_id) REFERENCES flights (flight_id),
    CONSTRAINT fk_entry_requests_airline FOREIGN KEY (airline_id) REFERENCES airlines (airline_id),
    CONSTRAINT fk_entry_requests_hall FOREIGN KEY (requested_hall_id) REFERENCES halls (hall_id),
    CONSTRAINT ck_entry_requests_dimensions CHECK (vehicle_length_m > 0 AND vehicle_width_m > 0 AND vehicle_height_m > 0),
    CONSTRAINT ck_entry_requests_stay CHECK (intended_stay_seconds > 0),
    CONSTRAINT ck_entry_requests_assignment_time CHECK (assigned_at IS NULL OR assigned_at >= requested_at),
    CONSTRAINT ck_entry_requests_entry_time CHECK (entered_at IS NULL OR (assigned_at IS NOT NULL AND entered_at >= assigned_at))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Scanned entry requests and their first-in first-out queue history / 闸口扫描请求及先进先出排队记录';

CREATE TABLE IF NOT EXISTS parking_sessions (
    session_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Parking session primary key / 停车会话主键',
    run_id BIGINT UNSIGNED NOT NULL COMMENT 'Simulation run owning this visit / 所属仿真轮次',
    entry_request_id BIGINT UNSIGNED NOT NULL COMMENT 'Entrance request that created this session / 创建会话的入场请求',
    vehicle_id BIGINT UNSIGNED NULL COMMENT 'Registered vehicle, null for an unregistered occasional vehicle / 登记车辆，临时车辆为空',
    user_id BIGINT UNSIGNED NULL COMMENT 'Account charged for the visit when identified / 已识别的计费账户',
    license_plate VARCHAR(24) NOT NULL COMMENT 'Vehicle plate snapshot for this visit / 本次停车的车辆牌照快照',
    user_type_snapshot ENUM('OCCASIONAL', 'SUBSCRIBER', 'AIRPORT_EMPLOYEE', 'AIRLINE_STAFF', 'TRANSPORT_OPERATOR') NOT NULL COMMENT 'User category fixed for this visit / 本次停车固定的用户类别',
    vehicle_type_snapshot ENUM('MOTORCYCLE', 'CAR', 'LARGE_VEHICLE') NOT NULL COMMENT 'Measured vehicle type fixed for this visit / 本次停车固定的实测车型',
    assigned_space_id BIGINT UNSIGNED NOT NULL COMMENT 'Space allocated to the vehicle at entry / 入场时分配的车位',
    resolved_hall_id BIGINT UNSIGNED NULL COMMENT 'Resolved destination hall snapshotted for historical reporting / 用于历史统计的目的航站楼快照',
    departing_flight_id BIGINT UNSIGNED NULL COMMENT 'Resolved departure flight / 已匹配的出发航班',
    arriving_flight_id BIGINT UNSIGNED NULL COMMENT 'Resolved arrival flight / 已匹配的到达航班',
    airline_id BIGINT UNSIGNED NULL COMMENT 'Resolved airline / 已匹配的航空公司',
    intended_stay_seconds BIGINT UNSIGNED NOT NULL COMMENT 'Declared parking limit in seconds / 申报停车时长上限（秒）',
    needs_charging BOOLEAN NOT NULL DEFAULT FALSE COMMENT 'Whether the session requires a charging space / 本次是否需要充电车位',
    needs_accessible_space BOOLEAN NOT NULL DEFAULT FALSE COMMENT 'Whether accessible parking was requested / 本次是否申请无障碍车位',
    accessible_permit_verified BOOLEAN NOT NULL DEFAULT FALSE COMMENT 'Whether the accessible parking permit was verified / 本次是否核验无障碍停车许可',
    session_status ENUM('RESERVED', 'ENTERED', 'PARKED', 'LEFT_SPACE', 'AT_EXIT', 'PAID', 'EXITED') NOT NULL DEFAULT 'RESERVED' COMMENT 'Vehicle visit lifecycle state / 车辆停车流程状态',
    assigned_space_released BOOLEAN NOT NULL DEFAULT FALSE COMMENT 'Whether the original assignment has been released after parking departure / 离开车位后是否已释放原分配位',
    reserved_at DATETIME(6) NOT NULL COMMENT 'Space reservation time / 车位预留时间',
    assigned_at DATETIME(6) NOT NULL COMMENT 'Space allocation time / 车位分配时间',
    entry_gate_id BIGINT UNSIGNED NOT NULL COMMENT 'Entry gate crossed by the vehicle / 车辆通过的入口闸口',
    entered_at DATETIME(6) NULL COMMENT 'Confirmed entrance-barrier crossing time / 确认通过入口闸机的时间',
    arrived_at_exit DATETIME(6) NULL COMMENT 'Time the vehicle reached the exit terminal / 车辆到达出口终端的时间',
    exit_gate_id BIGINT UNSIGNED NULL COMMENT 'Exit gate selected by the vehicle / 车辆选择的出口闸口',
    paid_at DATETIME(6) NULL COMMENT 'Payment or automatic settlement confirmation time / 支付或自动结算确认时间',
    payment_method VARCHAR(48) NULL COMMENT 'Recorded payment or automatic debit method / 记录的支付或自动扣款方式',
    exited_at DATETIME(6) NULL COMMENT 'Confirmed exit-barrier crossing time / 确认通过出口闸机的时间',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT 'Session creation time in real UTC / 会话创建的现实 UTC 时间',
    updated_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6) COMMENT 'Last session update time in real UTC / 会话最后更新的现实 UTC 时间',
    active_plate VARCHAR(24) GENERATED ALWAYS AS (CASE WHEN session_status <> 'EXITED' THEN license_plate ELSE NULL END) STORED COMMENT 'Generated active plate key for duplicate-visit protection / 用于防止车辆重复建立活动会话的生成字段',
    active_assigned_space_id BIGINT UNSIGNED GENERATED ALWAYS AS (CASE WHEN session_status <> 'EXITED' AND assigned_space_released = FALSE THEN assigned_space_id ELSE NULL END) STORED COMMENT 'Generated assigned-space hold while a session retains its reservation / 会话保留车位预留时的生成占位字段',
    PRIMARY KEY (session_id),
    UNIQUE KEY uk_sessions_entry_request (entry_request_id),
    UNIQUE KEY uk_sessions_active_plate (run_id, active_plate),
    UNIQUE KEY uk_sessions_active_assignment (run_id, active_assigned_space_id),
    KEY ix_sessions_run_status (run_id, session_status, assigned_at),
    KEY ix_sessions_plate_history (license_plate, created_at),
    KEY ix_sessions_hall_entry (resolved_hall_id, entered_at),
    KEY ix_sessions_account_exit (user_id, exited_at),
    CONSTRAINT fk_sessions_run FOREIGN KEY (run_id) REFERENCES simulation_runs (run_id),
    CONSTRAINT fk_sessions_entry_request FOREIGN KEY (entry_request_id) REFERENCES entry_requests (entry_request_id),
    CONSTRAINT fk_sessions_vehicle FOREIGN KEY (vehicle_id) REFERENCES registered_vehicles (vehicle_id),
    CONSTRAINT fk_sessions_user FOREIGN KEY (user_id) REFERENCES parking_users (user_id),
    CONSTRAINT fk_sessions_assigned_space FOREIGN KEY (assigned_space_id) REFERENCES parking_spaces (space_id),
    CONSTRAINT fk_sessions_hall FOREIGN KEY (resolved_hall_id) REFERENCES halls (hall_id),
    CONSTRAINT fk_sessions_departing_flight FOREIGN KEY (departing_flight_id) REFERENCES flights (flight_id),
    CONSTRAINT fk_sessions_arriving_flight FOREIGN KEY (arriving_flight_id) REFERENCES flights (flight_id),
    CONSTRAINT fk_sessions_airline FOREIGN KEY (airline_id) REFERENCES airlines (airline_id),
    CONSTRAINT fk_sessions_entry_gate FOREIGN KEY (entry_gate_id) REFERENCES parking_gates (gate_id),
    CONSTRAINT fk_sessions_exit_gate FOREIGN KEY (exit_gate_id) REFERENCES parking_gates (gate_id),
    CONSTRAINT ck_sessions_stay CHECK (intended_stay_seconds > 0),
    CONSTRAINT ck_sessions_entry_order CHECK (entered_at IS NULL OR entered_at >= reserved_at),
    CONSTRAINT ck_sessions_exit_order CHECK (exited_at IS NULL OR (paid_at IS NOT NULL AND exited_at >= paid_at))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Vehicle parking lifecycle, assigned space and historical request snapshots / 车辆停车生命周期、分配车位与历史请求快照';

CREATE TABLE IF NOT EXISTS space_occupancies (
    occupancy_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Actual occupancy period primary key / 实际占用时段主键',
    run_id BIGINT UNSIGNED NOT NULL COMMENT 'Simulation run owning the occupancy / 所属仿真轮次',
    session_id BIGINT UNSIGNED NOT NULL COMMENT 'Vehicle session occupying the space / 占用车位的车辆会话',
    space_id BIGINT UNSIGNED NOT NULL COMMENT 'Space confirmed by its sensor and camera / 由传感器和摄像头确认的实际车位',
    occupancy_sequence INT UNSIGNED NOT NULL COMMENT 'Occupancy sequence within the parking session / 本次会话内的占用顺序',
    correctly_parked BOOLEAN NOT NULL COMMENT 'Whether the observed space was the assigned space / 实际车位是否为分配车位',
    parked_at DATETIME(6) NOT NULL COMMENT 'Sensor-confirmed start of billable parking / 传感器确认并开始计费的停入时间',
    left_at DATETIME(6) NULL COMMENT 'Sensor-confirmed end of billable parking / 传感器确认并结束计费的离位时间',
    active_space_id BIGINT UNSIGNED GENERATED ALWAYS AS (CASE WHEN left_at IS NULL THEN space_id ELSE NULL END) STORED COMMENT 'Generated key for a currently occupied space / 当前实际占用车位的生成字段',
    PRIMARY KEY (occupancy_id),
    UNIQUE KEY uk_occupancies_session_sequence (session_id, occupancy_sequence),
    UNIQUE KEY uk_occupancies_active_space (run_id, active_space_id),
    KEY ix_occupancies_run_space_time (run_id, space_id, parked_at, left_at),
    KEY ix_occupancies_session_time (session_id, parked_at),
    CONSTRAINT fk_occupancies_run FOREIGN KEY (run_id) REFERENCES simulation_runs (run_id),
    CONSTRAINT fk_occupancies_session FOREIGN KEY (session_id) REFERENCES parking_sessions (session_id),
    CONSTRAINT fk_occupancies_space FOREIGN KEY (space_id) REFERENCES parking_spaces (space_id),
    CONSTRAINT ck_occupancies_time CHECK (left_at IS NULL OR left_at >= parked_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Sensor-confirmed occupancy periods used for fees and statistics / 用于计费与统计的传感器实际占用时段';

CREATE TABLE IF NOT EXISTS parking_space_state (
    run_id BIGINT UNSIGNED NOT NULL COMMENT 'Simulation run owning this operational state / 所属仿真轮次',
    space_id BIGINT UNSIGNED NOT NULL COMMENT 'Space whose operational state is recorded / 被记录状态的车位',
    manually_disabled BOOLEAN NOT NULL DEFAULT FALSE COMMENT 'Whether control-room staff disabled this space / 控制中心是否人工停用该车位',
    camera_failed BOOLEAN NOT NULL DEFAULT FALSE COMMENT 'Whether the space camera is currently faulty / 车位摄像头当前是否故障',
    sensor_failed BOOLEAN NOT NULL DEFAULT FALSE COMMENT 'Whether the space sensor is currently faulty / 车位传感器当前是否故障',
    enabled BOOLEAN NOT NULL DEFAULT TRUE COMMENT 'Whether the space devices can currently report arrivals and departures / 车位设备当前是否可检测进出',
    state_reason VARCHAR(500) NULL COMMENT 'Latest maintenance or device state explanation / 最近一次维护或设备状态说明',
    changed_at DATETIME(6) NOT NULL COMMENT 'Last state change in simulated UTC / 最近状态变化的仿真 UTC 时间',
    PRIMARY KEY (run_id, space_id),
    KEY ix_space_state_enabled (run_id, enabled),
    CONSTRAINT fk_space_state_run FOREIGN KEY (run_id) REFERENCES simulation_runs (run_id),
    CONSTRAINT fk_space_state_space FOREIGN KEY (space_id) REFERENCES parking_spaces (space_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Per-run manual maintenance and camera or sensor state / 每轮仿真的人工停用及摄像头传感器状态';

CREATE TABLE IF NOT EXISTS employee_monthly_bills (
    monthly_bill_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Employee monthly bill primary key / 员工月结账单主键',
    run_id BIGINT UNSIGNED NOT NULL COMMENT 'Simulation run that generated the bill / 生成账单的仿真轮次',
    user_id BIGINT UNSIGNED NOT NULL COMMENT 'Airport or airline employee being billed / 账单对应的机场或航司员工',
    billing_month DATE NOT NULL COMMENT 'First calendar date of the billed month in airport local time / 机场当地计费月份的首日',
    currency_code CHAR(3) NOT NULL COMMENT 'ISO 4217 currency code / ISO 4217 货币代码',
    total_amount DECIMAL(12,2) NOT NULL COMMENT 'Total monthly parking amount due / 应付月度停车总金额',
    bill_status ENUM('OPEN', 'READY', 'DEBITED', 'FAILED', 'REVERSED') NOT NULL DEFAULT 'OPEN' COMMENT 'Monthly billing and debit state / 月结与扣款状态',
    debit_due_at DATETIME(6) NULL COMMENT 'Scheduled automatic debit time in simulated UTC / 计划自动扣款的仿真 UTC 时间',
    debited_at DATETIME(6) NULL COMMENT 'Confirmed automatic debit time in simulated UTC / 确认自动扣款的仿真 UTC 时间',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT 'Bill creation time in real UTC / 账单创建的现实 UTC 时间',
    PRIMARY KEY (monthly_bill_id),
    UNIQUE KEY uk_monthly_bills_run_user_month (run_id, user_id, billing_month),
    KEY ix_monthly_bills_due (run_id, bill_status, debit_due_at),
    CONSTRAINT fk_monthly_bills_run FOREIGN KEY (run_id) REFERENCES simulation_runs (run_id),
    CONSTRAINT fk_monthly_bills_user FOREIGN KEY (user_id) REFERENCES parking_users (user_id),
    CONSTRAINT ck_monthly_bills_month_start CHECK (DAYOFMONTH(billing_month) = 1),
    CONSTRAINT ck_monthly_bills_amount CHECK (total_amount >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Monthly automatic debit bills for airport and airline employees / 机场员工与航司员工自动月结账单';

CREATE TABLE IF NOT EXISTS transport_pass_payments (
    transport_pass_payment_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Transport pass payment primary key / 运输商月卡支付主键',
    run_id BIGINT UNSIGNED NOT NULL COMMENT 'Simulation run that purchased the pass / 购买月卡的仿真轮次',
    user_id BIGINT UNSIGNED NOT NULL COMMENT 'Transport operator account / 运输运营商账户',
    vehicle_id BIGINT UNSIGNED NULL COMMENT 'Registered operator vehicle when available / 可识别时的运输商登记车辆',
    license_plate VARCHAR(24) NOT NULL COMMENT 'Vehicle plate covered by the pass / 月卡覆盖的车辆牌照',
    billing_month DATE NOT NULL COMMENT 'First calendar date of the pass month / 月卡生效月份首日',
    currency_code CHAR(3) NOT NULL COMMENT 'ISO 4217 currency code / ISO 4217 货币代码',
    amount DECIMAL(12,2) NOT NULL COMMENT 'Flat monthly pass price / 月度固定月卡价格',
    payment_status ENUM('PENDING', 'PAID', 'FAILED', 'REFUNDED') NOT NULL DEFAULT 'PENDING' COMMENT 'Pass purchase payment state / 月卡购买支付状态',
    paid_at DATETIME(6) NULL COMMENT 'Confirmed pass payment time in simulated UTC / 确认月卡支付的仿真 UTC 时间',
    PRIMARY KEY (transport_pass_payment_id),
    UNIQUE KEY uk_transport_pass_run_vehicle_month (run_id, license_plate, billing_month),
    KEY ix_transport_pass_user_month (user_id, billing_month),
    CONSTRAINT fk_transport_pass_run FOREIGN KEY (run_id) REFERENCES simulation_runs (run_id),
    CONSTRAINT fk_transport_pass_user FOREIGN KEY (user_id) REFERENCES parking_users (user_id),
    CONSTRAINT fk_transport_pass_vehicle FOREIGN KEY (vehicle_id) REFERENCES registered_vehicles (vehicle_id),
    CONSTRAINT ck_transport_pass_month_start CHECK (DAYOFMONTH(billing_month) = 1),
    CONSTRAINT ck_transport_pass_amount CHECK (amount >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Per-vehicle professional transport operator monthly passes / 专业运输运营商按车月卡';

CREATE TABLE IF NOT EXISTS parking_charges (
    parking_charge_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Final parking charge primary key / 最终停车费用主键',
    run_id BIGINT UNSIGNED NOT NULL COMMENT 'Simulation run that generated the charge / 生成费用的仿真轮次',
    session_id BIGINT UNSIGNED NOT NULL COMMENT 'Parking session being charged / 被计费的停车会话',
    monthly_bill_id BIGINT UNSIGNED NULL COMMENT 'Employee monthly bill receiving this charge / 接收该笔费用的员工月结账单',
    currency_code CHAR(3) NOT NULL COMMENT 'ISO 4217 currency code / ISO 4217 货币代码',
    billable_duration_seconds BIGINT UNSIGNED NOT NULL COMMENT 'Accumulated actual space occupancy excluding travel / 累计实际车位占用时长，不含行驶时间',
    base_parking_amount DECIMAL(12,2) NOT NULL COMMENT 'Full undiscounted base parking fee / 未折扣的基础停车费',
    discount_percent DECIMAL(5,2) NOT NULL COMMENT 'Discount percentage applied to the base fee / 基础停车费使用的折扣比例',
    parking_amount DECIMAL(12,2) NOT NULL COMMENT 'Parking amount after the applicable discount or pass / 应用折扣或月卡后的停车金额',
    penalty_amount DECIMAL(12,2) NOT NULL COMMENT 'Total penalties included in this settlement / 本次结算包含的罚款总额',
    electronic_due_amount DECIMAL(12,2) NOT NULL COMMENT 'Amount collected electronically at the exit / 出口电子支付应收金额',
    automatic_debit_amount DECIMAL(12,2) NOT NULL COMMENT 'Per-visit automatic debit amount / 单次自动扣款金额',
    monthly_bill_amount DECIMAL(12,2) NOT NULL COMMENT 'Amount assigned to employee monthly billing / 计入员工月结的金额',
    settlement_type ENUM('ELECTRONIC_PAYMENT_AT_EXIT', 'AUTOMATIC_DEBIT_PER_VISIT', 'MONTHLY_AUTOMATIC_DEBIT', 'MONTHLY_PASS') NOT NULL COMMENT 'Settlement policy applied to this visit / 本次停车采用的结算方式',
    tariff_snapshot JSON NOT NULL COMMENT 'Exact tariff and discount inputs used to calculate this charge / 本笔费用使用的费率与折扣输入快照',
    calculated_at DATETIME(6) NOT NULL COMMENT 'Charge calculation time in simulated UTC / 费用计算的仿真 UTC 时间',
    PRIMARY KEY (parking_charge_id),
    UNIQUE KEY uk_charges_session (session_id),
    KEY ix_charges_run_calculated (run_id, calculated_at),
    KEY ix_charges_monthly_bill (monthly_bill_id),
    CONSTRAINT fk_charges_run FOREIGN KEY (run_id) REFERENCES simulation_runs (run_id),
    CONSTRAINT fk_charges_session FOREIGN KEY (session_id) REFERENCES parking_sessions (session_id),
    CONSTRAINT fk_charges_monthly_bill FOREIGN KEY (monthly_bill_id) REFERENCES employee_monthly_bills (monthly_bill_id),
    CONSTRAINT ck_charges_discount CHECK (discount_percent >= 0 AND discount_percent <= 100),
    CONSTRAINT ck_charges_amounts CHECK (base_parking_amount >= 0 AND parking_amount >= 0 AND penalty_amount >= 0 AND electronic_due_amount >= 0 AND automatic_debit_amount >= 0 AND monthly_bill_amount >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Itemized final parking charge with historical tariff inputs / 含历史费率输入的停车结算明细';

CREATE TABLE IF NOT EXISTS patrol_officers (
    patrol_officer_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Patrol officer primary key / 巡逻员主键',
    airport_id BIGINT UNSIGNED NOT NULL COMMENT 'Airport employing the patrol officer / 巡逻员所属机场',
    officer_code VARCHAR(32) NOT NULL COMMENT 'Airport-local patrol officer code / 机场内巡逻员编号',
    display_name VARCHAR(120) NOT NULL COMMENT 'Patrol officer display name / 巡逻员显示姓名',
    is_active BOOLEAN NOT NULL DEFAULT TRUE COMMENT 'Whether the officer is available for dispatch / 巡逻员是否可派遣',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT 'Officer record creation time in UTC / 巡逻员记录创建时间（UTC）',
    PRIMARY KEY (patrol_officer_id),
    UNIQUE KEY uk_patrol_officers_airport_code (airport_id, officer_code),
    CONSTRAINT fk_patrol_officers_airport FOREIGN KEY (airport_id) REFERENCES airports (airport_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Airport mobile security patrol roster / 机场移动安保巡逻员名单';

CREATE TABLE IF NOT EXISTS security_incidents (
    incident_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Security incident primary key / 安保事件主键',
    run_id BIGINT UNSIGNED NOT NULL COMMENT 'Simulation run that detected the incident / 检测到事件的仿真轮次',
    session_id BIGINT UNSIGNED NOT NULL COMMENT 'Parking session involved in the incident / 涉及的停车会话',
    incident_type ENUM('WRONG_PARKING', 'ACCESSIBLE_SPACE_VIOLATION') NOT NULL COMMENT 'Type of vehicle parking violation / 车辆停车违规类型',
    assigned_space_id BIGINT UNSIGNED NOT NULL COMMENT 'Space originally assigned to the vehicle / 原分配车位',
    last_observed_space_id BIGINT UNSIGNED NOT NULL COMMENT 'Most recently observed unauthorized space / 最近一次检测到的未授权车位',
    occupancy_id BIGINT UNSIGNED NULL COMMENT 'Actual occupancy period that triggered the incident / 触发事件的实际占用时段',
    incident_status ENUM('QUEUED', 'ASSIGNED', 'NOTIFIED', 'REVIEW_REQUIRED', 'RESOLVED', 'CLOSED_UNCORRECTED') NOT NULL DEFAULT 'QUEUED' COMMENT 'Patrol and review workflow state / 巡逻与复核流程状态',
    detected_at DATETIME(6) NOT NULL COMMENT 'First detection time in simulated UTC / 首次检测时间（仿真 UTC）',
    assigned_officer_id BIGINT UNSIGNED NULL COMMENT 'Officer assigned to respond / 被派遣的巡逻员',
    officer_assigned_at DATETIME(6) NULL COMMENT 'Patrol dispatch time in simulated UTC / 巡逻派遣时间（仿真 UTC）',
    patrol_completed_at DATETIME(6) NULL COMMENT 'Time the patrol assignment completed / 巡逻任务完成时间',
    move_deadline DATETIME(6) NULL COMMENT 'Deadline given to the notified driver to move / 通知车主移车的截止时间',
    driver_notified_at DATETIME(6) NULL COMMENT 'Time the driver was told to move / 通知车主移车的时间',
    corrected BOOLEAN NOT NULL DEFAULT FALSE COMMENT 'Whether the vehicle returned to its assigned space / 车辆是否已移回分配车位',
    review_required BOOLEAN NOT NULL DEFAULT FALSE COMMENT 'Whether occupancy needs manual control-room review / 是否需要控制中心人工复核占用情况',
    reviewed BOOLEAN NOT NULL DEFAULT FALSE COMMENT 'Whether manual review has been completed / 人工复核是否已完成',
    closed_at DATETIME(6) NULL COMMENT 'Incident closure time in simulated UTC / 事件关闭时间（仿真 UTC）',
    closure_reason VARCHAR(500) NULL COMMENT 'Final patrol or review outcome / 最终巡逻或复核结果',
    PRIMARY KEY (incident_id),
    KEY ix_incidents_run_status (run_id, incident_status, detected_at),
    KEY ix_incidents_session (session_id, detected_at),
    KEY ix_incidents_officer_status (assigned_officer_id, incident_status),
    CONSTRAINT fk_incidents_run FOREIGN KEY (run_id) REFERENCES simulation_runs (run_id),
    CONSTRAINT fk_incidents_session FOREIGN KEY (session_id) REFERENCES parking_sessions (session_id),
    CONSTRAINT fk_incidents_assigned_space FOREIGN KEY (assigned_space_id) REFERENCES parking_spaces (space_id),
    CONSTRAINT fk_incidents_observed_space FOREIGN KEY (last_observed_space_id) REFERENCES parking_spaces (space_id),
    CONSTRAINT fk_incidents_occupancy FOREIGN KEY (occupancy_id) REFERENCES space_occupancies (occupancy_id),
    CONSTRAINT fk_incidents_officer FOREIGN KEY (assigned_officer_id) REFERENCES patrol_officers (patrol_officer_id),
    CONSTRAINT ck_incidents_deadline CHECK (move_deadline IS NULL OR move_deadline >= detected_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Wrong parking and unauthorized accessible-space incidents / 错停与无资格占用无障碍车位事件';

CREATE TABLE IF NOT EXISTS parking_penalties (
    penalty_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Parking penalty primary key / 停车罚款主键',
    run_id BIGINT UNSIGNED NOT NULL COMMENT 'Simulation run that assessed the penalty / 产生罚款的仿真轮次',
    session_id BIGINT UNSIGNED NOT NULL COMMENT 'Parking visit charged for the penalty / 被罚款的停车会话',
    incident_id BIGINT UNSIGNED NULL COMMENT 'Wrong-parking incident that caused the penalty / 导致罚款的错停事件',
    occupancy_id BIGINT UNSIGNED NULL COMMENT 'Specific occupancy period that caused the penalty / 导致罚款的实际占用时段',
    space_id BIGINT UNSIGNED NULL COMMENT 'Space where the violation was observed / 检测到违规的车位',
    officer_id BIGINT UNSIGNED NULL COMMENT 'Officer confirming an accessible-space violation / 确认无障碍车位违规的巡逻员',
    penalty_type ENUM('WRONG_PARKING', 'UNAUTHORIZED_ACCESSIBLE_SPACE_USE', 'DECLARED_STAY_OVERRUN') NOT NULL COMMENT 'Parking penalty category / 停车罚款类别',
    fine_reason ENUM('MOVE_DEADLINE_EXCEEDED', 'EXIT_WITHOUT_CORRECTION', 'CONFIRMED_BY_REVIEW', 'ACCESSIBILITY_CHECK', 'DECLARED_STAY_LIMIT_EXCEEDED') NOT NULL COMMENT 'Business reason for issuing the penalty / 产生罚款的业务原因',
    amount DECIMAL(12,2) NOT NULL COMMENT 'Penalty amount in the recorded currency / 罚款金额',
    currency_code CHAR(3) NOT NULL COMMENT 'ISO 4217 currency code / ISO 4217 货币代码',
    issued_at DATETIME(6) NOT NULL COMMENT 'Penalty assessment time in simulated UTC / 罚款时间（仿真 UTC）',
    penalty_status ENUM('ASSESSED', 'SETTLED', 'WAIVED', 'REVERSED') NOT NULL DEFAULT 'ASSESSED' COMMENT 'Penalty collection and review state / 罚款收取与复核状态',
    PRIMARY KEY (penalty_id),
    UNIQUE KEY uk_penalties_idempotency (run_id, session_id, penalty_type, fine_reason, issued_at),
    KEY ix_penalties_session (session_id, issued_at),
    KEY ix_penalties_incident (incident_id),
    CONSTRAINT fk_penalties_run FOREIGN KEY (run_id) REFERENCES simulation_runs (run_id),
    CONSTRAINT fk_penalties_session FOREIGN KEY (session_id) REFERENCES parking_sessions (session_id),
    CONSTRAINT fk_penalties_incident FOREIGN KEY (incident_id) REFERENCES security_incidents (incident_id),
    CONSTRAINT fk_penalties_occupancy FOREIGN KEY (occupancy_id) REFERENCES space_occupancies (occupancy_id),
    CONSTRAINT fk_penalties_space FOREIGN KEY (space_id) REFERENCES parking_spaces (space_id),
    CONSTRAINT fk_penalties_officer FOREIGN KEY (officer_id) REFERENCES patrol_officers (patrol_officer_id),
    CONSTRAINT ck_penalties_amount CHECK (amount >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Itemized wrong-parking, accessibility and declared-stay penalties / 错停、无障碍与超期停车罚款明细';

CREATE TABLE IF NOT EXISTS patrol_messages (
    patrol_message_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Patrol message primary key / 巡逻消息主键',
    run_id BIGINT UNSIGNED NOT NULL COMMENT 'Simulation run owning the patrol message / 所属仿真轮次',
    incident_id BIGINT UNSIGNED NOT NULL COMMENT 'Incident addressed by the patrol message / 巡逻消息对应的事件',
    officer_id BIGINT UNSIGNED NOT NULL COMMENT 'Officer sending the message / 发送消息的巡逻员',
    message_type ENUM('ARRIVED', 'DRIVER_NOTIFIED') NOT NULL COMMENT 'Arrival or driver-notification report type / 到场或已通知车主的消息类型',
    message_text VARCHAR(1000) NOT NULL COMMENT 'Patrol report text / 巡逻人员上报内容',
    sent_at DATETIME(6) NOT NULL COMMENT 'Message time in simulated UTC / 消息发送时间（仿真 UTC）',
    PRIMARY KEY (patrol_message_id),
    UNIQUE KEY uk_patrol_messages_incident_type (incident_id, message_type),
    KEY ix_patrol_messages_run_time (run_id, sent_at),
    CONSTRAINT fk_patrol_messages_run FOREIGN KEY (run_id) REFERENCES simulation_runs (run_id),
    CONSTRAINT fk_patrol_messages_incident FOREIGN KEY (incident_id) REFERENCES security_incidents (incident_id),
    CONSTRAINT fk_patrol_messages_officer FOREIGN KEY (officer_id) REFERENCES patrol_officers (patrol_officer_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Patrol arrival reports and driver notifications / 巡逻到场报告与车主通知';

CREATE TABLE IF NOT EXISTS parking_alerts (
    parking_alert_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Control-room alert primary key / 控制中心告警主键',
    run_id BIGINT UNSIGNED NOT NULL COMMENT 'Simulation run that raised the alert / 产生告警的仿真轮次',
    alert_type ENUM('ZONE_OCCUPANCY', 'DEVICE_FAULT', 'ENTRY_TRAVEL_TIMEOUT', 'EXIT_TRAVEL_TIMEOUT', 'PARKING_OVERSTAY') NOT NULL COMMENT 'Operational alert category / 运行告警类别',
    alert_status ENUM('ACTIVE', 'ACKNOWLEDGED', 'RESOLVED', 'DISMISSED') NOT NULL DEFAULT 'ACTIVE' COMMENT 'Control-room alert handling state / 控制中心告警处理状态',
    severity ENUM('INFO', 'WARNING', 'CRITICAL') NOT NULL DEFAULT 'WARNING' COMMENT 'Operational severity / 告警严重程度',
    zone_id BIGINT UNSIGNED NULL COMMENT 'Affected zone when the alert is zone-wide / 区域级告警涉及的停车区域',
    space_id BIGINT UNSIGNED NULL COMMENT 'Affected space when the alert concerns one parking space / 车位级告警涉及的车位',
    session_id BIGINT UNSIGNED NULL COMMENT 'Related parking session when a vehicle is involved / 涉及车辆时关联的停车会话',
    incident_id BIGINT UNSIGNED NULL COMMENT 'Related security incident when patrol action is required / 需要巡逻处置时关联的安保事件',
    device_component ENUM('CAMERA', 'SENSOR') NULL COMMENT 'Failed device component for a device-fault alert / 设备故障告警中的故障组件',
    threshold_percent TINYINT UNSIGNED NULL COMMENT 'Zone occupancy threshold reached, such as 80 or 90 percent / 达到的区域占用率阈值，例如 80 或 90',
    occupied_spaces INT UNSIGNED NULL COMMENT 'Occupied space count captured at a zone threshold / 达到区域阈值时的占用数量',
    zone_capacity INT UNSIGNED NULL COMMENT 'Configured zone capacity captured at a threshold / 阈值告警时的区域容量',
    detected_at DATETIME(6) NOT NULL COMMENT 'Alert detection time in simulated UTC / 告警检测时间（仿真 UTC）',
    acknowledged_at DATETIME(6) NULL COMMENT 'Time the control room acknowledged the alert / 控制中心确认告警的时间',
    resolved_at DATETIME(6) NULL COMMENT 'Time the underlying condition cleared / 告警条件解除时间',
    alert_message VARCHAR(1000) NOT NULL COMMENT 'Human-readable alert details / 告警详细说明',
    PRIMARY KEY (parking_alert_id),
    KEY ix_parking_alerts_run_status (run_id, alert_status, detected_at),
    KEY ix_parking_alerts_zone (zone_id, detected_at),
    KEY ix_parking_alerts_space (space_id, detected_at),
    KEY ix_parking_alerts_session (session_id, detected_at),
    CONSTRAINT fk_parking_alerts_run FOREIGN KEY (run_id) REFERENCES simulation_runs (run_id),
    CONSTRAINT fk_parking_alerts_zone FOREIGN KEY (zone_id) REFERENCES parking_zones (zone_id),
    CONSTRAINT fk_parking_alerts_space FOREIGN KEY (space_id) REFERENCES parking_spaces (space_id),
    CONSTRAINT fk_parking_alerts_session FOREIGN KEY (session_id) REFERENCES parking_sessions (session_id),
    CONSTRAINT fk_parking_alerts_incident FOREIGN KEY (incident_id) REFERENCES security_incidents (incident_id),
    CONSTRAINT ck_parking_alerts_threshold CHECK (threshold_percent IS NULL OR threshold_percent IN (80, 90)),
    CONSTRAINT ck_parking_alerts_zone_counts CHECK (occupied_spaces IS NULL OR zone_capacity IS NULL OR occupied_spaces <= zone_capacity),
    CONSTRAINT ck_parking_alerts_device_component CHECK (alert_type <> 'DEVICE_FAULT' OR device_component IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Zone, device and vehicle travel alerts shown in the control room / 控制中心展示的区域、设备与车辆行驶告警';

CREATE TABLE IF NOT EXISTS alert_patrol_reports (
    parking_alert_id BIGINT UNSIGNED NOT NULL COMMENT 'Operational alert addressed by the report / 巡逻报告对应的运行告警',
    officer_id BIGINT UNSIGNED NOT NULL COMMENT 'Patrol officer submitting the report / 提交报告的巡逻员',
    reported_at DATETIME(6) NOT NULL COMMENT 'Report time in simulated UTC / 报告时间（仿真 UTC）',
    notes VARCHAR(1000) NOT NULL COMMENT 'Patrol observations or action taken / 巡逻观察结果或采取的措施',
    PRIMARY KEY (parking_alert_id),
    CONSTRAINT fk_alert_patrol_report_alert FOREIGN KEY (parking_alert_id) REFERENCES parking_alerts (parking_alert_id),
    CONSTRAINT fk_alert_patrol_report_officer FOREIGN KEY (officer_id) REFERENCES patrol_officers (patrol_officer_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Patrol responses to operational alerts / 运行告警的巡逻处置报告';

CREATE TABLE IF NOT EXISTS payment_transactions (
    payment_transaction_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Payment transaction primary key / 支付交易主键',
    run_id BIGINT UNSIGNED NOT NULL COMMENT 'Simulation run that initiated the transaction / 发起交易的仿真轮次',
    session_id BIGINT UNSIGNED NULL COMMENT 'Parking visit settled by this transaction / 本交易结算的停车会话',
    monthly_bill_id BIGINT UNSIGNED NULL COMMENT 'Employee monthly bill settled by this transaction / 本交易结算的员工月账单',
    transport_pass_payment_id BIGINT UNSIGNED NULL COMMENT 'Transport pass purchase settled by this transaction / 本交易结算的运输商月卡',
    transaction_type ENUM('EXIT_PAYMENT', 'SUBSCRIPTION_DEBIT', 'EMPLOYEE_MONTHLY_DEBIT', 'TRANSPORT_PASS_PURCHASE') NOT NULL COMMENT 'Purpose of the payment transaction / 支付交易用途',
    payment_method ENUM('BANK_CARD', 'MOBILE', 'SUBSCRIPTION_CARD', 'AUTOMATIC_DEBIT', 'MONTHLY_PASS') NOT NULL COMMENT 'Digital payment or automatic debit method / 数字支付或自动扣款方式',
    transaction_status ENUM('PENDING', 'APPROVED', 'DECLINED', 'REVERSED') NOT NULL DEFAULT 'PENDING' COMMENT 'Payment authorization and settlement state / 支付授权与结算状态',
    amount DECIMAL(12,2) NOT NULL COMMENT 'Transaction amount in the recorded currency / 交易金额',
    currency_code CHAR(3) NOT NULL COMMENT 'ISO 4217 currency code / ISO 4217 货币代码',
    idempotency_key VARCHAR(128) NOT NULL COMMENT 'Unique stable key preventing duplicate payment after retry or recovery / 用于重试或恢复时防止重复扣款的唯一幂等键',
    provider_reference VARCHAR(160) NULL COMMENT 'External or simulated payment provider reference / 外部或模拟支付平台交易编号',
    initiated_at DATETIME(6) NOT NULL COMMENT 'Payment initiation time in simulated UTC / 支付发起时间（仿真 UTC）',
    completed_at DATETIME(6) NULL COMMENT 'Payment result time in simulated UTC / 支付结果时间（仿真 UTC）',
    failure_reason VARCHAR(500) NULL COMMENT 'Decline or reversal explanation / 拒付或撤销原因',
    PRIMARY KEY (payment_transaction_id),
    UNIQUE KEY uk_payment_idempotency (idempotency_key),
    KEY ix_payment_run_status_time (run_id, transaction_status, initiated_at),
    KEY ix_payment_session (session_id, initiated_at),
    KEY ix_payment_bill (monthly_bill_id),
    CONSTRAINT fk_payments_run FOREIGN KEY (run_id) REFERENCES simulation_runs (run_id),
    CONSTRAINT fk_payments_session FOREIGN KEY (session_id) REFERENCES parking_sessions (session_id),
    CONSTRAINT fk_payments_bill FOREIGN KEY (monthly_bill_id) REFERENCES employee_monthly_bills (monthly_bill_id),
    CONSTRAINT fk_payments_transport_pass FOREIGN KEY (transport_pass_payment_id) REFERENCES transport_pass_payments (transport_pass_payment_id),
    CONSTRAINT ck_payments_amount CHECK (amount >= 0),
    CONSTRAINT ck_payments_completed_time CHECK (completed_at IS NULL OR completed_at >= initiated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Electronic, subscription, monthly and pass payment ledger / 电子支付、订阅扣款、月结与月卡交易流水';

CREATE TABLE IF NOT EXISTS simulation_events (
    simulation_event_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT 'Scheduled simulation event primary key / 仿真调度事件主键',
    run_id BIGINT UNSIGNED NOT NULL COMMENT 'Simulation run owning the event / 所属仿真轮次',
    event_sequence BIGINT UNSIGNED NOT NULL COMMENT 'Stable tie-breaking and replay order / 稳定的事件顺序号',
    event_type ENUM('GENERATE_ARRIVAL', 'RETRY_ADMISSION', 'VEHICLE_PARKS', 'VEHICLE_LEAVES_SPACE', 'VEHICLE_REACHES_EXIT', 'DEVICE_FAULT', 'DEVICE_REPAIR', 'PATROL_RESPONSE', 'MONTHLY_BILLING', 'DEADLINE_CHECK') NOT NULL COMMENT 'Typed event handled by the simulation scheduler / 仿真调度器处理的事件类型',
    scheduled_at DATETIME(6) NOT NULL COMMENT 'Due simulated UTC time / 事件计划执行的仿真 UTC 时间',
    event_status ENUM('PENDING', 'PROCESSING', 'COMPLETED', 'CANCELLED') NOT NULL DEFAULT 'PENDING' COMMENT 'Durable event processing state / 持久化事件处理状态',
    vehicle_plate VARCHAR(24) NULL COMMENT 'Vehicle plate associated with the event / 关联车辆牌照',
    session_id BIGINT UNSIGNED NULL COMMENT 'Parking session associated with the event / 关联停车会话',
    space_id BIGINT UNSIGNED NULL COMMENT 'Parking space associated with the event / 关联车位',
    gate_id BIGINT UNSIGNED NULL COMMENT 'Gate associated with the event / 关联闸口',
    incident_id BIGINT UNSIGNED NULL COMMENT 'Security incident associated with the event / 关联安保事件',
    event_payload JSON NOT NULL COMMENT 'Typed event arguments needed to execute or restore the event / 执行或恢复事件所需的类型化参数',
    created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) COMMENT 'Event scheduling time in real UTC / 事件调度的现实 UTC 时间',
    claimed_at DATETIME(6) NULL COMMENT 'Time the event processor claimed this event / 事件处理器领取事件的时间',
    completed_at DATETIME(6) NULL COMMENT 'Time the event was fully committed / 事件完成提交的时间',
    PRIMARY KEY (simulation_event_id),
    UNIQUE KEY uk_simulation_events_order (run_id, event_sequence),
    KEY ix_simulation_events_due (run_id, event_status, scheduled_at, event_sequence),
    KEY ix_simulation_events_session (session_id, event_status),
    CONSTRAINT fk_simulation_events_run FOREIGN KEY (run_id) REFERENCES simulation_runs (run_id),
    CONSTRAINT fk_simulation_events_session FOREIGN KEY (session_id) REFERENCES parking_sessions (session_id),
    CONSTRAINT fk_simulation_events_space FOREIGN KEY (space_id) REFERENCES parking_spaces (space_id),
    CONSTRAINT fk_simulation_events_gate FOREIGN KEY (gate_id) REFERENCES parking_gates (gate_id),
    CONSTRAINT fk_simulation_events_incident FOREIGN KEY (incident_id) REFERENCES security_incidents (incident_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='Durable typed future events for exact crash recovery / 用于精确崩溃恢复的持久化类型事件';
