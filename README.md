# 多智能体股票交易模拟系统

Java 程序设计导论课程项目。用连续竞价撮合引擎模拟一个小型股票市场，多个 AI 交易员在各自的线程里同时下单，界面实时显示盘口、成交和排名。

## 现在能跑什么

| 能力 | 说明 |
|---|---|
| 撮合引擎 | 价格优先 + 时间优先；成交价取被动方；支持撤单 |
| 多只股票 | 每只股票一本独立订单簿，互不干扰 |
| 账户冻结 | 现金和持仓各分「可用 / 冻结」，挂单先冻，成交才扣，撤单解冻 |
| 数据落盘 | 收盘写 `trades.csv`、`orders.csv`、`accounts.csv`、`ranking.csv` |
| 图形界面 | JavaFX，五档盘口、成交明细、未完成委托、账户、排名、智能体状态，实时刷新 |
| 多智能体 | 趋势跟随、均值回归、做市商、随机交易，各跑一条线程 |
| 大模型接入 | 配了 API Key 就多一个「AI-大模型」交易员，没配就用规则策略 |

## 怎么跑

需要 JDK 17 或更高（编译用 `--release 17`）。图形界面依赖 `lib/javafx` 里的 JavaFX 17 运行库，项目里已经带好。

双击下面任意一个：

| 脚本 | 跑什么 |
|---|---|
| `run-gui.bat` | 图形界面（主要看这个） |
| `run-agent.bat` | 命令行多智能体演示，默认 30 秒 |
| `run-console.bat` | 完整控制台演示，十个小节 |
| `run-tests.bat` | 全部单元测试 |

也可以手动来：

```bat
build.bat
java -Dfile.encoding=UTF-8 --module-path lib\javafx --add-modules javafx.controls,javafx.swing -cp target\classes com.stockmarket.presentation.gui.GuiLauncher
```

统一入口是 `com.stockmarket.MarketSimulation`，第一个参数选模式：`gui` / `agent` / `demo`，不写就是完整控制台演示。

### 在 IDEA 里跑

项目是 Maven 结构，`pom.xml` 里已经声明了 JavaFX 依赖，IDEA 会自动下载。直接运行 `GuiLauncher` 的 `main` 即可——注意入口是 `GuiLauncher` 而不是 `StockMarketApp`，因为后者直接继承 `Application`，用 classpath 启动会报 "JavaFX runtime components are missing"。

## 目录结构

```
src/main/java/com/stockmarket
├── MarketSimulation.java          统一入口，按参数选模式
├── business/                      业务层：撮合与账户规则
│   ├── MatchingEngine.java        下单、撮合、撤单（synchronized）
│   ├── OrderBook.java             TreeMap<价格, ArrayDeque<订单>>
│   ├── OrderRouter.java           股票代码 -> 订单簿
│   ├── AccountManager.java        账户表
│   ├── MarketDataPublisher.java   成交后广播最新价
│   ├── PerformanceTracker.java    收益率、胜率、回撤、排名
│   └── model/                     Order / Trade / Account / ... 
├── agent/                         智能体
│   ├── TradingAgent.java          接口：看行情、做决策
│   ├── AbstractRuleAgent.java     公共部分：价格历史、均价、账户查询
│   ├── TrendFollowerAgent.java    趋势跟随
│   ├── MeanReversionAgent.java    均值回归
│   ├── MarketMakerAgent.java      做市商
│   ├── NoiseTraderAgent.java      随机交易（提供订单流）
│   ├── AgentRunner.java           每个智能体一条线程
│   └── llm/                       大模型接入（可选）
├── presentation/                  表示层
│   ├── ConsoleView.java           完整控制台演示
│   ├── SimpleDemo.java            一屏版的冻结/解冻示范
│   ├── AgentDemo.java             命令行多智能体演示
│   ├── SimulationSetup.java       搭一个能跑的市场（界面与命令行共用）
│   └── gui/                       JavaFX 界面
├── data/                          数据层：只收发字符串和路径
│   ├── Config.java                读 config.properties
│   ├── IOManager.java             读写文件
│   └── HistoryRecorder.java       攒成交流水
└── tools/DiagramGenerator.java    生成 UML 图
```

## 几个关键设计

**订单簿为什么是 TreeMap 套 ArrayDeque。**
外层 `TreeMap<BigDecimal, ArrayDeque<Order>>` 按价格排好，`firstEntry()` 直接拿到最优档；内层队列按时间排，`peekFirst()` 拿到该价位最早挂的单。价格优先和时间优先各由一个结构负责，代码里没有一行排序。

**成交价取被动方。**
先挂在订单簿里的一方定价。挂单是公开承诺，主动方只能接受。

**为什么要冻结。**
不冻结的话，一个十万的账户能连挂十张十万的买单，两张成交就穿仓。冻结把「能用的」和「押着的」分开，下单当场校验，错误提前暴露。

**自成交防范。**
撮合时跳过同一账户的对手单。否则做市商很容易左手卖给右手，账面多一笔成交，实际什么也没发生。

**多线程。**
每个智能体一条线程，`submitOrder` 和 `cancelOrder` 加锁。所以「想」是并行的，「成交」是串行的。界面刷新只取快照（`recentTrades`、`snapshot`），不直接遍历业务层的集合。

## 测试

```bat
run-tests.bat
```

44 条用例，覆盖撮合规则、账户冻结、订单生命周期、盘口快照、自成交防范、智能体决策、模型回复解析。

## 文档

**JavaDoc（API 文档）**：入口 `docs/javadoc/index.html`，用浏览器直接打开即可，八个包、42 个类都带中文说明。

重新生成有两条路，任选一条：

```bat
:: 方式一：装了 Maven 的话（pom 里已配好 maven-javadoc-plugin）
mvn javadoc:javadoc

:: 方式二：只需要 JDK，不依赖 Maven
javadoc -d docs/javadoc -encoding UTF-8 -charset UTF-8 -docencoding UTF-8 ^
        -Xdoclint:none -quiet -sourcepath src/main/java -subpackages com.stockmarket ^
        -cp "lib/javafx/*;docs/uml/tools/plantuml.jar"
```

第二条命令里 `lib/javafx/*` 是界面包需要的外部类，`docs/uml/tools/plantuml.jar` 只因为 `DiagramGenerator` 引用了它；少任何一个都会报「程序包不存在」。

**设计图**：`docs/uml/` 下有类图、下单时序图、智能体并发时序图三张 PNG，源码在 `DiagramGenerator` 里，改完代码后重新运行它即可刷新。

**系统设计文档**：`docs/系统设计文档.docx`（Word 版，正文加类清单附录共 27 页），`docs/系统设计文档.html` 是同一份的网页源文件。九章正文加一份类清单附录，覆盖架构分层、订单簿数据结构、撮合规则、资金流转、并发模型、智能体策略、配置持久化，以及第 9 章的「已知边界」——逐条写明哪些没做、为什么不做。

**个人实验报告**：`docs/个人实验报告.docx`，四个策略同场跑 12 轮、519 笔成交的横向对比，以及一个关于「市场在 40 秒后停止成交」的排查记录。原始数据由 `tools/experiment/ExperimentRunner.java` 产出。

## 里程碑进度

| # | 里程碑 | 周次 | 状态 |
|---|---|---|---|
| ① | 设计（UML、接口） | 1—5 | 完成 |
| ② | 核心引擎（撮合 + 测试） | 6—10 | 完成 |
| ③ | 账户与 I/O（冻结、CSV） | 11 | 完成 |
| ④ | 图形界面（JavaFX） | 12 | 完成 |
| ⑤ | AI 集成（多线程 + LLM） | 13—14 | 完成 |
| ⑥ | 最终演示 | 15—16 | 本仓库 |
