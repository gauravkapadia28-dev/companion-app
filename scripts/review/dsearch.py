#!/usr/bin/env python3
"""DeepSeek Search/Fetch for panel research. Queries come from the models; this only runs them.
The key is read from DEEPSEEK_API_KEY and never printed. Each request is billed $0.00075 and logged
in the same ledger as orcall (as 'deepseek-search')."""
import json, os, sys, urllib.request, urllib.error
sys.path.insert(0, os.path.dirname(__file__))
import orcall

BASE = "https://api.deepseek.com/v1/tools"
PRICE = 0.00075

def _post(path, body):
    key = os.environ.get("DEEPSEEK_API_KEY")
    if not key:
        raise RuntimeError("DEEPSEEK_API_KEY is not set")
    if orcall.spent() >= orcall.BUDGET_USD:
        raise orcall.BudgetExceeded("budget reached")
    req = urllib.request.Request(f"{BASE}/{path}", data=json.dumps(body).encode(),
                                 headers={"Authorization": f"Bearer {key}", "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            out = json.load(r)
        orcall._ledger_update(PRICE, "deepseek-search")
        return out
    except urllib.error.HTTPError as e:
        return {"error": f"HTTP {e.code}"}
    except Exception as e:
        return {"error": type(e).__name__}

def search(query, count=6):
    out = _post("search", {"query": query[:128], "count": count})
    return [{k: r.get(k, "") for k in ("title", "url", "snippet", "summary", "date")} for r in out.get("results", [])]

def fetch(url, max_chars=12000):
    out = _post("fetch", {"url": url})
    return (out.get("title", ""), (out.get("content") or "")[:max_chars])

if __name__ == "__main__":
    print(json.dumps(search(" ".join(sys.argv[1:]), 3), indent=1)[:2000])
