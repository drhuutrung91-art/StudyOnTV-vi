#!/usr/bin/env python3
"""Dịch vụ mock tương thích OpenAI cục bộ, dùng để kiểm thử API AI tùy chỉnh (#106).

Cách dùng:
    python scripts/mock-openai-server.py --port 18080
    python scripts/mock-openai-server.py --port 18080 --slow 12   # Làm chậm 12 giây mỗi lần gọi chat/completions

Có thể bật/tắt chế độ phản hồi chậm khi đang chạy:
    curl "http://127.0.0.1:18080/__control/slow?seconds=12"
    curl "http://127.0.0.1:18080/__control/slow?seconds=0"
    curl "http://127.0.0.1:18080/__control/slowModels?seconds=20"   # Làm chậm cả GET /v1/models

Các endpoint hỗ trợ:
    POST /v1/chat/completions   OpenAI chat completions (hỗ trợ cả có/không có response_format)
    POST /chat/completions      Tương thích dịch vụ nhập thẳng đường dẫn đầy đủ
    GET  /v1/models             Danh sách mô hình
    GET  /models                Tương tự
    GET  /                      Thông tin tóm tắt + bộ đếm yêu cầu
    GET  /__requests            Nhật ký các yêu cầu gần đây (JSON)

Chỉ sử dụng thư viện chuẩn Python.
"""
import argparse
import json
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

SLOW_SECONDS = 0
SLOW_MODELS_SECONDS = 0
REJECT_RESPONSE_FORMAT = False
LOCK = threading.Lock()
REQUESTS = []
COUNTER = {"chat": 0, "models": 0, "slow": 0}

ANSWER = {"score": 90, "feedback": "ok"}


def record(entry):
    with LOCK:
        REQUESTS.append(entry)
        del REQUESTS[:-100]


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        print("[mock-openai] " + (fmt % args), flush=True)

    def _json(self, obj, code=200):
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _body(self):
        length = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(length) if length else b""
        try:
            return json.loads(raw.decode("utf-8")) if raw else {}
        except Exception:
            return {"_raw": raw.decode("utf-8", "replace")}

    def do_GET(self):
        global SLOW_SECONDS, SLOW_MODELS_SECONDS, REJECT_RESPONSE_FORMAT
        path = self.path.split("?", 1)[0]
        if path in ("/v1/models", "/models"):
            with LOCK:
                COUNTER["models"] += 1
                slow = SLOW_MODELS_SECONDS
            if slow > 0:
                print("[mock-openai] Che do phan hoi cham (models): tre %s giay" % slow, flush=True)
                time.sleep(slow)
            record({"method": "GET", "path": self.path, "auth": self.headers.get("Authorization", ""),
                    "user_agent": self.headers.get("User-Agent", "")})
            return self._json({"object": "list", "data": [
                {"id": "mock-model", "object": "model", "owned_by": "mock"},
                {"id": "mock-vision", "object": "model", "owned_by": "mock"},
            ]})
        if path == "/__requests":
            with LOCK:
                return self._json({"counter": dict(COUNTER), "slowSeconds": SLOW_SECONDS,
                                   "slowModelsSeconds": SLOW_MODELS_SECONDS, "requests": list(REQUESTS)})
        if path == "/__control/rejectResponseFormat":
            query = self.path.split("?", 1)[1] if "?" in self.path else ""
            params = dict(part.split("=", 1) for part in query.split("&") if "=" in part)
            REJECT_RESPONSE_FORMAT = params.get("on", "1") in ("1", "true", "yes")
            return self._json({"ok": True, "rejectResponseFormat": REJECT_RESPONSE_FORMAT})
        if path == "/__control/slowModels":
            query = self.path.split("?", 1)[1] if "?" in self.path else ""
            params = dict(part.split("=", 1) for part in query.split("&") if "=" in part)
            SLOW_MODELS_SECONDS = max(0, int(params.get("seconds", "0")))
            return self._json({"ok": True, "slowModelsSeconds": SLOW_MODELS_SECONDS})
        if path == "/__control/slow":
            query = self.path.split("?", 1)[1] if "?" in self.path else ""
            params = dict(part.split("=", 1) for part in query.split("&") if "=" in part)
            SLOW_SECONDS = max(0, int(params.get("seconds", "0")))
            return self._json({"ok": True, "slowSeconds": SLOW_SECONDS})
        if path in ("/", "/health"):
            with LOCK:
                return self._json({"ok": True, "service": "mock-openai", "counter": dict(COUNTER),
                                   "slowSeconds": SLOW_SECONDS, "slowModelsSeconds": SLOW_MODELS_SECONDS,
                                   "endpoints": ["/v1/chat/completions", "/v1/models", "/__requests", "/__control/slow?seconds=N"]})
        return self._json({"error": {"message": "not found"}}, 404)

    def do_POST(self):
        path = self.path.split("?", 1)[0]
        body = self._body()
        if path in ("/v1/chat/completions", "/chat/completions"):
            with LOCK:
                COUNTER["chat"] += 1
                slow = SLOW_SECONDS
            record({"method": "POST", "path": self.path, "auth": self.headers.get("Authorization", ""),
                    "user_agent": self.headers.get("User-Agent", ""),
                    "model": body.get("model"), "response_format": body.get("response_format"),
                    "slowSeconds": slow, "messages": body.get("messages")})
            if REJECT_RESPONSE_FORMAT and "response_format" in body:
                # Mô phỏng dịch vụ không hỗ trợ response_format: trả 400 để thiết bị tự thử lại không kèm trường này
                return self._json({"error": {"message": "response_format is not supported"}}, 400)
            if slow > 0:
                with LOCK:
                    COUNTER["slow"] += 1
                print("[mock-openai] Che do phan hoi cham: tre %s giay" % slow, flush=True)
                time.sleep(slow)
                if not self._client_alive(slow):
                    pass
            content = json.dumps(ANSWER, ensure_ascii=False)
            return self._json({
                "id": "chatcmpl-mock",
                "object": "chat.completion",
                "created": int(time.time()),
                "model": body.get("model") or "mock-model",
                "choices": [{
                    "index": 0,
                    "message": {"role": "assistant", "content": content},
                    "finish_reason": "stop",
                }],
                "usage": {"prompt_tokens": 20, "completion_tokens": 10, "total_tokens": 30},
            })
        return self._json({"error": {"message": "not found"}}, 404)

    def _client_alive(self, waited):
        return True


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--host", default="0.0.0.0")
    parser.add_argument("--port", type=int, default=18080)
    parser.add_argument("--slow", type=int, default=0, help="So giay tre cho chat/completions (0=tat)")
    parser.add_argument("--slow-models", type=int, default=0, help="So giay tre cho GET /v1/models (0=tat)")
    args = parser.parse_args()
    global SLOW_SECONDS, SLOW_MODELS_SECONDS, REJECT_RESPONSE_FORMAT
    SLOW_SECONDS = args.slow
    SLOW_MODELS_SECONDS = args.slow_models
    server = ThreadingHTTPServer((args.host, args.port), Handler)
    print("[mock-openai] listening on http://%s:%d (slow=%ss)" % (args.host, args.port, SLOW_SECONDS), flush=True)
    print("[mock-openai] POST /v1/chat/completions  GET /v1/models  GET /__requests  GET /__control/slow?seconds=N", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
