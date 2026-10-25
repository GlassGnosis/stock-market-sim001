package com.stockmarket.data;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.List;

/**
 * I/O 管理器（IOManager）—— <b>数据层</b>组件之一。
 *
 * <p><b>职责：所有“读写文件”的动作都从这里过。</b>
 * 作业文档把数据层定义为 I/O Manager + History Recorder，说明数据层
 * 不是“装数据的类”，而是“负责把数据搬进搬出”的类。
 *
 * <p><b>关键设计约束：这个类不认识任何业务类。</b>
 * 它只收发 {@link String} 和 {@link Path}，不知道 {@code Order}、{@code Trade}
 * 长什么样。这样数据层对业务层是<b>零依赖</b>的，
 * 包依赖图里不会出现 business ↔ data 的环。
 *
 * <p>编码统一 UTF-8：Windows 默认 GBK，写中文 CSV 时必须显式指定，
 * 否则用 Excel 打开会乱码。
 */
public class IOManager {

    /** 输出目录，例如 ~/Desktop/JAVA作业/输出 */
    private final Path outputDir;

    public IOManager(Path outputDir) {
        this.outputDir = outputDir;
    }

    /** 默认输出到「用户目录/stock-sim-输出」 */
    public static IOManager defaultOutput() {
        return new IOManager(Paths.get(System.getProperty("user.home"), "stock-sim-输出"));
    }

    public Path outputDir() {
        return outputDir;
    }

    /** 目录不存在就创建（幂等，调多次没关系） */
    public Path ensureDir() {
        try {
            Files.createDirectories(outputDir);
            return outputDir;
        } catch (IOException e) {
            throw new UncheckedIOException("创建输出目录失败：" + outputDir, e);
        }
    }

    /** 某个输出文件的完整路径 */
    public Path pathOf(String fileName) {
        return outputDir.resolve(fileName);
    }

    /**
     * 追加一行文本到文件（不存在则创建，已存在则接在后面）。
     * 用于成交流水这种持续增长的日志。
     */
    public void appendLine(String fileName, String line) {
        ensureDir();
        try {
            Files.writeString(pathOf(fileName), line + System.lineSeparator(),
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException("写入文件失败：" + pathOf(fileName), e);
        }
    }

    /**
     * 覆盖写入多行（不存在则创建）。
     * 用于收盘排名报告这种一次性生成的报表。
     */
    public void writeLines(String fileName, List<String> lines) {
        ensureDir();
        try {
            Files.write(pathOf(fileName), lines, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("写入文件失败：" + pathOf(fileName), e);
        }
    }

    /** 清空一个文件（新一轮模拟开始前用） */
    public void truncate(String fileName) {
        ensureDir();
        try {
            Files.write(pathOf(fileName), new byte[0],
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("清空文件失败：" + pathOf(fileName), e);
        }
    }
}
