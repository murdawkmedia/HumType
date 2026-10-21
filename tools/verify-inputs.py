#!/usr/bin/env python3
"""Verify the pinned native dependency before any build, without network access."""
from pathlib import Path
import hashlib
root=Path(__file__).resolve().parents[1]
p=root/'app/libs/sherpa-onnx-1.13.8.aar'
if not p.is_file():raise SystemExit('Missing native AAR. See README build setup; no automatic unverified install.')
with p.open('rb') as stream:digest=hashlib.file_digest(stream,'sha256').hexdigest()
if p.stat().st_size!=50129134 or digest!='633c24321e06b1fe79feafa03ea16cbc0f8a286641e2da3559bac91bdb13bd96':raise SystemExit('Native AAR integrity mismatch')
print('Pinned Sherpa AAR verified.')
