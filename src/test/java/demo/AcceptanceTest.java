package demo;

import static demo.Sheet.*;
import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.jdbc.Sql;

@SpringBootTest(
    properties = "spring.datasource.url=jdbc:h2:mem:accept;MODE=MySQL;DATABASE_TO_LOWER=TRUE")
@Sql(
    statements = {
      "delete from official",
      "delete from receipts",
      "delete from events",
      "delete from alias_versions",
      "delete from templates",
      "delete from submissions",
      "delete from batches"
    })
class AcceptanceTest {
  @Autowired App app;
  @Autowired org.springframework.jdbc.core.JdbcTemplate db;

  App.Submission submit(String file, String batch, String request) throws Exception {
    String src = file.substring(0, 1);
    return app.submit(
        "模拟",
        batch,
        request,
        file + (src.matches("[BD]") ? ".xlsx" : ".csv"),
        src,
        "dice",
        "all",
        null);
  }

  List<String> gold(String src) {
    List<String> m = new ArrayList<>();
    for (var x : config("evaluation/" + src + ".gold.json")) {
      String id = x.get("gold").asText();
      m.add(id.equals("NONE") ? "" : id);
    }
    return m;
  }

  App.Submission act(App.Submission s, String op) throws Exception {
    return app.act(
        new App.Action(
            s.id, s.seq, s.execution, op, s.mapping, "dice", "all", List.of(), "退回重检", 0));
  }

  App.Submission mapped(String file) throws Exception {
    var s = submit(file, file, "req");
    s.mapping = gold(s.source);
    return act(s, "confirm");
  }

  void count(int rows, int receipts) {
    assertEquals(rows, db.queryForObject("select count(*) from official", Integer.class));
    assertEquals(receipts, db.queryForObject("select count(*) from receipts", Integer.class));
  }

  @Test
  void T01() throws Exception {
    for (String file : List.of("A_normal", "B_normal")) {
      var c = mapped(file).check;
      assertEquals(4, c.entries.size());
      assertTrue(c.issues.isEmpty());
      assertTrue(c.entries.stream().allMatch(x -> x.values().size() == 12));
    }
  }

  @Test
  void T02() throws Exception {
    assertEquals(mapped("A_normal").check.entries, mapped("C_normal").check.entries);
  }

  @Test
  void T03() throws Exception {
    var s = mapped("A_format");
    assertEquals(
        List.of("K2", "L2", "L3"), s.check.changes.stream().map(Checks.Change::cell).toList());
    assertEquals(
        List.of("35.7", "V", "A"), s.check.changes.stream().map(Checks.Change::value).toList());
    assertEquals(
        List.of(" ３５．７ ", "伏特", "安培"), s.check.changes.stream().map(Checks.Change::raw).toList());
    assertArrayEquals(
        Files.readAllBytes(root.resolve("data/examples/A_format.csv")),
        app.original(s.id, 1).getBody());
  }

  @Test
  void T04() throws Exception {
    var one = mapped("A_r1");
    assertEquals(3, one.check.issues.getLast().related());
    assertEquals(2, one.check.issues.size());
    assertThrows(IllegalArgumentException.class, () -> act(one, "approve"));
    act(one, "return");
    var two = submit("A_r2", "A_r1", "2");
    assertEquals(1, two.check.issues.size());
    assertTrue(two.check.delta.toString().contains("2 → 1"));
    act(two, "return");
    var three = submit("A_r3", "A_r1", "3");
    assertEquals(0, three.check.issues.size());
    assertEquals(one.version, three.version);
    count(0, 0);
    act(three, "approve");
    count(4, 1);
    assertEquals("APPROVED", submit("A_r3", "A_r1", "4").state);
    count(4, 1);
  }

  @Test
  void T05() throws Exception {
    String[] cases = {"missing", "type", "range", "date", "unit", "duplicate", "inconsistent"};
    String[] codes = {
      "REQUIRED",
      "INVALID_DECIMAL",
      "OUT_OF_RANGE",
      "INVALID_DATE",
      "UNIT_CONFLICT",
      "DUPLICATE",
      "DATE_ORDER"
    };
    for (String src : List.of("A", "B")) {
      var positions =
          (src.equals("A") ? "B2 K2 K2 G2 L2 I6 H3" : "C2 H2 H2 K2 I2 F6 L3").split(" ");
      for (int i = 0; i < cases.length; i++) {
        var file = src + "_" + cases[i];
        var list = mapped(file).check.issues;
        assertEquals(i == 6 ? 2 : 1, list.size(), file);
        assertEquals(codes[i], list.getFirst().code());
        for (var x : list) assertEquals(positions[i], x.cell(), file);
        if (i == 5) assertEquals(2, list.getFirst().related());
        if (i == 6) assertEquals("REPORT_CONFLICT", list.getLast().code());
      }
    }
  }

  @Test
  void T06() throws Exception {
    for (String src : List.of("A", "B", "C", "D")) {
      var s = mapped(src + "_normal");
      var truth = gold(src);
      for (String method : List.of("exact", "dice")) {
        var p = Matching.predict(s.sheet, method, "all", List.of(), false);
        int valid = 0, correct = 0;
        for (int i = 0; i < truth.size(); i++) {
          var x = p.columns().get(i);
          if (!x.pick().isEmpty()) {
            valid++;
            if (x.pick().equals(truth.get(i))) correct++;
          }
          if (s.sheet.headers().get(i).equals("单位")) System.out.println(src + " 单位 " + x);
        }
        System.out.printf(
            "%s %s prefilled=%d correct=%d total=%d%n", src, method, valid, correct, truth.size());
      }
      assertTrue(s.check.issues.isEmpty());
      if (src.matches("[BD]"))
        assertEquals(
            src.equals("B") ? "unit" : "lab", s.mapping.get(s.sheet.headers().indexOf("单位")));
    }
  }

  @Test
  void T07() throws Exception {
    var m = json.valueToTree(Matching.voltage(""));
    double[][] expect = {{.2782, .1173}, {0, .3083}};
    for (int i = 0; i < 2; i++)
      for (int j = 0; j < 2; j++)
        assertEquals(
            expect[i][j],
            m.get("rows").get(i).get(j == 0 ? "rated" : "measured").doubleValue(),
            .0001);
  }

  @Test
  void T08_manual() throws Exception {
    var s = mapped("B_normal");
    assertEquals("dice", s.prediction.method());
    assertTrue(s.check.issues.isEmpty());
    assertNotNull(app.history(s.id));
  }

  @Test
  void T09() throws Exception {
    var s = mapped("A_r1");
    act(s, "return");
    var t = submit("A_r3", "A_r1", "2");
    assertThrows(IllegalArgumentException.class, () -> act(s, "approve"));
    var latest = act(t, "confirm");
    assertThrows(IllegalArgumentException.class, () -> act(t, "approve"));
    assertEquals(latest.execution, submit("A_r3", "A_r1", "2").execution);
    assertThrows(IllegalArgumentException.class, () -> submit("A_r2", "A_r1", "2"));
    db.execute("alter table official add constraint third_write check(source_row <> 4)");
    try {
      assertThrows(DataIntegrityViolationException.class, () -> act(latest, "approve"));
      count(0, 0);
      assertEquals("READY", app.read(latest.id, 2).state);
    } finally {
      db.execute("alter table official drop constraint third_write");
    }
    act(latest, "approve");
    act(latest, "approve");
    count(4, 1);
  }

  @Test
  void preserveCoordinates() throws Exception {
    var s = Sheet.parse("X,X\n\n1,2".getBytes(), "file.csv", "");
    assertEquals(List.of("X", "X"), s.headers());
    assertEquals("2", s.rows().get(1).get(1));
    assertThrows(
        IllegalArgumentException.class, () -> Sheet.parse("X,X\n1,2".getBytes(), "x.csv", "A"));
  }

  @Test
  void rejectAndProtectUpload() throws Exception {
    var file = new MockMultipartFile("upload", "x.csv", "text/csv", "a,b\n1,2".getBytes());
    var s = app.submit("提交", "测试", "r", "", "", "exact", "name", file);
    act(s, "reject");
    assertThrows(
        IllegalArgumentException.class,
        () -> app.submit("提交", "测试", "new", "", "", "exact", "name", file));
    assertThrows(IllegalArgumentException.class, () -> app.reset(s.id));
  }

  @Test
  void aliasIsExplicitAndVersioned() throws Exception {
    var s = mapped("B_normal");
    var plain = app.predict(s, "exact", "name", List.of());
    var configured = app.predict(s, "exact", "alias-" + s.version, List.of());
    assertEquals("", plain.columns().get(0).pick());
    assertEquals(s.mapping, app.initial(configured));
    mapped("D_normal");
    assertEquals(1, db.queryForObject("select count(*) from alias_versions", Integer.class));
  }

  @Test
  void concurrentApproval() throws Exception {
    var s = mapped("A_normal");
    try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
      var a = pool.submit(() -> act(s, "approve"));
      var b = pool.submit(() -> act(s, "approve"));
      assertEquals("APPROVED", a.get().state);
      assertEquals("APPROVED", b.get().state);
    }
    count(4, 1);
  }

  @Test
  void groupingAndSampling() throws Exception {
    var probe = Matching.read("probe/A_120.csv");
    assertFalse(Matching.context(probe, gold("A"), false).reason().isEmpty());
    assertTrue(
        Matching.context(Matching.read("examples/A_normal.csv"), gold("A"), false)
            .reason()
            .contains("不足"));
    assertEquals(128, Matching.numbers(Collections.nCopies(180, "37")).size());
    assertEquals(2.0, Matching.w1(List.of(0.), List.of(1., 2., 3.)), 1e-10);
  }

  @Test
  void concurrentSubmission() throws Exception {
    try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
      var a = pool.submit(() -> submit("A_normal", "same", "req"));
      var b = pool.submit(() -> submit("A_normal", "same", "req"));
      assertEquals(a.get().execution, b.get().execution);
      assertEquals(1, db.queryForObject("select count(*) from submissions", Integer.class));
    }
  }
}
