# 智能停车管理与仿真系统

[English](README.md) · **简体中文**

**第 1 组** · Lin Xiaoyi（2026248015）· Ren Zongxuan（2026248027）· Tang Chuanyue（2026248068）

这是一个用 Java Swing 开发的机场停车场控制台和离散事件仿真系统。它模拟从入口识别、车位分配到停车、结算和出场的完整流程。控制台展示实时占用和告警，MySQL 保存机场布局、航班信息、停车记录、付款和仿真进度。

[快速开始](#快速开始) · [核心亮点](#核心亮点) · [控制台使用](#控制台使用) · [仿真配置](#仿真配置) · [系统架构](#系统架构) · [中断恢复](#中断恢复) · [软件测试](#软件测试)

## 快速开始

克隆仓库并进入项目目录。

~~~sh
git clone https://github.com/JackieLinn/Smart-Parking-Management-and-Simulation-System.git
cd Smart-Parking-Management-and-Simulation-System
~~~

在有桌面图形环境的电脑上安装 **JDK 25** 和 **Maven**。在仓库根目录运行 `mvn -version`，确认 Maven 使用 Java 25。Maven 首次运行时会下载项目依赖和插件。数据库可通过 Docker Compose 启动，也可连接本机或现有 MySQL。 [JDK 25 下载](https://jdk.java.net/archive/) · [Maven 安装说明](https://maven.apache.org/install.html)

### 方式 A · 使用 Docker Compose 启动 MySQL

1. Windows 或 macOS 安装 Docker Desktop，Linux 安装 Docker Engine 和 Compose 插件。
2. 打开 [compose.yaml](compose.yaml)。首次初始化前，设置应用账户密码 `MYSQL_PASSWORD` 和 MySQL 管理员密码 `MYSQL_ROOT_PASSWORD`。默认数据库名为 `spmss_server`，应用账户为 `myuser`。如果修改应用账户或密码，请同步更新桌面程序的数据库配置，或使用下文的环境变量覆盖。 [数据库配置](src/main/resources/database.properties)
3. 启动 MySQL，在容器内创建导入目录并复制初始化脚本。

~~~sh
docker compose up -d mysql
docker compose exec mysql mkdir -p /tmp/spmss-sql
docker compose cp src/main/resources/db/. mysql:/tmp/spmss-sql
~~~

等 MySQL 可以连接后，打开容器内的 MySQL 客户端。

~~~sh
docker compose exec mysql mysql -u root -p
~~~

按提示输入 `MYSQL_ROOT_PASSWORD`。在 MySQL 客户端中依次执行以下命令。

~~~sql
SOURCE /tmp/spmss-sql/schema.sql;
SOURCE /tmp/spmss-sql/parking_layout_12000.sql;
SOURCE /tmp/spmss-sql/airlines_flights.sql;
SOURCE /tmp/spmss-sql/patrol_officers.sql;
EXIT;
~~~

如果想一次性导入，在 MySQL 客户端执行 `SOURCE /tmp/spmss-sql/db.sql`，替代上面的四条 `SOURCE` 命令。 [合并版 SQL](src/main/resources/db/db.sql)

Compose 默认把容器的 MySQL 端口映射到本机 `3306`，数据保存在 `docker-data/mysql`。已有数据目录会保留初始化时的账户和密码。修改已有数据库的密码时，先在 MySQL 中修改账户，再更新程序的连接设置。

### 方式 B · 使用本机或已有的 MySQL

安装 MySQL 8.4，或使用兼容的 MySQL 服务。用管理员账户一次性执行合并版 SQL，或者按下列顺序分批导入。使用 MySQL Workbench 或 IntelliJ IDEA 的 Database 工具时，请执行每个脚本的完整内容。 [合并版 SQL](src/main/resources/db/db.sql)

| 顺序 | 脚本 | 导入内容 |
| --- | --- | --- |
| 1 | [schema.sql](src/main/resources/db/schema.sql) | 创建 `spmss_server` 数据库和表。 |
| 2 | [parking_layout_12000.sql](src/main/resources/db/parking_layout_12000.sql) | 导入 `SIM-AIRPORT-01` 的航站楼、分区、闸口和 12,000 个车位。 |
| 3 | [airlines_flights.sql](src/main/resources/db/airlines_flights.sql) | 导入航空公司和航班时刻表。 |
| 4 | [patrol_officers.sql](src/main/resources/db/patrol_officers.sql) | 导入巡逻员名单。 |

如果通过本机 TCP 连接 MySQL，可以在执行建表脚本后创建独立的应用账户。示例使用项目的默认应用密码 `secret`。

~~~sql
CREATE USER 'spmss_app'@'127.0.0.1' IDENTIFIED BY 'secret';
GRANT ALL PRIVILEGES ON spmss_server.* TO 'spmss_app'@'127.0.0.1';
~~~

程序从打包资源读取默认数据库配置。如果要直接覆盖这些值，可以在启动应用的终端设置环境变量。下面以刚创建的本机账户为例。连接远程 MySQL 或修改 Docker 的主机映射端口时，把 `PARKING_JDBC_URL` 改成实际地址和端口。`PARKING_AIRPORT_CODE` 可选，默认值为 `SIM-AIRPORT-01`。 [数据库配置](src/main/resources/database.properties)

**Windows PowerShell**

~~~powershell
$env:PARKING_JDBC_URL = 'jdbc:mysql://127.0.0.1:3306/spmss_server?sslMode=PREFERRED&allowPublicKeyRetrieval=true'
$env:PARKING_DB_USER = 'spmss_app'
$env:PARKING_DB_PASSWORD = 'secret'
~~~

**Bash 或 Zsh**

~~~sh
export PARKING_JDBC_URL='jdbc:mysql://127.0.0.1:3306/spmss_server?sslMode=PREFERRED&allowPublicKeyRetrieval=true'
export PARKING_DB_USER='spmss_app'
export PARKING_DB_PASSWORD='secret'
~~~

### 启动桌面程序

数据库初始化后，在仓库根目录运行以下命令。以后启动可以直接使用已有数据库。

~~~sh
mvn compile exec:java "-Dexec.mainClass=tiei.ajp.project.Main"
~~~

在 IntelliJ IDEA 中，将项目 SDK 设为 JDK 25，再运行 `tiei.ajp.project.Main`。也可以用以下命令打包和启动可执行 JAR。JAR 内含默认数据库配置，启动时会连接已初始化的 MySQL。

~~~sh
mvn package
java -jar target/project-1.0-SNAPSHOT.jar
~~~

## 核心亮点

- **结合航班分配车位。** 根据目的航站楼、车辆尺寸、申报停车时长、用户类别、充电需求和无障碍许可分配具体车位。分区占用率达到 80% 时发出预警，达到 90% 时自动暂停该区的新增分配。
- **模拟设备和车流。** 出入口道闸、摄像头和车位传感器通过设备接口接入停车系统。事件调度器模拟车辆到达、停车、出场，以及错停、行驶超时和设备故障。
- **交互式运营大屏。** 可操作机场地图、查看车位组和单个车位，也可打开车辆从入口到分配车位的路线。界面支持简体中文、英语和法语，以及深色、浅色和系统主题。
- **安保与结算。** 支持巡逻派遣和报告、无障碍车位违规核验、错停复核。资金统计可查付款、员工月结账单、运输车月卡。七天场景中的回访可以演示员工多次停车合并月结，以及同一辆运输车复用月卡。
- **自定义 JDBC 注解和中断恢复。** 用自定义注解减少重复的 JDBC 代码，后台将业务变化和仿真进度放在同一批 MySQL 事务中保存。

## 控制台使用

| 页面 | 操作 |
| --- | --- |
| **智能停车管理仿真系统** | 查看全场与分区占用率。拖动地图旋转，按住 Shift 拖动平移，滚轮缩放，点击分区查看车位。 |
| **安保处置** | 查看告警、提交巡逻报告、核验无障碍车位违规。 |
| **历史统计** | 选择仿真轮次，按小时、天、周、月或整轮查看占用率、航站楼到访和场内行驶时间。 |
| **资金统计** | 按仿真轮次、时间和类型查询付款。打开 **车辆到访记录**，选中回访车牌或输入车牌，点击查询查看停车记录、月结账单和月卡。选中的仿真运行时，回访车牌列表会自动刷新。 |
| **现场仿真** | 配置、启动或继续仿真，查看在场车辆、入口队列和结算记录。选中在场车辆后，点击 **查看路线** 查看从入口到分配车位的路线。 |

界面默认使用英语和深色主题。系统主题可读取 Windows 的应用主题，读取不到时使用深色。外观设置保存在 `~/.smart-parking/appearance.properties`。

## 仿真配置

| 文件 | 用途 |
| --- | --- |
| [simulation.properties](src/main/resources/simulation.properties) | 选择场景和倍速。`timeScale=3600` 的目标速度是现实 1 秒对应仿真 1 小时。 |
| [traffic/full-capacity.properties](src/main/resources/traffic/full-capacity.properties) 和 [traffic/full-capacity.json](src/main/resources/traffic/full-capacity.json) | 七天场景，配置随机种子 `42`、车辆类型、车流高峰和回访，车流量按布局容量缩放。 |
| [traffic/short.properties](src/main/resources/traffic/short.properties) | 包含五次到访的短演示场景。 |
| [data/parking-pricing.json](src/main/resources/data/parking-pricing.json) | 配置按停留时长计价、用户折扣、月结规则和罚款。 |

默认 12,000 个车位的布局会在七个仿真日安排 **40,000 次到访**。来车窗口结束后，排队和已进场的车辆会继续完成停车流程。高峰期的实际运行速度受数据库吞吐量影响。

点击 **开始仿真** 旁的 **仿真配置**，可调整下一轮的倍速、车次、到达频率、同时在场上限、目标分区比例、停车时长和异常比例。点击 **恢复文件默认值** 可恢复场景文件的参数。继续上次仿真时使用该轮保存的配置。

## 系统架构

项目使用 **Java 25**、**Swing/AWT 和 Java2D**、**MySQL 与 JDBC**、处理 JSON 的 **Jackson**、构建工具 **Maven**、测试工具 **JUnit 5 与 Surefire**，以及用于本地部署数据库的 **Docker Compose**。

代码遵循单一职责原则，按界面、事件调度、物理设备模拟、业务规则和数据访问划分职责。分配、占用监控、计费和错停处置分别由专门的服务处理。设备和存储通过接口接入，体现依赖倒置。模拟设备实现 `GateBarrier` 和 `SpaceDevice` 等接口，同一套业务规则在测试中使用内存存储，在桌面程序中使用 MySQL。

[ParkingSql.java](src/main/java/tiei/ajp/project/repository/ParkingSql.java) 用自定义 `@Select`、`@Insert`、`@Update` 和 `@Param` 注解声明 SQL。[Jdbc.java](src/main/java/tiei/ajp/project/utils/Jdbc.java) 负责创建仓储代理、绑定预编译语句参数、映射查询结果，并统一处理事务和有序批量写入。

### Java 包说明

以下代码均位于 `src/main/java/tiei/ajp/project`。

| 包 | 职责 |
| --- | --- |
| `tiei.ajp.project` | 桌面应用入口 `Main.java`。 |
| `application` | 应用用例、仿真轮次管理、统计查询和 DTO 转换。 |
| `device` | 道闸与车位设备接口、设备事件和告警、设备控制器。 |
| `dto` | 应用层输入和输出对象。 |
| `model` | 布局、停车请求、停车记录、用户、费用和巡逻事件等领域对象。 |
| `repository` | 存储接口、注解式 SQL，以及停车、仿真和统计的 MySQL 实现。 |
| `service` | 车位分配、入场排队、占用率预警与限流、安保处置、计费和账单。 |
| `simulation` | 仿真时钟、场景解析、事件调度、模拟设备和异步数据库写入。 |
| `ui` | Swing 大屏、交互地图、对话框、历史统计、资金统计和外观设置。 |
| `utils` | JDBC 注解与代理、布局和费率加载、分配配置辅助代码。 |

[资源目录](src/main/resources) 保存初始化 SQL、布局、费率、仿真场景、语言包和主题配色。

## 中断恢复

仿真运行时，业务数据、事件完成状态和最新进度在同一个 MySQL 事务中提交。每当累计完成的事件数跨过一个 100 的倍数，系统还会向 `simulation_checkpoints` 写入一份进度快照。

JVM 意外中断后，重新启动程序，选择 **现场仿真 → 继续上次仿真**。系统从 MySQL 重建未完成的停车记录、车位和设备状态、来车队列、告警和账单，并从最后提交的批次继续执行原轮次的待处理事件。[恢复集成测试](src/test/java/tiei/ajp/project/ui/MySqlTrafficRecoveryTest.java) 会强制结束 JVM，再验证重启后原轮次能够跑完。

## 软件测试

在仓库根目录运行完整测试前，确保 MySQL 监听 `127.0.0.1:3306`。集成测试使用测试资源中的管理员密码创建、初始化和清理临时测试库。也可以通过 `PARKING_TEST_DB_PASSWORD` 覆盖测试密码。 [数据库测试配置](src/test/resources/database-test.properties)

~~~sh
mvn test
~~~

只跑仿真、停车业务和总览界面的部分内存测试时，可以直接运行以下命令。

~~~sh
mvn "-Dtest=TrafficSimulationTest,ParkingFlowTest,ParkingSettlementFlowTest,OverviewTest" test
~~~

以下命令分别用于运行 MySQL 集成测试，以及单独执行 40,000 车次的完整崩溃恢复测试。

~~~sh
mvn "-Dtest=MySqlTrafficRecoveryTest" test
mvn "-Dtest=MySqlTrafficRecoveryTest#resumesSameRunAfterJvmIsKilled" "-Dparking.test.full=true" test
~~~

## 许可证

[MIT](LICENSE)

## 第 1 组 · 小组成员

| 姓名 | 学号 |
| --- | --- |
| Lin Xiaoyi | 2026248015 |
| Ren Zongxuan | 2026248027 |
| Tang Chuanyue | 2026248068 |
