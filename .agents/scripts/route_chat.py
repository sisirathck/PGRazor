#!/usr/bin/env python3
"""Create an auto-routed Antigravity conversation via ConversationService.

Usage:
    python3 .agents/scripts/route_chat.py <model_id> <title> <prompt_file>
"""

import json
import os
import sys
import urllib.error
import urllib.request


def main() -> int:
    if len(sys.argv) != 4:
        print(
            "Usage: python3 .agents/scripts/route_chat.py <model_id> <title> <prompt_file>",
            file=sys.stderr,
        )
        return 2

    model_id, title, prompt_file = sys.argv[1], sys.argv[2], sys.argv[3]
    ls_address = os.environ.get("ANTIGRAVITY_LS_ADDRESS", "").strip()
    csrf_token = os.environ.get("ANTIGRAVITY_CSRF_TOKEN", "").strip()
    project_id = os.environ.get("ANTIGRAVITY_PROJECT_ID", "").strip()

    if not ls_address or not csrf_token:
        print(
            "Missing ANTIGRAVITY_LS_ADDRESS or ANTIGRAVITY_CSRF_TOKEN in environment.",
            file=sys.stderr,
        )
        return 1

    with open(prompt_file, "r", encoding="utf-8") as fh:
        prompt_text = fh.read().strip()

    payload = {
        "title": title,
        "model": model_id,
        "tags": ["auto-routed"],
        "prompt": [{"text": prompt_text}],
    }
    if project_id:
        payload["projectId"] = project_id

    url = f"http://{ls_address}/product.v1.ConversationService/CreateConversation"
    data = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(
        url,
        data=data,
        method="POST",
        headers={
            "Content-Type": "application/json",
            "Connect-Protocol-Version": "1",
            "x-antigravity-csrf-token": csrf_token,
        },
    )

    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            body = resp.read().decode("utf-8")
            print(body)
            return 0
    except urllib.error.HTTPError as exc:
        print(exc.read().decode("utf-8", errors="replace"), file=sys.stderr)
        return 1
    except urllib.error.URLError as exc:
        print(f"Request failed: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
