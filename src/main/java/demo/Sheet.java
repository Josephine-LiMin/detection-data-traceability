package demo;

import com.fasterxml.jackson.databind.*;
import java.io.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;
import org.apache.commons.csv.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

record Sheet(
    String name, List<String> headers, List<List<String>> rows, List<String> descriptions) {
  static final ObjectMapper json = new ObjectMapper();
  static final Path root = Path.of("demo_seed");

  static JsonNode config(String path) {
    try {
      return json.readTree(root.resolve(path).toFile());
    } catch (IOException e) {
      throw new IllegalStateException("检查工作目录与 " + path, e);
    }
  }

  static final JsonNode fields = config("config/standard.json"),
      rules = config("config/rules.R1.json");
  static final List<String> ids = json.convertValue(rules.get("required"), List.class);

  static void require(boolean ok, String message) {
    if (!ok) throw new IllegalArgumentException(message);
  }

  static Sheet parse(byte[] bytes, String file, String source) throws IOException {
    List<List<String>> all = new ArrayList<>();
    String name = "CSV";
    if (file.toLowerCase(Locale.ROOT).endsWith(".csv")) {
      String s =
          StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
      try (var csv =
          CSVParser.parse(
              s.replaceFirst("^\uFEFF", ""),
              CSVFormat.DEFAULT.builder().setIgnoreEmptyLines(false).get())) {
        for (var r : csv) {
          require(r.size() <= 64 && all.size() <= 2000, "最多 64 列、2000 行");
          all.add(new ArrayList<>(r.toList()));
        }
      }
    } else {
      require(file.toLowerCase(Locale.ROOT).endsWith(".xlsx"), "仅支持 UTF-8 CSV 或 XLSX");
      try (var wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
        require(wb.getNumberOfSheets() == 1, "仅支持单工作表");
        var sh = wb.getSheetAt(0);
        name = sh.getSheetName();
        require(sh.getLastRowNum() <= 2000 && sh.getNumMergedRegions() == 0, "最多 2000 行，不支持合并单元格");
        var fmt = new DataFormatter(Locale.ROOT);
        for (int i = 0; i <= sh.getLastRowNum(); i++) {
          var row = sh.getRow(i);
          List<String> values = new ArrayList<>();
          if (row != null) {
            require(row.getLastCellNum() <= 64, "最多 64 列");
            for (int j = 0; j < row.getLastCellNum(); j++) {
              var c = row.getCell(j);
              if (c != null)
                require(
                    c.getCellType() != CellType.FORMULA && c.getCellType() != CellType.ERROR,
                    "不支持公式或错误单元格 " + c.getAddress());
              values.add(
                  c != null
                          && c.getCellType() == CellType.NUMERIC
                          && DateUtil.isCellDateFormatted(c)
                      ? c.getLocalDateTimeCellValue().toLocalDate().toString()
                      : fmt.formatCellValue(c));
            }
          }
          all.add(values);
        }
      }
    }
    require(all.size() > 1, "需要表头和数据");
    var h = all.removeFirst();
    require(!h.isEmpty() && h.stream().noneMatch(String::isBlank), "首行须为非空列名");
    for (var row : all) {
      require(row.size() <= h.size(), "存在超出表头的单元格");
      while (row.size() < h.size()) row.add("");
    }
    require(all.stream().anyMatch(r -> r.stream().anyMatch(s -> !s.isBlank())), "没有有效数据行");
    var desc = new ArrayList<String>();
    if (!source.isEmpty()) {
      require(source.matches("[ABCD]"), "无此说明");
      var meta = config("data/source/" + source + ".json");
      require(meta.size() == h.size(), "说明列数不符");
      for (int i = 0; i < h.size(); i++) {
        var item = meta.get(i);
        require(
            item.path("position").asInt() == i + 1 && h.get(i).equals(item.path("header").asText()),
            "说明与第 " + (i + 1) + " 列不符");
        desc.add(item.get("description").asText());
      }
    }
    return new Sheet(name, h, all, desc);
  }

  List<String> column(int i) {
    return rows.stream().map(r -> r.get(i)).filter(v -> !v.isBlank()).toList();
  }

  List<String> types() {
    List<String> result = new ArrayList<>();
    for (int i = 0; i < headers.size(); i++) {
      var c = column(i);
      result.add(
          c.isEmpty()
              ? "空"
              : c.stream().allMatch(s -> s.matches("[0-9０-９.． +－-]+"))
                  ? "数字"
                  : c.stream().allMatch(s -> s.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))
                      ? "日期"
                      : "文本");
    }
    return result;
  }
}
