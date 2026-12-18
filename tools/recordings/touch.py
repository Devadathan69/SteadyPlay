"""Build paired touch replays from Zhu et al. (2025), S2. See docs/Touch-Replay-Method.md."""

import argparse
import csv
import hashlib
from pathlib import Path
from urllib.request import urlopen
from zipfile import ZipFile

import numpy as np
from scipy.signal import butter, sosfiltfilt


URL = 'https://journals.plos.org/plosone/article/file?type=supplementary&id=10.1371/journal.pone.0327733.s002'
SHA256 = '51c2d5c8fdb28d0e1085854aab492f3bafe0c2fc66b808d052ce32617672e906'
IDS = range(1, 59)
DPI = np.array([403.411, 401.594])  # Dataset/data description.docx, x and y respectively
RADIUS_MM = 10.0
HZ = 60
MAX_GAP_MS = 50
TURN_MS = 3125
TREND = butter(2, 2.0, fs=HZ, output='sos')


def acquire(root):
    archive = root / '10.1371.journal.pone.0327733.s002.zip'
    if archive.exists():
        data = archive.read_bytes()
    else:
        with urlopen(URL, timeout=60) as response:
            data = response.read()
    if hashlib.sha256(data).hexdigest() != SHA256:
        raise ValueError(f'Unexpected S2 SHA-256; check source and cached file: {archive}')
    if not archive.exists():
        archive.write_bytes(data)
    return archive


def members(archive, folder):
    files = {}
    for name in archive.namelist():
        if name.startswith(f'Dataset/{folder}/') and name.endswith('.txt'):
            participant = int(Path(name).name.split('_')[0])
            if participant in files:
                raise ValueError(f'Duplicate {folder} ID {participant}')
            files[participant] = name
    if files.keys() != set(IDS):
        raise ValueError(f'Expected {folder} IDs 001–058')
    return files


def residual(archive, name, audit):
    with archive.open(name) as source:
        rows = np.loadtxt(source, delimiter=',', usecols=(0, 1, 2))
    dt = np.diff(rows[:, 2])
    if not np.isfinite(rows).all() or (dt < 0).any():
        raise ValueError(f'Invalid coordinates or timestamps: {name}')

    # Keep the last event at each timestamp. Never interpolate or filter across a gap.
    unique = rows[np.r_[dt > 0, True]]
    cuts = np.flatnonzero(np.diff(unique[:, 2]) > MAX_GAP_MS) + 1
    run = max(np.split(unique, cuts), key=lambda r: r[-1, 2] - r[0, 2])
    t = run[:, 2] - run[0, 2]
    if t[-1] < 2000:
        raise ValueError(f'Less than two continuous seconds: {name}')
    grid = np.arange(int(t[-1] * HZ / 1000) + 1) * 1000 / HZ
    xy = np.column_stack([np.interp(grid, t, axis) for axis in run[:, :2].T])
    mm = xy * 25.4 / DPI
    movement = mm - sosfiltfilt(TREND, mm, axis=0)

    # Discard filter edges, then taper the joins so looping doesn't add a jump.
    trim = HZ // 2
    tile = movement[trim:-trim] / RADIUS_MM
    fade = np.sin(np.linspace(0, np.pi / 2, HZ // 10 + 1)) ** 2
    tile[:len(fade)] *= fade[:, None]
    tile[-len(fade):] *= fade[::-1, None]
    audit.writerow([name, len(rows), len(rows) - len(unique), len(cuts),
                    int(run[0, 2]), int(run[-1, 2]), len(tile)])
    return tile


def calibration(ms):
    cue, phase = divmod(ms, 5000)
    if cue < 4:
        return [(0, 0), (0, -.68), (.68, 0), (-.68, 0)][cue]
    cycles = 1 if cue == 4 else 3
    return (-.68 * np.cos(2 * np.pi * phase * cycles / 5000), 0)


def drive(ms):
    if ms < TURN_MS:
        return (0, -.8)
    y = .12 * np.sin(2 * np.pi * (ms - 4500) / 2000) if 4500 < ms < 6500 else 0
    return (.8, y)


def write_replay(path, target, duration, tile):
    # Sample the clean command at the actual output time, including the exact step.
    ticks = np.arange(duration * HZ // 1000) * 1000 / HZ
    ms = np.rint(ticks).astype(int)
    delta = tile[np.arange(len(ticks)) % len(tile)]
    if target is drive:
        # The turn falls halfway between frames 187 and 188 at 60 Hz.
        i = ms.searchsorted(TURN_MS)
        ms = np.insert(ms, i, TURN_MS)
        delta = np.insert(delta, i, (delta[i - 1] + delta[i]) / 2, axis=0)
    observed = np.array([target(int(t)) for t in ms]) + delta
    # Leave a rounding margin for both the decimal CSV and Kotlin Float parsing.
    radius = np.linalg.norm(observed, axis=1, keepdims=True)
    observed /= np.maximum(1, radius / (1 - 1e-7))
    with path.open('w', newline='', encoding='ascii') as output:
        writer = csv.writer(output, lineterminator='\n')
        writer.writerow(['ms', 'x', 'y'])
        for t, (x, y) in zip(ms, observed):
            writer.writerow([t, f'{x:.10f}', f'{y:.10f}'])
        writer.writerow([duration, 0, 0])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('root', type=Path, help='External directory for the original and replays')
    root = parser.parse_args().root.expanduser().resolve()
    if root.is_relative_to(Path(__file__).resolve().parents[2]):
        parser.error('Choose a data directory outside the repository')
    root.mkdir(parents=True, exist_ok=True)
    archive = acquire(root)
    out = root / 'replays'
    out.mkdir(exist_ok=True)
    with ZipFile(archive) as z, (root / 'source-runs.csv').open('w', newline='') as log:
        audit = csv.writer(log, lineterminator='\n')
        audit.writerow(['member', 'rows', 'duplicates', 'gaps', 'start_ms', 'end_ms', 'tile_samples'])
        for folder, prefix, target, duration in [('Spiral', 'cal', calibration, 30000),
                                                 ('Wavy', 'drive', drive, 9500)]:
            files = members(z, folder)
            write_replay(out / f'{prefix}-000.csv', target, duration, np.zeros((1, 2)))
            for participant in IDS:
                tile = residual(z, files[participant], audit)
                write_replay(out / f'{prefix}-{participant:03}.csv', target, duration, tile)
    print(f'Wrote {len(IDS)} participant pairs and control 000 to {out}')


if __name__ == '__main__':
    main()
