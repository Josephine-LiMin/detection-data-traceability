package demo;

import static demo.Sheet.*;

import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.*;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@SpringBootApplication
@RestController
@RequestMapping("/api")
public class App {
  public static void main(String[] args) {
    var context = SpringApplication.run(App.class, args);
    // 本地启动器通过本次启动专属的文件请求正常关闭连接池，不开放远程关机接口。
    String launch = System.getProperty("trace.launch");
    if (launch != null && launch.matches("[a-f0-9]{32}")) {
      Path stop = Path.of("local", "launcher", launch + ".stop");
      Thread.ofPlatform()
          .daemon()
          .name("launcher-stop")
          .start(
              () -> {
                try {
                  while (context.isActive()) {
                    if (Files.exists(stop)) {
                      context.close();
                      return;
                    }
                    Thread.sleep(500);
                  }
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                }
              });
    }
  }

  final JdbcTemplate db;
  final Path examples = root.resolve("data/examples");

  App(JdbcTemplate db) {
    this.db = db;
  }

  static String uid() {
    return UUID.randomUUID().toString();
  }

  static String encode(Object value) {
    try {
      return json.writeValueAsString(value);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static String hash(Object value) {
    try {
      return HexFormat.of()
          .formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(value)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  public static class Submission {
    public String id,
        org,
        batch,
        request,
        time,
        file,
        source,
        signature,
        version = "",
        execution,
        state,
        notice = "",
        submitter,
        admin = "";
    public int seq, previous;
    public boolean builtIn;
    public Sheet sheet;
    public Matching.Prediction prediction;
    public List<String> mapping;
    public Checks check;
  }

  @ExceptionHandler(Exception.class)
  ResponseEntity<?> error(Exception e) {
    String msg =
        e instanceof IllegalArgumentException
            ? e.getMessage()
            : e instanceof DataIntegrityViolationException
                ? "唯一键或数据约束冲突，检查已入库业务键。本次写入已回滚"
                : e instanceof org.springframework.dao.EmptyResultDataAccessException
                    ? "批次不存在或已被重置"
                    : "处理失败，请检查文件格式与请求参数（" + e.getClass().getSimpleName() + "）";
    if (!(e instanceof IllegalArgumentException)) e.printStackTrace();
    return ResponseEntity.status(409).body(Map.of("error", String.valueOf(msg)));
  }

  @GetMapping("/health")
  Object health() {
    return Matching.model(null);
  }

  @GetMapping("/voltage")
  Object voltage(@RequestParam(defaultValue = "") String method) throws Exception {
    return Matching.voltage(method);
  }

  @GetMapping("/info")
  Object info() throws Exception {
    try (var files = Files.list(examples)) {
      return Map.of(
          "fields",
          fields,
          "examples",
          files
              .map(p -> p.getFileName().toString())
              .filter(n -> n.matches("[A-Za-z0-9_]+[.](csv|xlsx)"))
              .sorted()
              .toList(),
          "aliases",
          db.queryForList("select version_id,source_code from alias_versions"),
          "batches",
          db.queryForList("select * from batches order by serial_no"),
          "demo",
          demo());
    }
  }

  boolean demo() {
    return db.execute(
        (org.springframework.jdbc.core.ConnectionCallback<Boolean>)
            c -> c.getMetaData().getURL().startsWith("jdbc:h2:"));
  }

  Submission read(String id, int seq) throws Exception {
    var str =
        db.queryForObject(
            "select snapshot from submissions where batch_id=? and seq=?", String.class, id, seq);
    return json.readValue(str, Submission.class);
  }

  int current(String id, boolean lock) {
    return db.queryForObject(
        "select current_round from batches where id=?" + (lock ? " for update" : ""),
        Integer.class,
        id);
  }

  @GetMapping("/history/{id}")
  @Transactional(readOnly = true)
  Object history(@PathVariable String id) throws Exception {
    var rounds = new ArrayList<Submission>();
    for (int i = current(id, false); i > 0; i--) rounds.add(read(id, i));
    return Map.of(
        "rounds",
        rounds,
        "events",
        db.queryForList("select * from events where batch_id=? order by event_id", id),
        "records",
        db.queryForList("select * from official where batch_id=? order by source_row", id),
        "receipts",
        db.queryForList("select * from receipts where batch_id=?", id));
  }

  @GetMapping("/original/{id}/{seq}")
  ResponseEntity<byte[]> original(@PathVariable String id, @PathVariable int seq) {
    return ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_OCTET_STREAM)
        .header("Content-Disposition", "attachment")
        .body(
            db.queryForObject(
                "select original from submissions where batch_id=? and seq=?",
                byte[].class,
                id,
                seq));
  }

  void save(Submission s, String op, Object detail) {
    db.update("update batches set current_round=?,state=? where id=?", s.seq, s.state, s.id);
    db.update(
        "update submissions set snapshot=? where batch_id=? and seq=?", encode(s), s.id, s.seq);
    db.update(
        "insert into events(batch_id,seq,op,detail) values(?,?,?,?)",
        s.id,
        s.seq,
        op,
        encode(detail));
  }

  Map<String, Object> audit(Submission s) {
    return Map.of(
        "规则",
        s.check.rule,
        "执行",
        s.execution,
        "映射版本",
        s.version,
        "字段",
        s.mapping,
        "规范化",
        s.check.changes,
        "异常",
        s.check.issues,
        "方法",
        s.prediction.method(),
        "输入",
        s.prediction.mode(),
        "模型版本",
        s.prediction.revision(),
        "算法毫秒",
        s.prediction.ms());
  }

  void check(Submission s) throws Exception {
    s.execution = uid();
    s.check =
        Checks.run(
            s.sheet, s.mapping, s.org, s.previous == 0 ? null : read(s.id, s.previous).check);
  }

  List<String> initial(Matching.Prediction p) {
    return p.columns().stream().map(Matching.Suggest::pick).toList();
  }

  // 别名只能来自有对应说明、人工确认过的 A/B 教学模板。
  void archiveAliases(Submission s) {
    if (!s.builtIn || !s.source.matches("[AB]")) return;
    Map<String, String> aliases = new LinkedHashMap<>();
    for (int i = 0; i < s.mapping.size(); i++)
      if (!s.mapping.get(i).isEmpty())
        aliases.put(s.mapping.get(i), s.sheet.headers().get(i).strip());
    db.update(
        "insert into alias_versions values(?,?,?,?)", s.version, s.id, s.source, encode(aliases));
  }

  Matching.Prediction predict(Submission s, String method, String mode, List<String> confirmed)
      throws Exception {
    Map<String, String> aliases = Map.of();
    if (mode.startsWith("alias-")) {
      require(Set.of("exact", "dice").contains(method), "语义输入不可使用别名");
      String data =
          db.queryForObject(
              "select aliases from alias_versions where version_id=?",
              String.class,
              mode.substring(6));
      aliases =
          json.readValue(
              data, new com.fasterxml.jackson.core.type.TypeReference<Map<String, String>>() {});
    }
    return Matching.predict(s.sheet, method, mode, confirmed, false, aliases);
  }

  @PostMapping("/submit")
  @Transactional(rollbackFor = Exception.class)
  public Submission submit(
      @RequestParam String org,
      @RequestParam String batch,
      @RequestParam String request,
      @RequestParam(defaultValue = "") String example,
      @RequestParam(defaultValue = "") String source,
      @RequestParam(defaultValue = "dice") String method,
      @RequestParam(defaultValue = "all") String mode,
      @RequestParam(required = false) MultipartFile upload)
      throws Exception {
    for (String v : List.of(org, batch, request))
      require(
          !v.isBlank() && v.length() <= 80 && v.equals(v.strip()), "提交方、批次和请求号须为 1–80 字符，无首尾空格");
    var s = new Submission();
    s.org = org;
    s.batch = batch;
    s.request = request;
    s.submitter = org + " · 模拟提交员";
    byte[] bytes;
    s.builtIn = upload == null;
    if (s.builtIn) {
      require(example.matches("[A-Za-z0-9_]+[.](csv|xlsx)"), "请选择教学样例");
      bytes = Files.readAllBytes(examples.resolve(example));
      s.file = example;
    } else {
      bytes = upload.getBytes();
      s.file = upload.getOriginalFilename();
    }
    s.source = source;
    s.id = hash(List.of(org, batch));
    String fingerprint = hash(List.of(bytes, source, s.builtIn, s.file, method, mode));
    // 并发首次提交也先争用同一批次键，避免先查询再创建的竞态。
    db.update(
        "insert into batches values(?,?,?,0,'NEW') on duplicate key update id=id",
        s.id,
        org,
        batch);
    s.previous = current(s.id, true);
    var prior =
        db.queryForList(
            "select seq,fingerprint from submissions where batch_id=? and request_id=?",
            s.id,
            request);
    if (!prior.isEmpty()) {
      require(fingerprint.equals(prior.getFirst().get("fingerprint")), "请求号相同但内容不同");
      return read(s.id, ((Number) prior.getFirst().get("seq")).intValue());
    }
    if (s.previous > 0) {
      var last = read(s.id, s.previous);
      if (last.state.equals("APPROVED")) {
        last.notice = "该批次已入库，新增 0 条";
        return last;
      }
      require(last.state.equals("RETURNED"), "仅退回后可重传，请另建批次");
    }
    s.seq = s.previous + 1;
    s.time = Instant.now().toString();
    s.sheet = Sheet.parse(bytes, s.file, source);
    s.signature = hash(List.of(org, s.sheet.headers(), s.sheet.descriptions(), s.sheet.types()));
    var cached =
        db.queryForList(
            "select version_id,mapping from templates where signature=? order by created desc",
            s.signature);
    s.state = "DRAFT";
    if (!cached.isEmpty()) {
      var t = cached.getFirst();
      s.version = t.get("version_id").toString();
      s.mapping = Arrays.asList(json.readValue(t.get("mapping").toString(), String[].class));
      s.state = "READY";
      s.notice = "已复用确认模板，请检查字段含义";
    } else if (db.queryForObject(
            "select count(*) from templates t join batches b on t.origin=b.id where b.org=?",
            Integer.class,
            org)
        > 0) s.notice = "结构、类型或说明变化，请重新核对映射";
    s.prediction = predict(s, method, mode, s.mapping == null ? List.of() : s.mapping);
    if (s.mapping == null) s.mapping = initial(s.prediction);
    check(s);
    db.update(
        "insert into submissions values(?,?,?,?,?,?)",
        s.id,
        s.seq,
        request,
        fingerprint,
        bytes,
        encode(s));
    save(s, "submit", Map.of("提交人", s.submitter, "文件", s.file, "预检", audit(s)));
    return s;
  }

  record Action(
      String id,
      int seq,
      String execution,
      String op,
      List<String> mapping,
      String method,
      String mode,
      List<Integer> selected,
      String comment,
      long elapsed) {}

  @PostMapping("/act")
  @Transactional(rollbackFor = Exception.class)
  public Submission act(@RequestBody Action a) throws Exception {
    require(current(a.id, true) == a.seq, "旧轮次，已拒绝");
    var s = read(a.id, a.seq);
    require(s.execution.equals(a.execution), "执行编号过期，请刷新");
    if (s.state.equals("APPROVED") && a.op.equals("approve")) return s;
    require(Set.of("READY", "DRAFT").contains(s.state), "该轮已结束");
    var detail = new LinkedHashMap<String, Object>();
    detail.put("操作毫秒", a.elapsed);
    detail.put("执行", a.execution);
    switch (a.op) {
      case "predict", "edit", "confirm" -> {
        detail.put("身份", "模拟接口管理员");
        detail.put("原映射", s.mapping);
        if (a.op.equals("predict")) {
          s.prediction =
              predict(s, a.method, a.mode, s.state.equals("READY") ? s.mapping : List.of());
          s.mapping = initial(s.prediction);
          detail.put("方法", a.method);
        } else s.mapping = a.mapping;
        s.state = "DRAFT";
        s.version = "";
        s.notice = "";
        s.admin = "";
        check(s);
        detail.put("新映射", s.mapping);
        detail.put("新执行", s.execution);
        if (a.op.equals("confirm")) {
          require(s.check.missing.isEmpty(), "必填目标未全部映射");
          s.version = uid();
          s.state = "READY";
          s.admin = "模拟接口管理员";
          db.update(
              "insert into templates(version_id,signature,origin,seq,mapping) values(?,?,?,?,?)",
              s.version,
              s.signature,
              s.id,
              s.seq,
              encode(s.mapping));
          archiveAliases(s);
          detail.put("版本", s.version);
        }
      }
      case "return", "reject" -> {
        require(a.comment != null && !a.comment.isBlank(), "请填写审核意见");
        require(
            a.selected != null
                && a.selected.stream().allMatch(i -> i >= 0 && i < s.check.issues.size()),
            "选择无效");
        s.state = a.op.equals("return") ? "RETURNED" : "REJECTED";
        detail.put("身份", "模拟审核员");
        detail.put("意见", a.comment);
        detail.put("所选问题", a.selected.stream().map(s.check.issues::get).toList());
      }
      case "approve" -> {
        require(s.state.equals("READY") && !s.version.isEmpty(), "请先确认映射");
        var verified = Checks.run(s.sheet, s.mapping, s.org, null);
        require(
            verified.missing.isEmpty()
                && verified.issues.isEmpty()
                && verified.entries.equals(s.check.entries)
                && verified.rule.equals(s.check.rule)
                && s.check.issues.isEmpty(),
            "存在阻断项或校验结果已变化");
        detail.put("身份", "模拟审核员");
        db.update(
            "insert into receipts(batch_id,seq,execution,reviewer) values(?,?,?,?)",
            s.id,
            s.seq,
            s.execution,
            "模拟审核员");
        for (var r : verified.entries)
          db.update(
              "insert into official values(?,?,?,?)",
              hash(r.key()),
              s.id,
              r.row(),
              encode(r.values()));
        s.state = "APPROVED";
      }
      default -> throw new IllegalArgumentException("未知操作");
    }
    if (Set.of("edit", "confirm", "predict").contains(a.op)) detail.put("复检", audit(s));
    save(s, a.op, detail);
    return s;
  }

  @PostMapping(value = "/reset/{id}", consumes = "application/json")
  @Transactional(rollbackFor = Exception.class)
  public void reset(@PathVariable String id) throws Exception {
    require(demo(), "仅 H2 教学库可重置");
    for (int i = current(id, true); i > 0; i--) require(read(id, i).builtIn, "含外部文件，禁止重置");
    db.update("delete from alias_versions where origin=?", id);
    db.update("delete from templates where origin=?", id);
    for (String table : List.of("official", "receipts", "events", "submissions"))
      db.update("delete from " + table + " where batch_id=?", id);
    db.update("delete from batches where id=?", id);
  }
}
