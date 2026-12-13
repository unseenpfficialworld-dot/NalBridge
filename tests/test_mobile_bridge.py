import json
import threading
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
import sys
import tempfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "termux_os"))
from mobile_bridge_router import MobileBridgeEngine

CALL_LOG = []

class MockBridgeHandler(BaseHTTPRequestHandler):
    def log_message(self, format, *args):
        pass

    def _send(self, payload: dict):
        b = json.dumps(payload).encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(b)))
        self.end_headers()
        self.wfile.write(b)

    def do_GET(self):
        if self.path == "/health":
            self._send({"status": "ok", "accessibility_connected": True})
        elif self.path == "/apps":
            self._send({
                "ok": True,
                "apps": [
                    {"label": "MiniMax Code", "package": "com.minimax.code"},
                    {"label": "DeepSeek", "package": "com.deepseek.chat"},
                    {"label": "Claude", "package": "com.anthropic.claude"},
                    {"label": "Perplexity", "package": "ai.perplexity.app.android"},
                    {"label": "Indus", "package": "ai.sarvam.indus"},
                    {"label": "Z chat ai", "package": "ai.z.chat"},
                ],
            })

    def do_POST(self):
        length = int(self.headers.get("Content-Length", 0))
        req = json.loads(self.rfile.read(length).decode("utf-8"))
        pkg = req["package"]
        CALL_LOG.append(pkg)
        # Simulate MiniMax rate-limit -> must auto-failover to DeepSeek!
        if pkg == "com.minimax.code":
            self._send({"ok": True, "response": "You have reached your limit. Try again later.", "elapsed_sec": 1.1})
        else:
            self._send({"ok": True, "response": f"Solved cleanly by {pkg}!", "elapsed_sec": 3.4})

def main():
    srv = HTTPServer(("127.0.0.1", 0), MockBridgeHandler)
    port = srv.server_address[1]
    t = threading.Thread(target=srv.serve_forever, daemon=True)
    t.start()
    try:
        with tempfile.TemporaryDirectory() as td:
            eng = MobileBridgeEngine(bridge_url=f"http://127.0.0.1:{port}", vault_dir=Path(td))
            assert eng.health()["accessibility_connected"] is True
            apps = eng.discover_apps()
            assert len(apps) == 6, f"Expected 6 apps, got {len(apps)}"

            # Test 1: Coding task auto-failover (MiniMax rate-limited -> DeepSeek succeeds!)
            r1 = eng.complete("Write quicksort in Python", task_type="coding")
            assert r1["package"] == "com.deepseek.chat", f"Failover failed: {r1}"
            assert CALL_LOG[:2] == ["com.minimax.code", "com.deepseek.chat"]

            # Test 2: Hindi task routes directly to Indus (Sarvam AI)
            r2 = eng.complete("हिंदी में समझाओ", task_type="hindi")
            assert r2["package"] == "ai.sarvam.indus", f"Hindi routing failed: {r2}"

            # Test 3: Research task routes directly to Perplexity
            r3 = eng.complete("Latest AI benchmarks", task_type="research")
            assert r3["package"] == "ai.perplexity.app.android", f"Research routing failed: {r3}"

            # Test 4: Vault markdown files saved cleanly
            saved = list(Path(td).glob("*.md"))
            assert len(saved) == 3, f"Expected 3 vault files, got {len(saved)}"

            print("ALL 4/4 MOBILE BRIDGE OS VERIFICATION TESTS PASSED WITH ZERO ERRORS!")
    finally:
        srv.shutdown()

if __name__ == "__main__":
    main()
