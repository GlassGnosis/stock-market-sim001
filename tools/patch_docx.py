# -*- coding: utf-8 -*-
"""把第一次汇报 docx 里「还没做」的过时说法同步成当前真实状态。"""
import copy
import docx

PATH = r"C:\Users\TX\Desktop\JAVA作业\第一次阶段性汇报.docx"

# (段落索引, 该段必须包含的关键词, 新文本（\n 表示段内换行）)
PATCHES = [
    (2, "老师好",
     "老师好，我汇报一下我的 java 作业的进展。UML 图、时序图、业务层的六个组件、"
     "数据层的落盘都做完了，测试从十项加到了二十四项。"),
    (6, "三层",
     "首先按照老师给的资料所说，这个系统从上到下分为三层，表示层，业务层和数据层。"
     "我目前完成的部分是整体设计、业务层六个组件，还有数据层的落盘。"),
    (15, "数据层",
     "数据层是 I/O 管理和成交记录，现在收盘会落四份 CSV：成交流水、订单状态、账户快照和排名。"),
    (50, "智能体",
     "目前由于还没有引入智能体，演示里的订单是我手写的。账户这块已经从基础记账扩到了"
     "可用/冻结双账本，挂单冻结、撤单解冻都做了。"),
    (52, "十项测试", "（二十四个测试和一个实际案例）"),
    (68, "10. 问",
     "10. 问：订单簿怎么保证价格优先、同价时间优先？\n"
     "答：买盘按价格从高到低、卖盘从低到高，同价按进入时间排队。具体结构是 "
     "TreeMap<BigDecimal, ArrayDeque<Order>>：TreeMap 自动按价格排序，买盘用反向比较器变成从高到低，"
     "卖盘用自然序从低到高，取最优价就是 firstEntry()；同一个价位挂一个 ArrayDeque，新单 addLast() 进队尾，"
     "撮合时 peekFirst() 取队首，所以同价先来先成交。"),
    (69, "11. 问",
     "11. 问：撤单做了吗？\n"
     "答：做了。cancelOrder(orderId) 的顺序是先从订单簿摘单、再解冻资金或持仓、最后把状态改成 CANCELLED，"
     "三步在同一把锁里，撤单和成交不会互相插队。撤单只退剩余部分，已经成交的钱和券不再退回。"),
    (73, "13. 问",
     "13. 问：挂单时冻结资金/股票了吗？挂单后还能再下卖单，会不会超卖？\n"
     "答：冻结了。账户拆成四个桶：可用现金、冻结现金、可用持仓、冻结持仓。下单先冻结，"
     "成交时从冻结里按成交价扣款，多冻的差价退回可用；撤单把剩余部分退回可用。"
     "所以同一笔钱挂不出第二张单，同一批股票也卖不了两次。有专门的测试覆盖这个。"),
    (74, "14. 问",
     "14. 问：手续费、印花税怎么考虑？\n"
     "答：当前按价格×数量做校验和记账，没有计手续费和印花税，这两项是扩展点，"
     "接口留在成交金额那一侧，加的话改 settle 一个方法就行。"),
    (84, "20. 问",
     "20. 问：成交记录落盘了吗？数据层做了什么？\n"
     "答：落盘了，收盘写四份 CSV：trades.csv 成交流水、orders.csv 每张委托的最终状态（含已撤销）、"
     "accounts.csv 账户快照、ranking.csv 排名。行是业务对象自己拼的（Trade.toCsvRow、Order.toCsvRow），"
     "数据层只收字符串，所以数据层不认识任何业务对象，业务层也没有依赖数据层。"),
    (85, "21. 问",
     "21. 问：绩效统计怎么算？最大回撤、胜率、排名？\n"
     "答：收益率用最新价估值，胜率按平仓盈亏的正负笔数算，最大回撤用权益峰值回落的差值算，排名按收益率降序。"
     "有个已知限制：目前只在收盘取一次权益快照，所以回撤是 0，要做到有意义得盘中每个 tick 取一次。"),
    (92, "26. 问",
     "26. 问：你这个系统离完整作业还差什么？\n"
     "答：表示层（JavaFX 界面）、智能体接入、市价单（bonus），还有并发压力测试。"
     "业务层的撮合、账户、绩效和数据层落盘都已经完成，剩下是外围接入。"),
]


def rewrite(paragraph, text):
    """清空段内所有 run，按原第一个 run 的字体格式重写（\n 变成段内换行）。"""
    rpr = None
    for run in paragraph.runs:
        if run._element.rPr is not None:
            rpr = copy.deepcopy(run._element.rPr)
            break
    for run in list(paragraph.runs):
        paragraph._element.remove(run._element)

    lines = text.split("\n")
    for idx, line in enumerate(lines):
        run = paragraph.add_run(line)
        if rpr is not None:
            run._element.insert(0, copy.deepcopy(rpr))
        if idx < len(lines) - 1:
            run.add_break()


def main():
    import sys

    out_path = sys.argv[1] if len(sys.argv) > 1 else PATH
    document = docx.Document(PATH)
    changed = 0
    for index, must_contain, new_text in PATCHES:
        paragraph = document.paragraphs[index]
        if must_contain not in paragraph.text:
            raise SystemExit("第 %d 段对不上，实际内容：%r" % (index, paragraph.text[:40]))
        if paragraph.text == new_text:
            continue
        rewrite(paragraph, new_text)
        changed += 1
    document.save(out_path)
    print("已修改 %d 段，保存到 %s" % (changed, out_path))


if __name__ == "__main__":
    main()
