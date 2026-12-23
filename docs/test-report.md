# 开题 Demo 验收记录

## 界面与更新改版回归

Linux JDK 21 离线构建再次通过 15 项 JUnit 测试。Chromium 自动化检查空库首次打开不导入数据，提交方为空、批次格式为 JC-yyyyMMdd-001、无文件时禁用提交，首页不显示教学标签、请求号或模拟角色字样。原有测试改用“系统信息 → 开发测试”显式选择样例，另走真实文件选择控件上传 CSV 和 XLSX。通过三轮重交、整批批准、历史追溯、旧窗口拒绝、四种来源和 14 个异常样例。以下为原版基线。云端未下载模型，未用模拟分数代替真实 BGE 测试。Windows 脚本的机器环境差异、个人模型状态和升级前的数据备份请按 [更新说明](windows.md) 复核。

## 范围与方法

Linux x86_64，CPU 配额 4 核，内存上限 32 GiB，OpenJDK 21.0.13、Maven 3.9.9、Python 3.12.14、Node 24.22.3。原仓库只有 demo_seed。云机预装 Java 运行时，补装了编译工具和 Maven。未发现 MySQL 服务端、客户端或现有模型目录。业务测试采用 H2，前端用本机 Chromium 和 Python Playwright 1.62.0，1366 × 800。没有申请云资源。

JUnit 的每个测试前清空隔离内存库全部业务表。各测试显式配置正确映射，预测另测。浏览器脚本启动单独进程和 H2 内存库，每种独立样例结束清除教学批次并断言批次为空；三轮重交、旧页面验证各自保留相应上下文。测试脚本可读 evaluation，运行代码不读取它。浏览器通过实际下拉框补齐字段，再确认整套。自动化操作时间不代表真实用户耗时。

| 项目 | 结果 | 核对内容 |
| --- | --- | --- |
| T01 | 通过 | A 的 CSV 和 B 的 XLSX 分别映射 12 个字段，各 4 行，零错误 |
| T02 | 通过 | C 改名重排后，4 行各字段、业务键和 A 相等。浏览器验证配置完成可预检，逐值比较由 JUnit 完成 |
| T03 | 通过 | K2 由“ ３５．７ ”变为 35.7，L2、L3 分别由伏特、安培变为 V、A。原件逐字节相同 |
| T04 | 通过 | 同批 2 → 1 → 0，第二轮显示同键行数 2 → 1。复用同一版本，批准前 0 明细、0 凭证，批准后 4 明细、1 凭证，再交新增 0 |
| T05 | 通过 | 14 份异常文件均从浏览器提交并确认，JUnit 检查错误码、坐标和关联行，见下表 |
| T06 | 字典、字符与人工配置通过 | B 第 9 列是计量单位，D 第 4 列是检测单位。两种方法都未自动确定这两个目标。人工补选后均无阻断。未测 BGE |
| T07 | 通过 | Java 使用全部 60 对 120 个电压样本，按额定、实测顺序，甲为 0.2781667、0.1172500 V，乙为 0、0.3082500 V。与 Python 基准误差均小于 0.0001 V |
| T08 | 通过 | 真实停止模型进程、启动无权重的本地服务，两种状态提示不同，模型选项禁用。其余导入、手动映射、校验、历史和距离查询可用 |
| T09 | H2 通过 | 浏览器双窗口旧轮被拒。JUnit 验证旧执行编号、重复提交、同号异内容、重复及双线程批准。测试库临时加 CHECK 限制源行 4，使第 3 条插入失败；整批回滚，0 明细、0 凭证且仍待审，移除限制后重试成功 |
| T10 | 核心链路通过，离线 BGE 未测 | 进程级限制下，页面导入、改选、确认、退回、重交、入库和追溯均成功，页面外部请求 0。另在空目录解压后启动及重启 H2 文件库，校验原件和执行号 |

### 异常定位

| 类别 | 错误码 | A | B |
| --- | --- | --- | --- |
| 缺项 | REQUIRED | B2 | C2 |
| 类型 | INVALID_DECIMAL | K2 | H2 |
| 越界 | OUT_OF_RANGE | K2 | H2 |
| 无效日期 | INVALID_DATE | G2 | K2 |
| 单位 | UNIT_CONFLICT | L2 | I2 |
| 重复 | DUPLICATE | I6 关联行 2 | F6 关联行 2 |
| 关联 | DATE_ORDER 和 REPORT_CONFLICT | H3 关联行 2 | L3 关联行 2 |

A_r1 的第 6 行关联行 3，与单项重复文件的构造不同。初次测试因混淆这两份文件，以及直接访问 Spring 代理字段而出现 1 个断言失败、2 个测试错误。核对原件、分开断言并独立注入 JdbcTemplate 后通过。初次浏览器检查模型状态时读到了刷新前的文本，改为等待健康检查完成后重测。未更改任何教学样例、规则或参考答案。

### 实际预测

无开发别名，每份表有 14 列，其中 12 列应建立映射。下表为“正确预填数 / 总预填数”。0/0 表示未预填任何列。未预填列不能算作匹配成功。

| 来源 | 精确字典 | 字符 Dice |
| --- | --- | --- |
| A | 11 / 11 | 11 / 11 |
| B | 1 / 1 | 5 / 5 |
| C | 0 / 0 | 6 / 6 |
| D | 0 / 0 | 6 / 6 |

“产品型号”在字面比较中发生并列，设备型号需补选。“单位”对生产单位、检测单位、计量单位的 Dice 都是 0.6667，精确字典完全未命中。以上属于小规模教学样例的实际输出，不能据此声称准确率 100%。A、B 是开发来源，C 是重排检查，D 是验证来源，未提供独立 E。

## 复现

在源码根目录执行。首次构建需联网，重复构建本次使用 Maven 离线模式。浏览器测试前释放 8093、8765，空包测试使用 8097。

```bash
python -m pip install openpyxl==3.1.5 playwright==1.62.0
python -B demo_seed/tools/check_data.py
python -B demo_seed/tools/column_distance.py
mvn package
mvn -o package
# Linux，使用已安装的 Chromium，也可设置 CHROME 为实际可执行文件路径
gcc -shared -fPIC tests/loopback.c -o /tmp/loop.so -ldl
LD_PRELOAD=/tmp/loop.so python -u tests/browser.py
python scripts/bundle.py
LD_PRELOAD=/tmp/loop.so python tests/package_smoke.py
```

环境禁止 unshare 创建网络命名空间。测试改用 LD_PRELOAD 让应用和浏览器测试进程的 libc connect 拒绝非回环 IPv4、IPv6 地址，探测 192.0.2.1:443 得到 EACCES。浏览器另关闭 QUIC，并通过 Playwright 路由只允许本机测试地址。此为应用级断网验证，未关闭整台云机网络，无法覆盖绕开 libc 的所有系统调用。

### 最终输出摘录

```text
数据检查通过。22 个业务样例，3 张 120 行来源表，240 行标准参考表，2 张同量纲探针表。
参数甲 额定值 0.2782 V  实测值 0.1173 V 距离最近 实测值
参数乙 额定值 0.0000 V  实测值 0.3083 V 距离最近 额定值
Tests run: 15, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
T08 stopped + missing OK
T07 OK
T04, T10 UI approval + trace OK
T01, T02, T06 UI OK
T03 OK
T05 14 cases OK
T09 stale UI blocked, local upload OK. External requests: 0
Empty database: 22 examples, A_r1 2 issues
H2 file retained execution and original after restart
```

## 未验证与边界

- Hugging Face 模型清单请求遭网络代理拒绝，HTTP 403。torch 2.7.1+cpu、sentence-transformers 4.1.0 已安装并成功导入，pip check 通过。未取得权重，未执行真实 BGE 编码、语义融合换序、离线模型性能或准确率测试。没有用模拟分数替代。
- 云端没有 Windows 或 MySQL。本次未运行 PowerShell、Windows 离线安装、MySQL 脚本及其并发测试。完整认证、真实机构数据、混合分组自动拆表、大表压测和模型微调未覆盖。
- 模板复用依据结构、说明和粗粒度类型。未提供说明且值类型未变的含义漂移仍需人工复核。人工时长按页面装载到操作之间的时间统计，包含用户停留时间。
