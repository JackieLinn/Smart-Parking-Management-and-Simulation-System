# Smart Parking Management and Simulation System

**English** · [简体中文](README_zh.md)

**Group 1** · Lin Xiaoyi (2026248015) · Ren Zongxuan (2026248027) · Tang Chuanyue (2026248068)

A Java Swing operations console and discrete-event simulator for an airport car park. It models the full visit from the entrance scan and space assignment through parking, settlement and exit. The console shows live occupancy and alerts, and MySQL stores the airport layout, flight schedule, visits, payments and simulation progress.

[Quick start](#quick-start) · [Highlights](#highlights) · [Console guide](#console-guide) · [Simulation settings](#simulation-settings) · [Architecture](#architecture) · [Recovery](#recovery) · [Testing](#testing)

## Quick start

Clone the repository and enter the project directory.

~~~sh
git clone https://github.com/JackieLinn/Smart-Parking-Management-and-Simulation-System.git
cd Smart-Parking-Management-and-Simulation-System
~~~

From the repository root, use a graphical desktop with **JDK 25** and **Maven**. Verify that `mvn -version` reports Java 25. Maven downloads the project dependencies and plugins on first use. Choose Docker Compose or a local MySQL installation. [JDK 25 downloads](https://jdk.java.net/archive/) · [Maven installation](https://maven.apache.org/install.html)

### Option A · MySQL with Docker Compose

1. Install Docker Desktop on Windows or macOS, or install Docker Engine with the Compose plugin on Linux.
2. Open [compose.yaml](compose.yaml). Set `MYSQL_PASSWORD` for the application account and `MYSQL_ROOT_PASSWORD` for the MySQL administrator before starting a fresh instance. The default schema and account are `spmss_server` and `myuser`. If you change the application account or password, also update the desktop application's database settings or set the environment overrides below. [Database settings](src/main/resources/database.properties)
3. Start MySQL, create the import directory and copy the SQL scripts into the container.

~~~sh
docker compose up -d mysql
docker compose exec mysql mkdir -p /tmp/spmss-sql
docker compose cp src/main/resources/db/. mysql:/tmp/spmss-sql
~~~

Once MySQL is accepting connections, open the client in the container.

~~~sh
docker compose exec mysql mysql -u root -p
~~~

When prompted, enter `MYSQL_ROOT_PASSWORD`. At the MySQL prompt, run these commands in order.

~~~sql
SOURCE /tmp/spmss-sql/schema.sql;
SOURCE /tmp/spmss-sql/parking_layout_12000.sql;
SOURCE /tmp/spmss-sql/airlines_flights.sql;
SOURCE /tmp/spmss-sql/patrol_officers.sql;
EXIT;
~~~

For a one-step import, run `SOURCE /tmp/spmss-sql/db.sql` at the MySQL prompt in place of the four `SOURCE` commands above. [Combined import](src/main/resources/db/db.sql)

The Compose service publishes port `3306` and stores its database files in `docker-data/mysql`. An initialized data directory retains its accounts and passwords across restarts. To change credentials on an existing instance, update the accounts in MySQL and then update the application’s connection settings.

### Option B · Local or existing MySQL

Install MySQL 8.4 or use an existing compatible MySQL server. With an administrator account, execute the combined import in one pass or run the four scripts individually in the order below. In a GUI client such as MySQL Workbench or IntelliJ IDEA’s Database tool, execute each entire script. [Combined import](src/main/resources/db/db.sql)

| Order | Script | What it loads |
| --- | --- | --- |
| 1 | [schema.sql](src/main/resources/db/schema.sql) | Creates the `spmss_server` schema and its tables. |
| 2 | [parking_layout_12000.sql](src/main/resources/db/parking_layout_12000.sql) | Loads airport `SIM-AIRPORT-01`, its halls, zones, gates and 12,000 spaces. |
| 3 | [airlines_flights.sql](src/main/resources/db/airlines_flights.sql) | Loads the airlines and flight schedule. |
| 4 | [patrol_officers.sql](src/main/resources/db/patrol_officers.sql) | Loads the patrol roster. |

For a local TCP connection, you can create a dedicated account after running the schema script. The example uses the project's default application password, `secret`.

~~~sql
CREATE USER 'spmss_app'@'127.0.0.1' IDENTIFIED BY 'secret';
GRANT ALL PRIVILEGES ON spmss_server.* TO 'spmss_app'@'127.0.0.1';
~~~

The application reads its defaults from the bundled database settings. To override those defaults without rebuilding the JAR, set the connection variables in the terminal you will use to launch the app. These examples use the local account above. Set `PARKING_JDBC_URL` to the server and port you actually use, including when you change the published Docker port. `PARKING_AIRPORT_CODE` is optional and defaults to `SIM-AIRPORT-01`. [Database settings](src/main/resources/database.properties)

**Windows PowerShell**

~~~powershell
$env:PARKING_JDBC_URL = 'jdbc:mysql://127.0.0.1:3306/spmss_server?sslMode=PREFERRED&allowPublicKeyRetrieval=true'
$env:PARKING_DB_USER = 'spmss_app'
$env:PARKING_DB_PASSWORD = 'secret'
~~~

**Bash or Zsh**

~~~sh
export PARKING_JDBC_URL='jdbc:mysql://127.0.0.1:3306/spmss_server?sslMode=PREFERRED&allowPublicKeyRetrieval=true'
export PARKING_DB_USER='spmss_app'
export PARKING_DB_PASSWORD='secret'
~~~

### Launch the desktop console

Run this from the repository root after initialization. Existing MySQL data can be used on subsequent launches.

~~~sh
mvn compile exec:java "-Dexec.mainClass=tiei.ajp.project.Main"
~~~

In IntelliJ IDEA, set the project SDK to JDK 25 and run `tiei.ajp.project.Main`. To build and run the executable JAR, use the following commands. The JAR includes the database connection defaults and connects to the initialized MySQL server.

~~~sh
mvn package
java -jar target/project-1.0-SNAPSHOT.jar
~~~

## Highlights

- **Flight-aware space allocation.** Assigns individual spaces using the destination hall, vehicle size, declared stay, user category, charging needs and accessibility permits. A zone issues a warning at 80% occupancy and automatically pauses new allocations at 90%.
- **Simulated hardware and traffic.** Entrance and exit barriers, cameras and space sensors feed the system through device interfaces. The event scheduler models arrivals, parking, departures, wrong parking, travel delays and equipment failures.
- **Operations dashboard.** Explore the airport map and parking blocks, inspect individual spaces, and view a vehicle’s route from the entrance to its assigned space. The console supports English, Simplified Chinese and French, with dark, light and system themes.
- **Security and settlement.** Track patrol assignments and reports, verify accessible-space violations and resolve wrong-parking incidents. Finance reports show payments, employee monthly bills and transport passes. Repeat visits demonstrate a combined employee bill and reuse of the same vehicle’s monthly pass.
- **Annotated JDBC and crash recovery.** Repository annotations reduce JDBC boilerplate, while a background writer saves operational changes and simulation progress together in MySQL transactions.

## Console guide

| Page | What to do |
| --- | --- |
| **Smart Parking Simulation** | Monitor overall and per-zone occupancy. Drag to rotate the map, Shift-drag to pan, scroll to zoom and click a zone to inspect its parking spaces. |
| **Security** | Review alerts, submit patrol reports and verify unauthorized use of accessible spaces. |
| **History** | Select a run and review occupancy, terminal traffic and travel times by hour, day, week, month or whole run. |
| **Finance** | Review payments by run, period and type. Open **Vehicle history** to select a repeat plate or enter a plate and query its visits, monthly bills and passes. The repeat-plate list refreshes during the selected run. |
| **Simulation** | Configure, start or resume a run. Follow active visits, the entry queue and settlements. Select an active visit and click **View route** for entrance-to-space guidance. |

The toolbar defaults to English and dark mode. System theme mode follows the Windows application theme when available and falls back to dark. Appearance preferences are saved to `~/.smart-parking/appearance.properties`.

## Simulation settings

| File | What it configures |
| --- | --- |
| [simulation.properties](src/main/resources/simulation.properties) | Scenario resource and playback rate. At `timeScale=3600`, one real second targets one simulated hour. |
| [traffic/full-capacity.properties](src/main/resources/traffic/full-capacity.properties) and [traffic/full-capacity.json](src/main/resources/traffic/full-capacity.json) | Seven-day scenario with seed `42`, vehicle profiles, arrival waves, repeat visits and traffic scaled to the installed layout. |
| [traffic/short.properties](src/main/resources/traffic/short.properties) | Five-visit scenario for a shorter demonstration. |
| [data/parking-pricing.json](src/main/resources/data/parking-pricing.json) | Duration-based rates, user discounts, monthly settlement rules and fines. |

The default workload schedules **40,000 visits over seven simulated days** for the 12,000-space layout. The arrival window closes before the remaining queued and parked vehicles finish their visits. Database throughput can affect playback during peak periods.

Use **Simulation settings** next to **Start simulation** to change the next run’s speed, volume, arrival timing, on-site limit, zone targets, stay durations and anomaly rates. **Restore file defaults** restores the bundled settings. A resumed run uses its saved configuration.

## Architecture

The project uses **Java 25**, **Swing/AWT and Java2D**, **MySQL and JDBC**, **Jackson** for JSON, **Maven** for builds, **JUnit 5 and Surefire** for tests, and **Docker Compose** for local database provisioning.

The project applies single responsibility by separating presentation, event scheduling, hardware simulation, business rules and database access. Allocation, occupancy monitoring, billing and wrong-parking handling each have a dedicated service. Dependency inversion keeps simulated equipment behind interfaces such as `GateBarrier` and `SpaceDevice`, and allows the same parking rules to use in-memory storage in tests and MySQL in the desktop application.

[ParkingSql.java](src/main/java/tiei/ajp/project/repository/ParkingSql.java) declares SQL using custom `@Select`, `@Insert`, `@Update` and `@Param` annotations. The JDBC utility creates repository proxies, binds parameters to prepared statements and maps results. Transaction and ordered batch-write logic stay in [Jdbc.java](src/main/java/tiei/ajp/project/utils/Jdbc.java).

### Java packages

All packages are under `src/main/java/tiei/ajp/project`.

| Package | Responsibility |
| --- | --- |
| `tiei.ajp.project` | Desktop application entry point in `Main.java`. |
| `application` | Application use cases, run lifecycle, report queries and DTO mapping. |
| `device` | Barrier and parking-space device interfaces, observations, alerts and device controller. |
| `dto` | Input and output objects for the application layer. |
| `model` | Parking layout, requests, visits, users, charges, patrol incidents and other domain objects. |
| `repository` | Storage contracts, annotated SQL and MySQL implementations for parking, simulation and reporting. |
| `service` | Parking allocation, admissions, occupancy thresholds, security, pricing and billing. |
| `simulation` | Simulation clock, scenario parsing, event scheduler, virtual equipment and asynchronous database writer. |
| `ui` | Swing dashboard, interactive maps, dialogs, history, finance, appearance and language settings. |
| `utils` | JDBC annotations and proxy, layout and pricing loaders, and allocation configuration helpers. |

The [resources directory](src/main/resources) contains SQL scripts, layouts, tariffs, simulation scenarios, translations and theme palettes.

## Recovery

During simulation, each MySQL transaction saves business changes, completed-event markers and the latest replay position. The application also writes periodic progress snapshots to `simulation_checkpoints` when the completed-event count crosses a 100-event boundary.

After an unexpected JVM stop, relaunch the console and choose **Simulation → Resume last run**. The application rebuilds open visits, space and device states, queued arrivals, alerts and billing state from MySQL. It then resumes the same run from the last committed batch and processes the remaining events. The [recovery integration tests](src/test/java/tiei/ajp/project/ui/MySqlTrafficRecoveryTest.java) kill a JVM and verify that the original run completes after restart.

## Testing

Run the full suite from the repository root with MySQL running on `127.0.0.1:3306`. The integration tests use the test resource's administrator password to create, seed and drop temporary test schemas. Override it with `PARKING_TEST_DB_PASSWORD` if your local MySQL password differs. [Database test settings](src/test/resources/database-test.properties)

~~~sh
mvn test
~~~

Run selected simulator, parking and overview tests with in-memory fixtures.

~~~sh
mvn "-Dtest=TrafficSimulationTest,ParkingFlowTest,ParkingSettlementFlowTest,OverviewTest" test
~~~

Run only the MySQL integration tests, or explicitly select the full 40,000-visit crash-recovery scenario.

~~~sh
mvn "-Dtest=MySqlTrafficRecoveryTest" test
mvn "-Dtest=MySqlTrafficRecoveryTest#resumesSameRunAfterJvmIsKilled" "-Dparking.test.full=true" test
~~~

## License

[MIT](LICENSE)

## Group 1 · Members

| Name | Student ID |
| --- | --- |
| Lin Xiaoyi | 2026248015 |
| Ren Zongxuan | 2026248027 |
| Tang Chuanyue | 2026248068 |
