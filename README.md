# Smart Parking Management and Simulation System

The Swing desktop console reads the imported airport, flights and patrol roster from MySQL. It stores visits, charges, payments, alerts and simulation events in that database.

## Run the desktop console

On a graphical desktop with JDK 25 and Maven, run the following from the repository root.

Start MySQL with `compose.yaml` and import `schema.sql`, `parking_layout_12000.sql`, `airlines_flights.sql` and `patrol_officers.sql` in that order. The app reads the local Compose connection settings. Set `PARKING_JDBC_URL`, `PARKING_DB_USER`, `PARKING_DB_PASSWORD` and `PARKING_AIRPORT_CODE` to override them.

```sh
mvn compile exec:java "-Dexec.mainClass=tiei.ajp.project.Main"
```

## Use the console

| Page | What to do |
| --- | --- |
| 智能停车管理仿真系统 | Follow actual occupancy and reservations on the ring chart. Select a zone on the airport map, then a lane to inspect its spaces. Drag the airport map to rotate it. |
| Simulation | Start, resume, or restart automatic traffic. Follow active visits, the entry queue, and settlements. Select an active visit and click **View route** to see its assigned entrance-to-space route. |
| 安保处置 | Select the incident, record a patrol response and handle occupancy reviews. The parking service determines deadlines and fines. |
| History | The selected run opens at its simulated start date. Query by hour, day, week, month, or whole run. The chart shows minute, hour, or day buckets. |
| Finance | Filter approved payments by simulation run, time range, and payment type. The amounts owed by employees are shown separately for the entire selected run. |

The layout comes from the airport imported into MySQL. The flight calendar sets the simulation start date, and the imported timetable supplies the Hall and time for flight-related visits. Configure the traffic scenario and playback speed in [simulation.properties](src/main/resources/simulation.properties).

The console starts in English with the dark theme by default. The toolbar also offers Simplified Chinese, French, light mode, and system mode. System mode follows the Windows application theme and uses dark colors when the setting is unavailable. The console saves your choices in `~/.smart-parking/appearance.properties`.

The [scenario settings](src/main/resources/traffic/full-capacity.properties) scale the [arrival plan](src/main/resources/traffic/full-capacity.json) to the imported capacity. The 12,000-space layout schedules 40,000 vehicles across seven simulated days. Set `timeScale=3600` to target one simulated hour per real second. Database throughput can affect playback during busy periods. The overview keeps the latest 80% warning and 90% allocation pause visible after they clear.

Use **Simulation settings** next to **Start simulation** to adjust the next new run. A scheduled scenario changes its arrival rate by stretching or compressing the existing arrival window. A gap-based scenario lets you edit the minimum and maximum gaps directly. An optional on-site limit holds vehicles at the entrance, and optional zone percentages guide arrivals without a flight or airline. Use **Restore file defaults** and **Apply** to switch back. Resuming always uses the settings saved with that run.

After the arrival window closes, queued vehicles and parked vehicles finish their visits. The scenario shortens planned stays near the end of the week to help clear the lot within 24 simulated hours of the cutoff. Employee debit events still follow the simulated calendar and can run after the last vehicle exits. Select `traffic/short.properties` in the main simulation settings for the five-vehicle demonstration.

During an automatic run, the console shows the live simulation state while a background writer saves batches to MySQL. Each transaction includes the parking records, completed events and the resume position. After a JVM interruption, resume from the last committed batch. The console reports completion after the final write commits.

## Current features

- **Space allocation** matches vehicle type, user category, expected stay, charging needs, and accessibility requirements.
- **Parking lifecycle** tracks reservation, entry, actual occupancy, departure from the space, simulated payment, and exit. Billable duration counts time spent in a space.
- **Wrong-space parking** records actual occupancy, assigns available patrol officers, and handles move deadlines, fines, and manual review.

## Run the tests

With JDK 25 and Maven installed and the Compose MySQL service running, run this command from the project root:

```sh
mvn test
```

The suite includes the five-vehicle JVM interruption and recovery test. To run that test on its own, use:

```sh
mvn "-Dtest=MySqlTrafficRecoveryTest" test
```

Add `"-Dparking.test.full=true"` to run the 40,000-vehicle scenario. The test seeds a temporary MySQL schema and removes it after verification.

The tests run with in-memory data and require only the Java and Maven setup.

## Group 1

- 2026248015 Lin Xiaoyi
- 2026248027 Ren Zongxuan
- 2026248068 Tang Chuanyue
