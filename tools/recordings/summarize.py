"""Summarize paired simulation results without publishing source traces or individual scores."""
import argparse
import csv
from pathlib import Path

import numpy as np


def summarize(path):
    modes = {}
    with path.open(newline='') as src:
        for row in csv.DictReader(src):
            mode = modes.setdefault(row['mode'], {})
            key = int(row['id'])
            if key in mode:
                raise ValueError(f'Duplicate ID {key} for {row["mode"]}')
            mode[key] = row
    ids = sorted(modes['Raw'])
    if len(ids) != 29 or any(sorted(mode) != ids for mode in modes.values()):
        raise ValueError('Expected the full paired split')
    for label, subset in [('all', ids), ('PD source', [i for i in ids if i <= 28]),
                          ('control source', [i for i in ids if i > 28])]:
        def values(mode, field):
            return np.array([float(modes[mode][i][field]) for i in subset if modes[mode][i][field]])

        fitted = sum(modes['Raw'][i]['fit'] == 'true' for i in subset)
        print(f'\n{label}: {fitted}/{len(subset)} fitted')
        print('Mode | Hold RMS | Bias | Slow RMSE | Lag median/p95 (ms) | No crossing | Gates P/M/Pending | Finished | Median dock (ms)')
        print('---|---:|---:|---:|---:|---:|---:|---:|---:')
        for mode in modes:
            lag = values(mode, 'delayMs')
            dock = values(mode, 'dockMs')
            timing = f'{np.median(lag):g}/{np.percentile(lag,95,method="inverted_cdf"):g}' if len(lag) else 'NA'
            metrics = ' | '.join(f'{np.median(values(mode, k)):.6f}' for k in ['rms', 'bias', 'slowRmse'])
            gates = '/'.join(str(int(values(mode, k).sum())) for k in ['passed', 'missed', 'pending'])
            print(mode, metrics, timing, len(subset)-len(lag), gates, len(dock),
                  np.median(dock) if len(dock) else 'NA', sep=' | ')
        print()
        # Both modes always use the same resampled participant indices. Estimates are
        # conditional on the scripted templates and do not capture task transfer error.
        idx = np.random.default_rng(20261218).integers(len(subset), size=(10000, len(subset)))
        comparisons = [(mode, 'OneEuro') for mode in list(modes)[2:]]
        if 'Live' in modes and 'V2' in modes:
            comparisons.append(('Live', 'V2'))
        if 'Live' in modes and 'PreviousLive' in modes:
            comparisons.append(('Live', 'PreviousLive'))
        for mode, against in comparisons:
            ref, actual = values(against, 'rms'), values(mode, 'rms')
            relative = 100 * (1 - np.median(actual) / np.median(ref))
            low, high = np.percentile(100 * (1 - np.median(actual[idx], axis=1) /
                                              np.median(ref[idx], axis=1)), [2.5, 97.5])
            baseline = 'One Euro' if against == 'OneEuro' else against
            print(f'{mode} vs {baseline}: {relative:+.1f}% reduction in median RMS; paired bootstrap '
                  f'95% interval [{low:+.1f}, {high:+.1f}]%; lower on {sum(actual < ref)}/{len(subset)}.')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('scores', type=Path)
    summarize(parser.parse_args().scores)
