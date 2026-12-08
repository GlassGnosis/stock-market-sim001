package com.stockmarket.tools;

import net.sourceforge.plantuml.FileFormat;
import net.sourceforge.plantuml.FileFormatOption;
import net.sourceforge.plantuml.SourceStringReader;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 UML图和时序图
 */
public class DiagramGenerator {

    // 图 1：UML 类图
    private static final String CLASS_DIAGRAM = """
@startuml
skinparam monochrome true
skinparam shadowing false
skinparam defaultFontName "Microsoft YaHei"
skinparam classFontSize 12
skinparam classAttributeFontSize 11
skinparam nodesep 20
skinparam ranksep 28
hide empty members
hide circle

title 图 3.2  类图（表示层 / 业务层 / 智能体 / 数据层）

package "表示层 presentation" as P {
  class ConsoleView {
    - engine : MatchingEngine
    - tracker : PerformanceTracker
    - recorder : HistoryRecorder
    + run() : void
  }
  class MarketSimulation {
    + main(args) : void
  }
  class SimpleDemo {
    + main(args) : void
  }
  class AgentDemo {
    + main(args) : void
  }
  class SimulationSetup {
    + engine : MatchingEngine
    + runner : AgentRunner
  }
  package "图形界面 gui" as G {
    class GuiLauncher
    class StockMarketApp
    class DepthBoard
    class OrderDialog
  }
}

package "业务层 business" as B {
  class MatchingEngine {
    - router : OrderRouter
    - accountManager : AccountManager
    - marketData : MarketDataPublisher
    - liveOrders : Map
    + submitOrder(...) : SubmitResult
    + cancelOrder(id) : Order
    - checkFunds(...) : void
    - reserve(acc, order) : void
    - canMatch(a, b) : boolean
    - settle(...) : void
  }
  class OrderRouter {
    - books : Map
    + require(symbol) : OrderBook
  }
  class OrderBook {
    - bids : TreeMap
    - asks : TreeMap
    + add(o) : void
    + remove(o) : void
    + peekBest(side) : Order
  }
  class AccountManager {
    - accounts : Map
    + register(a) : void
    + require(id) : Account
  }
  class MarketDataPublisher {
    - lastPrices : Map
    + publish(e) : void
    + subscribe(l) : void
  }
  class PerformanceTracker {
    + onTrade(t) : void
    + winRate(id) : BigDecimal
    + maxDrawdownRate(id) : BigDecimal
  }

  package "领域模型 business.model" as M {
    class Order {
      - id : long
      - price : BigDecimal
      - quantity : int
      - filledQuantity : int
      - status : OrderStatus
      + fill(q) : void
      + cancel() : void
      + getRemaining() : int
      + toCsvRow() : String
    }
    class Trade {
      - price : BigDecimal
      - quantity : int
      + amount() : BigDecimal
      + toCsvRow() : String
    }
    class Account {
      - cash : BigDecimal
      - frozenCash : BigDecimal
      - positions : Map
      - frozenPositions : Map
      + reserveCash(a) : void
      + releaseCash(a) : void
      + payFromFrozen(reserved, actual) : void
      + reserveShares(sym, q) : void
      + releaseShares(sym, q) : void
      + deliverFromFrozen(sym, q) : void
      + totalEquity(p) : BigDecimal
    }
    class SubmitResult {
      - order : Order
      - trades : List
      + getTrades() : List
    }
    enum Side {
      BUY
      SELL
    }
    enum OrderType {
      LIMIT
      MARKET
    }
    enum OrderStatus {
      NEW
      PARTIALLY_FILLED
      FILLED
      CANCELLED
    }
    class Money {
      + fmt(v) : String
    }
  }
}

package "智能体 agent" as A {
  interface TradingAgent {
    + id() : String
    + symbol() : String
    + decide() : AgentDecision
    + onMarketData(e) : void
  }
  abstract class AbstractRuleAgent {
    # priceHistory : List
    + decide() : AgentDecision
    # doDecide() : AgentDecision
    # average(n) : BigDecimal
  }
  class TrendFollowerAgent
  class MeanReversionAgent
  class MarketMakerAgent
  class NoiseTraderAgent
  class LlmTradingAgent {
    - client : LlmClient
    + parse(answer) : AgentDecision
  }
  interface LlmClient {
    + chat(prompt) : String
  }
  class AgentRunner {
    - threads : List
    + start() : void
    + stop() : void
    + actOnce(a) : LogEntry
  }
}

package "数据层 data" as D {
  class IOManager {
    - outputDir : Path
    + appendLine(f, line) : void
    + writeLines(f, lines) : void
  }
  class HistoryRecorder {
    - io : IOManager
    - lines : List
    + record(csvLine) : void
  }
  class Config {
    + stockSymbols() : List
    + initialPrice(s) : BigDecimal
  }
}

ConsoleView ..> MatchingEngine : 下单
ConsoleView ..> HistoryRecorder : 落盘

MatchingEngine *-- OrderRouter
MatchingEngine *-- AccountManager
MatchingEngine o-- MarketDataPublisher
MatchingEngine ..> SubmitResult : 返回
OrderRouter "1" *-- "1..*" OrderBook : 每只股票一本
OrderBook o-- Order : 未成交挂单
AccountManager o-- Account
SubmitResult o-- Trade : 本次成交
HistoryRecorder *-- IOManager
PerformanceTracker ..> Account : 算权益

AbstractRuleAgent ..|> TradingAgent
TrendFollowerAgent --|> AbstractRuleAgent
MeanReversionAgent --|> AbstractRuleAgent
MarketMakerAgent --|> AbstractRuleAgent
NoiseTraderAgent --|> AbstractRuleAgent
LlmTradingAgent --|> AbstractRuleAgent
LlmTradingAgent ..> LlmClient
AgentRunner o-- "1..*" TradingAgent : 每个一条线程
AgentRunner ..> MatchingEngine : 下单
TradingAgent ..> MarketDataPublisher : 订阅行情
SimulationSetup ..> MatchingEngine
SimulationSetup ..> AgentRunner
StockMarketApp ..> SimulationSetup
StockMarketApp ..> DepthBoard

' 仅用于控制布局：让数据层排在业务层下方（没有语义）
B -[hidden]down-> D

note bottom of Config
  数据层不引用任何业务类
  只收发 String 与 Path
end note

note bottom of TradingAgent
  智能体不是第四层，
  它是业务层的调用者：
  订阅行情、做决策、下单
end note
@enduml
""";

    // 图 2：UML 时序图
    private static final String SEQUENCE_DIAGRAM = """
@startuml
skinparam monochrome true
skinparam shadowing false
skinparam defaultFontName "Microsoft YaHei"
skinparam sequenceMessageAlign left
skinparam maxMessageSize 110
autonumber

title 图 3.4  一次限价下单在三层之间的调用序列

box "表示层"
participant "ConsoleView" as UI
end box

box "业务层"
participant "MatchingEngine" as ENG
participant "OrderRouter" as RT
participant "OrderBook" as BOOK
participant "AccountManager" as AM
participant "buyer" as BUY
participant "seller" as SELL
participant "MarketDataPublisher" as PUB
end box

box "数据层"
participant "HistoryRecorder" as REC
end box

UI -> ENG : submitOrder(...)
activate ENG

ENG -> RT : require(symbol)
RT --> ENG : book
ENG -> AM : require(ownerId)
AM --> ENG : account
ENG -> ENG : checkFunds(...)
ENG -> BUY : reserve 冻结资金或持仓
note right of ENG : 买单冻结 限价x数量；卖单冻结股数，撤单才解冻

loop remaining > 0
  ENG -> BOOK : peekBest(opposite)
  BOOK --> ENG : resting
  break 对侧为空，或价格不满足
    ENG -> ENG : 跳出循环
  end
  ENG -> AM : find(resting.owner)
  AM --> ENG : counterparty
  note right of ENG : 成交价取 resting.getPrice()，即被动方报价
  ENG -> BUY : payFromFrozen(reserved, amount)
  ENG -> SELL : deliverFromFrozen(...)
  ENG -> SELL : deposit(amount)
  ENG -> BUY : addPosition(...)
  opt resting 已全部成交
    ENG -> BOOK : remove(resting)
  end
  ENG -> PUB : publish(event)
end

opt 仍有剩余，且是限价单
  ENG -> BOOK : add(incoming)
end

note over ENG : 撤单走另一条路径：remove(order) 后解冻，状态置 CANCELLED

ENG --> UI : SubmitResult
deactivate ENG

UI -> REC : record(csvRow)
@enduml
""";

    // 图 3：多智能体并发下单
    private static final String AGENT_SEQUENCE = """
@startuml
skinparam monochrome true
skinparam shadowing false
skinparam defaultFontName "Microsoft YaHei"
skinparam sequenceMessageAlign left
autonumber

title 图 3.5  三个智能体并发下单：想是并行的，成交是排队的

box "调度"
participant "AgentRunner" as RUN
end box

box "智能体线程"
participant "趋势线程" as T1
participant "均值线程" as T2
participant "做市线程" as T3
end box

box "业务层"
participant "MatchingEngine" as ENG
participant "OrderBook" as BOOK
participant "Account" as ACC
participant "MarketDataPublisher" as PUB
end box

RUN -> T1 : 启动，每 2 秒一轮
RUN -> T2 : 启动，每 2 秒一轮
RUN -> T3 : 启动，每 2 秒一轮

T1 -> ENG : submitOrder(BUY ...)
activate ENG
T2 -> ENG : submitOrder(SELL ...)
note right of ENG : 方法是 synchronized，\\n同一时刻只有一个线程能进来
T3 -> ENG : submitOrder(BUY ...)
note right of ENG : 另外两个在锁上排队\\n所以「想」是并行的，「成交」是串行的

ENG -> ACC : reserveCash 或 reserveShares
ENG -> BOOK : peekBestExcluding(对侧, 自己)
BOOK --> ENG : 对手单
note right of BOOK : 跳过同账户的单，防止左手倒右手
ENG -> ACC : payFromFrozen / deliverFromFrozen
ENG -> BOOK : remove(吃完的那张)
ENG -> PUB : publish(最新价)
deactivate ENG

PUB -> T1 : onMarketData
PUB -> T2 : onMarketData
PUB -> T3 : onMarketData
note over T1, T3 : 各自更新价格历史，下一轮决策用
@enduml
""";

    // 运行入口：把上面几张图渲染成 PNG
    public static void main(String[] args) throws IOException {
        System.setProperty("java.awt.headless", "true");   // 没有图形界面时也能画图
        System.setOut(new PrintStream(System.out, true, StandardCharsets.UTF_8));   // 防止中文路径乱码

        // 默认存到仓库自己的 docs/uml，图跟着代码走，clone 下来就能重新生成；
        // 想放到别处就在命令行传一个目录：java ... DiagramGenerator D:\out
        Path out = args.length > 0 ? Paths.get(args[0]) : Paths.get("docs", "uml");
        Files.createDirectories(out);                       // 文件夹不存在就创建

        render(CLASS_DIAGRAM, out.resolve("UML图.png"));
        render(SEQUENCE_DIAGRAM, out.resolve("时序图.png"));
        render(AGENT_SEQUENCE, out.resolve("智能体时序图.png"));

        System.out.println("三张图已生成：" + out.toAbsolutePath());
    }

    // 把一段 PlantUML 文字渲染成 PNG 文件
    private static void render(String puml, Path output) throws IOException {
        SourceStringReader reader = new SourceStringReader(puml);
        try (OutputStream os = Files.newOutputStream(output)) {
            reader.outputImage(os, new FileFormatOption(FileFormat.PNG));
        }
    }
}

