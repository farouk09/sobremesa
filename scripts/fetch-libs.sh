#!/bin/sh
# Récupère la bibliothèque sherpa-onnx, trop lourde pour git.
set -e
mkdir -p app/libs
f=app/libs/sherpa-onnx-2.0.4.aar
[ -f "$f" ] || curl -sfL -o "$f" https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar
echo "1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc  $f" | { command -v sha256sum >/dev/null && sha256sum -c - || shasum -a 256 -c; }
