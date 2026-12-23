package demo;

import static demo.Sheet.*;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.apache.poi.ss.util.CellReference;

class Checks {
  record Issue(
      String key,
      String field,
      String cell,
      String raw,
      String code,
      String reason,
      String suggestion,
      int related) {}

  record Change(String cell, String raw, String value, String rule) {}

  record Entry(int row, String key, Map<String, String> values) {}

  public List<Entry> entries = new ArrayList<>();
  public List<Issue> issues = new ArrayList<>();
  public List<Change> changes = new ArrayList<>();
  public List<String> delta = new ArrayList<>();
  public Map<String, Integer> counts = new LinkedHashMap<>();
  public List<String> missing = new ArrayList<>();
  public String rule = rules.get("version").asText();

  static String cell(List<String> map, String id, int row) {
    return CellReference.convertNumToColString(map.indexOf(id)) + row;
  }

  static String clean(String id, String v) {
    if (id.equals("unit")) return rules.get("aliases").path(v.strip()).asText(v.strip());
    if (!rules.get("inclusiveRange").has(id)) return v;
    StringBuilder b = new StringBuilder();
    for (char c : v.strip().toCharArray())
      b.append(c == '．' ? '.' : c >= '０' && c <= '９' ? (char) (c - '０' + '0') : c);
    return b.toString();
  }

  static boolean validDate(String s) {
    try {
      return s.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") && LocalDate.parse(s).getYear() > 0;
    } catch (DateTimeException e) {
      return false;
    }
  }

  static Checks run(Sheet sheet, List<String> map, String org, Checks previous) {
    var result = new Checks();
    require(map.size() == sheet.headers().size(), "映射长度不符");
    for (String id : map)
      require(
          id.isEmpty() || (ids.contains(id) && Collections.frequency(map, id) == 1),
          "未知字段或重复目标 " + id);
    for (String id : ids) if (!map.contains(id)) result.missing.add(id);
    Map<String, Entry> reports = new HashMap<>(), seen = new HashMap<>();
    int row = 1;
    for (var raw : sheet.rows()) {
      row++;
      if (raw.stream().allMatch(String::isBlank)) continue;
      Map<String, String> values = new LinkedHashMap<>();
      for (String id : ids)
        if (map.contains(id)) {
          String v = raw.get(map.indexOf(id)), n = clean(id, v);
          values.put(id, n);
          if (!n.equals(v))
            result.changes.add(
                new Change(
                    cell(map, id, row),
                    v,
                    n,
                    result.rule + (id.equals("unit") ? " 去空格与单位白名单" : " 数值去空格与半角化")));
        }
      List<String> parts = new ArrayList<>(List.of(org));
      rules.get("uniqueWithinOrg").forEach(f -> parts.add(values.getOrDefault(f.asText(), "")));
      String key = json.valueToTree(parts).toString();
      var entry = new Entry(row, key, values);
      result.entries.add(entry);
      result.counts.merge(key, 1, Integer::sum);
      class Log {
        void add(String id, String code, String reason, String advice, int other) {
          result.issues.add(
              new Issue(
                  key,
                  id,
                  cell(map, id, entry.row),
                  raw.get(map.indexOf(id)),
                  code,
                  reason,
                  advice,
                  other));
        }
      }
      var log = new Log();
      for (var f : fields) {
        String id = f.get("id").asText(), v = values.get(id);
        if (v == null) continue;
        if (v.isBlank()) log.add(id, "REQUIRED", "必填项为空", "补录原始资料", 0);
        else if (f.get("type").asText().equals("date") && !validDate(v))
          log.add(id, "INVALID_DATE", "日期无效", "使用真实日期 yyyy-MM-dd", 0);
        else if (rules.get("inclusiveRange").has(id)) {
          var range = rules.get("inclusiveRange").get(id);
          if (!v.matches("[+-]?(?:[0-9]+(?:[.][0-9]+)?|[.][0-9]+)"))
            log.add(id, "INVALID_DECIMAL", "非有限十进制", "核实仪器记录", 0);
          else if (new BigDecimal(v).compareTo(range.get(0).decimalValue()) < 0
              || new BigDecimal(v).compareTo(range.get(1).decimalValue()) > 0)
            log.add(id, "OUT_OF_RANGE", "超出 " + range, "核对量程和单位", 0);
        }
      }
      String item = values.getOrDefault("item", ""), unit = values.getOrDefault("unit", "");
      String expected = rules.get("units").path(item).asText("");
      if (!item.isBlank() && !unit.isBlank() && !unit.equals(expected))
        log.add(
            "unit",
            "UNIT_CONFLICT",
            "项目与单位不一致",
            expected.isEmpty() ? "核对项目名称" : "核对原件，应为 " + expected,
            0);
      String last = "";
      for (var d : rules.get("dateOrder")) {
        String date = values.getOrDefault(d.asText(), "");
        if (!validDate(date)) continue;
        if (date.compareTo(last) < 0)
          log.add(d.asText(), "DATE_ORDER", "日期顺序倒置", "核对收样、检测、签发顺序", 0);
        last = date;
      }
      String report = values.getOrDefault("report_no", "");
      if (!report.isBlank()) {
        var first = reports.putIfAbsent(report, entry);
        if (first != null)
          for (var f : rules.get("sameWithinReport")) {
            String id = f.asText();
            if (!Objects.equals(first.values.get(id), values.get(id)))
              log.add(id, "REPORT_CONFLICT", "同报告信息冲突", "核对同报告首行", first.row);
          }
      }
      if (parts.stream().noneMatch(String::isBlank)) {
        var first = seen.putIfAbsent(key, entry);
        if (first != null) log.add("item", "DUPLICATE", "业务键重复", "核实重复记录，保留原件", first.row);
      }
    }
    if (previous != null && previous.missing.isEmpty() && result.missing.isEmpty())
      result.compare(previous);
    return result;
  }

  Map<String, Integer> summary() {
    Map<String, Integer> m = new LinkedHashMap<>();
    for (var i : issues) m.merge(i.key + " " + i.field + " " + i.code, 1, Integer::sum);
    return m;
  }

  void compare(Checks old) {
    var before = old.summary();
    var after = summary();
    var keys = new LinkedHashSet<>(before.keySet());
    keys.addAll(after.keySet());
    for (String k : keys) {
      int a = before.getOrDefault(k, 0), b = after.getOrDefault(k, 0);
      if (Math.min(a, b) > 0) delta.add("仍存在 " + k + " ×" + Math.min(a, b));
      if (a != b) delta.add((a > b ? "已解决 " : "新增 ") + k + " ×" + Math.abs(a - b));
    }
    keys = new LinkedHashSet<>(counts.keySet());
    keys.addAll(old.counts.keySet());
    for (String k : keys) {
      int a = old.counts.getOrDefault(k, 0), b = counts.getOrDefault(k, 0);
      if (a != b || b > 1) delta.add("行数 " + k + " " + a + " → " + b);
    }
  }
}
