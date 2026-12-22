# 溯检 · 检测数据接收、纠错与溯源管理系统

本科开题用的单机教学 Demo。仅使用模拟数据。无模型时仍可完成 CSV/XLSX 接收、映射、纠错、退回、重交、整批审批、原件追溯与电压分布实验。

- [Windows 双击启动及保留原数据库更新](docs/windows.md)
- [五分钟操作稿](docs/demo.md)
- [算法、接口与数据库入门](docs/guide.md)
- [T01–T10 实测记录与限制](docs/test-report.md)

## 在 Windows 上运行

推荐从 Actions 下载 trace-windows 后双击 start-demo.bat。已有旧版时按 [增量操作说明](docs/windows.md) 使用 trace-update 和 update-demo.bat。stop-demo.bat 只管理这些脚本创建的服务。

**已拿到 trace-demo.zip** 时将它完整解压到可写目录。安装 64 位 Java 21，检查 `java -version`。在有 `demo_seed` 和 `target` 的目录打开 PowerShell，运行

```powershell
java -jar target/trace-1.jar --spring.profiles.active=demo
```

也可使用 `.\scripts\start.ps1`。浏览器访问 http://127.0.0.1:8080/ 。首次打开不会写入样例，可直接上传或从“系统信息 → 开发测试”手动导入。前后端共享一个进程，关闭时按 Ctrl+C。使用预构建包演示基本流程无需 Maven、Node、Python、网络或 GPU。

**从完整源码构建** 时先安装 JDK 21、Maven 3.9.9，配置 JAVA_HOME 和 PATH。首次构建须联网下载 Maven 依赖。在仓库根目录执行

```powershell
mvn -v
mvn package
.\scripts\start.ps1
```

若系统限制脚本执行，直接使用上面的 java 命令。若从 Git 获得源码，target 被忽略，需要自行构建。要把核心运行文件搬到另一台机器，构建完成后用 Python 3 运行 `python scripts/bundle.py`，生成 `target/trace-demo.zip`。运行包排除了源码测试、evaluation、权重和本地数据库，复现实验请使用完整源码。

## Linux / 云端

```bash
# 在项目根目录，JDK 21 与 Maven 已在 PATH
mvn package
sh scripts/start.sh
# 另一个终端
curl -f http://127.0.0.1:8080/api/info
curl -f http://127.0.0.1:8080/api/health
curl -f http://127.0.0.1:8080/api/voltage
```

Vue 3.5.13 由 WebJar 随 Spring Boot 3.4.5 一起打包。前端位于 src/main/resources/static，修改后重新构建并重启。POI 5.4.1 和 Commons CSV 1.14.0 读取原件。仅支持 UTF-8 CSV、第一行有表头的单工作表 XLSX，不接受合并格、公式、错误单元格，限制 3 MB、2000 行、64 列。源坐标按工作表行或 CSV 记录计，空行留位，重复表头按位置区分。Excel 日期按日期类型解析，需保留前导零的编号建议用文本单元格。检查文件用的 openpyxl 独立于运行程序。

## 可选的本地 CPU 语义匹配

模型为 BAAI/bge-small-zh-v1.5。当前演示包未附权重。下载脚本首次按 main 解析实际提交号，写入 models/bge-small-zh-v1.5/revision.txt。可传入此 SHA 在干净目录复现版本。仅在准备阶段访问 PyPI、PyTorch CPU 源和 Hugging Face 官方模型仓库及其文件分发域名。请遵守模型许可证。仅从可信源准备文件。

Windows 64 位 Python 3.12，在有网络时执行第一条。第二条在单独的终端离线执行。
```powershell
.\scripts\prepare-model.ps1
.\scripts\start.ps1 -Model
```

Linux x86_64 使用 Python 3.12 及 venv。
```bash
sh scripts/prepare-model.sh
sh scripts/start.sh model
```

两个准备脚本都创建 .venv，安装 torch 2.7.1+cpu 和 model/requirements.txt，再运行 model/download.py。若目标机无法访问模型站点，可以在可联网机器运行准备脚本后复制整个 models/bge-small-zh-v1.5 目录。Python 虚拟环境不可跨平台拷贝。完全离线安装时，在相同系统、架构、Python 版本的联网机器先准备依赖包。例如 Windows 使用

```powershell
py -3.12 -m pip download --only-binary=:all: --dest wheels --index-url https://download.pytorch.org/whl/cpu --no-deps torch==2.7.1+cpu
py -3.12 -m pip download --only-binary=:all: --dest wheels --find-links wheels -r model/requirements.txt
# 将 wheels 和上述模型目录拷贝到目标机，在目标项目根目录执行
py -3.12 -m venv .venv
.\.venv\Scripts\python.exe -m pip install --no-index --find-links wheels -r model/requirements.txt
.\.venv\Scripts\python.exe model/server.py
```

运行时只监听 127.0.0.1:8765，设置 HF_HUB_OFFLINE、TRANSFORMERS_OFFLINE、local_files_only=True、trust_remote_code=False，运行时无下载逻辑。检查 `http://127.0.0.1:8765/health` 或主程序的 `/api/health`。只有 ok 为 true 且有 revision 时才继续验证真实推理。在主界面点“检查模型”，新建模板，选 BGE 语义，勾选所需输入模式并提交，再打开分布实验切换两种方法。健康检查只代表模型加载状态。若加载失败，保留字典、Dice、人工确认和独立 W1 实验。不要把预训练模型称为自己训练的模型。

## 数据库与重置

- 默认 demo 配置在 local/demo.mv.db 建 H2 文件库，MySQL 兼容模式。启动时自动执行 [schema.sql](src/main/resources/schema.sql)。首次启动不需要手工建表。
- “系统信息 → 开发测试 → 重置此教学批次”需确认，只允许 H2 中所有轮次均来自内置样例的单个批次，连带删除该批次原件、模板、别名、日志、凭证和正式数据。其它批次的快照保留。外部上传无此入口。要干净地重演，停服后把整个 local 文件夹改名备份。新建批次不会绕过同一提交方下的业务键唯一性。
- 可选 MySQL 8 使用隔离空库，先执行 `CREATE DATABASE trace_demo CHARACTER SET utf8mb4 COLLATE utf8mb4_bin;`。为该库配置最小建表及读写权限的专用用户。在当前进程环境中设置 DB_URL（例如 jdbc:mysql://127.0.0.1:3306/trace_demo）、DB_USER、DB_PASSWORD。使用 `java -jar target/trace-1.jar --spring.profiles.active=mysql`。该配置不自动导入 A_r1，无重置入口。MySQL 尚未实测，切勿连接真实业务库。
- 模拟角色切换仅用于展示。没有登录认证、后端角色授权、数据脱敏、审计防篡改、跨机构权限隔离或撤销流程。仅限本机教学，禁止上传真实敏感资料。

## 排查

本次 Java 进程空载约 216 MiB RSS，浏览器测试时曾观察到约 319 MiB，均为单次观测。Python CPU 依赖环境约 1.3 GiB 磁盘，实际权重内存与延迟尚未测量。端口占用可加 `--server.port=8088`，同步修改浏览器地址。数据库锁通常说明已有进程占用同一文件。找不到配置时检查运行目录与 demo_seed 目录名。未启用模型时模型状态提示属于预期。改表头后如说明不符请选“不使用说明”。重复业务键导致批准失败时，本次事务会回滚，先查看既有正式记录。若方向相同、表头与内容类型均相同而业务含义变化，需人工点击“复核映射”，程序无法推知未提供的新定义。
