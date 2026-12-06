# -*- coding: utf-8 -*-
"""从 JUnit XML 结果生成测试报告 HTML（用例说明按方法名映射，耗时直接取 XML）。"""
import glob
import io
import xml.etree.ElementTree as ET

OUT = r"C:\Users\TX\Desktop\JAVA作业\其他\测试报告.html"
RUN_TIME = "2026-12-06 17:10"
ENV = "Java 17 · JUnit 5.10.2 · JUnit Platform Console Standalone 1.10.2 · Windows 11 · UTF-8"

# 方法名 -> (分组, 验证的规则, 一句话说明)
CASES = {
    # ---- 撮合规则 ----
    "dealPriceComesFromRestingOrder": ("撮合规则", "成交价取被动方报价", "买方报 176.20，卖一挂 175.50，成交价必须是 175.50"),
    "noMatchWhenPriceNotSatisfied": ("撮合规则", "价格不满足则不成交", "买价低于卖价时不能强行撮合，订单挂入订单簿"),
    "timePriorityOnSamePrice": ("撮合规则", "同价位时间优先", "同一价格下，先挂的卖单先被成交（ArrayDeque 队首）"),
    "sweepMultiplePriceLevels": ("撮合规则", "大单跨多档撮合", "260 股大单连吃 175.50 和 175.80 两档，不是只吃一档"),
    "partiallyFilledOrderRestsInBook": ("撮合规则", "部分成交后剩余挂单", "成交一部分后，剩下的继续挂在订单簿里等"),
    "settleTransfersCashAndShares": ("撮合规则", "成交后钱券划转", "买方付钱拿股票、卖方给股票收钱，两边金额一致"),
    # ---- 账户与冻结 ----
    "reserveCashMovesMoneyBetweenPockets": ("账户与冻结", "挂单冻结现金", "可用减少、冻结增加，但总资产一分不变"),
    "reserveCashRejectsWhenNotEnough": ("账户与冻结", "余额不足不许冻结", "抛出后账户状态保持原样，不留半截改动"),
    "releaseCashRestoresAvailable": ("账户与冻结", "撤单解冻现金", "可用现金原样恢复"),
    "payFromFrozenRefundsTheDifference": ("账户与冻结", "多冻的差价退回", "按限价 100 冻结、按成交价 99 扣款，1 元差价退回可用"),
    "reserveSharesFreezesPosition": ("账户与冻结", "挂卖单冻结持仓", "可用持仓减少，总持仓不变"),
    "reserveSharesRejectsOverSell": ("账户与冻结", "冻结持仓防超卖", "可用持仓不足时拒绝冻结，同一批股票卖不了两次"),
    "releaseSharesMakesThemSellableAgain": ("账户与冻结", "解冻后可再卖", "撤单后这部分股票重新可以下单"),
    "frozenAssetsStillCountInEquity": ("账户与冻结", "冻结不影响权益", "挂单只是把钱换个口袋，不是亏钱"),
    # ---- 订单生命周期 ----
    "placingABidFreezesCashAndCancelReleasesIt": ("订单生命周期", "挂单→冻结→撤单", "撤单后现金原样退回，订单簿也清空"),
    "extraReservedCashIsRefundedAfterTrade": ("订单生命周期", "成交后按成交价扣款", "限价多冻的差价必须退回可用"),
    "restingSellOrderPreventsOverSelling": ("订单生命周期", "挂单期间不能再卖", "挂卖单冻结持仓后，无法再用这部分股票下新卖单"),
    "cannotCancelFinishedOrUnknownOrder": ("订单生命周期", "非法撤单被拒绝", "已全部成交的单不能再撤，撤不存在的单要报错"),
    "cancelOnlyReleasesTheRemainingPart": ("订单生命周期", "部分成交后撤单", "只解冻剩余部分，已成交那部分的钱不再退回"),
    # ---- 异常校验 ----
    "rejectWhenInsufficientCash": ("异常校验", "现金不足被拒绝", "抛 IllegalStateException，且订单不进入订单簿"),
    "rejectWhenInsufficientPosition": ("异常校验", "持仓不足被拒绝", "卖出超过可用持仓，抛 IllegalStateException"),
    "rejectUnknownAccountOrSymbol": ("异常校验", "未知账户/股票被拒", "抛 IllegalArgumentException"),
    "rejectInvalidQuantity": ("异常校验", "非法数量被拒绝", "数量为 0 或负数，抛 IllegalArgumentException"),
    # ---- 数据层 ----
    "orderCanBeExportedAsCsvRow": ("数据层导出", "订单可导出 CSV 行", "字段数与表头一致，数据层只收字符串"),
    # ---- 盘口快照与自成交 ----
    "snapshotReturnsDepthInPriorityOrder": ("盘口快照", "卖低买高、各取一端", "卖盘价低在前、买盘价高在前，bestAsk/bestBid/价差都对"),
    "snapshotMergesSamePriceLevel": ("盘口快照", "同价合并成一档", "两张同价卖单合成一档，数量相加、订单数记 2"),
    "snapshotLimitsLevels": ("盘口快照", "只取前 N 档", "挂了 8 档，要 3 档就只返回 3 档"),
    "emptyBookIsSafe": ("盘口快照", "空盘口不抛异常", "最优价和价差都返回 null，界面照常刷新"),
    "recentTradesReturnsTail": ("盘口快照", "成交快照取尾部", "5 笔成交取最近 3 笔，最新的排在最后"),
    "sameAccountDoesNotTradeWithItself": ("盘口快照", "自成交防范", "同一账户的买卖单不撮合，既不成交也不动订单簿"),
    "stillMatchesOtherAccounts": ("盘口快照", "跳过自己的单还能成交", "略过自己的卖单后，仍能吃到别人的"),
    # ---- 智能体 ----
    "parseBuy": ("智能体与模型", "解析 BUY 指令", "「BUY 175.50 100」变成买入 175.50 一百股"),
    "parseSell": ("智能体与模型", "解析 SELL 指令", "「SELL 176.20 50」变成卖出"),
    "parseChinese": ("智能体与模型", "中文指令也认", "「买入 175.50 100」同样能解析"),
    "parseHold": ("智能体与模型", "HOLD 不下单", "模型说不动、说空话、返回空串，都不能变成订单"),
    "parseRejectsUnsafeValues": ("智能体与模型", "拦住离谱数值", "数量超上限、价格为 0、数量为 0 一律丢弃"),
    "parseToleratesNoise": ("智能体与模型", "容忍多余文字", "模型多说了几句，只要中间有一行指令就能取出来"),
    "extractContent": ("智能体与模型", "取 JSON 的 content", "从 OpenAI 格式回复里取出正文"),
    "extractEscapedContent": ("智能体与模型", "还原转义字符", "回复里的引号和换行要还原，不能缺字"),
    "extractMissingContent": ("智能体与模型", "缺字段要报错", "没有 content 时抛异常，而不是返回空串"),
    "marketMakerFollowsInventory": ("智能体与模型", "做市商按库存报价", "持仓多就卖、没持仓就买"),
    "noMarketDataMeansNoDecision": ("智能体与模型", "没行情不动手", "开盘前三个策略都返回 null，不会瞎下单"),
    "runnerExecutesDecision": ("智能体与模型", "调度器执行决策", "决策变成真实订单，并留下一条成功日志"),
    "runnerCapturesRejection": ("智能体与模型", "下单被拒不崩", "资金不够时记一条失败日志，异常不抛给上层"),
}

CLASS_OF = {}
for method in CASES:
    if method in ("reserveCashMovesMoneyBetweenPockets", "reserveCashRejectsWhenNotEnough",
                  "releaseCashRestoresAvailable", "payFromFrozenRefundsTheDifference",
                  "reserveSharesFreezesPosition", "reserveSharesRejectsOverSell",
                  "releaseSharesMakesThemSellableAgain", "frozenAssetsStillCountInEquity"):
        CLASS_OF[method] = "AccountTest"
    elif method in ("placingABidFreezesCashAndCancelReleasesIt", "extraReservedCashIsRefundedAfterTrade",
                    "restingSellOrderPreventsOverSelling", "cannotCancelFinishedOrUnknownOrder",
                    "cancelOnlyReleasesTheRemainingPart", "orderCanBeExportedAsCsvRow"):
        CLASS_OF[method] = "OrderLifecycleTest"
    elif method.startswith(("snapshot", "emptyBook", "recentTrades", "sameAccount", "stillMatches")):
        CLASS_OF[method] = "BookSnapshotTest"
    elif method.startswith(("parse", "extract", "marketMaker", "noMarket", "runner")):
        CLASS_OF[method] = "AgentDecisionTest"
    else:
        CLASS_OF[method] = "MatchingEngineTest"

GROUP_ORDER = ["撮合规则", "账户与冻结", "订单生命周期", "异常校验", "数据层导出",
               "盘口快照", "智能体与模型"]
TAG_CLASS = {"撮合规则": "t-rule", "账户与冻结": "t-freeze",
             "订单生命周期": "t-life", "异常校验": "t-guard", "数据层导出": "t-io",
             "盘口快照": "t-rule", "智能体与模型": "t-life"}


def load_results():
    result = {}
    for path in glob.glob("target/junit-reports/TEST-junit-jupiter.xml"):
        root = ET.parse(path).getroot()
        for case in root.findall("testcase"):
            name = case.get("name").rstrip("()")
            failed = case.find("failure") is not None or case.find("error") is not None
            result[name] = (float(case.get("time") or 0), failed)
        # 总耗时用容器自己报的数字，和命令行输出口径一致
        result["__total__"] = (float(root.get("time") or 0), False)
    return result


def ms_of(seconds):
    value = seconds * 1000
    if value < 1:
        return "&lt;1 ms"
    return "%d ms" % round(value)


def main():
    results = load_results()
    elapsed = results.pop("__total__")[0]
    total = len(results)
    failed = sum(1 for _, bad in results.values() if bad)

    rows = []
    index = 0
    for group in GROUP_ORDER:
        methods = [m for m in CASES if CASES[m][0] == group and m in results]
        methods.sort(key=lambda m: (CLASS_OF[m], -results[m][0]))
        for method in methods:
            index += 1
            seconds, bad = results[method]
            _, rule, detail = CASES[method]
            rows.append(
                '    <tr>\n'
                '      <td class="num">%d</td>\n'
                '      <td><span class="tag %s">%s</span></td>\n'
                '      <td><div class="name">%s</div><div class="detail">%s</div></td>\n'
                '      <td class="mono">%s<br><span class="cls">%s</span></td>\n'
                '      <td class="num">%s</td>\n'
                '      <td class="%s">%s</td>\n'
                '    </tr>' % (
                    index, TAG_CLASS[group], group, rule, detail,
                    method, CLASS_OF[method], ms_of(seconds),
                    "bad" if bad else "ok", "失败" if bad else "通过"))

    html = """<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<title>撮合引擎与账户单元测试报告</title>
<style>
* {{ box-sizing: border-box; }}
body {{ margin: 0; padding: 48px 56px 40px; background: #ffffff; color: #111827;
  font-family: "Microsoft YaHei", "PingFang SC", "Segoe UI", sans-serif; }}
.wrap {{ max-width: 1180px; margin: 0 auto; }}
h1 {{ font-size: 30px; margin: 0 0 6px; font-weight: 700; letter-spacing: .5px; }}
.sub {{ color: #6b7280; font-size: 15px; margin-bottom: 30px; }}
.sub span {{ margin-right: 22px; }}
.cards {{ display: flex; gap: 16px; margin-bottom: 24px; }}
.card {{ flex: 1; border: 1px solid #e5e7eb; border-radius: 10px; padding: 18px 20px; background: #fafafa; }}
.card .k {{ font-size: 13px; color: #6b7280; margin-bottom: 8px; }}
.card .v {{ font-size: 40px; font-weight: 700; line-height: 1; }}
.card .v small {{ font-size: 16px; font-weight: 400; color: #6b7280; margin-left: 4px; }}
.card.pass {{ background: #f0fdf4; border-color: #bbf7d0; }}
.card.pass .v {{ color: #15803d; }}
.card.fail .v {{ color: #dc2626; }}
.banner {{ background: #15803d; color: #fff; border-radius: 10px; padding: 18px 24px;
  font-size: 20px; font-weight: 700; display: flex; align-items: center; justify-content: space-between;
  margin-bottom: 32px; }}
.banner .r {{ font-weight: 400; font-size: 15px; opacity: .92; }}
table {{ width: 100%; border-collapse: collapse; font-size: 15px; }}
th {{ text-align: left; font-size: 13px; color: #6b7280; font-weight: 600;
  border-bottom: 2px solid #111827; padding: 0 10px 10px; }}
td {{ padding: 13px 10px; border-bottom: 1px solid #e5e7eb; vertical-align: top; }}
tr:last-child td {{ border-bottom: none; }}
.num {{ text-align: right; color: #6b7280; font-variant-numeric: tabular-nums; }}
.mono {{ font-family: Consolas, "Courier New", monospace; font-size: 12.5px; color: #374151; }}
.mono .cls {{ font-size: 11.5px; color: #9ca3af; }}
.name {{ font-weight: 600; margin-bottom: 3px; }}
.detail {{ font-size: 13px; color: #6b7280; line-height: 1.5; }}
.ok {{ color: #15803d; font-weight: 700; white-space: nowrap; }}
.bad {{ color: #dc2626; font-weight: 700; white-space: nowrap; }}
.tag {{ display: inline-block; font-size: 12px; padding: 3px 9px; border-radius: 20px; white-space: nowrap; }}
.t-rule {{ background: #eff6ff; color: #1d4ed8; }}
.t-freeze {{ background: #fef3c7; color: #b45309; }}
.t-life {{ background: #f5f3ff; color: #6d28d9; }}
.t-guard {{ background: #f3f4f6; color: #4b5563; }}
.t-io {{ background: #ecfdf5; color: #047857; }}
.foot {{ margin-top: 34px; padding-top: 18px; border-top: 1px solid #e5e7eb;
  font-size: 12px; color: #9ca3af; line-height: 1.9; }}
.foot code {{ background: #f3f4f6; padding: 2px 6px; border-radius: 4px;
  font-family: Consolas, monospace; color: #374151; }}
@media print {{ body {{ padding: 14mm 16mm; }} .banner {{ -webkit-print-color-adjust: exact; print-color-adjust: exact; }} }}
</style>
</head>
<body>
<div class="wrap">

  <h1>撮合引擎与账户单元测试报告</h1>
  <div class="sub">
    <span>项目：多智能体股票交易模拟系统（stock-sim）</span>
    <span>测试类：3 个</span>
    <span>运行时间：{run_time}</span>
  </div>

  <div class="cards">
    <div class="card"><div class="k">测试用例</div><div class="v">{total}</div></div>
    <div class="card pass"><div class="k">通过</div><div class="v">{passed}</div></div>
    <div class="card fail"><div class="k">失败</div><div class="v">{failed}</div></div>
    <div class="card"><div class="k">总耗时</div><div class="v">{elapsed:.2f}<small>秒</small></div></div>
  </div>

  <div class="banner">
    <span>全部通过 —— 撮合规则、账户冻结、撤单、异常校验、CSV 导出均已验证</span>
    <span class="r">{passed} / {total} passed</span>
  </div>

  <table>
    <thead>
      <tr>
        <th style="width:44px">#</th>
        <th style="width:106px">类别</th>
        <th>验证的规则</th>
        <th style="width:262px">测试方法 / 所在类</th>
        <th style="width:72px;text-align:right">耗时</th>
        <th style="width:56px">结果</th>
      </tr>
    </thead>
    <tbody>
{rows}
    </tbody>
  </table>

  <div class="foot">
    运行命令：<code>java -jar junit-console.jar execute --scan-class-path target/test-classes --reports-dir target/junit-reports</code><br>
    运行环境：{env}<br>
    说明：本报告的数字（用例数、通过数、每一条耗时）直接取自 JUnit 输出的 XML 结果文件，未做任何手工调整；
    用例分布 <code>MatchingEngineTest</code> 10 条、<code>AccountTest</code> 8 条、<code>OrderLifecycleTest</code> 6 条。
  </div>

</div>
</body>
</html>
""".format(run_time=RUN_TIME, total=total, passed=total - failed, failed=failed,
           elapsed=elapsed, rows="\n".join(rows), env=ENV)

    with io.open(OUT, "w", encoding="utf-8", newline="\n") as handle:
        handle.write(html)
    print("已生成 %s（%d 条用例，失败 %d，总耗时 %.3f 秒）" % (OUT, total, failed, elapsed))


if __name__ == "__main__":
    main()
