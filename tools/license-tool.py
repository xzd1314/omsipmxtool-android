#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-only
"""签发 omsipmxtool 手机版激活码（RSASSA-PKCS1-v1_5 + SHA-256）。

私钥只留在本机，绝不能打进 APK，也不要提交到公开仓库。

用法：
  python3 tools/license-tool.py --device 3f2a9c1b7d4e --days 365 --plan pro
  python3 tools/license-tool.py --device any --days 0 --plan lifetime   # 永久、任意设备
  python3 tools/license-tool.py --key other-private-key.pem --device ... --out code.txt
"""
from __future__ import annotations

import argparse
import base64
import json
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_KEY = ROOT / "licensing" / "private-key.pem"


def b64url(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).decode().rstrip("=")


def sign(payload: bytes, key: Path) -> bytes:
    if not key.is_file():
        sys.exit(f"找不到私钥：{key}")
    with tempfile.NamedTemporaryFile(delete=False) as handle:
        handle.write(payload)
        payload_path = Path(handle.name)
    try:
        result = subprocess.run(
            ["openssl", "dgst", "-sha256", "-sign", str(key), str(payload_path)],
            capture_output=True,
        )
        if result.returncode != 0:
            sys.exit(f"openssl 签名失败：{result.stderr.decode(errors='replace')}")
        return result.stdout
    finally:
        payload_path.unlink(missing_ok=True)


def main() -> None:
    parser = argparse.ArgumentParser(description="签发 omsipmxtool 激活码")
    parser.add_argument("--device", required=True, help="APK 里显示的 12 位本机标识，或 any")
    parser.add_argument("--days", type=int, default=365, help="有效天数，0 表示永久")
    parser.add_argument("--plan", default="pro", help="套餐名，写进激活码")
    parser.add_argument("--uses", type=int, default=2, help="本码可转换次数")
    parser.add_argument("--serial", help="流水号，默认随机 8 位十六进制")
    parser.add_argument("--key", type=Path, default=DEFAULT_KEY)
    parser.add_argument("--out", type=Path, help="把激活码写到文件而不是只打印")
    args = parser.parse_args()

    serial = args.serial or __import__("secrets").token_hex(4)
    payload = {
        "v": 1,
        "device": args.device.strip(),
        "serial": serial,
        "uses": args.uses,
        "exp": 0 if args.days <= 0 else int(__import__("time").time()) + args.days * 86400,
        "plan": args.plan,
    }
    raw = json.dumps(payload, separators=(",", ":"), ensure_ascii=False).encode()
    token = f"{b64url(raw)}.{b64url(sign(raw, args.key))}"

    print(f"device : {payload['device']}")
    print(f"plan   : {payload['plan']}")
    print(f"exp    : {'永久' if payload['exp'] == 0 else payload['exp']}")
    print("code   :")
    print(token)
    print(f"serial : {serial}")
    print(f"uses   : {args.uses}")
    print("\n登记到 Cloudflare（把 <URL> <ADMIN_TOKEN> 换成你的）：")
    print(f"  curl -s -X POST <URL>/register -H \"x-admin-token: <ADMIN_TOKEN>\" \\")
    print(f"       -H \"content-type: application/json\" -d '{{\"code\":\"{token}\"}}'")
    if args.out:
        args.out.write_text(token + "\n", encoding="utf-8")
        print(f"\n已写入 {args.out}")


if __name__ == "__main__":
    main()