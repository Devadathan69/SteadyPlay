# Auxiliary recordings: provenance and coverage

Keep archives, manifests, per-session results and exports outside Git. Run from the
repository root with Python 3.9+; use a fresh output directory for each phone export.

```sh
D=/home/mathew/Downloads/dump/steadyplay-data
export LC_ALL=C
mkdir -p "$D"
python3 tools/recordings/phone.py "$D/../phone_data.zip" "$D/imu" > "$D/phone-summary.json"
sha256sum "$D/../phone_data.zip"
cat "$D"/imu/*.csv | sha256sum
```

## Strathclyde: phone motion and discrete taps

Mark Dunlop (2026), *Data for: Modelling and Correcting the Effects of Tremor on
Touchscreen Interaction*, https://doi.org/10.15129/57ebc225-4a0f-406a-b85a-4d7e2011b679
(CC BY 4.0). User-supplied archive; metadata saved in `strath.json`. Pixel 7a,
FittsTouch, **induced** tremor. The source explicitly aligns sensor `t` to
`SensorT(ms)`. This measures availability on that recorded time axis, not OS
delivery latency or an independently synchronized finger-down time.

The ZIP passed CRC checks: 96 sessions, each with 153 `sd1` trials, nine `sd2`
summaries and two strictly increasing sensor streams. For **every** trial,
including misses, independently take the last gyroscope and acceleration samples
at or before `SensorT(ms)` in the same session. Require both ages ≤30 ms. No
interpolation, nearest-future sample, or inferred touch coordinates between taps.

| Condition | Trials | Fresh pairs | Stale | Target misses with pair / all misses |
|---|---:|---:|---:|---:|
| C01 | 3,672 | 3,654 | 18 | 240 / 241 |
| C02 | 3,672 | 3,669 | 3 | 452 / 453 |
| C03 | 3,672 | 3,670 | 2 | 704 / 704 |
| C10 | 3,672 | 3,647 | 25 | 142 / 142 |
| Total | 14,688 | 14,640 | 48 | 1,538 / 1,540 |

**99.67% coverage**, 149–153 matched per session. Gyro was fresh for all taps;
all 48 exclusions had an older acceleration sample. Both clocks matched the tap
exactly 2,965 times. For accepted taps the older reading's median age was 4 ms,
95th percentile 13 ms, maximum 30 ms (10 at the inclusive limit). These are
timestamp coverage statistics, not evidence of improved aiming.

`imu/` contains one `<source-base>.csv` per session. Header:
`ms,gx,gy,gz,ax,ay,az,age`. At each **distinct** sensor event time use the same
as-of rule, including both samples on ties. `ms` is the original integer time;
`age = ms - min(gyro_t, accel_t)` in ms. Of 778,518 gyro and 775,141 acceleration
samples, the union had 1,402,792 timestamps. Omit 495 with no prior pair and
1,945 stale pairs, leaving **1,400,352 rows**. A separate chronological scan
checked every exported field and reproduced the tap count. For subsequent
as-of lookups, add elapsed time since `ms` to `age` before testing freshness.

Axes are verbatim. Interpret gyro as rad/s per Android convention; the metadata
does not specify the Android sensor types or units. Median acceleration magnitude
1.100 (session medians 0.150–6.153) is consistent with gravity removal in m/s²,
not a persistent ~9.81 m/s² gravity vector. This is an inference; no gravity
subtraction, rotation or rescaling was applied. Use as independent motion stress
input. The recorded tap endpoints do not provide continuous drag trajectories.

## Other public sources

**UCI 395**, Isenkul et al., https://doi.org/10.24432/C5Q01S — CC BY 4.0 per
https://archive.ics.uci.edu/dataset/395 (saved `uci395-license.html`). CRC OK;
77 Wacom pen traces, 524,743 seven-field semicolon rows, two README files and
50 images. X/Y/Z, pressure, grip angle, timestamp, test ID. The README calls
test 2 circular motion, the catalog describes stability; verify before pooling.
Pen geometry and pressure differ from phone touch. Separate from UCI 358.

**Essential tremor**, Joaquín Ordieres-Meré, https://data.mendeley.com/datasets/fd6sdp6t7x/1
— CC BY 4.0 (`mendeley-doi.json`). Direct file returned HTTP 403; the public
version ZIP worked. CRC and the publisher's RData SHA-256 matched. R loaded
`raw.data`: 770 activity frames, 293,975 rows, 587 six-column and 183
seven-column frames. Pebble/phone activity accelerometry and rating scores;
no aligned touchscreen path. Check schema and time units before use.

**Manual tracking**, Noy et al., https://doi.org/10.6084/m9.figshare.22786244.v1
— CC BY 4.0 per versioned DataCite record `noy-doi.json` (Figshare API license
fields null). Downloaded `results.zip`, `readme.txt` and `dot1.csv` through
`dot11.csv`; all 13 matched Figshare sizes and MD5s in `noy.json`. ZIP CRC OK,
989 movement CSVs plus bundled MAT/text files. Raw horizontal position is
column 1, time column 6; samples include NaNs. Each stimulus has 3,960 XY rows
at 60 Hz. Separate stimuli require registration; row index alone does not
establish alignment. No separate figures, MATLAB packages or subject table.

**PADS 1.0.0**, Varghese et al., https://doi.org/10.13026/m0w9-zx22 — **CC
BY-NC-SA 4.0**. Keep attribution, noncommercial and share-alike requirements
with these data; exclude from commercial reuse absent separate permission.
The catalog describes 469 people, 11 tasks, bilateral wrist watches, 100 Hz,
acceleration in g and rotation in rad/s. Wrist movement is not phone motion.
The full ZIP timed out. **Partial snapshot:** all 469 observation JSON files
and 2,747 of 10,318 time series verified, covering 124 complete bilateral task
sets plus one incomplete set. The remaining 7,571 files were deferred. This is
manifest order, not a representative cohort. The resumable script targets only movement JSON and
time series on PhysioNet's public S3 mirror, checking every SHA-256 before
saving. Its manifest lists an empty license object. `pads/LICENSE.txt` was
instead recovered from the official ZIP's first entry and verified against the
PhysioNet site manifest. Source and license: https://physionet.org/content/parkinsons-disease-smartwatch/1.0.0/

CHI 2019 https://doi.org/10.1145/3290605.3300313 was request-only and skipped.
CC BY 4.0 terms: https://creativecommons.org/licenses/by/4.0/
CC BY-NC-SA 4.0 terms: https://creativecommons.org/licenses/by-nc-sa/4.0/
Credit the original creators, link the license and identify changes when sharing.

## Download and verify

```sh
curl -fL 'https://archive.ics.uci.edu/static/public/395/parkinson+disease+spiral+drawings+using+digitized+graphics+tablet.zip' -o "$D/uci395.zip"
curl -fL https://data.mendeley.com/public-api/zip/fd6sdp6t7x/download/1 -o "$D/mendeley.zip"
unzip -o "$D/mendeley.zip" -d "$D"
curl -fL https://api.figshare.com/v2/articles/22786244 -o "$D/noy.json"
python3 - "$D" <<'PY'
import hashlib, json, pathlib, subprocess, sys
d = pathlib.Path(sys.argv[1])
(d/'noy').mkdir(exist_ok=True)
for f in json.loads((d/'noy.json').read_bytes())['files']:
    if f['name'] not in ['readme.txt', 'results.zip'] + [f'dot{i}.csv' for i in range(1, 12)]:
        continue
    path = d/'noy'/f['name']
    subprocess.run(['curl', '-fL', f['download_url'], '-o', path], check=True)
    digest = hashlib.md5()
    with path.open('rb') as src:
        while chunk := src.read(1048576):
            digest.update(chunk)
    assert path.stat().st_size == f['size'] and digest.hexdigest() == f['computed_md5']
PY
for z in "$D/uci395.zip" "$D/mendeley.zip" "$D/noy/results.zip"; do unzip -tq "$z"; done
sha256sum "$D/uci395.zip" "$D/ET_Activity_Score_data.RData" "$D/noy/results.zip"
cat "$D"/noy/dot*.csv | sha256sum
# Requires Python requests. Re-run to resume if the time budget expires.
python3 tools/recordings/pads.py "$D/pads" --seconds 125
```

SHA-256 (concatenations include all headers and use bytewise filename order):

```text
b80a08579ae8536d65f34bea3a7aa733045d98698aacca3475d3de04ebdbeaf7  phone_data.zip
95cd300d17d5a28167e14e688190c1b7a6ad7302dacc0dc574f78e1025a6de77  imu/*.csv concatenated
4181243d64c29382a0035a9bca3ebcf446079b65c70a0b343fe7975372dc92e6  uci395.zip
4f3affcea561027cc112be3f3013ceba2e71466dafe1a77d084b9accdca23b7f  mendeley.zip
bf6a5b5b0725dd0181652071a078ccea218ca1fd511445a494de432785f31f1d  ET_Activity_Score_data.RData
f4a102dd1c3ff78fb3bd0b730a2739055f7af61101cbd6fcedd86fd77340fc93  noy/results.zip
c5eeda197f2eab44d21ef00f464de8c55597339f56a4ee677b6744880b5846bb  noy/dot*.csv concatenated
46b0d100fdc641b873d278bcfc6e68b46775cc7546187a5b7a3028059e655f4d  noy/readme.txt
514cd95405a12afcdfb126d47d1f559e2e8a744f03e586c3088d5e4fd7b02c46  pads/SHA256SUMS.txt
a2370e85832c5505829d586629b8806e597f5047688315626287bf0a956ca9f6  pads/LICENSE.txt
```
