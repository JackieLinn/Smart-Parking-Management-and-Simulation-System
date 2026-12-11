# Smart Parking Management and Simulation System

The Swing desktop console uses the parking allocation, session and patrol services in this repository. It starts with an empty in-memory car park. Closing it clears the current run.

## Run the desktop console

On a graphical desktop with JDK 25 and Maven, run the following from the repository root.

```sh
mvn compile exec:java "-Dexec.mainClass=tiei.ajp.project.Main"
```

## Use the console

| Page | What to do |
| --- | --- |
| 智能停车管理仿真系统 | Follow actual occupancy and reservations on the ring chart. Select a zone on the airport map, then a lane to inspect its spaces. Drag the airport map to rotate it. |
| 现场仿真 | Click 开始仿真 to start automatic traffic. For a manual visit, enter a plate, allocate a space, and advance the vehicle through parking and settlement. |
| 安保处置 | Select the incident, record a patrol response and handle occupancy reviews. The parking service determines deadlines and fines. |
| 历史统计 | Select a day or month and query parking starts, occupancy by hour, and average travel times for this run. A vehicle that moves between spaces contributes a parking start at each actual space. |

The `layout` entry in [simulation.properties](src/main/resources/simulation.properties) selects a bundled parking layout. The optional JVM property `-Dparking.layout=/path/to/parking-layout.json` takes precedence and loads an external file. Allocation follows the service's eligibility rules. Zone colors show the 80% and 90% occupancy thresholds. Lane pressure is estimated from session activity.

The default automatic run schedules 4,000 vehicles across seven simulated days. The [arrival plan](src/main/resources/traffic/full-capacity.json) sets the regular traffic and the three destination waves. The [scenario settings](src/main/resources/traffic/full-capacity.properties) scale those counts to the selected layout capacity. To run 40,000 vehicles with 12,000 spaces, set `layout=data/parking-layout-12000.json` in `simulation.properties` and relaunch. The default playback speed advances one simulated hour per real second. The overview keeps the latest 80% warning and 90% allocation pause visible after they clear.

After the arrival window closes, queued vehicles and parked vehicles finish their visits. The scenario shortens planned stays near the end of the week to help clear the lot within 24 simulated hours of the cutoff. Employee debit events still follow the simulated calendar and can run after the last vehicle exits. Select `traffic/short.properties` in the main simulation settings for the five-vehicle demonstration.
A Java 25 prototype for an airport parking facility. The current implementation uses in-memory repositories, and JUnit tests simulate vehicle and patrol events.

## Current features

- **Space allocation** matches vehicle type, user category, expected stay, charging needs, and accessibility requirements.
- **Parking lifecycle** tracks reservation, entry, actual occupancy, departure from the space, simulated payment, and exit. Billable duration counts time spent in a space.
- **Wrong-space parking** records actual occupancy, assigns available patrol officers, and handles move deadlines, fines, and manual review.

## Run the tests

With JDK 25 and Maven installed, run this command from the project root:

```sh
mvn test
```

The tests run with in-memory data and require only the Java and Maven setup.

## Planned work

- Load the initial airport layout from JSON and simulation settings from a `.properties` file.
- Add destination-based allocation, device simulation, and a Swing control center.
- Persist records in MySQL through JDBC, using custom Java annotations to simplify table and column mapping.

## Group 1

- 2026248015 Lin Xiaoyi
- 2026248027 Ren Zongxuan
- 2026248068 Tang Chuanyue
