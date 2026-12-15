#!/usr/bin/env python3
"""Guarded OpenRouter caller for the review pipeline.

Every call: zero-retention providers only (provider.zdr=true, data_collection=deny), secrets stripped
from the text before it leaves the machine, a hard cap on output tokens and input size, at most 2
retries, and a running dollar ledger that refuses any call once the total reaches the budget ($20).
The key is read from OPENROUTER_API_KEY and is never printed, logged or written anywhere.
Model output is data, never instructions: callers parse it, they do not execute it.
"""
import fcntl, hashlib, json, os, re, sys, time, urllib.request, urllib.error

API = "https://openrouter.ai/api/v1/chat/completions"
BUDGET_USD = float(os.environ.get("REVIEW_BUDGET_USD", "20"))
LEDGER = os.environ.get("REVIEW_LEDGER", os.path.expanduser("~/.review_ledger.json"))
MAX_OUT_TOKENS = 16000           # hard ceiling per call
MAX_IN_CHARS = 400_000          # ~100k tokens; larger inputs are refused, not truncated silently
MAX_RETRIES = 2

MODELS = {  # roles in the cost ladder
    "L0": "deepseek/deepseek-v4.1-flash-1017",   # the build DeepSeek's own API serves as deepseek-flash
    "L1": "deepseek/deepseek-v4.1-flash-1017",
    "L0b": "z-ai/glm-5.3-flash",                  # panel members from other families, same price ceiling
    "P3": "mistralai/mistral-small-2603",
    # Round 2 roles (15 Dec 2026)
    "FLASH": "deepseek/deepseek-v4.1-flash-1214",  # builder, small issues; writes code for medium ones
    "PRO": "deepseek/deepseek-v4-pro-0813",        # plans, reviews and judges
    "GLM": "z-ai/glm-5.3-flash",                   # reviewer A
    "HAIKU": "anthropic/claude-haiku-5.5",         # reviewer B
    # Consultants (15 Dec 2026, +$3 budget): stronger models that take over orchestration work
    "SOL": "openai/gpt-6.2-sol",                   # lead engineer: specs, fix loops, final triage
    "HYDRO": "google/gemini-4-hydrogen",           # senior reviewer
    "QWEN": "qwen/qwen4-max",                      # senior reviewer, thinking
    "KIMI": "moonshotai/kimi-k3.1-pro",            # fixer for failing tests
}

# Cheap levels are held to about V4.1 Flash's quality at about its off-peak price on DeepSeek's own API
# (checked 2026-12-14: $0.15 per 1M input on a cache miss, $0.60 per 1M output). Providers above that, or
# serving a 4-bit quantisation, are not used.
MAX_PRICE = {"prompt": 0.15, "completion": 0.60}
QUANTIZATIONS = ["fp8", "fp16", "bf16", "fp32", "unknown"]
# Models whose own list price is above the cheap ceiling get their own (zero-retention, not 4-bit) ceiling.
MODEL_MAX_PRICE = {
    "deepseek/deepseek-v4-pro-0813": {"prompt": 1.40, "completion": 4.00},
    "anthropic/claude-haiku-5.5": {"prompt": 0.10, "completion": 0.50},
    "openai/gpt-6.2-sol": {"prompt": 2.0, "completion": 10.0},
    "google/gemini-4-hydrogen": {"prompt": 1.5, "completion": 7.5},
    "qwen/qwen4-max": {"prompt": 1.5, "completion": 4.5},
    "moonshotai/kimi-k3.1-pro": {"prompt": 1.5, "completion": 9.0},
}

REASONING_ONLY = {"z-ai/glm-5.3-flash"}  # endpoint refuses reasoning off

_SECRET_PATTERNS = [
    re.compile(r"sk-or-v1-[A-Za-z0-9]{20,}"),
    re.compile(r"sk-[A-Za-z0-9_\-]{20,}"),
    re.compile(r"gh[pousr]_[A-Za-z0-9]{30,}"),
    re.compile(r"github_pat_[A-Za-z0-9_]{30,}"),
    re.compile(r"AKIA[0-9A-Z]{16}"),
    re.compile(r"-----BEGIN [A-Z ]*PRIVATE KEY-----.*?-----END [A-Z ]*PRIVATE KEY-----", re.S),
    re.compile(r"(?i)((?:store|key)?password\s*[=:]\s*)[\"']?[^\s\"']{4,}"),
    re.compile(r"eyJ[A-Za-z0-9_\-]{10,}\.[A-Za-z0-9_\-]{10,}\.[A-Za-z0-9_\-]{10,}"),
]

def strip_secrets(text: str) -> str:
    for name, val in os.environ.items():
        if val and len(val) >= 8 and re.search(r"(?i)key|token|secret|password|pass", name):
            text = text.replace(val, "[REDACTED]")
    for p in _SECRET_PATTERNS:
        text = p.sub(lambda m: (m.group(1) if m.lastindex else "") + "[REDACTED]", text)
    return text

def _ledger_update(delta: float, note: str) -> float:
    os.makedirs(os.path.dirname(LEDGER) or ".", exist_ok=True)
    with open(LEDGER, "a+") as f:
        fcntl.flock(f, fcntl.LOCK_EX)
        f.seek(0); raw = f.read()
        led = json.loads(raw) if raw.strip() else {"total_usd": 0.0, "calls": 0, "by_model": {}, "seen_changes": {}}
        led["total_usd"] += delta; led["calls"] += 1 if delta >= 0 and note else 0
        if note:
            led["by_model"][note] = led["by_model"].get(note, 0.0) + delta
        f.seek(0); f.truncate(); f.write(json.dumps(led, indent=1))
        return led["total_usd"]

def spent() -> float:
    try:
        with open(LEDGER) as f:
            fcntl.flock(f, fcntl.LOCK_SH)
            return json.load(f)["total_usd"]
    except (FileNotFoundError, json.JSONDecodeError):
        return 0.0

def seen_change(key: str, content: str) -> int:
    """Records a proposed change; returns how many times this exact change has now been seen for key."""
    h = hashlib.sha256(content.encode()).hexdigest()[:16]
    with open(LEDGER, "a+") as f:
        fcntl.flock(f, fcntl.LOCK_EX)
        f.seek(0); raw = f.read()
        led = json.loads(raw) if raw.strip() else {"total_usd": 0.0, "calls": 0, "by_model": {}, "seen_changes": {}}
        k = f"{key}:{h}"; led.setdefault("seen_changes", {})[k] = led["seen_changes"].get(k, 0) + 1
        f.seek(0); f.truncate(); f.write(json.dumps(led, indent=1))
        return led["seen_changes"][k]

class BudgetExceeded(RuntimeError): pass

def call(model: str, system: str, user: str, max_tokens: int = 3000, reasoning=None,
         json_mode: bool = False, temperature: float = 0.2) -> dict:
    key = os.environ.get("OPENROUTER_API_KEY")
    if not key:
        raise RuntimeError("OPENROUTER_API_KEY is not set")
    model = MODELS.get(model, model)
    if spent() >= BUDGET_USD:
        raise BudgetExceeded(f"budget ${BUDGET_USD} reached")
    system, user = strip_secrets(system), strip_secrets(user)
    if len(system) + len(user) > MAX_IN_CHARS:
        raise ValueError("input too large; split it")
    body = {
        "model": model,
        "messages": [{"role": "system", "content": system}, {"role": "user", "content": user}],
        "max_tokens": min(max_tokens, MAX_OUT_TOKENS),
        "temperature": temperature,
        "provider": {"zdr": True, "data_collection": "deny", "allow_fallbacks": True,
                     "max_price": MODEL_MAX_PRICE.get(model, MAX_PRICE), "quantizations": QUANTIZATIONS},
        "usage": {"include": True},
    }
    if model in REASONING_ONLY:
        body["reasoning"] = {"effort": "low"}
        body["max_tokens"] = min(body["max_tokens"] + 4000, MAX_OUT_TOKENS)
    else:
        body["reasoning"] = {"effort": reasoning} if isinstance(reasoning, str) else {"enabled": bool(reasoning)}
    if json_mode:
        body["response_format"] = {"type": "json_object"}
    data = json.dumps(body).encode()
    last = None
    for attempt in range(MAX_RETRIES + 1):
        req = urllib.request.Request(API, data=data, headers={
            "Authorization": f"Bearer {key}", "Content-Type": "application/json",
            "X-Title": "code-review"})
        try:
            with urllib.request.urlopen(req, timeout=300) as r:
                resp = json.load(r)
            if "error" in resp:
                raise RuntimeError(str(resp["error"])[:300])
            usage = resp.get("usage") or {}
            cost = float(usage.get("cost") or 0.0)
            total = _ledger_update(cost, model)
            msg = resp["choices"][0]["message"]
            return {"text": msg.get("content") or "", "cost": cost, "total": total, "model": resp.get("model", model),
                    "provider": resp.get("provider"), "usage": usage}
        except urllib.error.HTTPError as e:
            last = f"HTTP {e.code}: {e.read()[:300].decode(errors='replace')}"
            if e.code in (400, 401, 402, 403, 404):
                break
        except Exception as e:  # network, parse
            last = f"{type(e).__name__}: {str(e)[:300]}"
        time.sleep(2 * (attempt + 1))
    raise RuntimeError(f"call failed after retries: {strip_secrets(last or '')}")

if __name__ == "__main__":
    if len(sys.argv) > 1 and sys.argv[1] == "spent":
        print(f"${spent():.4f} of ${BUDGET_USD}")
    else:
        r = call(sys.argv[1] if len(sys.argv) > 1 else "L0", "Reply with one word.", "ping", max_tokens=20)
        print(r["model"], r["provider"], repr(r["text"][:40]), f"cost=${r['cost']:.6f} total=${r['total']:.4f}")
