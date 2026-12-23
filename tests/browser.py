"""从仓库根目录运行。仅连接此脚本创建的临时 H2 库。"""

from playwright.sync_api import sync_playwright
from pathlib import Path
import json, os, subprocess, sys, time, urllib.request, socket, tempfile, shutil

base = "http://127.0.0.1:8093"


def free(port):
    with socket.socket() as s:
        s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        s.bind(("127.0.0.1", port))


free(8093)
free(8765)


def wait_for(url):
    for _ in range(120):
        try:
            with urllib.request.urlopen(url, timeout=1) as r:
                return json.load(r)
        except OSError:
            time.sleep(0.2)
    raise TimeoutError(url)


def click(text):
    page.get_by_role("button", name=text, exact=True).click()
    idle()


def idle():
    page.locator(".busy").wait_for(state="hidden")
    assert not page.locator("[role=alert]").count(), page.locator("body").inner_text()[:450]


def body():
    return page.locator("body").inner_text()


def reset():
    click("系统信息")
    if not page.locator(".dev").evaluate("el=>el.open"):
        page.locator(".dev summary").click()
    page.once("dialog", lambda d: d.accept())
    click("重置此教学批次")
    assert not wait_for(base + "/api/info")["batches"]


def receive(file, upload=False):
    page.get_by_placeholder("请输入检测机构名称").fill("检测中心")
    if upload:
        page.locator("input[type=file]").set_input_files("demo_seed/data/examples/" + file)
        click("接收并预检")
    else:
        click("系统信息")
        if not page.locator(".dev").evaluate("el=>el.open"):
            page.locator(".dev summary").click()
        page.get_by_label("测试样例").select_option(file)
        click("导入测试文件")
    assert file in body()


def configure(src):
    # 只在浏览器中扮演人工配置。推理服务从未接收评测文件。
    truth = json.loads(
        Path("demo_seed/evaluation/" + src + ".gold.json").read_text(encoding="utf8")
    )
    for x in truth:
        v = "" if x["gold"] == "NONE" else x["gold"]
        el = page.get_by_label("列" + str(x["position"]), exact=True)
        if el.input_value() != v:
            el.select_option(v)
            idle()
    click("整套确认")


def back():
    page.locator("tbody input[type=checkbox]").first.check()
    page.get_by_placeholder("退回或终止", exact=False).fill("请按原件更正")
    click("退回更正")
    assert "已退回" in body()
    click("上传更正 →")


def check_size():
    assert page.evaluate("document.documentElement.scrollWidth<=innerWidth")


def run(p):
    global page
    browser = p.chromium.launch(
        executable_path=os.getenv("CHROME") or shutil.which("chromium"), args=["--disable-quic"]
    )
    ctx = browser.new_context(viewport={"width": 1366, "height": 800})
    external = []
    errors = []

    def route(r):
        if r.request.url.startswith(base + "/"):
            r.continue_()
        else:
            external.append(r.request.url)
            r.abort()

    ctx.route("**/*", route)
    page = ctx.new_page()
    page.set_default_timeout(6000)
    page.on("pageerror", lambda e: errors.append(str(e)))
    page.goto(base)
    page.get_by_text("检查模型").wait_for()
    idle()
    assert not wait_for(base + "/api/info")["batches"]
    assert not page.get_by_placeholder("请输入检测机构名称").input_value()
    assert page.get_by_role("button", name="接收并预检").is_disabled()
    import re

    assert re.fullmatch(r"JC-\d{8}-001", page.get_by_label("业务批次号").input_value())
    assert all(x not in body() for x in ["教学", "请求号", "模拟", "A_r1", "开发测试", "H2"])
    print("Empty start, blank organization, batch number and upload guard OK")
    check_size()
    assert "未连接" in body()
    assert page.locator("option[value=bge]").is_disabled()
    with tempfile.TemporaryDirectory() as tmp:
        shutil.copytree("demo_seed/config", tmp + "/demo_seed/config")
        service = subprocess.Popen(
            [sys.executable, str(Path("model/server.py").resolve())], cwd=tmp
        )
        try:
            assert not wait_for("http://127.0.0.1:8765/health")["ok"]
            click("检查模型")
            page.get_by_text("权重缺失").first.wait_for()
        finally:
            service.terminate()
            service.wait()
    click("检查模型")
    print("T08 stopped + missing OK")
    click("分布实验")
    for v in ["0.2782", "0.1173", "0.0000", "0.3083"]:
        assert v in body(), body()[-200:]
    page.locator("dialog.experiment button").first.click()
    print("T07 OK")
    receive("A_r1.csv")
    configure("A")
    assert "UNIT_CONFLICT" in body() and "DUPLICATE" in body()
    assert page.get_by_text("批准整批入库").is_disabled()
    back()
    receive("A_r2.csv")
    assert "仍存在" in body() and "已解决" in body()
    back()
    receive("A_r3.csv")
    assert "规则检查通过" in body()
    click("批准整批入库")
    click("追溯第 2 行")
    assert "模拟审核员" in body() and "第 1 轮" in body()
    assert page.locator("a[download]").count() == 3
    check_size()
    print("T04, T10 UI approval + trace OK")
    reset()
    for src in "ABCD":
        receive(src + "_normal." + ("xlsx" if src in "BD" else "csv"))
        if src in "BD":
            assert "接近或并列" in body()
        configure(src)
        assert "规则检查通过" in body()
        assert page.locator("section:visible").last.locator("tbody tr").count() == 4
        check_size()
        reset()
    print("T01, T02, T06 UI OK")
    receive("A_format.csv")
    configure("A")
    for v in ["３５．７", "伏特", "安培", "35.7"]:
        assert v in body()
    page.get_by_text("查看原值").click()
    reset()
    print("T03 OK")
    for src in "AB":
        for kind, code in zip(
            ["missing", "type", "range", "date", "unit", "duplicate", "inconsistent"],
            [
                "REQUIRED",
                "INVALID_DECIMAL",
                "OUT_OF_RANGE",
                "INVALID_DATE",
                "UNIT_CONFLICT",
                "DUPLICATE",
                "REPORT_CONFLICT",
            ],
        ):
            receive(src + "_" + kind + (".csv" if src == "A" else ".xlsx"))
            configure(src)
            assert code in body(), kind
            reset()
    print("T05 14 cases OK")
    receive("A_normal.csv", True)
    configure("A")
    old = ctx.new_page()
    old.goto(base)
    old.locator("select[aria-label=切换批次] option").nth(1).wait_for(state="attached")
    old.get_by_label("切换批次").select_option(index=1)
    old.wait_for_selector("footer")
    page.get_by_placeholder("退回或终止", exact=False).fill("请再次核对")
    click("退回更正")
    click("上传更正 →")
    receive("A_r3.csv")
    old.get_by_text("批准整批入库").click()
    assert "旧轮次" in old.locator("[role=alert]").inner_text()
    click("批准整批入库")
    click("＋ 新建批次")
    assert not page.get_by_placeholder("请输入检测机构名称").input_value()
    receive("B_normal.xlsx", True)
    configure("B")
    assert "规则检查通过" in body()
    assert not errors and not external, (errors, external)
    print("T09 stale UI blocked, local upload OK. External requests:", len(external))
    browser.close()


with tempfile.TemporaryDirectory() as tmp:
    with open(tmp + "/server.log", "w") as log:
        server = subprocess.Popen(
            [
                "java",
                "-jar",
                "target/trace-1.jar",
                "--server.port=8093",
                "--spring.datasource.url=jdbc:h2:mem:browser;MODE=MySQL;DATABASE_TO_LOWER=TRUE",
                "--spring.profiles.active=demo",
            ],
            stdout=log,
            stderr=log,
        )
        try:
            wait_for(base + "/api/info")
            with sync_playwright() as p:
                run(p)
        finally:
            server.terminate()
            server.wait()
