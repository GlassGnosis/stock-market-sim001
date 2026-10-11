public class HelloStock {

    public static void main(String[] args) {
        String symbol = "TSLA";     // 股票代码
        double price = 245.30;      // 价格
        int quantity = 200;// 数量

        System.out.println(symbol + " 最新价 " + price + " .共 " + quantity + " 股 ");
    }
}
