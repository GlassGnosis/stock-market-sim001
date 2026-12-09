package experiment;

import com.stockmarket.agent.TradingAgent;
import com.stockmarket.business.model.Account;
import com.stockmarket.business.model.BookSnapshot;
import com.stockmarket.business.model.Order;
import com.stockmarket.business.model.Money;
import com.stockmarket.presentation.ConsoleView;
import com.stockmarket.presentation.SimulationSetup;

/**
 * 诊断工具：看市场停止成交之后，每个智能体卡在什么状态。
 *
 * <p>对应实验报告第 4.5 节。跑 50 秒，从第 30 秒起每秒打印一次：
 * 盘口买一/卖一、各账户的可用与冻结资金、持仓、挂单张数与股数、以及它自己的最后一句话。
 *
 * <p>它回答的是「为什么 40 秒之后一笔都不成交」——答案是挂单无限堆积、
 * 自成交防范跳过自己的单、订单簿没有持续撮合，三者叠在一起把市场锁死了。
 *
 * <p>用法：{@code java -cp "target/classes;target/experiment" experiment.Diag}
 */
public final class Diag {

    public static void main(String[] args) throws Exception {
        ConsoleView.forceUtf8Console();
        SimulationSetup setup = new SimulationSetup(1000);
        String symbol = setup.mainSymbol;
        setup.runner.start();

        for (int t = 1; t <= 50; t++) {
            Thread.sleep(1000);
            if (t < 30) {
                continue;
            }
            BookSnapshot book = setup.engine.snapshot(symbol, 1);
            System.out.println("======== t = " + t + "s   成交累计 " + setup.engine.getTradeCount()
                    + "  最新价 " + (book.lastPrice() == null ? "-" : Money.fmt(book.lastPrice())));
            System.out.println("  盘口 买一 " + (book.bestBid() == null ? "空" : Money.fmt(book.bestBid()))
                    + " / 卖一 " + (book.bestAsk() == null ? "空" : Money.fmt(book.bestAsk())));
            for (TradingAgent agent : setup.agents) {
                Account acc = setup.engine.getAccount(agent.id());
                long live = setup.engine.getLiveOrders().stream()
                        .filter(o -> o.getOwnerId().equals(agent.id())).count();
                long frozenShares = setup.engine.getLiveOrders().stream()
                        .filter(o -> o.getOwnerId().equals(agent.id()))
                        .mapToLong(Order::getRemaining).sum();
                System.out.printf("  %-8s 可用 %9s 冻结 %8.0f 持仓 %3d 挂单 %d 张(共%d股) | %s%n",
                        agent.id(), Money.fmt(acc.getCash()), acc.getFrozenCash(),
                        acc.getTotalPosition(symbol), live, frozenShares, agent.lastThought());
            }
        }
        setup.shutdown();
    }
}
