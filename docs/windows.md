# Windows 11 更新与录制

## 已装 Java 21 仍提示版本错误

仅下载最新构建的 **trace-launcher**，将三个 bat 文件和 scripts 子目录合并到原项目，确认替换 scripts/demo.ps1。之前执行更新失败时，保留 incoming 文件夹，再双击 update-demo.bat。已完成更新时双击 start-demo.bat。

启动器会跳过其它版本并显示实际选择的 java.exe 路径。它只对本次脚本及其子进程设置 JAVA_HOME，不改系统设置。若 JDK 安装在自定义位置，在项目 local 文件夹新建 java-home.txt，用 UTF-8 保存一行实际的 JDK 21 根目录，例如 D:\Java\jdk-21。确认该目录下有 bin\java.exe，源码构建还需要 bin\javac.exe。不要将示例路径原样填入，除非它确实是安装位置。

## 已有数据库和 BGE 时，只下载 trace-update

1. 在 GitHub 的 [Actions 页面](https://github.com/Josephine-LiMin/detection-data-traceability/actions/workflows/windows.yml) 选择分支 codex/opening-demo 最新一次绿色构建。登录后在页面底部 Artifacts 下载 **trace-update**，无需再下载模型。压缩包是运行文件更新，不会同步 Java 源代码。
2. 第一次升级先在原 Java 窗口按 Ctrl+C，确认已结束。备份整个 local 目录，里面的 H2 数据库包含历史和上传的原件。BGE 窗口可以保持运行。后续由脚本启动的 Java 可自动更新。
3. 在资源管理器中解压，找到包含三个 bat 文件的目录。把**里面的文件和子目录**复制到原项目根目录，与原来的 demo_seed、models、local、target 同级，合并同名目录，替换包内同名文件。确认出现 incoming/trace-1.jar 和同名 .sha256 文件。不要在解压出的另一层目录启动。
4. 双击 **update-demo.bat**。检测到 incoming 时校验 JAR，保留旧版，再替换程序。相同内容不重启。健康的 BGE 会继续工作。首次替换了 model/server.py 后，原进程仍使用旧代码，如需显示单独的推理耗时，请在合适时机自行关闭原 BGE 窗口，再双击 start-demo.bat。旧模型服务仍可返回分数与总耗时。
5. 以后双击 **start-demo.bat**，等网页打开。必要时按 Ctrl+F5。点击“历史批次”可以找到过去的记录。双击 **stop-demo.bat** 只通知本项目脚本启动并核实过的进程退出。手动启动的窗口请自行按 Ctrl+C。

所有操作都从 bat 所在目录开始。Java 需为 21，模型服务依次查找项目 .venv、用户主目录 .venv 的 Scripts/python.exe。模型文件在 models/bge-small-zh-v1.5，需要保留 revision.txt 和权重。启动器不下载模型，不安装依赖。

## 其他下载选择

- 新电脑安装 Java 21，下载 **trace-windows** 完整运行包，解压后双击 start-demo.bat。未配模型时可先用字典或 Dice。完整包没有个人数据和模型。
- 已有新版启动器，且仅 Java / 前端变化时，也可下载 **trace-jar**。先停 Java，把解压出的 trace-1.jar 替换到 target 下再启动。想让 BGE 保持运行时，优先选 trace-update。
- 有 Maven 3.9.9 和完整源码时，先同步最新源码或把 GitHub 源码 ZIP 内的文件覆盖到原项目。再双击 update-demo.bat。没有 incoming/trace-1.jar 时它会检查 JAVA_HOME、JDK 21 和 Maven，在 local/launcher 下的独立目录执行离线测试和构建。该脚本不会执行 git pull。若缓存不齐，按提示在独立构建目录联网执行一次 mvn package 后重试。旧版仍保留。纯运行包没有 pom.xml，后续请使用增量包。
- 不要删除 local、models、.venv 或覆盖自定义文件。更新前结束审批操作。若 8080 或 8765 属于其它程序，脚本不会按端口强杀。日志、启动记录及旧 JAR 位于 local/launcher。若自动恢复失败，先停止服务，从 previous-*.jar 中选最近一次已知可用版本复制回 target/trace-1.jar。数据库请使用自行保留的停服备份。
- 若下载的脚本被 Windows 拦截，请先核对来源与内容。仅对可信的压缩包在属性中解除锁定后再解压。无法确认来源时请勿执行。

## 答辩前核验

打开 http://127.0.0.1:8080，确认 BGE 在线、策略为 BGE 语义、输入为列名 + 说明 + 示例。选用与文件表头一致的来源模板才会额外提供说明。录制前用自己的文件验证一轮，查看“本次结果”里的算法、模型版本和耗时。“分布实验”选择 BGE + 按需分布重排，未满足条件时保留语义顺序。若服务离线，界面仅提供真实可用的方法。
