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
        @startuml class-diagram
        skinparam monochrome true
        skinparam shadowing false
        skinparam defaultFontName "Microsoft YaHei"
        skinparam defaultFontSize 13
        skinparam dpi 180
        hide circle
        hide empty members

        title 图 3.2  股票交易模拟系统类图（10 个类 / 3 个包）

        package "model 领域模型层" {
          class Order {
            - id : long
            - ownerId : String
            - symbol : String
            - side : Side
            - type : OrderType
            - price : BigDecimal
            - quantity : int
            - sequence : long
            - filledQuantity : int
            - status : OrderStatus
            + getRemaining() : int
            + isFilled() : boolean
            + fill(tradedQuantity : int) : void
          }

          class Trade {
            - sequence : long
            - symbol : String
            - buyOrderId : long
            - sellOrderId : long
            - buyerId : String
            - sellerId : String
            - price : BigDecimal
            - quantity : int
            + amount() : BigDecimal
          }

          class Account {
            - ownerId : String
            - initialBalance : BigDecimal
            - cash : BigDecimal
            - positions : Map
            + deposit(amount : BigDecimal) : void
            + withdraw(amount : BigDecimal) : void
            + addPosition(symbol : String, qty : int) : void
            + reducePosition(symbol : String, qty : int) : void
            + totalEquity(lastPrices : Map) : BigDecimal
            + returnRate(lastPrices : Map) : BigDecimal
          }

          enum Side {
            BUY
            SELL
            + opposite() : Side
          }

          enum OrderType {
            LIMIT
            MARKET
          }

          enum OrderStatus {
            NEW
            PARTIALLY_FILLED
            FILLED
          }
        }

        package "engine 撮合引擎层" {
          class MatchingEngine {
            - books : Map
            - accounts : Map
            - tradeLog : List
            - nextOrderId : long
            - nextSequence : long
            + registerAccount(account : Account) : void
            + submitOrder(ownerId, symbol, side, type, price, qty) : SubmitResult
            + getBook(symbol : String) : OrderBook
            + getTradeLog() : List
            - checkFunds(account : Account, order : Order) : void
            - canMatch(incoming : Order, resting : Order) : boolean
            - settle(buyer, seller, symbol, price, qty) : void
          }

          class OrderBook {
            - symbol : String
            - bids : TreeMap
            - asks : TreeMap
            + add(order : Order) : void
            + remove(order : Order) : void
            + peekBest(side : Side) : Order
            + bestPrice(side : Side) : BigDecimal
            + depthAsText(levels : int) : String
          }

          class SubmitResult {
            - order : Order
            - trades : List
            + getOrder() : Order
            + getTrades() : List
            + hasTrades() : boolean
          }
        }

        package "util 工具层" {
          class Money {
            + {static} fmt(value : BigDecimal) : String
            + {static} qty(value : long) : String
          }

          class Config {
            + {static} stockSymbols() : List
            + {static} initialPrice(symbol : String) : BigDecimal
            + {static} humanCount() : int
            + {static} aiCount() : int
          }
        }

        class "MarketSimulation（演示入口）" as MarketSimulation {
          + {static} main(args : String[]) : void
        }

        MarketSimulation ..> MatchingEngine : 构造并驱动

        MatchingEngine "1" *-- "1..*" OrderBook : 每只股票一本
        MatchingEngine "1" o-- "0..*" Account : 注册账户
        MatchingEngine ..> SubmitResult : 返回回执

        OrderBook "1" o-- "0..*" Order : 未成交挂单
        SubmitResult "1" o-- "0..*" Trade : 本次新增成交
        SubmitResult --> "1" Order : 被撮合的订单

        Order --> Side
        Order --> OrderType
        Order --> OrderStatus

        note bottom of OrderBook
          bids 按价格降序、asks 升序，
          用 TreeMap 实现价格优先；
          同价位用 ArrayDeque 实现时间优先
        end note

        note bottom of MatchingEngine
          submitOrder 声明为 synchronized，
          保证同一时刻只有一张订单修改订单簿。
          内部还持有 tradeLog，记录全部成交
        end note
        @enduml
        """;

    // 图 2：UML 时序图
    private static final String SEQUENCE_DIAGRAM = """
        @startuml sequence-submit-order
        skinparam monochrome true
        skinparam shadowing false
        skinparam defaultFontName "Microsoft YaHei"
        skinparam defaultFontSize 14
        skinparam dpi 190
        skinparam sequenceMessageAlign center
        autonumber
        hide footbox

        title 图 3.1  限价买单的撮合时序（MatchingEngine.submitOrder）

        actor "调用方\\nMarketSimulation / 智能体" as Caller
        participant "engine\\nMatchingEngine" as Engine
        participant "book\\nOrderBook" as Book
        participant "buyer\\nAccount" as Buyer
        participant "seller\\nAccount" as Seller

        Caller -> Engine : submitOrder(ownerId, "AAPL", BUY, LIMIT, 176.20, 260)
        activate Engine
        note right of Engine
          synchronized：同一时刻只允许一张订单
          修改订单簿，序号与到达顺序严格一致
        end note

        Engine -> Engine : accounts.get(ownerId) / books.get("AAPL")
        note right of Engine
          账户或股票代码不存在
          → 抛 IllegalArgumentException
        end note

        Engine -> Engine : (1) checkFunds(account, incoming)
        note right of Engine
          买：现金 ≥ 限价 × 数量；卖：持仓 ≥ 数量
          不足 → 抛 IllegalStateException，不进撮合
        end note

        loop 剩余数量还大于 0
          Engine -> Book : peekBest(opposite)
          Book --> Engine : resting（对侧最优单）

          break 对侧为空，或 canMatch 返回 false
            Engine -> Engine : 停止撮合
          end

          Engine -> Engine : canMatch：买价 ≥ 卖价
          note right of Engine
            用 compareTo 比较 BigDecimal，
            不能用 ==（比的是引用地址）
          end note

          Engine -> Engine : dealPrice = resting.getPrice()
          note right of Engine
            成交价取「被动方」（先挂单方）的报价：
            176.20 的买单，以卖一 175.50 成交
          end note

          Engine -> Buyer : withdraw(dealPrice × qty)
          Engine -> Seller : deposit(dealPrice × qty)
          Engine -> Buyer : addPosition("AAPL", qty)
          Engine -> Seller : reducePosition("AAPL", qty)
          note over Buyer, Seller
            settle()：钱与券在同一循环内同时划转
          end note

          Engine -> Engine : incoming.fill(qty) / resting.fill(qty)

          alt resting 已全部成交
            Engine -> Book : remove(resting)
          end
        end

        opt 仍有剩余，且是限价单
          Engine -> Book : add(incoming)
          note right of Book
            挂入己方队列：TreeMap 定价格，
            ArrayDeque 定时间
          end note
        end

        note right of Engine
          行情广播：当前阶段留空，
          先用返回值让调用方读取
        end note

        Engine --> Caller : SubmitResult(incoming, trades)
        deactivate Engine
        @enduml
        """;

    // 运行入口：把上面两张图渲染成 PNG，存到「桌面 / JAVA作业」
    public static void main(String[] args) throws IOException {
        System.setProperty("java.awt.headless", "true");   // 没有图形界面时也能画图
        System.setOut(new PrintStream(System.out, true, StandardCharsets.UTF_8));   // 防止中文路径乱码

        Path out = Paths.get(System.getProperty("user.home"), "Desktop", "JAVA作业");
        Files.createDirectories(out);                       // 文件夹不存在就创建

        render(CLASS_DIAGRAM, out.resolve("UML图.png"));
        render(SEQUENCE_DIAGRAM, out.resolve("时序图.png"));

        System.out.println("两张图已生成：" + out.toAbsolutePath());
    }

    // 把一段 PlantUML 文字渲染成 PNG 文件
    private static void render(String puml, Path output) throws IOException {
        SourceStringReader reader = new SourceStringReader(puml);
        try (OutputStream os = Files.newOutputStream(output)) {
            reader.outputImage(os, new FileFormatOption(FileFormat.PNG));
        }
    }
}

