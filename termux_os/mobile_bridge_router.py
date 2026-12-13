'''
Nal & Pipe Mobile OS — Multi-AI App Bridge Router (Android 8-15)
Replaces slow GGUF streaming with instant routing across installed AI apps
via local NalBridge Accessibility Server (http://127.0.0.1:8765).
'''
from __future__ import annotations

import json
import time
from dataclasses import dataclass, field
from pathlib import Path
from typing import Dict, List, Optional
import httpx

BRIDGE_URL = "http://127.0.0.1:8765"

# Task-based priority order matching user's installed AI team
TASK_PRIORITY: Dict[str, List[str]] = {
    "coding": ["minimax", "deepseek", "claude", "chatgpt", "qwen", "z chat", "gemini"],
    "research": ["perplexity", "gemini", "kimi", "grok", "chatgpt", "deepseek"],
    "reasoning": ["deepseek", "claude", "kimi", "gemini", "chatgpt", "grok"],
    "hindi": ["indus", "gemini", "chatgpt", "deepseek", "claude"],
    "notebook": ["notebook"],
    "general": ["deepseek", "chatgpt", "gemini", "claude", "kimi", "grok", "qwen", "vibe", "indus"],
}

LIMIT_MARKERS = (
    "reached your limit",
    "rate limit",
    "too many requests",
    "try again later",
    "daily limit",
    "quota exceeded",
)


@dataclass
class MobileBridgeEngine:
    bridge_url: str = BRIDGE_URL
    timeout_sec: int = 90
    vault_dir: Path = field(default_factory=lambda: Path.home() / "nal_mobile_vault")
    sheets_webhook_url: Optional[str] = None
    _installed_apps: List[Dict[str, str]] = field(default_factory=list)

    def __post_init__(self):
        self.vault_dir.mkdir(parents=True, exist_ok=True)

    def health(self) -> Dict:
        with httpx.Client(timeout=5.0) as c:
            return c.get(f"{self.bridge_url}/health").json()

    def discover_apps(self, refresh: bool = False) -> List[Dict[str, str]]:
        if not self._installed_apps or refresh:
            with httpx.Client(timeout=10.0) as c:
                data = c.get(f"{self.bridge_url}/apps").json()
                self._installed_apps = data.get("apps", [])
        return self._installed_apps

    def _resolve_candidates(self, task_type: str, preferred_app: Optional[str] = None) -> List[Dict[str, str]]:
        apps = self.discover_apps()
        order = ([preferred_app.lower()] if preferred_app else []) + TASK_PRIORITY.get(task_type, TASK_PRIORITY["general"])
        picked, seen = [], set()
        for kw in order:
            for app in apps:
                hay = f"{app['label']} {app['package']}".lower()
                if kw in hay and app["package"] not in seen:
                    picked.append(app)
                    seen.add(app["package"])
        return picked

    def complete(
        self,
        prompt: str,
        task_type: str = "general",
        preferred_app: Optional[str] = None,
        save_to_vault: bool = True,
    ) -> Dict:
        candidates = self._resolve_candidates(task_type, preferred_app)
        if not candidates:
            raise RuntimeError("No matching AI apps found on phone! Check NalBridge Accessibility.")

        errors = []
        for app in candidates:
            try:
                with httpx.Client(timeout=self.timeout_sec + 25.0) as c:
                    res = c.post(
                        f"{self.bridge_url}/prompt",
                        json={
                            "package": app["package"],
                            "prompt": prompt,
                            "timeout_sec": self.timeout_sec,
                        },
                    ).json()
                text = (res.get("response") or "").strip()
                if res.get("ok") and text and not any(m in text.lower() for m in LIMIT_MARKERS):
                    record = {
                        "ok": True,
                        "app_label": app["label"],
                        "package": app["package"],
                        "task_type": task_type,
                        "elapsed_sec": res.get("elapsed_sec", 0.0),
                        "response": text,
                    }
                    if save_to_vault:
                        self._save_output(prompt, record)
                    if self.sheets_webhook_url:
                        self._log_to_sheets(prompt, record)
                    return record
                errors.append(f"{app['label']}: {res.get('error', 'empty or rate-limited')}")
            except Exception as exc:
                errors.append(f"{app['label']}: {exc}")

        raise RuntimeError("All candidate AI apps failed -> " + " | ".join(errors))

    def _save_output(self, prompt: str, record: Dict) -> Path:
        ts = time.strftime("%Y%m%d_%H%M%S")
        safe_app = "".join(ch if ch.isalnum() else "_" for ch in record["app_label"])
        out_path = self.vault_dir / f"{ts}_{record['task_type']}_{safe_app}.md"
        out_path.write_text(
            f"# {record['app_label']} ({record['task_type']})\n\n"
            f"## Prompt\n{prompt}\n\n"
            f"## Response ({record['elapsed_sec']}s)\n{record['response']}\n",
            encoding="utf-8",
        )
        return out_path

    def _log_to_sheets(self, prompt: str, record: Dict) -> None:
        try:
            with httpx.Client(timeout=5.0) as c:
                c.post(
                    self.sheets_webhook_url,
                    json={
                        "timestamp": time.strftime("%Y-%m-%d %H:%M:%S"),
                        "app": record["app_label"],
                        "task_type": record["task_type"],
                        "elapsed_sec": record["elapsed_sec"],
                        "prompt_preview": prompt[:150],
                        "response_preview": record["response"][:300],
                    },
                )
        except Exception:
            pass


if __name__ == "__main__":
    eng = MobileBridgeEngine()
    print("Health:", eng.health())
    print("Detected Apps:", json.dumps(eng.discover_apps(), indent=2))
