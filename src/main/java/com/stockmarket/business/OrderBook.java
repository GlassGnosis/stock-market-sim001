package com.stockmarket.business;

import com.stockmarket.business.model.DepthLevel;
import com.stockmarket.business.model.Order;
import com.stockmarket.business.model.Side;
import com.stockmarket.business.model.Money;

import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 订单簿（OrderBook）—— 一只股票的「买卖意向登记表」。
 *
 * <p>作业 4.1 要求：
 * <ul>
 *   <li><b>买盘（Bids）</b>：价格由高到低，价格相同则先挂单者优先；</li>
 *   <li><b>卖盘（Asks）</b>：价格由低到高，价格相同则先挂单者优先。</li>
 * </ul>
 *
 * <p><b>数据结构为什么这么选？</b>
 * <pre>
 *   TreeMap&lt;价格, 该价位的订单队列&gt;
 *     - TreeMap 是「有序」的 Map，会自动按价格排好序：
 *         买盘用 Comparator.reverseOrder() 变成「从高到低」；
 *         卖盘用默认顺序，就是「从低到高」。
 *     - 每个价格档位挂一个 ArrayDeque（双端队列），新来的订单加到队尾。
 *       队列是「先进先出」的，正好天然实现了「同价时先挂单者优先（时间优先）」。
 * </pre>
 *
 * <p>这样，{@code firstEntry()} 拿到的就是「最优价档」，
 * 该档位队列的 {@code peekFirst()} 就是「最优价的、挂得最早的」订单——
 * 也就是撮合引擎要找的那个对手方。整个查找是 O(log n)，不需要遍历全部订单。
 *
 * <p>每只股票有<b>独立</b>的一个 OrderBook，互不干扰（评分表：多股票独立订单簿 10 分）。
 */
public class OrderBook {

    /** 股票代码 */
    private final String symbol;

    /** 买盘：价格从高到低（用 reverseOrder 把自然顺序反过来） */
    private final TreeMap<BigDecimal, ArrayDeque<Order>> bids =
            new TreeMap<>(Comparator.reverseOrder());

    /** 卖盘：价格从低到高（自然顺序） */
    private final TreeMap<BigDecimal, ArrayDeque<Order>> asks = new TreeMap<>();

    public OrderBook(String symbol) {
        this.symbol = symbol;
    }

    public String getSymbol() {
        return symbol;
    }

    /** 根据方向取出对应的那一侧（买盘或卖盘） */
    private TreeMap<BigDecimal, ArrayDeque<Order>> bookOf(Side side) {
        return side == Side.BUY ? bids : asks;
    }

    /**
     * 把订单挂进订单簿（只对未成交的剩余部分调用）。
     * 相同价格的订单依次排在队尾，实现「时间优先」。
     *
     * @param order 要挂进来的订单，按价格归入对应档位
     */
    public void add(Order order) {
        TreeMap<BigDecimal, ArrayDeque<Order>> book = bookOf(order.getSide());
        book.computeIfAbsent(order.getPrice(), price -> new ArrayDeque<>()).addLast(order);
    }

    /**
     * 从订单簿中移除订单（完全成交或被撤销时调用）。
     * 如果该价位已经没有任何订单，就把整个价位档删掉。
     *
     * @param order 要摘掉的订单；档位删空时该价位一并移除
     */
    public void remove(Order order) {
        TreeMap<BigDecimal, ArrayDeque<Order>> book = bookOf(order.getSide());
        ArrayDeque<Order> queue = book.get(order.getPrice());
        if (queue == null) {
            return;
        }
        queue.remove(order); // 依赖 Order.equals（按订单编号比较）
        if (queue.isEmpty()) {
            book.remove(order.getPrice());
        }
    }

    /**
     * 查看某一侧的「最优订单」（队首）：
     * 买盘返回出价最高的、挂得最早的那张买单；
     * 卖盘返回要价最低的、挂得最早的那张卖单。
     *
     * @param side 看买盘还是卖盘
     * @return 该侧没有订单时返回 null
     */
    public Order peekBest(Side side) {
        Map.Entry<BigDecimal, ArrayDeque<Order>> entry = bookOf(side).firstEntry();
        return entry == null ? null : entry.getValue().peekFirst();
    }

    /**
     * 某一侧的最优价格。
     *
     * @param side 看买盘还是卖盘
     * @return 该侧为空时返回 null
     */
    public BigDecimal bestPrice(Side side) {
        return bookOf(side).isEmpty() ? null : bookOf(side).firstKey();
    }

    /**
     * 某一侧的总挂单量，即该侧所有档位剩余股数之和。
     *
     * @param side 统计买盘还是卖盘
     * @return 总股数，该侧为空时返回 0
     */
    public int totalQuantity(Side side) {
        int sum = 0;
        for (ArrayDeque<Order> queue : bookOf(side).values()) {
            for (Order order : queue) {
                sum += order.getRemaining();
            }
        }
        return sum;
    }

    /**
     * 取某一侧的「最优订单」，但跳过同一个账户挂的单。
     *
     * <p>用来防自成交：如果不跳过，一个账户挂的买单可能撞上自己挂的卖单，
     * 账面上多出一笔成交，实际上钱和股票都是自己的，纯属空转。
     * 真实交易所把这条叫「自成交防范（Self-Trade Prevention）」。
     *
     * <p>实现上是从最优档往后逐档找，碰到自己的单就略过——
     * 正常情况下第一个就命中，只有出现自成交时才会多走几步。
     *
     * @param side       哪一侧
     * @param ownerId    要排除的账户
     * @return 找不到返回 null
     */
    public Order peekBestExcluding(Side side, String ownerId) {
        for (Map.Entry<BigDecimal, ArrayDeque<Order>> entry : bookOf(side).entrySet()) {
            for (Order order : entry.getValue()) {
                if (ownerId == null || !ownerId.equals(order.getOwnerId())) {
                    return order;
                }
            }
        }
        return null;
    }

    /**
     * 取某一侧的前 N 档，按该侧自己的优先顺序（卖盘价低在前、买盘价高在前）。
     *
     * <p>界面画盘口用的就是这个。和 {@code depthAsText()} 的区别是：
     * 一个返回结构化的数据，一个返回给人看的字符串。
     *
     * @param side   取买盘还是卖盘
     * @param levels 最多取几档；小于等于 0 时返回空列表
     */
    public List<DepthLevel> depth(Side side, int levels) {
        List<DepthLevel> result = new ArrayList<>();
        if (levels <= 0) {
            return result;
        }
        int index = 0;
        for (Map.Entry<BigDecimal, ArrayDeque<Order>> entry : bookOf(side).entrySet()) {
            if (index++ >= levels) {
                break;
            }
            int quantity = 0;
            for (Order order : entry.getValue()) {
                quantity += order.getRemaining();
            }
            result.add(new DepthLevel(entry.getKey(), quantity, entry.getValue().size()));
        }
        return result;
    }

    /** 买卖价差（Spread）= 最优卖价 - 最优买价；任一侧为空返回 null */
    public BigDecimal spread() {
        BigDecimal bestBid = bestPrice(Side.BUY);
        BigDecimal bestAsk = bestPrice(Side.SELL);
        if (bestBid == null || bestAsk == null) {
            return null;
        }
        return bestAsk.subtract(bestBid);
    }

    /**
     * 生成「最优 N 档」的可读文本，作业要求界面显示最优 5 档买卖盘，
     * 这里先在命令行里用文字实现，后续 JavaFX 阶段直接复用这个思路。
     *
     * @param levels 打印前几档；小于等于 0 时返回空字符串
     * @return 每行一档的文本，卖盘从低到高、买盘从高到低
     */
    public String depthAsText(int levels) {
        StringBuilder sb = new StringBuilder();
        sb.append("  ").append(symbol).append(" 订单簿\n");

        sb.append("    卖盘（Asks，价低者优先）：");
        if (asks.isEmpty()) {
            sb.append("空\n");
        } else {
            sb.append('\n');
            appendLevels(sb, asks, levels);
        }

        sb.append("    买盘（Bids，价高者优先）：");
        if (bids.isEmpty()) {
            sb.append("空\n");
        } else {
            sb.append('\n');
            appendLevels(sb, bids, levels);
        }

        BigDecimal spread = spread();
        sb.append("    价差（Spread）：")
                .append(spread == null ? "无（单边）" : Money.fmt(spread))
                .append('\n');
        return sb.toString();
    }

    /** 打印某一侧的前 N 档 */
    private void appendLevels(StringBuilder sb, TreeMap<BigDecimal, ArrayDeque<Order>> book, int levels) {
        int index = 0;
        for (Map.Entry<BigDecimal, ArrayDeque<Order>> entry : book.entrySet()) {
            if (index++ >= levels) {
                break;
            }
            int quantity = 0;
            StringBuilder owners = new StringBuilder();
            for (Order order : entry.getValue()) {
                quantity += order.getRemaining();
                if (owners.length() > 0) {
                    owners.append(", ");
                }
                owners.append(order.getOwnerId());
            }
            sb.append("        第").append(index).append("档  ")
                    .append(Money.fmt(entry.getKey()))
                    .append("  x  ").append(quantity).append(" 股")
                    .append("   下单人：").append(owners)
                    .append('\n');
        }
    }
}
