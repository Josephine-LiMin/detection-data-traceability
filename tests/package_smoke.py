from pathlib import Path
from hashlib import sha256
import tempfile, zipfile, subprocess, time, urllib.request, json, socket

with socket.socket() as sock:
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    sock.bind(("127.0.0.1", 8097))
with tempfile.TemporaryDirectory() as d:
    with zipfile.ZipFile("target/trace-demo.zip") as z:
        assert not any("evaluation" in n or "mv.db" in n for n in z.namelist())
        z.extractall(d)
    with zipfile.ZipFile("target/trace-update.zip") as z:
        assert not any(
            n.startswith(("local/", "models/", ".venv/", "target/")) for n in z.namelist()
        )
        assert (
            sha256(z.read("incoming/trace-1.jar")).hexdigest()
            == z.read("incoming/trace-1.jar.sha256").decode()
        )
        assert z.read("incoming/trace-1.jar") == Path(d, "target/trace-1.jar").read_bytes()
    for restart in range(2):
        token = "a" * 31 + str(restart)
        proc = subprocess.Popen(
            ["java", "-Dtrace.launch=" + token, "-jar", "target/trace-1.jar", "--server.port=8097"],
            cwd=d,
            stdout=subprocess.DEVNULL,
        )
        try:
            url = "http://127.0.0.1:8097/api/"

            def get(p):
                return json.load(urllib.request.urlopen(url + p))

            for _ in range(100):
                assert proc.poll() is None
                try:
                    info = get("info")
                    break
                except OSError:
                    time.sleep(0.1)
            else:
                raise ValueError("server not ready")
            assert len(info["examples"]) == 22
            if not restart:
                assert not info["batches"]
                s = json.load(
                    urllib.request.urlopen(
                        url + "submit", b"org=demo&batch=empty&request=x&example=A_r1.csv"
                    )
                )
                assert len(s["check"]["issues"]) == 2
                print("Empty database: 22 examples, A_r1 2 issues")
            else:
                assert get("history/" + s["id"])["rounds"][0]["execution"] == s["execution"]
                assert (
                    urllib.request.urlopen(url + "original/" + s["id"] + "/1").read()
                    == Path("demo_seed/data/examples/A_r1.csv").read_bytes()
                )
                print("H2 file retained execution and original after restart")
        finally:
            stop = Path(d, "local/launcher", token + ".stop")
            stop.parent.mkdir(parents=True, exist_ok=True)
            stop.touch()
            try:
                assert proc.wait(timeout=25) == 0
            except subprocess.TimeoutExpired:
                proc.terminate()
                proc.wait()
                raise
