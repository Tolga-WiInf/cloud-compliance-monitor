import json
import os
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

counter = 0
lock = threading.Lock()
delay_seconds = float(os.getenv("FLAKY_DELAY_SECONDS", "3.0"))


class FlakyHandler(BaseHTTPRequestHandler):
    def do_GET(self):
        global counter
        with lock:
            counter += 1
            req_num = counter

        mode = req_num % 4
        if mode in (1, 3):
            body = json.dumps({"status": "error", "attempt": req_num, "reason": "simulated_503"}).encode("utf-8")
            self.send_response(503)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        elif mode == 2:
            time.sleep(delay_seconds)
            body = json.dumps({"status": "timeout_sim", "attempt": req_num, "delay_s": delay_seconds}).encode("utf-8")
            self.send_response(504)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        else:
            body = json.dumps({"status": "ok", "app": "flaky-target", "attempt": req_num}).encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

    def log_message(self, fmt, *args):
        pass


if __name__ == "__main__":
    ThreadingHTTPServer(("0.0.0.0", 8080), FlakyHandler).serve_forever()
