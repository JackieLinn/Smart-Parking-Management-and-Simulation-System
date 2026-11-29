# Smart Parking Management and Simulation System

The Swing desktop console uses the parking allocation, session and patrol services in this repository. It starts with an empty in-memory car park. Closing it clears the current run.

## Run the desktop console

On a graphical desktop with JDK 25 and Maven, run the following from the repository root.

```sh
mvn package
java -cp target/classes tiei.ajp.project.Main
```

With only JDK 25, the same application can be built and launched from a macOS or Linux shell.

```sh
mkdir -p target/classes
find src/main/java -name '*.java' > target/sources.list
javac -encoding UTF-8 -d target/classes @target/sources.list
cp src/main/resources/layout.csv target/classes/
java -cp target/classes tiei.ajp.project.Main
```

## Use the console

| Page | What to do |
| --- | --- |
| 智能停车管理仿真系统 | Follow actual occupancy and reservations on the ring chart. Select a zone on the airport map, then a lane to inspect its spaces. Drag the airport map to rotate it. |
| 现场仿真 | Enter a plate, allocate a space and advance the vehicle through entry, parking, departure, settlement and exit. Choose another actual space to trigger a wrong-parking incident. |
| 安保处置 | Select the incident, record a patrol response and handle occupancy reviews. The parking service determines deadlines and fines. |
| 历史统计 | Select a day or month and query parking starts, occupancy by hour, and average travel times for this run. A vehicle that moves between spaces contributes a parking start at each actual space. |

The bundled [layout.csv](src/main/resources/layout.csv) defines the zones, service halls, lanes and space types. To use a different layout, pass `-Dparking.layout=/path/to/layout.csv` before `-cp` in the launch command. Allocation uses the existing parking service's eligibility rules. Zone colors show occupancy thresholds at 80% and 90%. Lane pressure is estimated from session activity. Automatic vehicle arrivals and device shutdowns are outside the current service interface.
