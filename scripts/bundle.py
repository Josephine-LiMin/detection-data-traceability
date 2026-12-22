"""从仓库根目录构建离线核心包，仅收录运行需要的文件。"""

from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED

with ZipFile("target/trace-demo.zip", "w", ZIP_DEFLATED) as out:
    for name in (
        "target/trace-1.jar",
        "README.md",
        "docs",
        "scripts",
        "model",
        "demo_seed/config",
        "demo_seed/data",
    ):
        entry = Path(name)
        for f in [entry] if entry.is_file() else sorted(entry.rglob("*")):
            if f.is_file() and "__pycache__" not in f.parts:
                out.write(f)
