package com.stockmarket.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 成交记录器（HistoryRecorder）—— <b>数据层</b>组件之一。
 *
 * <p><b>职责：把每一笔成交留成流水。</b>内存里留一份（方便随时查），
 * 同时追加写到 CSV 文件（模拟结束后可当作业附件提交）。
 *
 * <p>它接收的是<b>已经拼好的 CSV 文本行</b>，而不是 {@code Trade} 对象。
 * 原因和 {@link IOManager} 一样：数据层不认识业务类。
 * 把 {@code Trade} 转成一行文本的动作放在业务层的 {@code Trade#toCsvRow()}，
 * 于是依赖方向永远是 business → data，不会反过来。
 *
 * <p>对应作业评分表里的「数据持久化（CSV 日志）5 分」。
 */
public class HistoryRecorder {

    /** 落盘用；为 null 表示只记内存不写文件（单元测试里用这个模式） */
    private final IOManager io;

    /** CSV 文件名，例如 trades.csv */
    private final String fileName;

    /** 表头，第一行写一次 */
    private final String header;

    /** 内存里的全部流水 */
    private final List<String> lines = new ArrayList<>();

    /** 是否已经写过表头 */
    private boolean headerWritten;

    public HistoryRecorder(IOManager io, String fileName, String header) {
        this.io = io;
        this.fileName = fileName;
        this.header = header;
    }

    /** 只在内存里记，不写文件 */
    public static HistoryRecorder inMemory() {
        return new HistoryRecorder(null, "-", "-");
    }

    /**
     * 记录一笔成交。
     *
     * @param csvLine 一行 CSV，字段之间用逗号分隔
     */
    public void record(String csvLine) {
        lines.add(csvLine);
        if (io == null) {
            return;
        }
        if (!headerWritten) {
            io.writeLines(fileName, List.of(header));
            headerWritten = true;
        }
        io.appendLine(fileName, csvLine);
    }

    /** 全部流水（只读） */
    public List<String> lines() {
        return Collections.unmodifiableList(lines);
    }

    public int size() {
        return lines.size();
    }

    /** 落盘的文件路径；只记内存时返回 null */
    public String filePath() {
        return io == null ? null : io.pathOf(fileName).toString();
    }
}
