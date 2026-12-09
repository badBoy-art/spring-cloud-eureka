package com.example.util;

import jakarta.servlet.http.HttpServletResponse;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

/**
 * 分页读取数据并生成 XLSX。SXSSF 只在内存中保留有限行，超出部分写入临时文件；
 * 整个工作簿完成后才会写入 HTTP 响应，因此这是低内存生成，不是边生成边下载。
 */
public final class ExcelExportUtil {

    // 设置默认分页查询条数。
    public static final int DEFAULT_BATCH_SIZE = 500;
    // 设置默认内存行窗口大小。
    public static final int DEFAULT_ROW_WINDOW_SIZE = 100;
    // 限制单次分页的最大条数。
    private static final int MAX_BATCH_SIZE = 5_000;
    // 声明 XLSX 响应的 MIME 类型。
    private static final String XLSX_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    // 私有构造方法阻止实例化工具类。
    private ExcelExportUtil() {
    }

    /**
     * @param response HTTP 响应
     * @param fileName 下载文件名（可不带 .xlsx）
     * @param sheetName 工作表名称
     * @param headers 表头
     * @param batchSize 每次从数据源读取的最大行数，最大 5000
     * @param rowWindowSize SXSSF 在内存中保留的行数
     * @param pageSource 按页获取数据；页码从 0 开始，必须只返回当前页
     * @param rowWriter 将对象写入 Excel 行
     */
    public static <T> void export(HttpServletResponse response,
                                  String fileName,
                                  String sheetName,
                                  List<String> headers,
                                  int batchSize,
                                  int rowWindowSize,
                                  PageSource<T> pageSource,
                                  RowWriter<T> rowWriter) throws IOException {
        // 校验响应对象非空。
        Objects.requireNonNull(response, "response");
        // 校验分页读取器非空。
        Objects.requireNonNull(pageSource, "pageSource");
        // 校验行写入器非空。
        Objects.requireNonNull(rowWriter, "rowWriter");
        // 检查批量大小是否在允许范围内。
        if (batchSize < 1 || batchSize > MAX_BATCH_SIZE) {
            // 批量不合法时抛出参数异常。
            throw new IllegalArgumentException("batchSize 必须在 1 到 " + MAX_BATCH_SIZE + " 之间");
        }
        // 检查行窗口是否为正数。
        if (rowWindowSize < 1) {
            // 行窗口不合法时抛出参数异常。
            throw new IllegalArgumentException("rowWindowSize 必须大于 0");
        }

        // 为空工作表名设置默认名称。
        String safeSheetName = (sheetName == null || sheetName.isBlank()) ? "数据" : sheetName;
        // 为空文件名设置默认名称。
        String safeFileName = (fileName == null || fileName.isBlank()) ? "export.xlsx" : fileName;
        // 检查文件名是否包含 xlsx 后缀。
        if (!safeFileName.toLowerCase().endsWith(".xlsx")) {
            // 缺少后缀时自动追加。
            safeFileName += ".xlsx";
        }

        // 创建流式工作簿并托管关闭操作。
        try (SXSSFWorkbook workbook = new SXSSFWorkbook(rowWindowSize)) {
            // 压缩 SXSSF 临时文件以节省磁盘空间。
            workbook.setCompressTempFiles(true);
            // 创建指定名称的工作表。
            SXSSFSheet sheet = workbook.createSheet(safeSheetName);
            // 初始化工作表行号。
            int rowIndex = 0;
            // 存在表头时进入表头写入逻辑。
            if (headers != null && !headers.isEmpty()) {
                // 创建表头行并增加行号。
                Row header = sheet.createRow(rowIndex++);
                // 逐列遍历表头内容。
                for (int column = 0; column < headers.size(); column++) {
                    // 创建表头单元格并写入文本。
                    header.createCell(column).setCellValue(headers.get(column) == null ? "" : headers.get(column));
                }
            }

            // 从第 0 页起循环读取分页数据。
            for (int page = 0; ; page++) {
                // 获取当前页的一批数据。
                List<T> batch = pageSource.fetch(page, batchSize);
                // 当前页无数据时结束循环。
                if (batch == null || batch.isEmpty()) {
                    // 跳出分页读取循环。
                    break;
                }
                // 遍历当前批次的业务对象。
                for (T item : batch) {
                    // 创建新行并委托回调写入对象字段。
                    rowWriter.write(sheet.createRow(rowIndex++), item);
                }
                // 将窗口外的旧行写入 SXSSF 临时文件。
                sheet.flushRows(rowWindowSize);
                // 当前批次不足一页时判定为最后一页。
                if (batch.size() < batchSize) {
                    // 结束分页读取。
                    break;
                }
            }

            // 设置 HTTP 响应内容类型为 XLSX。
            response.setContentType(XLSX_CONTENT_TYPE);
            // 设置响应字符集为 UTF-8。
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            // 声明附件下载并使用 UTF-8 文件名编码。
            response.setHeader("Content-Disposition", "attachment; filename*=UTF-8''"
                    + URLEncoder.encode(safeFileName, StandardCharsets.UTF_8).replace("+", "%20"));
            // 将完整工作簿写入 HTTP 输出流。
            workbook.write(response.getOutputStream());
            // 刷新 Servlet 响应缓冲区。
            response.flushBuffer();
        }
    }

    // 定义分页数据源回调接口。
    @FunctionalInterface
    public interface PageSource<T> {
        // 按页码和页大小返回数据。
        List<T> fetch(int page, int pageSize) throws IOException;
    }

    // 定义 Excel 行写入回调接口。
    @FunctionalInterface
    public interface RowWriter<T> {
        // 将一个业务对象写到指定 Excel 行。
        void write(Row row, T item);
    }

    // 定义通用单元格赋值辅助方法。
    public static void setCell(Row row, int columnIndex, Object value) {
        // 在指定列创建单元格。
        Cell cell = row.createCell(columnIndex);
        // 检查传入值是否为空。
        if (value == null) {
            // 空值保留为空单元格并提前返回。
            return;
        }
        // 判断值是否为数字类型。
        if (value instanceof Number number) {
            // 以 Excel 数值类型写入。
            cell.setCellValue(number.doubleValue());
        // 判断值是否为布尔类型。
        } else if (value instanceof Boolean bool) {
            // 以 Excel 布尔类型写入。
            cell.setCellValue(bool);
        } else {
            // 其他值转成字符串后写入单元格。
            cell.setCellValue(value.toString());
        }
    }
}
