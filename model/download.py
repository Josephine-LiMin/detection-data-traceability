"""仅联网准备时运行。可传入已经记录的 commit SHA。"""

from huggingface_hub import snapshot_download, model_info
from pathlib import Path
import sys

repo = "BAAI/bge-small-zh-v1.5"
dest = Path("models/bge-small-zh-v1.5")
info = model_info(repo, revision=sys.argv[1] if len(sys.argv) > 1 else "main")
weights = (
    "model.safetensors"
    if any(x.rfilename == "model.safetensors" for x in info.siblings)
    else "pytorch_model.bin"
)
snapshot_download(
    repo, revision=info.sha, local_dir=dest, allow_patterns=["*.json", "vocab.txt", weights]
)
(dest / "revision.txt").write_text(info.sha, encoding="utf8")
print(repo, info.sha)
