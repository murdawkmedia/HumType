#!/usr/bin/env python3
"""Explicitly fetch and verify the official native AAR; never speech weights."""
import hashlib
import os
from pathlib import Path
import tempfile
import urllib.request

URL = 'https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.13.8/sherpa-onnx-1.13.8.aar'
SIZE = 50129134
SHA = '633c24321e06b1fe79feafa03ea16cbc0f8a286641e2da3559bac91bdb13bd96'
root = Path(__file__).resolve().parents[1]/'app/libs'
root.mkdir(exist_ok=True)
target = root/'sherpa-onnx-1.13.8.aar'
if target.is_symlink(): raise SystemExit('Symlinked runtime target; preserved')
if target.exists():
    with target.open('rb') as stream: digest = hashlib.file_digest(stream, 'sha256').hexdigest()
    if target.stat().st_size != SIZE or digest != SHA: raise SystemExit('Existing runtime differs; preserved')
    print('Pinned runtime already verified.')
else:
    descriptor, name = tempfile.mkstemp(prefix='.runtime-', dir=root)
    try:
        count = 0; digest = hashlib.sha256()
        with os.fdopen(descriptor,'wb') as out, urllib.request.urlopen(URL,timeout=30) as incoming:
            if not incoming.geturl().startswith('https://'): raise ValueError('HTTPS required')
            while block := incoming.read(1048576):
                count += len(block)
                if count > SIZE: raise ValueError('Runtime exceeds pinned size')
                digest.update(block);out.write(block)
            out.flush();os.fsync(out.fileno())
        if count != SIZE or digest.hexdigest() != SHA: raise ValueError('Runtime verification failed')
        os.link(name,target)
    finally: Path(name).unlink(missing_ok=True)
    print('Official pinned runtime verified. No model weights downloaded.')
