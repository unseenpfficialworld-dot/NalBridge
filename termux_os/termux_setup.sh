#!/data/data/com.termux/files/usr/bin/bash
set -e
pkg update -y && pkg install -y python git curl
pip install -q httpx
echo "Termux Setup Done! Now check NalBridge:"
curl -s http://127.0.0.1:8765/health || echo "Turn ON NalBridge Accessibility Service first!"
