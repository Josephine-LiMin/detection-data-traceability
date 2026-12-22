package demo;

import static demo.Sheet.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.*;
import java.net.http.*;
import java.nio.file.Files;
import java.time.Duration;
import java.util.*;
import java.util.stream.*;

class Matching {
  static final double GAP = Double.parseDouble(System.getProperty("gap", "0.08"));
  static final double WEIGHT = Double.parseDouble(System.getProperty("weight", "0.25"));
  static final double SCALE = Double.parseDouble(System.getProperty("scale", "1"));
  static final HttpClient client =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();

  static JsonNode model(Object input) {
    try {
      var b =
          HttpRequest.newBuilder(
              URI.create("http://127.0.0.1:8765/" + (input == null ? "health" : "score")));
      if (input != null)
        b.POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(input)));
      var r =
          client.send(
              b.timeout(Duration.ofSeconds(input == null ? 2 : 60)).build(),
              HttpResponse.BodyHandlers.ofString());
      var data = json.readTree(r.body());
      if (r.statusCode() == 200 && data != null) return data;
    } catch (Exception ignored) {
    }
    return json.valueToTree(Map.of("ok", false, "reason", "本地 BGE 服务未连接或推理失败"));
  }

  record Candidate(String id, double score, Double distance, Double fusion) {}

  record Suggest(
      List<Candidate> top,
      String pick,
      String note,
      int sourceCount,
      int refCount,
      boolean triggered) {}

  record Prediction(
      String method,
      String mode,
      String revision,
      List<Suggest> columns,
      long ms,
      Double inferenceMs) {}

  static double dice(String a, String b) {
    var x = a.codePoints().boxed().collect(Collectors.toSet());
    var y = b.codePoints().boxed().collect(Collectors.toSet());
    int total = x.size() + y.size();
    x.retainAll(y);
    return total == 0 ? 0 : 2.0 * x.size() / total;
  }

  static double w1(List<Double> a, List<Double> b) {
    require(!a.isEmpty() && !b.isEmpty(), "缺少可比较数值");
    var x = a.stream().sorted().toList();
    var y = b.stream().sorted().toList();
    int i = 0, j = 0;
    double distance = 0, prev = Math.min(x.getFirst(), y.getFirst());
    while (i < x.size() || j < y.size()) {
      double v =
          Math.min(
              i < x.size() ? x.get(i) : Double.POSITIVE_INFINITY,
              j < y.size() ? y.get(j) : Double.POSITIVE_INFINITY);
      distance += (v - prev) * Math.abs((double) i / x.size() - (double) j / y.size());
      while (i < x.size() && x.get(i) == v) i++;
      while (j < y.size() && y.get(j) == v) j++;
      prev = v;
    }
    return distance;
  }

  static Sheet read(String path) throws Exception {
    return Sheet.parse(Files.readAllBytes(root.resolve("data/" + path)), path, "");
  }

  static List<Double> numbers(List<String> col) {
    var nums = new ArrayList<Double>();
    for (String s : col)
      try {
        double v = Double.parseDouble(Checks.clean("rated", s));
        if (Double.isFinite(v) && v >= 0 && v <= 1000) nums.add(v);
      } catch (NumberFormatException ignored) {
      }
    if (nums.size() > 128) {
      Collections.shuffle(nums, new Random(20261222));
      return nums.subList(0, 128);
    }
    return nums;
  }

  record Context(List<Double> rated, List<Double> measured, String reason) {}

  static Context context(Sheet s, List<String> confirmed, boolean probe) throws Exception {
    if (probe) {
      var ref = read("reference/AB_voltage.csv");
      return new Context(numbers(ref.column(0)), numbers(ref.column(1)), "");
    }
    if (s.rows().size() < 30) return new Context(null, null, "样本不足，保留语义结果");
    var group = List.of("model", "item", "unit");
    if (!confirmed.containsAll(group)) return new Context(null, null, "分组字段尚未确认");
    var keys = new ArrayList<String>();
    for (String id : group) {
      var col = s.column(confirmed.indexOf(id));
      if (col.size() != s.rows().size() || col.stream().distinct().count() != 1)
        return new Context(null, null, "混合分组或上下文缺失，不合并比较");
      keys.add(col.getFirst());
    }
    if (!keys.subList(1, 3).equals(List.of("电压", "V")))
      return new Context(null, null, "仅已配置电压 V 尺度");
    var ref = read("reference/AB_standard_240.csv");
    var rows =
        ref.rows().stream()
            .filter(
                r ->
                    group.stream()
                        .allMatch(k -> r.get(ids.indexOf(k)).equals(keys.get(group.indexOf(k)))))
            .toList();
    return new Context(
        numbers(rows.stream().map(r -> r.get(ids.indexOf("rated"))).toList()),
        numbers(rows.stream().map(r -> r.get(ids.indexOf("measured"))).toList()),
        "");
  }

  static Suggest rank(List<Candidate> top, List<Double> sample, Context ctx) {
    String note = "";
    int n = 0;
    boolean triggered = false;
    if (ctx != null) {
      note = ctx.reason;
      if (note.isEmpty()) {
        n = Math.min(ctx.rated.size(), ctx.measured.size());
        if (sample.size() < 30 || n < 30) note = "样本不足，保留语义结果";
        else if (top.get(0).score - top.get(1).score > GAP) note = "语义分差足够";
        else if (!Set.of("rated", "measured").containsAll(List.of(top.get(0).id, top.get(1).id)))
          note = "前两项跨组，不重排";
        else {
          require(SCALE > 0 && WEIGHT >= 0 && WEIGHT <= 1, "融合参数越界");
          for (int k = 0; k < 2; k++) {
            var c = top.get(k);
            double d = w1(sample, c.id.equals("rated") ? ctx.rated : ctx.measured);
            top.set(
                k,
                new Candidate(
                    c.id, c.score, d, (1 - WEIGHT) * (1 + c.score) / 2 + WEIGHT / (1 + d / SCALE)));
          }
          if (top.get(1).fusion > top.get(0).fusion) Collections.swap(top, 0, 1);
          triggered = true;
          note = "电压 V 同组 W1，权重 " + WEIGHT + "，尺度 " + SCALE + " V";
        }
      }
    }
    String pick = "";
    if (!top.isEmpty()) {
      var c = top.getFirst();
      if (c.score < 0.48) note += " 低分";
      else if (top.size() > 1
          && (triggered ? c.fusion - top.get(1).fusion : c.score - top.get(1).score) <= GAP)
        note += " 接近或并列";
      else pick = c.id;
    } else note = "未命中";
    return new Suggest(top.stream().limit(3).toList(), pick, note, sample.size(), n, triggered);
  }

  static Prediction predict(
      Sheet s, String method, String mode, List<String> confirmed, boolean probe) throws Exception {
    return predict(s, method, mode, confirmed, probe, Map.of());
  }

  static Prediction predict(
      Sheet s,
      String method,
      String mode,
      List<String> confirmed,
      boolean probe,
      Map<String, String> aliases)
      throws Exception {
    long start = System.nanoTime();
    require(Set.of("exact", "dice", "bge", "hybrid").contains(method), "未知方法");
    boolean semantic = method.equals("bge") || method.equals("hybrid");
    var inputs = new ArrayList<Map<String, Object>>();
    for (int i = 0; i < s.headers().size(); i++)
      inputs.add(
          Map.of(
              "name",
              s.headers().get(i),
              "desc",
              s.descriptions().isEmpty() ? "" : s.descriptions().get(i),
              "examples",
              s.column(i).stream().limit(3).toList()));
    JsonNode data = semantic ? model(Map.of("columns", inputs, "mode", mode)) : null;
    if (semantic) require(data.has("scores"), data.path("reason").asText("无法推理，请切换字符或字典"));
    var ctx = method.equals("hybrid") ? context(s, confirmed, probe) : null;
    var out = new ArrayList<Suggest>();
    for (int i = 0; i < inputs.size(); i++) {
      var h = s.headers().get(i).strip();
      List<Candidate> list = new ArrayList<>();
      for (int j = 0; j < fields.size(); j++) {
        var f = fields.get(j);
        String target = f.get("name").asText();
        String alias = aliases.get(f.get("id").asText());
        if (method.equals("exact") && !target.equals(h) && !h.equals(alias)) continue;
        double score =
            semantic
                ? data.get("scores").get(i).get(j).doubleValue()
                : Math.max(dice(h, target), alias == null ? 0 : dice(h, alias));
        list.add(new Candidate(f.get("id").asText(), score, null, null));
      }
      list.sort(Comparator.comparingDouble(Candidate::score).reversed());
      out.add(rank(list.subList(0, Math.min(5, list.size())), numbers(s.column(i)), ctx));
    }
    var picks = out.stream().map(Suggest::pick).toList();
    out.replaceAll(
        x ->
            !x.pick.isEmpty() && Collections.frequency(picks, x.pick) > 1
                ? new Suggest(x.top, "", x.note + " 目标冲突", x.sourceCount, x.refCount, x.triggered)
                : x);
    return new Prediction(
        method,
        mode,
        semantic ? data.path("revision").asText() : "",
        out,
        (System.nanoTime() - start) / 1000000,
        semantic && data.path("inferenceMs").isNumber()
            ? data.get("inferenceMs").doubleValue()
            : null);
  }

  static Object voltage(String method) throws Exception {
    var s = read("probe/D_voltage.csv");
    var ctx = context(s, List.of(), true);
    var result = new ArrayList<Object>();
    for (int i = 0; i < 2; i++) {
      var sample = numbers(s.column(i));
      result.add(
          Map.of(
              "name",
              s.headers().get(i),
              "rated",
              w1(sample, ctx.rated),
              "measured",
              w1(sample, ctx.measured)));
    }
    require(Set.of("", "bge", "hybrid").contains(method), "请选择语义或分布重排");
    Prediction prediction = method.isEmpty() ? null : predict(s, method, "all", List.of(), true);
    // 重排只交换前两位。用同次推理保留的原始余弦分和标准字段顺序恢复初排，避免二次推理。
    var original =
        prediction == null
            ? List.of()
            : prediction.columns.stream()
                .map(
                    col ->
                        col.top.stream()
                            .sorted(
                                Comparator.comparingDouble(Candidate::score)
                                    .reversed()
                                    .thenComparingInt(c -> ids.indexOf(c.id)))
                            .toList())
                .toList();
    return Map.of(
        "rows",
        result,
        "prediction",
        prediction == null ? Map.of() : prediction,
        "original",
        original,
        "gap",
        GAP,
        "scale",
        SCALE,
        "weight",
        WEIGHT,
        "samples",
        numbers(s.column(0)).size(),
        "references",
        ctx.rated.size());
  }
}
