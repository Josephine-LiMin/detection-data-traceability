"""生成独立运行包和已有项目的增量包。仅收录清单中的文件。"""

from hashlib import sha256
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile

jar = Path("target/trace-1.jar")
launchers = ["start-demo.bat", "stop-demo.bat", "update-demo.bat", "scripts/demo.ps1"]
shared = launchers + ["model/server.py", "docs/windows.md"]
runtime = [
    "target/trace-1.jar",
    "README.md",
    "scripts/start.sh",
    "scripts/start.ps1",
    "scripts/prepare-model.sh",
    "scripts/prepare-model.ps1",
    "model/download.py",
    "model/requirements.txt",
    "docs/demo.md",
    "docs/test-report.md",
    "docs/guide.md",
]
for folder in ["demo_seed/config", "demo_seed/data"]:
    runtime.extend(
        str(f)
        for f in sorted(Path(folder).rglob("*"))
        if f.suffix in {".json", ".csv", ".xlsx"} and not f.is_symlink()
    )

with ZipFile(jar) as archive:
    for name in ["static/app.js", "static/index.html", "static/style.css", "schema.sql"]:
        archive.getinfo("BOOT-INF/classes/" + name)

for filename, files in [("trace-demo", shared + runtime), ("trace-update", shared)]:
    with ZipFile(f"target/{filename}.zip", "w", ZIP_DEFLATED) as out:
        for name in files:
            out.write(name)
        if filename == "trace-update":
            out.write(jar, "incoming/trace-1.jar")
            out.writestr("incoming/trace-1.jar.sha256", sha256(jar.read_bytes()).hexdigest())
