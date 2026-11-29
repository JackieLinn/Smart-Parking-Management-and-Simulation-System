# Smart Parking Management and Simulation System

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
