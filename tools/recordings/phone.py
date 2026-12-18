#!/usr/bin/env python3
"""Audit Strathclyde FittsTouch tap alignment and export causal IMU events."""

import argparse
import csv
import hashlib
import json
import math
from bisect import bisect_right
from collections import Counter, defaultdict
from io import TextIOWrapper
from pathlib import Path
from statistics import median
from zipfile import ZipFile


MAX_AGE = 30


def sensor(archive, name):
    times, vectors, norms = [], [], []
    with TextIOWrapper(archive.open(name), newline='') as source:
        rows = csv.reader(source)
        if next(rows) != ['t', 'x', 'y', 'z']:
            raise ValueError(f'Unexpected header in {name}')
        for t, x, y, z in rows:
            ms = int(t)
            norm = math.hypot(float(x), float(y), float(z))
            if (times and ms <= times[-1]) or not math.isfinite(norm):
                raise ValueError(f'Invalid sensor record in {name} at {t}')
            times.append(ms)
            vectors.append((x, y, z))  # preserve original precision and units
            norms.append(norm)
    return times, vectors, norms


def pairs(times, gyro, accel):
    """As-of join on raw clocks; never reuse an already age-filtered export."""
    for ms in times:
        g = bisect_right(gyro, ms) - 1
        a = bisect_right(accel, ms) - 1
        if g < 0 or a < 0:
            yield ms, g, a, None
        else:
            yield ms, g, a, ms - min(gyro[g], accel[a])


def audit(archive, out):
    names = archive.namelist()
    bases = sorted(n.removesuffix('_sd1.csv') for n in names if n.endswith('_sd1.csv'))
    if not bases or len(set(names)) != len(names) or any(Path(b).name != b for b in bases):
        raise ValueError('Expected unique, flat FittsTouch session files')
    totals = Counter(sessions=len(bases))
    conditions = defaultdict(Counter)
    age_hist = Counter()
    accel_norms = []
    matched_per_session = []
    stream_hash = hashlib.sha256()
    for base in bases:
        gyro, gv, _ = sensor(archive, base + '_s_g.csv')
        accel, av, norms = sensor(archive, base + '_s_a.csv')
        accel_norms.extend(norms)
        totals.update(gyro=len(gyro), accel=len(accel))
        with TextIOWrapper(archive.open(base + '_sd1.csv'), newline='') as source:
            trials = list(csv.DictReader(source))
        with TextIOWrapper(archive.open(base + '_sd2.csv'), newline='') as source:
            expected = sum(int(row['Trials']) for row in csv.DictReader(source))
        if not trials or len(trials) != expected:
            raise ValueError(f'Trial count mismatch in {base}')
        taps = [int(row['SensorT(ms)']) for row in trials]
        matched = 0
        for row, (ms, g, a, age) in zip(trials, pairs(taps, gyro, accel)):
            counts = conditions[row['Condition']]
            counts.update(trials=1, misses=int(row['Miss']))
            totals['gyro_fresh'] += g >= 0 and ms - gyro[g] <= MAX_AGE
            totals['accel_fresh'] += a >= 0 and ms - accel[a] <= MAX_AGE
            totals['gyro_exact'] += g >= 0 and ms == gyro[g]
            totals['accel_exact'] += a >= 0 and ms == accel[a]
            if age is None:
                counts['missing_prior'] += 1
            elif age > MAX_AGE:
                counts['stale'] += 1
            else:
                matched += 1
                age_hist[age] += 1
                counts.update(matched=1, matched_misses=int(row['Miss']))
        matched_per_session.append(matched)

        events = sorted(set(gyro).union(accel))
        totals['events'] += len(events)
        path = out / (base + '.csv')
        with path.open('w', newline='') as stream:
            writer = csv.writer(stream, lineterminator='\n')
            writer.writerow(('ms', 'gx', 'gy', 'gz', 'ax', 'ay', 'az', 'age'))
            for ms, g, a, age in pairs(events, gyro, accel):
                if age is None:
                    totals['events_missing_prior'] += 1
                elif age > MAX_AGE:
                    totals['events_stale'] += 1
                else:
                    writer.writerow((ms, *gv[g], *av[a], age))
                    totals['exported'] += 1
        stream_hash.update(path.read_bytes())

    for counts in conditions.values():
        totals.update(counts)
    return dict(totals=totals, by_condition=conditions, matched_age_ms=age_hist,
                session_matches_min=min(matched_per_session),
                session_matches_max=max(matched_per_session),
                median_accel_norm=median(accel_norms),
                stream_concat_sha256=stream_hash.hexdigest())


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('archive', type=Path)
    parser.add_argument('output', type=Path, help='External directory for per-session CSVs')
    args = parser.parse_args()
    if args.output.resolve().is_relative_to(Path(__file__).resolve().parents[2]):
        parser.error('Keep derived data outside the worktree')
    args.output.mkdir(parents=True, exist_ok=True)
    with ZipFile(args.archive) as data:
        print(json.dumps(audit(data, args.output), indent=2, sort_keys=True))
