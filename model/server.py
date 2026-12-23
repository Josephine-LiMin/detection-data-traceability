"""离线 CPU 语义服务。只接受源文本，标准侧由本机固定配置产生。"""

import os
import re
import sys
from time import perf_counter

os.environ.update(
    HF_HUB_OFFLINE="1",
    TRANSFORMERS_OFFLINE="1",
    HF_HUB_DISABLE_TELEMETRY="1",
    TOKENIZERS_PARALLELISM="false",
    OMP_NUM_THREADS="4",
)
import json
from http.server import HTTPServer, BaseHTTPRequestHandler
from pathlib import Path
from functools import lru_cache
from hashlib import sha256

folder = Path("models/bge-small-zh-v1.5")
standard = Path("demo_seed/config/standard.json").read_bytes()
fields = json.loads(standard)
version = sha256(standard).hexdigest()
status = dict(ok=False, reason="本地 BGE 权重缺失，请先运行 model/download.py")
if (folder / "revision.txt").is_file():
    try:
        from sentence_transformers import SentenceTransformer

        revision = (folder / "revision.txt").read_text().strip()
        encoder = SentenceTransformer(
            str(folder.resolve()), device="cpu", local_files_only=True, trust_remote_code=False
        )
        status = dict(ok=True, revision=revision, reason="BGE-small-zh-v1.5 · CPU")
    except Exception as err:
        status["reason"] = "BGE 加载失败 " + str(err)[:200]


def text(name, desc, examples, mode):
    parts = [name]
    if mode in ("desc", "all") and desc:
        parts.append(desc)
    if mode in ("examples", "all"):
        parts.extend(x for x in examples[:3] if x.strip())
    return "；".join(parts)


def encode(strings):
    return encoder.encode(strings, normalize_embeddings=True, show_progress_bar=False)


@lru_cache(maxsize=4)
def reference(rev, dictionary, mode):
    return encode([text(x["name"], x["description"], [x["example"]], mode) for x in fields])


class Handler(BaseHTTPRequestHandler):
    def respond(self, data, code=200):
        payload = json.dumps(data, allow_nan=False).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(payload)))
        self.end_headers()
        self.wfile.write(payload)

    def do_GET(self):
        self.respond(
            status if self.path == "/health" else {}, 200 if self.path == "/health" else 404
        )

    def do_POST(self):
        if self.path != "/score" or not status["ok"]:
            return self.respond(status, 503)
        try:
            size = int(self.headers["Content-Length"])
            if not 0 < size <= 1000000:
                raise ValueError()
            data = json.loads(self.rfile.read(size))
            mode = data["mode"]
            if set(data) != {"mode", "columns"} or mode not in ("name", "desc", "examples", "all"):
                raise ValueError()
            columns = data["columns"]
            if not 1 <= len(columns) <= 64 or any(
                set(c) != {"name", "desc", "examples"} for c in columns
            ):
                raise ValueError()
            started = perf_counter()
            vectors = encode([text(**c, mode=mode) for c in columns])
            self.respond(
                dict(
                    scores=(vectors @ reference(revision, version, mode).T).tolist(),
                    revision=revision,
                    inferenceMs=(perf_counter() - started) * 1000,
                )
            )
        except Exception as err:
            print(err)
            self.respond(dict(reason="请求或编码失败"), 400)


if __name__ == "__main__":
    print(status, flush=True)
    launch = sys._xoptions.get("trace_launch", "")
    with HTTPServer(("127.0.0.1", 8765), Handler) as server:
        if re.fullmatch("[a-f0-9]{32}", launch):
            stop = Path("local/launcher") / (launch + ".stop")
            server.timeout = 0.5
            while not stop.exists():
                server.handle_request()
        else:
            server.serve_forever()
