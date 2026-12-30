"""Run a bounded DeepSeek task with the installed Codex CLI. Default is offline."""
import argparse
import datetime as dt
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import sqlite3
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, HTTPServer

import round5_patch

ROOT = Path(__file__).resolve().parents[1]
WORK = ROOT / ".round5" / "codex"
# USD millionths, including the per-request reserve. Rates per million tokens.
LIMIT = 8_500_000
PILOT = 2_000_000
MODELS = {
    "flash": ("deepseek-flash", 150, 3, 600, 180_000, 250_000),
    "pro": ("deepseek-v4-pro", 660, 22, 1980, 770_000, 900_000),
}
MAX_OUTPUT = 8192
# Crew 2 sends only a text prompt, without tools. Even one token per
# UTF-8 byte plus 16k framing tokens and 8192 output costs < $0.18 at peak.
PEAK_PROMPT_BYTES = 540_000


def output_limit(model, phase):
    # Flash: even 1.1M uncached input plus 16K output costs at most $0.174831.
    return 16384 if (model, phase) == ("flash", "helper") else MAX_OUTPUT


def off_peak(now):
    # Stop dispatching ten minutes before either weekday peak.
    now = now.astimezone(dt.timezone.utc)
    for minute in range(11):
        t = now + dt.timedelta(minutes=minute)
        if t.weekday() < 5 and (1 <= t.hour < 4 or 6 <= t.hour < 10):
            return False
    return True


def price(model, usage, *, phase=None, peak=False):
    _, uncached, cached, output, reserve, _ = MODELS[model]
    i, o = usage["input_tokens"], usage["output_tokens"]
    c = (usage.get("input_tokens_details") or {}).get("cached_tokens", 0)
    if not (0 <= c <= i <= 1_100_000 and i > 0 and 0 <= o <= output_limit(model, phase)):
        raise ValueError("Invalid usage")
    cost = (((i-c)*uncached + c*cached + o*output) * (2 if peak else 1) + 999)//1000
    if cost > reserve:
        raise ValueError("Usage exceeded reservation")
    return cost


def ledger(path):
    db = sqlite3.connect(path)
    db.execute("""CREATE TABLE IF NOT EXISTS calls(
        id INTEGER PRIMARY KEY, utc TEXT, job TEXT, model TEXT, amount INTEGER, usage TEXT)""")
    return db


def total(db):
    return db.execute("SELECT coalesce(sum(amount),0) FROM calls").fetchone()[0]


def reserve_call(db, job, model, limit, now, *, crew2_prompt=None):
    with db:
        db.execute("BEGIN IMMEDIATE")
        if crew2_prompt is not None:
            if (model != "flash" or limit > PILOT or not isinstance(crew2_prompt, str)
                    or not 0 < len(crew2_prompt.encode()) <= PEAK_PROMPT_BYTES):
                raise ValueError("Invalid Crew 2 reservation")
        elif not off_peak(now):
            raise ValueError("Peak period or safety margin")
        reserve, cap = MODELS[model][-2:]
        count, spent = db.execute(
            "SELECT count(*), coalesce(sum(amount),0) FROM calls WHERE job=?", (job,)
        ).fetchone()
        if count >= 16 or spent + reserve > cap or total(db) + reserve > min(limit, LIMIT):
            raise ValueError("Request or budget limit reached")
        # A crashed or interrupted request keeps its entire reserve. Never
        # release money on a timeout. SQLite serializes concurrent reservations.
        return db.execute("INSERT INTO calls VALUES(NULL,?,?,?,?,NULL)",
                          (now.isoformat(), job, model, reserve)).lastrowid


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def provider_body(s, body):
    if body["model"] != MODELS[s.args.model][0] or not body.get("stream"):
        raise ValueError("Unexpected provider request")
    if any("web_search" in t["type"] for t in body.get("tools", [])):
        raise ValueError("Web tools disabled")
    if s.patch_prompt is not None:
        if s.patch_sent or s.args.model != "flash" or s.phase is not None or s.args.edit:
            raise ValueError("Only one read-only Flash patch request permitted")
        s.patch_sent = True
        # Send only the reviewed prompt. No CLI context, shell tools or conversation history.
        body = dict(model=body["model"], stream=True, input=s.patch_prompt, reasoning={"effort": "none"})
    body.update(max_output_tokens=output_limit(s.args.model, s.phase), store=False)
    return body


class Relay(BaseHTTPRequestHandler):
    """One loopback endpoint. The real provider key stays in the parent."""
    def log_message(self, *args):
        pass

    def do_POST(self):
        s = self.server
        if self.path != "/responses" or not secrets.compare_digest(
                self.headers.get("Authorization", ""), "Bearer " + s.token):
            return self.send_error(403)
        if s.failure:
            return self.send_error(403, "Stopped")
        started = False
        db = None
        try:
            size = int(self.headers.get("Content-Length", 0))
            if not 0 < size <= 2_000_000:
                raise ValueError("Missing or oversized request")
            body = provider_body(s, json.loads(self.rfile.read(size)))
            req = urllib.request.Request("https://api.deepseek.com/responses",
                data=json.dumps(body).encode(), headers={"Content-Type": "application/json",
                "Authorization": "Bearer " + os.environ["DEEPSEEK_API_KEY"]})
            db = ledger(s.path)
            stop = getattr(s.args, "batch_stop", None)
            if stop is not None and stop.is_set():
                raise ValueError("Sibling stopped before reservation")
            now = dt.datetime.now(dt.timezone.utc)
            crew2 = getattr(s.args, "crew2", False)
            if crew2 and not s.patch_prompt:
                raise ValueError("Crew 2 requires a frozen prompt")
            row = reserve_call(db, s.args.job, s.args.model, s.limit, now,
                               crew2_prompt=s.patch_prompt if crew2 else None)
            usage = None
            incomplete = False
            connected = True
            with urllib.request.build_opener(NoRedirect).open(req, timeout=150) as response:
                self.send_response(200)
                self.send_header("Content-Type", "text/event-stream")
                self.end_headers()
                started = True
                for line in response:
                    if line.startswith(b"data:") and (b'"usage"' in line or b'response.incomplete' in line):
                        event = json.loads(line[5:])
                        if event.get("type") in ("response.completed", "response.incomplete"):
                            incomplete = event["type"] == "response.incomplete"
                            usage = event["response"].get("usage")
                    if connected:
                        try:
                            self.wfile.write(line)
                        except OSError:
                            connected = False
            if not usage:
                raise ValueError("No final usage returned")
            # Use the higher rate across a boundary, including the safety margin.
            peak = crew2 and not (off_peak(now) and off_peak(dt.datetime.now(dt.timezone.utc)))
            with db:
                db.execute("UPDATE calls SET amount=?, usage=? WHERE id=?",
                           (price(s.args.model, usage, phase=s.phase, peak=peak), json.dumps(usage), row))
            if not connected:
                s.failure = "CLI disconnected"
            elif incomplete:
                s.failure = "Incomplete provider response. Usage recorded"
        except Exception as error:
            s.failure = str(error) if isinstance(error, (ValueError, urllib.error.HTTPError)) else type(error).__name__
            if not started:
                self.send_error(403, "Provider request stopped")
        finally:
            if s.failure and getattr(s.args, "batch_stop", None) is not None:
                s.args.batch_stop.set()
            if db is not None:
                db.close()


def stage(folder, paths):
    for name in paths:
        src = (ROOT / name).resolve(strict=True)
        rel = src.relative_to(ROOT)
        if (rel.parts[0] not in {"docs", "app", "core", "scripts", "behaviour"}
                or src.suffix not in {".md", ".kt", ".kts", ".py", ".json", ".xml", ".txt"}
                or any(x.startswith(".") or x in {"build", "signing"} for x in rel.parts)
                or src.stat().st_size > 300_000):
            raise ValueError(f"Cannot stage {rel}")
        data = src.read_bytes()
        if re.search(rb"sk-[a-zA-Z0-9_-]{16,}|-----BEGIN .*PRIVATE KEY", data):
            raise ValueError("Possible secret in input")
        dest = folder / rel
        dest.parent.mkdir(parents=True, exist_ok=True)
        dest.write_bytes(data)


def run(args, path, limit, *, phase=None):
    if not getattr(args, "crew2", False) and not off_peak(dt.datetime.now(dt.timezone.utc)):
        sys.exit("Outside the allowed window")
    if not os.getenv("DEEPSEEK_API_KEY") or not shutil.which("codex"):
        sys.exit("Requires DEEPSEEK_API_KEY and Codex CLI")
    job = WORK / args.job
    # Crew's two isolated CLI sessions share one ledger job and request cap.
    if phase is not None:
        if phase not in ("helper", "helper-brief", "tester"):
            raise ValueError("Unknown crew phase")
        job = job / phase
    job.mkdir()
    folder = job / "files"
    folder.mkdir()
    stage(folder, args.files)
    patch_job = getattr(args, "patch_job", None)
    # Freeze all inputs before generating any output. A later request cannot see worker text.
    requests = ([(part, *round5_patch.prepare(folder, part)) for part in round5_patch.parts(patch_job)]
                if patch_job else [(None, None, None)])
    home = job / "home"
    home.mkdir()
    env = {k:v for k,v in os.environ.items() if not re.search(
        "TOKEN|KEY|SECRET|PASSWORD|^CODEX|^OPENAI|^GIT_|CREDENTIAL|^DEEPSEEK|^ANTHROPIC|^OPENROUTER", k, re.I)}
    env.update(CODEX_HOME=str(home), GIT_CONFIG_GLOBAL=os.devnull, GIT_CONFIG_NOSYSTEM="1")
    def git(*command):
        return subprocess.check_output(["git", "-c", "core.autocrlf=false", *command],
                                       cwd=folder, env=env)
    git("init", "-q")
    git("add", "-A")
    base = git("write-tree").decode().strip()
    prompt = ("Work only on the staged fictional project files. No network, credentials, "
              "delegation, commits, Gradle or device commands. Do not edit outside this folder. "
              "Give a short result, untested risks and one next check. "
              + ("Make a minimal patch. " if args.edit else "Read-only review. ") + args.task)
    if phase:
        prompt = ("Respond directly in the requested format. No tools, shell, file access or network. "
                  "The folder is deliberately empty. Use only this self-contained prompt. "
                  "Keep the final answer under 220 words.\n" + args.task)
    deadline = time.monotonic() + 900
    reports = []
    try:
        for number, (part, patch_prompt, sources) in enumerate(requests, 1):
            stop = getattr(args, "batch_stop", None)
            if stop is not None and stop.is_set():
                raise ValueError("Sibling stopped. No further dispatch")
            remaining = deadline - time.monotonic()
            if remaining <= 0:
                raise ValueError("Job time limit reached")
            suffix = f"-{number}" if len(requests) > 1 else ""
            reply = job / (f"reply{suffix}.json" if part else "report.md")
            invoke(args, path, limit, phase, patch_prompt, prompt, reply, folder, home, env, remaining)
            if part:
                report = round5_patch.materialize(folder, part, sources, reply.read_text(encoding="utf8"))
                if suffix:
                    report = f"## {part['write'][0]}\n\n{report}"
                reports.append(report)
        if reports:
            (job / "report.md").write_text("\n\n".join(reports), encoding="utf8")
    finally:
        git("add", "-A")
        (job / "changes.patch").write_bytes(git("diff", "--cached", "--binary", base))
    return (job / "report.md").read_text(encoding="utf8")


def invoke(args, path, limit, phase, patch_prompt, prompt, reply, folder, home, env, timeout):
    log_path = reply.parent / "run.log"
    with HTTPServer(("127.0.0.1", 0), Relay) as server:
        server.phase = phase
        server.patch_prompt, server.patch_sent = patch_prompt, False
        server.args, server.path, server.limit = args, path, limit
        server.token, server.failure = secrets.token_hex(24), None
        env["LOCAL_RELAY_TOKEN"] = server.token
        (home / "config.toml").write_text(f'''model_provider = "bounded"
model = "{MODELS[args.model][0]}"
approval_policy = "never"
web_search = "disabled"
[windows]
sandbox = "unelevated"
[model_providers.bounded]
name = "DeepSeek off-peak"
base_url = "http://127.0.0.1:{server.server_port}"
wire_api = "responses"
env_key = "LOCAL_RELAY_TOKEN"
request_max_retries = 0
stream_max_retries = 0
''', encoding="utf8")
        if patch_prompt is not None:
            prompt = "Return only the requested JSON. No tools."
        cmd = ["codex", "exec", "--ephemeral", "--no-subagents", "--no-read-memories",
               "--web-search", "disabled", "--sandbox", "workspace-write" if args.edit else "read-only",
               "--color", "never", "-o", str(reply), "-"]
        threading.Thread(target=server.serve_forever, daemon=True).start()
        try:
            with log_path.open("ab") as log:
                result = subprocess.run(cmd, cwd=folder, env=env, input=prompt.encode(),
                                        stdout=log, stderr=subprocess.STDOUT, timeout=timeout)
        finally:
            server.shutdown()
        if server.failure or result.returncode:
            sys.exit(f"{server.failure or 'CLI stopped'}. See {log_path}")
        if patch_prompt is not None and not server.patch_sent:
            raise ValueError("No proposal request recorded")


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("job", nargs="?")
    p.add_argument("files", nargs="*")
    p.add_argument("--task")
    p.add_argument("--edit", action="store_true")
    p.add_argument("--model", choices=MODELS, default="flash")
    p.add_argument("--send", action="store_true")
    p.add_argument("--after-pilot", action="store_true")
    a = p.parse_args()
    if a.send:
        from crew2 import gate
        gate("send")
    WORK.mkdir(parents=True, exist_ok=True)
    path = WORK / "usage.sqlite"
    db = ledger(path)
    limit = LIMIT if a.after_pilot else PILOT
    now = dt.datetime.now(dt.timezone.utc)
    print(f"{now:%Y-%m-%d %H:%M UTC} allowed={off_peak(now)} "
          f"accounted including holds ${total(db)/1e6:.6f} / ${limit/1e6:.2f}", flush=True)
    if not a.send:
        for job, model, n, amount, holds in db.execute(
                "SELECT job,model,count(*),sum(amount),count(*)-count(usage) "
                "FROM calls GROUP BY job,model ORDER BY max(id) DESC LIMIT 10"):
            print(f"{job} {model} requests={n} accounted=${amount/1e6:.6f} holds={holds}")
        return
    if not a.task or not a.job or not re.fullmatch("[A-Za-z0-9_-]{1,48}", a.job):
        p.error("Use a fresh job name and --task")
    if re.search(r"sk-[a-zA-Z0-9_-]{16,}|-----BEGIN .*PRIVATE KEY", a.task):
        p.error("Possible secret in task")
    try:
        print(run(a, path, limit))
    finally:
        print(f"Accounted including holds ${total(db)/1e6:.6f}")


if __name__ == "__main__":
    main()
