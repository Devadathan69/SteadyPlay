#!/usr/bin/env python3
"""Resume just the PADS 1.0.0 movement tree, verifying each PhysioNet hash."""

import argparse
import hashlib
import threading
import time
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import requests


ROOT = 'https://physionet-open.s3.amazonaws.com/parkinsons-disease-smartwatch/1.0.0/'
MANIFEST = '514cd95405a12afcdfb126d47d1f559e2e8a744f03e586c3088d5e4fd7b02c46'
local = threading.local()


def fetch(item):
    digest, name = item
    path = args.output / name
    if path.exists() and hashlib.sha256(path.read_bytes()).hexdigest() == digest:
        return 'cached'
    if time.monotonic() >= deadline:
        return 'deferred'
    if not hasattr(local, 'session'):
        local.session = requests.Session()
    try:
        response = local.session.get(ROOT + name, timeout=12)
        response.raise_for_status()
    except requests.RequestException:
        return 'failed'
    if hashlib.sha256(response.content).hexdigest() != digest:
        return 'mismatch'
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(response.content)
    return 'downloaded'


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('output', type=Path)
    parser.add_argument('--seconds', type=int, default=300)
    args = parser.parse_args()
    if args.output.resolve().is_relative_to(Path(__file__).resolve().parents[2]):
        parser.error('Keep datasets outside the worktree')
    manifest = requests.get(ROOT + 'SHA256SUMS.txt', timeout=20)
    manifest.raise_for_status()
    if hashlib.sha256(manifest.content).hexdigest() != MANIFEST:
        raise ValueError('Unexpected PADS 1.0.0 manifest')
    args.output.mkdir(parents=True, exist_ok=True)
    (args.output / 'SHA256SUMS.txt').write_bytes(manifest.content)
    items = [line.split() for line in manifest.content.decode().splitlines()]
    movement = [(h, n) for h, n in items if n.startswith('movement/')]
    deadline = time.monotonic() + args.seconds
    with ThreadPoolExecutor(12) as pool:
        counts = Counter(pool.map(fetch, movement))
    print(dict(counts))
    if counts['cached'] + counts['downloaded'] != len(movement):
        raise SystemExit('Incomplete; run again to resume')
